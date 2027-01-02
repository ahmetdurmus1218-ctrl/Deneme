package io.github.ahmetdurmus1218.jarvis.android

import android.app.ActivityManager
import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.SpeculativeDecodingConfig
import com.google.ai.edge.litertlm.SpeculativeDecodingMode
import com.google.ai.edge.litertlm.ThinkingConfig
import com.google.ai.edge.litertlm.Conversation
import io.github.ahmetdurmus1218.jarvis.core.llm.ChipBrain
import io.github.ahmetdurmus1218.jarvis.core.llm.ChipWithHelper
import io.github.ahmetdurmus1218.jarvis.core.llm.ExpertBrain
import io.github.ahmetdurmus1218.jarvis.core.llm.HandPicked
import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.ConversationTracker
import io.github.ahmetdurmus1218.jarvis.core.llm.PromptLayout
import io.github.ahmetdurmus1218.jarvis.core.llm.DeltaTracker
import io.github.ahmetdurmus1218.jarvis.core.llm.GenerationConfig
import io.github.ahmetdurmus1218.jarvis.core.llm.LlmEngine
import io.github.ahmetdurmus1218.jarvis.core.llm.PhoneMemory
import io.github.ahmetdurmus1218.jarvis.core.llm.Role
import io.github.ahmetdurmus1218.jarvis.core.llm.VisionLlm
import io.github.ahmetdurmus1218.jarvis.core.models.FileBundle
import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.models.Platform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Gemma 4 through Google's LiteRT-LM, fully on device. Tries the GPU backend first and falls back
 * to the CPU. Loading takes a few seconds; it starts when the app opens ([warmUp]).
 */
