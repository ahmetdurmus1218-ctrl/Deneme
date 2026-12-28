package io.github.ahmetdurmus1218.jarvis.desktop

import com.sun.net.httpserver.HttpServer
import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.net.DownloadPolicy
import io.github.ahmetdurmus1218.jarvis.desktop.kapi.DesktopKapi
import io.github.ahmetdurmus1218.jarvis.desktop.kapi.PinningTrust
import io.github.ahmetdurmus1218.jarvis.ui.DownloadOutcome
import kotlinx.coroutines.test.runTest
import java.io.File
import java.net.InetSocketAddress
import java.net.http.HttpClient
import java.nio.file.Files
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.Collections
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class DesktopKapiTest {
    private val body = "hello world".toByteArray()
    private val sha = "b94d27b9934d3e08a52e52d7da7dabfac484efe37a5380ee9088f7ace2efcde9"
    private val ranges = Collections.synchronizedList(mutableListOf<String?>())
    private lateinit var server: HttpServer
    private lateinit var base: String

    @BeforeTest
    fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/file") { ex ->
            val range = ex.requestHeaders.getFirst("Range")
            ranges += range
            val from = range?.let { Regex("bytes=(\\d+)-").find(it)?.groupValues?.get(1)?.toInt() }
            if (from != null) {
                ex.responseHeaders.add("Content-Range", "bytes $from-${body.size - 1}/${body.size}")
                ex.sendResponseHeaders(206, (body.size - from).toLong())
                ex.responseBody.use { it.write(body, from, body.size - from) }
            } else {
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
        }
        server.createContext("/redirect") { ex ->
            ex.responseHeaders.add("Location", "/file")
            ex.sendResponseHeaders(302, -1)
            ex.close()
        }
        server.createContext("/norange") { ex ->
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/big") { ex ->
            ex.sendResponseHeaders(200, 500)
            ex.responseBody.use { it.write(ByteArray(500)) }
        }
        server.createContext("/pieces") { ex ->
            val m = Regex("bytes=(\\d+)-(\\d*)").find(ex.requestHeaders.getFirst("Range").orEmpty())
            if (m == null) {
                ex.sendResponseHeaders(200, big.size.toLong())
                ex.responseBody.use { it.write(big) }
            } else {
                val a = m.groupValues[1].toInt()
                val b = m.groupValues[2].toIntOrNull()?.coerceAtMost(big.size - 1) ?: (big.size - 1)
                if (a == failAt) {
                    ex.sendResponseHeaders(500, -1)
                    ex.close()
                } else {
                    pieceRequests += a
                    ex.responseHeaders.add("Content-Range", "bytes $a-$b/${big.size}")
                    ex.sendResponseHeaders(206, (b - a + 1).toLong())
                    ex.responseBody.use { it.write(big, a, b - a + 1) }
                }
            }
        }
        server.createContext("/mirror") { ex ->
            val m = Regex("bytes=(\\d+)-(\\d*)").find(ex.requestHeaders.getFirst("Range").orEmpty())!!
            val a = m.groupValues[1].toInt()
            val b = m.groupValues[2].toIntOrNull()?.coerceAtMost(big.size - 1) ?: (big.size - 1)
            mirrorRequests += a
            ex.responseHeaders.add("Content-Range", "bytes $a-$b/${big.size}")
            ex.sendResponseHeaders(206, (b - a + 1).toLong())
            ex.responseBody.use { it.write(big, a, b - a + 1) }
        }
        server.createContext("/broken") { ex ->
            // Answers the one-byte probe, then fails every piece.
            val m = Regex("bytes=(\\d+)-(\\d*)").find(ex.requestHeaders.getFirst("Range").orEmpty())!!
            val a = m.groupValues[1].toInt()
            if (m.groupValues[2] == a.toString()) {
                ex.responseHeaders.add("Content-Range", "bytes $a-$a/${big.size}")
                ex.sendResponseHeaders(206, 1)
                ex.responseBody.use { it.write(big, a, 1) }
            } else {
                ex.sendResponseHeaders(500, -1)
                ex.close()
            }
        }
        server.createContext("/upstream") { ex ->
            val range = ex.requestHeaders.getFirst("Range")
            upstreamRanges += range.orEmpty()
            val m = range?.let { Regex("bytes=(\\d+)-(\\d*)").find(it) }
            if (m == null) {
                ex.sendResponseHeaders(200, upstream.size.toLong())
                ex.responseBody.use { it.write(upstream) }
            } else {
                val a = m.groupValues[1].toInt()
                val b = m.groupValues[2].toIntOrNull()?.coerceAtMost(upstream.size - 1) ?: (upstream.size - 1)
                ex.responseHeaders.add("Content-Range", "bytes $a-$b/${upstream.size}")
                ex.sendResponseHeaders(206, (b - a + 1).toLong())
                ex.responseBody.use { it.write(upstream, a, b - a + 1) }
            }
        }
        server.createContext("/whole") { ex ->
            ex.sendResponseHeaders(200, upstream.size.toLong())
            ex.responseBody.use { it.write(upstream) }
        }
        server.createContext("/missing") { ex ->
            ex.sendResponseHeaders(404, -1)
            ex.close()
        }
        server.createContext("/gone") { ex ->
            ex.sendResponseHeaders(416, -1)
            ex.close()
        }
        server.start()
        base = "http://127.0.0.1:${server.address.port}"
    }

    @AfterTest
    fun stop() = server.stop(0)

    private val big = ByteArray(1000) { (it * 31 % 251).toByte() }
    private val bigSha = java.security.MessageDigest.getInstance("SHA-256").digest(big).joinToString("") { "%02x".format(it) }
    @Volatile private var failAt = -1
    private val pieceRequests = Collections.synchronizedList(mutableListOf<Int>())
    private val mirrorRequests = Collections.synchronizedList(mutableListOf<Int>())
    private fun bigItem() = LockedItem("big", "llm", listOf("desktop"), "B", "g", "$base/pieces", "127.0.0.1", "b.gguf", big.size.toLong(), bigSha, "r", "o")
    private fun splitKapi(dir: File, mirrors: List<String> = emptyList()) =
        DesktopKapi(
            dir, HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build(), chunk = 64, connections = 3, minParallel = 1,
            mirrors = { mirrors }, retryDelayMs = 1,
        ) { DownloadPolicy.Verdict.Allowed }

    @Test
    fun aBigFileComesInPiecesOverSeveralConnections() = runTest {
        val dir = Files.createTempDirectory("kapi").toFile()
        val out = splitKapi(dir).download(bigItem()) {}
        assertIs<DownloadOutcome.Done>(out)
        assertEquals(bigSha, out.sha256)
        assertContentEquals(big, File(out.path).readBytes())
        assertTrue(pieceRequests.size >= 16, "1 probe + 16 pieces, got ${pieceRequests.size}")
        assertTrue(dir.listFiles()!!.none { it.name.endsWith(".prefix") }, "no leftovers once complete")
    }

    @Test
    fun aFailingPieceIsRetriedAndFinishedPiecesAreKeptForNextTime() = runTest {
        val dir = Files.createTempDirectory("kapi").toFile()
        failAt = 320
        val first = splitKapi(dir).download(bigItem()) {}
        assertIs<DownloadOutcome.Failed>(first)
        assertEquals(1000L - 64, first.bytes) // every piece but the broken one is kept
        val part = File(dir, "$bigSha.part")
        assertContentEquals(big.copyOfRange(0, 320), part.readBytes().copyOfRange(0, 320))
        failAt = -1
        pieceRequests.clear()
        val second = splitKapi(dir).download(bigItem()) {}
        assertIs<DownloadOutcome.Done>(second)
        assertContentEquals(big, File(second.path).readBytes())
        assertEquals(listOf(320, 320), pieceRequests.toList()) // the probe, then only the missing piece
    }

    @Test
    fun piecesComeFromSeveralMirrorsAndABrokenMirrorIsLeftOut() = runTest {
        val dir = Files.createTempDirectory("kapi").toFile()
        val out = splitKapi(dir, listOf("$base/mirror", "$base/broken", "$base/missing")).download(bigItem()) {}
        assertIs<DownloadOutcome.Done>(out)
        assertContentEquals(big, File(out.path).readBytes())
        assertEquals(listOf(0), pieceRequests.toList()) // two mirrors answered: the main server only got the probe
        assertTrue(mirrorRequests.size >= 16, mirrorRequests.toString())
    }

    @Test
    fun aStoppedSplitDownloadNeverResumesPastAGap() = runTest {
        // Rick was closed: pieces past byte 100 were written with a gap; only 100 bytes are known complete.
        val dir = Files.createTempDirectory("kapi").toFile()
        File(dir, "$bigSha.part").writeBytes(big.copyOfRange(0, 100) + ByteArray(400))
        File(dir, "$bigSha.prefix").writeText("100")
        val out = splitKapi(dir).download(bigItem()) {}
        assertIs<DownloadOutcome.Done>(out)
        assertContentEquals(big, File(out.path).readBytes())
    }

    // ---- items that are a byte range of a bigger upstream file (D79) ----

    /** The upstream file: [big] sits at byte 300 between bytes Rick never wants. */
    private val upstream = ByteArray(300) { 7 } + big + ByteArray(200) { 9 }
    private val upstreamRanges = Collections.synchronizedList(mutableListOf<String>())
    private fun sliceItem(path: String = "/upstream") = bigItem().copy(id = "slice", url = base + path, fileName = "s.tensors", offset = 300)

    @Test
    fun aSlicedItemAsksOnlyForItsOwnBytes() = runTest {
        val out = kapi().download(sliceItem()) {}
        assertIs<DownloadOutcome.Done>(out)
        assertEquals(bigSha, out.sha256)
        assertContentEquals(big, File(out.path).readBytes())
        assertEquals(listOf("bytes=300-1299"), upstreamRanges.toList())
    }

    @Test
    fun aSlicedItemResumesInsideItsRange() = runTest {
        val dir = Files.createTempDirectory("kapi").toFile()
        val k = kapi(dir)
        val it = sliceItem()
        k.partialFile(it).apply { parentFile.mkdirs(); writeBytes(big.copyOfRange(0, 400)) }
        val out = k.download(it) {}
        assertIs<DownloadOutcome.Done>(out)
        assertContentEquals(big, File(out.path).readBytes())
        assertEquals(listOf("bytes=700-1299"), upstreamRanges.toList())
    }

    @Test
    fun aSlicedItemRefusesAServerSendingTheWholeFile() = runTest {
        val out = kapi().download(sliceItem("/whole")) {}
        assertIs<DownloadOutcome.Failed>(out)
        assertTrue(out.message.contains("parçasını"), out.message)
    }

    @Test
    fun aSlicedItemComesInPiecesFromInsideItsRange() = runTest {
        val out = splitKapi(Files.createTempDirectory("kapi").toFile()).download(sliceItem()) {}
        assertIs<DownloadOutcome.Done>(out)
        assertContentEquals(big, File(out.path).readBytes())
        assertTrue(upstreamRanges.size > 2, upstreamRanges.toString())
        for (r in upstreamRanges) {
            val (a, b) = Regex("bytes=(\\d+)-(\\d+)").find(r)!!.destructured
            assertTrue(a.toLong() >= 300 && b.toLong() <= 1299, "range $r leaves the item")
        }
    }

    private fun item(path: String, kind: String = "llm", name: String = "m.gguf") =
        LockedItem("x", kind, listOf("desktop"), "X", "g", base + path, "127.0.0.1", name, body.size.toLong(), sha, "r", "o")

    /** Local plain-HTTP test server: the URL policy is relaxed only here. */
    private fun kapi(dir: File = Files.createTempDirectory("kapi").toFile()) =
        DesktopKapi(dir, HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()) { DownloadPolicy.Verdict.Allowed }

    @Test
    fun productionPolicyRefusesBeforeAnyNetworkRequest() = runTest {
        val kapi = DesktopKapi(Files.createTempDirectory("kapi").toFile())
        fun locked(url: String, name: String, kind: String = "llm") = LockedItem("x", kind, listOf("desktop"), "X", "g", url, "h", name, 10, "a".repeat(64), "r", "o")
        assertIs<DownloadOutcome.Failed>(kapi.download(locked("https://evil.example/x.gguf", "x.gguf")) {})
        assertIs<DownloadOutcome.Failed>(kapi.download(locked("http://huggingface.co/x.gguf", "x.gguf")) {})
        assertIs<DownloadOutcome.Failed>(kapi.download(locked("https://huggingface.co/x.exe", "x.exe", "binary")) {})
        assertIs<DownloadPolicy.Verdict.Denied>(DesktopKapi.productionUrlCheck("https://huggingface.co\\@evil.example/x"))
        assertIs<DownloadPolicy.Verdict.Allowed>(DesktopKapi.productionUrlCheck("https://huggingface.co/a/b.gguf"))
    }

    @Test
    fun followsRedirectAndReportsTheHash() = runTest {
        val out = kapi().download(item("/redirect")) {}
        assertIs<DownloadOutcome.Done>(out)
        assertEquals(sha, out.sha256)
        assertEquals(body.size.toLong(), out.bytes)
        assertContentEquals(body, File(out.path).readBytes())
    }

    @Test
    fun resumesAPartialDownload() = runTest {
        val dir = Files.createTempDirectory("kapi").toFile()
        val k = kapi(dir)
        val it = item("/file")
        k.partialFile(it).apply { parentFile.mkdirs(); writeBytes(body.copyOfRange(0, 5)) }
        val out = k.download(it) {}
        assertIs<DownloadOutcome.Done>(out)
        assertEquals(listOf<String?>("bytes=5-"), ranges)
        assertContentEquals(body, File(out.path).readBytes())
    }

    @Test
    fun neverStartsOverWhenTheServerIgnoresRange() = runTest {
        // A user lost 16 GB this way: the partial file is kept, the next try continues from it.
        val dir = Files.createTempDirectory("kapi").toFile()
        val k = kapi(dir)
        val it = item("/norange")
        val partial = k.partialFile(it).apply { parentFile.mkdirs(); writeBytes("HELLO".toByteArray()) }
        val out = k.download(it) {}
        assertIs<DownloadOutcome.Failed>(out)
        assertEquals(DesktopKapi.RESUME_LATER, out.message)
        assertEquals(5L, out.bytes)
        assertContentEquals("HELLO".toByteArray(), partial.readBytes())
    }

    @Test
    fun refusesOversizedResponses() = runTest {
        val out = kapi().download(item("/big")) {}
        assertIs<DownloadOutcome.Failed>(out)
        assertTrue(out.message.contains("Boyut"), out.message)
    }

    @Test
    fun anInvalidRangeKeepsThePartialFile() = runTest {
        val dir = Files.createTempDirectory("kapi").toFile()
        val k = kapi(dir)
        val it = item("/gone")
        val partial = k.partialFile(it).apply { parentFile.mkdirs(); writeBytes("hel".toByteArray()) }
        assertIs<DownloadOutcome.Failed>(k.download(it) {})
        assertContentEquals("hel".toByteArray(), partial.readBytes())
    }

    @Test
    fun finishedPiecesSurviveWhenTheServerStopsServingPieces() = runTest {
        // Pieces 0 and 2 (of 64 bytes) are done, piece 1 is not; the server now ignores ranges.
        val dir = Files.createTempDirectory("kapi").toFile()
        val item = bigItem().copy(url = "$base/norange")
        val kept = big.copyOfRange(0, 64) + ByteArray(64) + big.copyOfRange(128, 192)
        File(dir, "$bigSha.part").writeBytes(kept)
        File(dir, "$bigSha.prefix").writeText("64|64|128")
        val out = splitKapi(dir).download(item) {}
        assertIs<DownloadOutcome.Failed>(out)
        assertEquals(128L, out.bytes)
        assertContentEquals(kept, File(dir, "$bigSha.part").readBytes())
        assertEquals("64|64|128", File(dir, "$bigSha.prefix").readText())
    }

    @Test
    fun twoDownloadsNeverWriteTheSameFile() = runTest {
        // An old rick-kapi still running after Rick was closed holds the file: the new one does not touch it.
        val dir = Files.createTempDirectory("kapi").toFile()
        val k = DesktopKapi(dir, HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build(), lockTries = 2) { DownloadPolicy.Verdict.Allowed }
        val one = item("/file")
        val partial = k.partialFile(one).apply { parentFile.mkdirs(); writeBytes(body.copyOfRange(0, 5)) }
        java.nio.channels.FileChannel.open(File(dir, one.sha256 + ".lock").toPath(), java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.WRITE).use { ch ->
            ch.lock().use {
                val out = k.download(one) {}
                assertIs<DownloadOutcome.Failed>(out)
                assertEquals(DesktopKapi.BUSY, out.message)
                assertTrue(ranges.isEmpty(), "no request while another writer holds the file")
            }
        }
        // Once the other writer is gone, it continues from byte 5.
        val out = k.download(one) {}
        assertIs<DownloadOutcome.Done>(out)
        assertEquals(listOf<String?>("bytes=5-"), ranges)
        assertContentEquals(body, File(out.path).readBytes())
        assertTrue(partial.exists())
    }

    // ---- pins checked against the real certificate authorities in the JDK trust store ----

    private fun root(cn: String): X509Certificate {
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(null as KeyStore?) }
        return tmf.trustManagers.filterIsInstance<X509TrustManager>().first().acceptedIssuers
            .firstOrNull { it.subjectX500Principal.name.contains("CN=$cn,") || it.subjectX500Principal.name.endsWith("CN=$cn") }
            ?: error("root $cn not in trust store")
    }

    @Test
    fun pinsMatchTheRealCertificateAuthorities() {
        assertTrue(PinningTrust.spki(root("Amazon Root CA 1")) in PinningTrust.pinsFor("huggingface.co"))
        assertTrue(PinningTrust.spki(root("Amazon Root CA 1")) in PinningTrust.pinsFor("us.aws.cdn.hf.co"))
        assertTrue(PinningTrust.spki(root("ISRG Root X1")) in PinningTrust.pinsFor("mirror.download.kiwix.org"))
        assertTrue(PinningTrust.spki(root("ISRG Root X1")) in PinningTrust.pinsFor("release-assets.githubusercontent.com"))
        assertTrue(PinningTrust.spki(root("USERTrust ECC Certification Authority")) in PinningTrust.pinsFor("github.com"))
        assertTrue(PinningTrust.spki(root("ISRG Root X2")) in PinningTrust.pinsFor("github.com"))
        assertTrue(PinningTrust.spki(root("Amazon Root CA 1")) !in PinningTrust.pinsFor("github.com"))
        assertTrue(PinningTrust.spki(root("ISRG Root X1")) !in PinningTrust.pinsFor("huggingface.co"))
        assertEquals(emptySet(), PinningTrust.pinsFor("evil.example"))
    }

    @Test
    fun sha256OfFile() {
        val f = Files.createTempFile("h", ".txt").toFile().apply { writeText("abc") }
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad" to 3L, DesktopKapi.sha256(f))
    }

    @Test
    fun webQueriesAreOnlyRicksWikipediaSearches() {
        val kapi = DesktopKapi(Files.createTempDirectory("kapi").toFile())
        // Refused before any connection: other hosts, other API actions, plain http.
        for (url in listOf(
            "https://evil.example/w/api.php?action=query",
            "https://tr.wikipedia.org/w/api.php?action=edit&title=X",
            io.github.ahmetdurmus1218.jarvis.core.assistant.OnlineWikipedia.searchUrl("kedi").replace("https", "http"),
        )) {
            assertIs<io.github.ahmetdurmus1218.jarvis.ui.WebFetch.Failed>(kapi.query(url), url)
        }
        assertEquals(
            setOf("tr.wikipedia.org"),
            setOf("tr.wikipedia.org").filter { PinningTrust.pinsFor(it).isNotEmpty() }.toSet(),
            "Wikipedia has pins",
        )
    }

    @Test
    fun kapiQueryOutputIsParsed() {
        val body = """{"query":{"pages":[]}}"""
        val ok = io.github.ahmetdurmus1218.jarvis.desktop.kapi.KapiProcessDownloader.parseQuery(
            listOf("Picked up JAVA_TOOL_OPTIONS", "TEXT tr.wikipedia.org " + java.util.Base64.getEncoder().encodeToString(body.toByteArray())),
        )
        assertEquals(io.github.ahmetdurmus1218.jarvis.ui.WebFetch.Ok(body, "tr.wikipedia.org", body.length.toLong()), ok)
        val fail = io.github.ahmetdurmus1218.jarvis.desktop.kapi.KapiProcessDownloader.parseQuery(listOf("FAIL 0 HTTP 503"))
        assertEquals(io.github.ahmetdurmus1218.jarvis.ui.WebFetch.Failed("HTTP 503"), fail)
        assertIs<io.github.ahmetdurmus1218.jarvis.ui.WebFetch.Failed>(io.github.ahmetdurmus1218.jarvis.desktop.kapi.KapiProcessDownloader.parseQuery(emptyList()))
    }

    /** The real tr.wikipedia.org through rick-kapi's pinning (skipped only without any network). */
    @Test
    fun liveWikipediaSearchThroughThePins() {
        val url = io.github.ahmetdurmus1218.jarvis.core.assistant.OnlineWikipedia.searchUrl("Atatürk")
        val kapi = DesktopKapi(Files.createTempDirectory("kapi").toFile())
        fun busy(f: io.github.ahmetdurmus1218.jarvis.ui.WebFetch) = f is io.github.ahmetdurmus1218.jarvis.ui.WebFetch.Ok && io.github.ahmetdurmus1218.jarvis.core.assistant.OnlineWikipedia.busy(f.body)
        var answer = kapi.query(url)
        // Wikipedia itself says so now and then; asked again after a pause it answers.
        for (i in 1..8) if (busy(answer)) { Thread.sleep(8_000); answer = kapi.query(url) }
        when (val r = answer) {
            is io.github.ahmetdurmus1218.jarvis.ui.WebFetch.Ok -> {
                val pages = io.github.ahmetdurmus1218.jarvis.core.assistant.OnlineWikipedia.parse(r.body)
                assertTrue(pages.any { "Atatürk" in it.title }, r.body.take(300))
                println("live Wikipedia (PC): ${r.bytes} bytes, ${pages.first().title}")
            }
            is io.github.ahmetdurmus1218.jarvis.ui.WebFetch.Failed -> {
                val offline = listOf("ConnectException", "UnknownHost", "timed out", "HttpTimeout", "Network is unreachable", "Tunnel failed").any { it in r.message }
                if (!offline) error("live Wikipedia search failed: ${r.message}")
                println("live Wikipedia test skipped: ${r.message}")
            }
        }
    }

    @Test
    fun liveNewsThroughThePins() {
        when (val r = DesktopKapi(Files.createTempDirectory("kapi").toFile()).query(io.github.ahmetdurmus1218.jarvis.core.assistant.OnlineNews.URL)) {
            is io.github.ahmetdurmus1218.jarvis.ui.WebFetch.Ok -> {
                val items = io.github.ahmetdurmus1218.jarvis.core.assistant.OnlineNews.parse(r.body)
                assertTrue(items.size >= 3, r.body.take(300))
                println("live news (PC): ${r.bytes} bytes, ${items.first().title}")
            }
            is io.github.ahmetdurmus1218.jarvis.ui.WebFetch.Failed -> {
                val offline = listOf("ConnectException", "UnknownHost", "timed out", "HttpTimeout", "Network is unreachable", "Tunnel failed").any { it in r.message }
                if (!offline) error("live news failed: ${r.message}")
                println("live news test skipped: ${r.message}")
            }
        }
        val refused = DesktopKapi(Files.createTempDirectory("kapi").toFile()).query("https://feeds.bbci.co.uk/news/rss.xml")
        assertTrue(refused is io.github.ahmetdurmus1218.jarvis.ui.WebFetch.Failed)
    }
}
