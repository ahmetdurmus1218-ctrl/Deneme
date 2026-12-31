package io.github.ahmetdurmus1218.jarvis.gate

import io.github.ahmetdurmus1218.jarvis.core.models.BundleFolder
import io.github.ahmetdurmus1218.jarvis.core.models.FileBundle
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.models.Platform
import io.github.ahmetdurmus1218.jarvis.core.models.PieceSet
import io.github.ahmetdurmus1218.jarvis.core.net.DownloadPolicy
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** A model of many files (D169), against scripted answers (no network). */
class GateBundleTest {
    private val base = "https://huggingface.co/someone/model/resolve/abc/phone"
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    /** Files like the real ones: small whole ones, a big one in pieces, and one with an empty middle. */
    private val contents: Map<String, ByteArray> = Random(7).let { r ->
        buildMap {
            repeat(40) { put("$it.plan", r.nextBytes(20 + it)) }
            put("big.bits", r.nextBytes(500_000))
            put("holes.bits", ByteArray(300_000).also { r.nextBytes(1000).copyInto(it, 0); r.nextBytes(70_000).copyInto(it, 200_000) })
        }
    }
    private val list = buildString {
        append("B $base\n")
        for ((name, b) in contents) {
            append("F $name ${b.size}\n")
            val parts = when (name) {
                "holes.bits" -> listOf(0 to 1000, 200_000 to 70_000)
                else -> (b.indices step 65_536).map { it to minOf(65_536, b.size - it) }
            }
            for ((at, n) in parts) append("$at $n ${sha(b.copyOfRange(at, at + n))}\n")
        }
    }
    private val bundle = FileBundle.parse(list)
    private val folder = File.createTempFile("bundle", "").apply { delete(); mkdirs(); deleteOnExit() }
    private val disk = BundleFolder(bundle, folder)

    private fun respond(req: Request, code: Int, bytes: ByteArray = ByteArray(0), headers: Map<String, String> = emptyMap()): Response =
        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(code).message("t")
            .apply { headers.forEach { (k, v) -> header(k, v) } }.body(bytes.toResponseBody(null)).build()

