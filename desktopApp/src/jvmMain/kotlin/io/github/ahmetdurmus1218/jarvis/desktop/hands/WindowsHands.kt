package io.github.ahmetdurmus1218.jarvis.desktop.hands

import io.github.ahmetdurmus1218.jarvis.core.pc.PcApps
import io.github.ahmetdurmus1218.jarvis.core.pc.PcDisk
import io.github.ahmetdurmus1218.jarvis.core.pc.PcElement
import io.github.ahmetdurmus1218.jarvis.core.pc.PcFile
import io.github.ahmetdurmus1218.jarvis.core.pc.PcFiles
import io.github.ahmetdurmus1218.jarvis.core.pc.PcHands
import io.github.ahmetdurmus1218.jarvis.core.pc.PcKey
import io.github.ahmetdurmus1218.jarvis.core.pc.PcMove
import io.github.ahmetdurmus1218.jarvis.core.pc.PcResult
import io.github.ahmetdurmus1218.jarvis.core.pc.PcRole
import io.github.ahmetdurmus1218.jarvis.core.pc.PcScreen
import io.github.ahmetdurmus1218.jarvis.core.pc.PcScroll
import io.github.ahmetdurmus1218.jarvis.core.pc.PcSeen
import io.github.ahmetdurmus1218.jarvis.core.pc.PcState
import io.github.ahmetdurmus1218.jarvis.core.pc.PcWindow
import io.github.ahmetdurmus1218.jarvis.desktop.vision.DesktopTextReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.util.Base64

