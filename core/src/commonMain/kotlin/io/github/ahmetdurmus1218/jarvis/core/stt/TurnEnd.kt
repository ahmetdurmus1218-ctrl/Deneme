package io.github.ahmetdurmus1218.jarvis.core.stt

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Has the speaker finished? (D121, Smart Turn v3.) A pause alone cannot tell "Yarın sabah…" from "Yarın sabah
 * yedide uyandır.": Smart Turn hears it in the voice (intonation, the last word). Rick asks it once a short pause
 * begins: finished → the request goes at once; not finished → Rick waits longer before cutting in.
 *
 * The model takes the last [SECONDS] seconds, zero-padded in front, as Whisper's 80-band log-mel features
 * ([WhisperMel]); it returns the chance that the turn is complete.
 */
object TurnEnd {
    const val RATE = 16_000
    const val SECONDS = 8
    const val SAMPLES = RATE * SECONDS

    /**
     * Rick ends the turn early only when Smart Turn is this sure (its own threshold is 0.5): cutting someone off
     * is worse than waiting a second longer.
     */
    const val SURELY_DONE = 0.8f

    /** At or below this Smart Turn is sure the sentence goes on: Rick waits [UNFINISHED_WAIT_MS]. */
    const val SURELY_UNFINISHED = 0.2f

    /** Silence after speech at which Smart Turn is asked (its authors run it after a short pause). */
    const val ASK_AFTER_MS = 500

    /** A turn Smart Turn calls unfinished may pause this long before Rick takes it as said. */
    const val UNFINISHED_WAIT_MS = 2_800

    /** The model's input: the last 8 s of [samples] (first [size]), zeros in front, normalized as in training. */
    fun input(samples: FloatArray, size: Int = samples.size): FloatArray {
        val n = min(size, SAMPLES)
        val x = FloatArray(SAMPLES)
        samples.copyInto(x, SAMPLES - n, size - n, size)
        // Zero mean, unit variance over the whole window, padding included (WhisperFeatureExtractor do_normalize).
        var mean = 0.0
        for (v in x) mean += v
        mean /= x.size
        var varSum = 0.0
        for (v in x) { val d = v - mean; varSum += d * d }
        val std = sqrt(varSum / x.size + 1e-7)
        for (i in x.indices) x[i] = ((x[i] - mean) / std).toFloat()
        return WhisperMel.features(x)
    }
}

/**
 * Whisper's log-mel features, as Hugging Face's WhisperFeatureExtractor computes them: 25 ms periodic Hann
 * frames every 10 ms (centred, reflect-padded), power spectrum, 80 Slaney mel bands up to 8 kHz, log10, the
 * last frame dropped, clamped to 8 below the peak, then (x + 4) / 4. Output is mel-major: [80][frames].
 */
object WhisperMel {
    const val N_FFT = 400
    const val HOP = 160
    const val MELS = 80
    private const val BINS = N_FFT / 2 + 1

    private val window = FloatArray(N_FFT) { (0.5 - 0.5 * cos(2 * PI * it / N_FFT)).toFloat() }

    /** [MELS] x [BINS] triangular filters, Slaney scale and Slaney area normalisation. */
    private val filters: Array<FloatArray> by lazy {
        fun hzToMel(hz: Double): Double {
            val fSp = 200.0 / 3
            val minLogHz = 1000.0
            val minLogMel = minLogHz / fSp
            val logStep = ln(6.4) / 27.0
            return if (hz >= minLogHz) minLogMel + ln(hz / minLogHz) / logStep else hz / fSp
        }
        fun melToHz(mel: Double): Double {
            val fSp = 200.0 / 3
            val minLogHz = 1000.0
            val minLogMel = minLogHz / fSp
            val logStep = ln(6.4) / 27.0
            return if (mel >= minLogMel) minLogHz * kotlin.math.exp(logStep * (mel - minLogMel)) else fSp * mel
        }
        val melMin = hzToMel(0.0)
        val melMax = hzToMel(8_000.0)
        val edges = DoubleArray(MELS + 2) { melToHz(melMin + (melMax - melMin) * it / (MELS + 1)) }
        val fft = DoubleArray(BINS) { 8_000.0 * it / (BINS - 1) }
        Array(MELS) { m ->
            val enorm = 2.0 / (edges[m + 2] - edges[m])
            FloatArray(BINS) { k ->
                val down = (fft[k] - edges[m]) / (edges[m + 1] - edges[m])
                val up = (edges[m + 2] - fft[k]) / (edges[m + 2] - edges[m + 1])
                (max(0.0, min(down, up)) * enorm).toFloat()
            }
        }
    }