class LiteRtLmEngine(
    private val context: Context,
    val item: LockedItem,
    private val modelPath: String,
    private val onLoadFailed: (LockedItem, Throwable) -> Unit,
    /** The window asked of LiteRT-LM (Gemma 4 E-models take up to 32k); null = the model file's default. */
    private val maxNumTokens: Int? = null,
    /** Called around every load, so a phone that kills Rick for lack of memory mid-load is remembered. */
    private val loadGuard: LoadGuard = LoadGuard.None,
    private val previousClose: kotlinx.coroutines.Job? = null,
) : LlmEngine, VisionLlm {
    interface LoadGuard {
        fun starting(item: LockedItem)
        fun finished(item: LockedItem)

        /** Multi-token prediction (D120) has not failed or taken Rick down with this model on this phone. */
        fun speedUpAllowed(item: LockedItem): Boolean = true

        /** Written down before the first sped-up answer, since a native failure would end the process. */
        fun speedUpStarting(item: LockedItem) {}

        /** The first sped-up answer ended: [ok] false switches it off for this model on this phone. */
        fun speedUpFinished(item: LockedItem, ok: Boolean) {}

        /** The model is in memory now ([inMemory] true) or was given back (D128). */
        fun resident(item: LockedItem, inMemory: Boolean) {}

        /** A conversation with multi-token prediction is open ([on] true) or was closed (D140). */
        fun speedingLive(item: LockedItem, on: Boolean) {}

        /** Memory is short: [item]'s sped-up conversation is not kept for the next question (D140, D142). */
        fun dropSpeedUp(item: LockedItem): Boolean = false

        object None : LoadGuard {
            override fun starting(item: LockedItem) {}
            override fun finished(item: LockedItem) {}
        }
    }

    @Volatile private var engine: Engine? = null
    @Volatile private var backendName: String = ""

    /** Why the GPU did not load, when the engine ended up on the CPU (Hız Geçmişi shows it). */
    @Volatile private var gpuFailure: String? = null
    private val lock = Mutex()

    /** The loaded engine runs on the GPU, where Google shows Gemma 4's multi-token prediction working. */
    @Volatile private var onGpu = false

    /** Multi-token prediction (D120): proven to work in this run, or switched off after a failure. */
    @Volatile private var mtpProven = false
    @Volatile private var mtpBroken = false

    /**
     * Gemma 4's drafter guesses several words at once and the model checks them (up to 3 times faster,
     * the same answer). Only Gemma 4 files carry the drafter; on any failure Rick answers the normal way.
     */
    private fun mtpWanted(): Boolean =
        onGpu && !mtpBroken && item.id.startsWith("llm-gemma4") && loadGuard.speedUpAllowed(item)

    override val id: String
        get() = item.title.substringBefore(" (") + if (backendName.isNotEmpty()) " · $backendName" else ""

    override val brainId: String get() = item.id
    @Volatile override var stats: io.github.ahmetdurmus1218.jarvis.core.llm.InferenceStats? = null
        private set

    override val backend: String? get() = when {
        engine == null -> null
        onGpu -> "GPU"
        else -> "CPU"
    }

    override val fallbackReason: String? get() = if (engine != null && !onGpu) gpuFailure else null

    /** Put aside (D136): the memory is freed at once if no answer is being made. */
    override fun release() { releaseIfIdle(0) }

    /** Whether the loaded engine has Gemma's vision part (null until the first load). */
    @Volatile private var visionLoaded: Boolean? = null

    /** True when the loaded engine also has Gemma's audio part (D81). */
    @Volatile private var audioLoaded = false

    /** The audio part could not be loaded on this phone (or the model has none). */
    @Volatile private var audioNotPossible = false

    private val warmScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)

    /** Loads the model right after start, so the first question is not kept waiting for it. */
    override fun warmUp() {
        if (engine == null) warmScope.launch { runCatching { ensureLoaded() } }
    }

    /** When a question last needed the model (uptime ms); see [releaseIfIdle]. */
    @Volatile private var lastUsed = 0L

    private fun checkSelected() {
        if (closed) throw kotlinx.coroutines.CancellationException("Model değiştirildi")
    }

    private suspend fun ensureLoaded(): Engine {
        previousClose?.join()
        checkSelected()
        lastUsed = android.os.SystemClock.uptimeMillis()
        return loadLocked()
    }

    private suspend fun loadLocked(): Engine = lock.withLock {
        checkSelected()
        engine?.let { return it }
        // Text only, the GPU first (D128): the vision part took several hundred MB on every phone for every chat
        // and a 16 GB phone ran out of memory. It is loaded only when a picture is asked about (see ensureVision).
        val attempts = listOf(false to Backend.GPU(), false to Backend.CPU())
        loading = true
        try {
            load(attempts)?.let { return it }
            // A larger window may not fit this phone's memory: the same order again with the model's default window.
            if (maxNumTokens != null) load(attempts, window = null)?.let { return it }
        } finally {
            loading = false
        }
        checkSelected()
        val error = lastError ?: IllegalStateException("bilinmeyen hata")
        onLoadFailed(item, error)
        throw IllegalStateException("${item.title} yüklenemedi (bellek yetersiz olabilir). Bir sonraki soruda daha küçük model denenecek.", error)
    }

    @Volatile private var lastError: Throwable? = null

    /** The window of the loaded engine; null = the model's default (LiteRT-LM uses a few thousand tokens). */
    @Volatile private var loadedWindow: Int? = null

    override fun contextTokens(): Int = loadedWindow ?: DEFAULT_WINDOW

    private fun load(attempts: List<Pair<Boolean, Backend>>, window: Int? = maxNumTokens, audio: Boolean = false): Engine? {
        checkSelected()
        loadGuard.starting(item)
        try {
            return loadAny(attempts, window, audio)
        } finally {
            loadGuard.finished(item)
        }
    }

    private fun loadAny(attempts: List<Pair<Boolean, Backend>>, window: Int?, audio: Boolean): Engine? {
        for ((withVision, backend) in attempts) {
            checkSelected()
            var e: Engine? = null
            try {
                e = Engine(
                    EngineConfig(
                        modelPath = modelPath,
                        backend = backend,
                        visionBackend = if (withVision) backend else null,
                        // Gemma's audio encoder runs on the CPU; loaded only for a sound question.
                        audioBackend = if (withVision && audio) Backend.CPU() else null,
                        maxNumTokens = window,
                        maxNumImages = if (withVision) 1 else null,
                        cacheDir = context.cacheDir.path,
                    ),
                )
                e.initialize()
                // Closed (another model was picked) while this one loaded: never keep it, or two models sit in memory (D128).
                checkSelected()
                engine = e
                loadGuard.resident(item, true)
                loadedWindow = window
                backendName = backend.name
                onGpu = backend is Backend.GPU
                if (onGpu) gpuFailure = null
                visionLoaded = withVision
                audioLoaded = withVision && audio
                return e
            } catch (t: Throwable) {
                // Free whatever a half-initialised engine holds before the next attempt.
                runCatching { e?.close() }
                if (t is kotlinx.coroutines.CancellationException) throw t
                lastError = t
                if (backend is Backend.GPU) gpuFailure = (t.message ?: t::class.simpleName ?: "bilinmeyen hata").take(80)
            }
        }
        return null
    }

    /** An engine with the vision part: reloads on the CPU with it when the fast engine has none. */
    private suspend fun ensureVision(): Engine {
        val e = ensureLoaded()
        if (visionLoaded == true) return e
        return lock.withLock {
            engine?.takeIf { visionLoaded == true }?.let { return it }
            // Never close an engine a cancelled answer may still be generating with.
            val until = System.currentTimeMillis() + 10_000
            while (inUse.get() > 0 && System.currentTimeMillis() < until) kotlinx.coroutines.delay(50)
            conversationLock.withLock { closeLive() }
            runCatching { engine?.close() }
            engine = null
            load(listOf(true to Backend.GPU(), true to Backend.CPU()), loadedWindow)
                ?: (load(listOf(false to Backend.GPU(), false to Backend.CPU()), loadedWindow).also { visionNotPossible = true }
                    ?: throw IllegalStateException("${item.title} yeniden yüklenemedi", lastError))
        }
    }

    /**
     * An engine with the vision part and, when [hear], Gemma's audio part (D81): reloads on the CPU when the
     * loaded one lacks them. A phone that cannot load the audio part keeps the vision part.
     */
    private suspend fun ensureMedia(hear: Boolean): Engine {
        if (!hear || audioNotPossible) return ensureVision()
        val e = ensureLoaded()
        if (visionLoaded == true && audioLoaded) return e
        return lock.withLock {
            engine?.takeIf { visionLoaded == true && audioLoaded }?.let { return it }
            val until = System.currentTimeMillis() + 10_000
            while (inUse.get() > 0 && System.currentTimeMillis() < until) kotlinx.coroutines.delay(50)
            conversationLock.withLock { closeLive() }
            runCatching { engine?.close() }
            engine = null
            load(listOf(true to Backend.CPU()), loadedWindow, audio = true)
                ?: (load(listOf(true to Backend.CPU()), loadedWindow).also { audioNotPossible = true })
                ?: (load(listOf(false to Backend.GPU(), false to Backend.CPU()), loadedWindow).also { visionNotPossible = true }
                    ?: throw IllegalStateException("${item.title} yeniden yüklenemedi", lastError))
        }
    }

    override fun canHear(): Boolean = !audioNotPossible && !visionNotPossible

    override fun streamWithMedia(messages: List<ChatMessage>, jpeg: ByteArray?, wav: ByteArray?, config: GenerationConfig): Flow<String> = flow {
        val e = ensureMedia(hear = wav != null)
        if (visionLoaded != true) error("Bu model bu telefonda görüntüyle çalışamadı")
        conversationLock.withLock {
            checkSelected()
            closeLive()
            val system = messages.firstOrNull { it.role == Role.SYSTEM }?.content
            val prompt = messages.lastOrNull { it.role == Role.USER }?.content.orEmpty()
            val question = if (wav != null && !audioLoaded) {
                io.github.ahmetdurmus1218.jarvis.core.media.MediaPrompt.withoutDirectAudio(prompt)
            } else prompt
            val conversation = e.createConversation(
                ConversationConfig(
                    systemInstruction = system?.let { Contents.of(it) },
                    samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = 0.3),
                    maxOutputToken = config.maxTokens,
                ),
            )
            try {
                val parts = listOfNotNull(
                    jpeg?.let { Content.ImageBytes(it) },
                    wav?.takeIf { audioLoaded }?.let { Content.AudioBytes(it) },
                    Content.Text(question),
                )
                val deltas = DeltaTracker()
                conversation.sendMessageAsync(Message.user(Contents.of(*parts.toTypedArray()))).collect { m ->
                    val delta = deltas.next(m.toString())
                    if (delta.isNotEmpty()) emit(delta)
                }
            } finally {
                runCatching { conversation.cancelProcess() }
                runCatching { conversation.close() }
            }
        }
    }.flowOn(Dispatchers.IO)

    private val inUse = java.util.concurrent.atomic.AtomicInteger(0)

    /** The vision part could not be loaded on this phone at all. */
    @Volatile private var visionNotPossible = false

    /**
     * The conversation kept open between questions, so the model does not read Rick's instructions and
     * the whole chat again for every question (on a phone that was most of the 15–60 s wait). Only the
     * new message is read; see PromptLayout and ConversationTracker in :core.
     */
    private var live: Conversation? = null

    /** The kept conversation was made with multi-token prediction. */
    private var liveMtp = false
    private val tracker = ConversationTracker { ConversationTracker.charsFor(contextTokens()) }
    private val conversationLock = Mutex()

    /** Closes the kept conversation (before another one is made, or when its state is unknown). */
    private fun closeLive() {
        runCatching { live?.close() }
        if (liveMtp) loadGuard.speedingLive(item, false)
        liveMtp = false
        live = null
        tracker.reset()
    }

    /** Starts the kept conversation with [system] and [history]; [prefill]: read them now (prime) rather than with the first message. */
    private fun openLive(e: Engine, key: String, system: String?, history: List<ChatMessage>, config: GenerationConfig, prefill: Boolean): Conversation {
        closeLive()
        val mtp = mtpWanted()
        return e.createConversation(
            ConversationConfig(
                systemInstruction = system?.let { Contents.of(it) },
                initialMessages = history.map { m -> if (m.role == Role.ASSISTANT) Message.model(m.content) else Message.user(m.content) },
                samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = config.temperature.toDouble()),
                prefillPrefaceOnInit = prefill,
                maxOutputToken = MAX_OUTPUT,
                speculativeDecodingConfig = if (mtp) SpeculativeDecodingConfig(SpeculativeDecodingMode.ON) else null,
            ),
        ).also {
            live = it
            liveMtp = mtp
            loadGuard.speedingLive(item, mtp)
            tracker.started(key, history)
        }
    }

    @Volatile private var loading = false
    @Volatile private var priming = false

    override fun loadingModel(): Boolean = loading

    override fun preparing(): String? = when {
        loading -> io.github.ahmetdurmus1218.jarvis.core.llm.LlmEngine.LOADING
        priming -> "Talimatlarımı okuyorum…"
        else -> null
    }

    /**
     * Loads the model and reads Rick's fixed instructions and the chat so far right away (D129), so the first
     * question ("merhaba") reads only its own few words. Before, the 12B model read ~1,500 tokens of
     * instructions after the first question, which on a phone is many seconds of "thinking".
     */
    override fun prime(system: String, history: List<ChatMessage>, config: GenerationConfig) {
        warmScope.launch {
            runCatching {
                val e = ensureLoaded()
                val key = system + "\u0000" + config.temperature
                // A question already holds the conversation (or is waiting for it): it reads what it needs itself.
                if (inUse.get() > 0 || !conversationLock.tryLock()) return@runCatching
                try {
                    checkSelected()
                    if (live?.isAlive == true && tracker.canContinue(key, history)) return@runCatching
                    priming = true
                    try {
                        openLive(e, key, system, history, config, prefill = true)
                    } catch (t: Throwable) {
                        closeLive()
                        throw t
                    }
                } finally {
                    priming = false
                    conversationLock.unlock()
                }
            }.onFailure { if (it !is kotlinx.coroutines.CancellationException) android.util.Log.w("RickLlm", "prime failed: ${it.message}") }
        }
    }

    override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> = flow {
        val cold = engine == null
        val started = System.nanoTime()
        val e = ensureLoaded()
        val load = if (cold) (System.nanoTime() - started) / 1_000_000 else 0L
        val turn = PromptLayout.split(messages)
        // The sampler is fixed when a conversation is made: a different temperature needs another one.
        val key = (turn.system ?: "") + "\u0000" + config.temperature
        conversationLock.withLock {
            checkSelected()
            inUse.incrementAndGet()
            var finished = false
            try {
                fun open(): Conversation = openLive(e, key, turn.system, turn.history, config, prefill = false)
                val reply = StringBuilder()
                suspend fun send(conversation: Conversation, thinking: ThinkingConfig?) {
                    val deltas = DeltaTracker()
                    conversation.sendMessageAsync(Message.user(turn.send), maxOutputToken = config.maxTokens, thinkingConfig = thinking).collect { m ->
                        val delta = deltas.next(m.toString())
                        if (delta.isNotEmpty()) {
                            reply.append(delta)
                            emit(delta)
                        }
                    }
                }
                // A conversation opened with the speed-up is not kept once memory got short (D140): the next question
                // opens a plain one. Nothing that is being written is stopped; this happens between questions only.
                val kept = live?.takeIf { it.isAlive && tracker.canContinue(key, turn.history) && !(liveMtp && (mtpBroken || loadGuard.dropSpeedUp(item))) }
                val thinking = ThinkingConfig(enableThinking = config.thinking)
                // Thinking is switched on or off explicitly (as before). A model that refuses the switch
                // before saying a word is asked again without it, in a fresh conversation (the refused
                // message may already be in the old one).
                suspend fun answer(conversation: Conversation) {
                    val first = liveMtp && !mtpProven
                    if (first) loadGuard.speedUpStarting(item)
                    try {
                        send(conversation, thinking)
                        if (first) { mtpProven = true; loadGuard.speedUpFinished(item, ok = true) }
                    } catch (t: Throwable) {
                        if (first && t !is kotlinx.coroutines.CancellationException) loadGuard.speedUpFinished(item, ok = reply.isNotEmpty())
                        else if (first) loadGuard.speedUpFinished(item, ok = true)
                        throw t
                    }
                }
                try {
                    stats = io.github.ahmetdurmus1218.jarvis.core.llm.InferenceStats(reused = kept != null, loadMs = load)
                    answer(kept ?: open())
                } catch (t: Throwable) {
                    if (t is kotlinx.coroutines.CancellationException || reply.isNotEmpty()) throw t
                    stats = stats?.copy(reused = false)
                    if (liveMtp) {
                        // The drafter failed before a word was said: the normal way from now on.
                        mtpBroken = true
                        try {
                            send(open(), thinking)
                        } catch (t2: Throwable) {
                            if (t2 is kotlinx.coroutines.CancellationException || reply.isNotEmpty()) throw t2
                            send(open(), null)
                        }
                    } else {
                        send(open(), null)
                    }
                }
                tracker.completed(turn.last?.content.orEmpty(), turn.send, reply.toString())
                finished = true
            } finally {
                // Cancelled or failed half-way: what the conversation holds is unknown, so it is not reused. The library's
                // flow does nothing when it is left (its awaitClose is empty, 0.20.1), so the brain is told to stop (D143);
                // else it writes on to the end while the next question waits and the phone gets warm.
                if (!finished) {
                    runCatching { live?.takeIf { it.isAlive }?.cancelProcess() }
                    closeLive()
                }
                inUse.decrementAndGet()
            }
        }
    }.flowOn(Dispatchers.IO)

    /** Fresh context, fixed sampler and thinking setting. Used only by the private benchmark engine. */
    internal suspend fun benchmarkReady() = kotlinx.coroutines.withContext(Dispatchers.IO) { ensureLoaded(); Unit }

    internal suspend fun benchmarkAnswer(prompt: String, maxTokens: Int = 128): String = kotlinx.coroutines.withContext(Dispatchers.IO) {
        val e = ensureLoaded()
        conversationLock.withLock {
            checkSelected()
            val config = GenerationConfig(maxTokens = maxTokens, temperature = 0.05f)
            val c = openLive(e, "", null, emptyList(), config, prefill = false)
            val deltas = DeltaTracker()
            val result = StringBuilder()
            try {
                c.sendMessageAsync(
                    Message.user(prompt), maxOutputToken = config.maxTokens,
                    thinkingConfig = ThinkingConfig(enableThinking = false),
                ).collect { result.append(deltas.next(it.toString())) }
                result.toString()
            } finally {
                closeLive()
            }
        }
    }

    override fun canSee(): Boolean = !visionNotPossible

    override fun streamWithImage(messages: List<ChatMessage>, jpeg: ByteArray, config: GenerationConfig): Flow<String> = flow {
        val e = ensureVision()
        if (visionLoaded != true) error("Bu model bu telefonda görüntüyle çalışamadı")
        // One conversation at a time: the kept chat conversation is closed and stays closed until this ends.
        conversationLock.withLock {
            checkSelected()
            closeLive()
            val system = messages.firstOrNull { it.role == Role.SYSTEM }?.content
            val question = messages.lastOrNull { it.role == Role.USER }?.content.orEmpty()
            val conversation = e.createConversation(
                ConversationConfig(
                    systemInstruction = system?.let { Contents.of(it) },
                    samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = 0.3),
                    maxOutputToken = config.maxTokens,
                ),
            )
            try {
                val deltas = DeltaTracker()
                conversation.sendMessageAsync(Message.user(Contents.of(Content.ImageBytes(jpeg), Content.Text(question)))).collect { m ->
                    val delta = deltas.next(m.toString())
                    if (delta.isNotEmpty()) emit(delta)
                }
            } finally {
                runCatching { conversation.cancelProcess() }
                runCatching { conversation.close() }
            }
        }
    }.flowOn(Dispatchers.IO)

    /** The model is in memory now. */
    val inMemory: Boolean get() = engine != null

    /**
     * Gives the model's memory (2–4 GB) back to the phone when nothing has asked it for [idleMs] (D104): a
     * phone short of memory otherwise closes other things first, such as a live wallpaper. Never while an
     * answer is made or the model loads; the next question loads it again. True when it was freed.
     */
    fun releaseIfIdle(idleMs: Long = 30_000): Boolean {
        if (engine == null || android.os.SystemClock.uptimeMillis() - lastUsed < idleMs) return false
        if (!lock.tryLock()) return false
        try {
            if (engine == null || inUse.get() > 0 || !conversationLock.tryLock()) return false
            try {
                closeLive()
                runCatching { engine?.close() }
                engine = null
                loadGuard.resident(item, false)
                visionLoaded = null
                audioLoaded = false
            } finally {
                conversationLock.unlock()
            }
            return true
        } finally {
            lock.unlock()
        }
    }

    /** Set once this engine is replaced; a load still running then frees what it made. */
    @Volatile private var closed = false

    fun close(): kotlinx.coroutines.Job {
        closed = true
        // Never block the UI, close an in-flight conversation or load two models at once.
        return warmScope.launch {
            previousClose?.join()
            lock.withLock {
                conversationLock.withLock {
                    closeLive()
                    runCatching { engine?.close() }
                    if (engine != null) loadGuard.resident(item, false)
                    engine = null
                }
            }
        }
    }

    companion object {
        /** Upper limit for the kept conversation; each question passes its own, smaller limit. */
        private const val MAX_OUTPUT = 2048

        /** What we assume when the model's own default window is in use. */
        const val DEFAULT_WINDOW = 4096

        /**
         * The window to ask for: 8k normally (twice the default; the conversation is kept longer), 16k with
         * "geniş bağlam" on a 12 GB phone, 32k (Gemma 4's limit) from 16 GB. Gemma 4 keeps most layers to a
         * 512-token sliding window, so the memory cost stays in the hundreds of MB; prefill time is the real
         * cost, which is why the larger windows are opt-in.
         */
        fun windowFor(ramGb: Double, wide: Boolean): Int = when {
            !wide -> 8192
            ramGb >= 15.5 -> 32_768
            ramGb >= 11.5 -> 16_384
            else -> 8192
        }
    }
}

