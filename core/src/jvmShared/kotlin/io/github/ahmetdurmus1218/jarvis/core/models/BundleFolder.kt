package io.github.ahmetdurmus1218.jarvis.core.models

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

/** The SHA-256 of the list itself, which models.lock.json names. */
fun FileBundle.listSha256(): String = MessageDigest.getInstance("SHA-256").digest(text.encodeToByteArray()).joinToString("") { "%02x".format(it) }

/** The folder of a [FileBundle] on disk (D169). */
class BundleFolder(val bundle: FileBundle, val folder: File) {
    /** The file with that number, at its full size. What is not written yet is empty and takes no room. */
    fun prepare(index: Int): File {
        val f = bundle.files[index]
        folder.mkdirs()
        val file = File(folder, f.name)
        if (!file.isFile || file.length() != f.size) RandomAccessFile(file, "rw").use { it.setLength(f.size) }
        return file
    }

    /** Every file is there and has its size (their contents are not read). */
    fun looksWhole(): Boolean = folder.isDirectory && bundle.files.all { File(folder, it.name).length() == it.size }

    /**
     * Reads the pieces [which] again and returns the ones whose SHA-256 is wrong; null when stopped. Several threads, since a
     * phone's storage gives much more than one core can hash. [onBytes]: read so far.
     */
    fun damaged(which: (Int) -> Boolean = { true }, threads: Int = 4, onBytes: (Long) -> Unit = {}, keepGoing: () -> Boolean = { true }): Set<Int>? {
        val todo = bundle.pieces.filter { which(it.index) }
        val next = AtomicInteger()
        val read = AtomicLong()
        val stopped = AtomicBoolean()
        val bad = ConcurrentLinkedQueue<Int>()
        List(threads.coerceIn(1, 8)) {
            thread(name = "rick-bundle-check") {
                val buffer = ByteBuffer.allocate(1 shl 20)
                val md = MessageDigest.getInstance("SHA-256")
                while (!stopped.get()) {
                    val p = todo.getOrNull(next.getAndIncrement()) ?: break
                    if (!keepGoing()) { stopped.set(true); break }
                    val ok = try {
                        sha256(File(folder, p.file.name), p, md, buffer) { n -> onBytes(read.addAndGet(n)) } == p.sha256
                    } catch (_: IOException) {
                        false // not there, or the disk cannot give the bytes back
                    }
                    if (!ok) bad += p.index
                }
            }
        }.forEach { it.join() }
        return if (stopped.get()) null else bad.toSortedSet()
    }

    private fun sha256(file: File, p: FileBundle.Piece, md: MessageDigest, buffer: ByteBuffer, onBytes: (Long) -> Unit): String {
        md.reset()
        java.io.FileInputStream(file).use { input ->
            var at = p.offset
            val end = p.offset + p.length
            while (at < end) {
                buffer.clear()
                buffer.limit(minOf(buffer.capacity().toLong(), end - at).toInt())
                val n = input.channel.read(buffer, at)
                if (n <= 0) break
                buffer.flip()
                md.update(buffer)
                at += n
                onBytes(n.toLong())
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
