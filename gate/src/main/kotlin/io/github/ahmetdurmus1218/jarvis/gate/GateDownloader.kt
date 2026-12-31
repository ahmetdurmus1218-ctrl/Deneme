package io.github.ahmetdurmus1218.jarvis.gate

import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.models.Platform
import io.github.ahmetdurmus1218.jarvis.core.net.DownloadPolicy
import io.github.ahmetdurmus1218.jarvis.core.net.KiwixMirrors
import io.github.ahmetdurmus1218.jarvis.core.net.ParallelRanges
import io.github.ahmetdurmus1218.jarvis.core.net.PieceProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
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
import java.util.concurrent.atomic.AtomicReference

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
    /** Remembers which parts of a split download are complete, so a killed gate never trusts a gap. */
    private val progressStore: ProgressStore = ProgressStore.InMemory(),
    private val chunk: Long = ParallelRanges.CHUNK_BYTES,
    private val connections: Int = ParallelRanges.CONNECTIONS,
    private val minParallel: Long = ParallelRanges.MIN_PARALLEL_BYTES,
    /** Other addresses of the same file (Kiwix mirrors); each is checked before use. */
    private val mirrors: (String) -> List<String> = KiwixMirrors::mirrorsFor,
    private val retryDelayMs: Long = ParallelRanges.RETRY_DELAY_MS,
) {
    /**
     * What is complete in a partial file, per file hash. A split download writes pieces side by side,
     * so the file can be longer than its gap-free part; this says which bytes can be trusted.
     */
    interface ProgressStore {
        fun get(sha256: String): PieceProgress?
        fun set(sha256: String, progress: PieceProgress)
        fun clear(sha256: String)

        class InMemory : ProgressStore {
            private val map = java.util.concurrent.ConcurrentHashMap<String, PieceProgress>()
            override fun get(sha256: String) = map[sha256]
            override fun set(sha256: String, progress: PieceProgress) { map[sha256] = progress }
            override fun clear(sha256: String) { map.remove(sha256) }
        }
    }

    companion object {
        /** A failed try that keeps every downloaded byte: the next try continues from there. */
        const val RESUME_LATER = "Sunucu şu an kaldığı yerden vermedi; indirilen kısım duruyor, tekrar denenince sürer"
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .certificatePinner(Pins.pinner)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

        /** A mirror that does not answer quickly is left out; the others carry the download. */
        private const val PROBE_SECONDS = 15L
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

    /**
     * [store] defaults to the gate's own record; the service passes one that also keeps Rick's copy
     * next to the partial file, so the record survives a reinstalled or cleared gate.
     */
    fun download(
        item: LockedItem, fd: FileDescriptor, cancelled: AtomicBoolean,
        store: ProgressStore = progressStore,
        progress: (Long, Long) -> Unit,
    ): GateResult {
        val progressStore = store
        val out = FileOutputStream(fd).channel
        var state = startingPoint(item, out, progressStore)
        var host = item.host
        if (state.prefix < item.size) {
            val remaining = item.size - state.completeBytes(item.size)
            val split = minParallel > 0 && (state.done.isNotEmpty() || remaining >= minParallel)
            val viaPieces = if (split) fetchParallel(item, out, state, cancelled, progressStore, progress) else null
            host = viaPieces ?: run {
                // Finished pieces past a gap are never thrown away for a one-stream fallback: the server
                // did not answer piece requests just now; the next try continues with the pieces.
                if (state.done.isNotEmpty()) throw GateException(RESUME_LATER, state.completeBytes(item.size))
                // One stream from the gap-free part.
                if (out.size() > state.prefix) out.truncate(state.prefix)
                progressStore.clear(item.sha256)
                fetch(item, out, state.prefix, cancelled, progress)
            }
        }
        progressStore.clear(item.sha256)
        progress(item.size, item.size)
        // A wrong hash is reported, never wiped (D91): Rick hashes the file again itself and sets it
        // aside as "hatalı"; deleting gigabytes is the user's decision.
        val sha = sha256(fd, item.size)
        out.force(true)
        return GateResult(item.size, host, sha)
    }

    /** What of the partial file can be kept: the recorded pieces, or (no record) all of it, written in one stream. */
    private fun startingPoint(item: LockedItem, out: java.nio.channels.FileChannel, progressStore: ProgressStore): PieceProgress {
        // Longer than the file can be: only the tail is wrong; what fits stays (the hash checks it at the end).
        if (out.size() > item.size) out.truncate(item.size)
        val length = out.size()
        val saved = progressStore.get(item.sha256) ?: return PieceProgress(length, chunk)
        val prefix = minOf(saved.prefix, length)
        val done = saved.done.filter { it >= prefix && minOf(it + saved.chunk, item.size) <= length }.toSet()
        return PieceProgress(prefix, saved.chunk, done)
    }

    /**
     * Follows redirects from [startUrl] with the allowlist checked on every hop and returns the first
     * non-redirect response (the caller closes it).
     */
    internal fun open(startUrl: String, range: String?, bytesSoFar: Long, http: OkHttpClient = client): Response {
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
            val r = http.newCall(rb.build()).execute()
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

    /** What a one-byte probe of a source found. */
    private sealed interface Probe {
        data class Ok(val source: String, val finalUrl: String) : Probe
        data object WrongSize : Probe
        data object Unusable : Probe
    }

    private fun probe(item: LockedItem, source: String, at: Long): Probe {
        val quick = client.newBuilder().callTimeout(PROBE_SECONDS, TimeUnit.SECONDS).build()
        return try {
            open(source, DownloadPolicy.rangeHeader(item, at, at + 1), at, quick).use { r ->
                if (r.code != 206 || ParallelRanges.contentRangeStart(r.header("Content-Range")) != item.offset + at) return Probe.Unusable
                val total = ParallelRanges.contentRangeTotal(r.header("Content-Range"))
                // A part of a larger file (D79): the file's own size is not locked, the part's hash is.
                if (item.offset == 0L && total != null && total != item.size) return Probe.WrongSize
                Probe.Ok(source, r.request.url.toString())
            }
        } catch (_: IOException) {
            Probe.Unusable
        }
    }

    /**
     * The file in 16 MB pieces, over several connections and, for Kiwix library files, from several
     * official mirrors at once (one server alone is often slow). A piece that fails is fetched again by
     * another connection; a server that keeps failing is dropped. Returns the host, or null when no
     * server serves pieces (then the caller downloads in one stream). Finished pieces are recorded, so
     * a stopped download continues where it was, even past a gap.
     */
    private fun fetchParallel(item: LockedItem, out: java.nio.channels.FileChannel, start: PieceProgress, cancelled: AtomicBoolean, progressStore: ProgressStore, progress: (Long, Long) -> Unit): String? {
        val candidates = (listOf(item.url) + mirrors(item.url)).distinct()
        val probes = runBlocking(Dispatchers.IO) {
            candidates.map { src -> async { probe(item, src, start.prefix) } }.awaitAll()
        }
        if (cancelled.get()) throw GateException("İptal edildi", start.completeBytes(item.size))
        val good = probes.filterIsInstance<Probe.Ok>()
        if (good.isEmpty()) {
            if (probes.first() == Probe.WrongSize) throw GateException("Sunucudaki dosyanın boyutu kilit dosyasıyla uyuşmuyor", start.prefix)
            return null
        }
        // The main Kiwix server is much slower than its mirrors: used only when fewer than two mirrors work.
        val mirrorsOk = good.filter { it.source != item.url }
        val sources = if (mirrorsOk.size >= 2) mirrorsOk else good
        val perSource = if (sources.size == 1) connections else ParallelRanges.lanesPerSource(sources.size)

        val plan = ParallelRanges(start, item.size)
        val done = AtomicLong(start.completeBytes(item.size))
        val lastReport = AtomicLong(0)
        val report = {
            val now = System.currentTimeMillis()
            val last = lastReport.get()
            if (now - last > 400 && lastReport.compareAndSet(last, now)) progress(done.get(), item.size)
        }
        val lanes = sources.flatMap { src ->
            val url = AtomicReference(src.finalUrl)
            List(perSource) {
                val lane: suspend (Long, Long) -> Unit = { from, to ->
                    try {
                        fetchPiece(item, out, from, to, url.get(), cancelled, done, report)
                        out.force(false) // on disk before it is recorded as complete
                    } catch (e: IOException) {
                        url.set(src.source) // a signed CDN address may have expired: start over from the source
                        throw e
                    }
                }
                lane
            }
        }
        progressStore.set(item.sha256, plan.progress)
        try {
            runBlocking(Dispatchers.IO) {
                plan.runLanes(
                    lanes,
                    onProgress = { progressStore.set(item.sha256, it) },
                    fatal = { cancelled.get() },
                    retryDelayMs = retryDelayMs,
                )
            }
        } catch (e: Exception) {
            progressStore.set(item.sha256, plan.progress)
            val message = if (cancelled.get()) "İptal edildi" else e.message ?: e.javaClass.simpleName
            throw GateException(message, plan.progress.completeBytes(item.size))
        }
        return sources.first().finalUrl.toHttpUrlOrNull()?.host ?: item.host
    }

    /** One piece: `from until to`, written at its own position. [done] counts all bytes received. */
    private suspend fun fetchPiece(
        item: LockedItem, out: java.nio.channels.FileChannel, from: Long, to: Long, url: String,
        cancelled: AtomicBoolean, done: AtomicLong, onBytes: () -> Unit,
    ) {
        var got = 0L
        try {
            fetchPieceOnce(item, out, from, to, url, cancelled) { n -> got += n; done.addAndGet(n); onBytes() }
        } catch (e: Throwable) {
            done.addAndGet(-got) // a retried piece counts again from zero
            throw e
        }
    }

    private suspend fun fetchPieceOnce(
        item: LockedItem, out: java.nio.channels.FileChannel, from: Long, to: Long, url: String,
        cancelled: AtomicBoolean, onBytes: (Long) -> Unit,
    ) {
        open(url, DownloadPolicy.rangeHeader(item, from, to), from).use { r ->
            // Another status (an expired signed CDN address answers 403): tried again from the source.
            if (r.code != 206) throw IOException("HTTP ${r.code}")
            if (ParallelRanges.contentRangeStart(r.header("Content-Range")) != item.offset + from) throw GateException("Sunucu yanlış parçayı gönderdi", from)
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
        var response: Response? = null
        try {
            val ranged = existing > 0 || item.offset > 0
            response = open(item.url, if (ranged) DownloadPolicy.rangeHeader(item, existing) else null, existing)
            val r = response ?: throw GateException("Yanıt alınamadı", existing)
            when (r.code) {
                // The whole file instead of a part of it (D79) would be the wrong bytes: never written.
                200 -> if (item.offset > 0) throw GateException("Sunucu dosyanın yalnızca bir parçasını göndermedi", existing)
                    // The server ignored the range: never start over (that threw gigabytes away); try again later.
                    else if (existing > 0) throw GateException(RESUME_LATER, existing)
                206 -> {
                    val startOk = r.header("Content-Range")?.let { Regex("bytes (\\d+)-").find(it)?.groupValues?.get(1)?.toLongOrNull() } == item.offset + existing
                    if (!startOk) throw GateException("Sunucu devam ettirmeyi desteklemedi; tekrar deneyin", existing)
                }
                416 -> if (existing == item.size) return r.request.url.host else throw GateException(RESUME_LATER, existing)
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
