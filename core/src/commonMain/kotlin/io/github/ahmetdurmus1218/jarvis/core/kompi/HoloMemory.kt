package io.github.ahmetdurmus1218.jarvis.core.kompi

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Hyperdimensional ("holographic") vectors: every symbol is a pseudo-random ±1 vector of [D] dimensions,
 * derived from the symbol's text by a hash. Nothing is stored per word: the same word always gives the
 * same vector. This is the reading of Compishco's "it does not store words or sentences, it builds a
 * texture of knowledge" and "a different geometry instead of ones and zeros" (docs/research/COMPISHCO.md).
 */
internal object Hv {
    const val D = 4096
    const val LONGS = D / 64

    /** FNV-1a 64 over the UTF-8 bytes: stable on every platform. */
    fun hash64(text: String): Long {
        var h = -0x340d631b7bdddcdbL
        for (b in text.encodeToByteArray()) {
            h = h xor (b.toLong() and 0xff)
            h *= 0x100000001b3L
        }
        return h
    }

    /** splitmix64: a fast, well-mixed generator for the vector bits. */
    private fun mix(z0: Long): Long {
        var z = z0
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return z xor (z ushr 31)
    }

    /** The vector of [symbol] as D bits (bit 1 = −1, bit 0 = +1). */
    fun of(symbol: String): LongArray {
        val out = LongArray(LONGS)
        var state = hash64(symbol)
        for (i in 0 until LONGS) {
            state += -0x61c8864680b583ebL
            out[i] = mix(state)
        }
        return out
    }

    /** A fixed permutation (cyclic shift by whole words) that marks a role: subject, object. */
    fun rot(v: LongArray, k: Int): LongArray = LongArray(LONGS) { v[(it + k) % LONGS] }

    /** Binding of ±1 vectors is element-wise multiplication, i.e. XOR of the sign bits. */
    fun bind(vararg vs: LongArray): LongArray {
        val out = vs[0].copyOf()
        for (j in 1 until vs.size) for (i in 0 until LONGS) out[i] = out[i] xor vs[j][i]
        return out
    }

    /** acc += w · v (v as ±1). */
    fun add(acc: FloatArray, v: LongArray, w: Float) {
        for (i in 0 until LONGS) {
            val bits = v[i]
            val base = i * 64
            for (b in 0 until 64) acc[base + b] += if ((bits ushr b) and 1L == 0L) w else -w
        }
    }

    /** acc · v (v as ±1). */
    fun dot(acc: FloatArray, v: LongArray): Float {
        var s = 0f
        for (i in 0 until LONGS) {
            val bits = v[i]
            val base = i * 64
            for (b in 0 until 64) s += if ((bits ushr b) and 1L == 0L) acc[base + b] else -acc[base + b]
        }
        return s
    }
}

/** What a recall found: the word, its strength (≈1 for a fresh fact) and its lead over the runner-up. */
data class Recall(val word: String, val strength: Float, val margin: Float)

/**
 * Compishco's DEPO_ame rebuilt as a fixed-size associative memory. A fact (subject, relation, object) is
 * bound into one vector and **added** to a bank; a bank holds hundreds of facts on top of each other.
 * The memory never grows: [SIZE_BYTES] is the same with ten facts or ten thousand. What happens instead
 * is what the 2006 text calls the forgetting multiplier: as more is written, old traces fade
 * ([GECICI_DECAY] per write) and a crowded bank answers less surely.
 *
 * Two layers, as in Compishco (the "temporary" and the "pantry"): a new fact goes to the fast-fading
 * temporary layer; a fact that is told again while still remembered, or one the user pins, is
 * consolidated into the slow pantry layer ("data repeated at intervals has its forgetting multiplier
 * lowered"; "the forgetting factor can be turned off").
 *
 * Facts are written twice, under the (subject, relation) bank and the (relation, object) bank, so both
 * "what does Mother like?" and "who likes tea?" can be answered.
 */
