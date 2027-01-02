package io.github.ahmetdurmus1218.jarvis.ui

import io.github.ahmetdurmus1218.jarvis.core.device.PhoneTask
import io.github.ahmetdurmus1218.jarvis.core.todo.TodoAction

import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.Platform
import io.github.ahmetdurmus1218.jarvis.core.router.QuickCommand
import kotlinx.coroutines.flow.StateFlow

/** Everything the shared UI needs from the host platform (Android "Kale" or Windows desktop). */
interface PlatformBridge {
    /** The trial app ("Rick Deneme"), which stands beside the real one and opens with the list of what is new. */
    val trial: Boolean get() = false

    /** A small real map inside the trial app, so the map can be tried without a download; null elsewhere. */
    fun trialMap(): io.github.ahmetdurmus1218.jarvis.core.map.MapBytes? = null

    /** The phone reminds of the bills at [atMs] with Rick closed (D165); null: nothing to remind of. */
    fun remindBills(atMs: Long?) {}

    /** This phone's AI chip can run the brain made for it (Qwen4 35B, D169). */
    val chipBrain: Boolean get() = false

    /** This phone can run the 26B from its storage (D176). */
    val storageBrain: Boolean get() = false

    /** Decodes a bundled image (assets/<path>, e.g. "rick-eye/eye_base.jpg"); null if missing. */
    fun bundledImage(path: String): androidx.compose.ui.graphics.ImageBitmap? = null

    /** Reads a bundled text file (assets/<path>); null if missing. */
    fun bundledText(path: String): String? = null

    /**
     * A new Studio drawing surface (the Three.js page in a WebView, network blocked); null where there
     * is none, and the Studio then draws with [io.github.ahmetdurmus1218.jarvis.ui.studio.StudioSketch].
     */
    fun studioSurface(): io.github.ahmetdurmus1218.jarvis.ui.studio.StudioSurface? = null

    /** The code workshop's closed box (D90): hidden checks and the live program; null where there is no WebView. */
    val workshopBox: io.github.ahmetdurmus1218.jarvis.ui.workshop.WorkshopBoxPlatform? get() = null

    /** Saves an exported drawing (PNG, GLB) where the user can find it; returns where it went, or null. */
    suspend fun saveExport(name: String, mime: String, bytes: ByteArray): String? = null

    /** The light around the device in lux, from its light sensor; null where there is none (the PC). */
    val ambientLux: kotlinx.coroutines.flow.StateFlow<Float?> get() = kotlinx.coroutines.flow.MutableStateFlow(null)

    /** Offline Wikipedia (ZIM) access; null where the platform has none. */
    val zim: io.github.ahmetdurmus1218.jarvis.core.knowledge.ZimBackend? get() = null

    /** The device's position for the offline map (D146); null where there is none (the PC). */
    val location: LocationSource? get() = null

    /** Opens the installed map file for reading; null if it cannot be read. */
    fun openMapFile(path: String): io.github.ahmetdurmus1218.jarvis.core.map.MapBytes? = null

    /** Live camera with hand and face tracking (the phone); null where there is none. */
    val camera: VisionCamera? get() = null

    /** The Studio's depth model, photo → real 3D (D65): the phone; null where there is none. */
    val depth: DepthEstimator? get() = null

    /** The Studio's picture model, words → a real picture (D69); null where there is none. */
    val pictures: PictureModel? get() = null

    /** The Studio's video model, words → a short clip (D76); null where there is none. */
    val videos: VideoModel? get() = null

    /** Erasing or redrawing a painted part of a photo (MI-GAN, SD-Turbo); null where there is none. */
    val photoFixer: io.github.ahmetdurmus1218.jarvis.ui.studio.PhotoFixer? get() = null

    /** Reads a video or sound file the user picks, for "what happens in this video?" (D81); null where there is none. */
    val media: MediaReader? get() = null

    /** Making files from a file the user gives: sound, MP4, subtitles, slides, dubs (D100); null where there is none. */
    val fileWorks: FileWorks? get() = null

    /** Voice cloning (D109); null where the device has none. */
    val voiceCloner: VoiceCloner? get() = null

    /** Rick's extra ear (D118): noise cleaning and voice recognition; null where it is not built in. */
    val voiceEar: VoiceEar? get() = null

