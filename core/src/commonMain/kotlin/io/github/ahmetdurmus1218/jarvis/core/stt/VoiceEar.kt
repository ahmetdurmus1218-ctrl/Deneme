package io.github.ahmetdurmus1218.jarvis.core.stt

import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * How noisy a recording is (D118): the loud frames (speech) against the quiet ones (the room). Rick cleans
 * a recording with the denoiser only when it is noisy: on clean speech a denoiser can only take away.
 */
object NoiseCheck {
    /** Below this the room is loud next to the voice (a fan, a street, a TV). */
    const val NOISY_DB = 15.0

    /** Speech-to-noise ratio in dB from 20 ms frames: 90th percentile level against the 10th. */
    fun snrDb(samples: FloatArray, rate: Int = 16_000): Double {
        val frame = max(1, rate / 50)
        val n = samples.size / frame
        if (n < 10) return 99.0
        val levels = DoubleArray(n) { f ->
            var e = 0.0
            for (i in f * frame until (f + 1) * frame) e += samples[i] * samples[i]
            sqrt(e / frame)
        }
        levels.sort()
        val noise = levels[n / 10].coerceAtLeast(1e-5)
        val speech = levels[n * 9 / 10].coerceAtLeast(1e-5)
        return 20 * log10(speech / noise)
    }

    /** True when the recording has speech over a loud room, worth cleaning. Silence is not "noisy". */
    fun noisy(samples: FloatArray, rate: Int = 16_000, below: Double = NOISY_DB): Boolean {
        var peak = 0f
        for (s in samples) peak = max(peak, kotlin.math.abs(s))
        if (peak < 0.02f) return false
        return snrDb(samples, rate) < below
    }
}

/**
 * A voice as numbers (D118): the speaker model turns a few seconds of speech into a vector; two vectors of
 * the same person point the same way. The owner's print is the average of a few of their own requests.
 */
object VoicePrint {
    /**
     * Cosine similarity at or above which two recordings are the same person. Tuned on real voices (D118):
     * halves of one person's recording scored 0.83-0.91, two different people at most 0.38.
     */
    const val SAME_VOICE = 0.55f
    /** Requests learned before the lock trusts the print. */
    const val LEARN = 3
    /** Shortest speech the speaker model judges reliably. */
    const val MIN_SECONDS = 1.0

    fun cosine(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return 0f
        var dot = 0.0
        var na = 0.0
        var nb = 0.0
        for (i in a.indices) {
            dot += a[i] * b[i]
            na += a[i] * a[i]
            nb += b[i] * b[i]
        }
        if (na == 0.0 || nb == 0.0) return 0f
        return (dot / sqrt(na * nb)).toFloat()
    }

    fun unit(v: FloatArray): FloatArray {
        var n = 0.0
        for (x in v) n += x * x
        val s = sqrt(n).takeIf { it > 0 } ?: return v.copyOf()
        return FloatArray(v.size) { (v[it] / s).toFloat() }
    }

    /** The average direction of [prints] (each scaled to length 1 first). */
    fun mean(prints: List<FloatArray>): FloatArray {
        require(prints.isNotEmpty())
        val out = FloatArray(prints[0].size)
        for (p in prints) {
            val u = unit(p)
            for (i in out.indices) out[i] += u[i]
        }
        return unit(out)
    }

    fun matches(owner: FloatArray, heard: FloatArray, threshold: Float = SAME_VOICE): Boolean = cosine(owner, heard) >= threshold
}

/** The owner's learned voice, kept encrypted on the device; [samples] requests went into it. */
@kotlinx.serialization.Serializable
data class OwnerVoice(val model: String, val samples: Int, val vector: List<Float>) {
    val ready: Boolean get() = samples >= VoicePrint.LEARN
    fun array(): FloatArray = vector.toFloatArray()

    /** This print with one more of the owner's requests averaged in (running mean of unit vectors). */
    fun plus(heard: FloatArray, model: String): OwnerVoice {
        if (vector.isEmpty() || model != this.model || heard.size != vector.size) return OwnerVoice(model, 1, VoicePrint.unit(heard).toList())
        val u = VoicePrint.unit(heard)
        val old = array()
        val sum = FloatArray(old.size) { old[it] * samples + u[it] }
        return OwnerVoice(model, samples + 1, VoicePrint.unit(sum).toList())
    }
}

