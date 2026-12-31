package io.github.ahmetdurmus1218.jarvis.core.llm

/**
 * Qwen4's words as numbers and back (D169). The chip's engine speaks only token numbers, so Rick turns text into them
 * itself, with the model's own word list (tiktoken.model: one "base64 rank" line per word, downloaded with the model):
 * a piece of text is split into bytes, and the pair with the lowest rank is joined until none is left.
 */
class Qwen4Words private constructor(private val starts: IntArray, private val bytes: ByteArray, private val table: IntArray) {
    private val mask = table.size - 1

    /** How many ordinary words there are; the control words come after them. */
    val size: Int get() = starts.size - 1

    private fun rank(b: ByteArray, from: Int, to: Int): Int {
        var at = slot(b, from, to, mask)
        while (true) {
            val word = table[at]
            if (word < 0) return -1
            val start = starts[word]
            if (starts[word + 1] - start == to - from) {
                var i = from
                while (i < to && bytes[start + i - from] == b[i]) i++
                if (i == to) return word
            }
            at = (at + 1) and mask
        }
    }

    private fun piece(text: String): IntArray {
        val b = text.encodeToByteArray()
        val whole = rank(b, 0, b.size)
        return if (whole >= 0) intArrayOf(whole) else join(b)
    }

    private fun join(b: ByteArray): IntArray {
        // cuts[0 until n] are where the parts start, and cuts[n - 1] is the end.
        val cuts = IntArray(b.size + 1) { it }
        var n = cuts.size
        fun pair(i: Int) = if (i + 2 < n) rank(b, cuts[i], cuts[i + 2]) else -1
        val ranks = IntArray(n)
        for (i in 0 until n) ranks[i] = pair(i)
        while (true) {
            var best = -1
            for (i in 0 until n) if (ranks[i] >= 0 && (best < 0 || ranks[i] < ranks[best])) best = i
            if (best < 0) break
            cuts.copyInto(cuts, best + 1, best + 2, n)
            ranks.copyInto(ranks, best + 1, best + 2, n)
            n--
            ranks[best] = pair(best)
            if (best > 0) ranks[best - 1] = pair(best - 1)
        }
        return IntArray(n - 1) { rank(b, cuts[it], cuts[it + 1]) }
    }

    /** Plain text. What looks like a control word in it stays text, so nothing the user or a page says can become one. */
    fun encode(text: String): IntArray {
        val out = Ids(text.length / 2 + 16)
        val known = HashMap<String, IntArray>() // Turkish texts repeat their longer words.
        for (m in PIECES.findAll(text)) out.add(known.getOrPut(m.value) { piece(m.value) })
        return out.toArray()
    }

    /** The bytes of one word; nothing for a control word. */
    fun word(id: Int): ByteArray = if (id in 0 until size) bytes.copyOfRange(starts[id], starts[id + 1]) else ByteArray(0)

    fun decode(ids: IntArray): String = Decoder().let { d -> ids.joinToString("") { d.add(it) } + d.end() }

    /** Words that come one after the other, as text. A letter made of several of them comes out when it is whole. */
    inner class Decoder {
        private var rest = ByteArray(0)

        fun add(id: Int): String {
            val all = rest + word(id)
            val whole = wholeUntil(all)
            rest = all.copyOfRange(whole, all.size)
            return all.decodeToString(0, whole)
        }

        /** What is left at the end: half a letter becomes the usual replacement sign. */
        fun end(): String = rest.decodeToString().also { rest = ByteArray(0) }
    }

