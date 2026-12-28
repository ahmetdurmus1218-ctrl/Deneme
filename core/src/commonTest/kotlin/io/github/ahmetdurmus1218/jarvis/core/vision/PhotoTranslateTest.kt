package io.github.ahmetdurmus1218.jarvis.core.vision

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest

class PhotoTranslateTest {
    private fun block(t: String) = SignReader.Block(t, 0f, 0f, 1f, 0.1f)
    private fun reading(vararg t: String, sure: Int = 92) = SignReader.Reading(t.map(::block), sure, SignReader.Script.LATIN)

    @Test
    fun knowsWhenAPhotoIsToBeTranslated() {
        for (q in listOf(
            PhotoTranslate.QUESTION, "çevir", "bunu çevir", "Türkçeye çevir", "bunu türkçeye çevirir misin", "tabelayı çevir", "bu yazıyı çevir lütfen",
            "menüyü çevirsene", "burada ne yazıyor Türkçe", "bunun Türkçesi ne", "Türkçesini söyle", "tercüme et", "translate this", "Türkçe ne yazıyor",
            "ilacın prospektüsünü çevir", "bu uyarıyı tercüme eder misin", "ekrandaki yazıyı çevir",
        )) assertEquals("Türkçe", PhotoTranslate.wanted(q), q)
        assertEquals("İngilizce", PhotoTranslate.wanted("bu tabelayı İngilizceye çevir"))
        assertEquals("Almanca", PhotoTranslate.wanted("bunun Almancası ne"))
        assertEquals("Türkçe", PhotoTranslate.wanted("İngilizceden Türkçeye çevir"))
        for (q in listOf(
            "bu ne", "yazıyı oku", "bunu yazıya çevir", "kış manzarasına çevir", "karakaleme çevir", "PDF'e çevir", "resmi sağa çevir", "siyah beyaza çevir",
            "çizgi filme çevir", "ne yazıyor", "bu yazı İngilizce mi", "arka planı denize çevir", "bu fotoğrafı videoya çevir",
        )) assertNull(PhotoTranslate.wanted(q), q)
    }

    @Test
    fun asksForThePhotoOnlyWhenOneIsMeant() {
        for (q in listOf("tabelayı çevir", "fotoğraftaki yazıyı Türkçeye çevir", "menüyü çevirir misin", "kamerayla şu yazıyı çevir")) assertTrue(PhotoTranslate.needsPhoto(q), q)
        for (q in listOf("bunu Türkçeye çevir", "Almancaya çevir: menü nerede", "\"menü\" İngilizceye çevir", "menü İngilizce ne demek", "iyi geceleri Almancaya çevir")) {
            assertFalse(PhotoTranslate.needsPhoto(q), q)
        }
    }

    @Test
    fun tellsTheLanguage() {
        assertEquals("Almanca", PhotoTranslate.language("Vor Öffnen der Tür Gerät ausschalten!"))
        assertEquals("Fransızca", PhotoTranslate.language("Défense d'entrer sans autorisation. La boulangerie est fermée le lundi"))
        assertEquals("İspanyolca", PhotoTranslate.language("El baño está al fondo a la derecha"))
        assertEquals("İtalyanca", PhotoTranslate.language("La fermata è stata spostata più avanti. Vietato fumare"))
        assertEquals("Portekizce", PhotoTranslate.language("Não toque na máquina em movimento"))
        assertEquals("İngilizce", PhotoTranslate.language("Keep out of this area"))
        assertEquals("Türkçe", PhotoTranslate.language("Lütfen çimlere basmayınız. Yüksek gerilim, ölüm tehlikesi"))
        assertEquals("Rusça", PhotoTranslate.language("Посторонним вход воспрещён"))
        assertEquals("Ukraynaca", PhotoTranslate.language("Вхід заборонено"))
        assertEquals("Yunanca", PhotoTranslate.language("Απαγορεύεται το κάπνισμα"))
        assertEquals("Arapça", PhotoTranslate.language("ممنوع الدخول\nNo entry for anybody"))
        assertEquals("Farsça", PhotoTranslate.language("لطفا سیگار نکشید پارکینگ"))
        assertEquals("Japonca", PhotoTranslate.language("喫煙はご遠慮ください"))
        assertEquals("Çince", PhotoTranslate.language("请勿吸烟"))
        assertEquals("Korece", PhotoTranslate.language("출입 금지"))
        // Not enough to say: no guess.
        assertNull(PhotoTranslate.language("Касса"))
        assertNull(PhotoTranslate.language("Hilton 24"))
    }