/**
 * Chooses the Android model: the one picked in Settings, else Gemma 4 E4B when the phone has at
 * least 12 GB RAM, else E2B. A model that failed to load is skipped for the rest of the session;
 * one that took Rick down while loading is skipped until the user picks a model again.
 */
class AndroidLlm(private val context: Context, private val storage: AndroidModelStorage) {
    private val failed = mutableSetOf<String>()

    /**
     * A big model (Gemma 4 12B) can need more memory than a phone has; Android then kills Rick while
     * it loads, before any error can be caught. The model being loaded is written down first; if the
     * mark is still there at the next start, that model is skipped (the next one is used) until the
     * user picks a model again in Settings.
     */
    private val guardPrefs = context.getSharedPreferences("llm-guard", Context.MODE_PRIVATE)
    private val crashed: MutableSet<String> = guardPrefs.getStringSet("crashed", emptySet()).orEmpty().toMutableSet().apply {
        guardPrefs.getString("loading", null)?.let { add(it) }
        guardPrefs.edit().remove("loading").putStringSet("crashed", toSet()).commit()
    }
    private val guard = object : LiteRtLmEngine.LoadGuard {
        // commit(): on disk before the load starts, since the process may not survive it.
        override fun starting(item: LockedItem) { guardPrefs.edit().putString("loading", item.id).commit() }
        override fun finished(item: LockedItem) { guardPrefs.edit().remove("loading").apply() }

        // The drafter is a second model in memory: only where the main model leaves room (D128). Gemma 4 12B on a
        // 16 GB phone already takes ~7 GB; with the drafter beside it Android closed Rick.
        override fun speedUpAllowed(item: LockedItem) = item.id !in noSpeedUp && speedUpRoom(item)
        override fun speedUpStarting(item: LockedItem) { guardPrefs.edit().putString("speeding", item.id).commit() }
        override fun speedUpFinished(item: LockedItem, ok: Boolean) {
            if (!ok) noSpeedUp += item.id
            guardPrefs.edit().remove("speeding").putStringSet("no-speed-up", noSpeedUp.toSet()).apply()
        }
        override fun dropSpeedUp(item: LockedItem) = PhoneMemory.dropSpeedUp(item.size, ramGb * GIB, speedUpPaused(), memoryNow()?.lowMemory == true)
        override fun speedingLive(item: LockedItem, on: Boolean) {
            if (on) guardPrefs.edit().putString("speeding-live", item.id).commit() else guardPrefs.edit().remove("speeding-live").apply()
        }
        override fun resident(item: LockedItem, inMemory: Boolean) {
            if (inMemory) guardPrefs.edit().putString("resident", item.id).putLong("resident-at", System.currentTimeMillis()).commit()
            else guardPrefs.edit().remove("resident").remove("resident-at").apply()
        }
    }

