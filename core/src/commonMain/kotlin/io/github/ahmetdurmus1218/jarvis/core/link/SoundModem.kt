package io.github.ahmetdurmus1218.jarvis.core.link

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Phone ↔ PC without a network, a cable or a camera (D58, D93): the speaker plays short tones and the
 * other device's microphone hears them, like an old modem.
 *
 * Every symbol carries one byte as two tones at once, one per bank (16 tones each, 50 Hz apart). A
 * room keeps ringing after a tone (its echo), and in the first version that echo was louder than the
 * next tone a few centimetres away: the phone heard the PC beep and decoded nothing. So consecutive
 * symbols now use three different sets of frequencies in turn (1000–6000 Hz in six bands): a
 * symbol's tones never sit where the previous two still ring. The receiver listens to a
 * [WINDOW_MS] slice of each [SYMBOL_MS] symbol.
 *
 * A transmission ("burst") carries one frame of at most [MAX_FRAME] bytes: a preamble the receiver
 * locks onto (a few of its symbols may be lost), the length three times, the bytes with a CRC-16, and
 * [PARITY] Reed–Solomon bytes that repair up to 8 bytes lost to an echo, a cough or a door. A frame
 * that cannot be repaired is dropped; the sender repeats what is missing.
 */
object SoundModem {
    const val SYMBOL_MS = 40
    const val WINDOW_MS = 20
    const val STEP_MS = 5
    const val BASE_HZ = 1000.0
    const val TONE_STEP_HZ = 50.0
    /** Width of one band of 16 tones, with a gap to the next band. */
    const val BAND_HZ = 850.0
    const val TONES = 16
    const val SETS = 3
    const val MAX_FRAME = 120
    const val PARITY = 16

    /** Spread bytes in turn over the three sets; recognisable, unlike speech or music. */
    internal val PREAMBLE = intArrayOf(0x0F, 0xF0, 0x3C, 0xC3, 0x5A, 0xA5, 0x69, 0x96, 0x1E, 0xE1)

    /** Bank 0 of every set lies in 1000–3550 Hz, bank 1 in 3550–6100 Hz: each byte uses both ends of the range. */
    fun toneHz(set: Int, bank: Int, index: Int): Double = BASE_HZ + (bank * SETS + set) * BAND_HZ + index * TONE_STEP_HZ

    internal fun setOf(symbol: Int) = symbol % SETS

    internal const val HEADER = 3

    /** Symbols (bytes) in a burst carrying [bytes] bytes. */
    internal fun symbolCount(bytes: Int) = PREAMBLE.size + HEADER + bytes + 2 + PARITY

    /** How long [bytes] take to play, in milliseconds. */
    fun durationMs(bytes: Int): Int = symbolCount(bytes) * SYMBOL_MS + LEAD_MS + TAIL_MS

    private const val LEAD_MS = 60
    private const val TAIL_MS = 120

    /** The bytes played for [data], one per symbol. */
    internal fun symbols(data: ByteArray): IntArray {
        require(data.isNotEmpty() && data.size <= MAX_FRAME) { "frame of ${data.size} bytes" }
        val len = data.size
        val withCrc = data + Crc16.of(data).let { byteArrayOf((it ushr 8).toByte(), it.toByte()) }
        val coded = ReedSolomon.encode(withCrc, PARITY)
        return PREAMBLE + intArrayOf(len, len.inv() and 0xff, len) + IntArray(coded.size) { coded[it].toInt() and 0xff }
    }

    /** The sound for one frame, mono floats in -1..1 at [rate] Hz. */
    fun encode(data: ByteArray, rate: Int): FloatArray {
        val syms = symbols(data)
        val perSym = rate * SYMBOL_MS / 1000
        val lead = rate * LEAD_MS / 1000
        val tail = rate * TAIL_MS / 1000
        val out = FloatArray(lead + syms.size * perSym + tail)
        val ramp = rate * 2 / 1000 // 2 ms fade in and out: no clicks between symbols
        for ((k, b) in syms.withIndex()) {
            val set = setOf(k)
            val fa = toneHz(set, 0, b ushr 4)
            val fb = toneHz(set, 1, b and 15)
            val base = lead + k * perSym
            for (i in 0 until perSym) {
                val t = (base + i).toDouble() / rate
                val g = when {
                    i < ramp -> 0.5 - 0.5 * cos(PI * i / ramp)
                    i >= perSym - ramp -> 0.5 - 0.5 * cos(PI * (perSym - 1 - i) / ramp)
                    else -> 1.0
                }
                out[base + i] = (0.45 * g * (sin(2 * PI * fa * t) + sin(2 * PI * fb * t))).toFloat()
            }
        }
        return out
    }

