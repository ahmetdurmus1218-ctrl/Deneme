package io.github.ahmetdurmus1218.jarvis.core.chat

import io.github.ahmetdurmus1218.jarvis.core.text.Abbreviations
import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.GenerationConfig
import io.github.ahmetdurmus1218.jarvis.core.llm.LlmEngine
import io.github.ahmetdurmus1218.jarvis.core.llm.Role
import io.github.ahmetdurmus1218.jarvis.core.llm.ThinkStripper
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A long chat squeezed for the model (D103), as Claude does: the latest [KEEP] exchanges are read as
 * they are, everything before them as a few lines of summary. The screen keeps every exchange; only
 * what the model reads each time is shortened, so a long chat stays fast and fits a phone's memory.
 *
 * The summary is written by the local model once Rick is idle; without one (or if it fails) it is put
 * together from the exchanges themselves: what was asked and the first sentence of each answer.
 */
object ChatCompactor {
    /** Exchanges the model always reads word for word. */
    const val KEEP = 4

    /** Exchanges waiting outside [KEEP] before a new summary is made. */
    const val TRIGGER = 6

    /** Longest summary, in characters (about 300 tokens). */
    const val MAX_CHARS = 1_400

    /** Longest wait for the model. */
    const val MODEL_TIMEOUT_MS = 90_000L

    /** Past this many characters only the last [KEEP] exchanges are read: a long paste must not fill the window again and again. */
    const val WINDOW_CHARS = 5_000

    /**
     * Where the exchanges the model reads begin, of [lengths] (each one's characters). It moves in steps of [TRIGGER], like the
     * summary, so the exchanges the brain has already read stay the same from one question to the next (D143: with a start that
     * moved every time, the first sentence came after 7 s instead of 4.5 s on a processor) and none is lost between the two.
     */
    fun windowStart(lengths: List<Int>): Int {
        val n = lengths.size
        val start = if (n < KEEP + TRIGGER) 0 else (n - KEEP) / TRIGGER * TRIGGER
        return if (lengths.drop(start).sum() <= WINDOW_CHARS) start else (n - KEEP).coerceAtLeast(0)
    }

    /** Whether [chat] has enough unsummarised older exchanges for a new summary. */
    fun needs(chat: SavedChat): Boolean = chat.turns.size - KEEP - chat.summarized >= TRIGGER

    /** The exchanges a new summary must add: from the last summary up to the kept ones. */
    fun pending(chat: SavedChat): List<SavedTurn> {
        val from = chat.summarized.coerceIn(0, chat.turns.size)
        val to = (chat.turns.size - KEEP).coerceAtLeast(from)
        return chat.turns.subList(from, to)
    }

    /** [chat] with its summary brought up to the kept exchanges. */
    suspend fun compact(chat: SavedChat, model: LlmEngine?): SavedChat {
        if (!needs(chat)) return chat
        val add = pending(chat)
        val summary = model?.let { byModel(it, chat.summary, add) } ?: byRules(chat.summary, add)
        return chat.copy(summary = summary, summarized = chat.turns.size - KEEP)
    }

    /** The summary from the exchanges themselves (no model): one line each, newest kept when too long. */
    fun byRules(previous: String, turns: List<SavedTurn>): String {
        val lines = previous.lines().map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
        for (t in turns) {
            val asked = t.user.trim().dropWhile { !it.isLetterOrDigit() }.let { clip(it, 90) }
            val said = firstSentence(t.said).let { clip(it, 140) }
            val made = when {
                t.drawing != null -> " (çizildi)"
                t.made.isNotEmpty() -> " (yapıldı: ${t.made.joinToString(", ") { it.name }})"
                else -> ""
            }
            lines += if (said.isBlank()) "• Kullanıcı: $asked$made" else "• Kullanıcı: $asked → Rick: $said$made"
        }
        while (lines.joinToString("\n").length > MAX_CHARS && lines.size > 1) lines.removeAt(0)
        return lines.joinToString("\n").take(MAX_CHARS)
    }

    /** The model's summary, or null when it gives nothing usable (then [byRules] is used). */
    suspend fun byModel(model: LlmEngine, previous: String, turns: List<SavedTurn>): String? {
        val text = buildString {
            if (previous.isNotBlank()) {
                appendLine("Önceki özet:")
                appendLine(previous)
                appendLine()
            }
            appendLine("Yeni konuşmalar:")
            for (t in turns) {
                appendLine("Kullanıcı: ${clip(t.user, 400)}")
                if (t.said.isNotBlank()) appendLine("Rick: ${clip(t.said, 500)}")
                if (t.drawing != null) appendLine("(Rick bir resim çizdi)")
                if (t.made.isNotEmpty()) appendLine("(Rick dosya yaptı: ${t.made.joinToString(", ") { it.name }})")
            }
        }
        val messages = listOf(
            ChatMessage(Role.SYSTEM, PROMPT),
            ChatMessage(Role.USER, text),
        )
        val out = withTimeoutOrNull(MODEL_TIMEOUT_MS) {
            runCatching {
                val strip = ThinkStripper()
                val sb = StringBuilder()
                model.stream(messages, GenerationConfig(maxTokens = 400, temperature = 0.2f)).collect { sb.append(strip.feed(it)) }
                sb.toString()
            }.getOrNull()
        } ?: return null
        val clean = out.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("```") && !it.startsWith("{") }
            .joinToString("\n").trim()
        // Too short, or the model answered the conversation instead of summarising it.
        if (clean.length < 20 || clean.startsWith("Elbette") || clean.startsWith("Tabii")) return null
        return clean.take(MAX_CHARS)
    }

    /** The summary as the model reads it, before the kept exchanges. */
    fun asContext(summary: String): String = "Bu sohbetin önceki kısmının özeti (ayrıntısı ekranda duruyor):\n$summary"

    const val PROMPT = "Aşağıdaki konuşmayı en çok 10 kısa madde halinde Türkçe özetle. Her madde \"• \" ile başlasın. " +
        "Konuşulan konuları, kullanıcının istediklerini, verilen kararları, yapılan işleri (çizim, dosya, kod) ve " +
        "akılda tutulması gereken sayıları, adları yaz. Önceki özet varsa onu da koru, yinelenenleri birleştir. " +
        "Yalnız özeti yaz; soru sorma, cevap verme, yorum ekleme."

    private fun firstSentence(text: String): String {
        val t = text.trim()
        val end = Regex("[.!?](\\s|$)").find(Abbreviations.mask(t))?.range?.first ?: return t
        return t.take(end + 1)
    }

    private fun clip(text: String, max: Int): String = if (text.length <= max) text else text.take(max - 1).trimEnd() + "…"
}
