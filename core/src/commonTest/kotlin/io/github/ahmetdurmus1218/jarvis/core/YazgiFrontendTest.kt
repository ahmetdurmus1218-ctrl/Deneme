package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.tts.YazgiFrontend
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class YazgiFrontendTest {
    private fun say(s: String) = YazgiFrontend.normalize(YazgiFrontend.spoken(s))

    @Test
    fun numbersDatesTimesAndMoneyAreReadOut() {
        assertEquals("yarın saat on dörtte toplantınız var.", say("Yarın saat 14:00'te toplantınız var."))
        assertEquals("saat dokuz otuz beş", say("saat 09:35"))
        assertEquals("on iki mart iki bin yirmi altı", say("12.03.2026"))
        assertEquals("bin iki yüz elli lira elli kuruş", say("1.250,50 TL"))
        assertEquals("yüz lira", say("₺100"))
        assertEquals("yüzde on beş", say("%15"))
        assertEquals("üçüncü kat", say("3. kat"))
        assertEquals("üç ila beş gün", say("3-5 gün"))
        assertEquals("sekiz gigabayt bellek", say("8 GB bellek"))
        assertEquals("iki bin yirmi altıya", say("2026'ya"))
        assertEquals("sıfır beş yüz otuz iki", say("0532"))
    }

    @Test
    fun initialismsAreSpelledButEmphasisIsRead() {
        assertEquals("te be me me toplandı", say("TBMM toplandı"))
        assertEquals("ke de vesi", say("KDV'si"))
        assertEquals("nato", say("NATO"))
        assertEquals("dikkat edin", say("DİKKAT edin"))
    }

    @Test
    fun idsUseTheModelsCharactersOnly() {
        val ids = YazgiFrontend.ids("Merhaba, Rick! ✓")
        // m e r h a b a , space r i c k !  (the check mark is dropped)
        assertEquals(14, ids.size)
        assertTrue(ids.all { it in 2L until 2L + YazgiFrontend.CHARS.length })
        assertEquals(YazgiFrontend.CHARS.indexOf('m') + 2L, ids[0])
        assertEquals(YazgiFrontend.CHARS.indexOf('ı') + 2L, YazgiFrontend.ids("I")[0])
    }

    @Test
    fun longTextIsPackedIntoSentenceChunks() {
        val sentence = "Bu cümle tam otuz harften biraz daha uzun bir cümle."
        val chunks = YazgiFrontend.chunks(List(12) { sentence }.joinToString(" "))
        assertTrue(chunks.size in 2..4, "${chunks.size}")
        assertTrue(chunks.all { it.text.length <= YazgiFrontend.MAX_CHARS })
        assertTrue(chunks.all { it.pause == YazgiFrontend.SENTENCE_PAUSE })
        val long = List(40) { "virgül" }.joinToString(", ")
        val cut = YazgiFrontend.chunks(long)
        assertTrue(cut.size >= 2 && cut.all { it.text.length <= YazgiFrontend.MAX_CHARS })
        assertEquals(emptyList(), YazgiFrontend.chunks("  ✓ ... "))
    }
}
