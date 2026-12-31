package io.github.ahmetdurmus1218.jarvis.desktop.llm

import io.github.ahmetdurmus1218.jarvis.core.llm.ExpertCache
import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.GenerationConfig
import io.github.ahmetdurmus1218.jarvis.core.llm.ContextPlan
import io.github.ahmetdurmus1218.jarvis.core.llm.LlmEngine
import io.github.ahmetdurmus1218.jarvis.core.llm.Role
import io.github.ahmetdurmus1218.jarvis.core.llm.VisionLlm
import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.channels.awaitClose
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
class LlamaServerClient(
    private val baseUrl: String,
    /** The word only this Rick and its server know (D150): no other program or web page on this PC gets an answer. */
    private val key: String? = null,
    private val http: HttpClient = HttpClient.newHttpClient(),
) {
    private fun HttpRequest.Builder.keyed(): HttpRequest.Builder = if (key == null) this else header("Authorization", "Bearer $key")


    fun requestBody(messages: List<ChatMessage>, config: GenerationConfig): String = buildJsonObject {
        put("stream", true)
        // Says how far it has read, so a slow computer reading a long page is not taken for a dead one (D143).
        put("return_progress", true)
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
        // "Orta" thinks at most this much, then answers (D136); "Yüksek" sends nothing (no limit).
        if (config.thinking && config.thinkBudget >= 0) put("reasoning_budget_tokens", config.thinkBudget)
    }.toString()

    /**
     * Has the server read [messages] now (D136, "ön okuma"), so the next question with the same start only reads
     * what is new: measured on the pinned build, the first word came after 0.23 s instead of 1.09 s. One token
     * is written and thrown away. [slot]: the slot to read into (for [slot] save), else the server's choice.
     */
    fun prime(messages: List<ChatMessage>, slot: Int? = null) {
        val body = buildJsonObject {
            put("stream", false)
            put("cache_prompt", true)
            put("max_tokens", 1)
            put("temperature", 0.0)
            slot?.let { put("id_slot", it) }
            put("messages", buildJsonArray {
                for (m in messages) add(buildJsonObject {
                    put("role", when (m.role) { Role.SYSTEM -> "system"; Role.ASSISTANT -> "assistant"; Role.USER, Role.TOOL -> "user" })
                    put("content", m.content)
                })
            })
            put("chat_template_kwargs", buildJsonObject { put("enable_thinking", false) })
        }.toString()
        post("/v1/chat/completions", body, Duration.ofMinutes(5))
    }

    /** Saves or restores what slot [slot] has read ([action]: "save" / "restore") as [file] in the server's slot folder. */
    fun slot(slot: Int, action: String, file: String) {
        post("/slots/$slot?action=$action", buildJsonObject { put("filename", file) }.toString(), Duration.ofMinutes(2))
    }

    private fun post(path: String, body: String, timeout: Duration) {
        val req = HttpRequest.newBuilder(URI.create("$baseUrl$path"))
            .header("Content-Type", "application/json")
            .keyed()
            .timeout(timeout)
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()
        val resp = http.send(req, HttpResponse.BodyHandlers.ofString())
        if (resp.statusCode() != 200) error("llama-server HTTP ${resp.statusCode()}: ${resp.body().take(200)}")
    }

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

    /**
     * One answer, piece by piece. When nobody waits for it any more (stop, or the first word took too long), the connection
     * is closed at once, also before the first word: the server then stops reading. Before D143 it read on for minutes, and
     * the next question waited behind it.
     */
    private fun streamBody(body: String): Flow<String> = callbackFlow {
        val req = HttpRequest.newBuilder(URI.create("$baseUrl/v1/chat/completions"))
            .header("Content-Type", "application/json")
            .keyed()
            .timeout(Duration.ofMinutes(10))
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()
        val pending = http.sendAsync(req, HttpResponse.BodyHandlers.ofLines())
        launch(Dispatchers.IO) {
            try {
                val resp = runInterruptible { pending.get() }
                resp.body().use { lines ->
                    if (resp.statusCode() != 200) error("llama-server HTTP ${resp.statusCode()}: ${lines.toList().joinToString(" ").take(300)}")
                    val each = lines.iterator()
                    while (runInterruptible { each.hasNext() }) {
                        val line = each.next()
                        if (line == "data: [DONE]") break
                        // A failure after the stream began (e.g. the card ran out of memory) comes as {"error": ...}.
                        sseError(line)?.let { error("llama-server: $it") }
                        if (isReading(line)) send("") else parseSseLine(line)?.let { if (it.isNotEmpty()) send(it) }
                    }
                }
                close()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: java.util.concurrent.ExecutionException) {
                close(e.cause ?: e)
            } catch (e: Throwable) {
                close(e)
            }
        }
        awaitClose { pending.cancel(true) }
    }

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

        /** The server is still reading the question; passed on as an empty piece, the sign of life [io.github.ahmetdurmus1218.jarvis.core.llm.AnswerClock] knows. */
        fun isReading(line: String): Boolean = line.startsWith("data:") && "\"prompt_progress\"" in line && parseSseLine(line).isNullOrEmpty()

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
    /** The brain's drafter file (Gemma 4 "assistant", D136), when installed: drafts words the brain only checks. */
    val drafterPath: String? = null,
    /** The brain file carries its own multi-token prediction heads (Qwen 3.5 9B MTP, D136). */
    val mtp: Boolean = false,
    /** The brain is made of experts and does not fit on the card whole: its expert cache is measured too (D170). */
    val experts: Boolean = false,
    /** The measured speeds, to drop the drafter where this card is not faster with it ([DraftChoice]). */
    private val speeds: () -> io.github.ahmetdurmus1218.jarvis.core.llm.BrainSpeeds? = { null },
    /** Unused this long, the brain leaves the card and memory (D136); the next question loads it again. */
    private val idleMs: Long = IDLE_MS,
) : LlmEngine, VisionLlm, AutoCloseable {
    override val id: String = model.title.substringBefore(" (") + " · llama.cpp"
    override val brainId: String get() = model.id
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

    private val safeId = model.id.replace(Regex("[^A-Za-z0-9._-]"), "_")

    /**
     * Set when this brain did not start with a speed-up (D136): it then starts without one from now on. The
     * speed-ups change no answer (the brain checks every drafted word), so leaving them out is always safe.
     */
    private val plainFile = File(binDir, "hizlandirma-yok-$safeId.txt")

    /** The speed-up the running server was started with. */
    @Volatile private var runningSpeedup: Speedup = Speedup.None

    /** Set when this brain did not start, or stopped, with the expert cache (D170): it then runs without one. */
    private val noCacheFile = File(binDir, "uzman-onbellegi-yok-$safeId.txt")

    /** The expert cache the running server was started with. */
    @Volatile private var runningCache: ExpertCache? = null

    override val speedVariant: String? get() = runningCache?.variant ?: if (runningSpeedup != Speedup.None) io.github.ahmetdurmus1218.jarvis.core.llm.DraftChoice.VARIANT else null

    /**
     * The speed-up to start with (D136): the brain's own MTP heads, else its drafter file, else n-gram reuse; but
     * only while it is not measured slower than running without it on this computer ([DraftChoice]).
     */
    internal fun speedup(): Speedup {
        if (plainFile.exists()) return Speedup.None
        val s = speeds()
        if (!io.github.ahmetdurmus1218.jarvis.core.llm.DraftChoice.use(s?.plain(model.id), s?.drafted(model.id))) return Speedup.None
        return when {
            mtp -> Speedup.Mtp
            drafterPath != null -> Speedup.Drafter(drafterPath)
            else -> Speedup.Ngram
        }
    }

    /** The expert cache to start with (D170), once the way it runs today is measured; null: none. */
    internal fun expertCache(): ExpertCache? {
        if (!experts || noCacheFile.exists()) return null
        val s = speeds() ?: return null
        // Without a speed-up to compare (it once failed to start), the plain speed is today's way.
        val plain = s.plain(model.id)
        val base = if (speedup() == Speedup.None) plain else s.drafted(model.id).takeIf { plain != null && plain.samples >= io.github.ahmetdurmus1218.jarvis.core.llm.DraftChoice.MIN_SAMPLES }
        return io.github.ahmetdurmus1218.jarvis.core.llm.ExpertCacheChoice.next(model.id, s, base)
    }

    /** Where llama-server keeps the "already read" copy of Rick's instructions (D136); only those, no chat. */
    private val slotDir = File(binDir, "on-okuma")

    /** Requests running now; an idle brain is let go only when this is 0. */
    private val busy = java.util.concurrent.atomic.AtomicInteger()
    @Volatile private var lastUse = System.currentTimeMillis()

    /** True once this server run has restored the saved copy (or tried to). */
    @Volatile private var restored = false

    /** How the running server was started (window and cache type), for the saved copy's name. */
    @Volatile private var startedKv: Kv? = null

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
        // One brain at a time (D136): the brain put aside must be fully gone from the card before this one loads.
        awaitOldServers()
        slotDir.mkdirs()
        // First the planned context with an 8-bit KV cache (needs flash attention); if this build or card
        // refuses that, the old setting: 16-bit cache, flash attention left to llama.cpp, a smaller window.
        // A speed-up that keeps the server from starting is left out on the next try, and from then on.
        val wanted = speedup()
        val cache = expertCache()
        val attempts = listOf(
            Triple(Kv(planned, quantized = true), wanted, cache),
            Triple(Kv(planned, quantized = true), wanted, null),
            Triple(Kv(planned, quantized = true), Speedup.None, null),
            Triple(Kv((planned / 2).coerceAtLeast(FALLBACK_CTX), quantized = false), Speedup.None, null),
        ).distinct()
        var lastError: Throwable? = null
        for ((i, attempt) in attempts.withIndex()) {
            val (kv, speed, expert) = attempt
            check(!closed) { ENGINE_CLOSED }
            val port = ServerSocket(0).use { it.localPort }
            // The last try also leaves more room on the card: a start that died may have run out of it.
            val margin = if (i < attempts.lastIndex || attempts.size == 1) marginMiB else maxOf(marginMiB, ROOMY_MARGIN_MIB)
            val args = serverArgs(exe.absolutePath, modelPath, port, mmprojPath, kv, margin, speed, slotDir.absolutePath, expert)
            val key = newKey()
            // In the environment, not on the command line: other programs can read a command line.
            val p = ProcessBuilder(args).apply { environment()["LLAMA_API_KEY"] = key }.directory(exe.parentFile).redirectErrorStream(true).redirectOutput(File(binDir, "llama-server.log")).start().let(io.github.ahmetdurmus1218.jarvis.desktop.proc.ChildProcesses::adopt)
            process = p
            val c = LlamaServerClient("http://127.0.0.1:$port", key)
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
                startedKv = kv
                runningSpeedup = speed
                runningCache = expert
                if (cache != null && expert == null) dropCache("start")
                if (wanted != Speedup.None && speed == Speedup.None) runCatching { plainFile.writeText("${wanted::class.simpleName}\n") }
                client = c
                restored = false
                lastUse = System.currentTimeMillis()
                restoreSaved(c, kv)
                return@withLock c
            }
            leaving += p
            p.descendants().forEach { it.destroy() }
            p.destroy()
            process = null
            awaitOldServers()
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

    override fun preparing(): String? =
        if (!closed && (client == null || process?.isAlive != true)) io.github.ahmetdurmus1218.jarvis.core.llm.LlmEngine.LOADING else null

    /** The saved copy's name: this brain, this window and cache type, these instructions. */
    private fun slotFile(kv: Kv, system: String): String =
        "$safeId-${kv.context}-${if (kv.quantized) "q8" else "f16"}-${sha(system).take(16)}.bin"

    /** The newest saved copy for this brain and window, read into slot 0 so Rick's instructions are not read again. */
    private fun restoreSaved(c: LlamaServerClient, kv: Kv) {
        val prefix = "$safeId-${kv.context}-${if (kv.quantized) "q8" else "f16"}-"
        val newest = slotDir.listFiles { f -> f.isFile && f.name.startsWith(prefix) && f.name.endsWith(".bin") }?.maxByOrNull { it.lastModified() } ?: return
        restored = runCatching { c.slot(0, "restore", newest.name) }.isSuccess
    }

    /**
     * Reads Rick's instructions and the chat so far now (D136), while the user is still typing or speaking. The
     * first time for these instructions, slot 0 reads them alone and keeps a copy on disk, so even after the brain
     * was let go or Rick restarted, the instructions are not read again (measured: first word 7 s → 0.08 s).
     */
    override fun prime(system: String, history: List<ChatMessage>, config: GenerationConfig) {
        if (closed) return
        val start = listOf(ChatMessage(Role.SYSTEM, system)) + history
        val job = warmScope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            runCatching {
                val c = ensureStarted()
                if (busy.get() > 0) return@runCatching
                val kv = startedKv ?: return@runCatching
                val file = File(slotDir, slotFile(kv, system))
                if (!file.isFile) {
                    runInterruptible { c.prime(listOf(ChatMessage(Role.SYSTEM, system), ChatMessage(Role.USER, ".")), slot = 0) }
                    runInterruptible { c.slot(0, "save", file.name) }
                    // Older copies of this brain and window (other instructions) are not needed any more.
                    slotDir.listFiles { f -> f.isFile && f != file && f.name.startsWith(file.name.substringBeforeLast('-') + "-") && f.name.endsWith(".bin") }
                        ?.forEach { it.delete() }
                }
                if (busy.get() > 0) return@runCatching
                runInterruptible { c.prime(start + ChatMessage(Role.USER, ".")) }
                lastUse = System.currentTimeMillis()
            }
        }
        ahead.begin(start, job)
    }

    private val ahead = io.github.ahmetdurmus1218.jarvis.core.llm.ReadingAhead()

    /** Lets the brain go now (D136: another brain was chosen, or it was not used for a while). */
    override fun release() {
        warmScope.launch { lock.withLock { if (busy.get() == 0) stopServer() } }
    }

    /** Unused for [idleMs], the brain leaves the card and the memory (D136); the next question loads it again. */
    private val idleWatch = warmScope.launch {
        while (!closed) {
            kotlinx.coroutines.delay(IDLE_CHECK_MS)
            if (process != null && busy.get() == 0 && System.currentTimeMillis() - lastUse > idleMs) {
                lock.withLock { if (busy.get() == 0 && System.currentTimeMillis() - lastUse > idleMs) stopServer() }
            }
        }
    }

    override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> = flow {
        ahead.before(io.github.ahmetdurmus1218.jarvis.core.llm.PromptLayout.relayout(messages))
        emitAll(withCardRoom { it.stream(messages, config) })
    }

    override fun canSee(): Boolean = mmprojPath != null

    override fun streamWithImage(messages: List<ChatMessage>, jpeg: ByteArray, config: GenerationConfig): Flow<String> =
        withCardRoom { it.streamWithImage(messages, jpeg, config) }

    /**
     * Runs one request; when the card runs out of memory before any text came, restarts the server with
     * more room left on the card and asks once more (D132). A second failure gets a plain Turkish message.
     */
    private fun withCardRoom(request: (LlamaServerClient) -> Flow<String>): Flow<String> = flow {
        busy.incrementAndGet()
        try {
            withCardRoomOnce(request)
        } finally {
            busy.decrementAndGet()
            lastUse = System.currentTimeMillis()
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun kotlinx.coroutines.flow.FlowCollector<String>.withCardRoomOnce(request: (LlamaServerClient) -> Flow<String>) {
        var sent = false
        try {
            request(ensureStarted()).collect { if (it.isNotEmpty()) sent = true; emit(it) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (!outOfCardMemory(e)) {
                // The process died (D143: the user would have read "java.io.IOException: closed"): it is started again, and
                // asked once more when nothing was said yet.
                if (closed || !died()) throw e
                if (runningCache != null) dropCache("stopped")
                if (sent) throw io.github.ahmetdurmus1218.jarvis.core.llm.BrainStopped(e)
                try {
                    request(ensureStarted()).collect { emit(it) }
                } catch (e2: kotlinx.coroutines.CancellationException) {
                    throw e2
                } catch (e2: Throwable) {
                    if (outOfCardMemory(e2)) throw IllegalStateException(CARD_FULL_MESSAGE, e2)
                    throw if (died()) io.github.ahmetdurmus1218.jarvis.core.llm.BrainStopped(e2) else e2
                }
                return
            }
            // With the expert cache, the cache goes first (D170): the way it ran before had room enough.
            val cached = runningCache != null
            if (cached) dropCache("card full")
            if (sent || (!cached && marginMiB >= ROOMY_MARGIN_MIB)) throw IllegalStateException(CARD_FULL_MESSAGE, e)
            lock.withLock {
                if (!cached) {
                    marginMiB = ROOMY_MARGIN_MIB
                    runCatching { marginFile.parentFile?.mkdirs(); marginFile.writeText(ROOMY_MARGIN_MIB.toString()) }
                }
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
    }

    /** The expert cache is left out from now on: this brain or card did not take it. */
    private fun dropCache(why: String) {
        runCatching { noCacheFile.parentFile?.mkdirs(); noCacheFile.writeText("$why\n") }
    }

    /** Whether the server's process is gone; its connection breaks a moment before the process ends. */
    private fun died(): Boolean = process?.waitFor(2, java.util.concurrent.TimeUnit.SECONDS) != false

    /** For good: this engine starts no server any more (see [closed]). */
    override fun close() {
        closed = true
        stopServer()
        idleWatch.cancel()
    }

    /**
     * Stops the running server; a later request starts it again (unless [close]d). The next server of any brain
     * waits until this one has really exited ([awaitOldServers]), so two brains never share the card (D136).
     */
    private fun stopServer() {
        process?.let { p ->
            leaving += p
            p.descendants().forEach { it.destroy() }
            p.destroy()
        }
        process = null
        client = null
    }

    private suspend fun kotlinx.coroutines.flow.FlowCollector<String>.emitAll(f: Flow<String>) = f.collect { emit(it) }

    /** How the server speeds up writing (D136). None of them changes an answer: the brain checks every drafted word. */
    sealed interface Speedup {
        data object None : Speedup
        /** Words already used are offered again (measured on a processor with small brains: 0.9x–1.2x). */
        data object Ngram : Speedup
        /** The brain's own multi-token heads, in the same file. */
        data object Mtp : Speedup
        /** A small drafter file made for this brain (Gemma 4 "assistant"). */
        data class Drafter(val path: String) : Speedup
    }

    companion object {
        /** Servers stopped but maybe not gone yet; the next start waits for them. */
        private val leaving: MutableSet<Process> = java.util.concurrent.ConcurrentHashMap.newKeySet()

        /** Waits until every stopped llama-server has exited (forcing it after [timeoutMs]), so its memory is free. */
        fun awaitOldServers(timeoutMs: Long = 20_000) {
            val deadline = System.currentTimeMillis() + timeoutMs
            for (p in leaving.toList()) {
                val left = deadline - System.currentTimeMillis()
                if (left <= 0 || !p.waitFor(left, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                    p.descendants().forEach { it.destroyForcibly() }
                    p.destroyForcibly()
                    p.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)
                }
                leaving.remove(p)
            }
        }

        /** A PC brain unused for 10 minutes leaves the memory (the user's wish, D136). */
        const val IDLE_MS = 10 * 60_000L
        private const val IDLE_CHECK_MS = 30_000L

        fun speedupArgs(s: Speedup): List<String> = when (s) {
            Speedup.None -> emptyList()
            Speedup.Ngram -> listOf("--spec-type", "ngram-mod")
            Speedup.Mtp -> listOf("--spec-type", "draft-mtp", "--spec-draft-n-max", "2")
            is Speedup.Drafter -> listOf("-md", s.path, "--spec-type", "draft-mtp", "--spec-draft-n-max", "2")
        }

        private fun sha(text: String): String =
            java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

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
            speedup: Speedup = Speedup.None, slotDir: String? = null, cache: ExpertCache? = null,
        ): List<String> = listOf(
            exe, "-m", modelPath,
            "--host", "127.0.0.1", "--port", port.toString(),
            "-c", kv.context.toString(), "--jinja",
            "--fit-target", marginMiB.toString(),
            // llama-server keeps copies of earlier conversations in system RAM, 8 GiB by default; in a 16 GB
            // test with Gemma 4 12B that grew the server past the memory limit twice (D141). Rick's own saved copy
            // of its instructions (--slot-save-path) is on disk and does not count.
            "--cache-ram", CACHE_RAM_MIB.toString(),
        ) + (if (kv.quantized) listOf("-fa", "on", "-ctk", "q8_0", "-ctv", "q8_0") else emptyList()) +
            (mmprojPath?.let { listOf("--mmproj", it, "--no-mmproj-offload") } ?: emptyList()) +
            speedupArgs(speedup) +
            // --fit counts the cache as part of what it leaves room for (tried with b12977, D170).
            (cache?.let { listOf("--moe-cache-mib", it.mib.toString(), "--moe-cache-cpu-share", "%.2f".format(java.util.Locale.ROOT, it.cpuShare / 100.0)) } ?: emptyList()) +
            (slotDir?.let { listOf("--slot-save-path", it) } ?: emptyList())

        /** One way to start the server: the context in tokens and whether the KV cache is 8-bit. */
        data class Kv(val context: Int, val quantized: Boolean)

        const val FALLBACK_CTX = 8192

        /** RAM llama-server may keep for earlier conversations (its default is 8,192 MiB; D141). */
        const val CACHE_RAM_MIB = 1024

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

        /** 256 random bits, new for every start of the server. */
        internal fun newKey(): String = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }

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
