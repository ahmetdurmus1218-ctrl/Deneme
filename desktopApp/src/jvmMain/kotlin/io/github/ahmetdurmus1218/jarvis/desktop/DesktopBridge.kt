package io.github.ahmetdurmus1218.jarvis.desktop

import androidx.compose.ui.graphics.toComposeImageBitmap
import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.Platform
import io.github.ahmetdurmus1218.jarvis.core.router.QuickCommand
import io.github.ahmetdurmus1218.jarvis.desktop.kapi.DesktopKapi
import io.github.ahmetdurmus1218.jarvis.ui.AppFiles
import io.github.ahmetdurmus1218.jarvis.ui.ApprovalMethod
import io.github.ahmetdurmus1218.jarvis.ui.ApprovalResult
import io.github.ahmetdurmus1218.jarvis.ui.Approver
import io.github.ahmetdurmus1218.jarvis.ui.DeviceInfo
import io.github.ahmetdurmus1218.jarvis.ui.ImportOutcome
import io.github.ahmetdurmus1218.jarvis.ui.ModelStorage
import io.github.ahmetdurmus1218.jarvis.ui.PlatformBridge
import io.github.ahmetdurmus1218.jarvis.ui.SpeechInput
import io.github.ahmetdurmus1218.jarvis.ui.SpeechOutput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.lang.management.ManagementFactory
import javax.swing.JOptionPane
import javax.swing.SwingUtilities
import kotlin.coroutines.resume

class DesktopFiles(private val dir: File) : AppFiles {
    init { dir.mkdirs() }
    override fun read(name: String): String? = File(dir, name).takeIf { it.isFile }?.readText()
    override fun write(name: String, text: String) {
        val tmp = File(dir, "$name.tmp")
        tmp.writeText(text)
        val target = File(dir, name)
        if (!tmp.renameTo(target)) {
            target.delete()
            tmp.renameTo(target)
        }
    }
    override fun append(name: String, line: String) = File(dir, name).appendText(line + "\n")
}

/**
 * Windows SAPI voice through PowerShell (System.Speech), used only if a Turkish (tr-TR) voice is
 * installed. The text goes through stdin, never through the command line. Used until Piper is installed.
 */
class WindowsSapiSpeech : SpeechOutput {
    override val engineName = "Windows konuşma (SAPI, tr-TR)"
    @Volatile private var current: Process? = null

    override suspend fun speak(text: String, rate: Float) = withContext(Dispatchers.IO) {
        val sapiRate = ((rate - 1f) * 10f).toInt().coerceIn(-10, 10)
        val script = "Add-Type -AssemblyName System.Speech; " +
            "\$s = New-Object System.Speech.Synthesis.SpeechSynthesizer; " +
            "\$v = \$s.GetInstalledVoices() | Where-Object { \$_.VoiceInfo.Culture.Name -eq 'tr-TR' } | Select-Object -First 1; " +
            "if (-not \$v) { exit 3 }; \$s.SelectVoice(\$v.VoiceInfo.Name); \$s.Rate = $sapiRate; " +
            "[Console]::InputEncoding = [Text.Encoding]::UTF8; \$s.Speak([Console]::In.ReadToEnd())"
        val p = ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-Command", script)
            .redirectErrorStream(true)
            .start()
        current = p
        p.outputStream.bufferedWriter(Charsets.UTF_8).use { it.write(io.github.ahmetdurmus1218.jarvis.core.tts.SpokenTurkish.of(text)) }
        p.inputStream.readBytes()
        p.waitFor()
        current = null
    }

