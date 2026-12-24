package io.github.ahmetdurmus1218.jarvis.core.pc

import io.github.ahmetdurmus1218.jarvis.core.router.QuickCommand
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PcCommandsTest {
    private fun cmd(t: String) = PcCommands.parse(t)?.command

    @Test
    fun scrollingBothOnRicksPageAndOnOthers() {
        for (t in listOf("aşağı kaydır", "Rick, sayfayı aşağı kaydır", "biraz daha aşağı in", "aşağı in lütfen")) {
            assertEquals(PcCommands.Parsed(PcCommand.Scroll(PcScroll.DOWN), loose = true), PcCommands.parse(t), t)
        }
        assertEquals(PcCommands.Parsed(PcCommand.Scroll(PcScroll.UP), loose = true), PcCommands.parse("yukarı çık"))
        assertEquals(PcCommands.Parsed(PcCommand.Scroll(PcScroll.DOWN)), PcCommands.parse("tarayıcıda aşağı kaydır"))
        assertEquals(PcCommands.Parsed(PcCommand.Scroll(PcScroll.DOWN)), PcCommands.parse("YouTube'da aşağı in"))
        assertEquals(PcCommand.Scroll(PcScroll.BOTTOM), cmd("sayfanın sonuna git"))
        assertEquals(PcCommand.Scroll(PcScroll.BOTTOM), cmd("en alta in"))
        assertEquals(PcCommand.Scroll(PcScroll.TOP), cmd("sayfanın başına çık"))
        assertEquals(PcCommand.Scroll(PcScroll.TOP), cmd("en üste çık"))
        assertIs<PcCommand.ScrollTo>(cmd("yorumlara in"))
        assertIs<PcCommand.ScrollTo>(cmd("videonun yorumlarına in").let { it ?: cmd("yorumlara git") })
        assertEquals("iletişim", (cmd("iletişim bölümüne in") as PcCommand.ScrollTo).said)
    }

    @Test
    fun tabsAndPages() {
        val want = mapOf(
            "yeni sekme aç" to PcKey.NEW_TAB, "bu sekmeyi kapat" to PcKey.CLOSE_TAB, "kapattığım sekmeyi geri aç" to PcKey.REOPEN_TAB, "sonraki sekmeye geç" to PcKey.NEXT_TAB,
            "önceki sekme" to PcKey.PREVIOUS_TAB, "sayfayı yenile" to PcKey.REFRESH, "videoyu tam ekran yap" to PcKey.FULL_SCREEN, "önceki sayfaya dön" to PcKey.BACK, "tarayıcıda geri git" to PcKey.BACK,
            "enter'a bas" to PcKey.ENTER,
        )
        for ((t, k) in want) assertEquals(PcCommand.Key(k), cmd(t), t)
        assertTrue(PcCommands.parse("geri git")!!.loose)
        assertTrue(!PcCommands.parse("tarayıcıda geri git")!!.loose)
    }

    @Test
    fun pressingByName() {
        assertEquals(PcCommand.Press("Kaydet'e"), cmd("Kaydet'e bas"))
        assertEquals(PcCommand.Press("Oturum aç", PcRole.BUTTON), cmd("Oturum aç düğmesine tıkla"))
        assertEquals(PcCommand.Press("Kaydet ve kapat'a"), cmd("Kaydet ve kapat'a bas"))
        assertEquals(PcCommand.Press("Hakkımızda", PcRole.LINK), cmd("Rick, Hakkımızda linkine tıklar mısın"))
        assertEquals(PcCommand.Press("Satın al, hemen", PcRole.BUTTON, exact = true), cmd("“Satın al, hemen” düğmesine bas"))
        assertEquals(PcCommand.PressNth(PcNth.VIDEO, 1), cmd("ilk videoyu aç"))
        assertEquals(PcCommand.PressNth(PcNth.VIDEO, 3), cmd("üçüncü videoya tıkla"))
        assertEquals(PcCommand.PressNth(PcNth.RESULT, 2), cmd("2. sonucu aç"))
        assertEquals(PcCommand.SkipAd, cmd("reklamı geç"))
        assertEquals(PcCommand.SkipAd, cmd("reklamı atla"))
    }

    @Test
    fun ordinaryTalkIsNotForTheScreen() {
        for (t in listOf(
            "frene nasıl basılır", "bana bir isim seç", "en iyisini seç", "bir şiir yaz", "bana mektup yaz", "saat kaç", "müziği durdur", "sesi kıs", "Chrome aç", "hava nasıl", "ne yapıyorsun",
            "YouTube'dan Tarkan aç", "ışığı kapat", "feneri kapat", "bir kedi resmi göster", "Atatürk kimdir", "bunu özetle", "şunu yaz: merhaba", "müziği aç ve sesi kıs", "alarm kur",
            "Ankara nerede", "deprem nerede oldu", "en yakın eczane nerede", "bana masal anlat", "köpek beslemek için ne lazım", "ayağına bas", "ben gelince ne oluyor", "sus", "dur",
            "Word'de tablo nasıl yapılır", "Excel nedir", "notlarıma yaz", "nota yaz: süt al", "Türkiye'nin başkenti neresi", "bilgisayar nedir", "ram nedir", "ekran kartı nedir",
        )) assertNull(PcCommands.parse(t)?.takeIf { !(it.command is PcCommand.Move && !(it.command as PcCommand.Move).sure) && !(it.command is PcCommand.OpenFile && !(it.command as PcCommand.OpenFile).sure) }, t)
    }

    @Test
    fun typing() {
        assertEquals(PcCommand.Type("ucuz bilet", "arama"), cmd("arama kutusuna ucuz bilet yaz"))
        assertEquals(PcCommand.Type("ucuz bilet", "arama", enter = true), cmd("arama kutusuna ucuz bilet yaz ve ara"))
        assertEquals(PcCommand.Type("Ahmet Çınar, İzmir", "Ad Soyad"), cmd("“Ad Soyad” alanına \"Ahmet Çınar, İzmir\" yaz"))
        assertEquals(PcCommand.Type("Yarın 14.00'te geliyorum", null), cmd("ekrana Yarın 14.00'te geliyorum yaz"))
        assertEquals(PcCommand.Type("Sayın yetkili,\nbilginize.", null), cmd("buraya yaz: Sayın yetkili,\nbilginize."))
        assertEquals(PcCommand.Type(null, "Ad Soyad"), cmd("“Ad Soyad” alanına yaz"))
    }

    @Test
    fun showingWithoutPressing() {
        assertEquals("yazdır", (cmd("yazdır düğmesi nerede") as PcCommand.Show).name)
        assertEquals("ayarlar", (cmd("ekranda ayarlar nerede") as PcCommand.Show).name)
        assertEquals("kaydet", (cmd("kaydet düğmesini göster") as PcCommand.Show).name)
    }

    @Test
    fun windows() {
        assertEquals(PcCommand.Move(PcMove.MINIMIZE), cmd("pencereyi küçült"))
        assertEquals(PcCommand.Move(PcMove.CLOSE), cmd("bu pencereyi kapat"))
        assertEquals(PcCommand.Move(PcMove.CLOSE, "Chrome'u"), cmd("Chrome'u kapat"))
        assertEquals(PcCommand.Move(PcMove.LEFT, "Word'ü"), cmd("Word'ü sola al"))
        assertEquals(PcCommand.SideBySide(), cmd("iki pencereyi yan yana koy"))
        assertEquals(PcCommand.SideBySide("Chrome", "Word'ü"), cmd("Chrome ile Word'ü yan yana koy"))
        assertEquals(PcCommand.Desktop, cmd("masaüstünü göster"))
        assertEquals(PcCommand.Front("Spotify", open = true), cmd("Spotify penceresine geç"))
        assertEquals(PcCommand.Front("Chrome'a", open = true), cmd("Chrome'a geç"))
    }

    @Test
    fun files() {
        assertEquals(PcCommand.OpenFile("vergi beyannamesi", null, false, null), cmd("vergi beyannamesi dosyasını aç"))
        assertEquals(PcCommand.OpenFile("", PcFileKind.PDF, true, "Downloads"), cmd("son indirdiğim PDF'i aç"))
        assertEquals(PcCommand.OpenFile("butce 2025", PcFileKind.EXCEL, false, null), cmd("bütçe 2025 excelini aç"))
        assertEquals(PcCommand.OpenFile("", PcFileKind.FOLDER, false, "Downloads"), cmd("indirilenler klasörünü aç"))
        assertEquals(PcCommand.OpenFile("tatil", PcFileKind.PICTURE, false, null, sure = false), cmd("tatil resmini aç"))
    }

    @Test
    fun state() {
        assertEquals(PcCommand.State(PcStateKind.entries.toSet()), cmd("bilgisayarın durumu nasıl"))
        assertEquals(PcCommand.State(setOf(PcStateKind.DISK)), cmd("diskte ne kadar yer kaldı"))
        assertEquals(PcCommand.State(setOf(PcStateKind.DISK)), cmd("C diskinde ne kadar yer var").let { it ?: cmd("diskimde ne kadar yer var") })
        assertEquals(PcCommand.State(setOf(PcStateKind.DISK)), cmd("bilgisayarda ne kadar yer var"))
        assertEquals(PcCommand.State(setOf(PcStateKind.DISK)), cmd("bilgisayarımda kaç GB yer kaldı"))
        assertEquals(PcCommand.State(setOf(PcStateKind.MEMORY)), cmd("ram ne kadar dolu"))
        assertEquals(PcCommand.State(setOf(PcStateKind.GPU)), cmd("ekran kartı ne durumda"))
    }

    @Test
    fun severalInOneSentence() {
        val s = cmd("Chrome aç, yeni sekme aç ve aşağı kaydır") as PcCommand.Steps
        assertEquals(listOf<Any?>(QuickCommand.OpenApp("chrome"), null, null), s.steps.map { it.quick })
        assertEquals(listOf(null, PcCommand.Key(PcKey.NEW_TAB), PcCommand.Scroll(PcScroll.DOWN)), s.steps.map { it.pc })
        val y = cmd("YouTube'dan Barış Manço aç, ilk videoyu aç, tam ekran yap") as PcCommand.Steps
        assertEquals(3, y.steps.size)
        assertEquals(PcCommand.PressNth(PcNth.VIDEO, 1), y.steps[1].pc)
        val r = cmd("Google'da Troya antik kenti ara, ilk sonucu aç ve özetle") as PcCommand.Steps
        assertIs<PcCommand.ReadPage>(r.steps[2].pc)
    }

    @Test
    fun ownCommands() {
        assertEquals(PcCommand.SaveOwn("işe başla", listOf("Chrome aç", "Spotify aç")), cmd("işe başla deyince Chrome aç, Spotify aç"))
        assertEquals(PcCommand.SaveOwn("film gecesi", listOf("sesi aç", "YouTube'dan fragman aç", "tam ekran yap")), cmd("yeni komut: film gecesi = sesi aç, YouTube'dan fragman aç, tam ekran yap"))
        assertEquals(PcCommand.ListOwn, cmd("komutlarım neler"))
        assertEquals(PcCommand.DeleteOwn("işe başla"), cmd("işe başla komutunu sil"))
        assertEquals(PcCommand.Watch(null), cmd("beni izle"))
        assertEquals(PcCommand.WatchEnd, cmd("izlemeyi bitir"))
        assertNull(PcCommands.parse("sen gelince mutlu oluyorum deyince güldü"))
    }

    @Test
    fun answersToWhichOne() {
        for ((t, n) in mapOf("2" to 2, "ikincisi" to 2, "ilki" to null, "birinci" to 1, "üç" to 3, "2 numara" to 2, "sonuncusu" to -1, "evet" to null, "Chrome aç" to null)) assertEquals(n, PcCommands.choice(t), t)
    }

    @Test
    fun workWithoutARecipe() {
        assertEquals("Word'de yazı tipini büyüt", (cmd("benim yerime Word'de yazı tipini büyüt") as PcCommand.Goal).goal)
    }
}