    /**
     * Models Android closed Rick for, for lack of memory, twice while they were loaded (D128). A 16 GB phone with
     * many apps open was killed again and again with a big model in memory: the next smaller installed model is
     * used instead until the user picks a model again in Settings.
     */
    private val tooBig: MutableSet<String> = guardPrefs.getStringSet("too-big", emptySet()).orEmpty().toMutableSet().apply {
        val id = guardPrefs.getString("resident", null)
        val at = guardPrefs.getLong("resident-at", 0L)
        val speeding = guardPrefs.getString("speeding-live", null)
        val edit = guardPrefs.edit().remove("resident").remove("resident-at").remove("speeding-live")
        // Closed for memory while Rick was only in the background (D142): Android does that to every app, so neither
        // the speed-up nor the model is blamed for it.
        val inUse = id != null && killedInUseSince(at)
        if (id != null && speeding == id && inUse) {
            // Android closed Rick while this model ran with the speed-up beside it (D140): the speed-up goes for good
            // on this phone, the model the user picked stays; the kill is not counted against the model.
            val off = guardPrefs.getStringSet("no-speed-up", emptySet()).orEmpty() + id
            edit.putStringSet("no-speed-up", off)
        } else if (id != null && inUse) {
            val kills = guardPrefs.getInt("oom-$id", 0) + 1
            edit.putInt("oom-$id", kills)
            if (kills >= OOM_KILLS_BEFORE_STEP_DOWN) add(id)
        }
        edit.putStringSet("too-big", toSet()).commit()
    }

