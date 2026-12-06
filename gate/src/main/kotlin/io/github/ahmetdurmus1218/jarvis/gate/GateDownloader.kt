package io.github.ahmetdurmus1218.jarvis.gate

import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.models.Platform
import io.github.ahmetdurmus1218.jarvis.core.net.DownloadPolicy
import io.github.ahmetdurmus1218.jarvis.core.net.ParallelRanges
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

class GateException(message: String, val bytes: Long = 0) : IOException(message)

data class GateRequest(
    val itemId: String,
    val url: String,
    val sha256: String,
    val size: Long,
    val fileName: String,
)

data class GateResult(val bytes: Long, val host: String, val sha256: String)

/**
 * Downloads one locked file into a file descriptor owned by Kale.
 * Rules (section 3.2): only items from the built-in lock, HTTPS + host allowlist checked on every
 * redirect hop, certificate pinning, extension allowlist, exact size limit, resumable (Range),
 * SHA-256 verified at the end (Kale verifies again on its side).
 */
class GateDownloader(
    private val registry: ModelRegistry = ModelRegistry.bundled,
    private val client: OkHttpClient = defaultClient(),
    /** Remembers how far a split download is gap-free, so a killed gate never resumes past a gap. */
    private val prefixes: PrefixStore = PrefixStore.InMemory(),
    private val chunk: Long = ParallelRanges.CHUNK_BYTES,
    private val connections: Int = ParallelRanges.CONNECTIONS,
    private val minParallel: Long = ParallelRanges.MIN_PARALLEL_BYTES,
) {
    /**
     * Gap-free length of a partial file, per file hash. A split download writes pieces side by side, so
     * the file can be longer than what is complete; this is the part that can be trusted.
     */
    interface PrefixStore {
        fun get(sha256: String): Long?
        fun set(sha256: String, prefix: Long)
        fun clear(sha256: String)

        class InMemory : PrefixStore {
            private val map = java.util.concurrent.ConcurrentHashMap<String, Long>()
            override fun get(sha256: String) = map[sha256]
            override fun set(sha256: String, prefix: Long) { map[sha256] = prefix }
            override fun clear(sha256: String) { map.remove(sha256) }
        }
    }

    companion object {
        /** Tries per piece on a dropped connection before the whole attempt stops (Rick then resumes). */
        const val PIECE_ATTEMPTS = 3

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .certificatePinner(Pins.pinner)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    /** Returns the locked item the request refers to, or throws if anything does not match. */
    fun validate(req: GateRequest): LockedItem {
        val item = registry.byId(req.itemId) ?: throw GateException("Kilit dosyasında olmayan öğe reddedildi")
        if (item.url != req.url || !item.sha256.equals(req.sha256, true) || item.size != req.size || item.fileName != req.fileName) {
            throw GateException("İstek kilit dosyasıyla eşleşmiyor")
        }
        when (val v = DownloadPolicy.check(item, Platform.ANDROID)) {
            is DownloadPolicy.Verdict.Denied -> throw GateException(v.reason)
            DownloadPolicy.Verdict.Allowed -> {}
        }
        return item
    }

    fun download(item: LockedItem, fd: FileDescriptor, cancelled: AtomicBoolean, progress: (Long, Long) -> Unit): GateResult {
        val out = FileOutputStream(fd).channel
        var existing = out.size()
        // An earlier split download that was killed may have written pieces past a gap: keep only the
        // part that is known to be complete.
        prefixes.get(item.sha256)?.let { safe -> if (safe < existing) { out.truncate(safe); existing = safe } }
        if (existing > item.size) {
            out.truncate(0)
            existing = 0
        }
        var host = item.host
        if (existing < item.size) {
            host = if (minParallel > 0 && item.size - existing >= minParallel) {
                fetchParallel(item, out, existing, cancelled, progress) ?: fetch(item, out, existing, cancelled, progress)
            } else {
                fetch(item, out, existing, cancelled, progress)
            }
        }
        prefixes.clear(item.sha256)
        progress(item.size, item.size)
        val sha = sha256(fd, item.size)
        if (!sha.equals(item.sha256, ignoreCase = true)) {
            out.truncate(0)
            throw GateException("SHA-256 uyuşmadı, dosya silindi", item.size)
        }
        out.force(true)
        return GateResult(item.size, host, sha)
    }

    /**
     * Follows redirects from [startUrl] with the allowlist checked on every hop and returns the first
     * non-redirect response (the caller closes it).
     */
    private fun open(startUrl: String, range: String?, bytesSoFar: Long): Response {
        var url = startUrl
        for (hop in 0..DownloadPolicy.MAX_REDIRECTS) {
            when (val v = DownloadPolicy.checkUrl(url)) {
                is DownloadPolicy.Verdict.Denied -> throw GateException(v.reason, bytesSoFar)
                DownloadPolicy.Verdict.Allowed -> {}
            }
            // Check again with OkHttp's own parser, so a URL that two parsers read differently
            // can never reach a host outside the allowlist.
            val httpUrl = url.toHttpUrlOrNull() ?: throw GateException("Geçersiz adres", bytesSoFar)
            if (!httpUrl.isHttps || !DownloadPolicy.hostAllowed(httpUrl.host)) {
                throw GateException("İzin listesinde olmayan alan adı: ${httpUrl.host}", bytesSoFar)
            }
            val rb = Request.Builder().url(httpUrl).header("User-Agent", "JarvisKapi/1").header("Accept-Encoding", "identity")
            if (range != null) rb.header("Range", range)
            val r = client.newCall(rb.build()).execute()
            if (r.code in setOf(301, 302, 303, 307, 308)) {
                val loc = r.header("Location") ?: run { r.close(); throw GateException("Yönlendirme adresi yok", bytesSoFar) }
                val next = r.request.url.resolve(loc)?.toString() ?: run { r.close(); throw GateException("Geçersiz yönlendirme", bytesSoFar) }
                r.close()
                url = next
                if (hop == DownloadPolicy.MAX_REDIRECTS) throw GateException("Çok fazla yönlendirme", bytesSoFar)
                continue
            }
            return r
        }
        throw GateException("Yanıt alınamadı", bytesSoFar)
    }

    /**
     * Several connections side by side, each fetching its own 16 MB piece with a Range request (a
     * single connection is often slowed down by the server). Returns the host, or null when the server
     * does not serve pieces: then the caller downloads in one stream as before. On failure the file is
     * cut back to its gap-free part, so the next attempt resumes from there.
     */
    private fun fetchParallel(item: LockedItem, out: java.nio.channels.FileChannel, start: Long, cancelled: AtomicBoolean, progress: (Long, Long) -> Unit): String? {
        // Probe with one byte: it shows whether ranges work, the real size, and where the redirects end.
        val finalUrl = java.util.concurrent.atomic.AtomicReference<String>()
        open(item.url, "bytes=$start-$start", start).use { r ->
            if (r.code != 206 || ParallelRanges.contentRangeStart(r.header("Content-Range")) != start) return null
            ParallelRanges.contentRangeTotal(r.header("Content-Range"))?.let { total ->
                if (total != item.size) throw GateException("Sunucudaki dosyanın boyutu kilit dosyasıyla uyuşmuyor", start)
            }
            finalUrl.set(r.request.url.toString())
        }
        prefixes.set(item.sha256, start)
        val done = AtomicLong(start)
        val lastReport = AtomicLong(0)
        val plan = ParallelRanges(start, item.size, chunk)
        val host = finalUrl.get().toHttpUrlOrNull()?.host ?: item.host
        try {
            runBlocking(Dispatchers.IO) {
                plan.run(connections, onPrefix = { prefixes.set(item.sha256, it) }) { from, to ->
                    var attempt = 0
                    while (true) {
                        try {
                            fetchPiece(out, from, to, finalUrl.get(), cancelled, done) {
                                val now = System.currentTimeMillis()
                                val last = lastReport.get()
                                if (now - last > 400 && lastReport.compareAndSet(last, now)) progress(done.get(), item.size)
                            }
                            break
                        } catch (e: GateException) {
                            throw e
                        } catch (e: IOException) {
                            // A dropped connection: try this piece again (from the start of the address,
                            // in case a signed CDN address expired), a few times, before giving up.
                            if (++attempt >= PIECE_ATTEMPTS || cancelled.get()) throw e
                            currentCoroutineContext().ensureActive()
                            finalUrl.set(item.url)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            out.truncate(plan.prefix)
            prefixes.set(item.sha256, plan.prefix)
            val message = when (e) {
                is GateException -> e.message
                else -> e.message ?: e.javaClass.simpleName
            }
            throw GateException(message ?: "İndirme hatası", plan.prefix)
        }
        return host
    }

    /** One piece: `from until to`, written at its own position. [done] counts all bytes received. */
    private suspend fun fetchPiece(
        out: java.nio.channels.FileChannel, from: Long, to: Long, url: String,
        cancelled: AtomicBoolean, done: AtomicLong, onBytes: () -> Unit,
    ) {
        var got = 0L
        try {
            fetchPieceOnce(out, from, to, url, cancelled) { n -> got += n; done.addAndGet(n); onBytes() }
        } catch (e: Throwable) {
            done.addAndGet(-got) // a retried piece counts again from zero
            throw e
        }
    }

    private suspend fun fetchPieceOnce(
        out: java.nio.channels.FileChannel, from: Long, to: Long, url: String,
        cancelled: AtomicBoolean, onBytes: (Long) -> Unit,
    ) {
        open(url, "bytes=$from-${to - 1}", from).use { r ->
            // Another status (an expired signed CDN address answers 403): tried again from the start address.
            if (r.code != 206) throw IOException("HTTP ${r.code}")
            if (ParallelRanges.contentRangeStart(r.header("Content-Range")) != from) throw GateException("Sunucu yanlış parçayı gönderdi", from)
            val buf = ByteArray(1 shl 18)
            var pos = from
            r.body.byteStream().use { input ->
                while (pos < to) {
                    if (cancelled.get()) throw GateException("İptal edildi", from)
                    currentCoroutineContext().ensureActive()
                    val n = input.read(buf, 0, minOf(buf.size.toLong(), to - pos).toInt())
                    if (n < 0) break
                    val bb = ByteBuffer.wrap(buf, 0, n)
                    while (bb.hasRemaining()) pos += out.write(bb, pos)
                    onBytes(n.toLong())
                }
                if (pos != to) throw IOException("Parça eksik geldi (${pos - from}/${to - from})")
                // More than asked for: the server ignored the range end; never write past the piece.
                if (input.read() >= 0) throw GateException("Sunucu beklenenden fazla veri gönderdi", from)
            }
        }
    }

    private fun fetch(item: LockedItem, out: java.nio.channels.FileChannel, start: Long, cancelled: AtomicBoolean, progress: (Long, Long) -> Unit): String {
        var existing = start
        prefixes.clear(item.sha256)
        var response: Response? = null
        try {
            response = open(item.url, if (existing > 0) "bytes=$existing-" else null, existing)
            val r = response ?: throw GateException("Yanıt alınamadı", existing)
            when (r.code) {
                200 -> if (existing > 0) { out.truncate(0); existing = 0 }
                206 -> {
                    val startOk = r.header("Content-Range")?.let { Regex("bytes (\\d+)-").find(it)?.groupValues?.get(1)?.toLongOrNull() } == existing
                    if (!startOk) throw GateException("Sunucu devam ettirmeyi desteklemedi; tekrar deneyin", existing)
                }
                416 -> if (existing == item.size) return r.request.url.host else { out.truncate(0); throw GateException("Kısmi dosya geçersizdi, tekrar deneyin", 0) }
                else -> throw GateException("HTTP ${r.code}", existing)
            }
            val body = r.body
            val announced = body.contentLength()
            if (announced >= 0 && existing + announced > item.size) throw GateException("Boyut sınırı aşıldı", existing)
            out.position(existing)
            val buf = ByteArray(1 shl 20)
            var total = existing
            var lastReport = 0L
            body.byteStream().use { input ->
                while (true) {
                    if (cancelled.get()) throw GateException("İptal edildi", total)
                    val n = input.read(buf)
                    if (n < 0) break
                    if (total + n > item.size) {
                        throw GateException("Sunucu beklenenden fazla veri gönderdi", total)
                    }
                    val bb = ByteBuffer.wrap(buf, 0, n)
                    while (bb.hasRemaining()) out.write(bb)
                    total += n
                    val now = System.currentTimeMillis()
                    if (now - lastReport > 400) {
                        lastReport = now
                        progress(total, item.size)
                    }
                }
            }
            if (total != item.size) throw GateException("Eksik indirme (${total}/${item.size}); tekrar denenince kaldığı yerden sürer", total)
            return r.request.url.host
        } finally {
            response?.close()
        }
    }

    private fun sha256(fd: FileDescriptor, size: Long): String {
        val ch = FileInputStream(fd).channel
        val md = MessageDigest.getInstance("SHA-256")
        val bb = ByteBuffer.allocate(1 shl 20)
        var pos = 0L
        while (pos < size) {
            bb.clear()
            val n = ch.read(bb, pos)
            if (n <= 0) break
            bb.flip()
            md.update(bb)
            pos += n
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
