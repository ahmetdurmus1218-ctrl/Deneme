package io.github.ahmetdurmus1218.jarvis.ui

import io.github.ahmetdurmus1218.jarvis.core.assistant.Emotion
import io.github.ahmetdurmus1218.jarvis.core.tts.CepFrontend
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CepVoiceTest {
    private val manifestJson = """
        {"name":"Ahenk Cep","version":1,"sample_rate":48000,"hop":4,"fps":25,"latent_dim":2,"d":3,
         "vocab":["<pad>","<unk>"," ",".","a","b","r","e","k"],
         "styles":["neutral","angry","calm","cheerful","empathetic","sad","surprised","laughter"],
         "defaults":{"steps":3,"cfg":2.0},
         "limits":{"max_word_frames":250,"max_frames":3000,"window":5,"context":2},
         "files":{"text":{"fp32":{"file":"text.onnx","bytes":1,"sha256":"x"}}}}
    """.trimIndent()

    /** Each letter lasts 2 frames; each step adds 1 to every latent; the decoder writes frame index × 10 + channel 0. */
    private class Fake : CepGraphs {
        var style = -1L
        var steps = 0
        val decodeSizes = mutableListOf<Int>()
        var closed = false
        override fun text(ids: LongArray, style: Long): Pair<FloatArray, FloatArray> {
            this.style = style
            return FloatArray(ids.size * 3) to FloatArray(ids.size) { 2f }
        }
        override fun cond(h: FloatArray, durations: FloatArray, word: LongArray, wordStart: LongArray, frameWord: LongArray, framePos: FloatArray) =
            FloatArray(frameWord.size * 3)
        override fun step(x: FloatArray, cond: FloatArray, frames: Int, t: Float, dt: Float, cfg: Float): FloatArray {
            steps++
            assertEquals(2f, cfg)
            return FloatArray(x.size) { x[it] + 1f }
        }
        override fun decode(z: FloatArray, frames: Int): FloatArray {
            decodeSizes += frames
            // z is [latent × frames]: channel 0 is z[0 until frames]. Each frame → hop (4) samples of its channel-0 value.
            return FloatArray(frames * 4) { z[it / 4] }
        }
        override fun close() { closed = true }
    }

    @Test
    fun manifestParsesAndRejectsNonsense() {
        val m = CepManifest.parse(manifestJson)
        assertEquals(48000, m.sampleRate)
        assertEquals(setOf(' ', '.', 'a', 'b', 'r', 'e', 'k'), m.letters)
        assertEquals(3, m.defaults.steps)
        assertFailsWith<IllegalArgumentException> { CepManifest.parse(manifestJson.replace("\"hop\":4", "\"hop\":0")) }
    }

    @Test
    fun renderRunsEveryStepAndStitchesDecoderWindows() {
        val fake = Fake()
        val synth = CepSynth(fake, CepManifest.parse(manifestJson))
        // "bak." = 4 letters × 2 frames = 8 frames → windows [0,5) and [5,8) with 2 frames of context.
        val audio = synth.render(CepFrontend.Piece("bak.", 0f), style = "sad", seed = 7)
        assertEquals(5L, fake.style)
        assertEquals(3, fake.steps)
        assertEquals(listOf(7, 5), fake.decodeSizes) // [0,7) and [3,8)
        assertEquals(8 * 4, audio.size)
        // The stitched audio is frame by frame the same as decoding all latents at once: noise + 3.
        val noise = CepSynth.gaussian(8 * 2, 7)
        for (f in 0 until 8) for (k in 0 until 4) assertTrue(abs(audio[f * 4 + k] - (noise[f * 2] + 3f)) < 1e-5f)
    }

    @Test
    fun pauseIsAppendedAndUnknownStyleFallsBackToNeutral() {
        val fake = Fake()
        val synth = CepSynth(fake, CepManifest.parse(manifestJson))
        val audio = synth.render(CepFrontend.Piece("ek.", 0.25f), style = "nope")
        assertEquals(0L, fake.style)
        assertEquals(6 * 4 + 12000, audio.size)
        assertTrue(audio.takeLast(12000).all { it == 0f })
        synth.close()
        assertTrue(fake.closed)
    }

    @Test
    fun sameSeedSameNoise() {
        assertContentEquals(CepSynth.gaussian(33, 1), CepSynth.gaussian(33, 1))
        val g = CepSynth.gaussian(20_000, 3)
        val mean = g.average()
        val varc = g.map { (it - mean) * (it - mean) }.average()
        assertTrue(abs(mean) < 0.05 && abs(varc - 1) < 0.05, "mean $mean var $varc")
    }

    @Test
    fun feelingsPickAStyleTheVoiceKnows() {
        val styles = CepManifest.parse(manifestJson).styles
        Emotion.entries.forEach { assertTrue(CepSynth.styleOf(it) in styles) }
        assertEquals("empathetic", CepSynth.styleOf(Emotion.SAD))
    }
}