    /** Reads the text in a photo letter by letter (D119, Tesseract); null where the platform has none. */
    val textReader: TextReader? get() = null
    /** Songs from words (D111); null where the device cannot make music. */
    val music: MusicMaker? get() = null

    /** A clip as a file to keep: the phone writes an MP4, the PC a Motion-JPEG AVI. Returns (extension, mime, bytes). */
    suspend fun encodeVideo(jpegFrames: List<ByteArray>, width: Int, height: Int, fps: Int): Triple<String, String, ByteArray>? =
        runCatching { Triple("avi", "video/x-msvideo", io.github.ahmetdurmus1218.jarvis.core.studio.MjpegAvi.write(jpegFrames, width, height, fps)) }.getOrNull()

    /** A JPEG / PNG as a picture to show; null if unreadable. */
    fun decodeBitmap(bytes: ByteArray): androidx.compose.ui.graphics.ImageBitmap? = null

    /** Encrypts the app's files at rest (Android Keystore / Windows DPAPI-protected key); null = plain. */
    val cipher: FileCipher? get() = null

    /** The PC's outbound firewall rules (Windows, installed app); null elsewhere. */
    val firewall: FirewallControl? get() = null

    /** Battery level in percent, or null when the device does not say (a desktop PC). */
    fun batteryPercent(): Int? = null
    fun diagnosticDevice(): String = platform.name
    fun chargeMicroAh(): Int? = null
    fun deviceLoad(): DeviceLoad = DeviceLoad()

    /** Timers and alarms the app rings itself (the PC; the phone uses its clock app): the sentence to say. */
    val reminders: kotlinx.coroutines.flow.Flow<String> get() = kotlinx.coroutines.flow.emptyFlow()

    /** Memory used by Rick in MB (Mark 2's session panel), null if unknown. */
    fun memoryUsedMb(): Long? = null

    /** Why Rick closed the last few times (crash, out of memory, ...), newest first; empty where unknown. */
    fun lastExits(): List<String> = emptyList()

    /** Something the user should hear about once the model is chosen (D128: a smaller model after running out of memory). */
    fun modelNotice(): String? = null

    /** The user picked a brain by hand: brains the device gave up on may be tried again (D151). */
    fun retryModels() {}

    /** Forgets the crash Rick recorded itself (the system's own list stays). */
    fun clearExits() {}

    /** Keeps the screen from turning off (sleep mode waits for claps). */
    fun keepScreenOn(on: Boolean) {}

    /** Plays the phone–PC link's tones (D58); null where there is no loudspeaker. */
    val linkSpeaker: LinkSpeaker? get() = null

    /** (phone) The local network through Kapı for the link (D135); null where there is none. */
    val lanDialer: LanDialer? get() = null

    /** (PC) Listens for the paired phone on the local network (D135); null where there is none. */
    val lanListener: LanListener? get() = null

    /** This device's name as the other side shows it ("Pixel 8", "MASAUSTU-PC"). */
    val deviceName: String get() = if (platform == io.github.ahmetdurmus1218.jarvis.core.models.Platform.ANDROID) "Telefon" else "PC"

    /** Raw 16 kHz microphone samples for the clap wake-up (sleep mode); null if the device has none. */
    val micStream: MicStream? get() = null

    /** Reads QR codes and barcodes in photos (null: not on this platform). */
    val codeReader: CodeReader? get() = null

    /** Where Rick goes on out of sight: the notification bar (phone) or the tray (PC) (D95). Null: nowhere. */
    val pocket: Pocket? get() = null

    /** True while some app plays music (a song, a video), so a hand swipe means "next song". */
    fun mediaPlaying(): Boolean = false

    /** A tap at ([x], [y]) in window pixels inside Rick's own window (the air click); false if not possible here. */
    fun injectTap(x: Float, y: Float): Boolean = false

    /** Rick floating over other apps (Android); null where there is none. */
    val floating: FloatingRick? get() = null

    /**
     * A picture of the screen as JPEG, for "ekranda ne var / ekrana bak" (D115). The PC takes a screenshot; the
     * phone asks Android's per-use screen-share question and shows the app behind Rick. Null if not possible.
     */
    suspend fun screenshotJpeg(): ByteArray? = null

