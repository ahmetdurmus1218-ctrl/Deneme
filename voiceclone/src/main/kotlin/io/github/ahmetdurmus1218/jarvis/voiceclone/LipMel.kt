package io.github.ahmetdurmus1218.jarvis.voiceclone

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The sound features Wav2Lip was trained on (its `audio.py` with `hparams.py`): 16 kHz, pre-emphasis 0.97,
 * an 800-point STFT every 200 samples (Hann window, centred, reflect padding), 80 Slaney mel bands
 * 55–7600 Hz, decibels − 20, scaled into [−4, 4]. Checked against librosa in `LipMelTest`.
 */
object LipMel {
    const val RATE = 16_000
    const val BANDS = 80
    /** Mel frames a video frame sees (0.2 s). */
    const val STEP = 16
    private const val N_FFT = 800
    private const val HOP = 200

    /** [BANDS] rows × frames. */
    fun of(samples: FloatArray): Array<FloatArray> {
        val n = samples.size
        val y = DoubleArray(n)
        for (i in 0 until n) y[i] = samples[i] - (if (i == 0) 0.0 else 0.97 * samples[i - 1])
        if (n > 0) y[0] = samples[0].toDouble()
        val pad = N_FFT / 2
        val frames = 1 + n / HOP
        val window = DoubleArray(N_FFT) { 0.5 - 0.5 * cos(2 * PI * it / N_FFT) }
        val out = Array(BANDS) { FloatArray(frames) }
        val re = DoubleArray(N_FFT)
        val im = DoubleArray(N_FFT)
        val mag = DoubleArray(N_FFT / 2 + 1)
        for (t in 0 until frames) {
            for (k in 0 until N_FFT) {
                re[k] = reflect(y, t * HOP + k - pad) * window[k]
                im[k] = 0.0
            }
            fft.run(re, im)
            for (k in mag.indices) mag[k] = sqrt(re[k] * re[k] + im[k] * im[k])
            for (b in 0 until BANDS) {
                val w = filters[b]
                var s = 0.0
                for (k in w.indices) s += w[k] * mag[k]
                val db = 20 * log10(max(1e-5, s)) - 20
                out[b][t] = (8 * ((db + 100) / 100) - 4).coerceIn(-4.0, 4.0).toFloat()
            }
        }
        return out
    }

    /** The [STEP] mel frames under video frame [i] at [fps] (Wav2Lip's `mel_idx_multiplier`), as [1, 80, 16]. */
    fun window(mel: Array<FloatArray>, i: Int, fps: Double): FloatArray {
        val total = mel[0].size
        var start = (i * (RATE.toDouble() / HOP) / fps).toInt()
        if (start + STEP > total) start = max(0, total - STEP)
        val out = FloatArray(BANDS * STEP)
        for (b in 0 until BANDS) for (j in 0 until STEP) {
            val t = start + j
            out[b * STEP + j] = if (t < total) mel[b][t] else -4f
        }
        return out
    }

    private fun reflect(y: DoubleArray, i: Int): Double {
        if (y.isEmpty()) return 0.0
        if (y.size == 1) return y[0]
        var j = i
        val last = y.size - 1
        while (j < 0 || j > last) j = if (j < 0) -j else 2 * last - j
        return y[j]
    }

    /** librosa.filters.mel(sr=16000, n_fft=800, n_mels=80, fmin=55, fmax=7600), Slaney scale and norm. */
    private val filters: Array<DoubleArray> by lazy {
        fun toMel(f: Double) = if (f >= 1000) 15 + ln(f / 1000) / (ln(6.4) / 27) else f / (200.0 / 3)
        fun toHz(m: Double) = if (m >= 15) 1000 * exp((ln(6.4) / 27) * (m - 15)) else m * (200.0 / 3)
        val bins = N_FFT / 2 + 1
        val freqs = DoubleArray(bins) { it * (RATE / 2.0) / (bins - 1) }
        val lo = toMel(55.0)
        val hi = toMel(7600.0)
        val pts = DoubleArray(BANDS + 2) { toHz(lo + (hi - lo) * it / (BANDS + 1)) }
        Array(BANDS) { b ->
            val norm = 2.0 / (pts[b + 2] - pts[b])
            DoubleArray(bins) { k ->
                val lower = (freqs[k] - pts[b]) / (pts[b + 1] - pts[b])
                val upper = (pts[b + 2] - freqs[k]) / (pts[b + 2] - pts[b + 1])
                // librosa keeps the weights in float32.
                (max(0.0, min(lower, upper)) * norm).toFloat().toDouble()
            }
        }
    }

    private val fft = Fft(N_FFT)

    /** A complex FFT for any length, by splitting on the smallest factor (800 = 2⁵·5²). */
    class Fft(private val n: Int) {
        private val cosT = DoubleArray(n) { cos(-2 * PI * it / n) }
        private val sinT = DoubleArray(n) { sin(-2 * PI * it / n) }

        fun run(re: DoubleArray, im: DoubleArray) {
            val (r, i) = step(re, im, n, 1)
            r.copyInto(re); i.copyInto(im)
        }

        private fun step(re: DoubleArray, im: DoubleArray, len: Int, stride: Int, offset: Int = 0): Pair<DoubleArray, DoubleArray> {
            val outR = DoubleArray(len)
            val outI = DoubleArray(len)
            if (len == 1) { outR[0] = re[offset]; outI[0] = im[offset]; return outR to outI }
            val p = smallestFactor(len)
            val m = len / p
            if (p == len) {
                // A prime length: the plain sum.
                for (k in 0 until len) {
                    var sr = 0.0; var si = 0.0
                    for (j in 0 until len) {
                        val t = ((j.toLong() * k % len) * stride * (n / (len * stride))).toInt() % n
                        val xr = re[offset + j * stride]; val xi = im[offset + j * stride]
                        sr += xr * cosT[t] - xi * sinT[t]; si += xr * sinT[t] + xi * cosT[t]
                    }
                    outR[k] = sr; outI[k] = si
                }
                return outR to outI
            }
            val subs = Array(p) { q -> step(re, im, m, stride * p, offset + q * stride) }
            val unit = n / len
            for (k in 0 until len) {
                var sr = 0.0; var si = 0.0
                for (q in 0 until p) {
                    val (ar, ai) = subs[q]
                    val t = (q.toLong() * k % len).toInt() * unit
                    val xr = ar[k % m]; val xi = ai[k % m]
                    sr += xr * cosT[t] - xi * sinT[t]; si += xr * sinT[t] + xi * cosT[t]
                }
                outR[k] = sr; outI[k] = si
            }
            return outR to outI
        }

        private fun smallestFactor(x: Int): Int {
            var f = 2
            while (f * f <= x) { if (x % f == 0) return f; f++ }
            return x
        }
    }
}
