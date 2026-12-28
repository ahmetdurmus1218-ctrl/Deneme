package io.github.ahmetdurmus1218.jarvis.desktop.kapi

import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.Platform
import io.github.ahmetdurmus1218.jarvis.core.net.DownloadPolicy
import io.github.ahmetdurmus1218.jarvis.core.net.KiwixMirrors
import io.github.ahmetdurmus1218.jarvis.core.net.ParallelRanges
import io.github.ahmetdurmus1218.jarvis.core.net.PieceProgress
import io.github.ahmetdurmus1218.jarvis.ui.DownloadOutcome
import io.github.ahmetdurmus1218.jarvis.ui.DownloadProgress
import io.github.ahmetdurmus1218.jarvis.ui.DownloadState
import io.github.ahmetdurmus1218.jarvis.ui.Downloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.time.Duration
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509ExtendedTrustManager
import java.net.Socket

/**
 * Desktop counterpart of the Android gate ("rick-kapi"). Same rules: locked items only, HTTPS and
 * host allowlist on every redirect hop, certificate pinning, extension allowlist, exact size limit,
 * resumable Range requests, SHA-256 at the end.
 *
 * v0.1 runs it in-process; v0.5 moves it into the separate `rick-kapi` launcher that is the only
 * executable allowed through the Windows firewall (see docs/DECISIONS.md).
 */