    /** Each filter's non-zero bins: [bandLo, bandHi). */
    private val bandLo: IntArray by lazy { IntArray(MELS) { m -> filters[m].indexOfFirst { it > 0f }.coerceAtLeast(0) } }
    private val bandHi: IntArray by lazy { IntArray(MELS) { m -> filters[m].indexOfLast { it > 0f } + 1 } }

    private val cos400 = DoubleArray(N_FFT) { cos(2 * PI * it / N_FFT) }
    private val sin400 = DoubleArray(N_FFT) { sin(2 * PI * it / N_FFT) }

    /**
     * In-place DFT of the first [n] values ([n] divides 400): mixed-radix Cooley–Tukey over the factors 2 and 5,
     * about ten times fewer steps than the plain sum, the same result.
     */
    private fun fft(re: DoubleArray, im: DoubleArray, n: Int) {
        if (n == 1) return
        val p = if (n % 2 == 0) 2 else if (n % 5 == 0) 5 else n
        val m = n / p
        val subRe = Array(p) { r -> DoubleArray(m) { re[it * p + r] } }
        val subIm = Array(p) { r -> DoubleArray(m) { im[it * p + r] } }
        if (m > 1) for (r in 0 until p) fft(subRe[r], subIm[r], m)
        val step = N_FFT / n
        for (q in 0 until p) {
            for (k in 0 until m) {
                val j = k + m * q
                var sr = 0.0
                var si = 0.0
                for (r in 0 until p) {
                    val t = (r * j % n) * step
                    val c = cos400[t]
                    val sn = -sin400[t]
                    val a = subRe[r][k]
                    val b = subIm[r][k]
                    sr += a * c - b * sn
                    si += a * sn + b * c
                }
                re[j] = sr
                im[j] = si
            }
        }
    }

    /** Features of [x] (16 kHz); frames = x.size / [HOP]. */
    fun features(x: FloatArray): FloatArray {
        val pad = N_FFT / 2
        val padded = FloatArray(x.size + 2 * pad)
        x.copyInto(padded, pad)
        for (i in 1..pad) {
            padded[pad - i] = x[min(i, x.size - 1)]
            padded[pad + x.size - 1 + i] = x[max(x.size - 1 - i, 0)]
        }
        val frames = 1 + (padded.size - N_FFT) / HOP - 1
        val out = FloatArray(MELS * frames)
        val re = DoubleArray(N_FFT)
        val im = DoubleArray(N_FFT)
        val power = FloatArray(BINS)
        var peak = Float.NEGATIVE_INFINITY
        // A short request is mostly padding: those frames are all the same value, so their spectrum is made once.
        var constValue = Float.NaN
        var constPower: FloatArray? = null
        for (t in 0 until frames) {
            val start = t * HOP
            val first = padded[start]
            var flat = true
            for (n in 1 until N_FFT) if (padded[start + n] != first) { flat = false; break }
            val cached = constPower
            if (flat && cached != null && first == constValue) {
                cached.copyInto(power)
            } else {
                for (n in 0 until N_FFT) {
                    re[n] = (padded[start + n] * window[n]).toDouble()
                    im[n] = 0.0
                }
                fft(re, im, N_FFT)
                for (k in 0 until BINS) power[k] = (re[k] * re[k] + im[k] * im[k]).toFloat()
                if (flat) {
                    constValue = first
                    constPower = power.copyOf()
                }
            }
            for (m in 0 until MELS) {
                val f = filters[m]
                var s = 0.0
                for (k in bandLo[m] until bandHi[m]) s += f[k] * power[k]
                val v = log10(max(s, 1e-10)).toFloat()
                out[m * frames + t] = v
                if (v > peak) peak = v
            }
        }
        val floor = peak - 8f
        for (i in out.indices) out[i] = (max(out[i], floor) + 4f) / 4f
        return out
    }
}
