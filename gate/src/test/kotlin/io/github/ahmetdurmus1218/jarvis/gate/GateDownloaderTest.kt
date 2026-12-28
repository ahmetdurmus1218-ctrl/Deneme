package io.github.ahmetdurmus1218.jarvis.gate

import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.ModelLock
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.net.DownloadPolicy
import io.github.ahmetdurmus1218.jarvis.core.net.PieceProgress
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.File
import java.io.RandomAccessFile
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Exercises the real gate download logic against scripted HTTP responses (no network). */
class GateDownloaderTest {
    private val body = "hello world".toByteArray()
    private val sha = "b94d27b9934d3e08a52e52d7da7dabfac484efe37a5380ee9088f7ace2efcde9"
    private val item = LockedItem(
        "m", "llm", listOf("android"), "M", "g", "https://huggingface.co/org/repo/resolve/abc/m.gguf",
        "huggingface.co", "m.gguf", body.size.toLong(), sha, "abc", "hf:org/repo@abc/m.gguf",
    )
    private val registry = ModelRegistry(ModelLock(1, items = listOf(item)))
    private val seen: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())

    private fun client(handler: (Request) -> Response): OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor(Interceptor { chain -> chain.request().also { seen += it.url.toString() }.let(handler) })
        .build()

    private fun respond(req: Request, code: Int, bytes: ByteArray = ByteArray(0), headers: Map<String, String> = emptyMap()): Response =
        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(code).message("test")
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .body(bytes.toResponseBody(null))
            .build()

    private fun target(prefill: ByteArray = ByteArray(0)): Pair<File, RandomAccessFile> {
        val f = File.createTempFile("gate", ".part").apply { deleteOnExit(); writeBytes(prefill) }
        return f to RandomAccessFile(f, "rw")
    }

    private fun request() = GateRequest(item.id, item.url, item.sha256, item.size, item.fileName)

    @Test
    fun onlyLockedItemsAreAccepted() {
        val gate = GateDownloader(registry, client { error("no network expected") })
        assertEquals(item, gate.validate(request()))
        assertFailsWith<GateException> { gate.validate(request().copy(itemId = "other")) }
        assertFailsWith<GateException> { gate.validate(request().copy(url = "https://huggingface.co/evil/m.gguf")) }
        assertFailsWith<GateException> { gate.validate(request().copy(sha256 = "0".repeat(64))) }
        assertFailsWith<GateException> { gate.validate(request().copy(size = 999)) }
        val apk = item.copy(id = "apk", fileName = "evil.apk", url = "https://huggingface.co/x/evil.apk")
        val withApk = GateDownloader(ModelRegistry(ModelLock(1, items = listOf(apk))), client { error("no network expected") })
        assertFailsWith<GateException> { withApk.validate(GateRequest(apk.id, apk.url, apk.sha256, apk.size, apk.fileName)) }
    }

    @Test
    fun followsAllowedRedirectAndVerifiesHash() {
        val gate = GateDownloader(registry, client { req ->
            when (req.url.host) {
                "huggingface.co" -> respond(req, 302, headers = mapOf("Location" to "https://us.aws.cdn.hf.co/xet-bridge-us/abc?sig=1"))
                "us.aws.cdn.hf.co" -> respond(req, 200, body)
                else -> error("unexpected ${req.url}")
            }
        })
        val (file, raf) = target()
        val result = raf.use { gate.download(item, it.fd, AtomicBoolean(false)) { _, _ -> } }
        assertEquals(GateResult(body.size.toLong(), "us.aws.cdn.hf.co", sha), result)
        assertContentEquals(body, file.readBytes())
    }

    @Test
    fun redirectOutsideTheAllowlistIsRefused() {
        val gate = GateDownloader(registry, client { req ->
            if (req.url.host == "huggingface.co") respond(req, 302, headers = mapOf("Location" to "https://evil.example/m.gguf"))
            else error("must never contact ${req.url}")
        })
        val (_, raf) = target()
        val e = assertFailsWith<GateException> { raf.use { gate.download(item, it.fd, AtomicBoolean(false)) { _, _ -> } } }
        assertTrue(e.message!!.contains("İzin listesinde"), e.message)
        assertEquals(listOf(item.url), seen)
    }

    @Test
    fun redirectToPlainHttpIsRefused() {
        val gate = GateDownloader(registry, client { req -> respond(req, 302, headers = mapOf("Location" to "http://us.aws.cdn.hf.co/x")) })
        val (_, raf) = target()
        val e = assertFailsWith<GateException> { raf.use { gate.download(item, it.fd, AtomicBoolean(false)) { _, _ -> } } }
        assertTrue(e.message!!.contains("HTTPS"), e.message)
    }

    @Test
    fun resumesWithRangeRequest() {
        val gate = GateDownloader(registry, client { req ->
            assertEquals("bytes=5-", req.header("Range"))
            respond(req, 206, body.copyOfRange(5, body.size), mapOf("Content-Range" to "bytes 5-10/11"))
        })
        val (file, raf) = target(body.copyOfRange(0, 5))
        raf.use { gate.download(item, it.fd, AtomicBoolean(false)) { _, _ -> } }
        assertContentEquals(body, file.readBytes())
    }

    @Test
    fun serverIgnoringRangeNeverStartsOver() {
        // The partial file is kept (never thrown away for a fresh start); the next try continues from it.
        val gate = GateDownloader(registry, client { req -> respond(req, 200, body) })
        val (file, raf) = target("HELLO".toByteArray())
        val e = assertFailsWith<GateException> { raf.use { gate.download(item, it.fd, AtomicBoolean(false)) { _, _ -> } } }
        assertEquals(GateDownloader.RESUME_LATER, e.message)
        assertContentEquals("HELLO".toByteArray(), file.readBytes())
    }

    @Test
    fun oversizedResponseIsRejected() {
        val gate = GateDownloader(registry, client { req -> respond(req, 200, ByteArray(500)) })
        val (_, raf) = target()
        val e = assertFailsWith<GateException> { raf.use { gate.download(item, it.fd, AtomicBoolean(false)) { _, _ -> } } }
        assertTrue(e.message!!.contains("Boyut"), e.message)
    }

    @Test
    fun hashMismatchIsReportedAndTheFileIsKept() {
        val wrong = "hello WORLD".toByteArray()
        val gate = GateDownloader(registry, client { req -> respond(req, 200, wrong) })
        val (file, raf) = target()
        val r = raf.use { gate.download(item, it.fd, AtomicBoolean(false)) { _, _ -> } }
        assertTrue(!r.sha256.equals(item.sha256, ignoreCase = true), "the wrong hash must be reported")
        // Never wiped: the user decides (D91).
        assertEquals(wrong.size.toLong(), file.length())
    }

    @Test
    fun cancellationStopsTheTransfer() {
        val gate = GateDownloader(registry, client { req -> respond(req, 200, body) })
        val (_, raf) = target()
        val e = assertFailsWith<GateException> { raf.use { gate.download(item, it.fd, AtomicBoolean(true)) { _, _ -> } } }
        assertTrue(e.message!!.contains("İptal"), e.message)
    }

    // ---- several connections side by side (split download) ----

    private val big = ByteArray(1000) { (it * 31 % 251).toByte() }
    private val bigItem = item.copy(
        id = "big", size = big.size.toLong(),
        sha256 = java.security.MessageDigest.getInstance("SHA-256").digest(big).joinToString("") { "%02x".format(it) },
    )
    private val bigRegistry = ModelRegistry(ModelLock(1, items = listOf(bigItem)))

    /** A CDN that serves byte ranges like Hugging Face's (after one redirect). */
    private fun rangeServer(fail: (Long) -> Boolean = { false }): (Request) -> Response = { req ->
        when (req.url.host) {
            "huggingface.co" -> respond(req, 302, headers = mapOf("Location" to "https://us.aws.cdn.hf.co/xet/big?sig=1"))
            "us.aws.cdn.hf.co" -> {
                val m = Regex("bytes=(\\d+)-(\\d*)").find(req.header("Range").orEmpty())
                if (m == null) respond(req, 200, big) else {
                    val a = m.groupValues[1].toLong()
                    val b = m.groupValues[2].toLongOrNull()?.coerceAtMost(big.size - 1L) ?: (big.size - 1L)
                    if (fail(a)) respond(req, 500) else
                        respond(req, 206, big.copyOfRange(a.toInt(), b.toInt() + 1), mapOf("Content-Range" to "bytes $a-$b/${big.size}"))
                }
            }
            else -> error("unexpected ${req.url}")
        }
    }

    private fun split(
        handler: (Request) -> Response,
        store: GateDownloader.ProgressStore = GateDownloader.ProgressStore.InMemory(),
        mirrors: List<String> = emptyList(),
    ) = GateDownloader(bigRegistry, client(handler), store, chunk = 64, connections = 3, minParallel = 1, mirrors = { mirrors }, retryDelayMs = 1)

    /** Serves [big] in ranges, like the Kiwix mirrors do. */
    private fun ranged(req: Request, fail: Boolean = false): Response {
        val m = Regex("bytes=(\\d+)-(\\d*)").find(req.header("Range").orEmpty()) ?: return respond(req, 200, big)
        val a = m.groupValues[1].toLong()
        val b = m.groupValues[2].toLongOrNull()?.coerceAtMost(big.size - 1L) ?: (big.size - 1L)
        if (fail && a != b) return respond(req, 500) // answers the probe, then fails every piece
        return respond(req, 206, big.copyOfRange(a.toInt(), b.toInt() + 1), mapOf("Content-Range" to "bytes $a-$b/${big.size}"))
    }

    @Test
    fun aBigFileComesInPiecesOverSeveralConnections() {
        val (file, raf) = target()
        var last = 0L
        val result = raf.use { split(rangeServer()).download(bigItem, it.fd, AtomicBoolean(false)) { b, _ -> last = b } }
        assertContentEquals(big, file.readBytes())
        assertEquals("us.aws.cdn.hf.co", result.host)
        assertEquals(bigItem.sha256, result.sha256)
        assertEquals(big.size.toLong(), last)
        val pieces = seen.filter { it.contains("cdn.hf.co") }
        assertTrue(pieces.size >= 16, "1 probe + 16 pieces, got ${pieces.size}")
        // Every request, piece or redirect, went only to allowed hosts.
        assertTrue(seen.all { it.startsWith("https://huggingface.co/") || it.startsWith("https://us.aws.cdn.hf.co/") }, seen.toString())
    }

    @Test
    fun aServerWithoutRangesGetsOneStream() {
        val (file, raf) = target()
        raf.use { split({ req -> respond(req, 200, big) }).download(bigItem, it.fd, AtomicBoolean(false)) { _, _ -> } }
        assertContentEquals(big, file.readBytes())
    }

    @Test
    fun aFailingPieceIsRetriedAndFinishedPiecesAreKeptForNextTime() {
        val store = GateDownloader.ProgressStore.InMemory()
        val (file, raf) = target()
        val e = assertFailsWith<GateException> {
            raf.use { split(rangeServer(fail = { it == 320L }), store).download(bigItem, it.fd, AtomicBoolean(false)) { _, _ -> } }
        }
        // Every piece but the broken one is on disk and recorded, nothing is thrown away.
        assertEquals(1000L - 64, e.bytes)
        val saved = store.get(bigItem.sha256)!!
        assertEquals(320L, saved.prefix)
        assertEquals(setOf(384L, 448L, 512L, 576L, 640L, 704L, 768L, 832L, 896L, 960L), saved.done)
        assertContentEquals(big.copyOfRange(0, 320), file.readBytes().copyOfRange(0, 320))
        seen.clear()
        val raf2 = RandomAccessFile(file, "rw")
        raf2.use { split(rangeServer(), store).download(bigItem, it.fd, AtomicBoolean(false)) { _, _ -> } }
        assertContentEquals(big, file.readBytes())
        assertEquals(null, store.get(bigItem.sha256), "cleared once complete")
        // Only the missing piece came again (plus the probe and redirects).
        val pieces = seen.filter { it.contains("cdn.hf.co") }
        assertEquals(2, pieces.size, seen.toString())
    }

    @Test
    fun piecesComeFromSeveralMirrorsAndABrokenMirrorIsLeftOut() {
        val mirrors = listOf(
            "https://ftp.nluug.nl/pub/kiwix/big.zim", "https://mirrors.dotsrc.org/kiwix/big.zim", "https://wi.mirror.driftle.ss/kiwix/big.zim",
        )
        val used = java.util.concurrent.ConcurrentHashMap<String, Int>()
        val handler: (Request) -> Response = { req ->
            used.merge(req.url.host, 1, Int::plus)
            when (req.url.host) {
                "ftp.nluug.nl" -> ranged(req)
                "mirrors.dotsrc.org" -> ranged(req, fail = true)
                "wi.mirror.driftle.ss" -> respond(req, 404) // this mirror does not have the file
                "huggingface.co" -> respond(req, 302, headers = mapOf("Location" to "https://us.aws.cdn.hf.co/xet/big?sig=1"))
                "us.aws.cdn.hf.co" -> ranged(req)
                else -> error("unexpected ${req.url}")
            }
        }
        val (file, raf) = target()
        val result = raf.use { split(handler, mirrors = mirrors).download(bigItem, it.fd, AtomicBoolean(false)) { _, _ -> } }
        assertContentEquals(big, file.readBytes())
        assertEquals("ftp.nluug.nl", result.host)
        // Two mirrors answered, so the (slow) main server only got the probe.
        assertEquals(1, used["us.aws.cdn.hf.co"])
        assertTrue(used["ftp.nluug.nl"]!! >= 16, used.toString())
    }

    @Test
    fun theSameFileAskedAgainStartsFromWhatIsOnDisk() {
        val store = GateDownloader.ProgressStore.InMemory()
        val (file, raf) = target()
        val cancel = AtomicBoolean(false)
        val e = assertFailsWith<GateException> {
            raf.use {
                split({ req -> ranged(req).also { r -> if (r.code == 206 && req.header("Range") == "bytes=448-511") cancel.set(true) } }, store)
                    .download(bigItem, it.fd, cancel) { _, _ -> }
            }
        }
        assertEquals("İptal edildi", e.message)
        val kept = store.get(bigItem.sha256)!!
        assertTrue(kept.completeBytes(1000) > 0, kept.toString())
        seen.clear()
        RandomAccessFile(file, "rw").use { split({ req -> ranged(req) }, store).download(bigItem, it.fd, AtomicBoolean(false)) { _, _ -> } }
        assertContentEquals(big, file.readBytes())
        assertTrue(seen.size - 1 < 16, "only the missing pieces again, got ${seen.size}")
    }

    @Test
    fun rickKeepsThePieceRecordSoAClearedGateStillContinues() {
        // First attempt: the gate records pieces and every update also goes to Rick.
        var rickCopy: String? = null
        val gateOwn = GateDownloader.ProgressStore.InMemory()
        val (file, raf) = target()
        assertFailsWith<GateException> {
            raf.use {
                val store = SharedProgressStore(gateOwn, null, 1000) { p -> rickCopy = p?.encode() }
                split(rangeServer(fail = { it == 320L })).download(bigItem, it.fd, AtomicBoolean(false), store) { _, _ -> }
            }
        }
        val kept = PieceProgress.decode(rickCopy)!!
        assertEquals(320L, kept.prefix)
        assertEquals(10, kept.done.size)
        // Kapı is reinstalled: its own record is gone. Rick hands its copy back with the request.
        seen.clear()
        val freshGate = GateDownloader.ProgressStore.InMemory()
        RandomAccessFile(file, "rw").use {
            val store = SharedProgressStore(freshGate, PieceProgress.decode(rickCopy), 1000) { p -> rickCopy = p?.encode() }
            split(rangeServer()).download(bigItem, it.fd, AtomicBoolean(false), store) { _, _ -> }
        }
        assertContentEquals(big, file.readBytes())
        // Only the missing piece came again: nothing that was on disk was thrown away.
        assertEquals(2, seen.count { it.contains("cdn.hf.co") }, seen.toString())
        assertEquals(null, rickCopy, "Rick's copy is cleared once the file is complete")
    }

    @Test
    fun theRecordThatTrustsMoreOfTheFileWins() {
        val gate = GateDownloader.ProgressStore.InMemory().apply { set("x", PieceProgress(128, 64)) }
        val behind = SharedProgressStore(gate, PieceProgress(64, 64), 1000) {}
        assertEquals(PieceProgress(128, 64), behind.get("x"))
        val ahead = SharedProgressStore(gate, PieceProgress(128, 64, setOf(256L, 320L)), 1000) {}
        assertEquals(PieceProgress(128, 64, setOf(256L, 320L)), ahead.get("x"))
        assertEquals(PieceProgress(64, 64), SharedProgressStore(GateDownloader.ProgressStore.InMemory(), PieceProgress(64, 64), 1000) {}.get("x"))
        assertEquals(null, PieceProgress.decode("-5|64|"))
        assertEquals(null, PieceProgress.decode("0|64|-64"))
    }

    @Test
    fun aKilledSplitDownloadNeverResumesPastAGap() {
        // The gate was killed: pieces past byte 100 were written with a gap; only 100 bytes are safe.
        val store = GateDownloader.ProgressStore.InMemory().apply { set(bigItem.sha256, PieceProgress(100, 64)) }
        val prefill = big.copyOfRange(0, 100) + ByteArray(400)
        val (file, raf) = target(prefill)
        raf.use { split(rangeServer(), store).download(bigItem, it.fd, AtomicBoolean(false)) { _, _ -> } }
        assertContentEquals(big, file.readBytes())
        assertTrue(seen.any { it.contains("cdn.hf.co") }, seen.toString())
    }

    @Test
    fun aPieceRedirectedOffTheAllowlistIsRefused() {
        var probe = true
        val handler: (Request) -> Response = { req ->
            when (req.url.host) {
                "huggingface.co" -> if (probe) { probe = false; respond(req, 302, headers = mapOf("Location" to "https://us.aws.cdn.hf.co/x")) }
                    else respond(req, 302, headers = mapOf("Location" to "https://evil.example/x"))
                "us.aws.cdn.hf.co" -> if (req.header("Range") == "bytes=0-0") respond(req, 206, big.copyOfRange(0, 1), mapOf("Content-Range" to "bytes 0-0/1000"))
                    else respond(req, 403) // "expired": the piece goes back to huggingface.co, which now points elsewhere
                else -> error("must never contact ${req.url}")
            }
        }
        val (_, raf) = target()
        val e = assertFailsWith<GateException> { raf.use { split(handler).download(bigItem, it.fd, AtomicBoolean(false)) { _, _ -> } } }
        assertTrue(e.message!!.contains("İzin listesinde"), e.message)
        assertTrue(seen.none { it.contains("evil.example") })
    }

    @Test
    fun aServerReportingAnotherSizeIsRefused() {
        val handler: (Request) -> Response = { req -> respond(req, 206, big.copyOfRange(0, 1), mapOf("Content-Range" to "bytes 0-0/999999")) }
        val (_, raf) = target()
        val e = assertFailsWith<GateException> { raf.use { split(handler).download(bigItem, it.fd, AtomicBoolean(false)) { _, _ -> } } }
        assertTrue(e.message!!.contains("boyut"), e.message)
    }

    // ---- items that are a byte range of a bigger upstream file (D79) ----

    /** The upstream file: [big] sits at byte 300 between bytes Rick never wants. */
    private val upstream = ByteArray(300) { 7 } + big + ByteArray(200) { 9 }
    private val sliceItem = bigItem.copy(id = "slice", fileName = "slice.tensors", offset = 300)

    private fun upstreamServer(req: Request): Response {
        val m = Regex("bytes=(\\d+)-(\\d*)").find(req.header("Range").orEmpty()) ?: return respond(req, 200, upstream)
        val a = m.groupValues[1].toLong()
        val b = m.groupValues[2].toLongOrNull()?.coerceAtMost(upstream.size - 1L) ?: (upstream.size - 1L)
        return respond(req, 206, upstream.copyOfRange(a.toInt(), b.toInt() + 1), mapOf("Content-Range" to "bytes $a-$b/${upstream.size}"))
    }

    @Test
    fun aSlicedItemAsksOnlyForItsOwnBytes() {
        val ranges = java.util.Collections.synchronizedList(mutableListOf<String>())
        val gate = GateDownloader(ModelRegistry(ModelLock(1, items = listOf(sliceItem))), client { req ->
            ranges += req.header("Range").orEmpty(); upstreamServer(req)
        })
        val (file, raf) = target()
        raf.use { gate.download(sliceItem, it.fd, AtomicBoolean(false)) { _, _ -> } }
        assertContentEquals(big, file.readBytes())
        assertEquals(listOf("bytes=300-1299"), ranges)
    }

    @Test
    fun aSlicedItemResumesInsideItsRange() {
        val ranges = mutableListOf<String>()
        val gate = GateDownloader(ModelRegistry(ModelLock(1, items = listOf(sliceItem))), client { req ->
            ranges += req.header("Range").orEmpty(); upstreamServer(req)
        })
        val (file, raf) = target(big.copyOfRange(0, 400))
        raf.use { gate.download(sliceItem, it.fd, AtomicBoolean(false)) { _, _ -> } }
        assertContentEquals(big, file.readBytes())
        assertEquals(listOf("bytes=700-1299"), ranges)
    }

    @Test
    fun aSlicedItemRefusesAServerSendingTheWholeFile() {
        val gate = GateDownloader(ModelRegistry(ModelLock(1, items = listOf(sliceItem))), client { req -> respond(req, 200, upstream) })
        val (file, raf) = target()
        val e = assertFailsWith<GateException> { raf.use { gate.download(sliceItem, it.fd, AtomicBoolean(false)) { _, _ -> } } }
        assertTrue(e.message!!.contains("parçasını"), e.message)
        assertEquals(0L, file.length())
    }

    @Test
    fun aSlicedItemComesInPiecesFromInsideItsRange() {
        val ranges = java.util.Collections.synchronizedList(mutableListOf<String>())
        val gate = GateDownloader(
            ModelRegistry(ModelLock(1, items = listOf(sliceItem))),
            client { req -> ranges += req.header("Range").orEmpty(); upstreamServer(req) },
            GateDownloader.ProgressStore.InMemory(), chunk = 64, connections = 3, minParallel = 1, mirrors = { emptyList() }, retryDelayMs = 1,
        )
        val (file, raf) = target()
        raf.use { gate.download(sliceItem, it.fd, AtomicBoolean(false)) { _, _ -> } }
        assertContentEquals(big, file.readBytes())
        assertTrue(ranges.size > 2, ranges.toString())
        for (r in ranges) {
            val (a, b) = Regex("bytes=(\\d+)-(\\d+)").find(r)!!.destructured
            assertTrue(a.toLong() >= 300 && b.toLong() <= 1299, "range $r leaves the item")
        }
    }

    // ---- certificate pins checked against the real root certificates in the JDK trust store ----

    private val roots: List<X509Certificate> by lazy {
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(null as KeyStore?) }
        tmf.trustManagers.filterIsInstance<X509TrustManager>().first().acceptedIssuers.toList()
    }

    private fun root(cn: String): X509Certificate =
        roots.firstOrNull { it.subjectX500Principal.name.contains("CN=$cn,") || it.subjectX500Principal.name.endsWith("CN=$cn") }
            ?: error("root $cn not in trust store")

    @Test
    fun pinsMatchTheRealCertificateAuthorities() {
        val amazon = root("Amazon Root CA 1")
        val isrg = root("ISRG Root X1")
        val usertrust = root("USERTrust ECC Certification Authority")
        Pins.pinner.check("huggingface.co", listOf(amazon))
        Pins.pinner.check("cas-bridge.xethub.hf.co", listOf(amazon))
        Pins.pinner.check("download.kiwix.org", listOf(isrg))
        Pins.pinner.check("mirror.download.kiwix.org", listOf(isrg))
        Pins.pinner.check("release-assets.githubusercontent.com", listOf(isrg))
        Pins.pinner.check("github.com", listOf(usertrust))
        Pins.pinner.check("github.com", listOf(isrg))
        Pins.pinner.check("github.com", listOf(root("ISRG Root X2")))
        Pins.pinner.check("storage.googleapis.com", listOf(root("GTS Root R1")))
        assertFailsWith<SSLPeerUnverifiedException> { Pins.pinner.check("storage.googleapis.com", listOf(amazon)) }
        assertFailsWith<SSLPeerUnverifiedException> { Pins.pinner.check("huggingface.co", listOf(isrg)) }
        assertFailsWith<SSLPeerUnverifiedException> { Pins.pinner.check("github.com", listOf(amazon)) }
        // Wikipedia (approved web searches): DigiCert, GlobalSign and Let's Encrypt chains.
        Pins.pinner.check("tr.wikipedia.org", listOf(root("DigiCert Global Root G2")))
        Pins.pinner.check("tr.wikipedia.org", listOf(root("GlobalSign")))
        Pins.pinner.check("tr.wikipedia.org", listOf(isrg))
        Pins.pinner.check("tr.wikipedia.org", listOf(root("DigiCert TLS ECC P384 Root G5")))
        assertFailsWith<SSLPeerUnverifiedException> { Pins.pinner.check("tr.wikipedia.org", listOf(amazon)) }
    }

    @Test
    fun webQueriesOtherThanRicksWikipediaSearchAreRefused() {
        val q = GateQuery(client { req -> respond(req, 200, "{}".toByteArray()) })
        for (url in listOf(
            "https://tr.wikipedia.org/w/api.php?action=edit&title=X",
            "https://huggingface.co/api/models",
            io.github.ahmetdurmus1218.jarvis.core.assistant.OnlineWikipedia.searchUrl("kedi").replace("https://", "http://"),
        )) {
            val e = assertFailsWith<GateException> { q.fetch(url) }
            assertTrue(e.message!!.contains("reddedildi"), e.message)
        }
        assertTrue(seen.isEmpty(), "refused before any request")
    }

    @Test
    fun aWikipediaSearchReturnsJsonWithinTheLimit() {
        val url = io.github.ahmetdurmus1218.jarvis.core.assistant.OnlineWikipedia.searchUrl("Çanakkale")
        val json = mapOf("Content-Type" to "application/json; charset=utf-8")
        val ok = GateQuery(client { req -> respond(req, 200, "{\"query\":{}}".toByteArray(), json) }).fetch(url)
        assertEquals("{\"query\":{}}", ok.body)
        assertEquals("tr.wikipedia.org", ok.host)
        assertTrue(seen.single().contains("gsrsearch=%C3%87anakkale"), seen.single())
        assertFailsWith<GateException> { GateQuery(client { req -> respond(req, 200, "<html>".toByteArray(), mapOf("Content-Type" to "text/html")) }).fetch(url) }
        val big = ByteArray(io.github.ahmetdurmus1218.jarvis.core.assistant.OnlineWikipedia.MAX_BYTES + 10) { 'a'.code.toByte() }
        assertFailsWith<GateException> { GateQuery(client { req -> respond(req, 200, big, json) }).fetch(url) }
        assertFailsWith<GateException> { GateQuery(client { req -> respond(req, 302, ByteArray(0), mapOf("Location" to "https://evil.example/")) }).fetch(url) }
    }

    @Test
    fun everyAllowedHostIsPinned() {
        val samples = DownloadPolicy.ALLOWED_HOSTS.map { if (it.startsWith("*.")) "cdn.sub" + it.substring(1) else it }
        for (host in samples) {
            assertTrue(DownloadPolicy.hostAllowed(host), host)
            assertTrue(Pins.pinner.findMatchingPins(host).isNotEmpty(), "no pins for $host")
        }
    }

    /**
     * Against the real Kiwix mirrors (CI machines have internet): each one passes the certificate pins
     * and serves the locked library file in pieces, at the locked size. Skipped only without network.
     */
    @Test
    fun liveKiwixMirrorsThroughThePins() {
        val zim = ModelRegistry.bundled.lock.items.first { it.kind == "zim" && "wikipedia" in it.url }
        val http = GateDownloader.defaultClient()
        for (url in io.github.ahmetdurmus1218.jarvis.core.net.KiwixMirrors.mirrorsFor(zim.url)) {
            val req = Request.Builder().url(url).header("Range", "bytes=0-0").header("User-Agent", "JarvisKapi/1").build()
            try {
                http.newCall(req).execute().use { r ->
                    assertEquals(206, r.code, url)
                    assertEquals("bytes 0-0/${zim.size}", r.header("Content-Range"), url)
                }
                println("live mirror ok: $url")
            } catch (e: java.io.IOException) {
                if (e is SSLPeerUnverifiedException || e is javax.net.ssl.SSLHandshakeException) throw AssertionError("pins refused $url", e)
                println("live mirror test skipped for $url: ${e.javaClass.simpleName} ${e.message}")
            }
        }
    }

    /**
     * Against the real tr.wikipedia.org (CI machines have internet): the pins accept Wikimedia's
     * actual chain and the API answers in the format Rick reads. Skipped only when there is no
     * network at all; a pinning or format problem fails.
     */
    @Test
    fun liveWikipediaSearchThroughThePins() {
        val url = io.github.ahmetdurmus1218.jarvis.core.assistant.OnlineWikipedia.searchUrl("Atatürk")
        val r = try {
            GateQuery().fetch(url)
        } catch (e: GateException) {
            throw e
        } catch (e: java.io.IOException) {
            if (e is SSLPeerUnverifiedException || e is javax.net.ssl.SSLHandshakeException) throw e
            println("live Wikipedia test skipped: ${e.javaClass.simpleName} ${e.message}")
            return
        }
        val pages = io.github.ahmetdurmus1218.jarvis.core.assistant.OnlineWikipedia.parse(r.body)
        assertTrue(pages.isNotEmpty(), r.body.take(300))
        assertTrue(pages.any { "Atatürk" in it.title }, pages.map { it.title }.toString())
        println("live Wikipedia: ${r.bytes} bytes, first: ${pages.first().title}: ${pages.first().text.take(80)}")
    }

    @Test
    fun theNewsFeedIsTheOnlyNewsAddressAndMustBeXml() {
        val url = io.github.ahmetdurmus1218.jarvis.core.assistant.OnlineNews.URL
        val xml = mapOf("Content-Type" to "application/rss+xml; charset=utf-8")
        val ok = GateQuery(client { req -> respond(req, 200, "<rss></rss>".toByteArray(), xml) }).fetch(url)
        assertEquals("feeds.bbci.co.uk", ok.host)
        assertFailsWith<GateException> { GateQuery(client { req -> respond(req, 200, "{}".toByteArray(), mapOf("Content-Type" to "application/json")) }).fetch(url) }
        for (other in listOf("https://feeds.bbci.co.uk/news/rss.xml", "$url?q=x", url.replace("https://", "http://"))) {
            assertFailsWith<GateException> { GateQuery(client { req -> respond(req, 200, ByteArray(0), xml) }).fetch(other) }
        }
        assertTrue(Pins.pinner.findMatchingPins("feeds.bbci.co.uk").isNotEmpty())
    }

    /** Against the real BBC Türkçe feed: the pins accept its chain and the feed has headlines. */
    @Test
    fun liveNewsThroughThePins() {
        val r = try {
            GateQuery().fetch(io.github.ahmetdurmus1218.jarvis.core.assistant.OnlineNews.URL)
        } catch (e: GateException) {
            throw e
        } catch (e: java.io.IOException) {
            if (e is SSLPeerUnverifiedException || e is javax.net.ssl.SSLHandshakeException) throw e
            println("live news test skipped: ${e.javaClass.simpleName} ${e.message}")
            return
        }
        val items = io.github.ahmetdurmus1218.jarvis.core.assistant.OnlineNews.parse(r.body)
        assertTrue(items.size >= 3, r.body.take(300))
        println("live news: ${r.bytes} bytes, ${items.size} headlines, first: ${items.first().title}")
    }
}
