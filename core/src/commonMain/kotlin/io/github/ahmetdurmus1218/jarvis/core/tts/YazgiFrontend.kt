package io.github.ahmetdurmus1218.jarvis.core.tts

/**
 * Text side of the yazgı-tts-1 voice (D79): written Turkish → the spoken form the model was trained on
 * ([SpokenTurkish], D117), → its character ids, in chunks it reads well.
 *
 * Written from the published front end's rules (Apache-2.0), not a copy of its code: the model reads
 * lowercase Turkish letters and a little punctuation, so everything else is spelled out first.
 */
object YazgiFrontend {
    /** The model's characters; id = index + 2 (0 = padding, 1 = separator). */
    const val CHARS = " abcçdefgğhıijklmnoöprsştuüvyzwxqâîû.,;:!?'\"-()"
    const val SEP = 1L
    /** A chunk stays within the clip lengths the model was trained on (~18 s). */
    const val MAX_CHARS = 300
    const val SENTENCE_PAUSE = 0.35f
    const val CLAUSE_PAUSE = 0.2f

    private val INDEX: Map<Char, Long> = CHARS.withIndex().associate { (i, c) -> c to (i + 2).toLong() }

    /** One chunk the model reads in one go, and the silence after it in seconds. */
    data class Chunk(val text: String, val pause: Float)

    /** Written text → the spoken form (still mixed case; [ids] lowercases it the Turkish way). */
    fun spoken(text: String): String = SpokenTurkish.of(text).replace(Regex("\\s+"), " ").trim()

    /** Lowercase the Turkish way (I → ı, İ → i); characters the model does not know are dropped. */
    fun normalize(text: String): String {
        val sb = StringBuilder(text.length)
        for (c in text) {
            val l = when (c) {
                'I' -> 'ı'
                'İ' -> 'i'
                else -> c.lowercaseChar()
            }
            sb.append(if (l.isWhitespace()) ' ' else l)
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    /** Character ids of one chunk (without the separator, which the talker graph's caller appends). */
    fun ids(chunk: String): LongArray {
        val n = normalize(chunk).filter { it in INDEX }.replace(Regex(" +"), " ").trim()
        return n.map { INDEX.getValue(it) }.toLongArray()
    }

    /** Written [text] → chunks of whole sentences of at most [MAX_CHARS] spoken characters. */
    fun chunks(text: String, maxChars: Int = MAX_CHARS): List<Chunk> {
        val sentences = mutableListOf<String>()
        for (part in spoken(text).split(Regex("(?<=[.!?])\\s+")).map { it.trim() }.filter { it.isNotEmpty() }) {
            var rest = part
            while (rest.length > maxChars) {
                val cuts = Regex("[,;:]\\s").findAll(rest).map { it.range.last + 1 }.filter { it <= maxChars }.toList()
                val cut = cuts.lastOrNull() ?: (rest.lastIndexOf(' ', maxChars).takeIf { it > 0 }?.plus(1) ?: maxChars)
                sentences += rest.substring(0, cut).trim()
                rest = rest.substring(cut).trim()
            }
            if (rest.isNotEmpty()) sentences += rest
        }
        val packed = mutableListOf<String>()
        for (s in sentences) {
            if (packed.isNotEmpty() && packed.last().length + 1 + s.length <= maxChars) packed[packed.lastIndex] = packed.last() + " " + s
            else packed += s
        }
        return packed.filter { ids(it).isNotEmpty() && it.any { c -> c.isLetter() } }.map {
            Chunk(it, if (it.trimEnd('"', '\'', ')').lastOrNull() in setOf('.', '!', '?')) SENTENCE_PAUSE else CLAUSE_PAUSE)
        }
    }
}
