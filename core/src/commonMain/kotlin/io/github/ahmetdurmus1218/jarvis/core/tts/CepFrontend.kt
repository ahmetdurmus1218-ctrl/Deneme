package io.github.ahmetdurmus1218.jarvis.core.tts

/**
 * Text side of the Ahenk Cep voice (an EMA Lightning model, D73): written Turkish in, letter pieces
 * the model reads out.
 *
 * The model reads letters, not phonemes: numbers are spelled out first ([TurkishNumberWords]), then
 * the text is lowercased the Turkish way (İ → i, I → ı), accents outside Turkish are dropped, and
 * any letter the model does not know becomes a space. Long text is cut into pieces of at most about
 * ten seconds at sentence ends, then clause ends, then word ends, like the reference front end.
 */
object CepFrontend {
    const val MAX_LETTERS = 250
    private const val LETTERS_PER_SECOND = 18.0
    private const val MAX_SECONDS = 10.0
    const val SENTENCE_PAUSE = 0.25f
    const val CLAUSE_PAUSE = 0.12f

    private const val TURKISH = "çğıöşüÇĞİÖŞÜ"
    private val TYPOGRAPHY = mapOf(
        '’' to "'", '‘' to "'", 'ʼ' to "'", '´' to "'", '`' to "'", '“' to "\"", '”' to "\"", '„' to "\"",
        '«' to "\"", '»' to "\"", '–' to "-", '—' to "-", '−' to "-", '…' to "...",
    )
    private val ACCENTED = mapOf(
        'â' to 'a', 'à' to 'a', 'á' to 'a', 'ä' to 'a', 'ã' to 'a', 'å' to 'a', 'î' to 'i', 'ì' to 'i', 'í' to 'i',
        'ï' to 'i', 'û' to 'u', 'ù' to 'u', 'ú' to 'u', 'ô' to 'o', 'ò' to 'o', 'ó' to 'o', 'õ' to 'o', 'ê' to 'e',
        'è' to 'e', 'é' to 'e', 'ë' to 'e', 'ñ' to 'n', 'ý' to 'y', 'ÿ' to 'y', 'ß' to 's', 'ø' to 'o', 'æ' to 'e',
    )

    /** One piece of speech: its letters, and the silence after it in seconds. */
    data class Piece(val text: String, val pause: Float)

    /** The model's input for one piece: letter ids, each letter's word index and the word's first letter. */
    class Ids(val ids: LongArray, val word: LongArray, val wordStart: LongArray)

