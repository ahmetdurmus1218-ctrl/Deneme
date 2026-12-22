package io.github.ahmetdurmus1218.jarvis.desktop

import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.desktop.kapi.DesktopKapi
import io.github.ahmetdurmus1218.jarvis.ui.ImportOutcome
import io.github.ahmetdurmus1218.jarvis.ui.ModelStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import javax.swing.SwingUtilities
import kotlin.coroutines.resume

/** How deep the model search looks into each folder. */
private const val SEARCH_DEPTH = 5

/**
 * Where model files may already be on this PC: the folder of the version before the rename, the
 * user's Downloads / Desktop / Documents, and the model folders of Hugging Face, LM Studio and Ollama.
 */
fun defaultModelSearchRoots(): List<File> {
    val home = File(System.getProperty("user.home"))
    val local = System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }?.let(::File)
    return listOfNotNull(
        local?.let { File(it, "Jarvis") }, local?.let { File(it, "Rick") },
        File(home, "Downloads"), File(home, "İndirilenler"), File(home, "Desktop"), File(home, "Masaüstü"),
        File(home, "Documents"), File(home, "Belgeler"),
        File(home, ".cache/huggingface/hub"), File(home, ".lmstudio/models"), File(home, ".cache/lm-studio/models"),
        File(home, ".ollama/models/blobs"),
    )
}

/**
 * Rick's own data (models, memory, chats, settings): %LOCALAPPDATA%\RickVeri on Windows,
 * ~/.local/share/RickVeri elsewhere.
 *
 * Never the program's folder (D131). The MSI installs per user into %LOCALAPPDATA%\Rick, and jpackage's
 * installer removes that whole folder when the program is uninstalled, which every update does to the
 * old version. Up to v1.24.4 the data lived there too, so each update deleted every model.
 */
fun dataDir(): File = sharedDataDir

private val sharedDataDir: File by lazy {
    val local = System.getenv("LOCALAPPDATA")
    val base = if (!local.isNullOrBlank()) File(local) else File(System.getProperty("user.home"), ".local/share")
    dataDirIn(base)
}

/** The data folder's name; must differ from the MSI's install folder ("Rick", see build.gradle.kts). */
internal const val DATA_FOLDER = "RickVeri"

/** What the MSI itself puts in %LOCALAPPDATA%\Rick: left there when the data moves out. */
private val PROGRAM_ENTRIES = setOf("app", "runtime", "acestep", "rick.exe", "rick-kapi.exe")

private fun isProgramEntry(f: File): Boolean {
    val n = f.name.lowercase()
    return n in PROGRAM_ENTRIES || (f.isFile && (n.endsWith(".exe") || n.endsWith(".dll") || n.endsWith(".ico")))
}

internal fun dataDirIn(base: File): File {
    val dir = File(base, DATA_FOLDER)
    if (!dir.exists()) {
        // v1.24.4 and before: data beside the program in "Rick"; before the rename, in "Jarvis".
        for (old in listOf(File(base, "Rick"), File(base, "Jarvis"))) {
            val entries = old.listFiles()?.filterNot(::isProgramEntry).orEmpty()
            if (entries.isEmpty()) continue
            dir.mkdirs()
            for (e in entries) {
                val to = File(dir, e.name)
                if (to.exists()) continue
                // Same volume: a rename, instant even for gigabytes of models. Nothing is deleted.
                if (!e.renameTo(to)) runCatching { e.copyRecursively(to, overwrite = false) }
            }
        }
    }
    return dir.apply { mkdirs() }
}

