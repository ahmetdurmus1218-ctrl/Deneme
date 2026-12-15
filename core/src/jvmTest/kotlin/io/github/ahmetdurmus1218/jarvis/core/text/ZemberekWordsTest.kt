package io.github.ahmetdurmus1218.jarvis.core.text

import io.github.ahmetdurmus1218.jarvis.core.knowledge.Terms
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The real Zemberek as both apps bundle it (D122). */
class ZemberekWordsTest {
    private val words by lazy { ZemberekWords.load() }

    @Test
    fun rootsOfInflectedWords() {
        assertEquals("kitap", words.root("kitaplarımızdan"))
        assertEquals("ev", words.root("evlerinde"))
        assertEquals("ağaç", words.root("ağaçların"))
        assertEquals("git", words.root("gidiyorduk"))
        assertEquals("yaz", words.root("yazdıklarımı"))
        assertEquals("bilgisayar", words.root("bilgisayarlarda"))
        assertNull(words.root("xqzvbn"))
    }

    @Test
    fun turkishLettersComeBack() {
        assertEquals("çok güzel bir gün", words.restoreLetters("cok guzel bir gun"))
        assertEquals("kitaplarımızdan soğan aldık", words.restoreLetters("kitaplarimizdan sogan aldik"))
    }

    @Test
    fun searchWordsMeetAcrossSuffixesAndMissingLetters() {
        val a = Terms.roots("Kitaplarımızdan birini ağaçların altında okuduk", words)
        val b = Terms.roots("kitap agac oku", words)
        assertTrue(b.all { it in a }, "$b in $a")
        assertEquals(Terms.roots("ev", words), Terms.roots("evlerinde", words))
    }
}
