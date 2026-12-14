package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.media.CueTranslation
import io.github.ahmetdurmus1218.jarvis.core.media.DubTrack
import io.github.ahmetdurmus1218.jarvis.core.media.SlidePlan
import io.github.ahmetdurmus1218.jarvis.core.media.Subtitles.Cue
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MediaMakingTest {
    @Test
    fun translatedLinesKeepTheirTimesAndMissingOnesStay() = runTest {
        val cues = List(25) { Cue(it * 1000L, it * 1000L + 900, "line $it") }
        var calls = 0
        val out = CueTranslation.translate(cues, toTurkish = true) { _, user ->
            calls++
            // The model skips line 2 and adds chatter; numbers it was not asked for are ignored.
            user.lines().filterNot { it.startsWith("2. ") }.joinToString("\n") { it.replace("line", "satır") } + "\n99. fazladan"
        }
        assertEquals(2, calls)
        assertEquals(cues.map { it.startMs to it.endMs }, out.map { it.startMs to it.endMs })
        assertEquals("satır 0", out[0].text)
        assertEquals("line 1", out[1].text)
        assertEquals("satır 24", out[24].text)
    }

    @Test
    fun numberedAnswersInOtherShapesAreRead() {
        assertEquals(listOf("bir", "iki", "c"), CueTranslation.read("1) bir\n 2 - iki\n", listOf("a", "b", "c")))
        assertEquals(listOf("a", "b"), CueTranslation.read(null, listOf("a", "b")))
    }

    @Test
    fun slidesComeFromTheModelOrFromTheTextItself() {
        val json = """Tabii: {"slaytlar":[{"baslik":"Ay","metin":"Dünya'nın uydusu","ses":"Ay, Dünya'nın uydusudur."},{"baslik":"","metin":"x"}]}"""
        val cards = SlidePlan.read(json)
        assertEquals(1, cards.size)
        assertEquals("Ay", cards[0].title)
        assertTrue(SlidePlan.read("bozuk {").isEmpty())

        val text = "Ay Dünya'nın tek doğal uydusudur. Çapı 3474 km'dir. Yüzeyi kraterlerle kaplıdır. Gelgitlere yol açar."
        val made = SlidePlan.fromText("Ay", text, intro = false)
        assertEquals("Ay", made[0].title)
        assertTrue(made.size >= 2)
        // Nothing that is not in the text.
        made.drop(1).forEach { c -> c.text.lines().forEach { assertTrue(it in text, it) } }
        assertEquals(1, SlidePlan.fromText("Ay", text, intro = true).size)
        assertEquals(3.0, SlidePlan.seconds(24_000, 24_000, "kısa"))
        assertEquals(4.6, SlidePlan.seconds(96_000, 24_000, ""), 1e-9)
    }

    @Test
    fun dubbedSpeechStartsOnItsLineAndYieldsToTheNext() {
        val rate = 1000
        val cues = listOf(Cue(0, 900, "a"), Cue(1000, 1900, "b"), Cue(5000, 5500, "c"))
        val speech = listOf(FloatArray(800) { 0.5f }, FloatArray(2000) { 0.5f }, FloatArray(3000) { 0.25f })
        val placed = DubTrack.place(cues, speech, rate)
        assertEquals(listOf(0, 1000, 5000), placed.map { it.startSample })
        assertEquals(800, placed[0].samples.size)
        // 2000 samples into a 4000-sample slot: no speeding up.
        assertEquals(2000, placed[1].samples.size)
        // The last line may run on.
        val track = DubTrack.mix(placed, 6000)
        assertEquals(8000, track.size)
        assertEquals(0f, track[950])
        assertEquals(0.5f, track[1500])

        // Too long for its slot: sped up, but never past MAX_SPEED.
        val tight = DubTrack.place(listOf(Cue(0, 900, "a"), Cue(1000, 1900, "b")), listOf(FloatArray(3000), FloatArray(10)), rate)
        assertEquals((3000 / DubTrack.MAX_SPEED).toInt(), tight[0].samples.size)
        val resampled = DubTrack.resample(floatArrayOf(0f, 1f), 3)
        assertEquals(0.5f, resampled[1])
    }
}

class Wav16Test {
    @Test
    fun aWavComesBackAsItWasWritten() {
        val s = FloatArray(1600) { kotlin.math.sin(it / 10.0).toFloat() * 0.5f }
        val (back, rate) = io.github.ahmetdurmus1218.jarvis.core.media.Wav16.read(io.github.ahmetdurmus1218.jarvis.core.media.AudioChunks.wav(s, 22_050))!!
        assertEquals(22_050, rate)
        assertEquals(s.size, back.size)
        for (i in s.indices) assertEquals(s[i], back[i], 1e-4f)
        assertEquals(null, io.github.ahmetdurmus1218.jarvis.core.media.Wav16.read("not a wav".encodeToByteArray()))
    }
}
