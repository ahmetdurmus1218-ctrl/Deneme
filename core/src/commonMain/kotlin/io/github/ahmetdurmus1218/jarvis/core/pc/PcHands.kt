package io.github.ahmetdurmus1218.jarvis.core.pc

/** What a control on the screen is, as Windows names it. */
enum class PcRole(val label: String, val dative: String) {
    BUTTON("düğmesi", "düğmesine"), LINK("bağlantısı", "bağlantısına"), CHECK("kutucuğu", "kutucuğuna"), TAB("sekmesi", "sekmesine"), RADIO("seçeneği", "seçeneğine"),
    MENU("menüsü", "menüsüne"), ITEM("öğesi", "öğesine"), FIELD("alanı", "alanına"), OTHER("yazısı", "yazısına");

    companion object {
        fun of(word: String): PcRole = entries.firstOrNull { it.name.equals(word, ignoreCase = true) } ?: OTHER
    }
}

/**
 * One control of the window in front. [id] is only good for the look it came from. [on]: a ticked box, a chosen tab.
 * [url]: where a link leads (used on this PC to tell "the first video" from other links, never shown or kept).
 * [fromPicture]: read from the picture of the window because the program does not name its controls.
 */
data class PcElement(
    val id: String,
    val role: PcRole,
    val name: String,
    val x: Int = 0,
    val y: Int = 0,
    val w: Int = 0,
    val h: Int = 0,
    val enabled: Boolean = true,
    val onScreen: Boolean = true,
    val on: Boolean? = null,
    val url: String? = null,
    val fromPicture: Boolean = false,
    /** A field whose text is hidden (a password): nothing is ever typed there. */
    val secret: Boolean = false,
)

/** A window of another program. [exe]: the program's file name without ".exe", lower case. [admin]: runs as administrator. */
data class PcWindow(
    val id: String,
    val title: String,
    val exe: String,
    val admin: Boolean = false,
    val x: Int = 0,
    val y: Int = 0,
    val w: Int = 0,
    val h: Int = 0,
    /** The name the user knows it by, where the system tells it (the phone). */
    val label: String = "",
) {
    val app: String get() = label.ifEmpty { PcApps.nameOf(exe) }
}

/** One look at the window in front: [look] ties the elements to it. */
data class PcScreen(val look: String, val window: PcWindow, val elements: List<PcElement>)

enum class PcScroll { DOWN, UP, BOTTOM, TOP }

enum class PcKey { BACK, FORWARD, NEW_TAB, CLOSE_TAB, REOPEN_TAB, NEXT_TAB, PREVIOUS_TAB, REFRESH, FULL_SCREEN, ENTER, ESCAPE, TAB, SPACE, UNDO }

enum class PcMove { MINIMIZE, MAXIMIZE, RESTORE, CLOSE, LEFT, RIGHT, FRONT }

/** How an action on the screen went. Nothing is ever repeated by itself after [Failed]: it may have been half done. */
sealed interface PcResult {
    /** Done; [checked]: read back from the screen and right (true), wrong (false), or it cannot be told (null). */
    data class Done(val checked: Boolean? = null) : PcResult
    /** Not done, on purpose or because it cannot be: [why] is said to the user. */
    data class Refused(val why: String) : PcResult
    /** The user pressed Esc or took the mouse. */
    data object Stopped : PcResult
    /** It went wrong on the way; [sent]: something may already have reached the program. */
    data class Failed(val why: String, val sent: Boolean = false) : PcResult
}

data class PcDisk(val name: String, val freeBytes: Long, val totalBytes: Long)

data class PcState(
    val disks: List<PcDisk> = emptyList(),
    val memoryUsed: Long? = null,
    val memoryTotal: Long? = null,
    val gpuName: String? = null,
    val gpuMemoryUsed: Long? = null,
    val gpuMemoryTotal: Long? = null,
    /** How busy the graphics card is, 0..100. */
    val gpuLoad: Int? = null,
    /** 0..100, on a device with a battery. */
    val battery: Int? = null,
    val charging: Boolean? = null,
)

data class PcFile(val path: String, val name: String, val folder: String, val modified: Long, val isFolder: Boolean = false)

