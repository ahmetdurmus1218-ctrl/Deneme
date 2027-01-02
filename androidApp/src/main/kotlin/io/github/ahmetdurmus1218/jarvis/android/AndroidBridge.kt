package io.github.ahmetdurmus1218.jarvis.android

import io.github.ahmetdurmus1218.jarvis.core.assistant.Cannot
import io.github.ahmetdurmus1218.jarvis.core.device.PhoneTask
import io.github.ahmetdurmus1218.jarvis.core.todo.TodoAction

import androidx.compose.ui.graphics.asImageBitmap
import android.app.ActivityManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.StatFs
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import io.github.ahmetdurmus1218.jarvis.core.device.DeviceAction
import io.github.ahmetdurmus1218.jarvis.core.device.MediaKey
import io.github.ahmetdurmus1218.jarvis.core.device.OutsideApp
import io.github.ahmetdurmus1218.jarvis.core.device.SettingsPanel
import io.github.ahmetdurmus1218.jarvis.core.device.VolumeChange
import io.github.ahmetdurmus1218.jarvis.core.models.Platform
import io.github.ahmetdurmus1218.jarvis.core.router.QuickCommand
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import io.github.ahmetdurmus1218.jarvis.ui.AppFiles
import io.github.ahmetdurmus1218.jarvis.ui.ApprovalMethod
import io.github.ahmetdurmus1218.jarvis.ui.ApprovalResult
import io.github.ahmetdurmus1218.jarvis.ui.Approver
import io.github.ahmetdurmus1218.jarvis.ui.DeviceInfo
import io.github.ahmetdurmus1218.jarvis.ui.PlatformBridge
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resume

class AndroidFiles(context: Context) : AppFiles {
    private val dir = File(context.filesDir, "app").apply { mkdirs() }
    override fun read(name: String): String? = File(dir, name).takeIf { it.isFile }?.readText()
    override fun write(name: String, text: String) {
        val tmp = File(dir, "$name.tmp")
        tmp.writeText(text)
        tmp.renameTo(File(dir, name))
    }
    override fun append(name: String, line: String) = File(dir, name).appendText(line + "\n")
}

/** Host-side services for the shared UI. The current activity is attached/detached by MainActivity. */
class AndroidBridge(private val app: Context) : PlatformBridge {
    @Volatile var activity: MainActivity? = null

    // Turkish word roots for document search (D122), loaded on a background thread.
    // Zemberek's dictionary (tens of MB of objects) after the language model is in memory (D129): both at once made
    // the first answer wait and the screen stutter while the garbage collector ran.
    init { io.github.ahmetdurmus1218.jarvis.core.text.ZemberekWords.installInBackground(afterMs = ZEMBEREK_AFTER_MS) }

    override val platform = Platform.ANDROID

    override val trial: Boolean = app.packageName.endsWith(".deneme")

    /** Unpacked once from the trial app's own files; the real app has none. */
    override fun trialMap(): io.github.ahmetdurmus1218.jarvis.core.map.MapBytes? {
        if (!trial) return null
        return runCatching {
            val f = java.io.File(app.noBackupFilesDir, "trial.rickmap")
            if (!f.exists()) {
                val part = java.io.File(app.noBackupFilesDir, "trial.part")
                app.assets.open("trial/canakkale.rickmap").use { i -> part.outputStream().use { i.copyTo(it) } }
                part.renameTo(f)
            }
            openMapFile(f.path)
        }.getOrNull()
    }

    override fun remindBills(atMs: Long?) = BillAlarm.set(app, activity, atMs)

    override fun bundledImage(path: String): androidx.compose.ui.graphics.ImageBitmap? = runCatching {
        app.assets.open(path).use { android.graphics.BitmapFactory.decodeStream(it) }?.let {
            it.asImageBitmap()
        }
    }.getOrNull()

    override fun bundledText(path: String): String? =
        runCatching { app.assets.open(path).use { it.readBytes().decodeToString() } }.getOrNull()

