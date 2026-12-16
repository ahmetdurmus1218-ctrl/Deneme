package io.github.ahmetdurmus1218.jarvis.desktop.llm

import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.GenerationConfig
import io.github.ahmetdurmus1218.jarvis.core.llm.ContextPlan
import io.github.ahmetdurmus1218.jarvis.core.llm.LlmEngine
import io.github.ahmetdurmus1218.jarvis.core.llm.Role
import io.github.ahmetdurmus1218.jarvis.core.llm.VisionLlm
import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.zip.ZipFile

/** Talks to llama-server's OpenAI-compatible endpoint on 127.0.0.1 (streaming, server-sent events). */
class LlamaServerClient(private val baseUrl: String, private val http: HttpClient = HttpClient.newHttpClient()) {

    fun requestBody(messages: List<ChatMessage>, config: GenerationConfig): String = buildJsonObject {
        put("stream", true)
        // Reuse the unchanged start of the prompt (instructions, tools) between questions.
        put("cache_prompt", true)
        put("max_tokens", config.maxTokens)
        put("temperature", config.temperature.toDouble())
        put("messages", buildJsonArray {
            // The changing part (time, memory) goes with the newest message, so cache_prompt can keep
            // the fixed instructions and the earlier turns instead of reading them all again (PromptLayout).
            for (m in io.github.ahmetdurmus1218.jarvis.core.llm.PromptLayout.relayout(messages)) {
                add(buildJsonObject {
                    put("role", when (m.role) {
                        Role.SYSTEM -> "system"
                        Role.ASSISTANT -> "assistant"
                        Role.USER, Role.TOOL -> "user"
                    })
                    put("content", m.content)
                })
            }
        })
        // Qwen 3.5 / Gemma 4 chat templates read this switch (llama-server runs with --jinja).
        put("chat_template_kwargs", buildJsonObject { put("enable_thinking", config.thinking) })
    }.toString()

    /** Like [requestBody], with [jpeg] attached to the last user message (OpenAI image_url, base64 data URL). */
    fun requestBodyWithImage(messages: List<ChatMessage>, jpeg: ByteArray, config: GenerationConfig): String {
        val base = kotlinx.serialization.json.Json.parseToJsonElement(requestBody(messages, config)).jsonObject
        val msgs = base["messages"]!!.jsonArray
        val lastUser = msgs.indexOfLast { it.jsonObject["role"]?.jsonPrimitive?.contentOrNull == "user" }
        val dataUrl = "data:image/jpeg;base64," + java.util.Base64.getEncoder().encodeToString(jpeg)
        val newMsgs = buildJsonArray {
            msgs.forEachIndexed { i, m ->
                if (i != lastUser) {
                    add(m)
                } else {
                    add(buildJsonObject {
                        put("role", "user")
                        put("content", buildJsonArray {
                            add(buildJsonObject { put("type", "text"); put("text", m.jsonObject["content"]!!) })
                            add(buildJsonObject { put("type", "image_url"); put("image_url", buildJsonObject { put("url", dataUrl) }) })
                        })
                    })
                }
            }
        }
        return JsonObject(base + ("messages" to newMsgs) + ("chat_template_kwargs" to buildJsonObject { put("enable_thinking", false) })).toString()
    }

    fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> = streamBody(requestBody(messages, config))

    fun streamWithImage(messages: List<ChatMessage>, jpeg: ByteArray, config: GenerationConfig): Flow<String> =
        streamBody(requestBodyWithImage(messages, jpeg, config))

    private fun streamBody(body: String): Flow<String> = flow {
        val req = HttpRequest.newBuilder(URI.create("$baseUrl/v1/chat/completions"))
            .header("Content-Type", "application/json")
            .timeout(Duration.ofMinutes(10))
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()
        val resp = http.send(req, HttpResponse.BodyHandlers.ofLines())
        if (resp.statusCode() != 200) {
            val body = resp.body().use { it.toList().joinToString(" ").take(300) }
            error("llama-server HTTP ${resp.statusCode()}: $body")
        }
        resp.body().use { lines ->
            for (line in lines.iterator()) {
                if (line == "data: [DONE]") break
                // A failure after the stream began (e.g. the card ran out of memory) comes as {"error": ...}.
                sseError(line)?.let { error("llama-server: $it") }
                parseSseLine(line)?.let { if (it.isNotEmpty()) emit(it) }
            }
        }
    }.flowOn(Dispatchers.IO)

