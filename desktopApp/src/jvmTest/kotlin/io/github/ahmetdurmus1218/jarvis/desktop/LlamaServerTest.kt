package io.github.ahmetdurmus1218.jarvis.desktop

import com.sun.net.httpserver.HttpServer
import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.GenerationConfig
import io.github.ahmetdurmus1218.jarvis.core.llm.Role
import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.ModelLock
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.desktop.llm.DesktopLlm
import io.github.ahmetdurmus1218.jarvis.desktop.llm.LlamaServerClient
import io.github.ahmetdurmus1218.jarvis.desktop.llm.LlamaServerEngine
import io.github.ahmetdurmus1218.jarvis.ui.ImportOutcome
import io.github.ahmetdurmus1218.jarvis.ui.ModelStorage
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class LlamaServerTest {

    @Test
    fun sseLinesYieldOnlyAnswerText() {
        assertEquals("Merhaba", LlamaServerClient.parseSseLine("""data: {"choices":[{"delta":{"content":"Merhaba"}}]}"""))
        assertEquals(" efendim", LlamaServerClient.parseSseLine("""data:{"choices":[{"index":0,"delta":{"content":" efendim"}}]}"""))
        // Thinking text, role-only deltas, the end marker, comments and junk produce nothing.
        assertNull(LlamaServerClient.parseSseLine("""data: {"choices":[{"delta":{"reasoning_content":"düşünüyorum"}}]}"""))
        assertNull(LlamaServerClient.parseSseLine("""data: {"choices":[{"delta":{"role":"assistant"}}]}"""))
        assertNull(LlamaServerClient.parseSseLine("""data: {"choices":[{"delta":{"content":null}}]}"""))
        assertNull(LlamaServerClient.parseSseLine("data: [DONE]"))
        assertNull(LlamaServerClient.parseSseLine(": keep-alive"))
        assertNull(LlamaServerClient.parseSseLine("data: {bozuk"))
        assertNull(LlamaServerClient.parseSseLine(""))
        // Read on the pinned build b12977 with return_progress: one after each 512 tokens it has read.
        val reading = """data: {"choices":[{"finish_reason":null,"index":0,"delta":{"role":"assistant","content":null}}],"object":"chat.completion.chunk","prompt_progress":{"total":1187,"cache":0,"processed":512,"time_ms":3980}}"""
        assertTrue(LlamaServerClient.isReading(reading))
        assertFalse(LlamaServerClient.isReading("""data: {"choices":[{"delta":{"content":"prompt_progress"}}]}"""))
    }

    @Test
    fun requestCarriesRolesLimitsAndThinkingSwitch() {
        val body = LlamaServerClient("http://127.0.0.1:1").requestBody(
            listOf(
                ChatMessage(Role.SYSTEM, "Sen Rick'sin."),
                ChatMessage(Role.USER, "Merhaba"),
                ChatMessage(Role.ASSISTANT, "Buyurun"),
                ChatMessage(Role.TOOL, "araç çıktısı"),
            ),
            GenerationConfig(maxTokens = 321, thinking = true),
        )
        val obj = Json.parseToJsonElement(body).jsonObject
        assertEquals(true, obj["stream"]!!.jsonPrimitive.boolean)
        assertEquals("321", obj["max_tokens"]!!.jsonPrimitive.content)
        assertEquals(listOf("system", "user", "assistant", "user"), obj["messages"]!!.jsonArray.map { it.jsonObject["role"]!!.jsonPrimitive.content })
        assertEquals(true, obj["chat_template_kwargs"]!!.jsonObject["enable_thinking"]!!.jsonPrimitive.boolean)
    }

    @Test
    fun imageQuestionsCarryThePictureAsADataUrl() {
        val body = LlamaServerClient("http://127.0.0.1:1").requestBodyWithImage(
            listOf(ChatMessage(Role.SYSTEM, "Sen Rick'sin."), ChatMessage(Role.USER, "Ekranda ne var?")),
            byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()),
            GenerationConfig(maxTokens = 600, thinking = true),
        )
        val obj = Json.parseToJsonElement(body).jsonObject
        val msgs = obj["messages"]!!.jsonArray
        assertEquals("Sen Rick'sin.", msgs[0].jsonObject["content"]!!.jsonPrimitive.content)
        val parts = msgs[1].jsonObject["content"]!!.jsonArray.map { it.jsonObject }
        assertEquals("text", parts[0]["type"]!!.jsonPrimitive.content)
        assertEquals("Ekranda ne var?", parts[0]["text"]!!.jsonPrimitive.content)
        assertEquals("image_url", parts[1]["type"]!!.jsonPrimitive.content)
        assertEquals("data:image/jpeg;base64,/9j/", parts[1]["image_url"]!!.jsonObject["url"]!!.jsonPrimitive.content)
        assertEquals(false, obj["chat_template_kwargs"]!!.jsonObject["enable_thinking"]!!.jsonPrimitive.boolean, "no thinking for pictures")
        assertEquals(true, obj["stream"]!!.jsonPrimitive.boolean)
    }

    @Test
    fun streamsFromAnOpenAiCompatibleServer() = runBlocking {
        var received = ""
        var keySent: String? = null
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/chat/completions") { ex ->
            received = ex.requestBody.readBytes().decodeToString()
            keySent = ex.requestHeaders.getFirst("Authorization")
            val sse = buildString {
                append("data: {\"choices\":[{\"delta\":{\"role\":\"assistant\"}}]}\n\n")
                append("data: {\"choices\":[{\"delta\":{\"content\":null}}],\"prompt_progress\":{\"total\":9,\"processed\":9}}\n\n")
                append("data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"hmm\"}}]}\n\n")
                append("data: {\"choices\":[{\"delta\":{\"content\":\"Merhaba \"}}]}\n\n")
                append("data: {\"choices\":[{\"delta\":{\"content\":\"efendim.\"}}]}\n\n")
                append("data: [DONE]\n\n")
                append("data: {\"choices\":[{\"delta\":{\"content\":\"SONRA\"}}]}\n\n")
            }.toByteArray()
            ex.responseHeaders.add("Content-Type", "text/event-stream")
            ex.sendResponseHeaders(200, sse.size.toLong())
            ex.responseBody.use { it.write(sse) }
        }
        server.createContext("/health") { ex ->
            ex.sendResponseHeaders(200, 2)
            ex.responseBody.use { it.write("ok".toByteArray()) }
        }
        server.start()
        try {
            val key = LlamaServerEngine.newKey()
            val client = LlamaServerClient("http://127.0.0.1:${server.address.port}", key)
            assertTrue(client.healthy())
            val parts = client.stream(listOf(ChatMessage(Role.USER, "Selam")), GenerationConfig()).toList()
            assertEquals(listOf("", "Merhaba ", "efendim."), parts, "an empty piece while it reads")
            assertTrue("Selam" in received)
            assertEquals("Bearer $key", keySent, "the server answers only this Rick (D150)")
        } finally {
            server.stop(0)
        }
    }

    /** Stop before the first word (D143): the server must see the connection close, or it reads on and the next question waits. */
    @Test
    fun anAbandonedQuestionLetsTheServerGo() = runBlocking {
        java.net.ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1")).use { server ->
            val closed = java.util.concurrent.CompletableFuture<Boolean>()
            val asked = java.util.concurrent.CountDownLatch(1)
            Thread {
                server.accept().use { s ->
                    val input = s.getInputStream()
                    val buffer = ByteArray(65_536)
                    input.read(buffer)
                    asked.countDown()
                    // No answer: the "server" is still reading a long prompt. The end of the stream is the closed connection.
                    closed.complete(runCatching { while (input.read(buffer) >= 0) Unit }.let { true })
                }
            }.apply { isDaemon = true }.start()
            val client = LlamaServerClient("http://127.0.0.1:${server.localPort}")
            val job = launch(Dispatchers.IO) { client.stream(listOf(ChatMessage(Role.USER, "uzun metin")), GenerationConfig()).collect { } }
            assertTrue(asked.await(10, java.util.concurrent.TimeUnit.SECONDS))
            job.cancel()
            assertTrue(closed.get(10, java.util.concurrent.TimeUnit.SECONDS))
        }
    }

    @Test
    fun serverErrorsBecomeReadableMessages() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/chat/completions") { ex ->
            val b = "model yok".toByteArray()
            ex.sendResponseHeaders(503, b.size.toLong())
            ex.responseBody.use { it.write(b) }
        }
        server.start()
        try {
            val e = assertFailsWith<IllegalStateException> {
                LlamaServerClient("http://127.0.0.1:${server.address.port}").stream(listOf(ChatMessage(Role.USER, "x")), GenerationConfig()).toList()
            }
            assertTrue("503" in e.message!! && "model yok" in e.message!!)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun nothingListeningIsNotHealthy() {
        val port = java.net.ServerSocket(0).use { it.localPort }
        assertFalse(LlamaServerClient("http://127.0.0.1:$port").healthy())
    }

    @Test
    fun zipSlipIsRefused() {
        val dir = Files.createTempDirectory("llama").toFile()
        try {
            val evil = File(dir, "evil.zip")
            ZipOutputStream(evil.outputStream()).use { z ->
                z.putNextEntry(ZipEntry("../disari.txt")); z.write(1); z.closeEntry()
            }
            assertFailsWith<IllegalArgumentException> { LlamaServerEngine.extractZip(evil, File(dir, "out")) }
            assertFalse(File(dir, "disari.txt").exists())

            val good = File(dir, "good.zip")
            ZipOutputStream(good.outputStream()).use { z ->
                z.putNextEntry(ZipEntry("build/bin/llama-server.exe")); z.write("x".toByteArray()); z.closeEntry()
            }
            LlamaServerEngine.extractZip(good, File(dir, "ok"))
            assertTrue(File(dir, "ok/build/bin/llama-server.exe").isFile)
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun item(id: String, kind: String, group: String, file: String) = LockedItem(
        id = id, kind = kind, platforms = listOf("desktop"), title = "$id (test)", group = group,
        url = "https://huggingface.co/x/$file", host = "huggingface.co", fileName = file, size = 1, sha256 = "0".repeat(64),
        revision = "r", origin = "o",
    )

    private class FakeStorage(val installed: MutableSet<String>) : ModelStorage {
        override fun isInstalled(item: LockedItem) = item.id in installed
        override fun pathOf(item: LockedItem) = "/models/" + item.fileName
        override fun commit(item: LockedItem, tempPath: String) {}
        override fun delete(item: LockedItem) {}
        override fun deleteTemp(tempPath: String) {}
        override fun importedUnverifiedFiles() = emptyList<String>()
        override fun keepUnverified(tempPath: String, fileName: String) {}
        override suspend fun pickAndImport(): ImportOutcome = ImportOutcome.Cancelled
    }

    @Test
    fun desktopModelChoice() {
        val registry = ModelRegistry(
            ModelLock(
                schemaVersion = 1,
                items = listOf(
                    item("llm-gemma4-e4b-gguf", "llm", "llm-desktop-gemma", "gemma.gguf"),
                    item(DesktopLlm.PREFERRED, "llm", "llm-desktop-qwen", "qwen.gguf"),
                    item("bin-llama-server-vulkan", "binary", "bin-llama", "llama.zip"),
                ),
            ),
        )
        val installed = mutableSetOf<String>()
        val llm = DesktopLlm(FakeStorage(installed), Files.createTempDirectory("bin").toFile())
        // No model, no server: stay on the mock engine.
        assertNull(llm.pick(registry, null))
        installed += "llm-gemma4-e4b-gguf"
        assertNull(llm.pick(registry, null), "a model without llama-server is not enough")
        installed += "bin-llama-server-vulkan"
        assertEquals("llm-gemma4-e4b-gguf", (llm.pick(registry, null) as LlamaServerEngine).model.id)
        installed += DesktopLlm.PREFERRED
        val qwen = llm.pick(registry, null) as LlamaServerEngine
        assertEquals(DesktopLlm.PREFERRED, qwen.model.id, "Qwen is the default")
        assertSame(qwen, llm.pick(registry, null), "the running engine is reused")
        assertEquals("llm-gemma4-e4b-gguf", (llm.pick(registry, "llm-gemma4-e4b-gguf") as LlamaServerEngine).model.id, "Settings choice wins")
        installed -= "llm-gemma4-e4b-gguf"
        assertNotNull(llm.pick(registry, "llm-gemma4-e4b-gguf"), "a deleted choice falls back to what is installed")
        llm.close()
    }

    @Test
    fun aReplacedBrainNeverStartsAnotherServer() {
        val registry = ModelRegistry(
            ModelLock(
                schemaVersion = 1,
                items = listOf(
                    item(DesktopLlm.PREFERRED, "llm", "llm-desktop-qwen", "qwen.gguf"),
                    item("llm-gemma4-e4b-gguf", "llm", "llm-desktop-gemma", "gemma.gguf"),
                    item("bin-llama-server-vulkan", "binary", "bin-llama", "llama.zip"),
                ),
            ),
        )
        val bin = Files.createTempDirectory("bin").toFile()
        val llm = DesktopLlm(FakeStorage(mutableSetOf("bin-llama-server-vulkan", DesktopLlm.PREFERRED, "llm-gemma4-e4b-gguf")), bin)
        val old = llm.pick(registry, null) as LlamaServerEngine
        assertNotSame(old, llm.pick(registry, "llm-gemma4-e4b-gguf"))
        // A late question or warm-up on the old brain must not start a second llama-server (D134).
        old.warmUp()
        val e = assertFailsWith<IllegalStateException> {
            kotlinx.coroutines.runBlocking { old.stream(listOf(ChatMessage(Role.USER, "merhaba")), GenerationConfig()).collect {} }
        }
        assertEquals(LlamaServerEngine.ENGINE_CLOSED, e.message)
        assertTrue(bin.walkTopDown().none { it.name.startsWith("llama-server") }, "nothing was unpacked or started")
        llm.close()
    }

    @Test
    fun aSplitModelNeedsEveryPart() {
        val registry = ModelRegistry(
            ModelLock(
                schemaVersion = 1,
                items = listOf(
                    item(DesktopLlm.PREFERRED, "llm", "llm-desktop-qwen", "qwen.gguf"),
                    item("llm-qwen4-35b-a3b", "llm", "llm-desktop-qwen4", "q4-00001-of-00002.gguf"),
                    item("llm-qwen4-35b-a3b-ngram", DesktopLlm.PART_KIND, "llm-desktop-qwen4", "q4-00002-of-00002.gguf"),
                    item("bin-llama-server-vulkan", "binary", "bin-llama", "llama.zip"),
                ),
            ),
        )
        val installed = mutableSetOf("bin-llama-server-vulkan", DesktopLlm.PREFERRED, "llm-qwen4-35b-a3b")
        val llm = DesktopLlm(FakeStorage(installed), Files.createTempDirectory("bin").toFile())
        assertEquals(DesktopLlm.PREFERRED, (llm.pick(registry, "llm-qwen4-35b-a3b") as LlamaServerEngine).model.id, "half a model is not offered")
        installed += "llm-qwen4-35b-a3b-ngram"
        assertEquals("llm-qwen4-35b-a3b", (llm.pick(registry, "llm-qwen4-35b-a3b") as LlamaServerEngine).model.id)
        installed.clear()
        installed += setOf("bin-llama-server-vulkan", "llm-qwen4-35b-a3b-ngram")
        assertNull(llm.pick(registry, null), "the table alone is not a model")
        assertEquals(listOf("bin-llama"), registry.withRuntime(registry.group("llm-desktop-qwen4"), io.github.ahmetdurmus1218.jarvis.core.models.Platform.DESKTOP).map { it.group }.filter { it == "bin-llama" })
        llm.close()
    }
    @Test
    fun theBigBrainsMeasureTheExpertCacheOnThisComputer() {
        val registry = ModelRegistry(
            ModelLock(
                schemaVersion = 1,
                items = listOf(
                    item("llm-gemma4-26b-a4b-qat", "llm", "llm-desktop-gemma26", "g26.gguf"),
                    item(DesktopLlm.PREFERRED, "llm", "llm-desktop-qwen", "qwen.gguf"),
                    item("bin-llama-server-vulkan", "binary", "bin-llama", "llama.zip"),
                ),
            ),
        )
        val bin = Files.createTempDirectory("bin").toFile()
        var speeds = io.github.ahmetdurmus1218.jarvis.core.llm.BrainSpeeds()
        fun answers(id: String, variant: String?, tps: Double, n: Int) = repeat(n) {
            speeds = speeds.with(io.github.ahmetdurmus1218.jarvis.core.llm.SpeedSample(id, variant, 300, tps, null), 1)
        }
        val llm = DesktopLlm(FakeStorage(mutableSetOf("bin-llama-server-vulkan", "llm-gemma4-26b-a4b-qat", DesktopLlm.PREFERRED)), bin)
        val id = "llm-gemma4-26b-a4b-qat"
        val big = llm.pick(registry, id, speeds = { speeds }) as LlamaServerEngine
        val (first, second) = io.github.ahmetdurmus1218.jarvis.core.llm.ExpertCacheChoice.TRIES
        assertNull(big.expertCache(), "today's way is measured first")
        answers(id, "yardimci", 5.0, 5)
        assertNull(big.expertCache(), "then without the speed-up")
        answers(id, null, 4.0, 5)
        assertEquals(LlamaServerEngine.Speedup.Ngram, big.speedup())
        assertEquals(first, big.expertCache())
        answers(id, first.variant, 6.5, 3)
        assertEquals(LlamaServerEngine.Speedup.Ngram, big.speedup(), "the cache's answers do not count for the speed-up")
        assertEquals(second, big.expertCache())
        answers(id, second.variant, 5.2, 3)
        assertEquals(first, big.expertCache(), "the faster one stays")
        // A brain or card that did not take it runs as before, for good.
        File(bin, "uzman-onbellegi-yok-$id.txt").writeText("start")
        assertNull(big.expertCache())
        // The 9B fits on the card whole and never tries it.
        answers(DesktopLlm.PREFERRED, "yardimci", 5.0, 5)
        answers(DesktopLlm.PREFERRED, null, 4.0, 5)
        assertNull((llm.pick(registry, DesktopLlm.PREFERRED, speeds = { speeds }) as LlamaServerEngine).expertCache())
        llm.close()
        bin.deleteRecursively()
    }

    @Test
    fun drafterAndMtpBrainsAreFoundAndMeasured() {
        val registry = ModelRegistry(
            ModelLock(
                schemaVersion = 1,
                items = listOf(
                    item("llm-gemma4-12b-qat", "llm", "llm-desktop-gemma12", "g12.gguf"),
                    item("draft-gemma4-12b-assistant", "llm-draft", "llm-draft-12", "d12.gguf"),
                    item("llm-qwen35-9b-mtp", "llm", "llm-desktop-qwen-mtp", "Qwen3.5-9B-MTP-Q4_K_M.gguf"),
                    item(DesktopLlm.PREFERRED, "llm", "llm-desktop-qwen", "qwen.gguf"),
                    item("bin-llama-server-vulkan", "binary", "bin-llama", "llama.zip"),
                ),
            ),
        )
        val installed = mutableSetOf("bin-llama-server-vulkan", "llm-gemma4-12b-qat", "llm-qwen35-9b-mtp", DesktopLlm.PREFERRED)
        val bin = Files.createTempDirectory("bin").toFile()
        var speeds = io.github.ahmetdurmus1218.jarvis.core.llm.BrainSpeeds()
        val llm = DesktopLlm(FakeStorage(installed), bin)
        // A drafter is a helper file, never a brain of its own.
        assertTrue(llm.installedBrains(registry).none { it.kind == "llm-draft" })
        // "Otomatik" picks what Rick chose; a user's pick still wins.
        assertEquals("llm-gemma4-12b-qat", (llm.pick(registry, null, autoId = "llm-gemma4-12b-qat") as LlamaServerEngine).model.id)
        assertEquals(DesktopLlm.PREFERRED, (llm.pick(registry, DesktopLlm.PREFERRED, autoId = "llm-gemma4-12b-qat") as LlamaServerEngine).model.id)
        // Without its drafter file the 12B tries n-gram reuse; with it, the drafter.
        val g = llm.pick(registry, null, speeds = { speeds }, autoId = "llm-gemma4-12b-qat") as LlamaServerEngine
        assertEquals(LlamaServerEngine.Speedup.Ngram, g.speedup())
        installed += "draft-gemma4-12b-assistant"
        val gd = llm.pick(registry, null, speeds = { speeds }, autoId = "llm-gemma4-12b-qat") as LlamaServerEngine
        assertNotSame(g, gd, "a new drafter file restarts the brain")
        assertEquals(LlamaServerEngine.Speedup.Drafter("/models/d12.gguf"), gd.speedup())
        // Measured slower with the drafter than without: it runs without.
        repeat(5) {
            speeds = speeds.with(io.github.ahmetdurmus1218.jarvis.core.llm.SpeedSample("llm-gemma4-12b-qat", "yardimci", 300, 8.0, null), 1)
            speeds = speeds.with(io.github.ahmetdurmus1218.jarvis.core.llm.SpeedSample("llm-gemma4-12b-qat", null, 300, 12.0, null), 1)
        }
        assertEquals(LlamaServerEngine.Speedup.None, gd.speedup())
        val q = llm.pick(registry, "llm-qwen35-9b-mtp", speeds = { speeds }) as LlamaServerEngine
        assertEquals(LlamaServerEngine.Speedup.Mtp, q.speedup())
        // A speed-up that once failed to start is not tried again on this PC.
        File(bin, "hizlandirma-yok-llm-qwen35-9b-mtp.txt").writeText("Mtp")
        assertEquals(LlamaServerEngine.Speedup.None, q.speedup())
        llm.close()
        bin.deleteRecursively()
    }
}

class LlamaServerArgsTest {
    /** D132: the user's log: every answer failed with ErrorOutOfDeviceMemory on an 8 GB card. */
    @Test
    fun leavesRoomOnTheCardAndSpotsAFullCard() {
        val args = LlamaServerEngine.serverArgs("x", "m.gguf", 1, null)
        kotlin.test.assertEquals(LlamaServerEngine.DEFAULT_MARGIN_MIB.toString(), args[args.indexOf("--fit-target") + 1])
        val roomy = LlamaServerEngine.serverArgs("x", "m.gguf", 1, null, marginMiB = LlamaServerEngine.ROOMY_MARGIN_MIB)
        kotlin.test.assertEquals("2560", roomy[roomy.indexOf("--fit-target") + 1])
        kotlin.test.assertTrue(LlamaServerEngine.ROOMY_MARGIN_MIB > LlamaServerEngine.DEFAULT_MARGIN_MIB)

        val streamed = """data: {"error":{"code":500,"message":"decode() failed: vk::Device::allocateMemory: ErrorOutOfDeviceMemory","type":"server_error"}}"""
        val msg = LlamaServerClient.sseError(streamed)
        kotlin.test.assertEquals("decode() failed: vk::Device::allocateMemory: ErrorOutOfDeviceMemory", msg)
        kotlin.test.assertNull(LlamaServerClient.sseError("""data: {"choices":[{"delta":{"content":"Merhaba"}}]}"""))
        kotlin.test.assertNull(LlamaServerClient.sseError("data: [DONE]"))
        kotlin.test.assertTrue(LlamaServerEngine.outOfCardMemory(IllegalStateException("llama-server: $msg")))
        kotlin.test.assertTrue(LlamaServerEngine.outOfCardMemory(IllegalStateException("llama-server HTTP 500: {\"error\":{\"message\":\"Compute error.\"}}")))
        kotlin.test.assertTrue(LlamaServerEngine.outOfCardMemory(RuntimeException("x", IllegalStateException("failed to allocate Vulkan0 buffer"))))
        kotlin.test.assertFalse(LlamaServerEngine.outOfCardMemory(IllegalStateException("llama-server HTTP 400: bad request")))
    }

    @Test
    fun letsLlamaCppFitTheCardAndKeepsPicturesOffIt() {
        val args = LlamaServerEngine.serverArgs("llama-server.exe", "m.gguf", 1234, "mmproj.gguf")
        kotlin.test.assertFalse("-ngl" in args, "an 8 GB card must not be forced to hold every layer")
        kotlin.test.assertTrue(args.containsAll(listOf("--host", "127.0.0.1", "--no-mmproj-offload", "--jinja")))
        kotlin.test.assertFalse("--no-mmproj-offload" in LlamaServerEngine.serverArgs("x", "m.gguf", 1, null))
    }

    @Test
    fun plannedWindowUsesAnEightBitCacheWithFlashAttention() {
        val q = LlamaServerEngine.serverArgs("x", "m.gguf", 1, null, LlamaServerEngine.Companion.Kv(36_864, quantized = true))
        kotlin.test.assertEquals("36864", q[q.indexOf("-c") + 1])
        kotlin.test.assertTrue(q.containsAll(listOf("-fa", "on", "-ctk", "q8_0", "-ctv", "q8_0")))
        // The fallback start: 16-bit cache, flash attention left to llama.cpp.
        val f = LlamaServerEngine.serverArgs("x", "m.gguf", 1, null, LlamaServerEngine.Companion.Kv(8192, quantized = false))
        kotlin.test.assertFalse("-ctk" in f || "-fa" in f)
    }

    @Test
    fun unreadableModelFallsBackToTheOldWindow() {
        kotlin.test.assertEquals(LlamaServerEngine.FALLBACK_CTX, LlamaServerEngine.plannedContext("/nonexistent/model.gguf", wide = false))
        val junk = java.io.File.createTempFile("junk", ".gguf").apply { writeText("not a gguf"); deleteOnExit() }
        kotlin.test.assertEquals(LlamaServerEngine.FALLBACK_CTX, LlamaServerEngine.plannedContext(junk.path, wide = true))
    }

    /** Real headers (first 16 MB of the pinned models), when JARVIS_GGUF_HEADS points at them: qwen35.head etc. */
    @Test
    fun realModelsGetLargerWindows() {
        val dir = System.getenv("JARVIS_GGUF_HEADS")?.let { java.io.File(it) }?.takeIf { it.isDirectory } ?: return
        val expect = mapOf("q35.head" to (36_864 to 131_072), "q4.head" to (61_440 to 131_072), "g4e4b.head" to (8192 to 131_072), "g412.head" to (16_384 to 131_072))
        for ((name, want) in expect) {
            val f = java.io.File(dir, name).takeIf { it.isFile } ?: continue
            val normal = LlamaServerEngine.plannedContext(f.path, wide = false)
            val wide = LlamaServerEngine.plannedContext(f.path, wide = true)
            println("$name: normal=$normal wide=$wide")
            kotlin.test.assertTrue(normal >= want.first, "$name normal $normal")
            kotlin.test.assertEquals(want.second, wide, name)
        }
    }
}

class DesktopModelPairsTest {
    private val registry = ModelRegistry.parse(File("../models.lock.json").readText())

    @Test
    fun everyDesktopModelHasItsLockedVisionPart() {
        val desktop = registry.forPlatform(io.github.ahmetdurmus1218.jarvis.core.models.Platform.DESKTOP)
        val ids = desktop.map { it.id }.toSet()
        val models = desktop.filter { it.kind == "llm" && it.fileName.endsWith(".gguf") }
        kotlin.test.assertTrue(models.size >= 3, "Qwen 3.5 9B, Gemma 4 E4B and Gemma 4 12B are offered")
        for (m in models) {
            val vision = DesktopLlm.VISION[m.id]
            kotlin.test.assertNotNull(vision, "${m.id} has a vision part")
            kotlin.test.assertTrue(vision in ids, "$vision is in models.lock.json")
        }
        kotlin.test.assertTrue(DesktopLlm.PREFERRED in ids)
    }

    @Test
    fun serverIsTheWindowsVulkanBuild() {
        val server = registry.forPlatform(io.github.ahmetdurmus1218.jarvis.core.models.Platform.DESKTOP)
            .single { it.kind == "binary" && it.group == "bin-llama" }
        kotlin.test.assertTrue(Regex("""^llama-b\d+-bin-win-vulkan-x64\.zip$""").matches(server.fileName), server.fileName)
        assertEquals(server.revision, server.fileName.removePrefix("llama-").substringBefore("-bin"))
    }

    @Test
    fun speedUpsAndTheSavedCopyGoOnTheCommandLine() {
        val plain = LlamaServerEngine.serverArgs("x", "m.gguf", 1, null)
        assertFalse("--spec-type" in plain)
        assertFalse("--slot-save-path" in plain)
        assertEquals("1024", plain[plain.indexOf("--cache-ram") + 1], "earlier conversations take at most 1 GiB of RAM")
        val ngram = LlamaServerEngine.serverArgs("x", "m.gguf", 1, null, speedup = LlamaServerEngine.Speedup.Ngram, slotDir = "/s")
        assertEquals("ngram-mod", ngram[ngram.indexOf("--spec-type") + 1])
        assertEquals("/s", ngram[ngram.indexOf("--slot-save-path") + 1])
        val mtp = LlamaServerEngine.serverArgs("x", "m.gguf", 1, null, speedup = LlamaServerEngine.Speedup.Mtp)
        assertEquals("draft-mtp", mtp[mtp.indexOf("--spec-type") + 1])
        assertFalse("-md" in mtp)
        val drafter = LlamaServerEngine.serverArgs("x", "m.gguf", 1, "p.gguf", speedup = LlamaServerEngine.Speedup.Drafter("d.gguf"))
        assertEquals("d.gguf", drafter[drafter.indexOf("-md") + 1])
        assertEquals("p.gguf", drafter[drafter.indexOf("--mmproj") + 1], "pictures still work with a drafter")
        assertFalse("--moe-cache-mib" in drafter)
        val cached = LlamaServerEngine.serverArgs("x", "m.gguf", 1, null, cache = io.github.ahmetdurmus1218.jarvis.core.llm.ExpertCache(2048, 50))
        assertEquals("2048", cached[cached.indexOf("--moe-cache-mib") + 1])
        assertEquals("0.50", cached[cached.indexOf("--moe-cache-cpu-share") + 1])
    }

    @Test
    fun thinkingIsCappedOnMediumAndFreeOnHigh() {
        val c = LlamaServerClient("http://127.0.0.1:1")
        val msgs = listOf(ChatMessage(Role.USER, "neden"))
        val mid = Json.parseToJsonElement(c.requestBody(msgs, GenerationConfig(thinking = true, thinkBudget = 1024))).jsonObject
        assertEquals("1024", mid["reasoning_budget_tokens"]?.jsonPrimitive?.content)
        val high = Json.parseToJsonElement(c.requestBody(msgs, GenerationConfig(thinking = true, thinkBudget = -1))).jsonObject
        assertNull(high["reasoning_budget_tokens"])
        val off = Json.parseToJsonElement(c.requestBody(msgs, GenerationConfig(thinking = false, thinkBudget = 1024))).jsonObject
        assertNull(off["reasoning_budget_tokens"])
    }

    @Test
    fun preReadingAndTheSavedCopyTalkToTheServer() {
        val seen = mutableListOf<Pair<String, String>>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            seen += (ex.requestURI.toString() to ex.requestBody.readBytes().decodeToString())
            val ok = "{}".toByteArray()
            ex.sendResponseHeaders(200, ok.size.toLong())
            ex.responseBody.use { it.write(ok) }
        }
        server.start()
        try {
            val c = LlamaServerClient("http://127.0.0.1:${server.address.port}")
            c.prime(listOf(ChatMessage(Role.SYSTEM, "talimat")), slot = 0)
            c.slot(0, "save", "a.bin")
            val prime = Json.parseToJsonElement(seen[0].second).jsonObject
            assertEquals("/v1/chat/completions", seen[0].first)
            assertEquals("1", prime["max_tokens"]?.jsonPrimitive?.content)
            assertEquals("0", prime["id_slot"]?.jsonPrimitive?.content)
            assertFalse(prime["chat_template_kwargs"]!!.jsonObject["enable_thinking"]!!.jsonPrimitive.boolean)
            assertEquals("/slots/0?action=save", seen[1].first)
            assertTrue("a.bin" in seen[1].second)
        } finally {
            server.stop(0)
        }
    }

}
