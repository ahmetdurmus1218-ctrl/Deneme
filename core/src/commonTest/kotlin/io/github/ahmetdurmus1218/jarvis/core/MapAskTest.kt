package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.map.MapAsk
import io.github.ahmetdurmus1218.jarvis.core.map.MapIcons
import io.github.ahmetdurmus1218.jarvis.core.map.Maneuver
import io.github.ahmetdurmus1218.jarvis.core.map.PlaceKind
import io.github.ahmetdurmus1218.jarvis.core.map.RoadWords
import io.github.ahmetdurmus1218.jarvis.core.map.Saved
import io.github.ahmetdurmus1218.jarvis.core.map.SavedPlaces
import io.github.ahmetdurmus1218.jarvis.core.map.LatLon
import io.github.ahmetdurmus1218.jarvis.core.map.Travel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MapAskTest {
    private fun ask(s: String) = MapAsk.parse(s)
    private fun go(s: String) = assertIs<MapAsk.Go>(ask(s), s)

    @Test
    fun theMapIsOpenedAndTheUserFindsThemself() {
        for (s in listOf("haritayı aç", "Harita", "haritayı göster", "Rick, haritayı açar mısın?", "navigasyonu aç")) assertEquals(MapAsk.Open, ask(s), s)
        for (s in listOf("neredeyim", "Neredeyim?", "şu an neredeyim", "burası neresi?", "konumum ne", "hangi sokaktayım", "hangi ilçedeyiz", "Rick neredeyim")) assertEquals(MapAsk.WhereAmI, ask(s), s)
        for (s in listOf("navigasyonu bitir", "navigasyonu kapat", "rotayı iptal et")) assertEquals(MapAsk.EndDrive, ask(s), s)
        for (s in listOf("ne kadar kaldı", "daha ne kadar yolumuz kaldı?", "kaç km kaldı", "ne zaman varırız")) assertEquals(MapAsk.HowFar, ask(s), s)
    }

    @Test
    fun directionsAreUnderstoodInManyWords() {
        go("Kızılay'a nasıl giderim?").let { assertEquals("Kızılay", it.to.said); assertEquals(listOf("Kızılay"), it.to.forms); assertNull(it.from); assertTrue(it.sure) }
        assertTrue("Kızılay" in go("Kızılaya nasıl giderim").to.forms)
        assertTrue("Atatürk Caddesi" in go("atatürk caddesine yol tarifi").to.forms.map { it.replaceFirstChar { c -> 'A' }.replace(" c", " C") })
        go("Ankara'dan İzmir'e rota çiz").let { assertEquals("Ankara", it.from!!.said); assertEquals("İzmir", it.to.said) }
        go("Ankaradan İzmire nasıl gidilir").let { assertEquals("Ankara", it.from!!.said); assertTrue("İzmir" in it.to.forms) }
        go("Ankara İzmir arası kaç km".replace("Ankara İzmir", "Ankara ile İzmir")).let { assertEquals("Ankara", it.from!!.said); assertEquals("İzmir", it.to.said); assertTrue(!it.sure) }
        go("Beşiktaş'tan Kadıköy'e kaç kilometre").let { assertEquals("Beşiktaş", it.from!!.said); assertTrue(!it.sure) }
        go("yürüyerek müzeye nasıl giderim").let { assertEquals(Travel.FOOT, it.by); assertTrue("müze" in it.to.forms) }
        assertEquals(Travel.BIKE, go("bisikletle sahile nasıl giderim").by)
        assertTrue(go("paralı yol olmadan Ankara'dan İstanbul'a yol tarifi").avoidTolls)
        go("Dolmabahçe Sarayı'na götür").let { assertEquals("Dolmabahçe Sarayı", it.to.said); assertTrue(it.start) }
        go("beni eve götür").let { assertEquals(Saved.Kind.HOME, it.to.own); assertTrue(it.sure && it.start) }
        assertEquals(Saved.Kind.WORK, go("işe götür").to.own)
        assertEquals("Eskişehir", go("Eskişehir'e navigasyon aç").to.said)
    }

    @Test
    fun theNearestIsAskedByKind() {
        fun near(s: String) = assertIs<MapAsk.Nearest>(ask(s), s)
        assertEquals(PlaceKind.PHARMACY, near("en yakın eczane nerede").kind)
        assertEquals(PlaceKind.PHARMACY, near("yakındaki eczaneler").kind)
        assertEquals(PlaceKind.PHARMACY, near("en yakın nöbetçi eczane").kind)
        assertEquals(PlaceKind.FUEL, near("yakınlarda benzinlik var mı?").kind)
        assertEquals(PlaceKind.ASSEMBLY, near("en yakın toplanma alanı").kind)
        assertEquals(PlaceKind.ATM, near("en yakın atm").kind)
        assertEquals(PlaceKind.HOTEL, near("bu civarda otel var mı").kind)
        near("en yakın hastaneye götür").let { assertEquals(PlaceKind.HOSPITAL, it.kind); assertTrue(it.go && it.urgent) }
        near("en yakın eczaneye nasıl giderim").let { assertEquals(PlaceKind.PHARMACY, it.kind); assertTrue(it.go) }
        assertEquals(PlaceKind.POLICE, near("en yakın karakol").kind)
    }

    @Test
    fun placesAreShownAndKept() {
        assertEquals("Kızılay", assertIs<MapAsk.Show>(ask("haritada Kızılay'ı göster")).place.said)
        assertEquals("Galata Kulesi", assertIs<MapAsk.Show>(ask("Galata Kulesi haritada nerede")).place.said)
        assertEquals(MapAsk.Keep(Saved.Kind.HOME), ask("burası evim"))
        assertEquals(MapAsk.Keep(Saved.Kind.WORK), ask("burası iş yerim"))
        assertEquals(MapAsk.Keep(Saved.Kind.CAR), ask("arabayı buraya park ettim"))
        assertEquals(MapAsk.Keep(Saved.Kind.MARK), ask("burayı işaretle"))
        assertEquals(MapAsk.BackTo(Saved.Kind.CAR), ask("arabam nerede?"))
        assertEquals(MapAsk.BackTo(Saved.Kind.CAR), ask("arabamı nereye park ettim"))
        assertEquals(MapAsk.BackTo(Saved.Kind.MARK), ask("işaretime götür"))
    }

    @Test
    fun otherSentencesStayWithTheChat() {
        for (s in listOf("merhaba", "Ankara'nın nüfusu kaç", "bana bir hikaye anlat", "saat kaç", "yarın hava nasıl", "en yakın arkadaşım kim", "Fransa'nın başkenti neresi", "çayı kapatmayı hatırlat",
            "bu cümleyi İngilizceye çevir", "köpeğim nerede", "ışıkları aç", "en yakın dostum üzgün", "müziği aç", "")) assertNull(ask(s), s)
        // Said of other things too: only an exact place on the map makes it a way.
        for (s in listOf("Güneşten Dünyaya kaç km", "konuya geri dönelim", "sinemaya gidelim")) (ask(s) as? MapAsk.Go)?.let { assertTrue(!it.sure, s) }
    }

    @Test
    fun ownPlacesAreKeptOnceAndRead() {
        var file: String? = null
        val p = SavedPlaces({ file }, { file = it })
        p.keep(Saved(Saved.Kind.HOME, "Eski\tev", LatLon(39.9, 32.8))); p.keep(Saved(Saved.Kind.HOME, "Moda Caddesi", LatLon(40.98, 29.02)))
        repeat(30) { p.keep(Saved(Saved.Kind.RECENT, "Yer $it", LatLon(40.0 + it / 100.0, 29.0))) }
        assertEquals("Moda Caddesi", p[Saved.Kind.HOME]!!.name)
        assertEquals(1, p.all().count { it.kind == Saved.Kind.HOME }); assertEquals(15, p.all().count { it.kind == Saved.Kind.RECENT })
        assertEquals("Yer 29", p.all().first { it.kind == Saved.Kind.RECENT }.name)
        p.forgetRecent(); assertEquals(1, p.all().size)
        file = "bozuk\nHOME\tx\ty\tz"; assertTrue(p.all().isEmpty())
    }

    @Test
    fun everySignAndTurnHasAnIcon() {
        for (k in PlaceKind.entries) MapIcons.of(k)?.let { n -> assertTrue(MapIcons.rings(n).isNotEmpty() && MapIcons.rings(n).all { r -> r.all { it in -0.5f..24.5f } }, "$k $n") }
        for (m in Maneuver.entries) assertTrue(MapIcons.rings(MapIcons.of(m)).isNotEmpty(), "$m")
    }

    @Test
    fun turkishEndings() {
        assertEquals("Atatürk Caddesi'ne", RoadWords.toward("Atatürk Caddesi")); assertEquals("Ankara'ya", RoadWords.toward("Ankara")); assertEquals("Kadıköy'e", RoadWords.toward("Kadıköy"))
        assertEquals("Beşiktaş'ta", RoadWords.on("Beşiktaş")); assertEquals("İzmir'de", RoadWords.on("İzmir")); assertEquals("Bağdat Caddesi'nde", RoadWords.on("Bağdat Caddesi"))
        assertEquals("350 m", RoadWords.distance(351.0)); assertEquals("2,4 km", RoadWords.distance(2_410.0)); assertEquals("1 saat 25 dakika", RoadWords.spokenTime(5_100.0))
    }

    @Test
    fun homeAndWorkAreKeptHoweverItIsSaid() {
        for (t in listOf("burayı ev olarak kaydet", "Burayı evim olarak kaydet", "ev adresimi buraya kaydet", "burası benim evim", "burayı ev adresim olarak hatırla")) assertEquals(MapAsk.Keep(Saved.Kind.HOME), MapAsk.parse(t), t)
        for (t in listOf("burayı iş olarak kaydet", "burayı iş yerim olarak kaydet", "iş yerimi buraya kaydet", "burası iş yerim")) assertEquals(MapAsk.Keep(Saved.Kind.WORK), MapAsk.parse(t), t)
        assertEquals(null, MapAsk.parse("ev ödevimi kaydet"))
    }
}
