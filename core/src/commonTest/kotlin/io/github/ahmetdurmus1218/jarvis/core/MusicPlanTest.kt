package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.media.MusicPlan
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MusicPlanTest {
    @Test
    fun asksForMusicAreRecognised() {
        val a = assertNotNull(MusicPlan.parse("Bana yaz tatili hakkında neşeli bir şarkı yap"))
        assertFalse(a.instrumental)
        assertEquals(MusicPlan.DEFAULT_SECONDS, a.seconds)
        val b = assertNotNull(MusicPlan.parse("30 saniyelik sakin bir fon müziği hazırla"))
        assertTrue(b.instrumental)
        assertEquals(30, b.seconds)
        assertEquals(120, MusicPlan.parse("2 dakikalık sözsüz bir müzik besteler misin")!!.seconds)
        assertEquals(MusicPlan.MAX_SECONDS, MusicPlan.parse("10 dakikalık bir şarkı yap")!!.seconds)
        assertNotNull(MusicPlan.parse("annem için bir doğum günü şarkısı söyle"))
    }

    @Test
    fun playingAndFileJobsAreNotMusicMaking() {
        assertNull(MusicPlan.parse("Tarkan Şımarık şarkısını çal"))
        assertNull(MusicPlan.parse("Spotify'dan Duman müzik aç"))
        assertNull(MusicPlan.parse("videonun müziğini mp3 yap"))
        assertNull(MusicPlan.parse("bana bir şarkı sözü öner"))
        assertNull(MusicPlan.parse("bugün hava nasıl"))
    }

    @Test
    fun theModelsAnswerBecomesASong() {
        val ask = MusicPlan.parse("deniz hakkında bir şarkı yap")!!
        val answer = """Tabii! {"baslik":"Mavi Deniz","tarz":"turkish pop, acoustic guitar, warm female vocals","bpm":"96 bpm","sozler":"[Verse]\nDalgalar vurur kıyıya\n[Chorus]\nMavi deniz, mavi gök"} umarım beğenirsiniz"""
        val song = MusicPlan.read(answer, ask)
        assertEquals("Mavi Deniz", song.title)
        assertEquals(96, song.bpm)
        assertTrue(song.lyrics.startsWith("[Verse]\nDalgalar"))
        assertFalse(song.instrumental)
        val req = Json.parseToJsonElement(MusicPlan.request(song, "lm.gguf", "dit.gguf")).jsonObject
        assertEquals("tr", req["vocal_language"]!!.jsonPrimitive.content)
        assertEquals(60, req["duration"]!!.jsonPrimitive.int)
        assertEquals("mp3", req["output_format"]!!.jsonPrimitive.content)
        assertEquals("Mavi Deniz", MusicPlan.fileName(song))
    }

    @Test
    fun aBrokenAnswerStillGivesASong() {
        val ask = MusicPlan.parse("deniz hakkında sözsüz bir müzik yap")!!
        val song = MusicPlan.read("bunu yapamam", ask)
        assertTrue(song.instrumental)
        assertEquals("Deniz", song.title)
        val req = Json.parseToJsonElement(MusicPlan.request(song, "lm.gguf", "dit.gguf")).jsonObject
        assertEquals("unknown", req["vocal_language"]!!.jsonPrimitive.content)
        assertEquals(MusicPlan.INSTRUMENTAL, req["lyrics"]!!.jsonPrimitive.content)
        val sung = MusicPlan.read(null, MusicPlan.parse("bir şarkı yap")!!)
        assertTrue(sung.lyrics.startsWith("[Verse]"))
        assertEquals("Rick'in şarkısı", sung.title)
    }
}
