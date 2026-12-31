package io.github.ahmetdurmus1218.jarvis.core.llm

/**
 * A chat as Qwen4 reads it (the model's own chat_template), in token numbers (D169). Control words are put in by number,
 * so no text from the user, a page or a tool can ever pretend to be one.
 */
object Qwen4Talk {
    /** [shared]: how many of the first [ids] are the same in every chat (Rick's fixed instructions). */
    class Prompt(val ids: IntArray, val shared: Int)

    /** How hard the model is told to think; the words are the template's own. */
    fun effort(config: GenerationConfig): String = when {
        !config.thinking -> "off"
        config.thinkBudget in 0..ThinkPlan.MEDIUM_CAP -> "low"
        else -> "high"
    }

    /** [system] and [history] as the start of a chat, up to where the next message begins. */
    fun start(words: Qwen4Words, system: String?, history: List<ChatMessage>, effort: String): Prompt {
        val out = Ids(2048)
        message(words, out, "system", "Reasoning effort is set to $effort.")
        if (!system.isNullOrBlank()) message(words, out, "system", system)
        val shared = out.size
        for (m in history) {
            when (m.role) {
                Role.SYSTEM -> message(words, out, "system", m.content)
                Role.USER, Role.TOOL -> message(words, out, "user", m.content)
                Role.ASSISTANT -> {
                    open(words, out, "assistant")
                    out.add(Qwen4Words.THINK)
                    out.add(Qwen4Words.THINK_END)
                    out.add(words.encode(m.content.trim()))
                    close(words, out)
                }
            }
        }
        return Prompt(out.toArray(), shared)
    }

    /** The new message [text], and the place where the model goes on: thinking first, or answering at once. */
    fun ask(words: Qwen4Words, text: String, thinking: Boolean): IntArray {
        val out = Ids(256)
        message(words, out, "user", text)
        open(words, out, "assistant")
        out.add(Qwen4Words.THINK)
        if (!thinking) out.add(Qwen4Words.THINK_END)
        return out.toArray()
    }

    /** What comes behind the model's own words when its message is over. */
    fun closing(words: Qwen4Words): IntArray = Ids(4).also { close(words, it) }.toArray()

    private fun open(words: Qwen4Words, out: Ids, role: String) {
        out.add(Qwen4Words.IM_START)
        out.add(words.encode("$role\n"))
    }

    private fun close(words: Qwen4Words, out: Ids) {
        out.add(Qwen4Words.IM_END)
        out.add(words.encode("\n"))
    }

    private fun message(words: Qwen4Words, out: Ids, role: String, text: String) {
        open(words, out, role)
        out.add(words.encode(text))
        close(words, out)
    }
}

/** What the model writes: its thoughts stay inside, the answer comes out as text (D169). */
class Qwen4Reply(words: Qwen4Words, thinking: Boolean) {
    private val decoder = words.Decoder()
    /** Still thinking. */
    var thinks = thinking
        private set
    private var started = false
    /** Everything it wrote, as numbers, without the sign that ends its message. */
    val ids = Ids(256)
    var thoughts = 0
        private set
    var answered = 0
        private set

    /** The next words; returns the new text of the answer ("" while it thinks). */
    fun add(some: IntArray): String {
        val out = StringBuilder()
        for (id in some) {
            if (id == Qwen4Words.IM_END || id == Qwen4Words.END_OF_TEXT) break
            ids.add(id)
            if (thinks) {
                thoughts++
                if (id == Qwen4Words.THINK_END) thinks = false
                continue
            }
            answered++
            out.append(decoder.add(id))
        }
        return clean(out.toString())
    }

    /** The thinking is ended from outside (its limit is reached): the answer begins now. */
    fun endThinking() {
        if (!thinks) return
        thinks = false
        ids.add(Qwen4Words.THINK_END)
    }

    fun end(): String = clean(if (thinks) "" else decoder.end())

    // The model puts empty lines between its thoughts and the answer.
    private fun clean(text: String): String {
        if (started) return text
        val t = text.trimStart()
        if (t.isNotEmpty()) started = true
        return t
    }
}

/** The lines between Rick and the chip's engine (its own protocol, D169). */
object ChipLines {
    /** The engine's own words for what went wrong, as the user may read them. */
    fun turkish(why: String): String = when {
        "stopped in the middle" in why -> "Çipin motoru cevabın ortasında durdu; bir sonraki soruda yeniden başlar"
        "could not start" in why || "memory" in why -> "Model açılamadı; telefonda yeterli boş bellek olmayabilir"
        "chip library" in why -> "Telefonun çip kitaplığı açılmadı; bir sistem güncellemesi onu değiştirmiş olabilir"
        "there is room for" in why -> "Metin bu beynin penceresine sığmıyor"
        else -> "Çipin motoru cevap veremedi ($why)"
    }

    sealed interface Line {
        /** The model is being loaded: so many seconds so far, and what it usually takes. */
        data class Load(val seconds: Int, val usual: Int) : Line
        data class Read(val done: Int, val total: Int) : Line
        class Words(val ids: IntArray) : Line
        /** [reason]: stop, length, loop or stopped. */
        data class Done(val reason: String) : Line
        data class Fail(val why: String) : Line
        data object Other : Line
    }

    fun parse(line: String): Line {
        val what = line.substringBefore(' ')
        val rest = line.substringAfter(' ', "")
        fun two(): Pair<Int, Int>? {
            val n = rest.trim().split(' ').map { it.toIntOrNull() ?: return null }
            return if (n.size == 2) n[0] to n[1] else null
        }
        return when (what) {
            "LOAD" -> two()?.let { Line.Load(it.first, it.second) } ?: Line.Other
            "READ" -> two()?.let { Line.Read(it.first, it.second) } ?: Line.Other
            "WORDS" -> Line.Words(rest.trim().split(' ').mapNotNull { it.toIntOrNull() }.toIntArray())
            "DONE" -> Line.Done(rest.trim().substringBefore(' '))
            "FAIL" -> Line.Fail(rest.trim())
            else -> Line.Other
        }
    }

    /** How words are drawn: the makers' values, but never wilder than the caller asked. */
    fun taste(config: GenerationConfig): String {
        val most = if (config.thinking) 1.0f else 0.7f
        val t = minOf(most, config.temperature).coerceAtLeast(0f)
        // Written by hand: "%.2f" would give a comma on a Turkish phone.
        val hundredths = (t * 100 + 0.5f).toInt()
        return "t=${hundredths / 100}.${(hundredths % 100).toString().padStart(2, '0')} p=${if (config.thinking) "0.95" else "0.8"} k=20"
    }

    fun ask(most: Int, shared: Int, taste: String, ids: IntArray): String = buildString(ids.size * 7 + 64) {
        append("GEN ").append(taste).append(' ').append(most).append(' ').append(shared)
        for (id in ids) append(' ').append(id)
    }
}
