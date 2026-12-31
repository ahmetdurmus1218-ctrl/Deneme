package io.github.ahmetdurmus1218.jarvis.android

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import io.github.ahmetdurmus1218.jarvis.core.models.BundleFolder
import io.github.ahmetdurmus1218.jarvis.core.models.FileBundle
import io.github.ahmetdurmus1218.jarvis.core.models.FileState
import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.PieceSet
import io.github.ahmetdurmus1218.jarvis.ui.ImportOutcome
import io.github.ahmetdurmus1218.jarvis.ui.ModelStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

object Hashing {
    /** Returns (sha256 hex, byte count). */
    fun sha256(file: File): Pair<String, Long> = file.inputStream().use { input ->
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(1 shl 20)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            md.update(buf, 0, n)
            total += n
        }
        md.digest().joinToString("") { "%02x".format(it) } to total
    }
}

/**
 * Model files live in Kale's private storage: files/models/<file>. A sibling "<file>.verified"
 * holds the SHA-256 that matched models.lock.json; without it the file does not count as installed.
 */
class AndroidModelStorage(
    private val context: Context,
    /** Folder picker for "Klasörde bul"; the chosen folder is remembered (persisted read permission). */
    private val folderPicker: suspend () -> Uri? = { null },
    private val picker: suspend () -> Uri?,
) : ModelStorage {
    private val dir: File get() = File(context.filesDir, "models").apply { mkdirs() }
    private val partialDir: File get() = File(dir, ".partial").apply { mkdirs() }
    private val unverifiedDir: File get() = File(dir, "dogrulanmamis").apply { mkdirs() }

    fun partialFile(item: LockedItem) = File(partialDir, item.sha256 + ".part")

    /**
     * Which pieces of [partialFile] are complete, as Kapı reports them (D84). Kept here, next to the
     * file Rick owns, so a reinstalled or cleared Kapı still continues where the download stopped.
     */
    fun piecesFile(item: LockedItem) = File(partialDir, item.sha256 + ".pieces")

    fun readPieces(item: LockedItem): String? = piecesFile(item).takeIf { it.isFile }?.let { runCatching { it.readText() }.getOrNull() }

    /** Atomic (temporary file + rename), so a crash never leaves half a record. Null deletes it. */
    fun writePieces(item: LockedItem, record: String?) {
        val target = piecesFile(item)
        if (record == null) { target.delete(); return }
        runCatching {
            val tmp = File(partialDir, item.sha256 + ".pieces.tmp")
            tmp.writeText(record)
            if (!tmp.renameTo(target)) { target.delete(); tmp.renameTo(target) }
        }
    }

    private fun file(item: LockedItem) = File(dir, item.fileName)
    private fun marker(item: LockedItem) = File(dir, item.fileName + ".verified")

    // ---- A model that is a folder of many files (D169) ----

    fun freeBytes(): Long = dir.usableSpace

    fun partialBundle(item: LockedItem, bundle: FileBundle) = BundleFolder(bundle, File(partialDir, item.sha256 + ".parts"))

    fun finishedPieces(item: LockedItem, bundle: FileBundle): PieceSet =
        // Without the files an old record means nothing.
        (if (partialBundle(item, bundle).folder.isDirectory) PieceSet.decode(readPieces(item), bundle.pieces.size) else null) ?: PieceSet(bundle.pieces.size)

    /** What the last [check] found wrong, so that only those pieces are fetched again. */
    private val damagedPieces = java.util.concurrent.ConcurrentHashMap<String, Set<Int>>()

    /** Hundreds of files, some of them gigabytes: out of sight at once, deleted in the background. */
    private fun discard(folder: File) {
        if (!folder.exists()) return
        val gone = File(partialDir, "silinen-" + System.nanoTime())
        val target = if (folder.renameTo(gone)) gone else folder
        kotlin.concurrent.thread(name = "rick-bundle-delete") { target.deleteRecursively() }
    }

    init {
        // A deletion that the end of the app cut short.
        partialDir.listFiles { f -> f.name.startsWith("silinen-") }?.takeIf { it.isNotEmpty() }?.let { left ->
            kotlin.concurrent.thread(name = "rick-bundle-delete") { left.forEach { it.deleteRecursively() } }
        }
    }

    override fun isInstalled(item: LockedItem): Boolean {
        val f = file(item)
        val m = marker(item)
        FileBundle.of(item)?.let { b ->
            return m.isFile && m.readText().trim().equals(item.sha256, ignoreCase = true) && (f.list()?.size ?: 0) >= b.files.size
        }
        return f.isFile && f.length() == item.size && m.isFile && m.readText().trim().equals(item.sha256, ignoreCase = true)
    }

    override fun pathOf(item: LockedItem): String = file(item).absolutePath

    override fun partialBytes(item: LockedItem): Long = FileBundle.of(item)?.let { it.bytesOf(finishedPieces(item, it)) } ?: partialFile(item).let { if (it.isFile) it.length() else 0L }

    override fun commit(item: LockedItem, tempPath: String) {
        val src = File(tempPath)
        val dst = file(item)
        if (FileBundle.of(item) != null) {
            marker(item).delete()
            discard(dst)
            if (!src.renameTo(dst)) throw java.io.IOException("Klasör yerine konamadı")
            marker(item).writeText(item.sha256)
            piecesFile(item).delete()
            return
        }
        dst.delete()
        if (!src.renameTo(dst)) {
            src.copyTo(dst, overwrite = true)
            src.delete()
        }
        marker(item).writeText(item.sha256)
        piecesFile(item).delete()
    }

    /** Set by the brain: an engine that still holds the files would keep their room on the phone taken. */
    @Volatile var beforeBundleDelete: () -> Unit = {}

    override fun delete(item: LockedItem) {
        FileBundle.of(item)?.let { b ->
            marker(item).delete()
            beforeBundleDelete()
            discard(file(item))
            discard(partialBundle(item, b).folder)
            piecesFile(item).delete()
            return
        }
        file(item).delete()
        marker(item).delete()
        partialFile(item).delete()
        piecesFile(item).delete()
    }

    override fun deleteTemp(tempPath: String) {
        File(tempPath).delete()
        if (tempPath.endsWith(".part")) File(tempPath.removeSuffix(".part") + ".pieces").delete()
    }

    /** Downloads whose hash did not match, set aside (D91). Never deleted unless the user asks. */
    private val quarantineDir: File get() = File(dir, "hatali").apply { mkdirs() }

    override fun quarantine(item: LockedItem, tempPath: String) {
        val src = File(tempPath)
        if (src.isFile) {
            var dst = File(quarantineDir, item.fileName)
            var n = 2
            while (dst.exists()) dst = File(quarantineDir, item.fileName.substringBeforeLast('.') + "-$n." + item.fileName.substringAfterLast('.', "bin")).also { n++ }
            if (!src.renameTo(dst)) {
                src.copyTo(dst, overwrite = false)
                src.delete()
            }
        }
        // The pieces record described the file that just moved; a new download starts clean.
        piecesFile(item).delete()
    }

    override suspend fun check(item: LockedItem, onBytes: (Long) -> Unit) = withContext(Dispatchers.IO) {
        val job = currentCoroutineContext()
        FileBundle.of(item)?.let { b ->
            if (!marker(item).isFile) return@withContext FileState.MISSING
            val bad = BundleFolder(b, file(item)).damaged(onBytes = onBytes) { job.isActive } ?: throw kotlinx.coroutines.CancellationException("stopped")
            damagedPieces[item.id] = bad
            return@withContext if (bad.isEmpty()) FileState.SOUND else FileState.DAMAGED
        }
        io.github.ahmetdurmus1218.jarvis.core.models.InstalledFile.check(file(item), marker(item), item, onBytes) { job.isActive }
            ?: throw kotlinx.coroutines.CancellationException("stopped")
    }

    override fun setAsideDamaged(item: LockedItem) {
        val b = FileBundle.of(item) ?: return io.github.ahmetdurmus1218.jarvis.core.models.InstalledFile.setAside(file(item), marker(item), quarantineDir)
        // The folder becomes an unfinished download again that lacks only the damaged pieces.
        marker(item).delete()
        val bad = damagedPieces.remove(item.id).orEmpty()
        val back = partialBundle(item, b).folder
        discard(back)
        if (file(item).renameTo(back)) writePieces(item, PieceSet(b.pieces.size).also { s -> b.pieces.forEach { s[it.index] = it.index !in bad } }.encode())
    }

    override fun quarantinedFiles(): List<Pair<String, Long>> =
        quarantineDir.listFiles()?.filter { it.isFile }?.map { it.name to it.length() }.orEmpty().sortedBy { it.first }

    override fun deleteQuarantined(name: String) {
        val f = File(quarantineDir, name)
        if (f.parentFile?.canonicalPath == quarantineDir.canonicalPath) f.delete()
    }

    override fun importedUnverifiedFiles(): List<String> = unverifiedDir.listFiles()?.map { it.name }.orEmpty().sorted()

    override fun keepUnverified(tempPath: String, fileName: String) {
        val safe = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val src = File(tempPath)
        val dst = File(unverifiedDir, safe)
        if (!src.renameTo(dst)) {
            src.copyTo(dst, overwrite = true)
            src.delete()
        }
    }

    override suspend fun pickSearchFolder(): Boolean {
        val tree = folderPicker() ?: return false
        return runCatching {
            context.contentResolver.takePersistableUriPermission(tree, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }.isSuccess
    }

    private data class Found(val uri: Uri, val name: String, val size: Long)

    /** Files under a granted folder, a few levels deep, without any storage permission (SAF). */
    private fun listTree(tree: Uri): List<Found> {
        val resolver = context.contentResolver
        val out = mutableListOf<Found>()
        fun walk(docId: String, depth: Int) {
            val children = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
            val cols = arrayOf(
                android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                android.provider.DocumentsContract.Document.COLUMN_SIZE,
                android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE,
            )
            resolver.query(children, cols, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0) ?: continue
                    val name = c.getString(1) ?: continue
                    if (c.getString(3) == android.provider.DocumentsContract.Document.MIME_TYPE_DIR) {
                        if (depth < SEARCH_DEPTH && !name.startsWith(".")) walk(id, depth + 1)
                    } else {
                        out += Found(android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, id), name, if (c.isNull(2)) -1 else c.getLong(2))
                    }
                }
            }
        }
        walk(android.provider.DocumentsContract.getTreeDocumentId(tree), 0)
        return out
    }

    override suspend fun adoptExisting(items: List<LockedItem>, onCandidate: (LockedItem) -> Unit): Set<String> = withContext(Dispatchers.IO) {
        val wanted = items.filterNot(::isInstalled)
        val trees = context.contentResolver.persistedUriPermissions.filter { it.isReadPermission }.map { it.uri }
        if (wanted.isEmpty() || trees.isEmpty()) return@withContext emptySet()
        val adopted = mutableSetOf<String>()
        for (tree in trees) {
            val files = runCatching { listTree(tree) }.getOrDefault(emptyList())
            for (item in wanted) {
                if (item.id in adopted) continue
                val f = files.firstOrNull { it.name.equals(item.fileName, ignoreCase = true) && it.size == item.size } ?: continue
                onCandidate(item)
                if (runCatching { copyVerified(item, f.uri) }.getOrDefault(false)) adopted += item.id
            }
        }
        adopted
    }

    /** Copies [uri] into place while hashing it; kept only if the SHA-256 matches the lock. */
    private fun copyVerified(item: LockedItem, uri: Uri): Boolean {
        val tmp = File(partialDir, "found-" + System.nanoTime())
        val md = MessageDigest.getInstance("SHA-256")
        var total = 0L
        context.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "Dosya açılamadı" }
            tmp.outputStream().use { out ->
                val buf = ByteArray(1 shl 20)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                    out.write(buf, 0, n)
                    total += n
                }
            }
        }
        val sha = md.digest().joinToString("") { "%02x".format(it) }
        if (!sha.equals(item.sha256, ignoreCase = true) || total != item.size) {
            tmp.delete()
            return false
        }
        commit(item, tmp.absolutePath)
        return true
    }

    override suspend fun pickAndImport(): ImportOutcome {
        val uri = picker() ?: return ImportOutcome.Cancelled
        return withContext(Dispatchers.IO) {
            try {
                val name = displayName(uri) ?: "dosya"
                val tmp = File(partialDir, "import-" + System.nanoTime())
                val md = MessageDigest.getInstance("SHA-256")
                var total = 0L
                context.contentResolver.openInputStream(uri).use { input ->
                    requireNotNull(input) { "Dosya açılamadı" }
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(1 shl 20)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            md.update(buf, 0, n)
                            out.write(buf, 0, n)
                            total += n
                        }
                    }
                }
                ImportOutcome.Imported(tmp.absolutePath, name, md.digest().joinToString("") { "%02x".format(it) }, total)
            } catch (e: Exception) {
                ImportOutcome.Failed(e.message ?: "İçe aktarma başarısız")
            }
        }
    }

    private companion object {
        const val SEARCH_DEPTH = 3
    }

    private fun displayName(uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
}