/** [PcHands] on Windows: the helper program does the window work, this turns its answers into Rick's types. */
class WindowsHands(
    private val helper: HandsProcess,
    private val reader: DesktopTextReader?,
    private val folders: () -> Map<String, List<File>> = { UserFolders.known() },
    private val opener: (File) -> Unit = { java.awt.Desktop.getDesktop().open(it) },
    private val rickActive: () -> Boolean = { java.awt.Window.getWindows().any { it.isActive } },
) : PcHands {
    override fun rickInFront(): Boolean = rickActive()

    private fun JsonObject.str(k: String) = runCatching { this[k]?.jsonPrimitive?.contentOrNull }.getOrNull()
    private fun JsonObject.int(k: String) = runCatching { this[k]?.jsonPrimitive?.intOrNull }.getOrNull() ?: 0
    private fun JsonObject.bool(k: String) = runCatching { this[k]?.jsonPrimitive?.booleanOrNull }.getOrNull()
    private fun JsonObject.long(k: String) = runCatching { this[k]?.jsonPrimitive?.longOrNull }.getOrNull()

    private fun window(o: JsonObject?): PcWindow? = o?.let {
        PcWindow(it.str("id") ?: return null, it.str("title").orEmpty(), it.str("exe").orEmpty(), it.bool("admin") == true, it.int("x"), it.int("y"), it.int("w"), it.int("h"))
    }

    override suspend fun front(): PcWindow? = window(helper.ask("front").json?.get("window") as? JsonObject)

    override suspend fun windows(): List<PcWindow> =
        (helper.ask("windows").json?.get("windows") as? JsonArray).orEmpty().mapNotNull { window(it as? JsonObject) }

    override suspend fun look(links: Boolean): PcScreen? {
        val a = helper.ask("look", LOOK_MS) { put("links", links) }
        val w = window(a.json?.get("window") as? JsonObject) ?: return null
        val rows = (a.json?.get("elements") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.map { o ->
            PcElement(
                o.str("id").orEmpty(), PcRole.of(o.str("role").orEmpty()), o.str("name").orEmpty(), o.int("x"), o.int("y"), o.int("w"), o.int("h"),
                enabled = o.bool("enabled") != false, onScreen = o.bool("seen") != false, on = o.bool("on"), url = o.str("url"),
            )
        }
        return PcScreen(a.text("look").orEmpty(), w, rows)
    }

    override suspend fun lookAtPicture(): PcScreen? {
        val ocr = reader ?: return null
        val a = helper.ask("shot", LOOK_MS)
        val w = window(a.json?.get("window") as? JsonObject) ?: return null
        if (PcApps.handsOff(w) != null) return null
        val png = a.text("png")?.let { Base64.getDecoder().decode(it) } ?: return null
        val pieces = ocr.pieces(png) ?: return null
        return PcScreen("picture", w, pieces.mapIndexed { i, p -> PcElement("p$i", PcRole.OTHER, p.text, w.x + p.x, w.y + p.y, p.w, p.h, fromPicture = true) })
    }

    override suspend fun pageText(max: Int): String? {
        val w = front() ?: return null
        return helper.ask("text", LOOK_MS) { put("window", w.id); put("max", max) }.text("text")
    }

    /** [acts]: the request does something, so without an answer it may have happened. */
    private fun result(a: HandsProcess.Answer, acts: Boolean = true): PcResult {
        val o = a.json ?: return if (!a.started) PcResult.Refused(NO_HELPER) else PcResult.Failed("Program cevap vermedi.", sent = acts)
        if (a.ok) return PcResult.Done(o.bool("checked"))
        if (o.bool("stopped") == true) return PcResult.Stopped
        o.str("refused")?.let { return PcResult.Refused(it) }
        return PcResult.Failed("Windows bunu yapamadı (${o.str("failed") ?: "bilinmeyen hata"}).", sent = acts)
    }

    override suspend fun press(screen: PcScreen, element: PcElement): PcResult = result(
        if (element.fromPicture) helper.ask("click") { put("window", screen.window.id); put("x", element.x + element.w / 2); put("y", element.y + element.h / 2); put("back", true) }
        else helper.ask("press", 10_000) { put("look", screen.look); put("element", element.id); put("name", element.name); put("back", true) },
    )

    override suspend fun type(window: PcWindow, screen: PcScreen?, field: PcElement?, text: String, replace: Boolean): PcResult = result(
        helper.ask("type", 10_000L + text.length * 40L) {
            put("window", window.id)
            if (screen != null && field != null) { put("look", screen.look); put("element", field.id); put("name", field.name) }
            put("text", text)
            put("replace", replace)
            put("back", true)
        },
    )

    override suspend fun scroll(window: PcWindow, how: PcScroll): PcResult = result(helper.ask("scroll") { put("window", window.id); put("how", how.name); put("back", true) })
    override suspend fun key(window: PcWindow, key: PcKey): PcResult = result(helper.ask("key") { put("window", window.id); put("key", key.name); put("back", true) })
    override suspend fun move(window: PcWindow, how: PcMove): PcResult = result(helper.ask("move") { put("window", window.id); put("how", how.name) })
    override suspend fun showDesktop(): PcResult = result(helper.ask("desktop"))

    override suspend fun point(screen: PcScreen, element: PcElement): PcResult = result(
        helper.ask("point") {
            if (element.fromPicture) { put("x", element.x); put("y", element.y); put("w", element.w); put("h", element.h) }
            else { put("look", screen.look); put("element", element.id); put("name", element.name) }
        },
        acts = false,
    )

    override suspend fun state(): PcState = withContext(Dispatchers.IO) {
        val disks = runCatching {
            java.nio.file.FileSystems.getDefault().rootDirectories.mapNotNull { root ->
                runCatching {
                    val s = java.nio.file.Files.getFileStore(root)
                    PcDisk(root.toString().trimEnd('\\'), s.usableSpace, s.totalSpace).takeIf { it.totalBytes > MIN_DISK }
                }.getOrNull()
            }
        }.getOrDefault(emptyList())
        val o = helper.ask("state", 12_000).json
        val os = java.lang.management.ManagementFactory.getOperatingSystemMXBean() as? com.sun.management.OperatingSystemMXBean
        PcState(
            disks,
            o?.long("memUsed") ?: os?.let { it.totalMemorySize - it.freeMemorySize }, o?.long("memTotal") ?: os?.totalMemorySize,
            o?.str("gpuName"), o?.long("gpuUsed"), o?.long("gpuTotal"), o?.long("gpuLoad")?.toInt(),
        )
    }

    override suspend fun files(folder: String?): List<PcFile> = withContext(Dispatchers.IO) { UserFolders.walk(folders().filterKeys { folder == null || it == folder }) }

    override suspend fun open(file: PcFile): String? = withContext(Dispatchers.IO) {
        val f = File(file.path)
        // Looked at again right before: the user's own folders only, and never something that runs.
        val real = runCatching { f.canonicalFile }.getOrNull() ?: return@withContext "Dosyayı açamadım."
        val inside = folders().values.flatten().any { r -> runCatching { real.toPath().startsWith(r.canonicalFile.toPath()) }.getOrDefault(false) }
        when {
            !real.exists() -> "Dosya artık yerinde değil."
            !inside -> "Yalnızca kendi klasörlerinizdeki dosyaları açarım."
            real.isDirectory -> runCatching { opener(real) }.fold({ null }, { "Klasörü açamadım." })
            !PcFiles.openable(real.name) -> "Program çalıştırabilen dosyaları açmam."
            else -> runCatching { opener(real) }.fold({ null }, { "Bu dosyayı açacak bir program kurulu değil gibi görünüyor." })
        }
    }

    override suspend fun begin(mouse: Boolean) { helper.ask("begin") { put("mouse", mouse) } }
    override suspend fun end() { helper.ask("end") }

    override suspend fun watchStart(): Boolean = helper.ask("watch").ok
    override suspend fun watchEnd(): List<PcSeen> = (helper.ask("watched").json?.get("steps") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { o ->
        val exe = o.str("exe").orEmpty()
        val name = o.str("name").orEmpty()
        if (name.isEmpty()) null else if (o.str("kind") == "typed") PcSeen.Typed(exe, name) else PcSeen.Pressed(exe, PcRole.of(o.str("role").orEmpty()), name)
    }

    private companion object {
        const val LOOK_MS = 12_000L
        const val MIN_DISK = 1L shl 30
        const val NO_HELPER = "Ekran yardımcısı bu kurulumda bulunamadı."
    }
}

/** The user's own folders, where Rick may look for a file: never the disk as a whole, never program folders. */
object UserFolders {
    private val NAMES = mapOf(
        "Desktop" to listOf("Desktop", "Masaüstü"), "Documents" to listOf("Documents", "Belgeler"), "Downloads" to listOf("Downloads", "İndirilenler"),
        "Pictures" to listOf("Pictures", "Resimler"), "Videos" to listOf("Videos", "Videolar"), "Music" to listOf("Music", "Müzik"),
    )
    private val SHOWN = mapOf("Desktop" to "Masaüstü", "Documents" to "Belgeler", "Downloads" to "İndirilenler", "Pictures" to "Resimler", "Videos" to "Videolar", "Music" to "Müzik")

    fun known(home: File = File(System.getProperty("user.home")), oneDrive: File? = System.getenv("OneDrive")?.takeIf { it.isNotBlank() }?.let(::File)): Map<String, List<File>> =
        NAMES.mapValues { (_, names) -> listOfNotNull(home, oneDrive).flatMap { base -> names.map { File(base, it) } }.filter { it.isDirectory }.distinctBy { runCatching { it.canonicalPath }.getOrDefault(it.path) } }

    /** What is in [folders], a few levels down. Bounded: a huge folder costs a few seconds, not a search of the disk. */
    fun walk(folders: Map<String, List<File>>, most: Int = 40_000, waitMs: Long = 4_000): List<PcFile> {
        val until = System.nanoTime() + waitMs * 1_000_000
        val out = ArrayList<PcFile>()
        val queue = ArrayDeque<Triple<File, String, Int>>()
        for ((key, dirs) in folders) for (d in dirs) {
            out += PcFile(d.path, key, "", d.lastModified(), isFolder = true)
            queue += Triple(d, SHOWN[key] ?: key, 0)
        }
        while (queue.isNotEmpty() && out.size < most && System.nanoTime() < until) {
            val (dir, shown, depth) = queue.removeFirst()
            for (f in dir.listFiles().orEmpty()) {
                if (f.isHidden || f.name.startsWith(".") || java.nio.file.Files.isSymbolicLink(f.toPath())) continue
                if (f.isDirectory) {
                    if (f.name in SKIP) continue
                    out += PcFile(f.path, f.name, shown, f.lastModified(), isFolder = true)
                    if (depth < DEPTH) queue += Triple(f, if (depth == 0) "$shown › ${f.name}" else shown, depth + 1)
                } else if (PcFiles.openable(f.name)) out += PcFile(f.path, f.name, shown, f.lastModified())
            }
        }
        return out
    }

    private const val DEPTH = 5
    private val SKIP = setOf("node_modules", "AppData", "venv", "__pycache__", "build", "target")
}
