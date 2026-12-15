package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.stt.TurnEnd
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Smart Turn's input matches Hugging Face's WhisperFeatureExtractor (values computed there for this signal). */
class TurnEndTest {
    private fun signal(): FloatArray {
        val n = 3 * 16_000
        return FloatArray(n) { i ->
            val t = i / 16_000.0
            ((0.3 * sin(2 * PI * 220 * t) + 0.1 * sin(2 * PI * 1234 * t) + 0.05 * sin(2 * PI * 3800 * t)) * min(1.0, t)).toFloat()
        }
    }

    @Test
    fun featuresMatchTheReferenceExtractor() {
        val f = TurnEnd.input(signal())
        assertEquals(80 * 800, f.size)
        val frames = 800
        val expected = listOf(
            Triple(0, 0, -0.21428358554840088), Triple(5, 100, -0.24178576469421387), Triple(10, 500, -0.24178576469421387),
            Triple(20, 640, -0.18106305599212646), Triple(40, 700, -0.24178576469421387), Triple(60, 799, 1.208866000175476),
            Triple(79, 799, -0.1509861946105957), Triple(3, 560, 1.268210530281067), Triple(30, 600, 1.3383805751800537),
            Triple(50, 650, -0.24178576469421387), Triple(70, 720, -0.24178576469421387), Triple(15, 400, -0.24178576469421387),
        )
        for ((m, k, v) in expected) {
            val got = f[m * frames + k]
            assertTrue(abs(got - v) < 2e-3, "mel $m frame $k: $got vs $v")
        }
        assertTrue(abs(f.average() - (-0.10323107987642288)) < 1e-3, "mean ${f.average()}")
        assertTrue(abs(f.max() - 1.7582142353057861f) < 2e-3, "max ${f.max()}")
    }

    @Test
    fun longRecordingsKeepTheirEnd() {
        val tail = signal()
        val long = FloatArray(12 * 16_000)
        tail.copyInto(long, long.size - tail.size)
        val a = TurnEnd.input(long)
        val b = TurnEnd.input(tail)
        // The last 8 s of the long one hold the same 3 s of sound after 5 s of silence: the same input.
        for (i in a.indices step 97) assertTrue(abs(a[i] - b[i]) < 1e-4, "at $i")
    }
}