    fun healthy(): Boolean = runCatching {
        val req = HttpRequest.newBuilder(URI.create("$baseUrl/health")).timeout(Duration.ofSeconds(2)).GET().build()
        http.send(req, HttpResponse.BodyHandlers.discarding()).statusCode() == 200
    }.getOrDefault(false)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** The message of an error event (`data: {"error": {...}}`), or null for any other line. */
        fun sseError(line: String): String? {
            if (!line.startsWith("data:")) return null
            val payload = line.removePrefix("data:").trim()
            if (!payload.startsWith("{")) return null
            val obj = runCatching { json.parseToJsonElement(payload).jsonObject }.getOrNull() ?: return null
            val err = obj["error"] ?: return null
            return ((err as? JsonObject)?.get("message") as? JsonPrimitive)?.contentOrNull ?: err.toString()
        }

        /** Answer text in one SSE line, or null. Reasoning ("thinking") text is never returned. */
        fun parseSseLine(line: String): String? {
            if (!line.startsWith("data:")) return null
            val payload = line.removePrefix("data:").trim()
            if (payload.isEmpty() || payload == "[DONE]") return null
            val obj = runCatching { json.parseToJsonElement(payload).jsonObject }.getOrNull() ?: return null
            val choice = (obj["choices"]?.jsonArray?.firstOrNull() as? JsonObject) ?: return null
            val delta = choice["delta"] as? JsonObject ?: return null
            return (delta["content"] as? JsonPrimitive)?.contentOrNull
        }
    }
}

/**
 * Owns the llama-server process: extracts the hash-verified llama.cpp zip once, starts the server on
 * 127.0.0.1 with the chosen GGUF model (all layers on the GPU through Vulkan) and stops it when the
 * app exits or the model changes.
 */
