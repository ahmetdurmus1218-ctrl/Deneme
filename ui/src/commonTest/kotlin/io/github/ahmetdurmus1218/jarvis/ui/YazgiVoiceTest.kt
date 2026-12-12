package io.github.ahmetdurmus1218.jarvis.ui

import io.github.ahmetdurmus1218.jarvis.core.tts.YazgiFrontend
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class YazgiVoiceTest {
    private fun recipe(silence: Int = 9) = YazgiRecipe(
        name = "yazgi-tts-1", revision = "x", sampleRate = 24_000, frameSamples = 1920, chars = YazgiFrontend.CHARS,
        silence = List(16) { silence }, sampling = YazgiRecipe.Sampling(),
        voices = listOf(YazgiRecipe.Voice("male-01", "erkek", List(4 * 512) { 0f }), YazgiRecipe.Voice("female-01", "kadin", List(4 * 512) { 1f })),
    )

    /**
     * Each chunk speaks [frames] frames whose first code counts up from 100, then ends. The decoder writes
     * each frame's first code into all of its samples, so the joined audio shows which frames were spoken.
     */
    private class Fake(val frames: Int) : YazgiGraphs {
        var prefills = 0
        var steps = 0
        var openCaches = 0
        var voiceSum = 0f
        val decoded = mutableListOf<Int>()

        inner class C : YazgiGraphs.Cache {
            init { openCaches++ }
            override fun close() { openCaches-- }
        }

        private fun talk(done: Int): YazgiGraphs.Talk {
            val logits = FloatArray(2049) { -50f }
            if (done >= frames) logits[YazgiRecipe.EOS] = 50f else logits[100 + done] = 50f
            return YazgiGraphs.Talk(logits, FloatArray(512) { done.toFloat() }, C())
        }

        override fun prefill(voice: FloatArray, idsWithSep: LongArray): YazgiGraphs.Talk {
            prefills++
            voiceSum = voice.sum()
            assertEquals(YazgiFrontend.SEP, idsWithSep.last())
            steps = 0
            return talk(0)
        }

        override fun frame(codes: LongArray, cache: YazgiGraphs.Cache): YazgiGraphs.Talk {
            cache.close()
            steps++
            return talk(steps)
        }

        override fun levels(h: FloatArray, first: Int, u: FloatArray, temperature: Float): IntArray {
            assertEquals(15, u.size)
            assertTrue(u.all { it in 0f..1f })
            assertEquals(0.3f, temperature)
            return IntArray(16) { if (it == 0) first else 7 }
        }

        override fun decode(codes: LongArray, frames: Int): FloatArray {
            decoded += frames
            val out = FloatArray(frames * 1920)
            for (f in 0 until frames) for (s in 0 until 1920) out[f * 1920 + s] = codes[f].toFloat() // level 0 row
            return out
        }

        override fun close() {}
    }

    private fun frameValues(audio: FloatArray): List<Int> =
        // the middle sample of every frame (the very first and last are faded)
        (0 until audio.size / 1920).map { audio[it * 1920 + 960].toInt() }

    @Test
    fun speechStreamsInPiecesThatJoinWithoutGaps() {
        val fake = Fake(frames = 40)
        val synth = YazgiSynth(fake, recipe())
        val pieces = mutableListOf<Int>()
        val all = mutableListOf<Float>()
        synth.stream("Merhaba efendim.", "female-01") { pieces += it.size / 1920; all += it.toList(); true }
        assertEquals(1, fake.prefills)
        assertEquals(4 * 512f, fake.voiceSum) // the chosen voice's tokens
        assertEquals(YazgiSynth.FIRST, pieces.first()) // first sound after 6 frames
        assertEquals(40, pieces.sum())
        assertEquals((100 until 140).toList(), frameValues(all.toFloatArray()))
        // every piece after the first was decoded with its context frames around it
        assertTrue(fake.decoded.drop(1).dropLast(1).all { it == YazgiSynth.LEFT + YazgiSynth.WINDOW + YazgiSynth.RIGHT || it > YazgiSynth.WINDOW }, "${fake.decoded}")
        assertEquals(0, fake.openCaches)
    }

    @Test
    fun chunksArePausedWithTheCodecsSilence() {
        val fake = Fake(frames = 8)
        val synth = YazgiSynth(fake, recipe(silence = 9))
        val sentence = "Bu cümle kırk harften biraz daha uzun olan bir cümledir."
        val text = List(8) { sentence }.joinToString(" ")
        val chunks = YazgiFrontend.chunks(text)
        assertTrue(chunks.size >= 2)
        val audio = synth.render(text)
        val values = frameValues(audio)
        val pause = kotlin.math.round(YazgiFrontend.SENTENCE_PAUSE * 12.5f).toInt()
        assertEquals(chunks.size * 8 + (chunks.size - 1) * pause, values.size)
        assertEquals((100 until 108).toList(), values.take(8))
        assertEquals(List(pause) { 9 }, values.subList(8, 8 + pause))
        assertEquals(chunks.size, fake.prefills)
    }

    @Test
    fun stoppingEndsGenerationAtOnce() {
        val fake = Fake(frames = 500)
        val synth = YazgiSynth(fake, recipe())
        var calls = 0
        synth.stream("Uzun bir cevap.") { calls++; false }
        assertEquals(1, calls)
        assertTrue(fake.steps < 20, "${fake.steps}")
        assertEquals(0, fake.openCaches)
    }

    @Test
    fun aChunkNeverRunsPastItsFrameBudget() {
        val fake = Fake(frames = 10_000)
        val synth = YazgiSynth(fake, recipe())
        val audio = synth.render("Kısa.")
        val ids = YazgiFrontend.ids("kısa.").size
        assertEquals(40 + 2 * ids, audio.size / 1920)
    }

    @Test
    fun samplingKeepsToTheTopKAndFollowsTheProbabilities() {
        val logits = FloatArray(2049) { if (it < 3) 10f - it else -5f }
        val r = Random(1)
        val seen = IntArray(2049)
        repeat(4000) { seen[YazgiSynth.sample(logits, 1f, 2, r)]++ }
        assertEquals(0, seen[2]) // outside the top 2
        assertTrue(seen[0] > seen[1] * 2 && seen[1] > 500, "${seen[0]} ${seen[1]}")
        assertEquals(0, YazgiSynth.sample(logits, 0f, 50, r))
    }

    @Test
    fun aBrokenRecipeIsRefused() {
        assertFailsWith<IllegalArgumentException> { YazgiRecipe.parse("""{"name":"x","revision":"x","sample_rate":16000,"frame_samples":1920,"chars":"","silence":[],"sampling":{},"voices":[]}""") }
        assertEquals("Erkek 1", YazgiSynth.label("male-01"))
        assertEquals("Kadın 4", YazgiSynth.label("female-04"))
    }
}
