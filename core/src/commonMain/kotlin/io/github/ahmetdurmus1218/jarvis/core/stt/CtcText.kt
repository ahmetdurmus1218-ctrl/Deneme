package io.github.ahmetdurmus1218.jarvis.core.stt

/**
 * Text from a CTC speech model's output (balbal, D123): the best piece per frame, repeats merged, the blank
 * (the last class) dropped, then the SentencePiece pieces joined ("▁" starts a word, "<0xC3>" pieces are raw
 * UTF-8 bytes). Greedy: no language model, so it needs no 480 MB KenLM file.
 */
object CtcText {
    /** [logProbs] is frames × classes, row by row; the last class is the blank. */
    fun greedy(logProbs: FloatArray, frames: Int, classes: Int, pieces: List<String>): String {
        require(frames >= 0 && classes > 1 && logProbs.size >= frames * classes) { "bad CTC output shape" }
        val blank = classes - 1
        val ids = ArrayList<Int>()
        var previous = -1
        for (f in 0 until frames) {
            val row = f * classes
            var best = 0
            var bestValue = logProbs[row]
            for (c in 1 until classes) {
                val v = logProbs[row + c]
                if (v > bestValue) { bestValue = v; best = c }
            }
            if (best != previous && best != blank) ids += best
            previous = best
        }
        return join(ids, pieces)
    }

    /** SentencePiece pieces to text. */
    fun join(ids: List<Int>, pieces: List<String>): String {
        val bytes = ArrayList<Byte>()
        for (id in ids) {
            val piece = pieces.getOrNull(id) ?: continue
            when {
                piece == "<unk>" || piece == "<s>" || piece == "</s>" -> {}
                piece.length == 6 && piece.startsWith("<0x") && piece.endsWith(">") ->
                    piece.substring(3, 5).toIntOrNull(16)?.let { bytes += it.toByte() }
                else -> piece.replace('▁', ' ').encodeToByteArray().forEach { bytes += it }
            }
        }
        return bytes.toByteArray().decodeToString().replace(Regex("\\s+"), " ").trim()
    }
}