    /** Speech into a WAV of Rick's own temp folder, read back; English voices for dubbing into English (D100). */
    override suspend fun record(text: String, rate: Float, english: Boolean, speaker: Int): io.github.ahmetdurmus1218.jarvis.ui.Recorded? = withContext(Dispatchers.IO) {
        val culture = if (english) "en-US" else "tr-TR"
        val dir = kotlin.io.path.createTempDirectory("rick-sapi").toFile()
        try {
            val wav = File(dir, "s.wav")
            val sapiRate = ((rate - 1f) * 10f).toInt().coerceIn(-10, 10)
            val path = io.github.ahmetdurmus1218.jarvis.desktop.firewall.WindowsFirewall.quote(wav.absolutePath)
            // Another person in a dub (D118) gets the next installed voice of the language.
            val pick = (speaker - 1).coerceAtLeast(0)
            val script = "Add-Type -AssemblyName System.Speech; " +
                "\$s = New-Object System.Speech.Synthesis.SpeechSynthesizer; " +
                "\$all = @(\$s.GetInstalledVoices() | Where-Object { \$_.VoiceInfo.Culture.Name -eq '$culture' }); " +
                "if (\$all.Count -eq 0) { exit 3 }; \$v = \$all[$pick % \$all.Count]; " +
                "\$s.SelectVoice(\$v.VoiceInfo.Name); \$s.Rate = $sapiRate; " +
                "\$f = New-Object System.Speech.AudioFormat.SpeechAudioFormatInfo(22050, [System.Speech.AudioFormat.AudioBitsPerSample]::Sixteen, [System.Speech.AudioFormat.AudioChannel]::Mono); " +
                "\$s.SetOutputToWaveFile($path, \$f); " +
                "[Console]::InputEncoding = [Text.Encoding]::UTF8; \$s.Speak([Console]::In.ReadToEnd()); \$s.Dispose(); " +
                "Write-Output \$v.VoiceInfo.Name"
            val p = ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-Command", script)
                .redirectErrorStream(true).start()
            p.outputStream.bufferedWriter(Charsets.UTF_8).use { it.write(text) }
            val name = p.inputStream.bufferedReader().readText().trim().lines().lastOrNull().orEmpty()
            if (p.waitFor() != 0 || !wav.isFile) return@withContext null
            val (samples, sr) = io.github.ahmetdurmus1218.jarvis.core.media.Wav16.read(wav.readBytes()) ?: return@withContext null
            io.github.ahmetdurmus1218.jarvis.ui.Recorded(samples, sr, "Windows · $name")
        } catch (e: Exception) {
            null
        } finally {
            dir.deleteRecursively()
        }
    }

    override fun stop() {
        current?.destroy()
        current = null
    }

    companion object {
        fun availableOrNull(): SpeechOutput? =
            if (System.getProperty("os.name").orEmpty().startsWith("Windows")) WindowsSapiSpeech() else null
    }
}

class DesktopBridge(override val appVersion: String) : PlatformBridge {
    private val root = dataDir()
    private val partial = File(root, "models/.partial")
    override val platform = Platform.DESKTOP

    // Turkish word roots for document search (D122), loaded on a background thread.
    init { io.github.ahmetdurmus1218.jarvis.core.text.ZemberekWords.installInBackground() }

    // Phone ↔ PC link (D58): tones out of the PC's speakers, the phone's tones in through micStream.
    override val linkSpeaker: io.github.ahmetdurmus1218.jarvis.ui.LinkSpeaker = DesktopLinkSpeaker()

    override val deviceName: String =
        System.getenv("COMPUTERNAME")?.takeIf { it.isNotBlank() }
            ?: runCatching { java.net.InetAddress.getLocalHost().hostName }.getOrNull()?.takeIf { it.isNotBlank() } ?: "PC"

    override fun bundledImage(path: String): androidx.compose.ui.graphics.ImageBitmap? = runCatching {
        DesktopBridge::class.java.classLoader.getResourceAsStream(path)?.use {
            org.jetbrains.skia.Image.makeFromEncoded(it.readBytes()).toComposeImageBitmap()
        }
    }.getOrNull()

    override fun bundledText(path: String): String? =
        runCatching { DesktopBridge::class.java.classLoader.getResourceAsStream(path)?.use { it.readBytes().decodeToString() } }.getOrNull()

