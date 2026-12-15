package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.knowledge.DocumentIndex
import io.github.ahmetdurmus1218.jarvis.core.knowledge.Terms
import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore
import io.github.ahmetdurmus1218.jarvis.core.text.TurkishWords
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Search words by root (D122), with a small stand-in for Zemberek. */
class TurkishWordsTest {
    private class Fake : TurkishWords {
        val dictionary = mapOf(
            "evlerinde" to "ev", "ev" to "ev", "ağaçların" to "ağaç", "ağaç" to "ağaç", "gidiyorduk" to "git", "gitmek" to "git",
            "kitaplarımızdan" to "kitap", "kitap" to "kitap", "bilgisayar" to "bilgisayar", "bilgi" to "bilgi", "bunu" to "bu",
        )
        override fun root(word: String) = dictionary[word]
        override fun restoreLetters(text: String) = if (text == "kitaplarimizdan") "kitaplarımızdan" else text
    }

    private class MemStore : TextStore {
        val files = mutableMapOf<String, String>()
        override fun read(name: String) = files[name]
        override fun write(name: String, text: String) { files[name] = text }
    }

    @Test
    fun wordsMeetAtTheirRoot() {
        val w = Fake()
        assertEquals(Terms.roots("ev", w), Terms.roots("evlerinde", w))
        assertEquals(Terms.roots("ağaç", w), Terms.roots("Ağaçların", w))
        assertEquals(Terms.roots("gitmek", w), Terms.roots("gidiyorduk", w))
        // Five letters alone made these one word.
        assertTrue(Terms.roots("bilgisayar", w).single() != Terms.roots("bilgi", w).single())
    }

    @Test
    fun textWithoutTurkishLettersFindsTheRootToo() {
        val w = Fake()
        assertEquals(listOf("kitap"), Terms.roots("kitaplarimizdan", w))
        assertEquals(listOf("kitap"), Terms.roots("Kitaplarımızdan", w))
    }

    @Test
    fun unknownWordsNumbersAndStopWordsKeepTheOldRules() {
        val w = Fake()
        assertEquals(listOf("merci", "18", "500"), Terms.roots("mercimekler ve 18.500", w))
        assertEquals(emptyList(), Terms.roots("bunu", w)) // its root is a stop word
        assertEquals(listOf("istan"), Terms.roots("İstanbul'da", w))
        assertEquals(Terms.of("mercimekleri yıkayın"), Terms.roots("mercimekleri yıkayın", null))
    }

    @Test
    fun theDocumentIndexIsRebuiltWhenWordAnalysisArrives() = runTest {
        val idx = DocumentIndex(MemStore()) { 0L }
        idx.add("Bahçe", "Ağaçların altında oturduk.")
        idx.add("Şehir", "Evlerinde ışık yanıyordu.")
        // The five-letter rule cannot match "ağaç" with "ağaçların" (agac / agacl).
        assertTrue(idx.search("ağaç").isEmpty())
        try {
            TurkishWords.install(Fake())
            assertEquals("Bahçe", idx.search("ağaç").single().doc.title)
            assertEquals("Şehir", idx.search("ev").single().doc.title)
        } finally {
            TurkishWords.install(null)
        }
        assertTrue(idx.search("ağaç").isEmpty())
    }
}