/** A step the user did while Rick watched ("beni izle"). Typed text is never in it. */
sealed interface PcSeen {
    /** [exe]: on the phone the app's name on the home screen. */
    data class Pressed(val exe: String, val role: PcRole, val name: String) : PcSeen
    data class Typed(val exe: String, val field: String) : PcSeen
    data class Switched(val exe: String) : PcSeen
}

/**
 * Rick's hands on this PC: other programs' windows, read and used through Windows' own accessibility interface.
 * The platform side only does what it is told and re-checks the target right before acting; what may be done and what
 * must be asked first is decided in [PcDesk].
 */
interface PcHands {
    /** The phone (D151): one app fills the screen, there is no keyboard of keys and nothing to click with a mouse. */
    val phone: Boolean get() = false

    /** Why Rick cannot use the screen at all right now, said to the user (the phone's permission is off); null: he can. */
    fun missing(): String? = null

    /** [missing] can be put right by the user on a screen of the system that Rick can open. */
    val permissionOff: Boolean get() = false
    fun openPermission() {}

    /** The work asked for is over and [text] is the answer. [needed]: the user has to see Rick (a question, a page's summary). */
    suspend fun done(text: String, needed: Boolean, byHand: Boolean = false) {}

    /** Rick's own window is the one the user works in: "aşağı kaydır" then means Rick's page. */
    fun rickInFront(): Boolean

    /** The window the user sees right behind Rick (or in front, when Rick is not); null: none. Never Rick's own. */
    suspend fun front(): PcWindow?
    suspend fun windows(): List<PcWindow>

    /** The controls of the window in front. [links]: also where links lead. Null: no window, or it does not answer. */
    suspend fun look(links: Boolean = false): PcScreen?

    /** The words in a picture of the window, for programs that do not name their controls; null where it cannot. */
    suspend fun lookAtPicture(): PcScreen?

    /** The text of the page or document in front, at most [max] characters. */
    suspend fun pageText(max: Int): String?

    suspend fun press(screen: PcScreen, element: PcElement): PcResult
    /** [field] null: where the cursor is. [replace]: what a one-line field held goes away. */
    suspend fun type(window: PcWindow, screen: PcScreen?, field: PcElement?, text: String, replace: Boolean): PcResult
    suspend fun scroll(window: PcWindow, how: PcScroll): PcResult
    suspend fun key(window: PcWindow, key: PcKey): PcResult
    suspend fun move(window: PcWindow, how: PcMove): PcResult
    suspend fun showDesktop(): PcResult
    /** A ring around [element] for a few seconds; nothing is pressed. */
    suspend fun point(screen: PcScreen, element: PcElement): PcResult

    suspend fun state(): PcState
    /** Files of the user's own folders. [words] normalized; empty with [newest]. */
    suspend fun files(folder: String?): List<PcFile>
    suspend fun open(file: PcFile): String?
    /** The phone: no folder was given to Rick yet, said to the user. */
    fun filesMissing(): String? = null
    /** The phone: two apps at once; null where it cannot. */
    suspend fun together(first: String, second: String): PcResult? = null

    /** Between these two Esc and the user's hand on the mouse ([mouse]) stop the work. */
    suspend fun begin(mouse: Boolean)
    suspend fun end()

    suspend fun watchStart(): Boolean
    suspend fun watchEnd(): List<PcSeen>
}

/** Programs: the names people say for them, and the ones Rick keeps its hands off. */
object PcApps {
    private val NAMES = mapOf(
        "chrome" to "Chrome", "msedge" to "Edge", "firefox" to "Firefox", "opera" to "Opera", "brave" to "Brave", "vivaldi" to "Vivaldi", "browser" to "Yandex",
        "winword" to "Word", "excel" to "Excel", "powerpnt" to "PowerPoint", "outlook" to "Outlook", "olk" to "Outlook", "notepad" to "Not Defteri",
        "explorer" to "Dosya Gezgini", "spotify" to "Spotify", "whatsapp" to "WhatsApp", "whatsapp.root" to "WhatsApp", "telegram" to "Telegram", "discord" to "Discord",
        "steam" to "Steam", "vlc" to "VLC", "code" to "VS Code", "mspaint" to "Paint", "calculatorapp" to "Hesap Makinesi", "teams" to "Teams", "ms-teams" to "Teams",
        "acrobat" to "Acrobat", "acrord32" to "Acrobat Reader", "photoshop" to "Photoshop",
    )
    private val SAID = mapOf(
        "google chrome" to "chrome", "krom" to "chrome", "microsoft edge" to "msedge", "edge" to "msedge", "yandex" to "browser", "yandex browser" to "browser",
        "word" to "winword", "microsoft word" to "winword", "powerpoint" to "powerpnt", "sunum programi" to "powerpnt", "not defteri" to "notepad",
        "dosya gezgini" to "explorer", "gezgin" to "explorer", "vs code" to "code", "visual studio code" to "code", "paint" to "mspaint",
        "hesap makinesi" to "calculatorapp",
    )
    private val BROWSERS = setOf("chrome", "msedge", "firefox", "opera", "brave", "vivaldi", "browser", "zen", "librewolf", "waterfox", "chromium", "arc")

