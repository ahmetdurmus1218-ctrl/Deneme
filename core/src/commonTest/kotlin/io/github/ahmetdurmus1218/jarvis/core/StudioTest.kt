package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.GenerationConfig
import io.github.ahmetdurmus1218.jarvis.core.llm.LlmEngine
import io.github.ahmetdurmus1218.jarvis.core.router.Guide
import io.github.ahmetdurmus1218.jarvis.core.studio.Colors
import io.github.ahmetdurmus1218.jarvis.core.studio.Studio
import io.github.ahmetdurmus1218.jarvis.core.studio.StudioScene
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StudioTest {
    private val noModel = Studio(model = { null }, clock = { 0L })

    @Test
    fun productAndTimedTurnsWorkOffline() = runTest {
        val box = assertNotNull(noModel.draw("3D ürün kutusu çiz", null).scene)
        val label = StudioScene.PackagePrint("Ada & Çay", "149,90 ₺")
        val saved = assertNotNull(StudioScene.fromJson(box.copy(packagePrint = label).toJson()))
        for (seconds in listOf(6, 10, 15, 120)) {
            val rotated = assertNotNull(noModel.draw("$seconds saniyede döndür", saved).scene)
            assertEquals(60.0 / seconds, rotated.spin)
            assertEquals(label, rotated.packagePrint)
            assertEquals(saved.objects, rotated.objects)
        }
        assertEquals(saved, noModel.draw("0 saniyede döndür", saved).scene)
        assertEquals(3.0, noModel.draw("döndür", saved).scene?.spin)
        assertEquals(null, StudioScene.sanitize(saved.copy(objects = emptyList())).packagePrint)
    }

    @Test
    fun readyDrawingsNeedNoModel() = runTest {
        val r = noModel.draw("Güneş sistemini çiz, Satürn'ün halkası olsun", null)
        assertEquals(Studio.How.TEMPLATE, r.how)
        val s = assertNotNull(r.scene)
        assertEquals(8, s.objects.count { it.group == "Gezegenler" && it.label != null })
        assertTrue(s.objects.any { it.id == "saturn-halka" })
        assertEquals(Studio.How.TEMPLATE, noModel.draw("DNA'yı 3D çiz", null).how)
        assertEquals("Oksijen atomu", noModel.draw("oksijen atomu çiz", null).scene?.title)
        assertEquals("Su (H₂O)", noModel.draw("su molekülünü göster", null).scene?.title)
        assertEquals("Ev", noModel.draw("bir ev çiz", null).scene?.title)
    }

    @Test
    fun aShapeWithColourAndCount() = runTest {
        val s = assertNotNull(noModel.draw("3 kırmızı küp çiz", null).scene)
        val cubes = s.objects.filter { it.shape == "box" && it.group != "Zemin" }
        assertEquals(3, cubes.size)
        assertTrue(cubes.all { it.color == Colors.words["kirmizi"] })
    }

    @Test
    fun quickEditsChangeOnlyWhatWasNamed() = runTest {
        val solar = assertNotNull(noModel.draw("güneş sistemini çiz", null).scene)
        val red = noModel.draw("Mars'ı mavi yap", solar)
        assertEquals(Studio.How.EDIT, red.how)
        val mars = red.scene!!.objects.first { it.label == "Mars" }
        assertEquals(Colors.words["mavi"], mars.color)
        assertEquals(solar.objects.first { it.label == "Venüs" }.color, red.scene!!.objects.first { it.label == "Venüs" }.color)

        val big = noModel.draw("Dünya'yı büyüt", solar).scene!!
        assertTrue(big.objects.first { it.label == "Dünya" }.size[0] > solar.objects.first { it.label == "Dünya" }.size[0])

        val gone = noModel.draw("Jüpiter'i sil", solar).scene!!
        assertNull(gone.objects.firstOrNull { it.label == "Jüpiter" })

        val still = noModel.draw("durdur", solar).scene!!
        assertFalse(still.animate)
        assertFalse(noModel.draw("etiketleri gizle", solar).scene!!.labels)
        assertEquals("Güneş sistemi", noModel.draw("ölçekli yap", solar).scene!!.title)
    }

    @Test
    fun aPoolInTheGarden() = runTest {
        val house = assertNotNull(noModel.draw("ev çiz", null).scene)
        val withPool = noModel.draw("bahçeye havuz ekle", house).scene!!
        assertTrue(withPool.objects.any { it.id == "havuz" })
        val blueRoof = noModel.draw("çatıyı mavi yap", house).scene!!
        assertEquals(Colors.words["mavi"], blueRoof.objects.first { it.id == "cati" }.color)
    }

    @Test
    fun chartsAndFlowsFromTheUsersOwnWords() = runTest {
        val chart = assertNotNull(noModel.draw("elma 3, armut 5, muz 2,5 grafiği", null).scene)
        assertEquals(StudioScene.MODE_CHART, chart.mode)
        assertEquals(listOf(3.0, 5.0, 2.5), chart.bars.map { it.value })
        assertEquals(listOf("Elma", "Armut", "Muz"), chart.bars.map { it.label })
        val flow = assertNotNull(noModel.draw("fikir -> taslak -> test -> yayın", null).scene)
        assertEquals(StudioScene.MODE_DIAGRAM, flow.mode)
        assertEquals(4, flow.nodes.size)
        assertEquals(3, flow.edges.size)
    }

    @Test
    fun withoutAModelUnknownThingsAreExplained() = runTest {
        val r = noModel.draw("bir uzay gemisi çiz", null)
        assertEquals(Studio.How.NONE, r.how)
        assertNull(r.scene)
        assertTrue(r.said.contains("dil modeli"))
    }

    private class Fake(private val reply: String) : LlmEngine {
        override val id = "fake"
        var calls = 0
        override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> { calls++; return flowOf(reply) }
    }

    @Test
    fun theModelWritesDataThatIsKeptInBounds() = runTest {
        val fake = Fake("""Tamam: {"say":"Bir roket çizdim.","title":"Roket","objects":[{"id":"govde","shape":"capsule","pos":[0,999,0],"size":[0.5,3],"color":"beyaz"},{"id":"x","shape":"script","color":"#zzz"}]}""")
        val r = Studio(model = { fake }, clock = { 0L }).draw("bir roket çiz", null)
        assertEquals(Studio.How.MODEL, r.how)
        assertEquals("Bir roket çizdim.", r.said)
        val s = r.scene!!
        assertEquals(100.0, s.objects[0].pos[1])
        assertEquals("#F4F7FA", s.objects[0].color)
        assertEquals("sphere", s.objects[1].shape)
        assertEquals("#38D6FF", s.objects[1].color)
    }

    @Test
    fun brokenJsonIsAskedForAgainOnce() = runTest {
        val fake = Fake("bunu çizemem")
        val r = Studio(model = { fake }, clock = { 0L }).draw("bir uçak çiz", null)
        assertEquals(Studio.How.NONE, r.how)
        assertEquals(2, fake.calls)
    }

    @Test
    fun chartNumbersNotInTheRequestAreMarked() {
        val (s, _) = Studio.parse("""{"mode":"chart","bars":[{"label":"A","value":3,"text":"3"},{"label":"B","value":7.2,"text":"7,2"}]}""", "A 3, B bilmiyorum grafiği")!!
        assertTrue(s.bars[0].verified)
        assertFalse(s.bars[1].verified)
        assertEquals("kaynak yok · doğrulanmadı", s.source)
    }
}

