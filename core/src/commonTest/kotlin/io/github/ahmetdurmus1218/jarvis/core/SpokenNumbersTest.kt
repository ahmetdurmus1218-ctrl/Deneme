package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.stt.CtcText
import io.github.ahmetdurmus1218.jarvis.core.stt.SpokenNumbers
import kotlin.test.Test
import kotlin.test.assertEquals

class SpokenNumbersTest {
    private fun w(s: String) = SpokenNumbers.write(s)

    @Test
    fun numberRunsBecomeNumbers() {
        assertEquals("1995", w("bin dokuz yüz doksan beş"))
        assertEquals("0 90 45 67", w("sıfır doksan kırk beş altmış yedi"))
        assertEquals("9 0 1", w("dokuz sıfır bir"))
        assertEquals("433 Türk lirası 30 kuruş.", w("dört yüz otuz üç Türk lirası otuz kuruş."))
        assertEquals("Atatürk Caddesi numara 12, daire 5, Kadıköy", w("Atatürk Caddesi numara on iki, daire beş, Kadıköy"))
        assertEquals("3 taksit", w("Üç taksit"))
        assertEquals(listOf("2500000"), SpokenNumbers.parse(listOf("iki", "milyon", "beş", "yüz", "bin")))
    }

    @Test
    fun suffixesKeepTheirPlace() {
        assertEquals("49'du", w("kırk dokuzdu"))
        assertEquals("saat 2'de", w("saat ikide"))
        assertEquals("5'ten sonra", w("beşten sonra"))
        assertEquals("ayın 10'unda", w("ayın onunda"))
        assertEquals("ayın 24'üne", w("ayın yirmi dördüne"))
        assertEquals("1800'lerden", w("bin sekiz yüzlerden"))
        assertEquals("saat 1'e", w("saat bire"))
    }

    @Test
    fun ordinaryWordsStayWords() {
        assertEquals("biri geldi", w("biri geldi"))
        assertEquals("onu gördüm", w("onu gördüm"))
        assertEquals("ikinci kat", w("ikinci kat"))
        assertEquals("beşer tane", w("beşer tane"))
        assertEquals("ikide bir arıyor", w("ikide bir arıyor"))
        assertEquals("bir şey", w("bir şey"))
        assertEquals("On.", w("On."))
        assertEquals("yemeğini yedi.", w("yemeğini yedi."))
        assertEquals("yüzde", w("yüzde"))
    }

    @Test
    fun conventions() {
        assertEquals("10 gün", w("on gün"))
        assertEquals("1000 lira", w("bin lira"))
        assertEquals("%20 indirim", w("yüzde yirmi indirim"))
        assertEquals("saat 8.30'da", w("saat sekiz buçukta"))
        assertEquals("Siparişiniz 14 ekimde saat 15.30'da kargoya verildi.", w("Siparişiniz on dört ekimde saat on beş otuzda kargoya verildi."))
        assertEquals("", w("  "))
    }

    @Test
    fun ctcGreedyMergesRepeatsAndDropsBlank() {
        val pieces = listOf("▁mer", "haba", "▁g", "<0xC3>", "<0xBC>", "n", "<unk>")
        val classes = pieces.size + 1   // + blank
        val blank = classes - 1
        val best = listOf(0, 0, blank, 1, 1, blank, 2, 3, 4, 4, blank, 5, 6)
        val probs = FloatArray(best.size * classes) { -10f }
        best.forEachIndexed { f, c -> probs[f * classes + c] = 0f }
        assertEquals("merhaba gün", CtcText.greedy(probs, best.size, classes, pieces))
        // a repeat after a blank is a new letter
        val again = FloatArray(3 * classes) { -10f }
        listOf(0, blank, 0).forEachIndexed { f, c -> again[f * classes + c] = 0f }
        assertEquals("mer mer", CtcText.greedy(again, 3, classes, pieces))
    }
}
