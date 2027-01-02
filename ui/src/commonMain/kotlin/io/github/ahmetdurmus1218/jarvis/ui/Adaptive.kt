package io.github.ahmetdurmus1218.jarvis.ui

import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.Role
import io.github.ahmetdurmus1218.jarvis.core.text.Abbreviations

data class DeviceLoad(val freeMb: Long? = null, val pressure: Boolean = false, val heat: Int? = null,
                      val charging: Boolean = false, val batteryC: Double? = null) {
    val busy get() = pressure || (heat ?: 0) >= 3
    val safeToTest get() = charging && heat != null && heat <= 1 && !pressure && (batteryC ?: 0.0) < 38
    fun idleMs(s: Settings): Long = when {
        !s.adaptiveIdle -> 180000
        busy -> 0
        heat == 2 || (freeMb ?: Long.MAX_VALUE) < 1500 -> 30000
        s.tuneOnCharge -> s.testedIdleSeconds.coerceIn(60, 240) * 1000L
        else -> 180000
    }
}

// No "\\b": on the PC's Java it does not see a word end after "ı" or "ş" ("aynı", "açar mısın").
private val continuation = Regex("""^(peki|neden|niye|nasıl yani|devam|biraz daha|örnek ver|örneklendir|bunu|onu|bunları|bunun|şunu|aynı|sonra|tekrar|açıkla|açar mısın|daha kısa|düzelt|ikincisi)(?!\p{L})""")
internal fun followUp(text: String) = text.length < 240 &&
    continuation.containsMatchIn(text.trim().replace('İ', 'i').replace('I', 'ı').lowercase())

/** Keep whole user/answer pairs, never splice into JSON, code or a number.
 * If a protected passage cannot fit, use the ordinary chat window instead.
 * Only the keywords ignore case: ignoring it everywhere made any two words count as a person's name. */
private val important = Regex("""\d|\x60|(?i:unutma|adım|ismim|olsun|sakın|her zaman|bundan sonra|talimat|tercih|yapma|istiyorum)|\p{Lu}\p{Ll}+[ \t]+\p{Lu}\p{Ll}+""")
internal fun compactForExpert(history: List<ChatMessage>): List<ChatMessage> {
    if (history.size <= 6 || history.size % 2 != 0 || history.sumOf { it.content.length } < 1200) return history
    val pairs = history.chunked(2)
    if (pairs.any { it[0].role != Role.USER || it[1].role != Role.ASSISTANT }) return history
    return pairs.filterIndexed { i, pair ->
        i == 0 || i >= pairs.size - 2 || pair.any { important.containsMatchIn(it.content) }
    }.flatten()
}

private val sentenceEnd = Regex("""(?:[!?…]|(?<!\d)\.)\s+(?=\S)""")

/** The first sentence and the rest, so that the PC starts speaking with the first one. */
internal fun speechOpening(text: String): List<String> {
    val p = sentenceEnd.find(Abbreviations.mask(text)) ?: return listOf(text)
    return listOf(text.substring(0, p.range.first + 1), text.substring(p.range.last + 1))
}

/** Only tunes the lifetime of idle models. No background generation or changes to the model. */
class IdlePilot {
    private var samples = 0
    private var spare = Long.MAX_VALUE
    private var warm = false
    fun tick(load: DeviceLoad, enabled: Boolean, current: Int): Int? {
        if (!enabled || !load.safeToTest || load.freeMb == null) {
            samples = 0
            spare = Long.MAX_VALUE
            warm = false
            return if ((!enabled || load.busy) && current != 180) 180 else null
        }
        warm = warm || load.heat == 1
        spare = minOf(spare, load.freeMb)
        if (++samples < 8) return null
        val seconds = when {
            spare < 1500 -> 60
            spare > 3500 && !warm -> 240
            else -> 180
        }
        samples = 0
        spare = Long.MAX_VALUE
        warm = false
        return seconds.takeUnless { it == current }
    }
}
