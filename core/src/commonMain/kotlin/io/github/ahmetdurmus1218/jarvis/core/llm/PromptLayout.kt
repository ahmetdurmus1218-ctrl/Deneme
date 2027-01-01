package io.github.ahmetdurmus1218.jarvis.core.llm

/**
 * Where each part of the prompt goes, for speed. A local model reads (prefills) every token it is
 * given before it can say the first word; on a phone that is tens of seconds for Rick's ~1,500-token
 * instructions plus the conversation. Engines can keep what they have read (the KV cache) and read
 * only what is new, but only while the start of the prompt stays exactly the same.
 *
 * The system prompt has a fixed part (who Rick is, the answer format, the tools) and a part that
 * changes every turn (the time, memory, how long to answer), which starts with [DYNAMIC_MARK]. Left in
 * the system prompt, the changing part spoils everything after it, so the whole conversation is read
 * again each turn. [split] moves it into the newest user message instead: the fixed part and the
 * earlier turns then stay as they were and only the new message is read.
 */
object PromptLayout {
    const val DYNAMIC_MARK = "--- DURUM ---"
    private const val MESSAGE_MARK = "--- MESAJ ---"

    /**
     * [system]: the fixed instructions. [history]: earlier messages (no system message), exactly as the
     * app passed them. [last]: the newest message as passed (for bookkeeping). [send]: what is actually
     * sent for it, with the changing part in front when it is the user's message.
     */
    data class Turn(val system: String?, val history: List<ChatMessage>, val last: ChatMessage?, val send: String)

    fun split(messages: List<ChatMessage>): Turn {
        val systemText = messages.firstOrNull { it.role == Role.SYSTEM }?.content
        val at = systemText?.indexOf(DYNAMIC_MARK) ?: -1
        val fixed = if (at >= 0) systemText!!.substring(0, at).trimEnd() else systemText
        val dynamic = if (at >= 0) systemText!!.substring(at).trim() else null
        val rest = messages.filter { it.role != Role.SYSTEM }
        val last = rest.lastOrNull()
        val send = when {
            last == null -> dynamic.orEmpty()
            dynamic != null && last.role == Role.USER -> "$dynamic\n\n$MESSAGE_MARK\n${last.content}"
            else -> last.content
        }
        return Turn(fixed, rest.dropLast(1), last, send)
    }

    /** The same messages re-laid for an engine that takes a plain list (llama-server): system fixed, changing part in the last user message. */
    fun relayout(messages: List<ChatMessage>): List<ChatMessage> {
        val t = split(messages)
        val last = t.last ?: return messages
        return listOfNotNull(t.system?.let { ChatMessage(Role.SYSTEM, it) }) + t.history + last.copy(content = t.send)
    }
}

/**
 * Bookkeeping for an engine that keeps one live conversation between questions (LiteRT-LM on the
 * phone): whether the next request only adds a message to what the live conversation already holds,
 * so it can be sent as is, or whether a new conversation has to be started.
 */
class ConversationTracker(private val limit: () -> Int = { MAX_CHARS }) {
    constructor(maxChars: Int) : this({ maxChars })

    private var system: String? = null
    private val sent = mutableListOf<String>()
    private var chars = 0
    private var live = false

    /**
     * True when the live conversation was started with [system] and already holds every non-model message of
     * [history] (for an empty [history]: it holds nothing at all, i.e. it was only primed).
     */
    fun canContinue(system: String?, history: List<ChatMessage>): Boolean {
        if (!live || system != this.system || chars > limit()) return false
        val asked = history.filter { it.role != Role.ASSISTANT }.map { it.content }
        // A fresh chat goes on only in a conversation that holds nothing yet: one prepared by prime() for it.
        if (asked.isEmpty()) return history.isEmpty() && sent.isEmpty()
        return asked.size <= sent.size && sent.takeLast(asked.size) == asked
    }

    /** A new conversation was started with [system] and [history] as its first messages. */
    fun started(system: String?, history: List<ChatMessage>) {
        this.system = system
        sent.clear()
        sent += history.filter { it.role != Role.ASSISTANT }.map { it.content }
        chars = (system?.length ?: 0) + history.sumOf { it.content.length }
        live = true
    }

    /** [message] (as the app passed it) was sent in full and the model answered with [reply]. */
    fun completed(message: String, sentText: String, reply: String) {
        sent += message
        chars += sentText.length + reply.length
    }

    /** So many more letters are in the live conversation. */
    fun grew(by: Int) { chars += by }

    /** The live conversation's state is unknown (cancelled, failed, closed): start a new one next time. */
    fun reset() {
        live = false
        system = null
        sent.clear()
        chars = 0
    }

    companion object {
        /** ≈ 3,000 tokens of Turkish: past this the conversation is started again from the app's recent history. */
        const val MAX_CHARS = 10_000

        /** The character limit for an engine holding [tokens]: ~3 characters a token, 60% for the conversation. */
        fun charsFor(tokens: Int): Int = maxOf(MAX_CHARS, tokens * 3 * 6 / 10)
    }
}