    /** Rick's own window comes to the front (the phone, when something asked through the floating face is to be seen, D151). */
    fun bringToFront() {}

    /** The phone's permission for [pcHands] and the folders it may look in (D151); null on the PC, which needs none. */
    val screenAccess: ScreenAccess? get() = null

    /** Rick's hands in other programs' windows (D150) and in the phone's apps (D151); null where there are none. */
    val pcHands: io.github.ahmetdurmus1218.jarvis.core.pc.PcHands? get() = null

    /** What the hands are doing stops now ("dur"). */
    fun stopHands() {}

    /** True where [screenshotJpeg] can work, so "ekrana bak" is routed to it. */
    val seesScreen: Boolean get() = false

    /** An image file picked by the user, as JPEG; null if cancelled or unsupported. */
    suspend fun pickImageJpeg(): ByteArray? = null

    /** A JPEG / PNG as pixels, its longer side at most [maxSide] (the Studio's photo to 3D, D64); null if unreadable. */
    fun decodeImage(bytes: ByteArray, maxSide: Int): io.github.ahmetdurmus1218.jarvis.core.studio.ImageTo3D.Pixels? = null

    /** Opens the file picker and returns the text of a PDF / TXT / MD file (read on the device). */
    suspend fun pickDocument(): DocumentPick = DocumentPick.Failed("Bu cihazda belge ekleme desteklenmiyor")
    val platform: Platform
    val appVersion: String
    fun deviceInfo(): DeviceInfo
    /** Free bytes where models and books are stored (0 when unknown). */
    fun freeStorageBytes(): Long = deviceInfo().freeStorageBytes
    val files: AppFiles
    val speechInput: SpeechInput?
    val speechOutput: SpeechOutput?
    val approver: Approver
    val downloader: Downloader
    val models: ModelStorage

    /** One approved Wikipedia web search through the gate; null when this device has no gate. */
    val web: WebGate? get() = null

    suspend fun runPhoneTask(task: PhoneTask, applyNote: (TodoAction) -> String): String = "Bu işlem desteklenmiyor."

    /** Executes a quick command on the device. Returns an error message, or null on success. */
    suspend fun execute(command: QuickCommand): String?
}

data class DeviceInfo(
    val label: String,
    val totalRamGb: Double,
    val freeStorageBytes: Long,
    val notes: List<String> = emptyList(),
)

/** Small private text files in app storage (settings, network log). */
interface AppFiles {
    fun read(name: String): String?
    fun write(name: String, text: String)
    fun append(name: String, line: String)
}

/** Rick's outbound block rules in the Windows firewall. */
interface FirewallControl {
    fun status(): String
    fun installed(): Boolean
    /** One UAC prompt. */
    suspend fun install(): Boolean
    suspend fun remove(): Boolean
}

/** The microphone as a stream of 16 kHz mono samples (−1..1), only while started; nothing is stored. */
/**
 * The small living face over other apps: tap to talk, hold to open Rick, drag to move. While it
 * sleeps, two claps wake it (if allowed). Runs as a foreground service with a notification.
 */
interface FloatingRick {
    /** True when the system lets Rick draw over other apps. */
    fun allowed(): Boolean
    /** Opens the system screen where the user allows it. */
    fun askPermission()
    /**
     * Starts it (asks for the microphone first, and for the camera when [hands]: it then also
     * watches for hand gestures); a reason when it could not.
     */
    suspend fun start(hands: Boolean = false): String?
    fun stop()
    val running: kotlinx.coroutines.flow.StateFlow<Boolean>

    /** Hand control of other apps (Android accessibility) is switched on in the system. */
    fun appControlOn(): Boolean = false
    /** Opens the system screen where it is switched on. */
    fun openAppControlSettings() {}
    /** Installed apps the user may pick for hand control (package to name); banks, messengers etc. are never listed. */
    fun appChoices(): List<Pair<String, String>> = emptyList()
}