class DesktopKapi(
    private val partialDir: File,
    private val client: HttpClient = defaultClient(),
    private val chunk: Long = ParallelRanges.CHUNK_BYTES,
    private val connections: Int = ParallelRanges.CONNECTIONS,
    private val minParallel: Long = ParallelRanges.MIN_PARALLEL_BYTES,
    /** Other addresses of the same file (Kiwix mirrors); each is checked before use. */
    private val mirrors: (String) -> List<String> = KiwixMirrors::mirrorsFor,
    private val retryDelayMs: Long = ParallelRanges.RETRY_DELAY_MS,
    /** How long to wait for another writer of the same file to stop (tries of half a second). */
    private val lockTries: Int = LOCK_TRIES,
    /** Checked for the first URL and every redirect hop. Tests replace it to talk to a local server. */
    private val urlCheck: (String) -> DownloadPolicy.Verdict = ::productionUrlCheck,
) : Downloader {
    private val _state = MutableStateFlow<DownloadState>(DownloadState.Ready("rick-kapi (yerleşik)"))
    override val state: StateFlow<DownloadState> = _state
    private val cancelled = AtomicBoolean(false)

    override fun refresh() {}

    override fun cancel() = cancelled.set(true)

    fun partialFile(item: LockedItem) = File(partialDir, item.sha256 + ".part")

    /**
     * Which parts of a split download are complete (pieces are written side by side, so the .part file
     * can have gaps). Kept next to it, so closing Rick mid-download never trusts a gap, and never
     * fetches a finished piece again.
     */
    private fun progressFile(item: LockedItem) = File(partialDir, item.sha256 + ".prefix")
    private fun savedProgress(item: LockedItem): PieceProgress? = runCatching { PieceProgress.decode(progressFile(item).readText()) }.getOrNull()
    /**
     * Replaces the record atomically. On Windows an antivirus scan can hold the file for a moment: a few
     * tries, and if it still fails the older record stays (it claims less than is done, which is safe).
     */
    private fun saveProgress(item: LockedItem, progress: PieceProgress): Boolean {
        val tmp = File(partialDir, item.sha256 + ".prefix.tmp")
        repeat(6) { attempt ->
            try {
                tmp.writeText(progress.encode())
                java.nio.file.Files.move(tmp.toPath(), progressFile(item).toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
                return true
            } catch (e: java.io.IOException) {
                Thread.sleep(100L * (attempt + 1))
            }
        }
        return false
    }
    private fun clearProgress(item: LockedItem) { progressFile(item).delete() }

    /** What of the partial file can be kept: the recorded pieces, or (no record) all of it, written in one stream. */
    private fun startingPoint(item: LockedItem, dest: File): PieceProgress {
        // Longer than the file can be: only the tail is wrong; what fits stays (the hash checks it at the end).
        if (dest.length() > item.size) RandomAccessFile(dest, "rw").use { it.setLength(item.size) }
        val length = dest.length()
        val saved = savedProgress(item) ?: return PieceProgress(length, chunk)
        val prefix = minOf(saved.prefix, length)
        val done = saved.done.filter { it >= prefix && minOf(it + saved.chunk, item.size) <= length }.toSet()
        return PieceProgress(prefix, saved.chunk, done)
    }

    private class KapiFailure(message: String, val bytes: Long) : Exception(message)

    /** Follows redirects with [urlCheck] on every hop; the caller closes the body. */
    private fun open(startUrl: String, range: String?, timeout: Duration = Duration.ofMinutes(2)): HttpResponse<java.io.InputStream>? {
        var url = startUrl
        for (hop in 0..DownloadPolicy.MAX_REDIRECTS) {
            when (val v = urlCheck(url)) {
                is DownloadPolicy.Verdict.Denied -> throw KapiFailure(v.reason, -1)
                DownloadPolicy.Verdict.Allowed -> {}
            }
            val rb = HttpRequest.newBuilder(URI.create(url)).timeout(timeout).header("User-Agent", "JarvisKapi/1").GET()
            if (range != null) rb.header("Range", range)
            val r = client.send(rb.build(), HttpResponse.BodyHandlers.ofInputStream())
            if (r.statusCode() in setOf(301, 302, 303, 307, 308)) {
                r.body().close()
                val loc = r.headers().firstValue("location").orElse(null) ?: throw KapiFailure("Yönlendirme adresi yok", -1)
                url = URI.create(url).resolve(loc).toString()
                continue
            }
            return r
        }
        return null
    }

    private sealed interface Probe {
        data class Ok(val source: String, val finalUrl: String) : Probe
        data object WrongSize : Probe
        data object Unusable : Probe
    }

    private fun probe(item: LockedItem, source: String, at: Long): Probe = try {
        val r = open(source, DownloadPolicy.rangeHeader(item, at, at + 1), Duration.ofMillis(PROBE_MS))
        if (r == null) Probe.Unusable else r.body().use {
            val cr = r.headers().firstValue("content-range").orElse(null)
            val total = ParallelRanges.contentRangeTotal(cr)
            when {
                r.statusCode() != 206 || ParallelRanges.contentRangeStart(cr) != item.offset + at -> Probe.Unusable
                // A part of a larger file (D79): the file's own size is not locked, the part's hash is.
                item.offset == 0L && total != null && total != item.size -> Probe.WrongSize
                else -> Probe.Ok(source, r.uri().toString())
            }
        }
    } catch (e: KapiFailure) {
        Probe.Unusable
    } catch (e: java.io.IOException) {
        Probe.Unusable
    }

    /**
     * The file in 16 MB pieces over several connections and, for Kiwix library files, from several
     * official mirrors at once (one server alone is often slow). A piece that fails is fetched again by
     * another connection; a server that keeps failing is dropped. Returns the host, or null when no
     * server serves pieces (then the file comes in one stream). Finished pieces are recorded, so a
     * stopped download continues where it was.
     */
    private suspend fun fetchParallel(item: LockedItem, dest: File, start: PieceProgress, onProgress: (DownloadProgress) -> Unit): String? = coroutineScope {
        val candidates = (listOf(item.url) + mirrors(item.url)).distinct()
        val probes = candidates.map { src -> async(Dispatchers.IO) { probe(item, src, start.prefix) } }.awaitAll()
        if (cancelled.get()) throw KapiFailure("İptal edildi", start.completeBytes(item.size))
        val good = probes.filterIsInstance<Probe.Ok>()
        if (good.isEmpty()) {
            if (probes.first() == Probe.WrongSize) throw KapiFailure("Sunucudaki dosyanın boyutu kilit dosyasıyla uyuşmuyor", start.prefix)
            return@coroutineScope null
        }
        // The main Kiwix server is much slower than its mirrors: used only when fewer than two mirrors work.
        val mirrorsOk = good.filter { it.source != item.url }
        val sources = if (mirrorsOk.size >= 2) mirrorsOk else good
        val perSource = if (sources.size == 1) connections else ParallelRanges.lanesPerSource(sources.size)

        val done = java.util.concurrent.atomic.AtomicLong(start.completeBytes(item.size))
        val lastReport = java.util.concurrent.atomic.AtomicLong(0)
        val plan = ParallelRanges(start, item.size)
        java.nio.channels.FileChannel.open(dest.toPath(), java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.WRITE).use { out ->
            val lanes = sources.flatMap { src ->
                val url = java.util.concurrent.atomic.AtomicReference(src.finalUrl)
                List(perSource) {
                    val lane: suspend (Long, Long) -> Unit = { from, to ->
                        var got = 0L
                        try {
                            val r = open(url.get(), DownloadPolicy.rangeHeader(item, from, to)) ?: throw java.io.IOException("Çok fazla yönlendirme")
                            r.body().use { input ->
                                // Another status (an expired signed CDN address): tried again from the source.
                                if (r.statusCode() != 206) throw java.io.IOException("HTTP ${r.statusCode()}")
                                if (ParallelRanges.contentRangeStart(r.headers().firstValue("content-range").orElse(null)) != item.offset + from) {
                                    throw KapiFailure("Sunucu yanlış parçayı gönderdi", from)
                                }
                                val buf = ByteArray(1 shl 18)
                                var pos = from
                                while (pos < to) {
                                    if (cancelled.get()) throw KapiFailure("İptal edildi", from)
                                    currentCoroutineContext().ensureActive()
                                    val n = input.read(buf, 0, minOf(buf.size.toLong(), to - pos).toInt())
                                    if (n < 0) break
                                    val bb = java.nio.ByteBuffer.wrap(buf, 0, n)
                                    while (bb.hasRemaining()) pos += out.write(bb, pos)
                                    got += n
                                    done.addAndGet(n.toLong())
                                    val now = System.currentTimeMillis()
                                    val last = lastReport.get()
                                    if (now - last > 300 && lastReport.compareAndSet(last, now)) onProgress(DownloadProgress(done.get(), item.size))
                                }
                                if (pos != to) throw java.io.IOException("Parça eksik geldi")
                                if (input.read() >= 0) throw KapiFailure("Sunucu beklenenden fazla veri gönderdi", from)
                            }
                            out.force(false) // on disk before it is recorded as complete
                        } catch (e: Throwable) {
                            done.addAndGet(-got) // a retried piece counts again from zero
                            if (e !is kotlinx.coroutines.CancellationException) url.set(src.source)
                            throw e
                        }
                    }
                    lane
                }
            }
            // The record must exist before pieces are written side by side: without it a gap would be trusted.
            if (!saveProgress(item, plan.progress)) throw KapiFailure("İlerleme kaydı yazılamadı; tekrar deneyin", start.completeBytes(item.size))
            try {
                withContext(Dispatchers.IO) {
                    plan.runLanes(lanes, onProgress = { saveProgress(item, it) }, fatal = { cancelled.get() }, retryDelayMs = retryDelayMs)
                }
            } catch (e: Throwable) {
                saveProgress(item, plan.progress)
                if (e is kotlinx.coroutines.CancellationException) throw e
                val message = if (cancelled.get()) "İptal edildi" else e.message ?: e.javaClass.simpleName
                throw KapiFailure(message, plan.progress.completeBytes(item.size))
            }
        }
        runCatching { URI(sources.first().finalUrl).host }.getOrNull() ?: item.host
    }

    override suspend fun download(item: LockedItem, onProgress: (DownloadProgress) -> Unit): DownloadOutcome = withContext(Dispatchers.IO) {
        cancelled.set(false)
        when (val v = DownloadPolicy.check(item, Platform.DESKTOP, urlCheck)) {
            is DownloadPolicy.Verdict.Denied -> return@withContext DownloadOutcome.Failed(v.reason)
            DownloadPolicy.Verdict.Allowed -> {}
        }
        partialDir.mkdirs()
        // One writer per file: two downloads into the same partial file (an old rick-kapi still running
        // after Rick was closed, and a new one) overwrite each other's record and spoil gigabytes.
        val lockChannel = java.nio.channels.FileChannel.open(
            File(partialDir, item.sha256 + ".lock").toPath(),
            java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.WRITE,
        )
        lockChannel.use { ch ->
            val lock = acquire(ch) ?: return@withContext DownloadOutcome.Failed(BUSY, partialFile(item).length())
            try {
                downloadLocked(item, onProgress)
            } finally {
                runCatching { lock.release() }
            }
        }
    }

    /** Waits a little for the file's lock (an old writer that was just told to stop needs a moment). */
    private suspend fun acquire(ch: java.nio.channels.FileChannel): java.nio.channels.FileLock? {
        repeat(lockTries) {
            val l = try { ch.tryLock() } catch (e: java.nio.channels.OverlappingFileLockException) { null }
            if (l != null) return l
            kotlinx.coroutines.delay(LOCK_WAIT_MS)
        }
        return null
    }

    private suspend fun downloadLocked(item: LockedItem, onProgress: (DownloadProgress) -> Unit): DownloadOutcome = withContext(Dispatchers.IO) {
        val dest = partialFile(item)
        try {
            val state = startingPoint(item, dest)
            var existing = state.prefix
            var host = item.host
            val remaining = item.size - state.completeBytes(item.size)
            val wantSplit = state.prefix < item.size && minParallel > 0 && (state.done.isNotEmpty() || remaining >= minParallel)
            val split = if (wantSplit) {
                try {
                    fetchParallel(item, dest, state, onProgress)
                } catch (e: KapiFailure) {
                    return@withContext DownloadOutcome.Failed(e.message ?: "İndirme hatası", if (e.bytes >= 0) e.bytes else existing)
                }
            } else null
            if (split != null) {
                host = split
                existing = item.size
            } else {
                // Finished pieces past a gap are never thrown away for a one-stream fallback: the server
                // did not answer piece requests just now; the next try continues with the pieces.
                if (state.done.isNotEmpty()) return@withContext DownloadOutcome.Failed(RESUME_LATER, state.completeBytes(item.size))
                // One stream from the gap-free part.
                if (dest.length() > existing) RandomAccessFile(dest, "rw").use { it.setLength(existing) }
                clearProgress(item)
            }
            if (existing < item.size) {
                var url = item.url
                var response: HttpResponse<java.io.InputStream>? = null
                for (hop in 0..DownloadPolicy.MAX_REDIRECTS) {
                    when (val v = urlCheck(url)) {
                        is DownloadPolicy.Verdict.Denied -> return@withContext DownloadOutcome.Failed(v.reason, existing)
                        DownloadPolicy.Verdict.Allowed -> {}
                    }
                    val rb = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(2)).header("User-Agent", "JarvisKapi/1").GET()
                    if (existing > 0 || item.offset > 0) rb.header("Range", DownloadPolicy.rangeHeader(item, existing))
                    val r = client.send(rb.build(), HttpResponse.BodyHandlers.ofInputStream())
                    if (r.statusCode() in setOf(301, 302, 303, 307, 308)) {
                        r.body().close()
                        val loc = r.headers().firstValue("location").orElse(null) ?: return@withContext DownloadOutcome.Failed("Yönlendirme adresi yok")
                        url = URI.create(url).resolve(loc).toString()
                        continue
                    }
                    response = r
                    break
                }
                val r = response ?: return@withContext DownloadOutcome.Failed("Çok fazla yönlendirme")
                host = r.uri().host
                when (r.statusCode()) {
                    // The whole file instead of a part of it (D79) would be the wrong bytes: never written.
                    200 -> if (item.offset > 0) {
                        r.body().close()
                        return@withContext DownloadOutcome.Failed("Sunucu dosyanın yalnızca bir parçasını göndermedi", existing)
                    } else if (existing > 0) {
                        // The server ignored the range: never start over (that threw gigabytes away); try again later.
                        r.body().close()
                        return@withContext DownloadOutcome.Failed(RESUME_LATER, existing)
                    }
                    206 -> {
                        val start = r.headers().firstValue("content-range").orElse("")
                            .let { Regex("bytes (\\d+)-").find(it)?.groupValues?.get(1)?.toLongOrNull() }
                        if (start != item.offset + existing) {
                            r.body().close()
                            return@withContext DownloadOutcome.Failed("Sunucu devam ettirmeyi desteklemedi; tekrar deneyin", existing)
                        }
                    }
                    416 -> {
                        r.body().close()
                        return@withContext DownloadOutcome.Failed(RESUME_LATER, existing)
                    }
                    else -> { r.body().close(); return@withContext DownloadOutcome.Failed("HTTP ${r.statusCode()}", existing) }
                }
                val announced = r.headers().firstValueAsLong("content-length").orElse(-1)
                if (announced >= 0 && existing + announced > item.size) {
                    r.body().close()
                    return@withContext DownloadOutcome.Failed("Boyut sınırı aşıldı", existing)
                }
                RandomAccessFile(dest, "rw").use { raf ->
                    raf.seek(existing)
                    val buf = ByteArray(1 shl 20)
                    var total = existing
                    var last = 0L
                    r.body().use { input ->
                        while (true) {
                            if (cancelled.get()) return@withContext DownloadOutcome.Failed("İptal edildi", total)
                            val n = input.read(buf)
                            if (n < 0) break
                            if (total + n > item.size) return@withContext DownloadOutcome.Failed("Sunucu beklenenden fazla veri gönderdi", total)
                            raf.write(buf, 0, n)
                            total += n
                            val now = System.currentTimeMillis()
                            if (now - last > 300) { last = now; onProgress(DownloadProgress(total, item.size)) }
                        }
                    }
                    if (total != item.size) return@withContext DownloadOutcome.Failed("Eksik indirme; tekrar denenince kaldığı yerden sürer", total)
                }
            }
            clearProgress(item)
            onProgress(DownloadProgress(item.size, item.size))
            val (sha, size) = sha256(dest)
            DownloadOutcome.Done(dest.absolutePath, size, sha, host)
        } catch (e: Exception) {
            DownloadOutcome.Failed(e.message ?: e.javaClass.simpleName, dest.length())
        }
    }

    /**
     * One approved Wikipedia search (since 1.1): only addresses built by OnlineWikipedia, pinned
     * HTTPS, no redirects, JSON only, size-capped. Returns the body or throws with the reason.
     */
    fun query(url: String): io.github.ahmetdurmus1218.jarvis.ui.WebFetch {
        val wiki = io.github.ahmetdurmus1218.jarvis.core.assistant.OnlineWikipedia
        val sources = io.github.ahmetdurmus1218.jarvis.core.assistant.WebSources
        val news = io.github.ahmetdurmus1218.jarvis.core.assistant.OnlineNews.allowed(url)
        if (!sources.allowed(url)) return io.github.ahmetdurmus1218.jarvis.ui.WebFetch.Failed("İzin verilmeyen web isteği")
        val uri = URI(url)
        if (!"https".equals(uri.scheme, true) || uri.host != sources.hostOf(url)) return io.github.ahmetdurmus1218.jarvis.ui.WebFetch.Failed("İzin listesinde olmayan alan adı")
        val max = sources.maxBytes(url)
        return try {
            val req = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(30))
                .header("User-Agent", wiki.USER_AGENT)
                .header("Accept", if (news) "application/rss+xml, application/xml, text/xml" else "application/json").GET().build()
            val r = client.send(req, HttpResponse.BodyHandlers.ofInputStream())
            r.body().use { input ->
                if (r.statusCode() != 200) return io.github.ahmetdurmus1218.jarvis.ui.WebFetch.Failed("HTTP ${r.statusCode()}")
                val type = r.headers().firstValue("content-type").orElse("")
                val typeOk = if (news) Regex("^(?:application/(?:rss\\+)?xml|text/xml)").containsMatchIn(type) else type.startsWith("application/json")
                if (!typeOk) return io.github.ahmetdurmus1218.jarvis.ui.WebFetch.Failed("Beklenmeyen yanıt türü: $type")
                val bytes = input.readNBytes(max + 1)
                if (bytes.size > max) return io.github.ahmetdurmus1218.jarvis.ui.WebFetch.Failed("Yanıt boyut sınırını aştı")
                io.github.ahmetdurmus1218.jarvis.ui.WebFetch.Ok(bytes.decodeToString(), uri.host, bytes.size.toLong())
            }
        } catch (e: Exception) {
            io.github.ahmetdurmus1218.jarvis.ui.WebFetch.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    companion object {
        /** A failed try that keeps every downloaded byte: the next try continues from there. */
        const val RESUME_LATER = "Sunucu şu an kaldığı yerden vermedi; indirilen kısım duruyor, tekrar denenince sürer"
        const val BUSY = "Bu dosya başka bir indirmede açık; indirilen kısım duruyor, birazdan tekrar deneyin"
        private const val LOCK_TRIES = 40
        private const val LOCK_WAIT_MS = 500L

        /** A mirror that does not answer quickly is left out; the others carry the download. */
        private const val PROBE_MS = 15_000L

        fun defaultClient(): HttpClient = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(30))
            .sslContext(PinningTrust.sslContext())
            .build()

        /** Policy check plus a second check with java.net.URI, so two URL parsers can never disagree on the host. */
        fun productionUrlCheck(url: String): DownloadPolicy.Verdict {
            val v = DownloadPolicy.checkUrl(url)
            if (v is DownloadPolicy.Verdict.Denied) return v
            val uri = runCatching { URI(url) }.getOrNull() ?: return DownloadPolicy.Verdict.Denied("Geçersiz adres")
            val host = uri.host
            if (!"https".equals(uri.scheme, ignoreCase = true) || host == null || !DownloadPolicy.hostAllowed(host)) {
                return DownloadPolicy.Verdict.Denied("İzin listesinde olmayan alan adı: $host")
            }
            return DownloadPolicy.Verdict.Allowed
        }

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
}

/**
 * Validates normally against the JDK trust store, then requires that the chain (including the
 * trust anchor that signed it) contains a pinned CA key for the host. Pins match gate/Pins.kt.
 */
internal object PinningTrust {
    private val AMAZON = setOf(
        "++MBgDH5WGvL9Bcn5Be30cRcL0f5O+NyoXuWtQdX1aI=", "f0KW/FtqTjs108NpYj42SrGvOB2PpxIVM8nWxjPqJGE=",
        "NqvDJlas/GRcYbcWE8S/IceH9cq77kg0jVhZeAPXq8k=", "9+ze1cZgR9KO1kZrVDxA4HQ6voHRCSVNz4RdTCx4U8U=",
        "DxH4tt40L+eduF6szpY6TONlxhZhBd+pJ9wbHlQ2fuw=",
    )
    private val LETS_ENCRYPT = setOf(
        "C5+lpZ7tcVwmwQIMcRtPbsQtWLABXhQzejna0wHFr8M=", "diGVwiVYbubAI3RW4hB9xU8e/CH2GnkuvVFZE8zmgzI=",
        "fk6IOKit1ild5647BH06ujSIq5XbCgqlbYl6ANhhi88=", "LoMHBotttiDko50Gi13uXW71eIy7LAttI+rYT8wXF4w=",
        "nWN7PSep5XDQdge5zK24CnCRXHr3KvzhKEGxsdqCX9E=",
        // Root YE, YE1-YE3, YR3 (Let's Encrypt's 2025 hierarchy, from the Kiwix mirrors on 2026-12-06).
        "sCkq5UWXjg+7mKu9lMhhYF5bGLsy7VI/UNW3tccdR7w=", "brzvtCELCIZUo4sD/qPX0ccRtPsd3DY6RfmxpOU9oB4=",
        "s/tdAOmUzd8syaTuqfgGvFcn6DzA5Cmb+Vby1ST+U3Y=", "ppiiCCS+BOR6GjPE+kiHMb6SAR8jox6QDiyibJwqz84=",
        "UaqofZhLVZrGnpKfiIoCLYMuCJ/026CkErUQG8pLx5k=",
    )
    private val SECTIGO = setOf(
        "sLVjNUaFYfW7n6EtgBeEpjOlcnBdNPMrZDRF36iwBdE=", "Douxi77vs4G+Ib/BogbTFymEYq0QSFXwSgVCaZcI09Q=",
        "ZSagvDzjltLkewXEBuDxIzpW/dpVw1Juvvmd0hhkzdY=", "ICGRfpgmOUXIWcQ/HXPLQTkFPEFPoDyjvH7ohhQpjzs=",
        "x4QzPSC810K5/cMjb05Qm4k3Bw5zBn4lTdO/nEW/Td4=",
    )

    /** Wikimedia's CAs (tr.wikipedia.org): DigiCert, GlobalSign and Let's Encrypt roots (see gate/Pins.kt). */
    private val WIKIMEDIA = setOf(
        "r/mIkG3eEpVdm+u/ko/cwxzOMo1bk4TyHIlByibiA5E=", "i7WTqTvh0OioIruIfFR4kMPnBqrS2rdiVPl/s2uC/CY=",
        "uUwZgwDOxcBXrQcntwu+kYFpkiVkOaezL0WYEZ3anJc=", "oC+voZLIy4HLE0FVT5wFtxzKKokLDRKY1oNkfJYe+98=",
        "ape1HIIZ6T5d7GS61YBs3rD4NVvkfnVwELcCRW4Bqv0=", "K87oWBWM9UZfyddvDfoxL+8lpNyoUB2ptGtn0fv6G2Q=",
        "cGuxAXyFXFkWm61cF4HPWX8S0srS9j0aSqN0k4AP+4A=", "aCdH+LpiG4fN07wpXtXKvOciocDANj0daLOJKNJ4fx4=",
        "CLOmM1/OXvSPjw5UOYbAf9GKOxImEp9hhku9W90fHMk=", "fg6tdrtoGdwvVFEahDVPboswe53YIFjqbABPAdndpd8=",
        "rn+WLLnmp9v3uDP7GPqbcaiRdd+UnCMrap73yz3yu/w=", "4EoCLOMvTM8sf2BGKHuCijKpCfXnUUR/g/0scfb9gXM=",
    ) + LETS_ENCRYPT

    /** Google Trust Services roots R1, R3, R4 (storage.googleapis.com). */
    private val GOOGLE = setOf(
        "hxqRlPTu1bMS/0DITB1SSu0vd4u/8l8TjPgfaAp63Gc=", "QXnt2YHvdHR3tJYmQIr0Paosp6t/nggsEGD4QJZ3Q0g=",
        "mEflZT5enoR1FuXLgYYGqnVEoZvmf9c2bVBpiOjYQ0c=",
    )

    private val KIWIX_MIRRORS = setOf("wi.mirror.driftle.ss", "ny.mirror.driftle.ss", "ftp.nluug.nl", "mirrors.dotsrc.org")

    fun pinsFor(host: String): Set<String> {
        val h = host.lowercase()
        return when {
            h == "huggingface.co" || h.endsWith(".huggingface.co") || h == "hf.co" || h.endsWith(".hf.co") -> AMAZON
            h == "download.kiwix.org" || h.endsWith(".download.kiwix.org") -> LETS_ENCRYPT
            h in KIWIX_MIRRORS -> LETS_ENCRYPT
            h == "dumps.wikimedia.org" -> WIKIMEDIA
            // github.com went from Sectigo to Let's Encrypt on 2026-12-26; its file hosts were there before (D154).
            h == "github.com" || h == "objects.githubusercontent.com" || h == "release-assets.githubusercontent.com" -> SECTIGO + LETS_ENCRYPT
            h == "storage.googleapis.com" -> GOOGLE
            h == "tr.wikipedia.org" -> WIKIMEDIA
            h == "feeds.bbci.co.uk" -> WIKIMEDIA + SECTIGO + AMAZON + GOOGLE
            else -> emptySet()
        }
    }

    fun spki(cert: X509Certificate): String =
        Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(cert.publicKey.encoded))

    fun sslContext(): SSLContext {
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(null as KeyStore?) }
        val base = tmf.trustManagers.filterIsInstance<X509ExtendedTrustManager>().first()
        val tm = object : X509ExtendedTrustManager() {
            private fun pinCheck(chain: Array<out X509Certificate>, host: String?) {
                val pins = pinsFor(host ?: throw CertificateException("Ana bilgisayar adı yok"))
                if (pins.isEmpty()) throw CertificateException("İzin listesinde olmayan alan adı: $host")
                val anchors = base.acceptedIssuers.filter { a -> chain.any { it.issuerX500Principal == a.subjectX500Principal } }
                val keys = (chain.toList() + anchors).map(::spki)
                if (keys.none { it in pins }) throw CertificateException(io.github.ahmetdurmus1218.jarvis.core.models.GateAdvice.unknownCertificate(host))
            }
            override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String, engine: SSLEngine) {
                base.checkServerTrusted(chain, authType, engine)
                pinCheck(chain, engine.peerHost)
            }
            override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String, socket: Socket) {
                base.checkServerTrusted(chain, authType, socket)
                pinCheck(chain, (socket as? javax.net.ssl.SSLSocket)?.handshakeSession?.peerHost)
            }
            override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) =
                throw CertificateException("Ana bilgisayar adı olmadan doğrulama yapılmaz")
            override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String, engine: SSLEngine) = throw CertificateException()
            override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String, socket: Socket) = throw CertificateException()
            override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) = throw CertificateException()
            override fun getAcceptedIssuers(): Array<X509Certificate> = base.acceptedIssuers
        }
        return SSLContext.getInstance("TLS").apply { init(null, arrayOf(tm), null) }
    }
}