class HoloMemory(private val banks: Int = BANKS) {
    private val gecici = Array(banks) { FloatArray(Hv.D) }
    private val kiler = Array(banks) { FloatArray(Hv.D) }

    /** Turned off: nothing fades (Compishco: "Unutma faktörü kapatılabilir"). */
    var forgetting: Boolean = true

    private val subj = 1
    private val obj = 2

    private fun bankOf(a: String, b: String): Int = ((Hv.hash64("$a|$b") ushr 1) % banks).toInt()

    private fun key(s: String, r: String, o: String): LongArray =
        Hv.bind(Hv.rot(Hv.of(s), subj), Hv.of("rel:$r"), Hv.rot(Hv.of(o), obj))

    private fun fade(layer: Array<FloatArray>, bank: Int, factor: Float) {
        if (!forgetting) return
        val a = layer[bank]
        for (i in a.indices) a[i] *= factor
    }

    /**
     * Remembers [s] [r] [o]. If the fact is already there (told again), or [pin] is set, it is
     * consolidated into the pantry. Returns true when it was consolidated.
     */
    fun store(s: String, r: String, o: String, pin: Boolean = false, candidates: Collection<String> = listOf(o)): Boolean {
        val again = recallObject(s, r, (candidates + o).distinct())?.word == o
        val k = key(s, r, o)
        val b1 = bankOf(s, r)
        val b2 = bankOf("~$r", o)
        val consolidate = pin || again
        for (b in setOf(b1, b2)) {
            fade(gecici, b, GECICI_DECAY)
            fade(kiler, b, KILER_DECAY)
            if (consolidate) Hv.add(kiler[b], k, if (pin) 2f else 1f) else Hv.add(gecici[b], k, 1f)
        }
        return consolidate
    }

    /** Takes a fact out again (the user said "forget it"). */
    fun forget(s: String, r: String, o: String) {
        val k = key(s, r, o)
        for (b in setOf(bankOf(s, r), bankOf("~$r", o))) {
            for (layer in listOf(gecici, kiler)) {
                val str = Hv.dot(layer[b], k) / Hv.D
                if (str > 0f) Hv.add(layer[b], k, -str)
            }
        }
    }

    private fun best(bank: Int, keys: List<Pair<String, LongArray>>): Recall? {
        if (keys.isEmpty()) return null
        val g = gecici[bank]
        val k = kiler[bank]
        val both = FloatArray(Hv.D) { g[it] + k[it] }
        var first: Pair<String, Float>? = null
        var second = 0f
        for ((word, v) in keys) {
            val score = Hv.dot(both, v) / Hv.D
            val f = first
            if (f == null || score > f.second) {
                if (f != null) second = maxOf(second, f.second)
                first = word to score
            } else if (score > second) second = score
        }
        val f = first ?: return null
        val noise = noiseOf(bank)
        val margin = f.second - second
        // A real trace stands well above the noise of everything else written into the same bank.
        return if (f.second > MIN_STRENGTH && f.second > NOISE_FACTOR * noise && margin > MIN_MARGIN) Recall(f.first, f.second, margin) else null
    }

    /** Expected magnitude of the crosstalk in a bank: its energy spread over D dimensions. */
    private fun noiseOf(bank: Int): Float {
        var e = 0f
        val g = gecici[bank]
        val k = kiler[bank]
        for (i in 0 until Hv.D) { val x = g[i] + k[i]; e += x * x }
        return sqrt(e / Hv.D) / sqrt(Hv.D.toFloat())
    }

    /** "What does [s] [r]?" — the object among [candidates], or null when the memory is not sure. */
    fun recallObject(s: String, r: String, candidates: Collection<String>): Recall? =
        best(bankOf(s, r), candidates.distinct().filter { it != s }.map { it to key(s, r, it) })