    /** As 16-bit PCM for a speaker. */
    /** [gain] 0..1: how loud (1 = full); quieter beeps are tried first (D135). */
    fun encodePcm16(data: ByteArray, rate: Int, gain: Float = 1f): ShortArray {
        val g = 32000f * gain.coerceIn(0.05f, 1f)
        return encode(data, rate).let { f -> ShortArray(f.size) { (f[it] * g).roundToInt().coerceIn(-32767, 32767).toShort() } }
    }
}

/** CRC-16/CCITT-FALSE. */
object Crc16 {
    fun of(data: ByteArray, from: Int = 0, to: Int = data.size): Int {
        var crc = 0xffff
        for (i in from until to) {
            crc = crc xor ((data[i].toInt() and 0xff) shl 8)
            repeat(8) { crc = if (crc and 0x8000 != 0) (crc shl 1) xor 0x1021 else crc shl 1 }
            crc = crc and 0xffff
        }
        return crc
    }
}

/**
 * Listens to microphone samples and returns every frame that arrives whole (or repaired). Feed it any
 * chunk sizes at the microphone's own rate (16, 44.1 or 48 kHz).
 */
class SoundReceiver(private val rate: Int) {
    private val window = rate * SoundModem.WINDOW_MS / 1000
    private val step = rate * SoundModem.STEP_MS / 1000
    private val stepsPerSymbol = SoundModem.SYMBOL_MS / SoundModem.STEP_MS
    private val coeffs = Array(SoundModem.SETS) { set ->
        Array(2) { bank -> DoubleArray(SoundModem.TONES) { 2 * cos(2 * PI * SoundModem.toneHz(set, bank, it) / rate) } }
    }

    private var buf = FloatArray(rate * 2)
    private var bufStart = 0L // absolute index of buf[0]
    private var bufLen = 0
    private var next = 0L // absolute sample index of the next step to analyze

    /** Per analyzed step, per set: the byte heard (-1: no tones) and whether both tones stood out clearly. */
    private val heard = ArrayDeque<IntArray>()
    private val sure = ArrayDeque<BooleanArray>()
    /** Per step, per set: how loud the weaker of the two winning tones was (log power). */
    private val level = ArrayDeque<DoubleArray>()
    private var historyFirst = 0L

    private var lockedAt = -1L // step where the last preamble symbol was read
    private var runStart = -1L // consecutive steps (phases) at which the preamble matched
    private var bestStep = -1L // the phase in the run where the preamble's tones were loudest
    private var bestScore = Double.NEGATIVE_INFINITY
    private var length = -1
    private val header = mutableListOf<Int>()
    private val read = mutableListOf<Int>()
    private val doubtful = mutableListOf<Int>()

    /** True for a moment after tones were heard: the screen can say "I hear beeps" even when nothing decodes. */
    var tonesHeardAtStep: Long = -1L
        private set

    /** Steps analysed so far (5 ms each). */
    val stepsSoFar: Long get() = next / step

    fun feed(samples: FloatArray): List<ByteArray> {
        append(samples)
        val out = mutableListOf<ByteArray>()
        while (next + window <= bufStart + bufLen) {
            analyze(next)
            onStep(next / step, out)
            next += step
        }
        trim()
        return out
    }

    private fun onStep(stepNo: Long, out: MutableList<ByteArray>) {
        if (lockedAt < 0) {
            val score = preambleScore(stepNo)
            if (score != null) {
                if (runStart < 0) runStart = stepNo
                // A tone keeps ringing in its set after it stopped (the next symbol uses another set), so
                // the preamble still matches a while after each symbol: the phase where its tones are
                // loudest is the one inside the symbols, not the middle of the run.
                if (score > bestScore) { bestScore = score; bestStep = stepNo }
                if (stepNo - runStart < stepsPerSymbol * 2) return
            }
            if (runStart < 0) return
            lockedAt = bestStep
            locks++
            runStart = -1; bestStep = -1; bestScore = Double.NEGATIVE_INFINITY
            header.clear(); read.clear(); doubtful.clear(); length = -1
            // The steps since the lock are in the history: read them now.
            for (st in lockedAt + 1..stepNo) {
                dataStep(st, out)
                if (lockedAt < 0) return
            }
            return
        }
        dataStep(stepNo, out)
    }

