package io.github.ahmetdurmus1218.jarvis.core.router

import io.github.ahmetdurmus1218.jarvis.core.AssistantName
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import io.github.ahmetdurmus1218.jarvis.core.text.TurkishNumbers

/**
 * The words around a command that are not part of it: "Rick, 12 çarpı 7 lütfen" → "12 çarpı 7". Works on the
 * user's own spelling, for the parsers that read the whole sentence (sums, units, the home, messages).
 */
object Addressed {
    private val NAME = Regex("^${AssistantName.WAKE}$")
    private val GREETING = setOf("hey", "ey")
    private val SPACES = Regex("[ \\t\\u00A0]+")
    private val ENDS = Regex("[,;:.!?…]+$")

    private fun bare(word: String) = Turkish.normalize(word.replace(ENDS, ""))

    /** Without "Rick," / "hey Rick" / "lütfen" at the start. */
    fun withoutCall(text: String): String {
        // Only spaces separate words here: the lines of a dictated or pasted text stay lines.
        val words = text.trim().split(SPACES).toMutableList()
        if (words.size > 2 && bare(words[0]) in GREETING && NAME.matches(bare(words[1]))) { words.removeAt(0); words.removeAt(0) }
        else if (words.size > 1 && NAME.matches(bare(words[0]))) words.removeAt(0)
        if (words.size > 1 && bare(words[0]) == "lutfen") words.removeAt(0)
        return words.joinToString(" ").trimStart(',', ' ')
    }

    /** [withoutCall], and without "lütfen", "Rick", "rica etsem", "zahmet olmazsa" at the end. */
    fun command(text: String): String {
        var words = withoutCall(text).split(' ')
        while (words.size > 1) {
            val last = bare(words.last())
            val pair = if (words.size > 2) bare(words[words.size - 2]) else ""
            words = when {
                last == "lutfen" || NAME.matches(last) -> words.dropLast(1)
                pair == "rica" && last in setOf("etsem", "ediyorum", "ederim") -> words.dropLast(2)
                pair == "zahmet" && last in setOf("olmazsa", "olacak") -> words.dropLast(2)
                else -> return words.joinToString(" ").trimEnd(',', ' ')
            }
        }
        return words.joinToString(" ").trimEnd(',', ' ')
    }

    private val UNIT = Regex("^(?:saat|dakika|dk|saniye|sn)[a-z]*$")
    private val COUNT = Regex("^(?:\\d+|bucuk|yarim)$")
    private val FILLER = setOf(
        "sonra", "sonraya", "sonrasi", "sonrasina", "icinde", "bana", "beni", "bir", "de", "diye", "olarak", "icin", "lutfen",
        "hatirlatici", "hatirlatma", "kur", "ayarla", "ve",
    )
    private val REMIND = Regex("^(?:hatirlat\\w*|uyar\\w*)$")

    /** What a reminder is about, in the user's words: "10 dk sonra hatırlat çayı kapat" → "çayı kapat"; null: nothing said. */
    fun reminder(text: String): String? {
        val words = command(text).split(' ').filter { it.isNotBlank() }
        val norm = words.map { TurkishNumbers.wordsToDigits(bare(it)) }
        if (norm.none { REMIND.matches(it) && it != "uyari" }) return null
        val unit = norm.indexOfFirst { UNIT.matches(it) }
        if (unit < 0) return null
        // The duration: the numbers before the unit, and any unit and number right after it ("1 saat 10 dakika").
        var from = unit
        while (from > 0 && COUNT.matches(norm[from - 1])) from--
        var to = unit
        while (to < norm.lastIndex) {
            val next = norm[to + 1]
            if (UNIT.matches(next) || next == "bucuk") to++
            else if (COUNT.matches(next) && to + 2 <= norm.lastIndex && (UNIT.matches(norm[to + 2]) || norm[to + 2] == "bucuk")) to++
            else break
        }
        val rest = words.indices.filter { it !in from..to && !REMIND.matches(norm[it]) }.toMutableList()
        while (rest.isNotEmpty() && norm[rest.first()] in FILLER) rest.removeAt(0)
        while (rest.isNotEmpty() && norm[rest.last()] in FILLER) rest.removeAt(rest.lastIndex)
        return rest.joinToString(" ") { words[it] }.trim(',', ':', ' ', '.', '"').takeIf { it.isNotEmpty() }?.take(80)
    }

    /**
     * One slip of the finger in a well-known command: "sat kaç", "feneir aç", "müzği durdur". Exactly one word may be
     * wrong, by one letter, and only a word of at least four letters, so "aç" is never taken for another verb.
     */
    fun typo(normalized: String): String? {
        JOINED[normalized]?.let { return it }
        val said = normalized.split(' ')
        return KNOWN.firstOrNull { known ->
            val want = known.split(' ')
            if (want.size != said.size) return@firstOrNull false
            val wrong = want.indices.filter { want[it] != said[it] }
            wrong.size == 1 && want[wrong[0]].length >= 4 && said[wrong[0]].length >= 3 && oneSlip(said[wrong[0]], want[wrong[0]])
        }
    }

    private val JOINED = mapOf("saatkac" to "saat kac", "satkac" to "saat kac", "saat kc" to "saat kac", "saat akc" to "saat kac")
    private val KNOWN = listOf(
        "saat kac", "saat kac oldu", "bugun ayin kaci", "bugun gunlerden ne", "gunlerden ne", "tarih ne",
        "feneri ac", "feneri kapat", "el fenerini ac", "el fenerini kapat", "muzigi durdur", "muzigi baslat", "muzigi kapat",
        "sarkiyi durdur", "sonraki sarki", "onceki sarki", "ana ekrana don",
    )

    /** One letter missing, added, changed, or two neighbours swapped. */
    internal fun oneSlip(a: String, b: String): Boolean {
        if (a == b || kotlin.math.abs(a.length - b.length) > 1) return false
        var i = 0
        while (i < a.length && i < b.length && a[i] == b[i]) i++
        if (a.length == b.length) {
            if (a.substring(i + 1) == b.substring(i + 1)) return true
            return i + 1 < a.length && a[i] == b[i + 1] && a[i + 1] == b[i] && a.substring(i + 2) == b.substring(i + 2)
        }
        val (long, short) = if (a.length > b.length) a to b else b to a
        return long.substring(i + 1) == short.substring(i)
    }
}
