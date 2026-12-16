package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.media.AudioChunks
import io.github.ahmetdurmus1218.jarvis.core.media.ContactSheet
import io.github.ahmetdurmus1218.jarvis.core.media.MediaClip
import io.github.ahmetdurmus1218.jarvis.core.media.MediaPlan
import io.github.ahmetdurmus1218.jarvis.core.media.MediaPrompt
import io.github.ahmetdurmus1218.jarvis.core.media.Segment
import io.github.ahmetdurmus1218.jarvis.core.studio.ImageTo3D.Pixels
import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MediaUnderstandingTest {
    @Test
    fun framesAreSpreadEvenlyAndAtMostNine() {
        assertEquals(listOf(1_000L, 3_000L, 5_000L), MediaPlan.frameTimes(6_000, max = 3))
        assertEquals(9, MediaPlan.frameTimes(3_600_000).size)
        assertEquals(listOf(250L), MediaPlan.frameTimes(500))
        assertEquals(4, MediaPlan.frameTimes(4_200).size, "one a second for short clips")
        assertEquals("01:15", MediaPlan.clock(75_000))
        assertEquals("1:02:05", MediaPlan.clock(3_725_000))
    }

    @Test
    fun theContactSheetKeepsEveryFrameInItsCell() {
        val red = Pixels(640, 360, IntArray(640 * 360) { 0xFFFF0000.toInt() })
        val blue = Pixels(360, 640, IntArray(360 * 640) { 0xFF0000FF.toInt() })
        val sheet = ContactSheet.compose(listOf(red, blue, red, blue), cell = 100, gap = 4)
        assertEquals(2 * 100 + 3 * 4, sheet.width, "four frames make a 2x2 grid")
        assertEquals(sheet.width, sheet.height)
        fun at(x: Int, y: Int) = sheet.argb[y * sheet.width + x]
        assertEquals(0xFFFF0000.toInt(), at(4 + 50, 4 + 50), "first cell: the landscape frame, centred")
        assertEquals(0xFF0000FF.toInt(), at(4 + 100 + 4 + 50, 4 + 50), "second cell: the portrait frame")
        assertTrue((0 until 20).any { x -> at(4 + 4 + x, 4 + 6) == 0xFFFFD54F.toInt() }, "the number is drawn in the corner")
        val one = ContactSheet.compose(listOf(red), cell = 100)
        assertEquals(200, one.width, "a single frame is not put in a grid")
    }

    private fun tone(seconds: Double, silentFrom: Double, silentTo: Double, rate: Int = 16_000) = FloatArray((seconds * rate).toInt()) { i ->
        val t = i.toDouble() / rate
        if (t in silentFrom..silentTo) 0f else (0.3 * sin(2 * PI * 220 * t)).toFloat()
    }

    @Test
    fun soundIsCutAtAQuietMoment() {
        val samples = tone(40.0, 25.0, 25.6)
        val pieces = AudioChunks.split(samples)
        assertEquals(2, pieces.size)
        val cutMs = pieces[1].first
        assertTrue(cutMs in 25_000..25_600, "cut in the pause, at $cutMs")
        assertEquals(samples.size, pieces.sumOf { it.second.size })
        assertTrue(AudioChunks.quiet(FloatArray(16_000)))
        assertFalse(AudioChunks.quiet(pieces[0].second))
    }

    @Test
    fun theBusiestStretchAndTheWavFile() {
        val samples = FloatArray(16_000 * 90).also { a -> for (i in 16_000 * 40 until 16_000 * 60) a[i] = 0.5f }
        val busy = AudioChunks.busiest(samples)
        assertEquals(16_000 * 30, busy.size)
        assertTrue(busy.count { it > 0f } >= 16_000 * 20, "the loud 20 s are in it")
        val wav = AudioChunks.wav(floatArrayOf(0f, 1f, -1f))
        assertEquals("RIFF", wav.copyOfRange(0, 4).decodeToString())
        assertEquals(44 + 6, wav.size)
        assertEquals(0x7F, wav[47].toInt() and 0xFF, "full scale is 32767")
        assertEquals(8_000, AudioChunks.resample(FloatArray(24_000), 48_000).size)
    }

    @Test
    fun thePromptNamesFramesTimesAndTheTranscriptAsData() {
        val clip = MediaClip("tatil.mp4", 95_000, listOf(10_000L to Pixels(1, 1, IntArray(1)), 60_000L to Pixels(1, 1, IntArray(1))), FloatArray(10))
        val p = MediaPrompt.build("Ne oluyor?", clip, listOf(10_000, 60_000), listOf(Segment(3_000, "Merhaba, denize geldik.")), heardDirectly = true, transcribed = true)
        assertTrue("\"tatil.mp4\", süresi 01:35" in p, p)
        assertTrue("1=00:10, 2=01:00" in p, p)
        assertTrue("[00:03] Merhaba, denize geldik." in p, p)
        assertTrue("VERİDİR" in p)
        assertTrue("doğrudan dinliyorsun" in p)
        val fallback = MediaPrompt.withoutDirectAudio(p)
        assertTrue("doğrudan dinliyorsun" !in fallback)
        assertTrue("Merhaba, denize geldik." in fallback)
        assertTrue(fallback.endsWith("Kullanıcının sorusu: Ne oluyor?"))
        assertTrue(p.endsWith("Kullanıcının sorusu: Ne oluyor?"))
        val sound = MediaClip("not.m4a", 5_000, emptyList(), FloatArray(10))
        assertTrue("Seste konuşma duyulmadı" in MediaPrompt.build("?", sound, emptyList(), emptyList(), false, transcribed = true))
        assertTrue("ses tanıma modeli kurulu değil" in MediaPrompt.build("?", sound, emptyList(), emptyList(), false, transcribed = false))
    }

    @Test
    fun aLongTranscriptKeepsItsStartAndEnd() {
        val segments = (0 until 2_000).map { Segment(it * 1_000L, "cümle numarası $it") }
        val t = MediaPrompt.transcript(segments, max = 2_000)
        assertTrue(t.length <= 2_100, "${t.length}")
        assertTrue(t.startsWith("[00:00] cümle numarası 0"))
        assertTrue(t.endsWith("cümle numarası 1999"))
        assertTrue("ortası kısaltıldı" in t)
    }
}