class DesktopModelStorage(
    private val dir: File,
    private val partialDir: File,
    /** Where model files may already be: see [defaultModelSearchRoots]. */
    private val searchRoots: () -> List<File> = ::defaultModelSearchRoots,
) : ModelStorage {
    private val unverifiedDir = File(dir, "dogrulanmamis")
    /** Folders the user added with "Klasörde bul", one path per line. */
    private val foldersFile = File(dir, "arama-klasorleri.txt")

    init { dir.mkdirs() }

    private fun file(item: LockedItem) = File(dir, item.fileName)
    private fun marker(item: LockedItem) = File(dir, item.fileName + ".verified")

    override fun isInstalled(item: LockedItem): Boolean {
        val f = file(item)
        val m = marker(item)
        return f.isFile && f.length() == item.size && m.isFile && m.readText().trim().equals(item.sha256, ignoreCase = true)
    }

    override fun pathOf(item: LockedItem): String = file(item).absolutePath

    /** rick-kapi resumes into "<sha256>.part" (see DesktopKapi.partialFile). */
    override fun partialBytes(item: LockedItem): Long = File(partialDir, item.sha256 + ".part").let { if (it.isFile) it.length() else 0L }

    override fun commit(item: LockedItem, tempPath: String) {
        val src = File(tempPath)
        val dst = file(item)
        dst.delete()
        if (!src.renameTo(dst)) {
            src.copyTo(dst, overwrite = true)
            src.delete()
        }
        marker(item).writeText(item.sha256)
    }

    override fun delete(item: LockedItem) {
        marker(item).delete()
        val f = file(item)
        // A file mapped into memory (the map) stays "in use" on Windows until Java has cleaned the mapping up.
        var tries = 0
        while (!f.delete() && f.exists() && tries++ < 6) { System.gc(); Thread.sleep(60) }
        if (f.exists()) f.deleteOnExit()
    }

    override fun deleteTemp(tempPath: String) {
        File(tempPath).delete()
    }

    /** Downloads whose hash did not match, set aside (D91). Never deleted unless the user asks. */
    private val quarantineDir = File(dir, "hatali")

    override fun quarantine(item: LockedItem, tempPath: String) {
        val src = File(tempPath)
        if (!src.isFile) return
        quarantineDir.mkdirs()
        var dst = File(quarantineDir, item.fileName)
        var n = 2
        while (dst.exists()) dst = File(quarantineDir, item.fileName.substringBeforeLast('.') + "-$n." + item.fileName.substringAfterLast('.', "bin")).also { n++ }
        if (!src.renameTo(dst)) {
            src.copyTo(dst, overwrite = false)
            src.delete()
        }
        // rick-kapi's piece record described the file that just moved; a new download starts clean.
        File(partialDir, item.sha256 + ".prefix").delete()
    }

    override suspend fun check(item: LockedItem, onBytes: (Long) -> Unit) = withContext(Dispatchers.IO) {
        val job = currentCoroutineContext()
        io.github.ahmetdurmus1218.jarvis.core.models.InstalledFile.check(file(item), marker(item), item, onBytes) { job.isActive }
            ?: throw kotlinx.coroutines.CancellationException("stopped")
    }

    override fun setAsideDamaged(item: LockedItem) =
        io.github.ahmetdurmus1218.jarvis.core.models.InstalledFile.setAside(file(item), marker(item), quarantineDir)

    override fun quarantinedFiles(): List<Pair<String, Long>> =
        quarantineDir.listFiles()?.filter { it.isFile }?.map { it.name to it.length() }.orEmpty().sortedBy { it.first }

    override fun deleteQuarantined(name: String) {
        val f = File(quarantineDir, name)
        if (f.parentFile?.canonicalPath == quarantineDir.canonicalPath) f.delete()
    }

    override fun importedUnverifiedFiles(): List<String> = unverifiedDir.listFiles()?.map { it.name }.orEmpty().sorted()

    override fun keepUnverified(tempPath: String, fileName: String) {
        unverifiedDir.mkdirs()
        val dst = File(unverifiedDir, fileName.replace(Regex("[^A-Za-z0-9._-]"), "_"))
        val src = File(tempPath)
        if (!src.renameTo(dst)) {
            src.copyTo(dst, overwrite = true)
            src.delete()
        }
    }

    override suspend fun pickSearchFolder(): Boolean {
        val chosen: File? = suspendCancellableCoroutine { cont ->
            SwingUtilities.invokeLater {
                val chooser = javax.swing.JFileChooser().apply {
                    dialogTitle = "Model dosyalarının olduğu klasörü seçin"
                    fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY
                }
                val f = if (chooser.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
                if (cont.isActive) cont.resume(f)
            }
        }
        if (chosen == null || !chosen.isDirectory) return false
        addSearchFolder(chosen)
        return true
    }

    fun addSearchFolder(folder: File) {
        if (savedFolders().none { it.absolutePath == folder.absolutePath }) foldersFile.appendText(folder.absolutePath + "\n")
    }

    private fun savedFolders(): List<File> =
        foldersFile.takeIf { it.isFile }?.readLines().orEmpty().filter { it.isNotBlank() }.map(::File)

    override suspend fun adoptExisting(items: List<LockedItem>, onCandidate: (LockedItem) -> Unit): Set<String> = withContext(Dispatchers.IO) {
        val wanted = items.filterNot(::isInstalled)
        if (wanted.isEmpty()) return@withContext emptySet()
        val own = dir.canonicalFile
        val adopted = mutableSetOf<String>()
        val roots = (savedFolders() + searchRoots()).filter { it.isDirectory }.distinctBy { it.canonicalPath }
        for (root in roots) {
            val left = wanted.filter { it.id !in adopted }
            if (left.isEmpty()) break
            val files = root.walkTopDown()
                .onEnter { d -> d == root || (!d.name.startsWith(".") && !d.canonicalFile.startsWith(own)) }
                .maxDepth(SEARCH_DEPTH)
                .filter { it.isFile }
            for (f in files) {
                val item = left.firstOrNull { it.id !in adopted && matches(it, f) } ?: continue
                onCandidate(item)
                if (runCatching { adopt(item, f) }.getOrDefault(false)) adopted += item.id
            }
        }
        adopted
    }

    /** Same name and size (other programs keep the original file name; Ollama names blobs by SHA-256). */
    private fun matches(item: LockedItem, f: File): Boolean =
        (f.name.equals(item.fileName, ignoreCase = true) || f.name.equals("sha256-" + item.sha256, ignoreCase = true)) &&
            f.length() == item.size

    /** Hash-checks [found] and puts it in place: a hard link (no extra space) on the same disk, else a copy. */
    private fun adopt(item: LockedItem, found: File): Boolean {
        val real = runCatching { found.toPath().toRealPath().toFile() }.getOrDefault(found)
        val (sha, size) = DesktopKapi.sha256(real)
        if (!sha.equals(item.sha256, ignoreCase = true) || size != item.size) return false
        partialDir.mkdirs()
        val tmp = File(partialDir, "found-" + System.nanoTime())
        val linked = runCatching { java.nio.file.Files.createLink(tmp.toPath(), real.toPath()) }.isSuccess
        if (!linked) {
            real.copyTo(tmp, overwrite = true)
            // A copy is a new file: check it once more before trusting it.
            if (!DesktopKapi.sha256(tmp).first.equals(item.sha256, ignoreCase = true)) {
                tmp.delete()
                return false
            }
        }
        commit(item, tmp.absolutePath)
        return true
    }

    override suspend fun pickAndImport(): ImportOutcome {
        val chosen: File = suspendCancellableCoroutine { cont ->
            SwingUtilities.invokeLater {
                val dialog = FileDialog(null as Frame?, "Model dosyası seçin", FileDialog.LOAD)
                dialog.isVisible = true
                val f = dialog.files.firstOrNull()
                if (cont.isActive) cont.resume(f ?: File(""))
            }
        }
        if (chosen.path.isEmpty()) return ImportOutcome.Cancelled
        return withContext(Dispatchers.IO) {
            try {
                partialDir.mkdirs()
                val tmp = File(partialDir, "import-" + System.nanoTime())
                chosen.copyTo(tmp, overwrite = true)
                val (sha, size) = DesktopKapi.sha256(tmp)
                ImportOutcome.Imported(tmp.absolutePath, chosen.name, sha, size)
            } catch (e: Exception) {
                ImportOutcome.Failed(e.message ?: "İçe aktarma başarısız")
            }
        }
    }
}