    /** Whether Android's own record says Rick's last end was for lack of memory while in use, after [since] (ms). */
    private fun killedInUseSince(since: Long): Boolean = runCatching {
        val am = context.getSystemService(ActivityManager::class.java) ?: return false
        val last = am.getHistoricalProcessExitReasons(context.packageName, 0, 1).firstOrNull() ?: return false
        last.timestamp >= since && PhoneMemory.kill(last.reason, last.description, last.importance) == PhoneMemory.Kill.IN_USE
    }.getOrDefault(false)

    /** Models whose multi-token prediction failed or took Rick down on this phone (D120); kept for good. */
    private val noSpeedUp: MutableSet<String> = guardPrefs.getStringSet("no-speed-up", emptySet()).orEmpty().toMutableSet().apply {
        guardPrefs.getString("speeding", null)?.let { add(it) }
        guardPrefs.edit().remove("speeding").putStringSet("no-speed-up", toSet()).commit()
    }

    private fun noteChoice(chosenId: String?) {
        val again = retry
        retry = false
        if (guardPrefs.getString("chosen", null) == chosenId && !again) return
        crashed.clear()
        failed.clear()
        tooBig.clear()
        val edit = guardPrefs.edit().putString("chosen", chosenId).putStringSet("crashed", emptySet()).putStringSet("too-big", emptySet())
        guardPrefs.all.keys.filter { it.startsWith("oom-") }.forEach { edit.remove(it) }
        edit.apply()
    }
    @Volatile private var cached: LiteRtLmEngine? = null
    private var cachedWindow: Int? = null
    private var benchmarkRunning = false
    private var benchmarkClosing: kotlinx.coroutines.Job? = null

