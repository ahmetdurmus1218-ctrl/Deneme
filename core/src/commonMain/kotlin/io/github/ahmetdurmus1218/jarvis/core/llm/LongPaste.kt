package io.github.ahmetdurmus1218.jarvis.core.llm

/**
 * A text pasted into the chat that is longer than the brain can read in reasonable time (D143). Measured: 45,000 tokens in one
 * message kept a processor busy for eight minutes; Rick gave up after 40 s and said the brain does not answer.
 */
object LongPaste {
    /** About eight pages: a processor without a card reads them in two to three minutes (measured: 58 to 96 tokens a second). */
    const val MAX_CHARS = 24_000

    private const val GAP = "\n\n[… metnin ortası çıkarıldı …]\n\n"

    /** What was cut from a message: [read] of [total] characters are given to the brain. */
    data class Fitted(val text: String, val total: Int, val read: Int) {
        val cut: Boolean get() = read < total
        val note: String get() = "Not: Metin çok uzun (${total / 1000} bin karakter). Başını ve sonunu, toplam ${read / 1000} bin karakterini okudum; ortasını okumadım. " +
            "Tamamı için metni bir belge olarak ekleyin."
    }

    /** Nearly half the window: the rest is Rick's instructions, the chat and the answer. */
    fun limit(contextTokens: Int): Int = minOf(MAX_CHARS, contextTokens * 3 * 45 / 100)

    /** The start and the end of [text], where the request and the conclusion usually are. */
    fun fit(text: String, contextTokens: Int): Fitted {
        val max = limit(contextTokens)
        if (text.length <= max) return Fitted(text, text.length, text.length)
        val room = max - GAP.length
        val head = room * 2 / 3
        val tail = room - head
        return Fitted(text.take(head) + GAP + text.takeLast(tail), text.length, room)
    }

    /** An earlier message as history: a long one only by its start, since every question would read it again. */
    fun inHistory(text: String, contextTokens: Int): String {
        val max = minOf(4_000, contextTokens / 3)
        return if (text.length <= max) text else text.take(max) + " […]"
    }
}