/** What the phone's user switches on by hand before Rick may use other apps, and which folders he may look in (D151). */
interface ScreenAccess {
    /** "Rick ekran kontrolü" is on in Android's accessibility settings. */
    fun on(): Boolean
    fun openSettings()
    /** Rick's own page in Android's settings: ⋮ → "Kısıtlı ayarlara izin ver", asked of apps not installed from a store. */
    fun openAppInfo()
    fun folders(): List<String>
    suspend fun addFolder(): Boolean
    fun removeFolder(index: Int)
}

/**
 * The one raw microphone stream is shared: a screen that needs it for itself (sleep, clap calibration)
 * takes it here first, and hands-free standby steps aside at once and comes back afterwards.
 */
object MicUse {
    private var holders = 0
    private val watchers = ArrayList<() -> Unit>()
    val taken: Boolean get() = holders > 0

    fun take() {
        holders++
        if (holders == 1) watchers.toList().forEach { it() }
    }

    fun release() {
        if (holders == 0) return
        holders--
        if (holders == 0) watchers.toList().forEach { it() }
    }

    /** Calls [onChange] (on the caller's thread) whenever the microphone is taken or given back; returns the undo. */
    fun watch(onChange: () -> Unit): () -> Unit {
        watchers += onChange
        return { watchers -= onChange }
    }
}

interface MicStream {
    /** Whether the microphone may be used without asking the user first. */
    val permitted: Boolean get() = true

    /** Asks the user for the microphone (once when the app opens with continuous listening on); true if allowed. */
    suspend fun requestPermission(): Boolean = permitted

    /** Starts delivering samples on a background thread; false if the microphone cannot be opened. */
    suspend fun start(onSamples: (FloatArray, Int) -> Unit): Boolean

    /**
     * As [start], but for the link's tones (D93): without the noise suppression some phones apply to
     * the plain microphone, which takes steady beeps for noise and removes them.
     */
    suspend fun startForTones(onSamples: (FloatArray, Int) -> Unit): Boolean = start(onSamples)

    /**
     * While Rick speaks, to hear the user talk over him: the phone's voice-call path, with its echo
     * canceller and noise suppressor where it has them, so Rick's own voice is quieter in what is heard.
     */
    suspend fun startWhileSpeaking(onSamples: (FloatArray, Int) -> Unit): Boolean = start(onSamples)
    fun stop()
}

/** QR codes and barcodes in a photo, read on the device. */
interface CodeReader {
    fun read(jpeg: ByteArray): List<io.github.ahmetdurmus1218.jarvis.core.vision.CodeAsk.Code>
}

/** How every "nothing was said" message of a recognizer starts (hands-free listening stays quiet about it). */
const val NOTHING_HEARD = "Bir şey duyamadım"

interface SpeechInput {
    /** Human-readable engine name, e.g. "Android cihaz içi tanıma (tr-TR)". */
    val engineName: String
    fun isAvailable(): Boolean
    fun start(listener: Listener)
    fun stop()
    fun cancel()

    /** Whether the recognizer's Turkish on-device language pack is installed. */
    suspend fun languagePack(): LanguagePack = LanguagePack.UNKNOWN

    /**
     * Asks the operating system to download its own Turkish on-device language pack. Only called after
     * the user's approval; the download is done by the system, never by this app.
     */
    suspend fun downloadLanguagePack(): Boolean = false

    enum class LanguagePack { READY, DOWNLOADABLE, UNSUPPORTED, UNKNOWN }

    /**
     * Lock-file group of Rick's own speech model (Whisper) when it could be used but is not installed
     * yet; the chat screen then offers a one-tap download. Null when installed or not applicable.
     */
    val ownModelGroup: String? get() = null

    /** Loads the recognizer in the background so the next start answers quickly (sleep → wake word). */
    fun warmUp() {}

    /**
     * Whether [transcribe] works right now (Rick's own recognizer is installed). Hands-free standby
     * needs it: the app listens itself and only hands over what was said.
     */
    val canTranscribe: Boolean get() = false

    /** Turns 16 kHz mono samples (-1..1) into text on the device; null when not possible. */
    suspend fun transcribe(samples: FloatArray): String? = null

    /** Whether speech in [language] can be transcribed now (Turkish may have its own recognizer, D123). */
    fun canTranscribe(language: String): Boolean = canTranscribe

    /** [transcribe] for speech in another [language] ("en"): a video to dub (D100); null when not possible. */
    suspend fun transcribe(samples: FloatArray, language: String): String? = if (language == "tr") transcribe(samples) else null

