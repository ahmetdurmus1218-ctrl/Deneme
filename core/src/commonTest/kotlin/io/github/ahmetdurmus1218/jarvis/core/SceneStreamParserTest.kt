package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.scene.GorselTip
import io.github.ahmetdurmus1218.jarvis.core.scene.Sahne
import io.github.ahmetdurmus1218.jarvis.core.scene.SceneStreamParser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SceneStreamParserTest {
    private val json = """```json
{"sahneler":[{"ses":"Birinci sahne.","gorsel":{"tip":"sayi","deger":"8.848,86","birim":"m"}},
{"ses":"İkinci \"tırnaklı\" } sahne.","gorsel":{"tip":"liste","ogeler":["a","b{"]}}],
"detay":"**detay**","kaynaklar":[{"baslik":"Everest","tur":"wikipedia"}]}
```"""

    @Test
    fun emitsEachSceneAsSoonAsItCloses() {
        val scenes = mutableListOf<Sahne>()
        val parser = SceneStreamParser { scenes += it }
        // "}}," = end of the visual object, end of the first scene, separator
        val firstSceneClose = json.indexOf("}},") + 1
        for ((i, c) in json.withIndex()) {
            parser.feed(c.toString())
            if (i == firstSceneClose - 1) assertEquals(0, scenes.size, "not before the scene's closing brace")
            if (i == firstSceneClose) assertEquals(1, scenes.size, "right after the scene's closing brace")
        }
        assertEquals(2, scenes.size)
        assertEquals("Birinci sahne.", scenes[0].ses)
        assertEquals(GorselTip.SAYI, scenes[0].gorsel?.tip)
        assertEquals("İkinci \"tırnaklı\" } sahne.", scenes[1].ses)
        assertEquals(listOf("a", "b{"), scenes[1].gorsel?.ogeler)
        val outcome = parser.finish()
        assertIs<SceneStreamParser.Outcome.Parsed>(outcome)
        assertEquals("**detay**", outcome.reply.detay)
        assertEquals("Everest", outcome.reply.kaynaklar.single().baslik)
    }

    @Test
    fun wholeReplyInOneChunkWorks() {
        val scenes = mutableListOf<Sahne>()
        val parser = SceneStreamParser { scenes += it }
        parser.feed(json)
        assertEquals(2, scenes.size)
    }

    @Test
    fun brokenJsonIsReported() {
        val parser = SceneStreamParser { }
        parser.feed("{\"sahneler\":[{\"ses\":\"yarım")
        val outcome = parser.finish()
        assertIs<SceneStreamParser.Outcome.Broken>(outcome)
        assertEquals(0, outcome.scenesEmitted)
    }

    @Test
    fun plainTextFallbackStripsJsonNoise() {
        val s = SceneStreamParser.plainTextScene("{\"sahneler\": [ {\"ses\": \"Merhaba efendim")
        assertTrue(s.ses.contains("Merhaba efendim"))
        assertTrue(!s.ses.contains("{"))
    }

    @Test
    fun keysInsideNestedObjectsDoNotOpenSceneArray() {
        val scenes = mutableListOf<Sahne>()
        val parser = SceneStreamParser { scenes += it }
        parser.feed("{\"x\":{\"sahneler\":[{\"ses\":\"yanlış\"}]},\"sahneler\":[{\"ses\":\"doğru\"}]}")
        assertEquals(listOf("doğru"), scenes.map { it.ses })
    }

    @Test
    fun aReplyWithAForgottenBraceIsReadAsWritten() {
        fun read(raw: String) = SceneStreamParser { }.apply { feed(raw) }.finish()
        val open = """{"sahneler":[{"ses":"Aylık kiran 24.500 lira.","gorsel":{"tip":"sayi","deger":"24.500","birim":"TL"},"detay":"Her ayın ilk \"beş\" günü.","kaynaklar":[{"baslik":"Kira sözleşmesi","tur":"belge"}]}"""
        val reply = assertIs<SceneStreamParser.Outcome.Parsed>(read(open)).reply
        assertEquals("Aylık kiran 24.500 lira.", reply.sahneler.single().ses)
        assertEquals("24.500", reply.sahneler.single().gorsel?.deger)
        assertEquals("Her ayın ilk \"beş\" günü.", reply.detay)
        assertEquals("Kira sözleşmesi", reply.kaynaklar.single().baslik)

        val two = assertIs<SceneStreamParser.Outcome.Parsed>(read("""{"sahneler":[{"ses":"Bir.","gorsel":{"tip":"yok"},{"ses":"İki."}],"detay":"Uzun bir
açıklama. Yarıda kal""")).reply
        assertEquals(listOf("Bir.", "İki."), two.sahneler.map { it.ses })
        assertEquals("Uzun bir\naçıklama.", two.detay)

        assertIs<SceneStreamParser.Outcome.Broken>(read("""{"arac_cagrilari":[{"ad":"hesapla","girdi":{"ifade":"2+2"}"""))
        assertIs<SceneStreamParser.Outcome.Broken>(read("Merhaba, düz yazı."))
    }

    @Test
    fun theWorkingOutBeforeTheScenesIsNotShown() {
        val scenes = mutableListOf<Sahne>()
        val parser = SceneStreamParser { scenes += it }
        parser.feed("""{"dusun":"12/3=4; \"sahneler\" 12-4=8; 8+5=13","sahneler":[{"ses":"13 elması olur."}]""")
        assertEquals(listOf("13 elması olur."), scenes.map { it.ses }, "said before the text ends")
        val reply = assertIs<SceneStreamParser.Outcome.Parsed>(parser.finish()).reply
        assertEquals(listOf("13 elması olur."), reply.sahneler.map { it.ses })
        assertEquals(null, reply.detay)
    }

    @Test
    fun aQuoteInsideTheTextDoesNotEndIt() {
        fun read(raw: String) = assertIs<SceneStreamParser.Outcome.Parsed>(SceneStreamParser { }.apply { feed(raw) }.finish()).reply
        val r = read("""{"sahneler":[{"ses":"Mesajı "kısa" tuttum.","gorsel":{"tip":"yok"}}],"detay":"**Mesaj:**\n\n"Merhaba, yardımın için "çok" teşekkür ederim."\n\nİyi günler.","kaynaklar":[]}""")
        assertEquals("Mesajı \"kısa\" tuttum.", r.sahneler.single().ses)
        assertEquals("**Mesaj:**\n\n\"Merhaba, yardımın için \"çok\" teşekkür ederim.\"\n\nİyi günler.", r.detay)
        // Cut off by the length limit in the middle of such a text.
        assertEquals("Şöyle yaz: \"Merhaba.\" Sonra devam et.", read("""{"sahneler":[{"ses":"Olur."}],"detay":"Şöyle yaz: "Merhaba." Sonra devam et. Ve""").detay)
    }
}