    @Test
    fun putsTheAnswerBackToItsPieces() {
        val b = listOf(block("ACHTUNG"), block("Nicht rauchen"), block("230 V"))
        assertEquals(listOf("DİKKAT", "Sigara içmeyin", "230 V"), PhotoTranslate.parse(b, "[1] DİKKAT\n[2] Sigara içmeyin\n[3] 230 V", "Türkçe").map { it.text })
        assertEquals(listOf("Dikkat", "Sigara içmeyin", "230 V"), PhotoTranslate.parse(b, "İşte çeviri:\n1. Dikkat\n2) Sigara içmeyin\n**3:** 230 V", "Türkçe").map { it.text })
        // Turkish capitals and a minus belong to the words, not to the number in front of them.
        assertEquals(listOf("İzinsiz girilmez", "Şimdi çıkın", "-18 °C"), PhotoTranslate.parse(b, "[1] İzinsiz girilmez\n[2]Şimdi çıkın\n[3] -18 °C", "Türkçe").map { it.text })
        assertEquals(listOf("Dikkat", null, null), PhotoTranslate.parse(b, "[1] Dikkat", "Türkçe").map { it.text })
        // A translation over two lines, one of them starting with a number of its own.
        assertEquals(listOf("Dikkat", "Sigara 7. katta içilmez", "230 V"), PhotoTranslate.parse(b, "[1] Dikkat\n[2] Sigara\n7. katta içilmez\n[3] 230 V", "Türkçe").map { it.text })
        assertEquals("Çimlere basmayın", PhotoTranslate.parse(listOf(block("Rasen nicht betreten")), "Çimlere basmayın", "Türkçe").single().text)
        // Handed back untranslated: said so, not shown as a translation. A name may stay.
        assertNull(PhotoTranslate.parse(listOf(block("Bitte nicht auf den Rasen treten")), "[1] Bitte nicht auf den Rasen treten", "Türkçe").single().text)
        assertEquals("Hotel Adler", PhotoTranslate.parse(listOf(block("Hotel Adler")), "[1] Hotel Adler", "Türkçe").single().text)
    }

    @Test
    fun signsHaveTheirFixedTurkish() = runTest {
        for ((sign, turkish) in listOf(
            "小心 地滑" to "Dikkat, kaygan zemin", "주차 금지" to "Park yasak", "DÉFENSE D’ENTRER" to "Girilmez", "Defense d'entrer" to "Girilmez", "Hochspannung – Lebensgefahr" to null,
            "Посторонним вход воспрещен" to "Görevli olmayan giremez", "Απαγορευεται το καπνισμα" to "Sigara içilmez", "مَخرَج الطوارئ" to "Acil çıkış",
            "Kein Trinkwasser" to "İçilmez, içme suyu değildir", "Trinkwasser" to "İçme suyu", "Agua no potable" to "İçilmez, içme suyu değildir",
            "关闭" to null, "Exit through the gift shop" to null,
        )) assertEquals(turkish, SignPhrases.of(sign), sign)
        val twice = SignPhrases.ENTRIES.groupBy({ it.first }, { it.second }).filter { it.value.toSet().size > 1 }
        assertTrue(twice.isEmpty(), "one sign, one meaning: $twice")
        assertNull(SignPhrases.of("GIFT"), "a gift shop is not poison")
        val asked = ArrayList<String>()
        val t = PhotoTranslator({ _, user, _ -> asked += user; "[1] Lütfen kaygan zemine dikkat ediniz" }, { _, _, _ -> null })
        val r = t.translate(reading("非常口", "清洁中，小心地滑，请绕行", "禁煙"), ByteArray(0), "Türkçe")
        assertEquals(listOf("Acil çıkış", "Lütfen kaygan zemine dikkat ediniz", "Sigara içilmez"), r.pairs.map { it.text }) // in the order of the picture
        assertTrue("小心地滑 = Dikkat, kaygan zemin" in asked.single() && "非常口" !in asked.single(), asked.toString())
        // Into another language the list does not speak.
        t.translate(reading("非常口"), ByteArray(0), "Almanca")
        assertTrue("非常口" in asked.last())
    }

