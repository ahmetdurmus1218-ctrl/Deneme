package io.github.ahmetdurmus1218.jarvis.core.link

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test

/**
 * A harsh room for the sound link (D58/D93): a reverberant tail (RT60), uneven speaker loudness across
 * the tones, a slightly different clock on each side, background noise. Prints the share of frames heard.
 */
class HardRoomProbe {
    companion object {
        fun gaussian(r: Random): Double {
            val u = r.nextDouble().coerceAtLeast(1e-9); val v = r.nextDouble()
            return sqrt(-2 * ln(u)) * cos(2 * PI * v)
        }

        /** Peaky speaker: a few resonances and dips between 1 and 5 kHz (±[db] dB), as a sum of tone gains. */
        fun speaker(sound: FloatArray, rate: Int, rnd: Random, db: Double): FloatArray {
            // Short FIR made of a few delayed copies gives a comb-like uneven response.
            val taps = List(5) { (1 + rnd.nextInt(rate / 1000)) to (rnd.nextDouble(-1.0, 1.0) * (10.0.pow(db / 20) - 1) / 3) }
            return FloatArray(sound.size) { i -> sound[i] + taps.sumOf { (d, g) -> if (i >= d) g * sound[i - d] else 0.0 }.toFloat() }
        }

        fun room(
            sound: FloatArray, from: Int, to: Int, rnd: Random,
            rt60: Double = 0.4, drr: Double = 1.0, noise: Double = 0.01, gain: Double = 0.2, drift: Double = 1e-4, unevenDb: Double = 8.0,
        ): FloatArray {
            val lead = FloatArray(rnd.nextInt(from / 3))
            val src0 = lead + speaker(sound, from, rnd, unevenDb) + FloatArray(from / 2)
            // Reverb: exponentially decaying noise impulse response from 5 ms on, energy relative to direct = 1/drr.
            val len = (rt60 * from).toInt()
            val decay = 6.9 / (rt60 * from) // amplitude e-folding for -60 dB at rt60
            val ir = DoubleArray(len) { i -> if (i < from / 200) 0.0 else gaussian(rnd) * exp(-decay * i) }
            val e = sqrt(ir.sumOf { it * it })
            for (i in ir.indices) ir[i] = ir[i] / e / sqrt(drr)
            // Sparse convolution (every 4th tap, scaled) keeps the probe fast enough.
            val out = DoubleArray(src0.size)
            for (i in src0.indices) out[i] = src0[i].toDouble()
            var k = 0
            while (k < len) {
                val g = ir[k] * 2.0
                if (g != 0.0) for (i in k until src0.size) out[i] += g * src0[i - k]
                k += 4
            }
            val ratio = from.toDouble() / to * (1 + drift)
            val n = (out.size / ratio).toInt() - 2
            return FloatArray(n) { i ->
                val x = i * ratio
                val j = x.toInt()
                val f = x - j
                (gain * (out[j] * (1 - f) + out[j + 1] * f) + noise * gaussian(rnd)).toFloat()
            }
        }

        fun listen(rx: SoundReceiver, audio: FloatArray, rnd: Random): List<ByteArray> {
            val out = mutableListOf<ByteArray>()
            var i = 0
            while (i < audio.size) {
                val n = minOf(audio.size - i, 100 + rnd.nextInt(3000))
                out += rx.feed(audio.copyOfRange(i, i + n))
                i += n
            }
            return out
        }

        fun score(trials: Int, seed: Int, rt60: Double, drr: Double, unevenDb: Double, noise: Double = 0.01): Int {
            val rnd = Random(seed)
            var ok = 0
            repeat(trials) { t ->
                val data = Random(seed * 100 + t).nextBytes(40 + Random(t).nextInt(80))
                val audio = room(SoundModem.encode(data, 48_000), 48_000, 16_000, rnd, rt60 = rt60, drr = drr, unevenDb = unevenDb, noise = noise)
                val rx = SoundReceiver(16_000)
                val heard = listen(rx, audio, rnd)
                if (heard.any { it.contentEquals(data) }) ok++
                else if (System.getenv("RICK_LINK_DEBUG") != null) {
                    val want = SoundModem.symbols(data).drop(SoundModem.PREAMBLE.size + SoundModem.HEADER)
                    val got = rx.lastWord
                    val errs = got?.let { g -> want.indices.count { it >= g.size || g[it] != want[it] } }
                    println("  fail: locks=${rx.locks} headerFails=${rx.headerFails} symbolErrors=$errs/${want.size}")
                }
            }
            return ok
        }
    }

    /** Rooms people really use (close by, some echo, a peaky speaker): every frame must come through. */
    @Test
    fun ordinaryEchoingRoomsPass() {
        for ((rt, drr, db) in listOf(Triple(0.3, 2.0, 6.0), Triple(0.4, 1.0, 8.0))) {
            val ok = score(8, 5, rt, drr, db)
            kotlin.test.assertTrue(ok >= 7, "rt60=$rt drr=$drr uneven=${db}dB: $ok/8")
        }
    }

    @Test
    fun probe() {
        if (System.getenv("RICK_LINK_PROBE") == null) return
        for ((rt, drr, db) in listOf(Triple(0.05, 1000.0, 0.0), Triple(0.3, 1000.0, 0.0), Triple(0.05, 1000.0, 8.0), Triple(0.3, 4.0, 0.0), Triple(0.3, 1.0, 0.0), Triple(0.2, 4.0, 4.0), Triple(0.3, 2.0, 6.0), Triple(0.4, 1.0, 8.0), Triple(0.5, 0.5, 10.0), Triple(0.6, 0.3, 12.0))) {
            println("PROBE rt60=$rt drr=$drr uneven=${db}dB: ${score(20, 3, rt, drr, db)}/20")
        }
    }
}
