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

/** A brain the user picks by hand (D169, D176): a program of its own beside Rick that is ended to get its memory back. */
interface HandPicked : LlmEngine {
    /** It takes memory now. */
    val inMemory: Boolean
    /** Gives the memory back if no question needed it for [idleMs]; true when it went. */
    fun releaseIfIdle(idleMs: Long): Boolean
    /** Put aside for good; returns when its program is gone. */
    suspend fun close()
}

/** Where the 26B's program runs: Android starts it from the app's own files; tests use a stand-in. */
interface ExpertHost {
    /** Starts the program with the model. Throws an [IOException] whose message says what is wrong. */
    fun connect(): ChipLink
    /** Ends the program; returns when it is gone. */
    fun stop()
    fun resident(inMemory: Boolean) {}
    /** Android's word for how hot the phone is: 0 (not at all) to 6; 3 is hot, from 4 on Android slows everything down. */
    fun heat(): Int = 0
}

/** The phone is too hot for now: no fault of the brain. */
class TooHot : ChipFailure("Telefon çok ısındı; soğuyana kadar normal beyin cevaplıyor")

/**
 * Gemma 4 26B on the phone (D176). Its 14 GB stay in storage and the program beside Rick takes in only the experts each word
 * needs. Reading is slow there (about 15 tokens a second), so the chat is gone on with from what the program already read,
 * and the brain has instructions of its own ([ExpertTalk]).
 */
