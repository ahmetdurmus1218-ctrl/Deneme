package io.github.ahmetdurmus1218.jarvis.core.text

/**
 * Turkish word analysis (D122): Zemberek on the phone and the PC, loaded in the background at start.
 * Until it is installed (and in tests) search keeps the five-letter rule of
 * [io.github.ahmetdurmus1218.jarvis.core.knowledge.Terms].
 */
interface TurkishWords {
    /** The dictionary root of one lowercase word ("kitaplarımızdan" → "kitap", "gidiyorduk" → "git"); null when unknown. */
    fun root(word: String): String?

    /** True when [word] can only be a proper name ("Ankara", not "Deniz"): a sentence's first word shows nothing by its capital. */
    fun isName(word: String): Boolean = false

    /** Turkish letters put back into text typed without them ("cok guzel bir gun" → "çok güzel bir gün"). */
    fun restoreLetters(text: String): String

    companion object {
        @kotlin.concurrent.Volatile
        var installed: TurkishWords? = null
            private set

        /** Bumped on every [install]: indexes built with the earlier analysis are rebuilt. */
        @kotlin.concurrent.Volatile
        var version: Int = 0
            private set

        fun install(words: TurkishWords?) {
            installed = words
            version += 1
        }
    }
}
