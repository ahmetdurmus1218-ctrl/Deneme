package io.github.ahmetdurmus1218.jarvis.core.assistant

/**
 * What Rick says at once when a spoken question takes a moment: short, plain words that promise
 * nothing the answer may not keep. They take turns, so the same word never comes twice in a row.
 */
object AckWords {
    val ALL = listOf("Bakıyorum.", "Hemen bakıyorum.", "Bir saniye, bakıyorum.")
    private var last = -1

    fun next(): String {
        last = (last + 1) % ALL.size
        return ALL[last]
    }
}
