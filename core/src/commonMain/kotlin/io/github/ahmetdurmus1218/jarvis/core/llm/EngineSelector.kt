package io.github.ahmetdurmus1218.jarvis.core.llm

import kotlinx.coroutines.flow.Flow

/**
 * Picks the engine for every request: the platform's real model when one is installed and
 * loadable, otherwise the mock. The choice is re-evaluated per request, so a model installed by
 * the wizard is used from the next question on, without restarting the app.
 */
class EngineSelector(
    private val fallback: LlmEngine,
    private val pick: () -> LlmEngine?,
) : LlmEngine {
    val current: LlmEngine get() = pick() ?: fallback

    override val id: String get() = current.id

    override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> = current.stream(messages, config)

    override fun warmUp() = current.warmUp()

    override fun prime(system: String, history: List<ChatMessage>, config: GenerationConfig) = current.prime(system, history, config)

    override fun preparing(): String? = current.preparing()

    override fun contextTokens(): Int = current.contextTokens()

    /** The current model if it can see images right now (vision part installed and loaded). */
    val vision: VisionLlm? get() = (current as? VisionLlm)?.takeIf { it.canSee() }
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
