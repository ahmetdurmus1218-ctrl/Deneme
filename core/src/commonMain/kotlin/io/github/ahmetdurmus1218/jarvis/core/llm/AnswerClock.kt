package io.github.ahmetdurmus1218.jarvis.core.llm

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch

/** The brain's own process ended while it was writing (D143); it starts again with the next request. */
class BrainStopped(cause: Throwable? = null) : Exception("beyin cevap verirken kapandı; bir sonraki soruda yeniden başlar", cause)

/** The brain gave no sign of life in time (D137); [stage] says where it stopped, [limitMs] how long Rick waited. */
class AnswerStalled(val stage: Stage, val limitMs: Long) : Exception("model ${stage.name.lowercase()} ${limitMs / 1000} sn") {
    enum class Stage {
        /** Loading the model into memory took longer than [AnswerClock.LOAD_MS]. */
        LOAD,
        /** Loaded, but no first word within the limit. */
        FIRST,
        /** It started writing, then stopped. */
        GAP,
    }
}

/**
 * Watches one answer so Rick never waits in silence for ever (D137, the user: a 12B "naber" waited minutes
 * with no answer). Three limits: loading the model may take [LOAD_MS] (12B alone took ~32 s on the user's
 * phone); after it is loaded the first word must come within [FIRST_MS], and once it writes, no pause may
 * be longer than [GAP_MS]. The load time does not count against the first word.
 *
 * With thinking on, a phone engine says nothing at all while the brain thinks, so the first word gets
 * [THINKING_FIRST_MS] there: 40 s would cut off every hard question on "Yüksek".
 *
 * An empty piece is a sign of life: the brain is still reading a long message (D143). The PC's brain sends one after each
 * part it has read, so a slow computer that reads two Wikipedia pages for a minute is not taken for a dead one. It may
 * read for [READING_MS] at most.
 *
 * The answer is read in a scope of its own: a native load that cannot be interrupted does not keep Rick
 * waiting after the limit; it finishes in the background and the next question uses it.
 */
object AnswerClock {
    const val LOAD_MS = 90_000L
    const val FIRST_MS = 40_000L
    const val THINKING_FIRST_MS = 120_000L
    /** A brain that says all the time what it is doing and needs minutes for a hard question (D176). */
    const val SLOW_FIRST_MS = 600_000L
    const val GAP_MS = 40_000L
    const val READING_MS = 240_000L
    const val TICK_MS = 250L

    /** The first word's limit; what is sent beyond the first [FREE_CHARS] (found pages, a long paste) gets the time to read it (about 33 tokens a second), five minutes at most. */
    fun firstLimit(config: GenerationConfig, chars: Int = 0): Long =
        ((if (config.thinking) THINKING_FIRST_MS else FIRST_MS) + (chars - FREE_CHARS).coerceAtLeast(0) * 1000L / CHARS_A_SECOND).coerceAtMost(MAX_FIRST_MS)

    private const val FREE_CHARS = 3_000
    private const val CHARS_A_SECOND = 100
    private const val MAX_FIRST_MS = 300_000L

    private sealed interface Event {
        class Piece(val text: String) : Event
        data object Tick : Event
        class Done(val error: Throwable?) : Event
    }

    fun watch(
        source: Flow<String>,
        loading: () -> Boolean,
        firstMs: Long = FIRST_MS,
        loadMs: Long = LOAD_MS,
        gapMs: Long = GAP_MS,
        tickMs: Long = TICK_MS,
    ): Flow<String> = flow {
        val events = Channel<Event>(Channel.UNLIMITED)
        val scope = CoroutineScope(currentCoroutineContext().minusKey(Job) + SupervisorJob())
        scope.launch {
            try {
                source.collect { events.send(Event.Piece(it)) }
                events.send(Event.Done(null))
            } catch (t: Throwable) {
                if (t !is CancellationException) events.send(Event.Done(t))
            }
        }
        scope.launch { while (true) { delay(tickMs); events.send(Event.Tick) } }
        var loadWaited = 0L
        var waited = 0L
        var reading = 0L
        var seen = false
        try {
            while (true) {
                when (val e = events.receive()) {
                    is Event.Piece -> {
                        waited = 0
                        if (e.text.isNotEmpty()) { seen = true; emit(e.text) }
                    }
                    is Event.Done -> { e.error?.let { throw it }; return@flow }
                    Event.Tick -> when {
                        !seen && loading() -> {
                            loadWaited += tickMs
                            if (loadWaited >= loadMs) throw AnswerStalled(AnswerStalled.Stage.LOAD, loadMs)
                        }
                        else -> {
                            waited += tickMs
                            if (!seen) reading += tickMs
                            val limit = if (seen) gapMs else firstMs
                            if (waited >= limit) throw AnswerStalled(if (seen) AnswerStalled.Stage.GAP else AnswerStalled.Stage.FIRST, limit)
                            if (!seen && reading >= maxOf(READING_MS, firstMs)) throw AnswerStalled(AnswerStalled.Stage.FIRST, reading)
                        }
                    }
                }
            }
        } finally {
            scope.cancel()
            events.close()
        }
    }

    /** What Rick says when [e] stopped the answer: honest, and how to go on. */
    fun say(e: AnswerStalled): String {
        val wait = if (e.limitMs >= 120_000) "${e.limitMs / 60_000} dakikadır" else "${e.limitMs / 1000} saniyedir"
        val smaller = "\"Küçük beyne geç\" derseniz daha hafif bir beyinle daha hızlı cevap veririm."
        return when (e.stage) {
            AnswerStalled.Stage.LOAD -> "Model bir buçuk dakikada açılamadı, bu yüzden şu an cevap veremiyorum. $smaller"
            AnswerStalled.Stage.FIRST -> "Model $wait cevap vermiyor, şu an bu beyinle cevap veremiyorum. $smaller"
            AnswerStalled.Stage.GAP -> "Model cevabı yazarken ${e.limitMs / 1000} saniye durdu, cevabı tamamlayamadım. $smaller"
        }
    }
}