    /** Frees what [transcribe] with another language loaded. */
    suspend fun releaseExtra() {}

    /**
     * The 16 kHz samples of the last request said through the microphone button (Rick's own recognizer
     * only), for learning the owner's voice (D118); taken once, then null.
     */
    fun takeLastRequest(): FloatArray? = null

    interface Listener {
        fun onPartial(text: String)
        fun onRecordingEnd() {}
        fun onFinal(text: String)
        fun onError(message: String)
        fun onLevel(rms: Float) {}
    }
}

/**
 * Rick's extra ear (D118), on sherpa-onnx: a denoiser for noisy rooms and a speaker model that tells voices
 * apart. Both are optional downloads in the [GROUP] lock group; everything stays on the device.
 */
interface VoiceEar {
    /** The denoiser is installed. */
    fun cleans(): Boolean

    /** The speaker model is installed. */
    fun knowsVoices(): Boolean

    /** Name of the speaker model, stored with a print so a print of another model is never compared. */
    val speakerModel: String

    /** [samples] (16 kHz) with the room noise taken out; null when the denoiser is missing or fails. */
    suspend fun clean(samples: FloatArray): FloatArray?

    /** The voice in [samples] (16 kHz) as a vector; null when missing, failing or too short. */
    suspend fun print(samples: FloatArray): FloatArray?

    companion object {
        const val GROUP = "voice-ear"
        const val DENOISER = "voice-ear-denoise"
        const val SPEAKER = "voice-ear-speaker"
    }
}

interface SpeechOutput {
    val engineName: String
    /** Speaks [text] and suspends until finished (or stopped). */
    suspend fun speak(text: String, rate: Float)
    suspend fun speakMeasured(text: String, rate: Float, onPlayback: () -> Unit) = speak(text, rate)
    fun stop()

    /**
     * True while this voice is playing, or stopped less than [ms] ago (D130). The always-on microphone drops what
     * it hears then: Rick's own voice (a ▶ sample in Settings says "Merhaba, ben Rick") was taken for a request.
     */
    fun soundingWithin(ms: Long): Boolean = false

    /**
     * Why nothing can be heard right now (for example: no Turkish voice works offline on this phone),
     * or null when speaking works. The chat shows it instead of staying silent without a word.
     */
    val silentReason: String? get() = null

    /** Lock-file group of the assistant's own voice (Piper) while it is not installed; null otherwise. */
    val ownModelGroup: String? get() = null

    /** Something the voice did by itself that the user should know (e.g. "medya sesi kapalıydı, açtım"), once. */
    fun takeNotice(): String? = null

    /** Voices the user can choose in Settings (empty: only the one in use). */
    fun voices(): List<VoiceChoice> = emptyList()

    /** Speaks with [id] from [voices] from now on; null = Rick's default voice. */
    fun choose(id: String?) {}

    /** Opens the device's own voice settings, where more (offline) voices can be added; false: not here. */
    fun openVoiceSettings(): Boolean = false

    /** The feeling of the turn being answered; a voice that has speaking styles uses it (D73). */
    fun mood(emotion: io.github.ahmetdurmus1218.jarvis.core.assistant.Emotion) {}

    /**
     * What the last [speak] did, in plain Turkish for the voice screen: which voice spoke and how many
     * seconds of sound went to the speaker, or why there was none. Null: nothing to say.
     */
    val lastReport: String? get() = null

    /**
     * [text] spoken into samples instead of the speaker (narration of a slide video, a dub); null when
     * no installed voice can do it. [english]: an English voice is wanted (dubbing into English).
     * [speaker]: who says it in a dub (D118): 0 or 1 is the usual voice, 2, 3, … another voice where
     * the device has more than one.
     */
    suspend fun record(text: String, rate: Float, english: Boolean = false, speaker: Int = 0): Recorded? = null
}

/** "2,4" for 2400 ms: seconds with one decimal and a Turkish comma. */
fun speechSeconds(ms: Long): String = "${ms / 1000},${(ms % 1000) / 100}"

enum class VoiceGender(val label: String) {
    KADIN("Kadın"), ERKEK("Erkek");