    companion object {
        const val END_OF_TEXT = 248044
        const val IM_START = 248045
        const val IM_END = 248046
        const val THINK = 248068
        const val THINK_END = 248069

        // Unicode's own white space, spelled out: what "\s" means differs between the JVM and Android.
        private const val S = "\\t-\\r \\x85\\xa0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000"
        private val PIECES = Regex(
            "'(?:[sSſ]|[tT]|[rR][eE]|[vV][eE]|[mM]|[lL][lL]|[dD])|[^\\r\\n\\p{L}\\p{N}]?[\\p{L}\\p{M}]+|\\p{N}| ?[^$S\\p{L}\\p{M}\\p{N}]+[\\r\\n]*|[$S]*[\\r\\n]+|[$S]+(?![^$S])|[$S]+",
        )

        /** Where the last whole letter of [b] ends (UTF-8). */
        internal fun wholeUntil(b: ByteArray): Int {
            var i = b.size - 1
            var back = 0
            while (i >= 0 && back < 3 && (b[i].toInt() and 0xC0) == 0x80) { i--; back++ }
            if (i < 0) return b.size
            val lead = b[i].toInt() and 0xFF
            val needs = when { lead >= 0xF0 -> 4; lead >= 0xE0 -> 3; lead >= 0xC0 -> 2; else -> 1 }
            return if (needs > back + 1) i else b.size
        }

        private fun slot(b: ByteArray, from: Int, to: Int, mask: Int): Int {
            var h = -2128831035 // FNV-1a
            for (i in from until to) h = (h xor b[i].toInt()) * 16777619
            return (h xor (h ushr 15)) and mask
        }

        /** Reads the model's own word list. Throws when it is not one. */
        fun parse(file: ByteArray): Qwen4Words {
            val starts = Ids(260_000)
            val words = Bytes(file.size)
            starts.add(0)
            var at = 0
            var line = 0
            while (at < file.size) {
                var space = at
                while (space < file.size && file[space] != SPACE) space++
                var end = space
                while (end < file.size && file[end] != NEW_LINE) end++
                require(space < end && space > at) { "Kelime listesi okunamadı (satır ${line + 1})" }
                base64(file, at, space, words)
                var rank = 0
                for (i in space + 1 until end) {
                    val d = file[i] - ZERO
                    if (file[i] == CARRIAGE) continue
                    require(d in 0..9) { "Kelime listesi okunamadı (satır ${line + 1})" }
                    rank = rank * 10 + d
                }
                require(rank == line) { "Kelime listesi sırasız (satır ${line + 1})" }
                starts.add(words.size)
                line++
                at = end + 1
            }
            require(line > 0) { "Kelime listesi boş" }
            val s = starts.toArray()
            val b = words.toArray()
            var slots = 1024
            while (slots < line * 2) slots *= 2
            val table = IntArray(slots) { -1 }
            for (w in 0 until line) {
                var i = slot(b, s[w], s[w + 1], slots - 1)
                while (table[i] >= 0) i = (i + 1) and (slots - 1)
                table[i] = w
            }
            return Qwen4Words(s, b, table)
        }

        private const val SPACE = ' '.code.toByte()
        private const val NEW_LINE = '\n'.code.toByte()
        private const val CARRIAGE = '\r'.code.toByte()
        private const val ZERO = '0'.code.toByte()

        private val DIGIT = IntArray(256) { -1 }.also { t ->
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".forEachIndexed { i, c -> t[c.code] = i }
        }

        private fun base64(from: ByteArray, start: Int, end: Int, to: Bytes) {
            var bits = 0
            var have = 0
            for (i in start until end) {
                if (from[i] == '='.code.toByte()) break
                val d = DIGIT[from[i].toInt() and 0xFF]
                require(d >= 0) { "Kelime listesi okunamadı" }
                bits = (bits shl 6) or d
                have += 6
                if (have >= 8) {
                    have -= 8
                    to.add((bits shr have).toByte())
                }
            }
        }
    }
}

/** A growing list of numbers without boxing. */
class Ids(room: Int = 64) {
    private var all = IntArray(room)
    var size = 0
        private set

    fun add(id: Int) {
        if (size == all.size) all = all.copyOf(size * 2)
        all[size++] = id
    }

    fun add(some: IntArray) {
        if (size + some.size > all.size) all = all.copyOf(maxOf(all.size * 2, size + some.size))
        some.copyInto(all, size)
        size += some.size
    }

    fun toArray(): IntArray = all.copyOf(size)
}

private class Bytes(room: Int) {
    private var all = ByteArray(room)
    var size = 0
        private set

    fun add(b: Byte) {
        if (size == all.size) all = all.copyOf(size * 2)
        all[size++] = b
    }

    fun toArray(): ByteArray = all.copyOf(size)
}