    private fun gate(handler: (Request) -> Response) = GateBundle(
        GateDownloader(client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).addInterceptor(Interceptor { handler(it.request()) }).build()),
        retryDelayMs = 1,
    )

    /** The hub sends every file on to its storage, which serves ranges. */
    private fun serve(req: Request, spoil: (String, Int) -> Boolean = { _, _ -> false }): Response {
        val name = req.url.pathSegments.last()
        if (req.url.host == "huggingface.co") return respond(req, 302, headers = mapOf("Location" to "https://cas-bridge.xethub.hf.co/x/$name?sig=1"))
        val (a, z) = Regex("bytes=(\\d+)-(\\d+)").matchEntire(req.header("Range")!!)!!.destructured
        val b = contents.getValue(name).copyOfRange(a.toInt(), z.toInt() + 1)
        if (spoil(name, a.toInt())) b[0] = (b[0] + 1).toByte()
        return respond(req, 206, b, mapOf("Content-Range" to "bytes $a-$z/${contents.getValue(name).size}"))
    }

    private fun out(f: FileBundle.File): FileOutputStream {
        val file = disk.prepare(f.index)
        return FileOutputStream(RandomAccessFile(file, "rw").fd)
    }

    private fun assertComplete() {
        for ((name, b) in contents) assertContentEquals(b, File(folder, name).readBytes(), name)
        assertEquals(emptySet(), disk.damaged())
        assertTrue(disk.looksWhole())
    }

    @Test
    fun fetchesEveryPieceOnceAndNothingBetweenThem() {
        val asked = java.util.Collections.synchronizedList(mutableListOf<String>())
        val opened = AtomicInteger()
        val done = PieceSet(bundle.pieces.size)
        val told = mutableListOf<Int>()
        var last = 0L
        val host = gate { r -> if (r.url.host != "huggingface.co") asked += r.url.pathSegments.last() + r.header("Range"); serve(r) }
            .download(bundle, done, AtomicBoolean(), { opened.incrementAndGet(); out(it) }, { told += it }, { last = it })
        assertEquals("cas-bridge.xethub.hf.co", host)
        assertEquals(bundle.pieces.size, asked.size)
        assertEquals(asked.size, asked.toSet().size)
        assertEquals(contents.size, opened.get(), "every file is asked for once")
        assertEquals(bundle.pieces.indices.toList(), told.sorted())
        assertEquals(bundle.bytes, last)
        assertTrue(done.full)
        assertComplete()
    }

    @Test
    fun aStoppedDownloadGoesOnFromItsPieces() {
        val cancel = AtomicBoolean()
        val done = PieceSet(bundle.pieces.size)
        val e = assertFailsWith<GateException> {
            gate { serve(it) }.download(bundle, done, cancel, ::out, { if (it >= 20) cancel.set(true) }, {})
        }
        assertEquals("İptal edildi", e.message)
        val had = bundle.bytesOf(done)
        assertTrue(had in 1 until bundle.bytes)
        assertEquals(had, e.bytes)
        // Rick's record goes through text, as it does on the phone.
        val again = assertNotNull(PieceSet.decode(done.encode(), bundle.pieces.size))
        val asked = AtomicInteger()
        gate { r -> if (r.url.host != "huggingface.co") asked.incrementAndGet(); serve(r) }.download(bundle, again, AtomicBoolean(), ::out, {}, {})
        assertEquals(bundle.pieces.count { !done[it.index] }, asked.get(), "a finished piece is never fetched again")
        assertComplete()
    }

    @Test
    fun aDamagedPieceIsFetchedAgainAndNeverCounted() {
        val spoiled = AtomicBoolean(true)
        val done = PieceSet(bundle.pieces.size)
        gate { r -> serve(r) { name, at -> name == "big.bits" && at == 65_536 && spoiled.getAndSet(false) } }.download(bundle, done, AtomicBoolean(), ::out, {}, {})
        assertFalse(spoiled.get())
        assertComplete()
        // Always wrong: it gives up, and says so.
        folder.listFiles()!!.forEach { it.delete() }
        val none = PieceSet(bundle.pieces.size)
        val e = assertFailsWith<GateException> {
            gate { r -> serve(r) { name, _ -> name == "3.plan" } }.download(bundle, none, AtomicBoolean(), ::out, {}, {})
        }
        assertTrue("3.plan" in e.message!!, e.message)
        assertFalse(none[bundle.pieces.first { it.file.name == "3.plan" }.index])
    }

    @Test
    fun anExpiredAddressIsAskedForAgain() {
        val expired = AtomicBoolean(true)
        val done = PieceSet(bundle.pieces.size)
        gate { r -> if (r.url.host != "huggingface.co" && r.header("Range") != "bytes=0-65535" && r.url.pathSegments.last() == "big.bits" && expired.getAndSet(false)) respond(r, 403) else serve(r) }
            .download(bundle, done, AtomicBoolean(), ::out, {}, {})
        assertComplete()
    }

    @Test
    fun aRedirectElsewhereIsRefused() {
        val e = assertFailsWith<GateException> {
            gate { r -> if (r.url.host == "huggingface.co") respond(r, 302, headers = mapOf("Location" to "https://evil.example/x")) else error("must never contact ${r.url}") }
                .download(bundle, PieceSet(bundle.pieces.size), AtomicBoolean(), ::out, {}, {})
        }
        assertTrue("İzin listesinde" in e.message!!, e.message)
    }

    @Test
    fun noConnectionKeepsWhatIsThere() {
        val calls = AtomicInteger()
        val done = PieceSet(bundle.pieces.size)
        val e = assertFailsWith<GateException> {
            gate { r -> if (calls.incrementAndGet() > 30) throw java.io.IOException("no route") else serve(r) }.download(bundle, done, AtomicBoolean(), ::out, {}, {})
        }
        assertTrue("sürer" in e.message!!, e.message)
        assertEquals(bundle.bytesOf(done), e.bytes)
        assertTrue(e.bytes > 0)
    }

    @Test
    fun theLockedModelIsAcceptedOnlyExactly() {
        val item = ModelRegistry.bundled.byId("llm-qwen4-35b-chip")!!
        val gate = GateDownloader()
        val req = GateRequest(item.id, item.url, item.sha256, item.size, item.fileName)
        assertEquals(item, gate.validate(req))
        assertFailsWith<GateException> { gate.validate(req.copy(sha256 = "0".repeat(64))) }
        val real = FileBundle.of(item)!!
        assertEquals(642, real.files.size)
        assertEquals(item.size, real.bytes)
        assertTrue(DownloadPolicy.check(item, Platform.ANDROID) is DownloadPolicy.Verdict.Allowed)
        assertTrue(real.files.all { it.url.startsWith("https://huggingface.co/") })
    }
}