    @Test
    fun whatIsOnThePlateIsToldToTheModel() {
        fun food(t: String) = MenuWords.within(t).map { it.second }
        assertEquals(listOf("alabalık"), food("Forelle vom Grill"))
        assertEquals(listOf("domuz eti"), food("Schweineschnitzel mit Pommes"))
        assertEquals(listOf("jambon (domuz eti)", "mantar"), food("Crêpe jambon-champignons"))
        assertEquals(listOf("sığır eti"), food("BŒUF BOURGUIGNON"))
        assertEquals(listOf("domuz eti"), food("青椒炒猪肉"))
        assertEquals(listOf("yer fıstığı"), food("May contain PEANUTS."))
        assertEquals(emptyList(), food("Hamburg Hauptbahnhof, Entrance, Champs-Élysées")) // not ham, not a duck
        val twice = MenuWords.ENTRIES.groupBy({ it.first }, { it.second }).filter { it.value.toSet().size > 1 }
        assertTrue(twice.isEmpty(), "one word, one food: $twice")
        assertTrue("forelle = alabalık" in PhotoTranslate.request(listOf(block("Forelle vom Grill")), "Almanca"))
        assertFalse("alabalık" in PhotoTranslate.request(listOf(block("Forelle vom Grill")), "Almanca", "İngilizce"))
    }

    @Test
    fun gravelIsNotWritingAndAShortSignIs() {
        fun tsv(vararg w: Pair<String, Int>) = w.withIndex().joinToString("\n") { (i, p) -> "5\t1\t${i + 1}\t1\t1\t1\t${100 + i * 70}\t${20 + i * 40}\t40\t20\t${p.second}\t${p.first}" }
        val gravel = tsv("ee" to 61, "Pri" to 55, "Ter" to 62, "ay" to 48, "ote" to 58, "DE" to 64, "By" to 52, "CELA" to 57, "ER" to 60, "na." to 45)
        assertNull(SignReader.read(1100, 800) { gravel })
        assertEquals("EXIT", SignReader.read(1100, 800) { tsv("EXIT" to 64) }?.text)
        assertEquals("WC", SignReader.read(1100, 800) { tsv("WC" to 85, "ry" to 41) }?.text)
        assertEquals(listOf("Ausgang", "Gleis"), SignReader.read(1100, 800) { tsv("Ausgang" to 70, "Gleis" to 66, "x." to 50) }?.blocks?.map { it.text })
    }

    @Test
    fun noticesALostNumber() {
        assertFalse(PhotoTranslate.lost("Ouvert de 9 h à 19 h, café 2,50 €", "09.00-19.00 arası açık, kahve 2.50 €"))
        assertFalse(PhotoTranslate.lost("Take 2 tablets", "İki tablet alın"))
        assertFalse(PhotoTranslate.lost("Open until 5 p.m.", "Saat 17.00'ye kadar açık"))
        assertFalse(PhotoTranslate.lost("مفتوح ٢٤ ساعة", "24 saat açık"))
        assertFalse(PhotoTranslate.lost("10 000 V", "10.000 V"))
        assertTrue(PhotoTranslate.lost("Max. 150 mg", "En çok 15 mg"))
        assertTrue(PhotoTranslate.lost("Take 2 tablets every 8 hours", "Her saat iki tablet alın"))
        assertTrue(PhotoTranslate.lost("Tel 555 01 23", "Telefon numarası"))
    }

    @Test
    fun translatesPieceByPieceAndAsksOnceMore() = runTest {
        val asked = ArrayList<String>()
        val t = PhotoTranslator({ system, user, _ ->
            assertTrue("komut" in system)
            asked += user
            if (asked.size == 1) "[1] Dikkat\n[2] Günde 3 kez alın" else "[1] Günde 2 kez alın"
        }, { _, _, _ -> null })
        val r = t.translate(reading("Achtung bitte nicht öffnen", "Take the pill 2 times a day"), ByteArray(0), "Türkçe")
        assertEquals(listOf("Dikkat", "Günde 2 kez alın"), r.pairs.map { it.text })
        assertEquals(2, asked.size)
        assertEquals("Dikkat. Günde 2 kez alın.", r.said)
        assertTrue("Take the pill 2 times a day\n→ Günde 2 kez alın" in assertNotNull(r.detail))
        assertFalse("⚠" in r.detail!!)
    }

    @Test
    fun saysWhenANumberStaysWrongOrTheReadingIsPoor() = runTest {
        val t = PhotoTranslator({ _, _, _ -> "[1] En çok 15 mg alın" }, { _, _, _ -> null })
        val d = assertNotNull(t.translate(reading("Do not take more than 150 mg", sure = 60), ByteArray(0), "Türkçe").detail)
        assertTrue("sayı" in d && "net okunmadı" in d, d)
    }