class LlamaServerEngine(
    val model: LockedItem,
    private val modelPath: String,
    private val serverZip: File,
    private val binDir: File,
    /** The model's vision projector (mmproj GGUF), when installed: enables "ekranda ne var / bu resim". */
    val mmprojPath: String? = null,
    /** Settings → "Uzun belgeler için geniş bağlam": a larger KV budget, at some speed on an 8 GB card. */
    val wideContext: Boolean = false,
) : LlmEngine, VisionLlm, AutoCloseable {
    override val id: String = model.title.substringBefore(" (") + " · llama.cpp"
    val serverZipName: String get() = serverZip.name
    private val lock = Mutex()
    @Volatile private var process: Process? = null
    @Volatile private var client: LlamaServerClient? = null

    /**
     * Set for good by [close] (the brain was changed or Rick quits). A request or warm-up still running on
     * this old engine must not start a second llama-server beside the new one (D134: the user found two).
     */
    @Volatile private var closed = false

    init {
        Runtime.getRuntime().addShutdownHook(Thread { close() })
    }

    /** The context planned from the model file (see [ContextPlan]); 8,192 when the header cannot be read. */
    private val planned: Int by lazy { plannedContext(modelPath, wideContext) }

    /** The context the running server was started with (smaller after a fallback start). */
    @Volatile private var started: Int? = null

    /**
     * Video memory llama.cpp's --fit leaves free on the card, in MiB (D132). llama.cpp's own 1,024 was too
     * little for Qwen4-35B-A3B on the user's 8 GB card: Windows and other programs took the rest and every
     * answer failed with ErrorOutOfDeviceMemory. After such a failure the server restarts with
     * [ROOMY_MARGIN_MIB], and that is remembered for this model.
     */
    private val marginFile = File(binDir, "kart-payi-" + model.id.replace(Regex("[^A-Za-z0-9._-]"), "_") + ".txt")
    @Volatile private var marginMiB: Int = runCatching { marginFile.readText().trim().toInt() }.getOrNull() ?: DEFAULT_MARGIN_MIB

    override fun contextTokens(): Int = started ?: planned

    private fun serverExecutable(): File {
        val target = unpackOnce(serverZip, binDir)
        return target.walkTopDown().firstOrNull { it.isFile && (it.name == "llama-server.exe" || it.name == "llama-server") }
            ?.also { it.setExecutable(true) }
            ?: error("llama-server bulunamadı (${serverZip.name})")
    }

    private suspend fun ensureStarted(): LlamaServerClient = lock.withLock {
        check(!closed) { ENGINE_CLOSED }
        val running = process
        client?.let { if (running != null && running.isAlive) return it }
        val exe = serverExecutable()
        // First the planned context with an 8-bit KV cache (needs flash attention); if this build or card
        // refuses that, the old setting: 16-bit cache, flash attention left to llama.cpp, a smaller window.
        val attempts = listOf(Kv(planned, quantized = true), Kv((planned / 2).coerceAtLeast(FALLBACK_CTX), quantized = false))
        var lastError: Throwable? = null
        for ((i, kv) in attempts.withIndex()) {
            check(!closed) { ENGINE_CLOSED }
            val port = ServerSocket(0).use { it.localPort }
            // The second try also leaves more room on the card: a start that died may have run out of it.
            val margin = if (i == 0) marginMiB else maxOf(marginMiB, ROOMY_MARGIN_MIB)
            val p = ProcessBuilder(serverArgs(exe.absolutePath, modelPath, port, mmprojPath, kv, margin)).directory(exe.parentFile).redirectErrorStream(true).redirectOutput(File(binDir, "llama-server.log")).start().let(io.github.ahmetdurmus1218.jarvis.desktop.proc.ChildProcesses::adopt)
            process = p
            val c = LlamaServerClient("http://127.0.0.1:$port")
            val ok = runCatching { waitHealthy(p, c) }.onFailure { lastError = it }.isSuccess
            if (closed) {
                // Closed while it was loading: this server belongs to nobody, so it goes now.
                p.descendants().forEach { it.destroy() }
                p.destroy()
                process = null
                error(ENGINE_CLOSED)
            }
            if (ok) {
                started = kv.context
                client = c
                return@withLock c
            }
            p.descendants().forEach { it.destroy() }
            p.destroy()
            process = null
        }
        throw lastError ?: IllegalStateException("llama-server başlamadı")
    }

    private suspend fun waitHealthy(p: Process, c: LlamaServerClient) {
        val deadline = System.currentTimeMillis() + 180_000
        while (!c.healthy()) {
            if (!p.isAlive) error("llama-server kapandı (ayrıntı: ${File(binDir, "llama-server.log").absolutePath})")
            if (System.currentTimeMillis() > deadline) error("llama-server 3 dakikada hazır olmadı")
            kotlinx.coroutines.delay(500)
        }
    }

    private val warmScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)

    /** Starts llama-server when the app opens, so the first question does not wait for the model to load. */
    override fun warmUp() {
        if (client == null && !closed) warmScope.launch { runCatching { ensureStarted() } }
    }

    override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> =
        withCardRoom { it.stream(messages, config) }

    override fun canSee(): Boolean = mmprojPath != null

    override fun streamWithImage(messages: List<ChatMessage>, jpeg: ByteArray, config: GenerationConfig): Flow<String> =
        withCardRoom { it.streamWithImage(messages, jpeg, config) }

    /**
     * Runs one request; when the card runs out of memory before any text came, restarts the server with
     * more room left on the card and asks once more (D132). A second failure gets a plain Turkish message.
     */
    private fun withCardRoom(request: (LlamaServerClient) -> Flow<String>): Flow<String> = flow {
        var sent = false
        try {
            request(ensureStarted()).collect { sent = true; emit(it) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (!outOfCardMemory(e)) throw e
            if (sent || marginMiB >= ROOMY_MARGIN_MIB) throw IllegalStateException(CARD_FULL_MESSAGE, e)
            lock.withLock {
                marginMiB = ROOMY_MARGIN_MIB
                runCatching { marginFile.parentFile?.mkdirs(); marginFile.writeText(ROOMY_MARGIN_MIB.toString()) }
                stopServer()
            }
            try {
                request(ensureStarted()).collect { emit(it) }
            } catch (e2: kotlinx.coroutines.CancellationException) {
                throw e2
            } catch (e2: Throwable) {
                if (outOfCardMemory(e2)) throw IllegalStateException(CARD_FULL_MESSAGE, e2) else throw e2
            }
        }
    }.flowOn(Dispatchers.IO)

    /** For good: this engine starts no server any more (see [closed]). */
    override fun close() {
        closed = true
        stopServer()
    }

    /** Stops the running server; a later request starts it again (unless [close]d). */
    private fun stopServer() {
        process?.let { p ->
            p.descendants().forEach { it.destroy() }
            p.destroy()
        }
        process = null
        client = null
    }

    private suspend fun kotlinx.coroutines.flow.FlowCollector<String>.emitAll(f: Flow<String>) = f.collect { emit(it) }

    companion object {
        /**
         * llama-server's command line. No "-ngl": the pinned build (b12977, also b12063 before it) fits the layers into the free
         * video memory itself (--fit is on by default), while "-ngl 99" forced every layer onto an 8 GB card
         * that the 9B model, the picture part and Windows share; the overflow went to shared system memory
         * and answers took tens of seconds. The picture part (mmproj) stays on the CPU: it is used rarely
         * and would take ~0.9 GB of the card from every ordinary answer.
         */
        fun serverArgs(
            exe: String, modelPath: String, port: Int, mmprojPath: String?,
            kv: Kv = Kv(FALLBACK_CTX, quantized = false), marginMiB: Int = DEFAULT_MARGIN_MIB,
        ): List<String> = listOf(
            exe, "-m", modelPath,
            "--host", "127.0.0.1", "--port", port.toString(),
            "-c", kv.context.toString(), "--jinja",
            "--fit-target", marginMiB.toString(),
        ) + (if (kv.quantized) listOf("-fa", "on", "-ctk", "q8_0", "-ctv", "q8_0") else emptyList()) +
            (mmprojPath?.let { listOf("--mmproj", it, "--no-mmproj-offload") } ?: emptyList())

        /** One way to start the server: the context in tokens and whether the KV cache is 8-bit. */
        data class Kv(val context: Int, val quantized: Boolean)

        const val FALLBACK_CTX = 8192

        const val ENGINE_CLOSED = "Beyin değiştirildi ya da Rick kapanıyor; bu eski beyin yeniden başlatılmaz."

        /** llama.cpp's own --fit-target (b12977: 1,024 MiB per device). */
        const val DEFAULT_MARGIN_MIB = 1024
        /** After the card ran out of memory once (D132): Windows, the browser and others keep using it. */
        const val ROOMY_MARGIN_MIB = 2560

        const val CARD_FULL_MESSAGE = "Ekran kartının belleği yetmedi. Ayarlar → Model'den daha küçük bir beyin seçin " +
            "ya da açık programları (tarayıcı, oyun) kapatıp tekrar deneyin."

        /** Vulkan / llama.cpp's words for "the card is full" (see the user's llama-server.log, D132). */
        fun outOfCardMemory(e: Throwable): Boolean {
            val text = generateSequence(e) { it.cause }.mapNotNull { it.message }.joinToString(" ")
            return listOf("OutOfDeviceMemory", "failed to allocate", "Compute error", "out of memory")
                .any { text.contains(it, ignoreCase = true) }
        }

        /**
         * KV budget on the PC. Normal: about 0.6 GB beside the model on the 8 GB card (Qwen 3.5 9B: ~36k tokens,
         * ~18k Turkish words, four times the old 8,192). Wide: 3 GB, up to 128k tokens; llama.cpp then moves some
         * layers off the card, so ordinary answers get slower. Longer texts are read in windows (belge_oku).
         */
        const val NORMAL_KV_BYTES = 640L shl 20
        const val WIDE_KV_BYTES = 3L shl 30
        const val WIDE_CAP = 131_072

        fun plannedContext(modelPath: String, wide: Boolean): Int {
            val head = runCatching {
                java.io.RandomAccessFile(modelPath, "r").use { f ->
                    val n = minOf(f.length(), HEADER_BYTES.toLong()).toInt()
                    ByteArray(n).also { f.readFully(it) }
                }
            }.getOrNull() ?: return FALLBACK_CTX
            val shape = ContextPlan.shape(head) ?: return FALLBACK_CTX
            return ContextPlan.choose(
                shape,
                if (wide) WIDE_KV_BYTES else NORMAL_KV_BYTES,
                ContextPlan.KvType.Q8_0,
                floor = FALLBACK_CTX,
                cap = WIDE_CAP,
            )
        }

        /** The metadata of every pinned model sits in its first 16 MB (Qwen's tokenizer is the longest part). */
        private const val HEADER_BYTES = 16 shl 20

        /** Unpacks a verified program zip into binDir/<zip name> once; returns that folder. */
        fun unpackOnce(zip: File, binDir: File): File {
            val target = File(binDir, zip.nameWithoutExtension).apply { mkdirs() }
            val marker = File(target, ".extracted")
            if (!marker.isFile || marker.readText() != zip.name) {
                extractZip(zip, target)
                marker.writeText(zip.name)
            }
            return target
        }

        /** Extracts [zip] into [target]; entries that would land outside [target] ("zip slip") are refused. */
        fun extractZip(zip: File, target: File) {
            val root = target.canonicalPath + File.separator
            ZipFile(zip).use { z ->
                for (entry in z.entries()) {
                    val out = File(target, entry.name).canonicalFile
                    require(out.path.startsWith(root)) { "Geçersiz zip girdisi: ${entry.name}" }
                    if (entry.isDirectory) {
                        out.mkdirs()
                    } else {
                        out.parentFile.mkdirs()
                        z.getInputStream(entry).use { input -> out.outputStream().use { input.copyTo(it) } }
                    }
                }
            }
        }
    }
}