    private fun dataStep(stepNo: Long, out: MutableList<ByteArray>) {
        val delta = stepNo - lockedAt
        if (delta <= 0 || delta % stepsPerSymbol != 0L) return
        val symbol = SoundModem.PREAMBLE.size - 1 + (delta / stepsPerSymbol).toInt()
        val set = SoundModem.setOf(symbol)
        val i = (stepNo - historyFirst).toInt()
        if (i !in 0 until heard.size) return reset()
        val b = heard[i][set]
        val ok = sure[i][set]
        if (length < 0) {
            header += b
            if (header.size < SoundModem.HEADER) return
            val (a, inv, c) = header
            val len = when {
                a >= 0 && (a == c || (a xor inv) == 0xff) -> a
                c >= 0 && (c xor inv) == 0xff -> c
                else -> -1
            }
            if (len < 1 || len > SoundModem.MAX_FRAME) { headerFails++; return reset() }
            length = len
            return
        }
        if (!ok) doubtful += read.size
        read += b.coerceAtLeast(0)
        if (read.size == length + 2 + SoundModem.PARITY) {
            val word = ByteArray(read.size) { read[it].toByte() }
            lastWord = read.toIntArray()
            val erasures = doubtful.takeIf { it.size <= SoundModem.PARITY - 2 }.orEmpty()
            val data = ReedSolomon.decode(word, SoundModem.PARITY, erasures)
                ?: ReedSolomon.decode(word, SoundModem.PARITY)
            if (data != null) {
                val crc = ((data[length].toInt() and 0xff) shl 8) or (data[length + 1].toInt() and 0xff)
                if (Crc16.of(data, 0, length) == crc) out += data.copyOf(length)
            }
            reset()
        }
    }

    /** For tests: preambles locked onto, and the last coded word read (before repair). */
    internal var locks = 0
    internal var lastWord: IntArray? = null
    internal var headerFails = 0

    private fun reset() { lockedAt = -1; runStart = -1; bestStep = -1; bestScore = Double.NEGATIVE_INFINITY; length = -1; header.clear(); read.clear(); doubtful.clear() }

    /**
     * When most of the preamble's symbols (each in its own set) end at [stepNo]: how loud they were
     * (sum of log powers); null when it is not the preamble.
     */
    private fun preambleScore(stepNo: Long): Double? {
        val p = SoundModem.PREAMBLE
        var misses = 0
        var score = 0.0
        for (k in p.indices) {
            val i = (stepNo - (p.size - 1 - k).toLong() * stepsPerSymbol - historyFirst).toInt()
            if (i !in 0 until heard.size) return null
            val set = SoundModem.setOf(k)
            if (heard[i][set] != p[k]) { if (++misses > PREAMBLE_MISSES) return null } else score += level[i][set]
        }
        return score
    }

    private fun analyze(pos: Long) {
        val off = (pos - bufStart).toInt()
        val bytes = IntArray(SoundModem.SETS)
        val clear = BooleanArray(SoundModem.SETS)
        val loud = DoubleArray(SoundModem.SETS)
        var any = false
        for (set in 0 until SoundModem.SETS) {
            var value = 0
            var weakest = Double.MAX_VALUE
            var present = true
            var sharp = true
            for (bank in 0..1) {
                var top = -1.0; var second = -1.0; var idx = 0
                val cs = coeffs[set][bank]
                for (t in 0 until SoundModem.TONES) {
                    val c = cs[t]
                    var s1 = 0.0; var s2 = 0.0
                    for (i in 0 until window) {
                        val s0 = buf[off + i] + c * s1 - s2
                        s2 = s1; s1 = s0
                    }
                    val e = s1 * s1 + s2 * s2 - c * s1 * s2
                    if (e > top) { second = top; top = e; idx = t } else if (e > second) second = e
                }
                value = (value shl 4) or idx
                weakest = minOf(weakest, top)
                if (top <= MIN_ENERGY * window * window) present = false
                if (top <= second * CLEAR) sharp = false
            }
            bytes[set] = if (present) value else -1
            clear[set] = present && sharp
            loud[set] = kotlin.math.ln(weakest.coerceAtLeast(1e-30))
            if (clear[set]) any = true
        }
        if (any) tonesHeardAtStep = pos / step
        heard.addLast(bytes)
        sure.addLast(clear)
        level.addLast(loud)
        if (heard.size > HISTORY) { heard.removeFirst(); sure.removeFirst(); level.removeFirst(); historyFirst++ }
    }

    private fun append(samples: FloatArray) {
        if (bufLen + samples.size > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, bufLen + samples.size))
        samples.copyInto(buf, bufLen)
        bufLen += samples.size
    }

    private fun trim() {
        // Keep from the step being analyzed on; the history holds the decisions, not the sound.
        val drop = (next - bufStart).toInt().coerceAtMost(bufLen)
        if (drop > rate) {
            buf.copyInto(buf, 0, drop, bufLen)
            bufLen -= drop
            bufStart += drop
        }
    }

    private companion object {
        const val HISTORY = 400
        /** Preamble symbols that may be lost (to an echo) while still locking on. */
        const val PREAMBLE_MISSES = 3
        /** A tone stands out clearly when it is this much stronger than the second loudest (power ratio). */
        const val CLEAR = 2.0
        /** Quietest tone power accepted (per window², for amplitude ≈ 0.003). */
        const val MIN_ENERGY = 2e-6
    }
}
