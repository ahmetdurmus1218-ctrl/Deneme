package io.github.ahmetdurmus1218.jarvis.desktop.kapi

import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.Platform
import io.github.ahmetdurmus1218.jarvis.core.net.DownloadPolicy
import io.github.ahmetdurmus1218.jarvis.core.net.ParallelRanges
import io.github.ahmetdurmus1218.jarvis.ui.DownloadOutcome
import io.github.ahmetdurmus1218.jarvis.ui.DownloadProgress
import io.github.ahmetdurmus1218.jarvis.ui.DownloadState
import io.github.ahmetdurmus1218.jarvis.ui.Downloader
import kotlinx.coroutines.Dispatchers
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
     * Gap-free length of a split download (pieces are written side by side, so the .part file can be
     * longer than what is complete). Kept next to it, so closing Rick mid-download never resumes past a gap.
     */
    private fun prefixFile(item: LockedItem) = File(partialDir, item.sha256 + ".prefix")
    private fun safePrefix(item: LockedItem): Long? = runCatching { prefixFile(item).readText().trim().toLong() }.getOrNull()
    private fun setSafePrefix(item: LockedItem, prefix: Long) {
        val tmp = File(partialDir, item.sha256 + ".prefix.tmp")
        tmp.writeText(prefix.toString())
        java.nio.file.Files.move(tmp.toPath(), prefixFile(item).toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
    }
    private fun clearSafePrefix(item: LockedItem) { prefixFile(item).delete() }

    private class KapiFailure(message: String, val bytes: Long) : Exception(message)

    /** Follows redirects with [urlCheck] on every hop; the caller closes the body. */
    private fun open(startUrl: String, range: String?): HttpResponse<java.io.InputStream>? {
        var url = startUrl
        for (hop in 0..DownloadPolicy.MAX_REDIRECTS) {
            when (val v = urlCheck(url)) {
                is DownloadPolicy.Verdict.Denied -> throw KapiFailure(v.reason, -1)
                DownloadPolicy.Verdict.Allowed -> {}
            }
            val rb = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(2)).header("User-Agent", "JarvisKapi/1").GET()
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

    /**
     * Several connections side by side, each fetching its own piece with a Range request (servers slow
     * down a single connection). Returns the host, or null when the server does not serve pieces (then
     * the file comes in one stream as before). On failure the file is cut back to its gap-free part.
     */
    private suspend fun fetchParallel(item: LockedItem, dest: File, start: Long, onProgress: (DownloadProgress) -> Unit): String? {
        val finalUrl = java.util.concurrent.atomic.AtomicReference<String>()
        val probe = open(item.url, "bytes=$start-$start") ?: return null
        probe.body().use {
            val cr = probe.headers().firstValue("content-range").orElse(null)
            if (probe.statusCode() != 206 || ParallelRanges.contentRangeStart(cr) != start) return null
            ParallelRanges.contentRangeTotal(cr)?.let { total ->
                if (total != item.size) throw KapiFailure("Sunucudaki dosyanın boyutu kilit dosyasıyla uyuşmuyor", start)
            }
            finalUrl.set(probe.uri().toString())
        }
        setSafePrefix(item, start)
        val done = java.util.concurrent.atomic.AtomicLong(start)
        val lastReport = java.util.concurrent.atomic.AtomicLong(0)
        val plan = ParallelRanges(start, item.size, chunk)
        java.nio.channels.FileChannel.open(dest.toPath(), java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.WRITE).use { out ->
            try {
                plan.run(connections, onPrefix = { setSafePrefix(item, it) }) { from, to ->
                    var attempt = 0
                    while (true) {
                        var got = 0L
                        try {
                            val r = open(finalUrl.get(), "bytes=$from-${to - 1}") ?: throw java.io.IOException("Çok fazla yönlendirme")
                            r.body().use { input ->
                                // Another status (an expired signed CDN address): tried again from the start address.
                                if (r.statusCode() != 206) throw java.io.IOException("HTTP ${r.statusCode()}")
                                if (ParallelRanges.contentRangeStart(r.headers().firstValue("content-range").orElse(null)) != from) {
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
                            break
                        } catch (e: java.io.IOException) {
                            done.addAndGet(-got)
                            if (++attempt >= PIECE_ATTEMPTS || cancelled.get()) throw e
                            finalUrl.set(item.url)
                        } catch (e: Throwable) {
                            done.addAndGet(-got)
                            throw e
                        }
                    }
                }
            } catch (e: Throwable) {
                out.truncate(plan.prefix)
                setSafePrefix(item, plan.prefix)
                if (e is kotlinx.coroutines.CancellationException) throw e
                throw KapiFailure(e.message ?: e.javaClass.simpleName, plan.prefix)
            }
        }
        return runCatching { URI(finalUrl.get()).host }.getOrNull() ?: item.host
    }

    override suspend fun download(item: LockedItem, onProgress: (DownloadProgress) -> Unit): DownloadOutcome = withContext(Dispatchers.IO) {
        cancelled.set(false)
        when (val v = DownloadPolicy.check(item, Platform.DESKTOP, urlCheck)) {
            is DownloadPolicy.Verdict.Denied -> return@withContext DownloadOutcome.Failed(v.reason)
            DownloadPolicy.Verdict.Allowed -> {}
        }
        partialDir.mkdirs()
        val dest = partialFile(item)
        try {
            // A split download that was stopped may have pieces past a gap: keep only the complete part.
            safePrefix(item)?.let { safe ->
                if (safe < dest.length()) RandomAccessFile(dest, "rw").use { it.setLength(safe) }
            }
            var existing = if (dest.length() > item.size) { dest.delete(); 0L } else dest.length()
            var host = item.host
            val split = if (existing < item.size && minParallel > 0 && item.size - existing >= minParallel) {
                try {
                    fetchParallel(item, dest, existing, onProgress)
                } catch (e: KapiFailure) {
                    return@withContext DownloadOutcome.Failed(e.message ?: "İndirme hatası", if (e.bytes >= 0) e.bytes else existing)
                }
            } else null
            if (split != null) {
                host = split
                existing = item.size
            } else {
                clearSafePrefix(item) // one stream: the file length is the complete part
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
                    if (existing > 0) rb.header("Range", "bytes=$existing-")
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
                    200 -> if (existing > 0) { dest.delete(); existing = 0 }
                    206 -> {
                        val start = r.headers().firstValue("content-range").orElse("")
                            .let { Regex("bytes (\\d+)-").find(it)?.groupValues?.get(1)?.toLongOrNull() }
                        if (start != existing) {
                            r.body().close()
                            return@withContext DownloadOutcome.Failed("Sunucu devam ettirmeyi desteklemedi; tekrar deneyin", existing)
                        }
                    }
                    416 -> {
                        r.body().close()
                        dest.delete()
                        return@withContext DownloadOutcome.Failed("Kısmi dosya geçersizdi; tekrar deneyin", 0)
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
            clearSafePrefix(item)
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
        /** Tries per piece on a dropped connection before the attempt stops (Rick then resumes). */
        const val PIECE_ATTEMPTS = 3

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

    fun pinsFor(host: String): Set<String> {
        val h = host.lowercase()
        return when {
            h == "huggingface.co" || h.endsWith(".huggingface.co") || h == "hf.co" || h.endsWith(".hf.co") -> AMAZON
            h == "download.kiwix.org" || h.endsWith(".download.kiwix.org") -> LETS_ENCRYPT
            h == "github.com" -> SECTIGO
            h == "objects.githubusercontent.com" || h == "release-assets.githubusercontent.com" -> LETS_ENCRYPT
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
                if (keys.none { it in pins }) throw CertificateException("Sertifika sabitleme başarısız: $host")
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