    companion object {
        /** From a voice's name / features, when the engine says it ("female", "tr-tr-f01", "#male_2"); null otherwise. */
        fun guess(text: String): VoiceGender? {
            val t = text.lowercase()
            return when {
                Regex("female|kadin|kadın|woman|(?:^|[-_#\\s])f\\d{1,2}(?:$|[-_\\s])").containsMatchIn(t) -> KADIN
                Regex("(?:^|[^e])male|erkek|\\bman\\b|(?:^|[-_#\\s])m\\d{1,2}(?:$|[-_\\s])").containsMatchIn(t) -> ERKEK
                else -> null
            }
        }
    }
}

/** A voice Rick can speak with. [gender] is null when the voice does not say (then the user listens and picks). */
data class VoiceChoice(val id: String, val label: String, val gender: VoiceGender?, val note: String = "")

enum class ApprovalMethod(val label: String) {
    BIOMETRIC("biyometrik / PIN"),
    DIALOG("onay penceresi"),
    UAC("UAC"),
}

sealed interface ApprovalResult {
    data class Approved(val method: ApprovalMethod) : ApprovalResult
    data class Rejected(val reason: String) : ApprovalResult
}

/** Strong user confirmation: BiometricPrompt on Android, confirmation (UAC in v0.5) on desktop. */
/**
 * The way out for one approved web search (Turkish Wikipedia only): the Android gate app or the
 * PC's rick-kapi. Rick itself never opens a connection.
 */
interface WebGate {
    /** Fetches [url], which must pass OnlineWikipedia.allowed; the gate checks it again. */
    suspend fun fetch(url: String): WebFetch
    /** Called after every fetch: closes what the approval opened (the PC's firewall gate). */
    suspend fun done() {}
}

sealed interface WebFetch {
    data class Ok(val body: String, val host: String, val bytes: Long) : WebFetch
    data class Failed(val message: String) : WebFetch
}

interface Approver {
    suspend fun confirm(title: String, subtitle: String): ApprovalResult
}

sealed interface DownloadState {
    data object Unavailable : DownloadState
    data class Ready(val label: String) : DownloadState
}

data class DownloadProgress(val bytes: Long, val total: Long)

sealed interface DownloadOutcome {
    /** File stored in app storage. [sha256] was computed by the app itself after receiving it. */
    data class Done(val path: String, val bytes: Long, val sha256: String, val host: String) : DownloadOutcome
    data class Failed(val message: String, val bytes: Long = 0) : DownloadOutcome
}

/** The only path to the internet: the "Kapı" APK on Android, the rick-kapi launcher on desktop. */
interface Downloader {
    val state: StateFlow<DownloadState>
    fun refresh()
    suspend fun download(item: LockedItem, onProgress: (DownloadProgress) -> Unit): DownloadOutcome
    fun cancel()
    /** One approved download session has ended (the PC closes its firewall gate); [installedPaths] = newly installed files. */
    suspend fun endSession(installedPaths: List<String>) {}
}

sealed interface ImportOutcome {
    data class Imported(val tempPath: String, val fileName: String, val sha256: String, val bytes: Long) : ImportOutcome
    data object Cancelled : ImportOutcome
    data class Failed(val message: String) : ImportOutcome
}

/** Model files in app storage. A file counts as installed only after its hash matched the lock. */
interface ModelStorage {
    fun isInstalled(item: LockedItem): Boolean
    fun pathOf(item: LockedItem): String
    /** Moves a downloaded/imported file (already hash-checked by the caller) into place and records the verified hash. */
    fun commit(item: LockedItem, tempPath: String)
    fun delete(item: LockedItem)
    fun deleteTemp(tempPath: String)
    fun importedUnverifiedFiles(): List<String>
    /** Keeps a file that matched no lock entry, after the user's double confirmation. */
    fun keepUnverified(tempPath: String, fileName: String)
    /** Opens the system file picker and copies the chosen file into a temp location while hashing it. */
    suspend fun pickAndImport(): ImportOutcome

    /** Bytes of [item] already downloaded by an interrupted transfer (they are resumed, not needed again). */
    fun partialBytes(item: LockedItem): Long = 0L