    /**
     * Every object of [s] [r] that clearly stands out ("Anneniz çay ve kahve sever"), strongest first, at most [max].
     * Used when two values tie and [recallObject] would rather say nothing.
     */
    fun recallObjects(s: String, r: String, candidates: Collection<String>, max: Int = 3): List<Recall> {
        val bank = bankOf(s, r)
        val g = gecici[bank]; val k = kiler[bank]
        val both = FloatArray(Hv.D) { g[it] + k[it] }
        val noise = noiseOf(bank)
        val scored = candidates.distinct().filter { it != s }.map { it to Hv.dot(both, key(s, r, it)) / Hv.D }.sortedByDescending { it.second }
        val top = scored.firstOrNull()?.second ?: return emptyList()
        val strong = scored.filter { it.second > MIN_STRENGTH && it.second > NOISE_FACTOR * noise && it.second > top * 0.5f }
        if (strong.size == scored.size && scored.size > max) return emptyList() // everything equally loud: noise
        val rest = scored.getOrNull(strong.size)?.second ?: 0f
        return strong.take(max).map { Recall(it.first, it.second, it.second - rest) }.filter { it.margin > MIN_MARGIN }
    }

    /** "Who [r] [o]?" — the subject among [candidates]. */
    fun recallSubject(r: String, o: String, candidates: Collection<String>): Recall? =
        best(bankOf("~$r", o), candidates.distinct().filter { it != o }.map { it to key(it, r, o) })

    /** Lets [millisElapsed] of idle time fade the temporary layer (an hour ≈ [GECICI_HOURLY]). */
    fun idle(millisElapsed: Long) {
        if (!forgetting || millisElapsed <= 0) return
        val hours = millisElapsed / 3_600_000.0
        val f = kotlin.math.exp(kotlin.math.ln(GECICI_HOURLY.toDouble()) * hours).toFloat()
        for (b in 0 until banks) for (i in 0 until Hv.D) gecici[b][i] *= f
    }

    /**
     * The whole memory as bytes: every bank quantized to one signed byte per dimension plus a scale.
     * Always exactly [sizeBytes] long, however much has been learned.
     */
    fun snapshot(): ByteArray {
        val out = ByteArray(sizeBytes)
        var p = 0
        out[p++] = if (forgetting) 1 else 0
        for (layer in listOf(gecici, kiler)) for (a in layer) {
            var max = 0f
            for (x in a) max = maxOf(max, abs(x))
            val scale = if (max == 0f) 1f else max / 127f
            val bits = scale.toRawBits()
            for (s in 0 until 4) out[p++] = (bits ushr (8 * s)).toByte()
            for (x in a) out[p++] = (x / scale).roundToInt().coerceIn(-127, 127).toByte()
        }
        return out
    }

    fun restore(bytes: ByteArray) {
        require(bytes.size == sizeBytes) { "snapshot size ${bytes.size} != $sizeBytes" }
        var p = 0
        forgetting = bytes[p++] == 1.toByte()
        for (layer in listOf(gecici, kiler)) for (a in layer) {
            var bits = 0
            for (s in 0 until 4) bits = bits or ((bytes[p++].toInt() and 0xff) shl (8 * s))
            val scale = Float.fromBits(bits)
            for (i in a.indices) a[i] = bytes[p++] * scale
        }
    }

    val sizeBytes: Int get() = 1 + 2 * banks * (4 + Hv.D)

    companion object {
        const val BANKS = 32
        /** Per write into the same bank: the temporary layer keeps roughly the last few hundred facts. */
        const val GECICI_DECAY = 0.995f
        /** The pantry fades a hundred times slower. */
        const val KILER_DECAY = 0.99995f
        /** Idle fading of the temporary layer per hour. */
        const val GECICI_HOURLY = 0.97f
        const val MIN_STRENGTH = 0.25f
        const val MIN_MARGIN = 0.12f
        /** A trace must stand this many noise levels above the crosstalk of the bank. */
        const val NOISE_FACTOR = 5f
    }
}