    private val ramGb: Double by lazy {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }.totalMem / 1_073_741_824.0
    }

    /**
     * Multi-token prediction for a model above [PhoneMemory.SPEED_UP_MAX_SHARE] (Gemma 4 12B on a 16 GB phone, D140): only while
     * the phone has real free memory well above Android's own low-memory line right now, and memory has not been short
     * for the last minutes. availMem is real RAM; "extended RAM" on storage is not counted, since a model on the GPU
     * cannot use it. Checked each time a conversation opens; when it says no, the answer is written the normal way.
     */
    private fun speedUpRoom(item: LockedItem): Boolean {
        val m = memoryNow()
        return PhoneMemory.speedUpAllowed(
            item.size, ramGb * GIB, speedUpPaused(), lowNow = m == null || m.lowMemory, freeAboveLimit = m?.let { it.availMem - it.threshold } ?: 0,
        )
    }

    /** The phone's memory right now, from Android itself; null when it cannot be read. */
    fun memoryNow(): ActivityManager.MemoryInfo? = runCatching {
        val am = context.getSystemService(ActivityManager::class.java)
        ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
    }.getOrNull()

    private fun speedUpPaused() = android.os.SystemClock.uptimeMillis() < speedUpPausedUntil

    /** Memory got short: no new sped-up conversation for a while; nothing running is stopped. */
    fun memoryShort() {
        speedUpPausedUntil = android.os.SystemClock.uptimeMillis() + SPEED_UP_PAUSE_MS
    }
    @Volatile private var speedUpPausedUntil = 0L

    /** A model is in memory now. */
    fun loaded(): Boolean = cached?.inMemory == true || chip?.inMemory == true

    /** Frees the loaded model's memory if no question needs it now (D104). */
    @Synchronized
    fun release(idleMs: Long = 30_000): Boolean {
        val usual = cached?.releaseIfIdle(idleMs) ?: false
        return (chip?.releaseIfIdle(idleMs) ?: false) || usual
    }

    internal fun benchmarkInstalled(registry: ModelRegistry, id: String): Boolean =
        registry.forPlatform(Platform.ANDROID).firstOrNull { it.id == id }?.let(storage::isInstalled) == true

    internal suspend fun <T> benchmark(
        registry: ModelRegistry, id: String, block: suspend (LiteRtLmEngine) -> T,
    ): T {
        require(id in RickBenchmark.models.map { it.first })
        val item = registry.forPlatform(Platform.ANDROID).first { it.id == id }
        check(storage.isInstalled(item)) { "Model kurulu değil; indirme yapılmadı." }
        val am = checkNotNull(context.getSystemService(ActivityManager::class.java))
        val memory = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        check(!memory.lowMemory && item.size < memory.totalMem * 0.65) { "Bellek sınırı nedeniyle model atlandı." }
        val prefs = context.getSharedPreferences("private-link-benchmark", Context.MODE_PRIVATE)
        check(!prefs.getBoolean("running-$id", false)) { "Önceki denemede Rick kapanmış; bu model atlandı." }
        val before = synchronized(this) {
            check(!benchmarkRunning) { "Başka bir ölçüm çalışıyor." }
            benchmarkRunning = true
            closeChip()
            (cached?.close() ?: benchmarkClosing).also {
                cached = null
                cachedWindow = null
                benchmarkClosing = null
            }
        }
        var dedicated: LiteRtLmEngine? = null
        try {
            before?.join()
            check(prefs.edit().putBoolean("running-$id", true).commit()) { "Ölçüm güvenlik kaydı yazılamadı." }
            val guard = object : LiteRtLmEngine.LoadGuard by LiteRtLmEngine.LoadGuard.None {
                override fun speedUpAllowed(item: LockedItem) = false
            }
            val engine = LiteRtLmEngine(context, item, storage.pathOf(item), { _, _ -> }, maxNumTokens = 8192, loadGuard = guard)
            dedicated = engine
            return block(engine)
        } finally {
            synchronized(this) {
                benchmarkClosing = dedicated?.close() ?: before
                benchmarkRunning = false
            }
            prefs.edit().remove("running-$id").apply()
        }
    }

    private var noticeGiven = false

    companion object {
        /** Kills for memory with the same model loaded before a smaller one is used (D128). */
        const val OOM_KILLS_BEFORE_STEP_DOWN = 2

        /** After a memory warning, no new sped-up conversation for this long (D140). */
        const val SPEED_UP_PAUSE_MS = 10 * 60_000L

        private const val GIB = 1_073_741_824.0

        @Volatile private var notice: String? = null

        @Volatile private var retry = false

        /** The user picked a brain by hand: what failed before is tried once more (D151). */
        fun tryAgain() { retry = true }

        /** The step-down message, once (shown when Rick opens). */
        fun takeNotice(): String? = notice.also { notice = null }
    }

    @Synchronized
    /**
     * [chosenId]: the brain the user picked (null: "Otomatik"); a new pick forgets which brains were too big.
     * [autoId]: Rick's own choice in "Otomatik" (D136), used only among the brains that are not marked too big.
     */
    fun pick(registry: ModelRegistry, chosenId: String?, wideContext: Boolean = false, autoId: String? = null, explicitChoice: String? = chosenId): LlmEngine? {
        if (benchmarkRunning) return null
        noteChoice(explicitChoice)
        val chipItem = chosenId?.let(registry::byId)?.takeIf { it.kind in FileBundle.HAND_PICKED && byHand(it) && storage.isInstalled(it) }
        if (chipItem != null && chipItem.id !in failed && chipItem.id !in tooBig) return chipBrain(registry, chipItem, autoId)
        chipItem?.let(::noticeTooBig)
        closeChip()
        return pickUsual(registry, chosenId, wideContext, autoId)
    }

    // ---- The brains picked by hand: Qwen4 35B on the phone's AI chip (D169), Gemma 4 26B from its storage (D176) ----

    private val chipFits by lazy { ChipPhone.supported(context) }
    private val expertFits by lazy { ExpertPhone.supported(context) }

    /** The 26B's tuned way on this phone (1.34), and what to do when it does not hold; set by the application. */
    @Volatile var expertSetting: () -> io.github.ahmetdurmus1218.jarvis.core.llm.ExpertSetting? = { null }
    @Volatile var onBadExpertSetting: () -> Unit = {}

    /** The installed 26B this phone can run; null: none. */
    fun storageBrain(registry: ModelRegistry): LockedItem? =
        registry.forPlatform(Platform.ANDROID).firstOrNull { it.kind == FileBundle.STORAGE_BRAIN && expertFits && storage.isInstalled(it) }

    /**
     * Times the 26B's ways of running with questions of its own. Only one brain stays in memory: the usual one is let
     * go first. Null when there is no 26B, a hand-picked brain is in memory, or [goOn] said stop.
     */
    suspend fun trialExpert(registry: ModelRegistry, goOn: () -> Boolean): List<Pair<io.github.ahmetdurmus1218.jarvis.core.llm.ExpertSetting, Double>>? {
        val item = storageBrain(registry) ?: return null
        val brain = synchronized(this) {
            if (benchmarkRunning || chip?.inMemory == true) return null
            val beforeLoad = {
                val closing = synchronized(this) { cached?.close().also { cached = null } }
                kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeoutOrNull(10_000) { closing?.join() } }
                Unit
            }
            ExpertBrain(item.title, item.id, ExpertPhone(context, item, java.io.File(storage.pathOf(item)), beforeLoad) { guard.resident(item, it) }).also { benchmarkRunning = true }
        }
        return try {
            brain.trial(io.github.ahmetdurmus1218.jarvis.core.llm.ExpertTuning.plan(Runtime.getRuntime().availableProcessors()), goOn)
        } finally {
            try { kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { brain.close() } }
            finally { synchronized(this) { benchmarkRunning = false } }
        }
    }
    private fun byHand(item: LockedItem) = if (item.kind == FileBundle.CHIP_BRAIN) chipFits else expertFits
    private var chip: HandPicked? = null
    private var chipAndUsual: ChipWithHelper? = null
    /** Rick's own choice, for the brain behind the chip's. */
    @Volatile private var usualId: String? = null
    private var chipClosing: kotlinx.coroutines.Job? = null
    init { storage.beforeBundleDelete = { synchronized(this) { closeChip() } } }
    private val chipScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)

    private fun chipBrain(registry: ModelRegistry, item: LockedItem, autoId: String?): LlmEngine {
        usualId = autoId
        chipAndUsual?.let { if (chip?.brainId == item.id) return it else closeChip() }
        val before = chipClosing
        // Only one brain in memory: the other ones close before this one's program loads.
        val beforeLoad = {
            val closing = synchronized(this) { (cached?.close() ?: benchmarkClosing).also { cached = null; benchmarkClosing = null } }
            kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeoutOrNull(10_000) { closing?.join(); before?.join() } }
            Unit
        }
        val name = io.github.ahmetdurmus1218.jarvis.core.llm.BrainLadder.shortName(item)
        val file = java.io.File(storage.pathOf(item))
        val brain: HandPicked =
            if (item.kind == FileBundle.CHIP_BRAIN) ChipBrain(name, item.id, ChipPhone(context, item, file, beforeLoad) { guard.resident(item, it) })
            else ExpertBrain(name, item.id, ExpertPhone(context, item, file, beforeLoad) { guard.resident(item, it) },
                setting = { expertSetting() }, onBadSetting = { onBadExpertSetting() })
        chip = brain
        return ChipWithHelper(
            brain,
            helper = { synchronized(this) { pickUsual(registry, null, false, usualId) } },
            onGiveUp = { synchronized(this) { failed += item.id } },
            onFailure = { android.util.Log.w("RickChip", "answered by the usual brain: $it") },
        ).also { chipAndUsual = it }
    }

    private fun closeChip() {
        val old = chip ?: return
        chip = null
        chipAndUsual = null
        chipClosing = chipScope.launch { old.close() }
    }

    private fun noticeTooBig(big: LockedItem) {
        if (big.id !in tooBig || noticeGiven) return
        noticeGiven = true
        notice = "Telefonun belleği ${big.title.substringBefore(" (")} için yetmedi; Android Rick'i kapattı. " +
            "Daha küçük modelle devam ediyorum. Ayarlar → Beyin'den yeniden seçebilirsiniz."
    }

    private fun pickUsual(registry: ModelRegistry, chosenId: String?, wideContext: Boolean, autoId: String?): LlmEngine? {
        val usable = registry.forPlatform(Platform.ANDROID)
            .filter { it.kind == "llm" && it.id !in failed && storage.isInstalled(it) }
        // Nothing else is installed: the model is tried again rather than having no brain at all.
        val installed = usable.filter { it.id !in crashed && it.id !in tooBig }.ifEmpty { usable }
        if (installed.isEmpty()) return null
        usable.firstOrNull { it.id in tooBig && (it.id == chosenId || chosenId == null) }?.let { big ->
            if (installed.none { it.id == big.id }) noticeTooBig(big)
        }
        val choice = installed.firstOrNull { it.id == chosenId }
            ?: installed.firstOrNull { it.id == autoId }
            ?: installed.firstOrNull { it.group == "llm-android-e4b" && ramGb >= 11.5 }
            ?: installed.firstOrNull { it.group == "llm-android-e2b" }
            ?: installed.first()
        // A model taking a large share of the RAM keeps the normal window even with "geniş bağlam" on (D128).
        val big = PhoneMemory.isBig(choice.size, ramGb * GIB)
        val window = LiteRtLmEngine.windowFor(ramGb, wideContext && !big)
        if (cached?.item?.id != choice.id || cachedWindow != window) {
            val previousClose = cached?.close() ?: chipClosing ?: benchmarkClosing
            benchmarkClosing = null
            chipClosing = null
            cachedWindow = window
            lateinit var selected: LiteRtLmEngine
            selected = LiteRtLmEngine(context, choice, storage.pathOf(choice), onLoadFailed = { item, _ ->
                synchronized(this) {
                    if (cached === selected) {
                        failed += item.id
                        cached = null
                    }
                }
            }, maxNumTokens = window, loadGuard = guard, previousClose = previousClose)
            cached = selected
        }
        return cached
    }
}
