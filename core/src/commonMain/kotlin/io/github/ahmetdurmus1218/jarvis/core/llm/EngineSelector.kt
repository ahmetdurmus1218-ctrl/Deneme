package io.github.ahmetdurmus1218.jarvis.core.llm

import kotlinx.coroutines.flow.Flow

/**
 * Picks the engine for every request: the platform's real model when one is installed and
 * loadable, otherwise the mock. The choice is re-evaluated per request, so a model installed by
 * the wizard is used from the next question on, without restarting the app.
 */
class EngineSelector(
    private val fallback: LlmEngine,
    /** Measured speeds of the real brains (D136): only answers without thinking, at least [MIN_CHUNKS] pieces. */
    private val onSpeed: ((SpeedSample) -> Unit)? = null,
    private val pick: () -> LlmEngine?,
) : LlmEngine {
    val current: LlmEngine get() = pick() ?: fallback

    override val id: String get() = current.id

    override val brainId: String? get() = current.brainId

    override val stats get() = current.stats
    override val backend: String? get() = current.backend

    override val slow: Boolean get() = current.slow

    override val fallbackReason: String? get() = current.fallbackReason

    override val speedVariant: String? get() = current.speedVariant

    override fun release() = current.release()

    override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> {
        val e = current
        val brain = e.brainId
        if (onSpeed == null || brain == null || config.thinking) return e.stream(messages, config)
        val cold = e.preparing() != null
        val variant = e.speedVariant
        return kotlinx.coroutines.flow.flow {
            val start = kotlin.time.TimeSource.Monotonic.markNow()
            var first: kotlin.time.Duration? = null
            var pieces = 0
            e.stream(messages, config).collect {
                // An empty piece only says that the brain is still reading.
                if (it.isNotEmpty()) {
                    if (first == null) first = start.elapsedNow()
                    pieces++
                }
                emit(it)
            }
            // Another brain may have stepped in (D169): its speed is not this one's.
            if (e.brainId == brain) SpeedSample.of(brain, variant, first, start.elapsedNow(), pieces, cold)?.let { onSpeed.invoke(it) }
        }
    }

    override fun warmUp() = current.warmUp()

    override fun prime(system: String, history: List<ChatMessage>, config: GenerationConfig) = current.prime(system, history, config)

    override fun preparing(): String? = current.preparing()

    override fun loadingModel(): Boolean = current.loadingModel()

    override fun contextTokens(): Int = current.contextTokens()

    /** The current model if it can see images right now (vision part installed and loaded). */
    val vision: VisionLlm? get() = (current as? VisionLlm)?.takeIf { it.canSee() }
}

/** One answer's timing (D136). [coldMs]: the brain had to be loaded first, so the wait was the load. */
data class SpeedSample(val brainId: String, val variant: String?, val firstMs: Long, val tokensPerSec: Double, val coldMs: Long?) {
    companion object {
        const val MIN_CHUNKS = 8

        fun of(brain: String, variant: String?, first: kotlin.time.Duration?, total: kotlin.time.Duration, pieces: Int, cold: Boolean): SpeedSample? {
            val f = first ?: return null
            if (pieces < MIN_CHUNKS) return null
            val writing = (total - f).inWholeMilliseconds
            if (writing < 50) return null
            val tps = (pieces - 1) * 1000.0 / writing
            return SpeedSample(brain, variant, if (cold) 0 else f.inWholeMilliseconds, tps, if (cold) f.inWholeMilliseconds else null)
        }
    }
}

/**
 * A model that also takes an image (Gemma 4 through LiteRT-LM on the phone; a GGUF model with its
 * vision projector through llama-server on the PC). The image never leaves the device.
 */
interface VisionLlm {
    /** True when the vision part is available (e.g. the projector file is installed). */
    fun canSee(): Boolean
    /** [messages] ends with the user's question; [jpeg] is the picture it is about. */
    fun streamWithImage(messages: List<ChatMessage>, jpeg: ByteArray, config: GenerationConfig): Flow<String>
    /** True when the model also hears sound by itself (Gemma 4 on the phone, D81). */
    fun canHear(): Boolean = false
    /**
     * A question about a picture and/or a sound ([wav]: mono 16-bit WAV, at most 30 s). A model that
     * cannot hear gets the picture only; the sound then reaches it as a transcript in the question.
     */
    fun streamWithMedia(messages: List<ChatMessage>, jpeg: ByteArray?, wav: ByteArray?, config: GenerationConfig): Flow<String> =
        streamWithImage(messages, jpeg ?: error("no picture"), config)
}

/**
 * Turns a stream that may resend the whole text so far into a stream of new text only. The style
 * is decided once, on the second chunk, so a delta that happens to repeat earlier text later in
 * the answer is never mistaken for a resend.
 */
class DeltaTracker {
    private var previous: String? = null
    private var decided = false
    private var incremental = false

    fun next(chunk: String): String {
        if (chunk.isEmpty() || incremental) return chunk
        val prefix = previous
        if (prefix == null) {
            previous = chunk
            return chunk
        }
        if (!decided) {
            decided = true
            incremental = chunk.length <= prefix.length || !chunk.startsWith(prefix)
        }
        previous = if (incremental) null else chunk
        return if (!incremental && chunk.startsWith(prefix)) chunk.substring(prefix.length) else chunk
    }
}
