package io.github.ahmetdurmus1218.jarvis.core.text

/**
 * A dot that belongs to an abbreviation does not end a sentence ("Prof. Dr. Ayşe", "vb. şeyler", "M. Kemal").
 * One list for every place that cuts text into sentences; [SpokenTurkish] says the abbreviations aloud.
 * Only syntax that Java and Android's ICU both read: no inline "u" flag, no "\\b" next to Turkish letters.
 */
object Abbreviations {
    // Titles and address words never end a sentence, also while the rest is still being written.
    private const val TITLES = "Prof|PROF|Dr|DR|Doç|DOÇ|Av|Uzm|Sn|Alb|Yrd|Öğr|Öğrt|Hz|Mah|Cad|Sok|Apt|Tel|örn|Örn|bkz|Bkz"

    private val DOTS = listOf(
        Regex("""(?<![\p{L}\d])(?:$TITLES)\."""),
        // These may end a sentence: hidden when it visibly goes on, or when nothing has arrived yet.
        Regex("""(?<![\p{L}\d])(?:vb|vs|vd)\.(?=[ \t]*[,;:)]|[ \t]+\p{Ll}|[ \t]+$)"""),
        Regex("""(?<![\p{L}\d])No\.(?=[ \t]*\d)"""),
        // Initials: "M. Kemal", "M.Ö. 500".
        Regex("""(?<![\p{L}\d])\p{Lu}\.(?=[ \t]*\p{Lu}[\p{Ll}.])|(?<=\p{Lu}\.)\p{Lu}\."""),
    )

    /** [text] with those dots hidden behind "·": the same length, so positions found in it hold in [text]. */
    fun mask(text: String): String = DOTS.fold(text) { t, r -> r.replace(t) { it.value.dropLast(1) + "·" } }

    /** [text] cut where [boundary] matches outside abbreviations; what the match covers is left out. */
    fun split(text: String, boundary: Regex): List<String> {
        val out = mutableListOf<String>()
        var from = 0
        for (m in boundary.findAll(mask(text))) {
            out += text.substring(from, m.range.first)
            from = m.range.last + 1
        }
        out += text.substring(from)
        return out
    }
}