    /**
     * A finished download whose SHA-256 did not match the lock. Rick never deletes a downloaded file
     * by itself (D91): it is moved aside as "hatalı" (not used, not counted as installed) and the user
     * decides on the Models screen. The next download of [item] starts a fresh file.
     */
    fun quarantine(item: LockedItem, tempPath: String) {}

    /** Files set aside by [quarantine]: name → bytes. */
    fun quarantinedFiles(): List<Pair<String, Long>> = emptyList()

    /** Deletes one set-aside file, only when the user asks. */
    fun deleteQuarantined(name: String) {}

    /**
     * Looks for [items] already on this device — an older installation, the Downloads folder, other
     * programs' model folders, folders the user picked — by file name and size. A candidate is
     * taken over only if its SHA-256 matches the lock ([onCandidate] fires before that check).
     * Nothing is downloaded. Returns the ids now installed.
     */
    suspend fun adoptExisting(items: List<LockedItem>, onCandidate: (LockedItem) -> Unit = {}): Set<String> = emptySet()

    /**
     * "Dosyaları denetle" (D145): reads the installed [item] again and compares its SHA-256. [onBytes]: read so far.
     * Stops when the caller's coroutine is cancelled.
     */
    suspend fun check(item: LockedItem, onBytes: (Long) -> Unit = {}): io.github.ahmetdurmus1218.jarvis.core.models.FileState =
        if (isInstalled(item)) io.github.ahmetdurmus1218.jarvis.core.models.FileState.SOUND else io.github.ahmetdurmus1218.jarvis.core.models.FileState.MISSING

    /** A file [check] found damaged: not installed any more, kept with the "hatalı" files. */
    fun setAsideDamaged(item: LockedItem) {}

    /** Lets the user add a folder to search (remembered); false when cancelled or not supported. */
    suspend fun pickSearchFolder(): Boolean = false
}

sealed interface DocumentPick {
    data class Picked(val name: String, val text: String) : DocumentPick
    data object Cancelled : DocumentPick
    data class Failed(val message: String) : DocumentPick
}

/** Largest document accepted (PDFs of books are fine; this only stops accidents). */
const val MAX_DOCUMENT_BYTES = 60L * 1024 * 1024

/** What the camera saw in one frame: hands (21 landmarks each) and faces, in 0..1 image coordinates. */
data class VisionFrame(
    val hands: List<io.github.ahmetdurmus1218.jarvis.core.vision.Hand>,
    val faces: List<io.github.ahmetdurmus1218.jarvis.core.vision.FaceBox>,
    /** Size of the analysed image, to map the 0..1 coordinates onto the preview. */
    val width: Int,
    val height: Int,
)

/** Words → a short video, on the device (D76). */
interface VideoModel {
    /** Lock-file group to download for it. */
    val group: String
    /** True when all its files are installed and verified and the engine runs here. */
    fun ready(): Boolean
    /** Longest clip in seconds this device makes. */
    val maxSeconds: Int
    /** Makes the clip; slow (minutes on a phone). */
    val maker: io.github.ahmetdurmus1218.jarvis.core.studio.picture.VideoMaker
}

/** Words → a picture, on the device (D69). */
interface PictureModel {
    /** Lock-file group to download for it. */
    val group: String
    /** True when all its files are installed and verified. */
    fun ready(): Boolean
    /** Makes the picture; slow (seconds on a PC, up to a minute or two on a phone). */
    val maker: io.github.ahmetdurmus1218.jarvis.core.studio.picture.PictureMaker
    /** The models behind this one, best first; each is offered for download on its own (D80). */
    val choices: List<PictureModel> get() = listOf(this)
    /** How the Studio offers it for download; null: never offered (an older model kept for those who have it). */
    val offer: PictureOffer? get() = null
    /** True for a model that takes minutes here (Z-Image on a phone's CPU, D82). */
    val slow: Boolean get() = false
    /** D82: true when a slow best model and a quick one are both ready, so the Studio lets the user pick. */
    val quickChoice: Boolean get() = false
    /** D82: draw with the quick model even though a better one is ready. */
    var quick: Boolean
        get() = false
        set(_) {}
}

/** The Studio's download offer for one picture model: what it is, the button, and the reason on the approval screen. */
data class PictureOffer(
    val text: String,
    val button: String,
    val reason: String,
    /** Lock items downloaded with the group when missing (the PC's sd-cli). */
    val alsoIds: List<String> = emptyList(),
)

