package io.github.ahmetdurmus1218.jarvis.core.stt

import kotlin.math.sqrt

/**
 * Talking over Rick ("araya girme"): listens to the microphone while Rick speaks and says when the
 * user starts talking, so Rick stops and listens. Only loudness is looked at, nothing is recognized.
 *
 * Rick's own voice reaches the microphone too (less where the phone's echo canceller works). So the
 * ear first learns how loud that echo is, and then reacts only to a voice clearly louder than it,
 * held for a while: a cough, a click or a door is too short, Rick's own voice is too quiet.
 *
 *  - [settleMs]: the first moment after the microphone opens is ignored (clicks, settling);
 *  - [learnMs]: how long the echo is measured before anything counts;
 *  - a voice must be [ratio] times the echo and at least [minRms], for [holdMs] (one short dip allowed).
 */
class BargeInEar(
    private val settleMs: Int = 250,
    private val learnMs: Int = 600,
    private val ratio: Float = 2.6f,
    private val minRms: Float = 0.04f,
    private val holdMs: Int = 320,
    private val gapMs: Int = 60,
) {
    private val chunk = FloatArray(CHUNK)
    private var filled = 0
    private var ms = 0
    private var echo = 0f
    private var learned = 0
    private var loudMs = 0
    private var quietRun = 0
    private var fired = false

    /** Loudness of the last 20 ms, 0..1. */
    var level: Float = 0f
        private set

    /** How loud Rick's echo was measured (0 until learned). */
    val echoLevel: Float get() = echo

    /** Starts over: call when the microphone opens for a new answer. */
    fun reset() {
        filled = 0; ms = 0; echo = 0f; learned = 0; loudMs = 0; quietRun = 0; fired = false; level = 0f
    }

    /** Feeds 16 kHz samples in -1..1; true once, the moment the user is talking over Rick. */
    fun feed(samples: FloatArray, n: Int = samples.size): Boolean {
        var hit = false
        for (i in 0 until n) {
            chunk[filled++] = samples[i]
            if (filled == CHUNK) {
                filled = 0
                if (frame(rms(chunk))) hit = true
            }
        }
        return hit
    }

    private fun frame(r: Float): Boolean {
        level = r
        ms += FRAME_MS
        if (fired) return false
        if (ms <= settleMs) return false
        if (learned < learnMs) {
            // The echo level: the louder frames of Rick's voice count, so his loud syllables are not taken for the user.
            echo = if (learned == 0) r else maxOf(echo * 0.98f, r * 0.7f + echo * 0.3f, r.coerceAtMost(echo * 1.5f + 0.001f))
            learned += FRAME_MS
            return false
        }
        val needed = maxOf(minRms, echo * ratio)
        if (r >= needed) {
            loudMs += FRAME_MS
            quietRun = 0
        } else {
            quietRun += FRAME_MS
            if (quietRun > gapMs) loudMs = 0
            // Rick's level moves with what he says: the echo follows slowly, only from frames that are not a voice.
            echo = echo * 0.995f + r * 0.005f
        }
        if (loudMs >= holdMs) {
            fired = true
            return true
        }
        return false
    }

    private fun rms(x: FloatArray): Float {
        var s = 0.0
        for (v in x) s += v * v
        return sqrt(s / x.size).toFloat()
    }

    companion object {
        const val RATE = 16_000
        const val FRAME_MS = 20
        private const val CHUNK = RATE * FRAME_MS / 1000
    }
}
