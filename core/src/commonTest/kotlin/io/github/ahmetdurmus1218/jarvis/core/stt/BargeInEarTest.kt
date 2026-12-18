package io.github.ahmetdurmus1218.jarvis.core.stt

import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BargeInEarTest {
    private fun tone(ms: Int, amp: Float, hz: Double = 220.0, start: Int = 0) =
        FloatArray(16 * ms) { i -> (amp * sin(2 * PI * hz * (start + i) / 16_000)).toFloat() }

    /** Feeds in 50 ms pieces, as the microphone does; returns at which millisecond the ear fired, or -1. */
    private fun run(ear: BargeInEar, vararg parts: FloatArray): Int {
        var at = 0
        for (p in parts) {
            var i = 0
            while (i < p.size) {
                val n = minOf(800, p.size - i)
                if (ear.feed(p.copyOfRange(i, i + n))) return at + (i + n) / 16
                i += n
            }
            at += p.size / 16
        }
        return -1
    }

    @Test
    fun ricksOwnVoiceAloneNeverStopsHim() {
        val ear = BargeInEar()
        // Rick's echo, a little uneven, for ten seconds.
        val echo = (0 until 40).map { k -> tone(250, if (k % 3 == 0) 0.09f else 0.06f) }.toTypedArray()
        assertEquals(-1, run(ear, *echo))
    }

    @Test
    fun theUserTalkingOverRickIsHeardWithinHalfASecond() {
        val ear = BargeInEar()
        val at = run(ear, tone(1500, 0.06f), tone(1000, 0.35f, hz = 180.0))
        assertTrue(at in 1500..2000, "fired at $at")
    }

    @Test
    fun aShortKnockOrCoughIsNotTalking() {
        val ear = BargeInEar()
        assertEquals(-1, run(ear, tone(1500, 0.06f), tone(120, 0.5f), tone(1500, 0.06f), tone(150, 0.5f), tone(1000, 0.06f)))
    }

    @Test
    fun nothingCountsWhileTheEchoIsBeingLearned() {
        val ear = BargeInEar()
        // Loud from the first moment: that is Rick (or the room), learned as the echo level.
        assertEquals(-1, run(ear, tone(800, 0.3f)))
        assertTrue(ear.echoLevel > 0.1f)
    }

    @Test
    fun itFiresOnceAndStartsOverAfterReset() {
        val ear = BargeInEar()
        assertTrue(run(ear, tone(1000, 0.05f), tone(600, 0.4f)) > 0)
        assertFalse(ear.feed(tone(500, 0.4f)))
        ear.reset()
        assertTrue(run(ear, tone(1000, 0.05f), tone(600, 0.4f)) > 0)
    }
}
