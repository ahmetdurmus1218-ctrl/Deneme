package io.github.ahmetdurmus1218.jarvis.core.llm

import kotlinx.coroutines.flow.Flow

data class InferenceStats(val tokensPerSec: Double? = null, val reused: Boolean? = null,
                          val loadMs: Long? = null, val inputTokens: Int? = null,
                          val outputTokens: Int? = null, val readSeconds: Double? = null,
                          val reusedTokens: Int? = null, val probe: String? = null)

enum class Role { SYSTEM, USER, ASSISTANT, TOOL }

data class ChatMessage(val role: Role, val content: String, val toolName: String? = null)

data class GenerationConfig(
    val maxTokens: Int = 512,
    val thinking: Boolean = false,
    val temperature: Float = 0.6f,
    /**
     * At most this many thinking tokens before the answer starts (D136); -1: no limit. Measured on the pinned
     * llama.cpp: unlimited thinking on a small sum used 1,500 tokens and gave no answer, 64 gave the right one.
     */
    val thinkBudget: Int = -1,
)

/** A local LLM backend (LiteRT-LM on Android, llama-server on Windows, or the mock). */
interface LlmEngine {
    /** Short identifier shown in the UI, e.g. "mock", "gemma-4-e4b". */
    val id: String

    /** Streams raw text tokens of the assistant reply. Thinking text must not be emitted. */
    fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String>

    /** Starts loading the model in the background so the first question does not wait for it. */
    fun warmUp() {}

    /**
     * Loads the model and lets it read Rick's fixed instructions ([system]) and the chat so far ([history]) in
     * the background, so the next question only reads the new message (on a phone the first answer otherwise
     * waited for both). [config] is what the next question will use; engines without a kept conversation ignore it.
     */
    fun prime(system: String, history: List<ChatMessage>, config: GenerationConfig = GenerationConfig()) = warmUp()

    /** What the engine does before it can answer, in the user's words ([LOADING], "Talimatlarımı okuyorum…"); null: ready. */
    fun preparing(): String? = null

    /** The model itself is being loaded into memory (not yet reading): this time does not count against the first word (D137). */
    fun loadingModel(): Boolean = preparing() == LOADING

    /**
     * How many tokens the engine holds at once (prompt plus answer). Long documents are read in windows
     * of this size by [io.github.ahmetdurmus1218.jarvis.core.knowledge.LongReader]; the safe default is small.
     */
    fun contextTokens(): Int = 4096

    /** The locked brain this engine runs (its models.lock.json id), for the measured speeds (D136); null: none. */
    val brainId: String? get() = null

    /** A way of running the same brain that may change its speed ("yardimci": with its drafter file); null: plain. */
    val speedVariant: String? get() = null
    /** Temporary 26B trial. Release the engine in finally to restore its usual settings. */
    suspend fun probeExpert(threads: Int, ahead: Boolean, hintMiB: Int): Boolean = false
    val stats: InferenceStats? get() = null

    /** It reads and writes so slowly that Rick asks it nothing beside the user's own questions (the 26B on a phone, D176). */
    val slow: Boolean get() = false

    /** Where the model runs now ("GPU", "CPU"); null: not loaded or not known. Shown in Hız Geçmişi. */
    val backend: String? get() = null

    /** Why it runs on the CPU although the GPU was tried first (the GPU's own error, short); null: no fall back. */
    val fallbackReason: String? get() = null

    /** Lets go of the model's memory now (the brain was put aside, D136); the next question loads it again. */
    fun release() {}

    companion object {
        /** What [preparing] says while the model is loaded into memory. */
        const val LOADING = "Beyin belleğe yükleniyor…"
    }
}

/** Removes a leading <think>…</think> block from a token stream (models that inline reasoning). */
class ThinkStripper {
    private val pending = StringBuilder()
    private var state = 0 // 0 = undecided, 1 = inside think, 2 = passthrough

    fun feed(chunk: String): String {
        if (state == 2) return chunk
        pending.append(chunk)
        val s = pending.toString()
        if (state == 0) {
            val trimmed = s.trimStart()
            if (trimmed.length < OPEN.length && OPEN.startsWith(trimmed)) return ""
            if (!trimmed.startsWith(OPEN)) {
                state = 2
                pending.clear()
                return s
            }
            state = 1
        }
        val end = s.indexOf(CLOSE)
        if (end < 0) return ""
        state = 2
        pending.clear()
        return s.substring(end + CLOSE.length)
    }

    private companion object {
        const val OPEN = "<think>"
        const val CLOSE = "</think>"
    }
}