class ExpertBrain(
    override val id: String,
    override val brainId: String,
    private val host: ExpertHost,
    private val stallMs: Long = 120_000,
    /** The tuned way to run on this device, read at each start; null: the program's own way. */
    private val setting: () -> ExpertSetting? = { null },
    /** The program did not take the tuned way, or ended while running with it. */
    private val onBadSetting: () -> Unit = {},
) : HandPicked {
    private class Session(val link: ChipLink) {
        val lines = Channel<String>(Channel.UNLIMITED)

        init {
            thread(name = "rick-26b-lines", isDaemon = true) {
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
    private val tracker = ConversationTracker(CHAT_CHARS)
    /** The chat in the program's memory ends with an answer that is not closed yet. */
    private var open = false
    /** The running program was given a tuned setting. */
    @Volatile private var tuned = false

    @Volatile private var loading = false
    @Volatile private var doing: String? = null
    @Volatile private var loaded = false
    @Volatile private var closed = false
    @Volatile private var lastUsed = System.nanoTime()

    override val inMemory: Boolean get() = loaded || loading
    override val slow: Boolean get() = true
    @Volatile override var stats: InferenceStats? = null
        private set
    override val backend: String? get() = if (loaded) "işlemci, uzmanlar depodan" else null
    override fun contextTokens(): Int = WINDOW
    override fun loadingModel(): Boolean = loading
    override fun preparing(): String? = if (loading) LlmEngine.LOADING else doing

    private fun note(inMemory: Boolean) {
        if (loaded == inMemory) return
        loaded = inMemory
        host.resident(inMemory)
    }

    private fun drop() {
        session?.close()
        session = null
        tracker.reset()
        loading = false
        doing = null
        note(false)
    }

    private suspend fun next(s: Session, ms: Long): String =
        withTimeoutOrNull(ms) { s.lines.receiveCatching() }.let { got ->
            if (got == null) throw ChipFailure("26B ${ms / 1000} saniyedir cevap vermiyor")
            got.getOrNull() ?: throw ChipFailure("Android 26B'yi kapattı; belleği yetmemiş olabilir")
        }

    private suspend fun session(): Session {
        session?.let { return it }
        if (closed) throw ChipFailure("Bu beyin kapatıldı")
        loading = true
        try {
            val begin = System.nanoTime()
            val s = withContext(Dispatchers.IO) { Session(host.connect()) }
            session = s
            while (true) {
                val l = next(s, LOAD_MS)
                if (l.startsWith("hazir|")) break
                if (l.startsWith("bitti|")) throw ChipFailure(if ("islemci" in l) "Bu telefonun işlemcisi 26B için uygun değil" else "26B dosyası açılamadı")
            }
            tuned = false
            setting()?.let {
                tuned = true
                apply(s, it)
            }
            loading = false
            stats = stats?.copy(loadMs = (System.nanoTime() - begin) / 1000000)
            note(true)
            return s
        } catch (e: Throwable) {
            if (tuned && e !is CancellationException) onBadSetting()
            drop()
            host.stop()
            throw e as? IOException ?: e as? CancellationException ?: ChipFailure("26B açılamadı: ${e.message}")
        }
    }

    /** One request; false: the program has nothing in memory to go on with. */
    private suspend fun run(text: String, most: Int, budget: Int, onPiece: suspend (String) -> Unit): Boolean {
        val s = session()
        try {
            s.link.send("metin $most $budget ${escape(text)}")
            while (true) {
                val l = next(s, stallMs)
                val rest = l.substringAfter('|', "")
                when (l.substringBefore('|')) {
                    "okundu" -> { doing = warm(READING); onPiece("") }
                    "dusunce" -> { doing = warm(THINKING); onPiece("") }
                    "parca" -> { doing = null; onPiece(unescape(rest)) }
                    "son" -> return when (rest.substringBefore('|')) {
                        "tamam" -> {
                            val parts = rest.split('|')
                            stats = stats?.copy(
                                tokensPerSec = parts.getOrNull(2)?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 },
                                inputTokens = parts.getOrNull(3)?.toIntOrNull(),
                                outputTokens = parts.getOrNull(1)?.toIntOrNull(),
                                readSeconds = parts.getOrNull(4)?.toDoubleOrNull(),
                                reusedTokens = parts.getOrNull(5)?.toIntOrNull(),
                                probe = if (parts.size < 14) null else
                                    listOf("threads", "ahead", "hintMiB", "duplicates", "lookups", "readBytes", "anonKiB", "fileKiB")
                                        .mapIndexed { i, k -> "$k=${parts[6+i].toLongOrNull()?.takeIf { it >= 0 } ?: "?"}" }.joinToString(" ")
                            )
                            true
                        }
                        "durdu" -> true
                        "bos" -> false
                        "uzun" -> throw ChipFailure("Metin bu beyin için çok uzun")
                        else -> throw ChipFailure("26B cevabı yazamadı")
                    }
                    "bitti" -> throw ChipFailure("26B kapandı")
                }
            }
        } catch (e: CancellationException) {
            // The user stopped it: the program stops too, and what it still says is thrown away.
            withContext(NonCancellable) {
                val quiet = runCatching {
                    s.link.send("dur")
                    withTimeoutOrNull(STOP_MS) {
                        var l = s.lines.receiveCatching().getOrNull()
                        while (l != null && !l.startsWith("son|")) l = s.lines.receiveCatching().getOrNull()
                        l != null
                    }
                }.getOrNull() == true
                tracker.reset()
                if (!quiet) { drop(); host.stop() }
            }
            throw e
        } catch (e: IOException) {
            if (tuned) onBadSetting()
            drop()
            host.stop() // the next question starts it anew
            throw e
        } finally {
            doing = null
        }
    }

    /** The experts for a word stay as the brain was made (8); only cores and reading ahead are set. */
    override suspend fun probeExpert(threads: Int, ahead: Boolean, hintMiB: Int): Boolean = withContext(Dispatchers.IO) {
        require(threads in 1..6 && hintMiB in 0..4096)
        turnLock.withLock {
            val s = session()
            tuned = false
            tracker.reset()
            open = false
            s.link.send("yeni 0")
            awaitLine(s, "yenilendi", LOAD_MS)
            s.link.send("ayar 8 $threads ${if (ahead) 1 else 0} $hintMiB")
            awaitLine(s, "ayarlandi", LOAD_MS)
            true
        }
    }

    private suspend fun apply(s: Session, way: ExpertSetting) {
        s.link.send("ayar 8 ${way.threads} ${if (way.ahead) 1 else 0}")
        awaitLine(s, "ayarlandi", LOAD_MS)
    }

    private suspend fun awaitLine(s: Session, start: String, ms: Long): String {
        while (true) {
            val l = next(s, ms)
            if (l.startsWith(start)) return l
            if (l.startsWith("bitti|")) throw ChipFailure("26B kapandı")
        }
    }

    /**
     * Tries each of [ways] on the same questions of its own (no chat of the user's) and says how fast each wrote.
     * [goOn] is asked before every question: false (the user is back, the phone is warm, the plug is out) ends the
     * trial with null. Afterwards the program ends, so the next question starts it the chosen way.
     */
    suspend fun trial(ways: List<ExpertSetting>, goOn: () -> Boolean): List<Pair<ExpertSetting, Double>>? =
        withContext(Dispatchers.IO) {
            if (!turnLock.tryLock()) return@withContext null
            try {
                if (!goOn()) return@withContext null
                drop()
                host.stop()
                val s = session()
                val runs = mutableListOf<Pair<ExpertSetting, Double>>()
                // The first words after a start are slow whatever the setting: one question is not counted.
                ways.firstOrNull()?.let { apply(s, it); speed(s, TRIAL_QUESTIONS.first()) }
                for (way in ways) {
                    apply(s, way)
                    val speeds = TRIAL_QUESTIONS.map { q ->
                        if (!goOn() || host.heat() >= HOT) return@withContext null
                        speed(s, q)
                    }
                    runs += way to speeds.average()
                }
                runs
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                null
            } finally {
                drop()
                host.stop()
                turnLock.unlock()
            }
        }

    private suspend fun speed(s: Session, question: String): Double {
        s.link.send("yeni 0")
        awaitLine(s, "yenilendi", stallMs)
        s.link.send("sor $TRIAL_TOKENS ${escape(question)}")
        val parts = awaitLine(s, "son|", stallMs).split('|')
        return parts.takeIf { it.getOrNull(1) == "tamam" }?.getOrNull(3)?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }
            ?: throw ChipFailure("26B deneme sorusunu cevaplayamadı")
    }

    private fun warm(what: String) = if (host.heat() >= HOT) "$what Telefon ısındı, biraz yavaşlayabilirim." else what

    private fun key(t: ExpertTalk.Turn, config: GenerationConfig) = t.head.orEmpty() + if (t.rick || config.thinking) "\u0000+" else ""

    private fun budget(config: GenerationConfig) = when {
        !config.thinking -> 0
        config.thinkBudget < 0 -> THINK_MOST
        else -> config.thinkBudget.coerceAtMost(THINK_MOST)
    }

    override fun warmUp() {
        scope.launch {
            if (host.heat() >= TOO_HOT || !turnLock.tryLock()) return@launch
            try { runCatching { session() } } finally { turnLock.unlock() }
        }
    }

    /** The model is opened and reads its few instructions, and a chat that is gone on with, before the next question comes. */
    override fun prime(system: String, history: List<ChatMessage>, config: GenerationConfig) {
        scope.launch {
            if (host.heat() >= TOO_HOT || inUse.get() > 0 || !turnLock.tryLock()) return@launch
            try {
                val t = ExpertTalk.split(listOf(ChatMessage(Role.SYSTEM, system)))
                val past = history.filter { it.role != Role.TOOL && it.role != Role.SYSTEM }
                val key = key(t, config)
                if (loaded && tracker.canContinue(key, past)) return@launch
                tracker.reset()
                run(ExpertTalk.system(t.head, t.rick || config.thinking) + ExpertTalk.past(past), 0, 0) {}
                open = false
                tracker.started(key, past)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The next question tries again and says what is wrong.
            } finally {
                turnLock.unlock()
            }
        }
    }

    override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> = flow {
        inUse.incrementAndGet()
        try {
            turnLock.withLock {
                if (host.heat() >= TOO_HOT) throw TooHot()
                val t = ExpertTalk.split(messages)
                val key = key(t, config)
                val ask = ExpertTalk.user(t.send) + ExpertTalk.model(config.thinking)
                val goesOn = tracker.canContinue(key, t.past)
                stats = InferenceStats(reused = goesOn, loadMs = if (loaded) 0L else null)
                val wasOpen = open
                if (!goesOn) tracker.started(key, t.past)
                val said = StringBuilder()
                val reply = if (t.rick) ExpertReply(ExpertTalk.sources(t.news)) else null
                val piece: suspend (String) -> Unit = { p ->
                    said.append(p)
                    // An empty piece says that it still reads or thinks.
                    emit(if (p.isEmpty()) "" else reply?.add(p) ?: p)
                }
                val most = config.maxTokens.coerceIn(16, WINDOW / 3)
                val done = goesOn && run(ExpertTalk.GO_ON + (if (wasOpen) ExpertTalk.CLOSED else "") + ask, most, budget(config), piece)
                if (!done) {
                    stats = stats?.copy(reused = false)
                    tracker.started(key, t.past)
                    run(ExpertTalk.system(t.head, t.rick || config.thinking) + ExpertTalk.past(t.past) + ask, most, budget(config), piece)
                }
                open = true
                t.news.filter { it.role != Role.TOOL }.forEach { tracker.completed(it.content, "", "") }
                tracker.grew(t.send.length + said.length)
                reply?.end()?.takeIf { it.isNotEmpty() }?.let { emit(it) }
            }
        } finally {
            lastUsed = System.nanoTime()
            inUse.decrementAndGet()
        }
    }.flowOn(Dispatchers.IO)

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

    override suspend fun close() = withContext(NonCancellable + Dispatchers.IO) {
        closed = true
        // An answer that is still being made ends with its program.
        if (!turnLock.tryLock()) {
            session?.close()
            host.stop()
            turnLock.lock()
        }
        try { drop(); host.stop() } finally { turnLock.unlock() }
    }

    companion object {
        /** Tokens the program holds; it is started with the same number. */
        const val WINDOW = 8_192
        /** A chat longer than this begins again with its newest part. */
        const val CHAT_CHARS = 12_000
        /** At about 5 tokens a second more would be minutes of silence. */
        const val THINK_MOST = 1_200
        const val HOT = 3
        const val TOO_HOT = 4
        const val LOAD_MS = 85_000L
        /** A part of a long text is read to its end before it stops. */
        const val STOP_MS = 25_000L
        private const val TRIAL_TOKENS = 32
        private val TRIAL_QUESTIONS = listOf(
            "Akşam için hafif bir yemek öner ve nedenini söyle.",
            "Evde küçük bir balkonda hangi sebzeleri yetiştirebilirim?",
        )
        private const val READING = "Sorunuzu okuyorum…"
        private const val THINKING = "Düşünüyorum…"

        fun escape(s: String) = s.replace("\\", "\\\\").replace("\r", "").replace("\n", "\\n")

        fun unescape(s: String): String {
            if ('\\' !in s) return s
            val out = StringBuilder(s.length)
            var i = 0
            while (i < s.length) {
                if (s[i] == '\\' && i + 1 < s.length) { out.append(if (s[i + 1] == 'n') '\n' else s[i + 1]); i += 2 } else out.append(s[i++])
            }
            return out.toString()
        }
    }
}

/** The program as a process of its own; its lines are its output. */
class ExpertProgram(private val command: List<String>, private val log: (String) -> Unit = {}) {
    @Volatile private var process: Process? = null

    @Synchronized
    fun connect(): ChipLink {
        stop()
        val p = ProcessBuilder(command).start()
        process = p
        thread(name = "rick-26b-log", isDaemon = true) { runCatching { p.errorStream.bufferedReader().forEachLine(log) } }
        val input = p.inputStream.bufferedReader()
        val output = p.outputStream
        return object : ChipLink {
            override fun send(line: String) = synchronized(output) { output.write("$line\n".toByteArray()); output.flush() }
            override fun line(): String? = input.readLine()
            override fun close() = p.destroyForcibly().let {}
        }
    }

    @Synchronized
    fun stop() {
        val p = process ?: return
        process = null
        p.destroyForcibly()
        // Its memory is back when it is gone.
        p.waitFor()
    }
}
