package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.media.FileTasks
import io.github.ahmetdurmus1218.jarvis.core.media.MediaPrompt
import io.github.ahmetdurmus1218.jarvis.core.media.Segment
import io.github.ahmetdurmus1218.jarvis.core.media.Subtitles
import io.github.ahmetdurmus1218.jarvis.core.stt.NoiseCheck
import io.github.ahmetdurmus1218.jarvis.core.stt.OwnerVoice
import io.github.ahmetdurmus1218.jarvis.core.stt.SpeakerGroups
import io.github.ahmetdurmus1218.jarvis.core.stt.SpeechTurns
import io.github.ahmetdurmus1218.jarvis.core.stt.VoicePrint
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VoiceEarTest {
    private val rate = 16_000

    /** A "voice": a tone that comes and goes (syllables), [seconds] long. */
    private fun talk(seconds: Double, hz: Double = 220.0, level: Float = 0.3f): FloatArray =
        FloatArray((seconds * rate).toInt()) { i ->
            val t = i.toDouble() / rate
            val on = sin(2 * PI * 4 * t) > -0.3
            if (on) (level * sin(2 * PI * hz * t)).toFloat() else 0f
        }

    private fun withNoise(x: FloatArray, level: Float, seed: Int = 1): FloatArray {
        val r = Random(seed)
        return FloatArray(x.size) { x[it] + (r.nextFloat() * 2 - 1) * level }
    }

    @Test
    fun noiseIsMeasuredAgainstTheVoice() {
        val clean = talk(3.0)
        assertTrue(NoiseCheck.snrDb(clean) > 40, "${NoiseCheck.snrDb(clean)}")
        assertFalse(NoiseCheck.noisy(clean))
        val loud = withNoise(clean, 0.15f)
        assertTrue(NoiseCheck.noisy(loud), "${NoiseCheck.snrDb(loud)}")
        // Silence, or a whisper of noise without speech, is not "noisy speech".
        assertFalse(NoiseCheck.noisy(FloatArray(rate * 2)))
        assertFalse(NoiseCheck.noisy(withNoise(FloatArray(rate * 2), 0.005f)))
    }

    @Test
    fun printsCompareByDirection() {
        val a = floatArrayOf(1f, 0f, 0f)
        assertEquals(1f, VoicePrint.cosine(a, floatArrayOf(5f, 0f, 0f)), 1e-6f)
        assertEquals(0f, VoicePrint.cosine(a, floatArrayOf(0f, 2f, 0f)), 1e-6f)
        assertEquals(0f, VoicePrint.cosine(a, floatArrayOf(1f, 0f)), "different sizes never match")
        assertTrue(VoicePrint.matches(a, floatArrayOf(0.9f, 0.3f, 0f)))
        assertFalse(VoicePrint.matches(a, floatArrayOf(0.3f, 0.9f, 0f)))
        val m = VoicePrint.mean(listOf(floatArrayOf(2f, 0f), floatArrayOf(0f, 10f)))
        assertEquals(m[0], m[1], 1e-6f)
    }

    @Test
    fun theOwnersPrintIsLearnedFromAFewRequests() {
        var v = OwnerVoice("m", 0, emptyList())
        assertFalse(v.ready)
        repeat(VoicePrint.LEARN) { i -> v = v.plus(floatArrayOf(1f, 0.1f * i, 0f), "m") }
        assertTrue(v.ready)
        assertEquals(VoicePrint.LEARN, v.samples)
        assertTrue(VoicePrint.cosine(v.array(), floatArrayOf(1f, 0.1f, 0f)) > 0.99f)
        // A print of another model starts over instead of mixing.
        val other = v.plus(floatArrayOf(0f, 1f), "other")
        assertEquals(1, other.samples)
        assertEquals("other", other.model)
    }

    @Test
    fun speakersAreGroupedInOrderOfAppearance() {
        val a = floatArrayOf(1f, 0f, 0f)
        val a2 = floatArrayOf(0.95f, 0.1f, 0f)
        val b = floatArrayOf(0f, 1f, 0f)
        val c = floatArrayOf(0f, 0f, 1f)
        assertEquals(listOf(1, 1, 2, 1, 3, 2), SpeakerGroups.label(listOf(a, a2, b, a, c, b)))
        // A piece too short to judge takes its neighbour's voice.
        assertEquals(listOf(1, 1, 2, 2), SpeakerGroups.label(listOf(a, null, b, null)))
        assertEquals(listOf(1, 1), SpeakerGroups.label(listOf(null, null)))
        assertEquals(listOf(1, 1, 1), SpeakerGroups.label(listOf(a, a2, a)))
    }

    @Test
    fun turnsAreCutAtPauses() {
        val gap = FloatArray(rate)
        val audio = talk(3.0) + gap + talk(4.0, 330.0) + gap + talk(2.5)
        val turns = SpeechTurns.split(audio)
        assertEquals(3, turns.size, turns.map { it.first }.toString())
        assertEquals(0L, turns[0].first)
        assertTrue(turns[1].first in 3000L..4000L, "${turns[1].first}")
        assertEquals(audio.size, turns.sumOf { it.second.size })
        // A long talk without pauses is still cut, at most every 15 seconds.
        val long = SpeechTurns.split(talk(40.0))
        assertTrue(long.all { it.second.size <= 15 * rate + rate }, long.map { it.second.size / rate }.toString())
    }

    @Test
    fun subtitlesAndTranscriptsSayWhoSpeaks() {
        val two = listOf(Segment(0, "Merhaba.", 1), Segment(3000, "Selam, nasılsın?", 2))
        val srt = Subtitles.srt(Subtitles.cues(two, 6000))
        assertTrue("[Konuşmacı 1] Merhaba." in srt, srt)
        assertTrue("[Konuşmacı 2] Selam" in srt, srt)
        assertTrue("Konuşmacı 2: Selam" in MediaPrompt.transcript(two))
        // One voice, or no speaker model: no labels.
        val one = listOf(Segment(0, "Merhaba.", 1), Segment(3000, "Nasılsın?", 1))
        assertFalse("Konuşmacı" in Subtitles.srt(Subtitles.cues(one, 6000)))
        assertFalse("Konuşmacı" in MediaPrompt.transcript(listOf(Segment(0, "Merhaba."))))
    }

    @Test
    fun cleaningNoiseIsAJobForSoundAndVideo() {
        assertEquals(FileTasks.Job.CleanNoise, FileTasks.parse("bu kaydın gürültüsünü temizle", FileTasks.Kind.AUDIO))
        assertEquals(FileTasks.Job.CleanNoise, FileTasks.parse("videodaki cızırtıyı al, sesi temizle", FileTasks.Kind.VIDEO))
        assertTrue(FileTasks.Job.CleanNoise in FileTasks.offers(FileTasks.Kind.AUDIO))
        assertTrue(FileTasks.Job.CleanNoise !in FileTasks.offers(FileTasks.Kind.DOCUMENT))
        assertTrue(FileTasks.parse("gürültü kirliliği nedir", FileTasks.Kind.DOCUMENT) != FileTasks.Job.CleanNoise)
    }
}
