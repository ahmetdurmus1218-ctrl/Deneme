package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.tts.SpokenTurkish
import io.github.ahmetdurmus1218.jarvis.core.tts.TurkishPhonemizer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SpokenTurkishTest {
    private fun say(s: String) = SpokenTurkish.of(s)

    @Test
    fun foreignMoneyIsReadInTurkish() {
        assertEquals("on dokuz dolar doksan dokuz sent", say("$19.99"))
        assertEquals("bin iki yüz dolar", say("$1,200"))
        assertEquals("elli avro", say("50 €"))
        assertEquals("on iki avro elli sent", say("12,50 EUR"))
        assertEquals("beş sterlin", say("£5"))
        assertEquals("bin iki yüz elli lira elli kuruş", say("1.250,50 TL"))
    }

    @Test
    fun abbreviationsAreSaidInFull() {
        assertEquals("Elma, armut ve benzeri meyveler.", say("Elma, armut vb. meyveler."))
        assertEquals("Elma, armut vesaire. Sonra eve döndük.", say("Elma, armut vs. Sonra eve döndük."))
        assertEquals("profesör doktor Ayşe Yılmaz", say("Prof. Dr. Ayşe Yılmaz"))
        assertEquals("Atatürk caddesi numara on iki", say("Atatürk Cad. No. 12"))
        assertEquals("milattan önce beş yüz yılında", say("M.Ö. 500 yılında"))
        // A frequency at the end of a sentence stays a unit, not "hazreti".
        assertEquals("elli hertz.", say("50 Hz."))
    }

    @Test
    fun romanNumeralsBeforeANameAreOrdinals() {
        assertEquals("ikinci Dünya Savaşı", say("II. Dünya Savaşı"))
        assertEquals("üçüncü Selim", say("III. Selim"))
        assertEquals("on dördüncü Louis", say("XIV. Louis"))
        // Initials are not numerals.
        assertFalse(say("M. Kemal").contains("bininci"))
    }

    @Test
    fun fractionsNegativesAndUnits() {
        assertEquals("dörtte üç", say("3/4"))
        assertEquals("ikide bir", say("1/2"))
        assertEquals("yüzde beş", say("5/100"))
        assertEquals("eksi beş derece", say("-5 °C"))
        assertEquals("seksen metrekare", say("80 m²"))
        assertEquals("yüz yirmi kilometre hızla", say("120 km/sa"))
        assertEquals("üç kilovat saat", say("3 kWh"))
        assertEquals("iki yüz yirmi volt", say("220 V"))
        assertEquals("beş metre", say("5 m"))
        assertEquals("beş milyon", say("5 milyon"))
        assertEquals("üç ila beş gün", say("3-5 gün"))
    }

    @Test
    fun suffixesStayOnTheNumber() {
        assertEquals("bin dokuz yüz doksanlı yıllar", say("1990'lı yıllar"))
        assertEquals("saat on dörtte", say("saat 14:00'te"))
        assertEquals("yüzde ellisi", say("%50'si"))
        assertEquals("üçüncü kat", say("3. kat"))
    }

    @Test
    fun locativeFollowsVowelHarmony() {
        assertEquals("ikide", SpokenTurkish.locative("iki"))
        assertEquals("dörtte", SpokenTurkish.locative("dört"))
        assertEquals("onda", SpokenTurkish.locative("on"))
        assertEquals("altıda", SpokenTurkish.locative("altı"))
        assertEquals("üçte", SpokenTurkish.locative("üç"))
        assertEquals("binde", SpokenTurkish.locative("bin"))
    }

    @Test
    fun theBackupVoiceGetsTheSameReading() {
        // Piper's phonemizer reads the spoken form: no digit and no currency sign reaches it.
        val phonemes = TurkishPhonemizer.sentences("Fiyatı $20, yani %15 indirimli.").joinToString(" ")
        assertTrue(phonemes.none { it.isDigit() || it == '$' || it == '%' }, phonemes)
    }
}