    override fun studioSurface(): io.github.ahmetdurmus1218.jarvis.ui.studio.StudioSurface? =
        if (!DesktopStudioSurface.supported()) null
        else DesktopStudioSurface.pageFile(root, bundledText(io.github.ahmetdurmus1218.jarvis.ui.studio.WebStudioSurface.PAGE))?.let(::DesktopStudioSurface)

    /** The workshop's closed box (D90): a loopback-only server and WebView2, started on first use. */
    override val workshopBox: io.github.ahmetdurmus1218.jarvis.ui.workshop.WorkshopBoxPlatform? by lazy {
        runCatching {
            io.github.ahmetdurmus1218.jarvis.desktop.workshop.DesktopBox(
                io.github.ahmetdurmus1218.jarvis.desktop.workshop.BoxServer(), DesktopStudioSurface.supported(),
                io.github.ahmetdurmus1218.jarvis.desktop.workshop.WindowsAppExporter(java.io.File(dataDir(), "Programlar")),
            )
        }.getOrNull()
    }

    override suspend fun saveExport(name: String, mime: String, bytes: ByteArray): String? = DesktopStudioSurface.save(name, bytes)
    override fun decodeImage(bytes: ByteArray, maxSide: Int) = DesktopStudioSurface.decode(bytes, maxSide)
    override val files: AppFiles = DesktopFiles(File(root, "app"))
    override val models: ModelStorage = DesktopModelStorage(File(root, "models"), partial)

    // Meaning search in documents (D124): used once EmbeddingGemma 2's files are installed; word search until then.
    init {
        io.github.ahmetdurmus1218.jarvis.core.knowledge.TextEmbedder.installed =
            GemmaEmbedder(models, io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry.bundled)
    }
    /** Words → a picture: sd.cpp on the graphics card (D71), else ONNX on the CPU (D69). */
    override val media = DesktopMedia(models, File(root, "bin"))