    override fun studioSurface(): io.github.ahmetdurmus1218.jarvis.ui.studio.StudioSurface? =
        runCatching { app.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_WEBVIEW) }.getOrDefault(false)
            .takeIf { it }?.let { AndroidStudioSurface() }

    override val workshopBox: io.github.ahmetdurmus1218.jarvis.ui.workshop.WorkshopBoxPlatform? by lazy {
        runCatching { app.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_WEBVIEW) }.getOrDefault(false)
            .takeIf { it }?.let { AndroidBox(app) }
    }

    override fun decodeImage(bytes: ByteArray, maxSide: Int) = AndroidStudioSurface.decode(bytes, maxSide)
    override suspend fun saveExport(name: String, mime: String, bytes: ByteArray): String? =
        AndroidStudioSurface.save(app, name, mime, bytes)

    // The light sensor (Rick's pupils follow the room's light). Listened to only while Rick is on screen.
    private val lux = kotlinx.coroutines.flow.MutableStateFlow<Float?>(null)
    override val ambientLux: kotlinx.coroutines.flow.StateFlow<Float?> get() = lux
    private val luxListener = object : android.hardware.SensorEventListener {
        override fun onSensorChanged(e: android.hardware.SensorEvent) { lux.value = e.values.firstOrNull() }
        override fun onAccuracyChanged(s: android.hardware.Sensor?, a: Int) {}
    }
    fun watchLight(on: Boolean) {
        val sm = app.getSystemService(Context.SENSOR_SERVICE) as? android.hardware.SensorManager ?: return
        val sensor = sm.getDefaultSensor(android.hardware.Sensor.TYPE_LIGHT) ?: return
        if (on) sm.registerListener(luxListener, sensor, android.hardware.SensorManager.SENSOR_DELAY_NORMAL)
        else sm.unregisterListener(luxListener)
    }
    override val appVersion: String = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull() ?: "?"
    override val files: AppFiles = AndroidFiles(app)
    override val models = AndroidModelStorage(app, folderPicker = { activity?.pickFolder() }) { activity?.pickDocument() }

    // Meaning search in documents (D124): used once EmbeddingGemma 2's files are installed; word search until then.
    init {
        io.github.ahmetdurmus1218.jarvis.core.knowledge.TextEmbedder.installed =
            GemmaEmbedder(models, io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry.bundled)
    }
    override val downloader = GateClient(app, models)
    override val web: io.github.ahmetdurmus1218.jarvis.ui.WebGate get() = downloader
    override suspend fun pickDocument(): io.github.ahmetdurmus1218.jarvis.ui.DocumentPick {
        val act = activity ?: return io.github.ahmetdurmus1218.jarvis.ui.DocumentPick.Failed("Uygulama ön planda değil")
        val uri = act.pickDocument() ?: return io.github.ahmetdurmus1218.jarvis.ui.DocumentPick.Cancelled
        return AndroidDocuments.read(app, uri)
    }
    override val camera = AndroidCamera(
        app, models, io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry.bundled,
        ensurePermission = { activity?.ensurePermission(android.Manifest.permission.CAMERA) ?: false },
        lifecycleOwner = { activity },
    )
    override val depth = AndroidDepth(models, io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry.bundled)
    /** Words → a picture (D69), on the phone's CPU. */
    override val media = AndroidMedia(app) { activity?.pickMedia() }
    /** Files the user gives: sound, MP3, MP4, subtitles, slides, dubs (D100). */
    override val fileWorks = AndroidFileWorks(app, media, { activity?.pickDocument() }, pickTree = { activity?.pickFolder() })
    override val pictures = AndroidPictures.model(app, models)
    /** Erase or redraw a painted part of a photo, on the phone. */
    override val photoFixer = AndroidPictures.fixer(models)
    override val codeReader: io.github.ahmetdurmus1218.jarvis.ui.CodeReader = AndroidCodes
    /** Words → a short clip (D76), on the phone's CPU. */
    override val videos = AndroidPictures.videos(app, models)
    override suspend fun encodeVideo(jpegFrames: List<ByteArray>, width: Int, height: Int, fps: Int): Triple<String, String, ByteArray>? =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            runCatching { AndroidMp4.encode(jpegFrames, width, height, fps, app.cacheDir) }
                .onFailure { android.util.Log.w("RickVideo", "mp4 failed", it) }.getOrNull()
                ?.let { Triple("mp4", "video/mp4", it) }
                ?: super.encodeVideo(jpegFrames, width, height, fps)
        }
    override fun decodeBitmap(bytes: ByteArray): androidx.compose.ui.graphics.ImageBitmap? =
        runCatching { android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
    // Phone ↔ PC link (D58): tones out of the loudspeaker, the PC's tones in through the microphone.
    override val linkSpeaker = AndroidLinkSpeaker()
    // Phone ↔ PC over a hotspot / Wi-Fi (D135): only through Kapı; Rick itself stays without network access.
    override val lanDialer = AndroidLanDialer(app)
    override val deviceName: String get() = deviceLabel(app)
    /** The offline library: the Turkish Wikipedia and every other installed book (health, repair, disaster). */
    override val zim = AndroidZim.library(models, io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry.bundled)
    // Already granted (the floating Rick has no activity): no need to ask.
    private val micPermission: suspend () -> Boolean = {
        ContextCompat.checkSelfPermission(app, android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED ||
            activity?.ensurePermission(android.Manifest.permission.RECORD_AUDIO) == true
    }
    private val mainScope = kotlinx.coroutines.MainScope()

    private fun locked(): Boolean = (app.getSystemService(android.content.Context.KEYGUARD_SERVICE) as android.app.KeyguardManager).isKeyguardLocked

    override fun mediaPlaying(): Boolean =
        runCatching { (app.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager).isMusicActive }.getOrDefault(false)

    /**
     * The air click: a real tap (down, then up) delivered to Rick's own window only. Other apps can
     * never be touched this way (no accessibility service, nothing outside Rick).
     */
    override fun injectTap(x: Float, y: Float): Boolean {
        val act = activity ?: return false
        val root = act.window?.decorView ?: return false
        val t = android.os.SystemClock.uptimeMillis()
        val down = android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, x, y, 0)
        root.dispatchTouchEvent(down)
        down.recycle()
        root.postDelayed({
            val up = android.view.MotionEvent.obtain(t, android.os.SystemClock.uptimeMillis(), android.view.MotionEvent.ACTION_UP, x, y, 0)
            root.dispatchTouchEvent(up)
            up.recycle()
        }, 60)
        return true
    }

    override val floating: io.github.ahmetdurmus1218.jarvis.ui.FloatingRick by lazy { AndroidFloatingRick(app) { activity } }
    /** Whisper (Rick's own, hash-verified model) when installed, else the phone's on-device recognizer. */
    override val speechInput = PreferWhisperSpeechInput(
        WhisperSpeechInput(models, io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry.bundled, micPermission),
        AndroidSpeechInput(app, ensureMicPermission = micPermission, launch = { block -> activity?.launchOnUi(block) ?: mainScope.launch { block() } }),
    )
    override val pocket = AndroidPocket(app) { activity }

    override val micStream = AndroidMicStream(
        granted = { ContextCompat.checkSelfPermission(app, android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED },
        ensurePermission = micPermission,
        context = app,
    )

    /** "Ekrana bak" (D115): Android asks each time; one frame of the app behind Rick, not saved. */
    override suspend fun screenshotJpeg(): ByteArray? = ScreenGrab.capture(app, this)

    override val seesScreen: Boolean get() = true

    /** A photo from the phone's gallery (coffee cup, bookshelf), scaled down and re-encoded as JPEG. */
    override suspend fun pickImageJpeg(): ByteArray? {
        val uri = activity?.pickImage() ?: return null
        return withContext(Dispatchers.IO) {
            runCatching {
                val src = android.graphics.ImageDecoder.createSource(app.contentResolver, uri)
                val bmp = android.graphics.ImageDecoder.decodeBitmap(src) { d, info, _ ->
                    val max = maxOf(info.size.width, info.size.height)
                    if (max > 1600) d.setTargetSampleSize((max + 1599) / 1600)
                    d.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
                }
                java.io.ByteArrayOutputStream().use { out -> bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, out); out.toByteArray() }
            }.getOrNull()
        }
    }
    override val cipher = KeystoreCipher()
    /** Voice cloning (D109): the learned voice is sealed with the Keystore key, the model is in models/. */
    /** Noise cleaning and telling voices apart (D118), from the verified model folder. */
    private val letters = AndroidTextReader(app)
    override val textReader: io.github.ahmetdurmus1218.jarvis.ui.TextReader = letters

    /** Rick's hands in other apps (D151); works once the user switched "Rick ekran kontrolü" on in Android's settings. */
    private val hands = AndroidHands(app, letters, launcher = { name -> findLauncherApp(Turkish.normalize(name)) }) { bringToFront() }

    override fun bringToFront() {
        runCatching { (RickScreenAccess.instance ?: app).startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)) }
    }
    override val pcHands: io.github.ahmetdurmus1218.jarvis.core.pc.PcHands get() = hands
    override fun stopHands() = hands.stop()

    override val screenAccess = object : io.github.ahmetdurmus1218.jarvis.ui.ScreenAccess {
        override fun on(): Boolean = RickScreenAccess.instance != null
        override fun openSettings() {
            val it = Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { (activity ?: app).startActivity(it) }
        }
        override fun openAppInfo() {
            val it = Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", app.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { (activity ?: app).startActivity(it) }
        }
        override fun folders(): List<String> = hands.folders().map(hands::folderName)
        override suspend fun addFolder(): Boolean {
            val tree = activity?.pickFolder() ?: return false
            return runCatching { app.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION) }.isSuccess
        }
        override fun removeFolder(index: Int) {
            hands.folders().getOrNull(index)?.let { runCatching { app.contentResolver.releasePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        }
    }

    override val voiceEar: io.github.ahmetdurmus1218.jarvis.ui.VoiceEar = AndroidVoiceEar(models, io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry.bundled)
    override val voiceCloner: io.github.ahmetdurmus1218.jarvis.ui.VoiceCloner = AndroidVoiceCloner(
        io.github.ahmetdurmus1218.jarvis.voiceclone.LearnedVoice(
            java.io.File(app.filesDir, "models"), java.io.File(app.noBackupFilesDir, "learned-voice.bin"),
            seal = { cipher.encrypt(it) }, open = { cipher.decrypt(it) },
            log = { android.util.Log.i("RickClone", it) },
        ),
    ) {
        io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry.bundled.forPlatform(io.github.ahmetdurmus1218.jarvis.core.models.Platform.ANDROID)
            .filter { it.group == io.github.ahmetdurmus1218.jarvis.voiceclone.LearnedVoice.GROUP }
            .let { items -> items.isNotEmpty() && items.all(models::isInstalled) }
    }
    override fun diagnosticDevice(): String {
        val info = android.app.ActivityManager.MemoryInfo()
        app.getSystemService(android.app.ActivityManager::class.java)?.getMemoryInfo(info)
        val soc = if (android.os.Build.VERSION.SDK_INT >= 31) android.os.Build.SOC_MODEL else "?"
        return "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} Android=${android.os.Build.VERSION.RELEASE} " +
            "API=${android.os.Build.VERSION.SDK_INT} SoC=$soc CPU=${Runtime.getRuntime().availableProcessors()} RAM_MiB=${info.totalMem / 1048576}"
    }

    override fun chargeMicroAh(): Int? = app.getSystemService(android.os.BatteryManager::class.java)
        ?.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)?.takeIf { it > 0 }

    override fun deviceLoad(): io.github.ahmetdurmus1218.jarvis.ui.DeviceLoad {
        val m = android.app.ActivityManager.MemoryInfo()
        app.getSystemService(android.app.ActivityManager::class.java)?.getMemoryInfo(m)
        val h = runCatching { app.getSystemService(android.os.PowerManager::class.java)?.currentThermalStatus }.getOrNull()
        val battery = app.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
        return io.github.ahmetdurmus1218.jarvis.ui.DeviceLoad(
            m.availMem / 1048576L, m.lowMemory || m.availMem <= m.threshold * 2, h,
            app.getSystemService(android.os.BatteryManager::class.java)?.isCharging == true,
            battery?.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, -1000)?.takeIf { it > -1000 }?.div(10.0)
        )
    }

    override fun batteryPercent(): Int? =
        (app.getSystemService(Context.BATTERY_SERVICE) as? android.os.BatteryManager)?.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }
    override fun lastExits(): List<String> = ExitLog.entries(app)

    override val chipBrain: Boolean by lazy { ChipPhone.supported(app) }
    override val storageBrain: Boolean by lazy { ExpertPhone.supported(app) }
    override fun modelNotice(): String? = AndroidLlm.takeNotice()
    override fun retryModels() = AndroidLlm.tryAgain()

    override fun clearExits() = ExitLog.clear(app)

    override fun memoryUsedMb(): Long = Runtime.getRuntime().let { (it.totalMemory() - it.freeMemory()) / 1_048_576 } +
        android.os.Debug.getNativeHeapAllocatedSize() / 1_048_576
    override fun keepScreenOn(on: Boolean) {
        val act = activity ?: return
        act.runOnUiThread {
            if (on) act.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else act.window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    override val location = AndroidLocation(app) { activity }

    override fun openMapFile(path: String) = io.github.ahmetdurmus1218.jarvis.core.map.FileMapBytes(java.io.File(path))

    override val speechOutput = PiperSpeechOutput(
        models, io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry.bundled, AndroidSpeechOutput(app),
        mediaMuted = {
            (app.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager)
                .getStreamVolume(android.media.AudioManager.STREAM_MUSIC) == 0
        },
        ensureAudible = {
            val am = app.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
            val s = android.media.AudioManager.STREAM_MUSIC
            runCatching {
                if (am.getStreamVolume(s) == 0) {
                    am.setStreamVolume(s, maxOf(1, am.getStreamMaxVolume(s) * 2 / 5), 0)
                    "🔊 Medya sesi tamamen kısıktı; cevabımı duyabilmeniz için biraz açtım."
                } else null
            }.getOrNull()
        },
        audioFocus = { take -> speechFocus.set(take) },
        // Two threads like the other voices: the language model keeps the other cores while Rick speaks.
        openYazgi = { folder -> YazgiFiles.open(app.assets, folder, threads = 2) },
    ).also { it.warmUp() }

    /** Lowers other apps' music while Rick speaks and gives the focus back afterwards. */
    private val speechFocus = object {
        private val am = app.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        private val request = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(
                android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            ).build()
        fun set(take: Boolean) {
            runCatching { if (take) am.requestAudioFocus(request) else am.abandonAudioFocusRequest(request) }
        }
    }

    override fun freeStorageBytes(): Long = runCatching { StatFs(app.filesDir.absolutePath).availableBytes }.getOrDefault(0L)

    override fun deviceInfo(): DeviceInfo {
        val am = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val free = StatFs(app.filesDir.absolutePath).availableBytes
        val notes = buildList {
            if (!SpeechInputCheck.onDevice(app)) add("Cihaz içi ses tanıma bulunamadı; yazarak kullanabilirsiniz.")
            val ramGb = mi.totalMem / 1_073_741_824.0
            add(if (ramGb >= 11.5) "Önerilen model: Gemma 4 E4B" else "RAM 12 GB'tan az: Gemma 4 E2B önerilir")
        }
        return DeviceInfo("${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}", mi.totalMem / 1_073_741_824.0, free, notes)
    }

    override val approver = object : Approver {
        // BiometricPrompt must be created and shown on the main thread; downloads call this from a
        // background scope (they outlive the screen that started them).
        override suspend fun confirm(title: String, subtitle: String): ApprovalResult = withContext(Dispatchers.Main) {
            confirmOnMain(title, subtitle)
        }

        private suspend fun confirmOnMain(title: String, subtitle: String): ApprovalResult {
            // Asked from the floating Rick: open Rick's window for the fingerprint / PIN.
            if (activity == null) {
                runCatching { app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)) }
                repeat(50) { if (activity == null) kotlinx.coroutines.delay(100) }
                kotlinx.coroutines.delay(400)
            }
            val act = activity ?: return ApprovalResult.Rejected("Uygulama ön planda değil")
            val allowed = BIOMETRIC_STRONG or DEVICE_CREDENTIAL
            if (BiometricManager.from(act).canAuthenticate(allowed) != BiometricManager.BIOMETRIC_SUCCESS) {
                return ApprovalResult.Rejected("Ekran kilidi (PIN/desen/parmak izi) ayarlı değil. Güvenlik için onay verilemiyor.")
            }
            return suspendCancellableCoroutine { cont ->
                val prompt = BiometricPrompt(act, ContextCompat.getMainExecutor(act), object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        if (cont.isActive) cont.resume(ApprovalResult.Approved(ApprovalMethod.BIOMETRIC))
                    }
                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        if (cont.isActive) cont.resume(ApprovalResult.Rejected(errString.toString()))
                    }
                })
                prompt.authenticate(
                    BiometricPrompt.PromptInfo.Builder()
                        .setTitle(title)
                        .setSubtitle(subtitle)
                        .setAllowedAuthenticators(allowed)
                        .setConfirmationRequired(true)
                        .build(),
                )
                cont.invokeOnCancellation { prompt.cancelAuthentication() }
            }
        }
    }

    override suspend fun execute(command: QuickCommand): String? = when (command) {
        is QuickCommand.SetAlarm -> start(
            Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_HOUR, command.hour)
                .putExtra(AlarmClock.EXTRA_MINUTES, command.minute)
                .putExtra(AlarmClock.EXTRA_MESSAGE, command.label ?: "Rick")
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true),
            "Saat uygulaması bulunamadı",
        )
        is QuickCommand.StartTimer -> start(
            Intent(AlarmClock.ACTION_SET_TIMER)
                .putExtra(AlarmClock.EXTRA_LENGTH, command.seconds)
                .putExtra(AlarmClock.EXTRA_MESSAGE, command.label ?: "Rick")
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true),
            "Zamanlayıcı uygulaması bulunamadı",
        )
        is QuickCommand.OpenApp -> openApp(command.appName)
        // Locked phone: only harmless actions (torch, volume, media, battery); nothing that reaches a person or an app.
        is QuickCommand.Device -> if (locked() && !io.github.ahmetdurmus1218.jarvis.core.device.LockPolicy.allowedWhileLocked(command.action)) {
            io.github.ahmetdurmus1218.jarvis.core.device.LockPolicy.LOCKED
        } else device(command.action)
        else -> null
    }

    /**
     * The phone itself, with plain system calls and Intents. "… ara" places the call (CALL_PHONE);
     * messages are only prepared in the composer and the user presses send (no SEND_SMS).
     */
    private suspend fun device(a: DeviceAction): String? = try {
        val audio = app.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        when (a) {
            is DeviceAction.Torch -> {
                val cm = app.getSystemService(Context.CAMERA_SERVICE) as android.hardware.camera2.CameraManager
                val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
                if (id == null) io.github.ahmetdurmus1218.jarvis.core.assistant.Cannot.because("bu telefonda fener yok") else { cm.setTorchMode(id, a.on); null }
            }
            is DeviceAction.Volume -> {
                val s = android.media.AudioManager.STREAM_MUSIC
                val ui = android.media.AudioManager.FLAG_SHOW_UI
                when (a.change) {
                    VolumeChange.UP -> repeat(2) { audio.adjustStreamVolume(s, android.media.AudioManager.ADJUST_RAISE, if (it == 1) ui else 0) }
                    VolumeChange.DOWN -> repeat(2) { audio.adjustStreamVolume(s, android.media.AudioManager.ADJUST_LOWER, if (it == 1) ui else 0) }
                    VolumeChange.MUTE -> audio.adjustStreamVolume(s, android.media.AudioManager.ADJUST_MUTE, ui)
                    VolumeChange.MAX -> {
                        audio.adjustStreamVolume(s, android.media.AudioManager.ADJUST_UNMUTE, 0)
                        audio.setStreamVolume(s, audio.getStreamMaxVolume(s), ui)
                    }
                    VolumeChange.SILENT_PHONE -> audio.ringerMode = android.media.AudioManager.RINGER_MODE_VIBRATE
                }
                null
            }
            is DeviceAction.Media -> {
                val code = when (a.key) {
                    MediaKey.PLAY -> android.view.KeyEvent.KEYCODE_MEDIA_PLAY
                    MediaKey.PAUSE -> android.view.KeyEvent.KEYCODE_MEDIA_PAUSE
                    MediaKey.NEXT -> android.view.KeyEvent.KEYCODE_MEDIA_NEXT
                    MediaKey.PREVIOUS -> android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS
                }
                audio.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, code))
                audio.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, code))
                if (a.key == MediaKey.PLAY && !audio.isMusicActive) {
                    kotlinx.coroutines.delay(700)
                    // Nothing was paused to resume: open the music app instead.
                    if (!audio.isMusicActive) openApp("muzik")?.let { "Çalan bir şey yoktu; müzik uygulaması açılamadı." } ?: "Müzik uygulamasını açtım; bir şarkı seçin."
                    else null
                } else null
            }
            is DeviceAction.Panel -> start(
                Intent(
                    when (a.panel) {
                        SettingsPanel.WIFI -> Settings.Panel.ACTION_WIFI
                        SettingsPanel.INTERNET -> Settings.Panel.ACTION_INTERNET_CONNECTIVITY
                        SettingsPanel.SOUND -> Settings.Panel.ACTION_VOLUME
                        SettingsPanel.BLUETOOTH -> Settings.ACTION_BLUETOOTH_SETTINGS
                        SettingsPanel.LOCATION -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
                        SettingsPanel.AIRPLANE -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
                        SettingsPanel.DISPLAY -> Settings.ACTION_DISPLAY_SETTINGS
                        SettingsPanel.BATTERY_SAVER -> Settings.ACTION_BATTERY_SAVER_SETTINGS
                        SettingsPanel.DND -> "android.settings.ZEN_MODE_SETTINGS"
                    },
                ),
                "Bu ayar ekranı bu telefonda yok",
            )
            DeviceAction.Battery -> batteryPercent()?.let { p ->
                val charging = (app.getSystemService(Context.BATTERY_SERVICE) as? android.os.BatteryManager)?.isCharging == true
                "Pil yüzde $p" + if (charging) ", şarj oluyor." else "."
            } ?: io.github.ahmetdurmus1218.jarvis.core.assistant.Cannot.because("pil durumu okunamadı")
            is DeviceAction.Call -> call(a.target)
            is DeviceAction.Message -> draft(PhoneTask.Draft(false, a.target, a.text))
            is DeviceAction.Navigate -> start(
                Intent(Intent.ACTION_VIEW, android.net.Uri.parse("geo:0,0?q=" + android.net.Uri.encode(a.place))),
                "Harita uygulaması bulunamadı",
            )
            is DeviceAction.OpenIn -> openIn(a)
            is DeviceAction.OpenSite -> openSite(a)
            is DeviceAction.Share -> {
                val text = a.text?.takeIf { it.isNotBlank() } ?: return Cannot.because("paylaşacak bir cevabım henüz yok")
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                start(Intent.createChooser(send, "Rick'in cevabını paylaş"), "paylaşma ekranı açılamadı")
            }
            is DeviceAction.ShowNumber -> showNumber(a)
        }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: SecurityException) {
        io.github.ahmetdurmus1218.jarvis.core.assistant.Cannot.because(io.github.ahmetdurmus1218.jarvis.core.assistant.Cannot.Why.NO_PERMISSION)
    } catch (e: Exception) {
        io.github.ahmetdurmus1218.jarvis.core.assistant.Cannot.because(e)
    }

    /**
     * A web site or a booking page: an installed app of that exact name first (Booking, Trendyol), else
     * the browser with the address or a web search. The browser goes online by itself; Rick (no
     * INTERNET permission) sends nothing, and the user books or buys there.
     */
    /** Reads the phone book on the phone only; the number is shown in the chat, nothing leaves the phone. */
    private suspend fun showNumber(a: DeviceAction.ShowNumber): String {
        val hits = (contactsFor(a.name, false) ?: return Cannot.because(Cannot.Why.NO_PERMISSION)) +
            (a.alt?.let { contactsFor(it, false) }.orEmpty())
        val found = hits.distinctBy { it.second.filter(Char::isDigit) }.take(5)
        if (found.isEmpty()) return Cannot.because("rehberde ${a.name} adında bir kişi bulamadım")
        return found.joinToString("\n") { (name, number) -> "$name: $number" }
    }

    private fun openSite(a: DeviceAction.OpenSite): String? {
        if (a.domain == null) findLauncherApp(Turkish.normalize(a.site), exact = true)?.let { return start(it, "\"${a.site}\" açılamadı") }
        val view = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(a.webUrl())).addCategory(Intent.CATEGORY_BROWSABLE)
        return start(view, "tarayıcı uygulaması bulunamadı")
    }

    /**
     * Hands a search to YouTube / YouTube Music / Spotify / the browser with a plain Intent. That
     * app goes online by itself; Rick (no INTERNET permission) sends nothing. Music apps that
     * support "play from search" start playing at once; YouTube shows its results.
     */
    private fun openIn(a: DeviceAction.OpenIn): String? {
        fun installed(pkg: String) = app.packageManager.getLaunchIntentForPackage(pkg) != null
        fun installedFor(i: Intent) = i.`package`?.let { installed(it) } ?: true
        fun playFromSearch(pkg: String) = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
            .setPackage(pkg)
            .putExtra(android.app.SearchManager.QUERY, a.query)
            .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
        val youtubeSearch = Intent(Intent.ACTION_SEARCH).setPackage(YOUTUBE).putExtra(android.app.SearchManager.QUERY, a.query)
        fun resolves(i: Intent) = runCatching { app.packageManager.queryIntentActivities(i, 0).isNotEmpty() }.getOrDefault(false)
        // "Play X on YouTube": YouTube's own play-from-search when this version offers it (it starts the
        // video); otherwise its search page, where the user picks the result.
        val youtubePlay = playFromSearch(YOUTUBE).takeIf { resolves(it) }
        val first: Intent? = when (a.app) {
            OutsideApp.YOUTUBE -> youtubePlay ?: youtubeSearch
            OutsideApp.YOUTUBE_MUSIC -> playFromSearch(YOUTUBE_MUSIC)
            OutsideApp.SPOTIFY -> playFromSearch(SPOTIFY)
            OutsideApp.MUSIC -> when {
                installed(YOUTUBE_MUSIC) -> playFromSearch(YOUTUBE_MUSIC)
                installed(SPOTIFY) -> playFromSearch(SPOTIFY)
                else -> youtubePlay ?: youtubeSearch
            }
            OutsideApp.GOOGLE -> null
        }
        // The app itself when it is there (an empty error means it opened); else the same search on the web.
        if (first != null && installedFor(first) && start(first, "-") == null) {
            return if (first === youtubeSearch) {
                "YouTube'da \"${a.query}\" aramasını açtım; bu YouTube sürümü doğrudan oynatmaya izin vermiyor. " +
                    "Videoya dokunun ya da el kontrolü açıksa 🤏 ile seçin."
            } else null
        }
        return start(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(a.app.webUrl(a.query))), "Bu telefonda ${a.app.label} da tarayıcı da bulunamadı")
    }

    /**
     * Calls [target] (digits, or a contact name as said). The user's own "… ara" is the consent, as
     * with any phone assistant; the number is dialled with CALL_PHONE, asked for once. Without that
     * permission the dialer opens with the number and the user presses call.
     */
    private suspend fun call(target: String): String? {
        val (name, number) = chooseRecipient(target, false) ?: return "Arama iptal edildi."
        if (!confirmTask("Telefon", "$name · $number\nArama isteğini onaylıyor musunuz?")) return "Arama iptal edildi."
        val uri = android.net.Uri.parse("tel:" + android.net.Uri.encode(number))
        // A misheard number must not cost money or ring a stranger: contacts are called, an unknown
        // number only opens the dialer (the user presses call), paid / short service numbers are refused.
        when (io.github.ahmetdurmus1218.jarvis.core.device.CallSafety.kind(number, fromContacts = name != number)) {
            io.github.ahmetdurmus1218.jarvis.core.device.CallSafety.Kind.PAID ->
                return "$number ücretli ya da kısa bir servis numarası; güvenlik için onu ben aramıyorum. İsterseniz kendiniz çevirin."
            io.github.ahmetdurmus1218.jarvis.core.device.CallSafety.Kind.EMERGENCY ->
                return start(Intent(Intent.ACTION_DIAL, uri), "Telefon uygulaması bulunamadı") ?: "$number numarasını çevirdim; aramak için yeşil tuşa basın."
            io.github.ahmetdurmus1218.jarvis.core.device.CallSafety.Kind.UNKNOWN_NUMBER ->
                return start(Intent(Intent.ACTION_DIAL, uri), "Telefon uygulaması bulunamadı") ?: "$number rehberinizde yok; numarayı çevirdim, doğruysa yeşil tuşa basın."
            io.github.ahmetdurmus1218.jarvis.core.device.CallSafety.Kind.CONTACT -> {}
        }
        val mayCall = ContextCompat.checkSelfPermission(app, android.Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED ||
            activity?.ensurePermission(android.Manifest.permission.CALL_PHONE) == true
        if (mayCall) {
            start(Intent(Intent.ACTION_CALL, uri), "Telefon uygulaması bulunamadı")?.let { return it }
            return "Arama isteğini Telefon uygulamasına ilettim."
        }
        return start(Intent(Intent.ACTION_DIAL, uri), "Telefon uygulaması bulunamadı")
            ?: "Arama izni verilmedi; $name numarasını çevirdim, aramak için yeşil tuşa basın."
    }

    private suspend fun askField(title: String, initial: String = ""): String? = withContext(Dispatchers.Main) {
        val act = activity ?: return@withContext null
        if (act.isDestroyed || act.isFinishing || locked()) return@withContext null
        suspendCancellableCoroutine { cont ->
            val field = android.widget.EditText(act).apply { setText(initial) }
            val dialog = android.app.AlertDialog.Builder(act).setTitle(title).setView(field)
                .setNegativeButton("Vazgeç", null)
                .setPositiveButton("Devam") { _, _ ->
                    if (cont.isActive) cont.resume(field.text.toString().trim().ifEmpty { null })
                }.show()
            dialog.setOnDismissListener { if (cont.isActive) cont.resume(null) }
            cont.invokeOnCancellation { act.runOnUiThread { dialog.dismiss() } }
        }
    }

    private suspend fun chooseRecipient(input: String?, mail: Boolean): Pair<String, String>? {
        var target = input.orEmpty()
        val prompt = if (mail) "Kime? Ad veya e-posta adresi" else "Kime? Ad veya telefon numarası"
        while (true) {
            if (target.isBlank()) target = askField(prompt) ?: return null
            val bare = target.substringBefore('’').substringBefore('\'')
            if (mail && android.util.Patterns.EMAIL_ADDRESS.matcher(bare).matches()) return bare to bare
            val number = bare.replace(Regex("""[ ()-]"""), "")
            if (!mail && number.matches(Regex("""\+?[0-9]{5,15}"""))) return bare to number
            val matches = contactsFor(target, mail)
            if (!matches.isNullOrEmpty()) {
                val i = draftChoice("Hangisi?", matches.map { (name, value) -> "$name · $value" }) ?: return null
                return matches[i]
            }
            target = askField((if (matches == null) "Rehber izni yok. " else "Eşleşme yok. ") + prompt) ?: return null
        }
    }

    private suspend fun confirmTask(title: String, preview: String, button: String = "Onayla"): Boolean =
        draftChoice(title, emptyList(), preview, button) != null && !locked()

    private suspend fun draft(task: PhoneTask.Draft): String {
        val cancel = "Taslak açılmadı."
        val (name, address) = chooseRecipient(task.target, task.mail) ?: return cancel
        val body = task.body.ifBlank { askField("Ne yazayım?") ?: return cancel }
        val account = if (task.mail) {
            val choice = draftChoice("Gönderen hesabı", listOf("Gmail'de seçeceğim", "Hesap adresini önizlemeye yaz")) ?: return cancel
            val hint = if (choice == 1) askField("Hangi hesabı kullanmak istiyorsunuz?") ?: return cancel else ""
            "Gönderen tercihi: $hint\nHesabı Gmail'de siz seçip doğrulayın.\n"
        } else ""
        if (!confirmTask(task.kind + " taslağı", "Alıcı: $name · $address\n$account\n$body\n\nGönder tuşuna siz basacaksınız.", "Taslağı aç")) return cancel
        val intent = if (task.whatsApp) {
            // WhatsApp's own link opens the chat with the text typed in; nothing is sent until the user presses send.
            val phone = PhoneTask.whatsAppNumber(address)
                ?: return Cannot.because("WhatsApp'ın kabul edeceği bir numara $name için bulunamadı")
            Intent(Intent.ACTION_VIEW, android.net.Uri.parse("whatsapp://send?phone=$phone&text=" + android.net.Uri.encode(body)))
        } else if (task.mail) {
            Intent(Intent.ACTION_SENDTO, android.net.Uri.parse("mailto:" + android.net.Uri.encode(address) + "?body=" + android.net.Uri.encode(body)))
                .setPackage("com.google.android.gm").putExtra(Intent.EXTRA_TEXT, body)
        } else Intent(Intent.ACTION_SENDTO, android.net.Uri.fromParts("smsto", address, null)).putExtra("sms_body", body)
        val notFound = if (task.whatsApp) "WhatsApp bu telefonda yüklü değil" else "taslak uygulaması açılamadı"
        return start(intent, notFound) ?: "Taslak ekranını açtım. Gönderme işlemi sizde."
    }

    override suspend fun runPhoneTask(task: PhoneTask, applyNote: (TodoAction) -> String): String {
        val cancel = "İşlem yapılmadı."
        if (locked()) return "Önce telefonun kilidini açın."
        return when (task) {
            PhoneTask.Unsupported -> "Bu işlemi desteklemiyorum. İşlem yapılmadı."
            is PhoneTask.Draft -> draft(task)
            is PhoneTask.Note -> {
                val original = task.action
                val action = if (original is TodoAction.Add && original.text.isBlank()) {
                    TodoAction.Add(askField("Neyi not alayım?") ?: return cancel)
                } else original
                if (action == TodoAction.List) return applyNote(action)
                val preview = when (action) {
                    is TodoAction.Add -> "Listeye ekle\n" + action.text
                    is TodoAction.Done -> "Tamamlandı olarak işaretle\n" + action.text
                    else -> "Tamamlananları sil"
                }
                if (confirmTask("Yapılacaklar", preview)) applyNote(action) else cancel
            }
            is PhoneTask.Timer -> {
                if (!confirmTask("Zamanlayıcı", task.seconds.toString() + " saniye" + task.label?.let { "\n$it" }.orEmpty())) return cancel
                execute(QuickCommand.StartTimer(task.seconds, task.label)) ?: "Zamanlayıcı isteğini Saat uygulamasına ilettim."
            }
            is PhoneTask.Alarm -> {
                val time = task.time
                val at = when {
                    time == null -> askField("Alarm saati (SS:dd)")?.let { runCatching { java.time.LocalTime.parse(it) }.getOrNull() }
                    task.ambiguous -> {
                        val options = listOf(time.hour % 12, time.hour % 12 + 12).map { java.time.LocalTime.of(it, time.minute) }
                        options[draftChoice("Hangi saat?", options.map { it.toString() }) ?: return cancel]
                    }
                    else -> java.time.LocalTime.of(time.hour, time.minute)
                } ?: return "Saat belirlenmedi. Alarm kurulmadı."
                fun nextDate(): java.time.LocalDate {
                    val now = java.time.LocalDateTime.now()
                    return now.toLocalDate().plusDays(if (at > now.toLocalTime()) 0L else 1L)
                }
                val date = nextDate()
                val requested = task.dayOffset?.let { java.time.LocalDate.now().plusDays(it.toLong()) }
                if (requested != null && requested != date) {
                    return "Saat uygulaması bu saati $date için kurabilir. İstediğiniz tarihle uyuşmadığı için alarm isteği iletilmedi."
                }
                if (!confirmTask("Alarm", "$date $at için Saat uygulamasına ilet")) return cancel
                if (nextDate() != date) return "Saat geçti. Alarm isteği iletilmedi."
                execute(QuickCommand.SetAlarm(at.hour, at.minute)) ?: "İsteği Saat uygulamasına ilettim. Alarmı oradan kontrol edin."
            }
            is PhoneTask.Calendar -> {
                val title = askField("Etkinlik adı") ?: return cancel
                val date = askField("Tarih (YYYY-AA-GG)\n" + task.request) ?: return cancel
                val time = askField("Saat (SS:dd)") ?: return cancel
                val local = runCatching { java.time.LocalDateTime.parse(date + "T" + time) }.getOrNull()
                    ?: return "Tarih veya saat geçersiz. Etkinlik eklenmedi."
                val zone = java.time.ZoneId.systemDefault()
                if (zone.rules.getValidOffsets(local).size != 1) return "Bu saat belirsiz veya geçersiz. Etkinlik eklenmedi."
                val at = local.atZone(zone)
                if (!confirmTask("Takvim", "$title\n$date $time · $zone\nTakvim'de kaydı siz tamamlayın.", "Takvimi aç")) return cancel
                val intent = Intent(Intent.ACTION_INSERT, android.provider.CalendarContract.Events.CONTENT_URI)
                    .putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME, at.toInstant().toEpochMilli())
                    .putExtra(android.provider.CalendarContract.Events.TITLE, title)
                start(intent, "Takvim açılamadı.") ?: "Takvim düzenleyicisini açtım. Kaydet tuşuna siz basın."
            }
        }
    }

    private suspend fun draftChoice(title: String, choices: List<String>, preview: String? = null, button: String = "Onayla"): Int? =
        withContext(Dispatchers.Main) {
            val act = activity ?: return@withContext null
            if (act.isFinishing || act.isDestroyed || locked()) return@withContext null
            suspendCancellableCoroutine { cont ->
                val builder = android.app.AlertDialog.Builder(act).setTitle(title)
                    .setNegativeButton("Vazgeç") { _, _ -> if (cont.isActive) cont.resume(null) }
                    .setOnCancelListener { if (cont.isActive) cont.resume(null) }
                if (preview != null) {
                    builder.setMessage(preview).setPositiveButton(button) { _, _ ->
                        if (cont.isActive) cont.resume(0)
                    }
                } else {
                    builder.setItems(choices.toTypedArray()) { _, which ->
                        if (cont.isActive) cont.resume(which)
                    }
                }
                val dialog = builder.show()
                dialog.setOnDismissListener { if (cont.isActive) cont.resume(null) }
                cont.invokeOnCancellation { act.runOnUiThread { dialog.dismiss() } }
            }
        }

    private suspend fun contactsFor(said: String, mail: Boolean): List<Pair<String, String>>? {
        val granted = ContextCompat.checkSelfPermission(app, android.Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED ||
            activity?.ensurePermission(android.Manifest.permission.READ_CONTACTS) == true
        if (!granted) return null
        return withContext(Dispatchers.IO) {
            val phone = if (mail) android.provider.ContactsContract.CommonDataKinds.Email.CONTENT_URI
                else android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI
            val cols = arrayOf(
                android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                if (mail) android.provider.ContactsContract.CommonDataKinds.Email.ADDRESS else android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER,
            )
            val all = mutableListOf<Pair<String, String>>()
            app.contentResolver.query(phone, cols, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val n = c.getString(0) ?: continue
                    val num = c.getString(1) ?: continue
                    all += n to num
                }
            }
            io.github.ahmetdurmus1218.jarvis.core.device.DeviceCommands.findContacts(said, all)
        }
    }

    /** Starts [intent] from Rick's window, or (the floating Rick, no window) from the app itself. */
    private fun start(intent: Intent, notFound: String): String? {
        val ctx: Context = activity ?: app
        if (ctx !== activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            ctx.startActivity(intent)
            null
        } catch (_: ActivityNotFoundException) {
            io.github.ahmetdurmus1218.jarvis.core.assistant.Cannot.because(notFound)
        } catch (e: SecurityException) {
            io.github.ahmetdurmus1218.jarvis.core.assistant.Cannot.because(io.github.ahmetdurmus1218.jarvis.core.assistant.Cannot.Why.NO_PERMISSION)
        }
    }

    private companion object Packages {

        const val YOUTUBE = "com.google.android.youtube"
        const val YOUTUBE_MUSIC = "com.google.android.apps.youtube.music"
        const val SPOTIFY = "com.spotify.music"
    }

    private fun categoryIntent(category: String) = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, category)

    /** Opens apps with plain Intents only. Phone/SMS/contacts need an extra confirmation. */
    private suspend fun openApp(name: String): String? {
        val n = Turkish.normalize(name)
        val risky = setOf("telefon", "arama", "rehber", "kisiler", "mesajlar", "mesaj", "sms")
        if (n in risky) {
            val ok = approver.confirm("$name açılsın mı?", "Arama/mesaj uygulamaları için onay gerekir")
            if (ok !is ApprovalResult.Approved) return io.github.ahmetdurmus1218.jarvis.core.assistant.Cannot.because(io.github.ahmetdurmus1218.jarvis.core.assistant.Cannot.Why.DECLINED)
        }
        val intent = when (n) {
            "kamera", "fotograf makinesi" -> Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
            "ayarlar" -> Intent(Settings.ACTION_SETTINGS)
            "takvim" -> categoryIntent(Intent.CATEGORY_APP_CALENDAR)
            "galeri", "fotograflar", "resimler" -> categoryIntent(Intent.CATEGORY_APP_GALLERY)
            "harita", "haritalar" -> categoryIntent(Intent.CATEGORY_APP_MAPS)
            "hesap makinesi" -> categoryIntent(Intent.CATEGORY_APP_CALCULATOR)
            "muzik", "muzig", "muzikler" -> categoryIntent(Intent.CATEGORY_APP_MUSIC)
            "tarayici" -> categoryIntent(Intent.CATEGORY_APP_BROWSER)
            "e posta", "eposta", "posta" -> categoryIntent(Intent.CATEGORY_APP_EMAIL)
            "saat", "alarm", "alarmlar" -> Intent(AlarmClock.ACTION_SHOW_ALARMS)
            "telefon", "arama" -> Intent(Intent.ACTION_DIAL)
            "rehber", "kisiler" -> categoryIntent(Intent.CATEGORY_APP_CONTACTS)
            "mesajlar", "mesaj", "sms" -> categoryIntent(Intent.CATEGORY_APP_MESSAGING)
            else -> findLauncherApp(n)
        } ?: return io.github.ahmetdurmus1218.jarvis.core.assistant.Cannot.because("telefonda \"$name\" adında bir uygulama bulamadım")
        return start(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), "\"$name\" açılamadı")
    }

    private fun findLauncherApp(normalizedName: String, exact: Boolean = false): Intent? {
        val pm = app.packageManager
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = if (Build.VERSION.SDK_INT >= 33) {
            pm.queryIntentActivities(main, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(main, 0)
        }
        val match = apps.firstOrNull { Turkish.normalize(it.loadLabel(pm).toString()) == normalizedName }
            ?: apps.takeUnless { exact }?.firstOrNull { Turkish.normalize(it.loadLabel(pm).toString()).contains(normalizedName) }
            ?: return null
        return pm.getLaunchIntentForPackage(match.activityInfo.packageName)
    }
}

object SpeechInputCheck {
    fun onDevice(context: Context) = android.speech.SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
}

/** Lets suspend code wait for an Activity result. */
class PendingResult<T> {
    private var deferred: CompletableDeferred<T>? = null
    suspend fun await(start: () -> Unit): T {
        val d = CompletableDeferred<T>()
        deferred = d
        start()
        return d.await()
    }
    fun complete(value: T) {
        deferred?.complete(value)
        deferred = null
    }
}

/** Zemberek is loaded this long after start (D129). */
private const val ZEMBEREK_AFTER_MS = 25_000L