/**
 * Who spoke when (D118): pieces of a recording, grouped by voice. Average-linkage grouping of the speaker
 * model's vectors, joined while the closest groups are more alike than [threshold]. A piece without a vector
 * (too short) joins its neighbour's group.
 */
object SpeakerGroups {
    const val SAME = 0.45f
    const val MAX_SPEAKERS = 8
    /** A shorter piece is too little to judge its voice: it takes its neighbour's group. */
    const val MIN_PIECE_SECONDS = 2.0

    /** [label] for pieces of a recording; [print] is only asked for pieces long enough to judge. */
    suspend fun labelPieces(pieces: List<FloatArray>, rate: Int = 16_000, print: suspend (FloatArray) -> FloatArray?): List<Int> =
        label(pieces.map { if (it.size >= MIN_PIECE_SECONDS * rate) print(it) else null })

    /** Group numbers from 1, in order of first appearance; all 1 when there is a single voice. */
    fun label(prints: List<FloatArray?>, threshold: Float = SAME): List<Int> {
        val idx = prints.indices.filter { prints[it] != null }
        if (idx.isEmpty()) return List(prints.size) { 1 }
        val groups = idx.map { mutableListOf(it) }.toMutableList()
        fun sim(a: List<Int>, b: List<Int>): Float {
            var s = 0f
            for (i in a) for (j in b) s += VoicePrint.cosine(prints[i]!!, prints[j]!!)
            return s / (a.size * b.size)
        }
        while (groups.size > 1) {
            var best = -2f
            var bi = 0
            var bj = 1
            for (i in groups.indices) for (j in i + 1 until groups.size) {
                val s = sim(groups[i], groups[j])
                if (s > best) { best = s; bi = i; bj = j }
            }
            if (best < threshold && groups.size <= MAX_SPEAKERS) break
            groups[bi].addAll(groups[bj])
            groups.removeAt(bj)
        }
        val of = IntArray(prints.size)
        groups.forEachIndexed { g, members -> members.forEach { of[it] = g + 1 } }
        // Pieces without a print take the group of the nearest piece before (or after) them.
        for (i in prints.indices) if (of[i] == 0) {
            of[i] = (i - 1 downTo 0).firstOrNull { of[it] != 0 }?.let { of[it] } ?: (i + 1 until prints.size).first { of[it] != 0 }.let { of[it] }
        }
        // Renumber by first appearance.
        val order = LinkedHashMap<Int, Int>()
        return of.map { g -> order.getOrPut(g) { order.size + 1 } }
    }
}

/**
 * A recording cut at its pauses into turns of [minSec]..[maxSec] seconds (D118), so each piece is most likely
 * one voice. Pauses are 300 ms below a fifth of the recording's typical speech level.
 */
object SpeechTurns {
    fun split(samples: FloatArray, rate: Int = 16_000, minSec: Double = 1.5, maxSec: Int = 15): List<Pair<Long, FloatArray>> {
        val win = rate / 50
        val n = samples.size / win
        if (n == 0) return if (samples.isEmpty()) emptyList() else listOf(0L to samples)
        val levels = DoubleArray(n) { f ->
            var e = 0.0
            for (i in f * win until (f + 1) * win) e += samples[i] * samples[i]
            sqrt(e / win)
        }
        val speech = levels.sorted()[n * 9 / 10]
        val quietBelow = max(speech / 5, 0.003)
        val pauseFrames = 15
        val cuts = mutableListOf(0)
        var quiet = 0
        var start = 0
        for (f in 0 until n) {
            quiet = if (levels[f] < quietBelow) quiet + 1 else 0
            val length = f - start
            val longEnough = length * win >= minSec * rate
            if ((quiet >= pauseFrames && longEnough) || length * win >= maxSec * rate) {
                // Cut in the middle of the pause (or at the quietest frame when the turn is too long).
                val at = if (quiet >= pauseFrames) f - quiet / 2 else (max(start + 1, f - 50)..f).minBy { levels[it] }
                cuts += at
                start = at
                quiet = 0
            }
        }
        cuts += n
        val out = mutableListOf<Pair<Long, FloatArray>>()
        for (k in 0 until cuts.size - 1) {
            val a = cuts[k] * win
            val b = if (k == cuts.size - 2) samples.size else cuts[k + 1] * win
            if (b > a) out += (a.toLong() * 1000 / rate) to samples.copyOfRange(a, min(b, samples.size))
        }
        return out
    }
}