class GuideTest {
    @Test
    fun aLostUserIsShownTheRightPlace() {
        val s = assertNotNull(Guide.suggest("Evimin planını çizmek istiyorum ama nerede yapacağımı bilmiyorum"))
        assertEquals(Guide.Tab.STUDIO, s.place.tab)
        assertTrue(s.said.startsWith("Bunun yeri: Stüdyo"))
        val photo = assertNotNull(Guide.suggest("Kağıda çizdiğim şeyin fotoğrafından çizim yapmak istiyorum ama nasıl?"))
        assertEquals(Guide.Place.STUDIO_IMAGE, photo.place)
        assertEquals(Guide.Place.TODO, Guide.suggest("Yapılacaklar listem nerede?")?.place)
        assertEquals(Guide.Place.MODELS, Guide.suggest("Model indirmeyi nereden yaparım")?.place)
        assertEquals(Guide.Place.VOICE, Guide.suggest("Rick'in sesini değiştirmek istiyorum ama nasıl")?.place)
        assertEquals(Guide.Place.LINK, Guide.suggest("Bilgisayarla nasıl bağlanırım?")?.place)
    }

    @Test
    fun ordinaryQuestionsAreNotGuided() {
        assertNull(Guide.suggest("Everest kaç metre?"))
        assertNull(Guide.suggest("Güneş sistemini çiz"))
        assertNull(Guide.suggest("Saat kaç"))
    }

    @Test
    fun stepsNameTheTabAndSection() {
        assertEquals(listOf("Sol üstteki ☰ menüsünü açın (PC'de solda durur), oradan \"Stüdyo\"ya dokunun.", "Sonra yazı kutusunun üstündeki \"Fotoğraftan\" düğmesine dokunun."), Guide.Place.STUDIO_IMAGE.steps())
        assertEquals("Rick → Yapılacaklar", Guide.Place.TODO.path)
        assertEquals(listOf("Yazı kutusunun yanındaki ＋ düğmesine, oradan \"Yapılacaklar\" satırına dokunun."), Guide.Place.TODO.steps())
        assertEquals(listOf("Sohbet ekranında yazın ya da mikrofona dokunup konuşun."), Guide.Place.CHAT.steps())
        assertEquals(listOf("Sol üstteki ☰ menüsünü açın (PC'de solda durur), en alttaki \"Ayarlar\"a dokunun.", "Sonra \"Ses ve dinleme\" satırına dokunun."), Guide.Place.VOICE.steps())
        assertEquals("Ayarlar → Görünüm", Guide.Place.THEME.path)
        assertEquals(3, Guide.Tab.entries.size, "three tabs (D87)")
    }

    @Test
    fun drawRequestsOpenTheStudio() {
        assertTrue(Guide.isDrawRequest("Güneş sistemini çiz"))
        assertTrue(Guide.isDrawRequest("DNA'yı 3D göster"))
        assertTrue(Guide.isDrawRequest("fotosentezi şemayla anlat"))
        assertFalse(Guide.isDrawRequest("Everest kaç metre?"))
        assertFalse(Guide.isDrawRequest("çizgi film önerir misin"))
        assertFalse(Guide.isDrawRequest("nerede çizim yapabilirim"))
        // D102: making a video is asked in the chat too; watching or asking about one is not.
        assertTrue(Guide.isDrawRequest("Koşan bir at videosu yap"))
        assertTrue(Guide.isDrawRequest("uzayda dönen gezegen animasyonu oluştur"))
        assertTrue(Guide.isDrawRequest("denizde yüzen yunus videosu hazırla"))
        assertFalse(Guide.isDrawRequest("YouTube'dan kedi videosu aç"))
        assertFalse(Guide.isDrawRequest("bu video ne anlatıyor"))
        assertFalse(Guide.isDrawRequest("video izlemek istiyorum"))
        assertTrue(Guide.isOverview("Ne yapabilirim burada?"))
    }
}