    /** Written text → the model's letters (numbers spelled out, Turkish lowercase, unknown letters as spaces). */
    fun letters(text: String, vocab: Set<Char>): String {
        val spoken = TurkishNumberWords.spellOut(text.replace(Regex("[\\u0000-\\u0008\\u000b-\\u001f\\u007f-\\u009f]"), " "))
        val sb = StringBuilder(spoken.length)
        for (raw in spoken) {
            val typo = TYPOGRAPHY[raw]
            if (typo != null) {
                typo.forEach { sb.append(if (it in vocab) it else ' ') }
                continue
            }
            val c = when (raw) {
                'İ' -> 'i'
                'I' -> 'ı'
                else -> raw.lowercaseChar()
            }
            val plain = if (c in TURKISH) c else ACCENTED[c] ?: c
            sb.append(if (plain in vocab) plain else ' ')
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    /** [text] cut into pieces the model can read in one go, each ending in punctuation. */
    fun pieces(text: String, vocab: Set<Char>, speed: Float = 1f): List<Piece> {
        val limit = minOf(MAX_LETTERS.toDouble(), LETTERS_PER_SECOND * MAX_SECONDS * speed).toInt().coerceAtLeast(20)
        val out = mutableListOf<Piece>()
        var rest = letters(text, vocab)
        while (rest.isNotEmpty()) {
            var cut = rest.length
            var pause = 0f
            if (rest.length > limit) {
                cut = limit
                for ((pattern, gap) in CUTS) {
                    val end = pattern.findAll(rest.substring(0, minOf(rest.length, limit + 1))).lastOrNull()?.range?.last
                    if (end != null) {
                        cut = end + 1
                        pause = gap
                        break
                    }
                }
            }
            val piece = rest.substring(0, cut).trim()
            rest = rest.substring(cut).trim()
            if (piece.any { it.isLetter() }) out += Piece(finish(piece), pause)
        }
        if (out.isNotEmpty()) out[out.lastIndex] = out.last().copy(pause = 0f)
        return out
    }

    // A cut point is the end of a match that is followed by a space: sentence end, clause end, any word end.
    private val CUTS = listOf(
        Regex("[.!?]+[\"')]*(?= )") to SENTENCE_PAUSE,
        Regex("[,;:](?= )") to CLAUSE_PAUSE,
        Regex("\\S(?= )") to CLAUSE_PAUSE,
    )

    private fun finish(piece: String): String =
        if (piece.trimEnd('"', '\'', ')').lastOrNull() in setOf('.', '!', '?')) piece
        else piece.trimEnd(',', ';', ':', '-', ' ') + "."

    /** Letter ids and word bounds of one piece; a letter missing from [vocab] gets id 1 (unknown). */
    fun ids(piece: String, vocab: List<String>): Ids {
        val index = vocab.withIndex().associate { (i, v) -> v to i.toLong() }
        val ids = LongArray(piece.length) { index[piece[it].toString()] ?: 1L }
        val starts = piece.indices.filter { piece[it] != ' ' && (it == 0 || piece[it - 1] == ' ') }.ifEmpty { listOf(0) }
        val bounds = listOf(0) + starts.drop(1) + piece.length
        val word = LongArray(piece.length)
        val wordStart = LongArray(piece.length)
        for (w in 0 until bounds.size - 1) {
            for (i in bounds[w] until bounds[w + 1]) {
                word[i] = w.toLong()
                wordStart[i] = bounds[w].toLong()
            }
        }
        return Ids(ids, word, wordStart)
    }

    /** Frames of the piece: each frame's word and its position inside the word (0 ≤ p < 1). */
    class Timeline(val frameWord: LongArray, val framePos: FloatArray) {
        val frames: Int get() = frameWord.size
    }

    /**
     * Per-letter durations (in frames) → the frame timeline: letter durations are summed per word,
     * rounded (half to even), and each word gets 1..[maxWordFrames] frames; [maxFrames] caps the piece.
     */
    fun timeline(durations: FloatArray, word: LongArray, speed: Float, maxWordFrames: Int = 250, maxFrames: Int = 3000): Timeline {
        val words = (word.lastOrNull() ?: -1L).toInt() + 1
        val counts = FloatArray(words)
        for (i in durations.indices) counts[word[i].toInt()] += durations[i] / speed
        val n = IntArray(words) { roundHalfEven(counts[it]).coerceIn(1, maxWordFrames) }
        val total = minOf(n.sum(), maxFrames)
        val fw = LongArray(total)
        val fp = FloatArray(total)
        var f = 0
        loop@ for (w in 0 until words) {
            for (k in 0 until n[w]) {
                if (f >= total) break@loop
                fw[f] = w.toLong()
                fp[f] = (k.toDouble() / n[w]).toFloat()
                f++
            }
        }
        return Timeline(fw, fp)
    }

    private fun roundHalfEven(x: Float): Int {
        val fl = kotlin.math.floor(x.toDouble())
        val diff = x - fl
        return when {
            diff > 0.5 -> fl.toInt() + 1
            diff < 0.5 -> fl.toInt()
            else -> if (fl.toLong() % 2 == 0L) fl.toInt() else fl.toInt() + 1
        }
    }

    /** Decoder windows over [frames] frames: [start, end) pairs of at most [window] frames. */
    fun windows(frames: Int, window: Int = 100): List<Pair<Int, Int>> =
        (0 until frames step window).map { it to minOf(frames, it + window) }
}
