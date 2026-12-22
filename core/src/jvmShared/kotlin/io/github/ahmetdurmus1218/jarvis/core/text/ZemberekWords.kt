package io.github.ahmetdurmus1218.jarvis.core.text

import zemberek.core.turkish.SecondaryPos
import zemberek.morphology.TurkishMorphology
import zemberek.morphology.ambiguity.AmbiguityResolver
import zemberek.morphology.lexicon.RootLexicon
import zemberek.morphology.lexicon.tr.TurkishDictionaryLoader
import zemberek.normalization.deasciifier.Deasciifier

/**
 * Turkish word roots and letters with Zemberek (D122), the same on the phone and the PC.
 *
 * The dictionaries (~67 000 roots) are read as text from the bundled `zemberek-dict/` files; a line the 0.17
 * reader does not understand (a handful of newer attributes) is skipped. Only single words are analysed, so
 * no sentence disambiguation model is loaded. About 50 MB of memory once loaded; [installInBackground] does it
 * on a low-priority thread so neither start-up nor the first question waits for it.
 */
class ZemberekWords private constructor(private val morphology: TurkishMorphology) : TurkishWords {
    private val roots = HashMap<String, String>()
    private val letters = HashMap<String, String>()

    override fun root(word: String): String? {
        if (word.isEmpty() || word.length > MAX_WORD) return null
        synchronized(roots) { roots[word]?.let { return it.ifEmpty { null } } }
        val found = runCatching {
            morphology.analyze(word).analysisResults.firstOrNull()?.dictionaryItem?.root?.takeIf { it.isNotBlank() }
        }.getOrNull()
        synchronized(roots) {
            if (roots.size >= MAX_CACHE) roots.clear()
            roots[word] = found.orEmpty()
        }
        return found
    }

    override fun isName(word: String): Boolean = word.length in 2..MAX_WORD && runCatching {
        morphology.analyze(word).analysisResults.let { all -> all.isNotEmpty() && all.all { it.dictionaryItem.secondaryPos == SecondaryPos.ProperNoun } }
    }.getOrDefault(false)

    override fun restoreLetters(text: String): String {
        if (text.isEmpty() || text.length > MAX_TEXT) return text
        synchronized(letters) { letters[text]?.let { return it } }
        val restored = runCatching { Deasciifier(text).convertToTurkish() }.getOrNull()?.takeIf { it.length == text.length } ?: text
        synchronized(letters) {
            if (letters.size >= MAX_CACHE) letters.clear()
            letters[text] = restored
        }
        return restored
    }

    companion object {
        private const val MAX_WORD = 64
        private const val MAX_TEXT = 2_000
        private const val MAX_CACHE = 50_000
        private val DICTIONARIES = listOf("master-dictionary", "non-tdk", "proper", "proper-from-corpus", "abbreviations", "person-names")

        /** Single words only: sentence disambiguation is never asked for. */
        private object NoSentences : AmbiguityResolver {
            override fun disambiguate(sentence: String?, allAnalyses: MutableList<zemberek.morphology.analysis.WordAnalysis>?) =
                throw UnsupportedOperationException("Rick analyses single words only")
        }

        /** Reads the dictionaries and builds the analyser (about a second on a PC). */
        fun load(): ZemberekWords {
            val lexicon = RootLexicon()
            for (name in DICTIONARIES) {
                val stream = ZemberekWords::class.java.getResourceAsStream("/zemberek-dict/$name.dict")
                    ?: error("Zemberek dictionary $name missing")
                stream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    for (line in lines) {
                        val text = line.trim()
                        if (text.isEmpty() || text.startsWith("##")) continue
                        runCatching { lexicon.add(TurkishDictionaryLoader.loadFromString(text)) }
                    }
                }
            }
            val morphology = TurkishMorphology.builder()
                .setLexicon(lexicon)
                .setAmbiguityResolver(NoSentences)
                .disableCache()
                .disableUnidentifiedTokenAnalyzer()
                .build()
            return ZemberekWords(morphology)
        }

        @kotlin.concurrent.Volatile
        private var started = false

        /** Loads Zemberek once on a background thread and installs it for search; failures leave the old rule. */
        /** [afterMs]: wait this long first (the phone loads its language model at start, D129). */
        fun installInBackground(afterMs: Long = 0) {
            synchronized(this) {
                if (started) return
                started = true
            }
            Thread({
                if (afterMs > 0) runCatching { Thread.sleep(afterMs) }
                runCatching { load() }
                    .onSuccess { TurkishWords.install(it) }
                    .onFailure { System.err.println("Zemberek not loaded: ${it.message}") }
            }, "zemberek").apply {
                isDaemon = true
                priority = Thread.MIN_PRIORITY
            }.start()
        }
    }
}
