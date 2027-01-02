package io.github.ahmetdurmus1218.jarvis.core.llm

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** The lines between Rick and the engine's program on the same phone. */
interface ChipLink : AutoCloseable {
    fun send(line: String)
    /** The next line; waits for it. Null: the other side is gone. */
    fun line(): String?
}

/** Where the engine's program runs: Android starts it from the app's own files; tests use a stand-in. */
interface ChipHost {
    /** The model's word list, tiktoken.model. */
    fun words(): ByteArray
    /** Starts the program if it is not there and greets it. Throws an [IOException] whose message says what is wrong. */
    fun connect(): ChipLink
    /** Ends the program; all its memory goes back to the phone. */
    fun stop()
    /** The model came into memory, or left it. */
    fun resident(inMemory: Boolean) {}
}

open class ChipFailure(message: String) : IOException(message)

/**
 * Qwen4 35B on the phone's AI chip (D169). The engine is a program of its own and knows only token numbers: this class
 * turns the chat into them, keeps the numbers of the running chat so that each question reads only its own words, ends
 * thinking that takes too long, and gives the answer out as text. A program that falls over never takes Rick with it.
 */
class ChipBrain(
    override val id: String,
    override val brainId: String,
    private val host: ChipHost,
    private val window: Int = WINDOW,
    private val stallMs: Long = 90_000,
) : HandPicked {
    private class Session(val link: ChipLink) {
        val lines = Channel<String>(Channel.UNLIMITED)

        init {
            thread(name = "rick-chip-lines", isDaemon = true) {
                try {
                    while (true) lines.trySend(link.line() ?: break)
                } catch (_: IOException) {
                    // closed
                }
                lines.close()
            }
        }

        fun close() = runCatching { link.close() }.let {}
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val turnLock = Mutex()
    private val inUse = AtomicInteger()
    private var session: Session? = null
    private var words: Qwen4Words? = null

    /** The running chat in numbers, up to where the next message begins; null: none that can be gone on with. */
    private var live: IntArray? = null
    private var shared = 0
    private val tracker = ConversationTracker { ConversationTracker.charsFor(window) }

    @Volatile private var loading = false
    @Volatile private var priming = false
    @Volatile private var loaded = false
    @Volatile private var closed = false
    @Volatile private var lastUsed = System.nanoTime()

    /** The model takes memory now. */
    override val inMemory: Boolean get() = loaded || loading

    override val backend: String? get() = if (loaded) "yapay zekâ çipi" else null
    override fun contextTokens(): Int = window
    override fun loadingModel(): Boolean = loading
    override fun preparing(): String? = when {
        loading -> LlmEngine.LOADING
        priming -> "Talimatlarımı okuyorum…"
        else -> null
    }

    private fun note(inMemory: Boolean) {
        if (loaded == inMemory) return
        loaded = inMemory
        host.resident(inMemory)
    }

    private fun drop() {
        session?.close()
        session = null
        live = null
        tracker.reset()
        loading = false
        note(false)
    }

    private fun session(): Session {
        session?.let { return it }
        if (closed) throw ChipFailure("Bu beyin kapatıldı")
        if (!loaded) loading = true
        return try {
            Session(host.connect()).also { session = it; it.link.send("ROOM $ROOM_FRONT") }
        } catch (e: Exception) {
            drop() // it did not open: nothing is loading any more
            throw e as? IOException ?: ChipFailure("Çipin motoru açılamadı: ${e.message}")
        }
    }

    private fun words(): Qwen4Words = words ?: Qwen4Words.parse(host.words()).also { words = it }

    /** One request to the engine; returns how it ended. [onWords] false: enough, it shall stop. */
    private suspend fun run(ids: IntArray, shared: Int, most: Int, taste: String, onWords: suspend (IntArray) -> Boolean): String {
        val s = session()
        var stopping = false
        try {
            s.link.send(ChipLines.ask(most, shared, taste, ids))
            while (true) {
                val got = withTimeoutOrNull(stallMs) { s.lines.receiveCatching() } ?: throw ChipFailure("Çip ${stallMs / 1000} saniyedir cevap vermiyor")
                when (val line = ChipLines.parse(got.getOrNull() ?: throw ChipFailure("Çipin motoru kapandı"))) {
                    is ChipLines.Line.Load -> loading = true
                    is ChipLines.Line.Read -> { loading = false; note(true) }
                    is ChipLines.Line.Words -> {
                        loading = false
                        note(true)
                        if (!onWords(line.ids) && !stopping) {
                            stopping = true
                            s.link.send("STOP")
                        }
                    }
                    is ChipLines.Line.Done -> return line.reason
                    is ChipLines.Line.Fail -> throw ChipFailure(ChipLines.turkish(line.why))
                    ChipLines.Line.Other -> {}
                }
            }
        } catch (e: CancellationException) {
            // The user stopped it: the engine stops too, and what it still says is thrown away, so the next question is clean.
            withContext(NonCancellable) {
                val quiet = runCatching {
                    s.link.send("STOP")
                    withTimeoutOrNull(STOP_MS) {
                        while (true) {
                            val l = ChipLines.parse(s.lines.receiveCatching().getOrNull() ?: return@withTimeoutOrNull false)
                            if (l is ChipLines.Line.Done) return@withTimeoutOrNull true
                            if (l is ChipLines.Line.Fail) return@withTimeoutOrNull false
                        }
                        @Suppress("UNREACHABLE_CODE") false
                    }
                }.getOrNull() == true
                live = null
                tracker.reset()
                loading = false
                if (!quiet) { drop(); host.stop() }
            }
            throw e
        } catch (e: IOException) {
            drop()
            host.stop() // the next question starts it anew
            throw e
        }
    }

    /** The start of the chat; the oldest messages stay out when it would not fit with [room] tokens to spare. */
    private fun begin(w: Qwen4Words, system: String?, history: List<ChatMessage>, effort: String, room: Int): Qwen4Talk.Prompt {
        var rest = history
        while (true) {
            val p = Qwen4Talk.start(w, system, rest, effort)
            if (p.ids.size + room <= window || rest.isEmpty()) return p
            rest = rest.drop(maxOf(1, rest.size / 4))
        }
    }

    private fun key(system: String?, effort: String) = (system ?: "") + "\u0000" + effort

    override fun warmUp() {
        scope.launch {
            if (!turnLock.tryLock()) return@launch
            try { runCatching { session().link.send("WAKE") }.onFailure { drop() } } finally { loading = false; turnLock.unlock() }
        }
    }

    override fun prime(system: String, history: List<ChatMessage>, config: GenerationConfig) {
        scope.launch {
            // A question is being answered already: it reads what it needs itself.
            if (inUse.get() > 0 || !turnLock.tryLock()) return@launch
            try {
                val effort = Qwen4Talk.effort(config)
                if (live != null && loaded && tracker.canContinue(key(system, effort), history)) return@launch
                priming = true
                val p = begin(words(), system, history, effort, ANSWER_ROOM)
                run(p.ids, p.shared, 1, ChipLines.taste(config)) { true }
                live = p.ids
                shared = p.shared
                tracker.started(key(system, effort), history)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The next question tries again and says what is wrong.
            } finally {
                priming = false
                turnLock.unlock()
            }
        }
    }

    override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> = flow {
        inUse.incrementAndGet()
        try {
            turnLock.withLock {
                val w = try { words() } catch (e: Exception) { throw ChipFailure("Kelime listesi okunamadı: ${e.message}") }
                val turn = PromptLayout.split(messages)
                val effort = Qwen4Talk.effort(config)
                val key = key(turn.system, effort)
                val ask = Qwen4Talk.ask(w, turn.send, config.thinking)
                val room = minOf(config.maxTokens, window / 2) + ask.size + 16
                var base = live?.takeIf { it.size + room <= window && tracker.canContinue(key, turn.history) }
                if (base == null) {
                    val p = begin(w, turn.system, turn.history, effort, room)
                    base = p.ids
                    shared = p.shared
                    tracker.started(key, turn.history)
                }
                live = null // until this answer is whole
                val prompt = base + ask
                if (prompt.size + 32 > window) throw ChipFailure("Metin bu beynin penceresine sığmıyor")
                val reply = Qwen4Reply(w, config.thinking)
                val said = StringBuilder()
                val budget = config.thinkBudget.takeIf { it >= 0 } ?: Int.MAX_VALUE
                val taste = ChipLines.taste(config)
                suspend fun out(text: String) {
                    if (text.isEmpty()) return
                    said.append(text)
                    emit(text)
                }
                run(prompt, shared, config.maxTokens, taste) { some ->
                    out(reply.add(some))
                    !(reply.thinks && reply.thoughts >= budget)
                }
                if (reply.answered == 0 && config.thinking) {
                    // It thought as long as it may (or to the end of its words): now it answers with what it has.
                    if (reply.thinks) reply.endThinking()
                    val before = prompt + reply.ids.toArray()
                    val left = minOf(maxOf(config.maxTokens - reply.thoughts, ANSWER_LEAST), window - before.size - 16)
                    if (left > 0) run(before, shared, left, taste) { some -> out(reply.add(some)); true }
                }
                out(reply.end())
                live = prompt + reply.ids.toArray() + Qwen4Talk.closing(w)
                tracker.completed(turn.last?.content.orEmpty(), turn.send, said.toString())
            }
        } finally {
            lastUsed = System.nanoTime()
            inUse.decrementAndGet()
        }
    }.flowOn(Dispatchers.IO)

    /** Gives the model's memory back if no question needed it for [idleMs]; true when it went. */
    override fun releaseIfIdle(idleMs: Long): Boolean {
        if (!loaded || inUse.get() > 0 || (System.nanoTime() - lastUsed) / 1_000_000 < idleMs || !turnLock.tryLock()) return false
        try {
            drop()
            host.stop()
            return true
        } finally {
            turnLock.unlock()
        }
    }

    override fun release() { releaseIfIdle(0) }

    /** Put aside for good (another brain was picked): ends the program, and waits until it is gone. */
    override suspend fun close() = withContext(NonCancellable + Dispatchers.IO) {
        closed = true
        // An answer that is still being made ends with its line.
        if (!turnLock.tryLock()) {
            session?.close()
            host.stop()
            turnLock.lock()
        }
        try { drop(); host.stop() } finally { turnLock.unlock() }
        words = null
    }

    companion object {
        const val WINDOW = 16_384
        /** Kept free for a question and its answer when a chat begins. */
        const val ANSWER_ROOM = 3_000
        const val ANSWER_LEAST = 512
        /** MiB of the phone's memory the engine leaves to other apps while Rick is used. */
        const val ROOM_FRONT = 1_500
        const val STOP_MS = 5_000L
    }
}

/**
 * A hand-picked brain (the chip's, D169; the 26B, D176) with the usual one behind it: pictures and sounds go to the usual brain, and so does a question
 * the chip could not answer, so the user always gets an answer. Only one of the two is in memory at a time.
 */
class ChipWithHelper(
    private val chip: HandPicked,
    /** The brain that is there anyway; null: none. */
    private val helper: () -> LlmEngine?,
    /** The chip failed [GIVE_UP] times in a row: Rick stops trying until the user picks it again. */
    private val onGiveUp: (String) -> Unit,
    private val onFailure: (String) -> Unit = {},
) : LlmEngine, VisionLlm {
    @Volatile private var standIn: String? = null
    private val failures = AtomicInteger()

    override val id: String get() = chip.id
    /** The brain that gave the last answer: Rick says so when it was not the one the user picked. */
    override val brainId: String get() = standIn ?: chip.brainId ?: chip.id
    override suspend fun probeExpert(threads: Int, ahead: Boolean, hintMiB: Int) =
        chip.probeExpert(threads, ahead, hintMiB)
    override val stats get() = if (standIn == null) chip.stats else null
    override val backend: String? get() = if (standIn == null) chip.backend else "yedek model"
    override val slow: Boolean get() = chip.slow
    override fun contextTokens(): Int = minOf(chip.contextTokens(), WINDOW_BOTH)
    override fun loadingModel(): Boolean = chip.loadingModel()
    override fun preparing(): String? = chip.preparing()
    override fun release() = chip.release()
    override fun warmUp() { chip.warmUp() }

    override fun prime(system: String, history: List<ChatMessage>, config: GenerationConfig) = chip.prime(system, history, config)

    override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> = flow {
        var said = false
        var hot = false
        val why = try {
            chip.stream(messages, config).collect { if (it.isNotEmpty()) said = true; emit(it) }
            failures.set(0)
            standIn = null
            return@flow
        } catch (e: IOException) {
            if (said) throw e
            hot = e is TooHot
            e.message ?: "bilinmeyen hata"
        }
        onFailure(why)
        // Only one brain in memory, and a hot phone rests from this one.
        if (hot) chip.release()
        val other = helper() ?: throw ChipFailure(why)
        standIn = other.brainId
        if (!hot && failures.incrementAndGet() >= GIVE_UP) onGiveUp(why)
        other.stream(messages, config).collect { emit(it) }
    }

    private fun eyes(): VisionLlm? = helper() as? VisionLlm

    override fun canSee(): Boolean = eyes()?.canSee() == true
    override fun canHear(): Boolean = eyes()?.canHear() == true
    override fun streamWithImage(messages: List<ChatMessage>, jpeg: ByteArray, config: GenerationConfig): Flow<String> = streamWithMedia(messages, jpeg, null, config)

    override fun streamWithMedia(messages: List<ChatMessage>, jpeg: ByteArray?, wav: ByteArray?, config: GenerationConfig): Flow<String> = flow {
        val other = eyes() ?: throw ChipFailure("Resim ve ses için bir Gemma modeli gerekir")
        withContext(Dispatchers.IO) { chip.release() }
        standIn = null // what the user expects: Gemma has the eyes
        other.streamWithMedia(messages, jpeg, wav, config).collect { emit(it) }
    }

    companion object {
        const val GIVE_UP = 2
        /** The brain that may step in holds less at once than the chip's. */
        const val WINDOW_BOTH = 8_192
    }
}