/** How far each pixel of a photo is, from a depth model on the device (D65). */
interface DepthEstimator {
    /** Lock-file group to download for it. */
    val group: String
    /** True when its model is installed and verified. */
    fun ready(): Boolean
    /** The photo's depth; null when the model is missing or fails. Slow (about a second): call off the UI. */
    suspend fun estimate(jpeg: ByteArray): io.github.ahmetdurmus1218.jarvis.core.studio.ImageTo3D.DepthMap?
}

/** The phone camera: live preview plus on-device hand/face tracking (MediaPipe models from the lock). */
interface VisionCamera {
    /** True when the hand and face tracking models are installed and verified. */
    fun trackingReady(): Boolean
    /** Lock-file group to download for tracking. */
    val trackingGroup: String

    /** The live preview; [onFrame] is called from a background thread for every analysed frame. */
    @androidx.compose.runtime.Composable
    fun Preview(modifier: androidx.compose.ui.Modifier, frontCamera: Boolean, onFrame: (VisionFrame) -> Unit)

    /** The latest frame as JPEG (what the user sees), for "bu ne?". */
    suspend fun snapshotJpeg(): ByteArray?

    /** A sharp photo for reading small letters ("oku", "çevir"); the latest frame when the camera cannot take one. */
    suspend fun photoJpeg(): ByteArray? = snapshotJpeg()
}

/** The loudspeaker for the link's tones (D58), on the phone and on the PC. */
interface LinkSpeaker {
    /** The rate the sound is made at. */
    val rate: Int get() = 48_000

    /** Plays [pcm] (mono, 16-bit) and returns when it has finished. */
    suspend fun play(pcm: ShortArray)
}

/** A video or sound file → frames and 16 kHz sound, on the device (D81). */
interface MediaReader {
    /** Lock-file group it needs (the PC's FFmpeg); null when the device reads videos by itself. */
    val group: String? get() = null
    /** True when files can be read now. */
    fun ready(): Boolean = true
    /** Shows the file picker and reads the chosen file; null when cancelled or unreadable. */
    suspend fun pick(): io.github.ahmetdurmus1218.jarvis.core.media.MediaClip?
    /** The contact sheet as JPEG. */
    fun jpeg(p: io.github.ahmetdurmus1218.jarvis.core.studio.ImageTo3D.Pixels): ByteArray
}

/**
 * Rick out of sight but still there (D95): the big core flicked up puts the window away; Rick keeps
 * listening for its name, answers aloud and finishes what it was doing. A tap on the notification (or
 * the tray icon) brings the window back.
 */
interface Pocket {
    /** Where it goes, said while the core is pulled up ("bildirim çubuğu"). */
    val label: String
    /** Puts the window away; false if it could not (no window, no permission). */
    fun enter(): Boolean
}

/** The text in a photo, read letter by letter on the device (D119). Nothing leaves it. */
interface TextReader {
    /** The text of [jpeg] with Tesseract's confidence; null when it cannot be read (not a picture, or it fails). */
    suspend fun read(jpeg: ByteArray): io.github.ahmetdurmus1218.jarvis.core.vision.PhotoText.Reading?

    /** [reading] null: no writing that can be read. [picture]: the photo turned upright, as the places in [reading] mean it. */
    class Sign(val reading: io.github.ahmetdurmus1218.jarvis.core.vision.SignReader.Reading?, val picture: ByteArray)

    /** Foreign writing with its places, for "ÇEVİR" (D152); null when [jpeg] is not a picture. */
    suspend fun readSign(jpeg: ByteArray): Sign? = null
}

/** True when [item] is a brain that answers only while the user has picked it, and this phone can run it. */
fun PlatformBridge.runsByHand(item: io.github.ahmetdurmus1218.jarvis.core.models.LockedItem): Boolean = when (item.kind) {
    io.github.ahmetdurmus1218.jarvis.core.models.FileBundle.CHIP_BRAIN -> chipBrain
    io.github.ahmetdurmus1218.jarvis.core.models.FileBundle.STORAGE_BRAIN -> storageBrain
    else -> false
}
