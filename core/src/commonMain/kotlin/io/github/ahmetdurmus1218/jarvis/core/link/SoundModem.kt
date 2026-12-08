package io.github.ahmetdurmus1218.jarvis.core.link

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Phone → PC without a network, a cable or a PC camera (D58): the phone's speaker plays short tones and
 * the PC's microphone hears them, like an old modem.
 *
 * Every symbol plays two tones at once, one from each bank of 32 (1000-2550 Hz and 3000-4550 Hz, 50 Hz
 * apart), so it carries 10 bits. A symbol lasts [SYMBOL_MS]; the receiver listens to a [WINDOW_MS]
 * slice of it late in the symbol, after the room's first echoes of the previous tone have died down.
 * That is ~41 bytes a second: a question goes in a few seconds, which keeps the data that crosses
 * small by design.
 *
 * A transmission ("burst") carries one frame of at most [MAX_FRAME] bytes: a preamble the receiver
 * locks onto, the length (sent with its complement, so a wrong length is noticed), the bytes and a
 * CRC-16. A frame that arrives damaged is simply dropped; the sender repeats what is missing.
 */
object SoundModem {
    const val SYMBOL_MS = 30
    const val WINDOW_MS = 20
    const val STEP_MS = 5
    const val BANK_A_HZ = 1000.0
    const val BANK_B_HZ = 3000.0
    const val TONE_STEP_HZ = 50.0
    const val TONES = 32
    const val MAX_FRAME = 120

    /** Alternating extremes, then a fixed word: unlikely in speech or music. */
    internal val PREAMBLE = listOf(0 to 31, 31 to 0, 0 to 31, 31 to 0, 0 to 31, 31 to 0, 9 to 22, 27 to 4, 14 to 17, 3 to 28)

    fun toneHz(bank: Int, index: Int): Double = (if (bank == 0) BANK_A_HZ else BANK_B_HZ) + index * TONE_STEP_HZ

    /** How long [bytes] take to play, in milliseconds. */
    fun durationMs(bytes: Int): Int = (PREAMBLE.size + 2 + symbolsFor(bytes + 2)) * SYMBOL_MS + LEAD_MS + TAIL_MS

    private const val LEAD_MS = 60
    private const val TAIL_MS = 90

    internal fun symbolsFor(bytes: Int) = (bytes * 8 + 9) / 10

    /** The 10-bit symbols for [data]: (bank A tone, bank B tone) pairs. */
    internal fun symbols(data: ByteArray): List<Pair<Int, Int>> {
        require(data.isNotEmpty() && data.size <= MAX_FRAME) { "frame of ${data.size} bytes" }
        val len = data.size
        val inv = len.inv() and 0xff
        val header = listOf(
            Pair((len ushr 3) and 31, (len and 7) shl 2),
            Pair((inv ushr 3) and 31, (inv and 7) shl 2),
        )
        val withCrc = data + Crc16.of(data).let { byteArrayOf((it ushr 8).toByte(), it.toByte()) }
        return PREAMBLE + header + bitsToSymbols(withCrc)
    }

    internal fun bitsToSymbols(bytes: ByteArray): List<Pair<Int, Int>> {
        val out = mutableListOf<Pair<Int, Int>>()
        var acc = 0
        var n = 0
        val tens = mutableListOf<Int>()
        for (b in bytes) {
            acc = (acc shl 8) or (b.toInt() and 0xff); n += 8
            while (n >= 10) { tens += (acc ushr (n - 10)) and 0x3ff; n -= 10 }
        }
        if (n > 0) tens += (acc shl (10 - n)) and 0x3ff
        for (t in tens) out += (t ushr 5) to (t and 31)
        return out
    }

    internal fun symbolsToBytes(symbols: List<Pair<Int, Int>>, count: Int): ByteArray {
        val out = ByteArray(count)
        var acc = 0L
        var n = 0
        var i = 0
        for ((a, b) in symbols) {
            acc = (acc shl 10) or ((a shl 5) or b).toLong(); n += 10
            while (n >= 8 && i < count) { out[i++] = (acc ushr (n - 8)).toByte(); n -= 8 }
            if (i == count) break
        }
        return out
    }

