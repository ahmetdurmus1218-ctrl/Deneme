package io.github.ahmetdurmus1218.jarvis.core.chat

import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.Role
import io.github.ahmetdurmus1218.jarvis.core.scene.Reply
import io.github.ahmetdurmus1218.jarvis.core.scene.SceneJson
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish

/**
 * "Birincisini biraz aç" after a list (D143). The small brain asked back which one was meant although the list stood in the
 * conversation, so the item is found here and put next to the question. Nothing is guessed: without a list in the last
 * answer, or without that many items, the question stays as it was.
 */
object PickedItem {
    private const val MAX_WORDS = 9
    private const val MAX_ITEM = 220
    // "1. Koşu", "**1. Koşu**", "### 1) Koşu"; and a plain bullet.
    private val NUMBER_ITEM = Regex("^(\\s*)(?:#+\\s*)?(?:\\*\\*)?\\d{1,2}[.)]\\s+(.+)$")
    private val BULLET_ITEM = Regex("^(\\s*)[-*•]\\s+(.+)$")
    private val ORDINALS = listOf("birinci|ilk", "ikinci", "ucuncu", "dorduncu", "besinci", "altinci", "yedinci", "sekizinci")
    // "ilki", "ilkini", "birincisi", "birinci maddeyi", "2. madde", "sonuncusunu". A bare "ilk" is mostly no pick ("ilk insan kimdi").
    private val PICKS = ORDINALS.map { o ->
        Regex("\\b(?:$o)(?:(?:si|su|i)(?:n[iaeu]n?|nd[ae]n?|yle|yla)?|y[iuae]|\\s+(?:madde|oneri|secenek|fikir|adim|olan)\\w*)\\b")
    }
    private val NUMBERED = Regex("\\b(\\d{1,2})[.']?\\s*(?:nci|inci|uncu)?\\s*(?:madde|oneri|secenek|fikir|adim)\\w*")
    private val LAST = Regex("\\b(?:sonuncu\\w*|son\\s+(?:madde|oneri|secenek|fikir|adim)\\w*)\\b")

    /** The item [question] points at in the last answer of [history], or null. */
    fun of(question: String, history: List<ChatMessage>): String? {
        if (question.trim().split(Regex("\\s+")).size > MAX_WORDS) return null
        val folded = Turkish.normalize(question)
        val index = PICKS.indexOfFirst { it.containsMatchIn(folded) }.takeIf { it >= 0 }
            ?: NUMBERED.find(folded)?.groupValues?.get(1)?.toIntOrNull()?.minus(1)
            ?: if (LAST.containsMatchIn(folded)) Int.MAX_VALUE else return null
        val last = history.lastOrNull { it.role == Role.ASSISTANT }?.content ?: return null
        val detail = runCatching { SceneJson.decodeFromString(Reply.serializer(), last).detay }.getOrNull() ?: return null
        fun found(kind: Regex) = detail.lines().mapNotNull { kind.find(it)?.groupValues }
        // In a numbered list the bullets are what stands under the numbers.
        val lines = found(NUMBER_ITEM).takeIf { it.size >= 2 } ?: found(BULLET_ITEM)
        // Lines further in belong to the item above them.
        val margin = lines.minOfOrNull { it[1].length } ?: return null
        val items = lines.filter { it[1].length == margin }.map { it[2] }
        if (items.size < 2) return null
        val item = if (index == Int.MAX_VALUE) items.last() else items.getOrNull(index) ?: return null
        return item.replace("**", "").trim().take(MAX_ITEM).ifEmpty { null }
    }

    /** The question as the brain reads it. */
    fun asked(question: String, history: List<ChatMessage>): String =
        of(question, history)?.let { "$question\n(Kastettiğim, az önceki cevabındaki şu madde: \"$it\")" } ?: question
}