    @Test
    fun longPagesGoInParts() = runTest {
        val page = Array(30) { "Der Zug nach München fährt heute von Gleis ${it + 40} ab und kommt später an." }
        val steps = ArrayList<String>()
        val t = PhotoTranslator({ _, user, _ ->
            Regex("\\[(\\d+)] .*Gleis (\\d+)").findAll(user).joinToString("\n") { "[${it.groupValues[1]}] Tren ${it.groupValues[2]}. perondan kalkıyor" }
        }, { _, _, _ -> null })
        val r = t.translate(reading(*page), ByteArray(0), "Türkçe") { steps += it }
        assertEquals(30, r.pairs.size)
        assertEquals("Tren 69. perondan kalkıyor", r.pairs.last().text)
        assertTrue(steps.size > 2 && steps.last().startsWith("Çeviriyorum… "), steps.toString())
    }

    @Test
    fun honestWithoutABrainWithoutWritingAndInTurkish() = runTest {
        val none = PhotoTranslator({ _, _, _ -> null }, { _, _, _ -> null })
        assertEquals(PhotoTranslate.NO_BRAIN, none.translate(reading("Bitte nicht hinauslehnen"), ByteArray(0), "Türkçe").said)
        assertEquals("Bitte nicht hinauslehnen", none.translate(reading("Bitte nicht hinauslehnen"), ByteArray(0), "Türkçe").detail)
        // A sign everybody knows needs no brain.
        val sign = none.translate(reading("NICHT RAUCHEN!", "Bitte nicht hinauslehnen"), ByteArray(0), "Türkçe")
        assertEquals(listOf("Sigara içilmez", null), sign.pairs.map { it.text })
        assertEquals(PhotoTranslate.NOTHING, none.translate(null, ByteArray(0), "Türkçe").said)
        assertTrue(none.translate(reading("Lütfen çimlere basmayınız, yasaktır"), ByteArray(0), "Türkçe").said.startsWith("Bu yazı zaten Türkçe"))
        val sees = PhotoTranslator({ _, _, _ -> null }, { _, _, _ -> "Exit\nÇıkış" })
        assertEquals(PhotoTranslate.BY_EYE, sees.translate(null, ByteArray(0), "Türkçe").said)
        val seesNothing = PhotoTranslator({ _, _, _ -> null }, { _, _, _ -> "YOK." })
        assertEquals(PhotoTranslate.NOTHING, seesNothing.translate(null, ByteArray(0), "Türkçe").said)
    }

    @Test
    fun keepsWhatWasTranslatedWhenTheTimeIsUp() = runTest {
        var n = 0
        val t = PhotoTranslator({ _, user, _ -> if (n++ == 0) user.lines().filter { it.startsWith("[") }.joinToString("\n") { it.substringBefore(']') + "] çeviri" } else { delay(10_000_000); "" } }, { _, _, _ -> null })
        val r = t.translate(reading(*Array(30) { "Diese Tür bleibt bitte immer geschlossen und wird nicht benutzt" }), ByteArray(0), "Türkçe", limitMs = 5_000)
        assertTrue(r.pairs.any { it.text != null } && r.pairs.any { it.text == null })
        assertTrue("Bazı parçalar çevrilemedi" in r.detail!!)
    }

    @Test
    fun readsWhichWayUpAPhotoIs() {
        fun jpeg(orientation: Int, little: Boolean): ByteArray {
            fun s(v: Int) = if (little) listOf(v and 255, v shr 8) else listOf(v shr 8, v and 255)
            val tiff = (if (little) listOf(0x49, 0x49) else listOf(0x4d, 0x4d)) + s(42) + (if (little) listOf(8, 0, 0, 0) else listOf(0, 0, 0, 8)) +
                s(1) + s(0x0112) + s(3) + (if (little) listOf(1, 0, 0, 0) else listOf(0, 0, 0, 1)) + s(orientation) + listOf(0, 0, 0, 0, 0, 0)
            val body = "Exif".map { it.code } + listOf(0, 0) + tiff
            return (listOf(0xff, 0xd8, 0xff, 0xe0, 0, 4, 0, 0, 0xff, 0xe1) + listOf((body.size + 2) shr 8, (body.size + 2) and 255) + body + listOf(0xff, 0xd9)).map { it.toByte() }.toByteArray()
        }
        for (little in listOf(true, false)) {
            assertEquals(1, Exif.quarterTurns(jpeg(6, little)))
            assertEquals(3, Exif.quarterTurns(jpeg(8, little)))
            assertEquals(2, Exif.quarterTurns(jpeg(3, little)))
            assertEquals(0, Exif.quarterTurns(jpeg(1, little)))
        }
        val good = jpeg(6, true)
        for (n in 0..good.size) Exif.quarterTurns(good.copyOf(n)) // cut anywhere: no crash
        assertEquals(0, Exif.quarterTurns("not a picture".encodeToByteArray()))
    }
}