    /** The sound for one frame, mono floats in -1..1 at [rate] Hz. */
    fun encode(data: ByteArray, rate: Int): FloatArray {
        val syms = symbols(data)
        val perSym = rate * SYMBOL_MS / 1000
        val lead = rate * LEAD_MS / 1000
        val tail = rate * TAIL_MS / 1000
        val out = FloatArray(lead + syms.size * perSym + tail)
        val ramp = rate * 2 / 1000 // 2 ms fade in and out: no clicks between symbols
        for ((k, s) in syms.withIndex()) {
            val fa = toneHz(0, s.first)
            val fb = toneHz(1, s.second)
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
    fun encodePcm16(data: ByteArray, rate: Int): ShortArray =
        encode(data, rate).let { f -> ShortArray(f.size) { (f[it] * 32000f).roundToInt().coerceIn(-32767, 32767).toShort() } }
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
 * Listens to microphone samples and returns every frame that arrives whole. Feed it any chunk sizes at
 * the microphone's own rate (16, 44.1 or 48 kHz).
 */
class SoundReceiver(private val rate: Int) {
    private val window = rate * SoundModem.WINDOW_MS / 1000
    private val step = rate * SoundModem.STEP_MS / 1000
    private val stepsPerSymbol = SoundModem.SYMBOL_MS / SoundModem.STEP_MS
    private val coeffs = Array(2) { bank -> DoubleArray(SoundModem.TONES) { 2 * cos(2 * PI * SoundModem.toneHz(bank, it) / rate) } }

    private var buf = FloatArray(rate * 2)
    private var bufStart = 0L // absolute index of buf[0]
    private var bufLen = 0
    private var next = 0L // absolute sample index of the next step to analyze

    /** The best tones of each analyzed step, newest last (absolute step number = position in the stream / step). */
    private val history = ArrayDeque<Pair<Int, Int>>()
    private var historyFirst = 0L

    private var lockedAt = -1L // step where the last preamble symbol was read
    private var runStart = -1L // consecutive steps (phases) at which the whole preamble matched
    private var runEnd = -1L
    private var expected = -1 // symbols still to read after the header
    private var length = -1
    private val read = mutableListOf<Pair<Int, Int>>()

    fun feed(samples: FloatArray): List<ByteArray> {
        append(samples)
        val out = mutableListOf<ByteArray>()
        while (next + window <= bufStart + bufLen) {
            val tones = analyze(next)
            val stepNo = next / step
            history.addLast(tones)
            if (history.size > HISTORY) { history.removeFirst(); historyFirst++ }
            onStep(stepNo, out)
            next += step
        }
        trim()
        return out
    }

    private fun onStep(stepNo: Long, out: MutableList<ByteArray>) {
        if (lockedAt < 0) {
            if (preambleEndsAt(stepNo)) {
                if (runStart < 0) runStart = stepNo
                runEnd = stepNo
                return
            }
            if (runStart < 0) return
            // Every phase in the run heard the preamble; the middle one (rounded late) sits inside the
            // symbol, clear of both neighbours and past the first echoes of the previous tone.
            lockedAt = runStart + (runEnd - runStart + 1) / 2
            runStart = -1; runEnd = -1
            read.clear(); expected = 2; length = -1
        }
        if ((stepNo - lockedAt) % stepsPerSymbol != 0L || stepNo == lockedAt) return
        read += at(stepNo) ?: return reset()
        if (length < 0 && read.size == 2) {
            val (h1, h2) = read
            val len = (h1.first shl 3) or (h1.second ushr 2)
            val inv = (h2.first shl 3) or (h2.second ushr 2)
            if (len < 1 || len > SoundModem.MAX_FRAME || (len xor inv) and 0xff != 0xff) return reset()
            length = len
            read.clear()
            expected = SoundModem.symbolsFor(len + 2)
            return
        }
        if (length > 0 && read.size == expected) {
            val bytes = SoundModem.symbolsToBytes(read, length + 2)
            val crc = ((bytes[length].toInt() and 0xff) shl 8) or (bytes[length + 1].toInt() and 0xff)
            if (Crc16.of(bytes, 0, length) == crc) out += bytes.copyOf(length)
            reset()
        }
    }

    private fun reset() { lockedAt = -1; runStart = -1; runEnd = -1; expected = -1; length = -1; read.clear() }

    private fun at(stepNo: Long): Pair<Int, Int>? = (stepNo - historyFirst).toInt().takeIf { it in 0 until history.size }?.let { history[it] }

    private fun preambleEndsAt(stepNo: Long): Boolean {
        val p = SoundModem.PREAMBLE
        for (k in p.indices) {
            val s = at(stepNo - (p.size - 1 - k).toLong() * stepsPerSymbol) ?: return false
            if (s != p[k]) return false
        }
        return true
    }

    private fun analyze(pos: Long): Pair<Int, Int> {
        val off = (pos - bufStart).toInt()
        val best = IntArray(2)
        val ok = BooleanArray(2)
        for (bank in 0..1) {
            var top = -1.0; var second = -1.0; var idx = 0
            for (t in 0 until SoundModem.TONES) {
                val c = coeffs[bank][t]
                var s1 = 0.0; var s2 = 0.0
                for (i in 0 until window) {
                    val s0 = buf[off + i] + c * s1 - s2
                    s2 = s1; s1 = s0
                }
                val e = s1 * s1 + s2 * s2 - c * s1 * s2
                if (e > top) { second = top; top = e; idx = t } else if (e > second) second = e
            }
            best[bank] = idx
            ok[bank] = top > MIN_ENERGY * window * window && top > second * CLEAR
        }
        return if (ok[0] && ok[1]) best[0] to best[1] else -1 to -1
    }

    private fun append(samples: FloatArray) {
        if (bufLen + samples.size > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, bufLen + samples.size))
        samples.copyInto(buf, bufLen)
        bufLen += samples.size
    }

    private fun trim() {
        // Keep from the step being analyzed on; history holds the decisions, not the sound.
        val drop = (next - bufStart).toInt().coerceAtMost(bufLen)
        if (drop > rate) {
            buf.copyInto(buf, 0, drop, bufLen)
            bufLen -= drop
            bufStart += drop
        }
    }

    private companion object {
        const val HISTORY = 400
        /** A tone must clearly win over the second loudest (power ratio). */
        const val CLEAR = 2.0
        /** Quietest tone power accepted (per window², for amplitude ≈ 0.003). */
        const val MIN_ENERGY = 2e-6
    }
}
