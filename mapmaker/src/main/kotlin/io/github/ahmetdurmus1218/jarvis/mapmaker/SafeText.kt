package io.github.ahmetdurmus1218.jarvis.mapmaker

import io.github.ahmetdurmus1218.jarvis.core.safety.InjectionScanner

/**
 * OpenStreetMap is written by anyone. Its texts are shown, spoken and can reach the language model as part of an
 * answer, so nothing but plain, short names goes into the file: no hidden or direction-changing characters, no web
 * addresses, nothing that talks to the model. What is refused is left out; the place itself stays.
 */
object SafeText {
    const val LONGEST = 160

    fun clean(s: String): String {
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s.codePointAt(i); i += Character.charCount(c)
            when (Character.getType(c).toByte()) {
                Character.CONTROL, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR, Character.SPACE_SEPARATOR -> sb.append(' ')
                Character.FORMAT, Character.SURROGATE, Character.PRIVATE_USE, Character.UNASSIGNED -> {}
                else -> sb.appendCodePoint(c)
            }
        }
        val t = sb.toString().replace(Regex(" {2,}"), " ").trim()
        if (InjectionScanner.scan(t).isNotEmpty() || ADDRESS.containsMatchIn(t)) return ""
        if (t.length <= LONGEST) return t
        return t.take(LONGEST).let { if (it.last().isHighSurrogate()) it.dropLast(1) else it }.trim()
    }

    /** Several texts in one, kept apart by the format's own mark. */
    fun packed(s: String): String = if ('\u0001' in s) s.split('\u0001').joinToString("\u0001") { clean(it) }.trimEnd('\u0001') else clean(s)

    /** The first number written there, when it is one that can be dialled: digits only, never a code with * or #. */
    fun phone(s: String): String {
        val first = s.split(';', ',', '/').first().trim().replace("(+90)", "+90")
        if (!first.all { it.isDigit() || it in "+ ()-." }) return ""
        val digits = first.filter { it in '0'..'9' }
        if (digits.length !in 3..15 || '+' in first.drop(1)) return ""
        return first.replace('.', ' ').replace(Regex(" {2,}"), " ")
    }

    private val ADDRESS = Regex("(?i)(https?:|www\\.|javascript:|<\\s*script)")
}
