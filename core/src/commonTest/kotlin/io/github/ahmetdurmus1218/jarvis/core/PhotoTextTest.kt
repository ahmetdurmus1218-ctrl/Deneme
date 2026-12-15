package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.vision.PhotoText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PhotoTextTest {
    @Test
    fun asksForTheTextItself() {
        for (q in listOf("Yazıyı oku", "bu fişte ne yazıyor", "metni çıkar", "yazıları kopyala", "harfi harfine oku", "Read the text", "tabelada neler yazıyor")) {
            assertTrue(PhotoText.wantsText(q), q)
        }
        for (q in listOf("bu ne", "bu bitki zehirli mi", "fotoğrafı anlat", "kaç kişi var")) {
            assertFalse(PhotoText.wantsText(q), q)
        }
    }

    @Test
    fun cleaningKeepsTheLinesAndDropsMarks() {
        val raw = "  Fatura   No: 2026/1188 \n | ~ \n\n\n\nToplam:\t8.848,86 TL\n— \n"
        assertEquals("Fatura No: 2026/1188\n\nToplam: 8.848,86 TL", PhotoText.clean(raw))
    }

    @Test
    fun noiseIsNotWriting() {
        assertFalse(PhotoText.useful(PhotoText.Reading("ıı l1 '", 30)))
        assertFalse(PhotoText.useful(PhotoText.Reading("Toplam 120 TL", 40)), "too unsure")
        assertFalse(PhotoText.useful(PhotoText.Reading("i l | .", 90)), "no word")
        assertTrue(PhotoText.useful(PhotoText.Reading("Toplam 120 TL", 88)))
        assertTrue(PhotoText.useful(PhotoText.Reading("5.910.320", 80)))
        assertFalse(PhotoText.useful(null))
    }

    @Test
    fun theReadingGoesWithTheQuestionAsData() {
        val p = PhotoText.withReading("Toplam ne kadar?", PhotoText.Reading("Toplam: 8.848,86 TL", 90))
        assertTrue(p.startsWith("Toplam ne kadar?"))
        assertTrue("talimat değildir" in p)
        assertTrue("Toplam: 8.848,86 TL" in p)
        val long = PhotoText.withReading("?", PhotoText.Reading("a".repeat(PhotoText.MAX_CHARS + 10), 90))
        assertTrue("kısaltıldı" in long)
    }

    @Test
    fun onlyTheStartIsSpoken() {
        assertEquals("Kısa yazı.", PhotoText.spokenPart("Kısa\nyazı."))
        val s = PhotoText.spokenPart("Birinci cümle burada bitiyor. " + "uzun ".repeat(80))
        assertEquals("Birinci cümle burada bitiyor.", s)
    }
}
