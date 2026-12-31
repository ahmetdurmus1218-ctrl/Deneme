package io.github.ahmetdurmus1218.jarvis.gate

import io.github.ahmetdurmus1218.jarvis.core.models.FileBundle
import io.github.ahmetdurmus1218.jarvis.core.models.PieceSet
import io.github.ahmetdurmus1218.jarvis.core.net.ParallelRanges
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Downloads a model that is a folder of many files (D169), several pieces at a time. Every request goes through
 * [GateDownloader.open], so the same rules hold: HTTPS only, pinned certificates, the host list checked on every redirect.
 * A piece counts only when its SHA-256 is right and it is on the disk; a piece that came wrong is fetched again.
 */
class GateBundle(
    private val gate: GateDownloader,
    private val lanes: Int = 6,
    private val retryDelayMs: Long = ParallelRanges.RETRY_DELAY_MS,
) {
    /** One open file and how many of its pieces are still to come; closed with the last one. */
    private class Target(val out: FileOutputStream, var left: Int)

    private class Damaged(message: String) : IOException(message)

    /**
     * Fetches the pieces that [done] does not have. [open] gives the file to write to, at its full size. [onPiece] is called
     * after every finished piece, one at a time. Returns the host the last piece came from. Whatever ends it early, the
     * finished pieces stay and the next call goes on from there.
     */
    fun download(
        bundle: FileBundle, done: PieceSet, cancelled: AtomicBoolean,
        open: (FileBundle.File) -> FileOutputStream, onPiece: (Int) -> Unit, progress: (Long) -> Unit,
    ): String {
        val queue = ArrayDeque(bundle.pieces.filter { !done[it.index] })
        val total = AtomicLong(bundle.bytesOf(done))
        val leftOf = queue.groupingBy { it.file.index }.eachCount()
        val targets = HashMap<Int, Target>()
        val lock = Any()
        // Where the hub says a file really lies: asking again for every piece takes longer than most of the pieces.
        val there = ConcurrentHashMap<Int, String>()
        val lastReport = AtomicLong(0)
        val damaged = ConcurrentHashMap<Int, Int>()
        var host = bundle.files[0].url.substringAfter("://").substringBefore('/')
        var working = 0
        var lastError: IOException? = null
        val report = {
            val now = System.currentTimeMillis()
            val last = lastReport.get()
            if (now - last > 400 && lastReport.compareAndSet(last, now)) progress(total.get())
        }
        // Asking Rick for a file may wait, so it is not done under [lock]; one lane asks, others wait for that file only.
        val opening = Array(bundle.files.size) { Any() }
        fun target(f: FileBundle.File): Target = synchronized(opening[f.index]) {
            synchronized(lock) { targets[f.index] } ?: Target(open(f), leftOf.getValue(f.index)).also { t -> synchronized(lock) { targets[f.index] = t } }
        }

        suspend fun fetch(p: FileBundle.Piece) {
            val out = target(p.file).out.channel
            var got = 0L
            try {
                val known = there[p.file.index]
                gate.open(known ?: p.file.url, "bytes=${p.offset}-${p.offset + p.length - 1}", total.get()).use { r ->
                    if (known != null && r.code in 400..499) {
                        there.remove(p.file.index) // a signed address that expired
                        throw IOException("HTTP ${r.code}")
                    }
                    // A small file may come whole, without the 206: right only when the piece is the whole file.
                    val whole = r.code == 200 && p.offset == 0L && p.length == p.file.size
                    if (r.code != 206 && !whole) throw IOException("HTTP ${r.code}")
                    if (!whole && ParallelRanges.contentRangeStart(r.header("Content-Range")) != p.offset) throw IOException("Sunucu yanlış parçayı gönderdi")
                    there[p.file.index] = r.request.url.toString()
                    val md = MessageDigest.getInstance("SHA-256")
                    val buf = ByteArray(1 shl 17)
                    r.body.byteStream().use { input ->
                        while (got < p.length) {
                            if (cancelled.get()) throw GateException("İptal edildi")
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buf, 0, minOf(buf.size.toLong(), p.length - got).toInt())
                            if (n < 0) break
                            md.update(buf, 0, n)
                            val bb = ByteBuffer.wrap(buf, 0, n)
                            var at = p.offset + got
                            while (bb.hasRemaining()) at += out.write(bb, at)
                            got += n
                            total.addAndGet(n.toLong())
                            report()
                        }
                        if (got != p.length) throw IOException("Parça eksik geldi")
                        if (input.read() >= 0) throw IOException("Sunucu beklenenden fazla veri gönderdi")
                    }
                    if (md.digest().joinToString("") { "%02x".format(it) } != p.sha256) throw Damaged("${p.file.name} yolda bozuldu")
                    out.force(false) // on disk before it is told as complete
                    synchronized(lock) { host = r.request.url.host }
                }
            } catch (e: Throwable) {
                total.addAndGet(-got) // counted again when it comes again
                throw e
            }
        }

        try {
            runBlocking(Dispatchers.IO) {
                coroutineScope {
                    repeat(lanes.coerceAtLeast(1)) {
                        launch {
                            var failures = 0
                            while (true) {
                                if (cancelled.get()) throw GateException("İptal edildi", total.get())
                                val (p, others) = synchronized(lock) { queue.removeFirstOrNull()?.also { working++ } to (working > 0) }
                                if (p == null) {
                                    if (!others) break
                                    delay(100) // a piece may come back
                                    continue
                                }
                                try {
                                    fetch(p)
                                } catch (e: IOException) {
                                    synchronized(lock) { queue.addLast(p); working--; lastError = e }
                                    if (cancelled.get() || e is GateException) throw e
                                    if (e is Damaged && damaged.merge(p.index, 1, Int::plus)!! >= MAX_DAMAGED) throw GateException("${e.message}; daha sonra yeniden deneyin", total.get())
                                    if (++failures >= ParallelRanges.MAX_LANE_FAILURES) break // this connection gives up; the others go on
                                    delay(retryDelayMs * failures)
                                    continue
                                }
                                failures = 0
                                synchronized(lock) {
                                    working--
                                    done[p.index] = true
                                    onPiece(p.index)
                                    val t = targets.getValue(p.file.index)
                                    if (--t.left == 0) {
                                        targets.remove(p.file.index)
                                        runCatching { t.out.close() }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } catch (e: GateException) {
            throw GateException(e.message.orEmpty(), bundle.bytesOf(done))
        } finally {
            targets.values.forEach { runCatching { it.out.close() } }
        }
        if (!done.full) throw GateException("Bağlantı koptu (${lastError?.message ?: "?"}); inenler duruyor, tekrar denenince sürer", bundle.bytesOf(done))
        progress(total.get())
        return host
    }

    private companion object {
        const val MAX_DAMAGED = 4
    }
}
