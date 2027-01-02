package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.text.Abbreviations
import kotlin.test.Test
import kotlin.test.assertEquals

class AbbreviationsTest {
    private val end = Regex("""(?<=[.!?])\s+""")

    @Test
    fun titlesAndInitialsStayInTheirSentence() {
        assertEquals(listOf("Prof. Dr. Ayşe geldi.", "Gitti."), Abbreviations.split("Prof. Dr. Ayşe geldi. Gitti.", end))
        assertEquals(listOf("M. Kemal 1881'de doğdu.", "Evet."), Abbreviations.split("M. Kemal 1881'de doğdu. Evet.", end))
        assertEquals(listOf("Kalem, defter vb. şeyler al.", "Tamam."), Abbreviations.split("Kalem, defter vb. şeyler al. Tamam.", end))
        assertEquals(listOf("Örn. elma ve No. 5 olur."), Abbreviations.split("Örn. elma ve No. 5 olur.", end))
    }

    @Test
    fun aRealEndIsStillAnEnd() {
        assertEquals(listOf("Elma, armut vb.", "Sonra gel."), Abbreviations.split("Elma, armut vb. Sonra gel.", end))
        assertEquals(listOf("Saat beş.", "Gel."), Abbreviations.split("Saat beş. Gel.", end))
        assertEquals("Prof. Dr.".length, Abbreviations.mask("Prof. Dr.").length)
    }
}