    /** Password keepers, command windows, system tools and permission questions: Rick never touches these. */
    private val HANDS_OFF = setOf(
        "cmd", "powershell", "pwsh", "powershell_ise", "windowsterminal", "wt", "openconsole", "conhost", "mintty", "wsl", "wslhost", "bash", "ubuntu", "debian",
        "alacritty", "wezterm-gui", "wezterm", "hyper", "tabby", "warp", "putty", "kitty", "mobaxterm", "winscp",
        "regedit", "mmc", "taskmgr", "gpedit", "secpol", "msconfig", "diskpart", "perfmon", "resmon", "eventvwr", "systemsettings", "systemsettingsadminflows", "control",
        "consent", "credentialuibroker", "credwiz", "logonui", "lockapp", "securityhealthsystray", "sechealthui", "runas",
        "1password", "bitwarden", "keepass", "keepassxc", "lastpass", "dashlane", "enpass", "nordpass", "protonpass", "proton pass", "roboform", "authy", "authy desktop", "winauth",
        "easyanticheat", "easyanticheat_eos", "beservice", "vgtray", "vgc",
    )

    fun nameOf(exe: String): String = NAMES[exe] ?: exe.replaceFirstChar { it.uppercase() }

    fun isBrowser(exe: String): Boolean = exe in BROWSERS || PhoneApps.isBrowser(exe)

    /** Why Rick will not act in this window; null: it may. */
    fun handsOff(w: PcWindow): String? = when {
        w.exe.isEmpty() -> "Öndeki programın ne olduğunu göremiyorum, o yüzden dokunmuyorum."
        w.exe in HANDS_OFF -> when (w.exe) {
            "cmd", "powershell", "pwsh", "powershell_ise", "windowsterminal", "wt", "openconsole", "conhost", "mintty", "wsl", "bash" ->
                "Komut pencerelerinde bir şey yapmıyorum: orada yanlış bir satır bilgisayara zarar verebilir."
            "1password", "bitwarden", "keepass", "keepassxc", "lastpass", "dashlane", "enpass", "nordpass", "protonpass", "proton pass", "roboform", "authy", "authy desktop", "winauth" ->
                "Şifre programlarına dokunmuyorum."
            else -> "Windows'un sistem ekranlarına dokunmuyorum; orayı siz kullanın."
        }
        w.admin -> "${w.app} yönetici olarak açık. Windows başka programların oraya dokunmasına izin vermiyor."
        else -> null
    }

    /** The open windows meant by [said] ("chrome", "Word'ü", "Not Defteri"), best first. */
    fun find(said: String, windows: List<PcWindow>): List<PcWindow> {
        for (form in PcNames.forms(said)) {
            val exe = SAID[form] ?: form.replace(" ", "")
            val byExe = windows.filter { it.exe == exe || PcNames.fold(it.app) == form }
            if (byExe.isNotEmpty()) return byExe
        }
        for (form in PcNames.forms(said)) {
            if (form.length < 3) continue
            val byTitle = windows.filter { (" " + PcNames.fold(it.title) + " ").contains(" $form") }
            if (byTitle.isNotEmpty()) return byTitle
            val byLabel = windows.filter { it.label.isNotEmpty() && PcNames.fold(it.label).startsWith(form) }
            if (byLabel.isNotEmpty()) return byLabel
        }
        return emptyList()
    }

    /** True when [said] is a program Rick knows by name, open or not. */
    fun known(said: String): Boolean = PcNames.forms(said).any { it in SAID || it in NAMES || NAMES.values.any { n -> PcNames.fold(n) == it } }
}