    override suspend fun encodeVideo(jpegFrames: List<ByteArray>, width: Int, height: Int, fps: Int): Triple<String, String, ByteArray>? {
        val file = withContext(Dispatchers.IO) {
            val ff = media.tools()?.ffmpeg ?: return@withContext null
            val dir = java.nio.file.Files.createTempDirectory("rick-clip").toFile()
            try {
                jpegFrames.forEachIndexed { i, frame -> File(dir, "$i.jpg").writeBytes(frame) }
                val out = File(dir, "clip.mp4")
                runMediaProcess(listOf(ff.absolutePath, "-nostdin", "-loglevel", "error", "-protocol_whitelist", "file",
                    "-framerate", fps.toString(), "-i", File(dir, "%d.jpg").absolutePath, "-pix_fmt", "yuv420p",
                    "-c:v", "libx264", "-movflags", "+faststart", out.absolutePath), 3L, java.util.concurrent.TimeUnit.MINUTES)
                out.takeIf { it.length() > 0 }?.readBytes()
            } catch (_: java.io.IOException) { null }
            finally { dir.deleteRecursively() }
        }
        return file?.let { Triple("mp4", "video/mp4", it) } ?: super.encodeVideo(jpegFrames, width, height, fps)
    }
    /** Files the user gives: sound, MP4, subtitles, slides, dubs (D100). */
    override val fileWorks = DesktopFileWorks(
        media, { media.tools() },
        lips = io.github.ahmetdurmus1218.jarvis.desktop.voice.DesktopLipSync(File(root, "models")) { println("RickLips: $it") },
        photoEdit = io.github.ahmetdurmus1218.jarvis.desktop.picture.DesktopPhotoEdit(models, File(root, "bin")),
    )
    override val pictures = io.github.ahmetdurmus1218.jarvis.desktop.picture.DesktopPictures.model(models, File(root, "bin"))
    /** Erase or redraw a painted part of a photo. */
    override val photoFixer = io.github.ahmetdurmus1218.jarvis.desktop.picture.DesktopPictures.fixer(models)
    override val codeReader: io.github.ahmetdurmus1218.jarvis.ui.CodeReader = DesktopCodes
    /** Words → a short clip (D76), on the graphics card. */
    override val videos = io.github.ahmetdurmus1218.jarvis.desktop.picture.DesktopPictures.videos(models, File(root, "bin"))
    override fun decodeBitmap(bytes: ByteArray): androidx.compose.ui.graphics.ImageBitmap? =
        runCatching { org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()
    /** The installed launcher (jpackage sets this); null when run from Gradle or in tests. */
    private val appExe: File? = System.getProperty("jpackage.app-path")?.let(::File)?.takeIf { it.isFile }
    private val kapiExe: File? = appExe?.let { File(it.parentFile, "rick-kapi.exe") }?.takeIf { it.isFile }
    /** The screen helper next to the launcher (D150); while developing and in tests, the one RICK_HANDS_EXE names. */
    private val handsExe: File? = (appExe?.let { File(it.parentFile, "rick-eller.exe") } ?: System.getenv("RICK_HANDS_EXE")?.takeIf { it.isNotBlank() }?.let(::File))?.takeIf { it.isFile }
    private val handsProcess = io.github.ahmetdurmus1218.jarvis.desktop.hands.HandsProcess({ handsExe }) { println("RickHands: $it") }
    /** Using other programs' windows by voice or text (D150). */
    override val pcHands: io.github.ahmetdurmus1218.jarvis.core.pc.PcHands? by lazy {
        if (handsExe == null) null
        else io.github.ahmetdurmus1218.jarvis.desktop.hands.WindowsHands(handsProcess, textReader as? io.github.ahmetdurmus1218.jarvis.desktop.vision.DesktopTextReader)
    }
    override fun stopHands() = handsProcess.stopNow()
    fun closeHands() = handsProcess.close()
    private val gateDir = File(root, "gate")
    /** Windows firewall automation, only for the installed app (it needs the two launchers' paths). */
    val windowsFirewall: io.github.ahmetdurmus1218.jarvis.desktop.firewall.WindowsFirewall? =
        if (io.github.ahmetdurmus1218.jarvis.desktop.firewall.WindowsFirewall.isWindows && kapiExe != null) io.github.ahmetdurmus1218.jarvis.desktop.firewall.WindowsFirewall() else null
    private val kapiRule get() = io.github.ahmetdurmus1218.jarvis.desktop.firewall.WindowsFirewall.Rule("rick-kapi.exe", kapiExe!!)

    /**
     * The phone ↔ PC link over a hotspot / Wi-Fi (D135): Rick listens for the paired phone on the local
     * network. In the installed app it starts only once Windows' inbound rule is in place (one UAC
     * approval from the link screen), so Windows never pops up its own "allow access?" question.
     */
    override val lanListener: io.github.ahmetdurmus1218.jarvis.ui.LanListener = io.github.ahmetdurmus1218.jarvis.desktop.link.DesktopLan(
        firewall = windowsFirewall?.let { fw ->
            val exe = appExe ?: return@let null
            object : io.github.ahmetdurmus1218.jarvis.desktop.link.DesktopLan.Firewall {
                override fun allowed(): Boolean = fw.linkAllowed()
                override suspend fun allow(): Boolean = fw.allowLink(exe, io.github.ahmetdurmus1218.jarvis.core.link.LanWire.PORT)
            }
        },
    )

    /** Every program Rick runs: the app itself, the download launcher and the unpacked servers. */
    fun firewallRules(): List<io.github.ahmetdurmus1218.jarvis.desktop.firewall.WindowsFirewall.Rule> {
        val app = appExe ?: return emptyList()
        val kapi = kapiExe ?: return emptyList()
        val bins = File(root, "bin").walkTopDown().filter { it.isFile && it.name.endsWith(".exe", ignoreCase = true) }
            .map { io.github.ahmetdurmus1218.jarvis.desktop.firewall.WindowsFirewall.Rule("bin " + it.relativeTo(File(root, "bin")).path.replace('\\', '/'), it) }
        // The music engine ships with the app (D111): blocked like every other helper.
        val music = File(app.parentFile, "acestep").listFiles().orEmpty().filter { it.isFile && it.name.endsWith(".exe", ignoreCase = true) }
            .sortedBy { it.name }
            .map { io.github.ahmetdurmus1218.jarvis.desktop.firewall.WindowsFirewall.Rule("acestep " + it.name, it) }
        // The screen helper (D150) makes no connection; blocked all the same.
        val hands = listOfNotNull(handsExe).map { io.github.ahmetdurmus1218.jarvis.desktop.firewall.WindowsFirewall.Rule("rick-eller.exe", it) }
        return listOf(
            io.github.ahmetdurmus1218.jarvis.desktop.firewall.WindowsFirewall.Rule("Rick.exe", app),
            io.github.ahmetdurmus1218.jarvis.desktop.firewall.WindowsFirewall.Rule("rick-kapi.exe", kapi),
        ) + hands + music + bins
    }

    override val downloader: io.github.ahmetdurmus1218.jarvis.ui.Downloader = if (kapiExe != null) {
        io.github.ahmetdurmus1218.jarvis.desktop.kapi.KapiProcessDownloader(kapiExe, partial) { installed ->
            // Unpack downloaded programs now, so the gate helper blocks them before it closes.
            val fw = windowsFirewall
            installed.filter { it.endsWith(".zip", ignoreCase = true) }.forEach { zip ->
                runCatching { io.github.ahmetdurmus1218.jarvis.desktop.llm.LlamaServerEngine.unpackOnce(File(zip), File(root, "bin")) }
            }
            if (fw != null) fw.closeGate(gateDir, firewallRules().drop(2))
        }
    } else {
        DesktopKapi(partial)
    }

    /**
     * Approved Wikipedia searches go out through rick-kapi.exe (its firewall gate is opened by the
     * UAC approval and closed again right after); in development, through the same code in-process.
     */
    override val floating: io.github.ahmetdurmus1218.jarvis.ui.FloatingRick = DesktopFloating

    override val web: io.github.ahmetdurmus1218.jarvis.ui.WebGate = object : io.github.ahmetdurmus1218.jarvis.ui.WebGate {
        override suspend fun fetch(url: String): io.github.ahmetdurmus1218.jarvis.ui.WebFetch = when (val d = downloader) {
            is io.github.ahmetdurmus1218.jarvis.desktop.kapi.KapiProcessDownloader -> d.query(url)
            is DesktopKapi -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { d.query(url) }
            else -> io.github.ahmetdurmus1218.jarvis.ui.WebFetch.Failed("Kapı yok")
        }
        override suspend fun done() = downloader.endSession(emptyList())
    }

    override val firewall: io.github.ahmetdurmus1218.jarvis.ui.FirewallControl? = windowsFirewall?.let { fw ->
        object : io.github.ahmetdurmus1218.jarvis.ui.FirewallControl {
            override fun status(): String {
                val state = fw.state()
                val rules = firewallRules()
                val on = rules.count { state[fw.displayName(it)] == true }
                return if (on == rules.size) "Açık: Rick ve kullandığı ${rules.size} programın internete çıkışı engelli." else "Eksik: ${rules.size} kuraldan $on tanesi etkin."
            }
            override fun installed(): Boolean = fw.isInstalled(firewallRules())
            override suspend fun install(): Boolean = fw.install(firewallRules())
            override suspend fun remove(): Boolean = fw.uninstall()
        }
    }

    /** First start of the installed app: one UAC prompt to put the block rules in place. */
    suspend fun firstRunFirewall() {
        val fw = firewall ?: return
        val asked = File(root, "app/firewall.asked")
        if (asked.isFile) return
        asked.parentFile.mkdirs()
        asked.writeText("1")
        if (!fw.installed()) fw.install()
    }
    override suspend fun pickDocument(): io.github.ahmetdurmus1218.jarvis.ui.DocumentPick = DesktopDocuments.pick()
    override suspend fun screenshotJpeg(): ByteArray? = DesktopVision.screenshot()

    override val seesScreen: Boolean get() = true
    override suspend fun pickImageJpeg(): ByteArray? = DesktopVision.pickImage()

    /** The offline library (Wikipedia and the other books) through local kiwix-serve, once installed. */
    override val zim = io.github.ahmetdurmus1218.jarvis.desktop.knowledge.KiwixServe.library(
        models, io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry.bundled, File(root, "bin"),
    )
    /** Rick's own Whisper; until its files are installed, the chat offers the download. */
    override val speechInput: SpeechInput = io.github.ahmetdurmus1218.jarvis.desktop.stt.DesktopWhisperSpeechInput(models, io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry.bundled)
    override val micStream = io.github.ahmetdurmus1218.jarvis.desktop.stt.DesktopMicStream()

    /** Set by the main window while it can go to the tray (D95); null: no tray here (tests, no system tray). */
    @Volatile var toTray: (() -> Unit)? = null

    /** The big core flicked up: the window goes to the tray, Rick goes on listening and answering (D95). */
    override val pocket: io.github.ahmetdurmus1218.jarvis.ui.Pocket = object : io.github.ahmetdurmus1218.jarvis.ui.Pocket {
        override val label = "saatin yanındaki simgede"
        override fun enter(): Boolean {
            val f = toTray ?: return false
            f()
            return true
        }
    }
    override val cipher = DesktopCipher(File(root, "app/key.dpapi"))
    /** Voice cloning (D109): the learned voice is sealed with the same key as the rest of Rick's data. */
    override val textReader: io.github.ahmetdurmus1218.jarvis.ui.TextReader =
        io.github.ahmetdurmus1218.jarvis.desktop.vision.DesktopTextReader(File(root, "ocr"))

    override val voiceEar: io.github.ahmetdurmus1218.jarvis.ui.VoiceEar =
        io.github.ahmetdurmus1218.jarvis.desktop.stt.DesktopVoiceEar(models, io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry.bundled)
    override val voiceCloner: io.github.ahmetdurmus1218.jarvis.ui.VoiceCloner = io.github.ahmetdurmus1218.jarvis.desktop.voice.DesktopVoiceCloner(
        io.github.ahmetdurmus1218.jarvis.voiceclone.LearnedVoice(
            File(root, "models"), File(root, "app/learned-voice.bin"), seal = { cipher.encrypt(it) }, open = { cipher.decrypt(it) },
            log = { println("RickClone $it") },
        ),
    ) {
        io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry.bundled.forPlatform(io.github.ahmetdurmus1218.jarvis.core.models.Platform.DESKTOP)
            .filter { it.group == io.github.ahmetdurmus1218.jarvis.voiceclone.LearnedVoice.GROUP }
            .let { items -> items.isNotEmpty() && items.all(models::isInstalled) }
    }
    /** Songs from words (D111) with ACE-Step; the engine is in the app folder, the models come by approved download. */
    override val music: io.github.ahmetdurmus1218.jarvis.ui.MusicMaker = io.github.ahmetdurmus1218.jarvis.desktop.music.DesktopMusic(
        File(root, "models"),
        io.github.ahmetdurmus1218.jarvis.desktop.music.DesktopMusic.engineDir(),
        outDir = { DesktopFileWorks.defaultOutDir() },
        modelsInstalled = {
            io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry.bundled.forPlatform(io.github.ahmetdurmus1218.jarvis.core.models.Platform.DESKTOP)
                .filter { it.group == io.github.ahmetdurmus1218.jarvis.desktop.music.DesktopMusic.GROUP }
                .let { items -> items.isNotEmpty() && items.all(models::isInstalled) }
        },
        log = { println("RickMusic: $it") },
    )
    override fun memoryUsedMb(): Long = Runtime.getRuntime().let { (it.totalMemory() - it.freeMemory()) / 1_048_576 }
    /** Piper (the same Turkish voice as the phone) once installed; Windows SAPI tr-TR until then. */
    override fun openMapFile(path: String) = io.github.ahmetdurmus1218.jarvis.core.map.FileMapBytes(java.io.File(path))

    override val speechOutput: SpeechOutput = io.github.ahmetdurmus1218.jarvis.desktop.tts.DesktopPiperSpeech(
        models, io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry.bundled, WindowsSapiSpeech.availableOrNull(),
    ).also { it.warmUp() }

    override fun deviceInfo(): DeviceInfo {
        val os = ManagementFactory.getOperatingSystemMXBean()
        val total = (os as? com.sun.management.OperatingSystemMXBean)?.totalMemorySize ?: 0L
        return DeviceInfo(
            label = "${System.getProperty("os.name")} ${System.getProperty("os.version")} · ${Runtime.getRuntime().availableProcessors()} çekirdek",
            totalRamGb = total / 1_073_741_824.0,
            freeStorageBytes = root.usableSpace,
            notes = listOf(
                "Önerilen model: Qwen 3.5 9B (Q4_K_M), Vulkan ile GPU'da.",
                "Ses: Whisper (dinleme) ve Piper Türkçe ses (konuşma), ikisi de bilgisayarda çalışır.",
            ),
        )
    }

    /** v0.1: a native confirmation dialog. v0.5: UAC-elevated firewall rule for rick-kapi. */
    override val approver = object : Approver {
        override suspend fun confirm(title: String, subtitle: String): ApprovalResult {
            // With the firewall in place the approval IS the UAC prompt that opens the kapi gate.
            val fw = windowsFirewall
            if (fw != null && kapiExe != null && fw.state()[fw.displayName(kapiRule)] == true) {
                return if (fw.openGate(kapiRule, gateDir)) ApprovalResult.Approved(ApprovalMethod.UAC)
                else ApprovalResult.Rejected("UAC onayı verilmedi")
            }
            return dialog(title, subtitle)
        }

        private suspend fun dialog(title: String, subtitle: String): ApprovalResult = suspendCancellableCoroutine { cont ->
            SwingUtilities.invokeLater {
                val r = JOptionPane.showConfirmDialog(null, "$subtitle\n\nBu tek seferlik izni veriyor musunuz?", title, JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE)
                if (cont.isActive) cont.resume(if (r == JOptionPane.YES_OPTION) ApprovalResult.Approved(ApprovalMethod.DIALOG) else ApprovalResult.Rejected("Reddedildi"))
            }
        }
    }

    private val _reminders = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 8)
    override val reminders: kotlinx.coroutines.flow.Flow<String> = _reminders

    /** Volume, media keys, settings pages, programs, timers and alarms on the PC. */
    val actions = DesktopActions(
        onReminder = { text ->
            runCatching { java.awt.Toolkit.getDefaultToolkit().beep() }
            _reminders.tryEmit(text)
        },
    )

    override fun batteryPercent(): Int? = actions.batteryCached()

    override suspend fun execute(command: QuickCommand): String? = withContext(Dispatchers.IO) {
        when (command) {
            is QuickCommand.SetAlarm -> {
                val minutes = actions.setAlarm(command.hour, command.minute)
                val t = "${command.hour.toString().padStart(2, '0')}:${command.minute.toString().padStart(2, '0')}"
                "Alarm $t için kuruldu (${minutes / 60} saat ${minutes % 60} dakika sonra). Rick açık kaldığı sürece çalar."
            }
            is QuickCommand.StartTimer -> {
                actions.startTimer(command.seconds, "Zamanlayıcı", command.label)
                null
            }
            is QuickCommand.OpenApp -> actions.openApp(command.appName)
            is QuickCommand.Device -> actions.device(command.action)
            else -> null
        }
    }
}
