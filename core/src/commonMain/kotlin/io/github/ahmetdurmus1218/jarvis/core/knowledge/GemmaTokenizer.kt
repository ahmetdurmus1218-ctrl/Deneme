package io.github.ahmetdurmus1218.jarvis.core.knowledge

/**
 * The Gemma tokenizer (EmbeddingGemma 2, D124) read from `tokenizer.json`: spaces become "▁",
 * the text is split into characters, the adjacent pair whose joined piece comes from the earliest merge is merged until no pair
 * is a piece, and characters outside the vocabulary become their UTF-8 bytes (`<0xC3>` pieces). `<bos>` and
 * `<eos>` are added around it. Text that spells a special token ("<bos>") stays plain text: a document can never
 * smuggle control tokens in.
 */
class GemmaTokenizer private constructor(
    private val ids: HashMap<String, Int>,
    private val scores: FloatArray,
    private val byteIds: IntArray,
    val bos: Int,
    val eos: Int,
    private val unk: Int,
) {
    /** Token ids of [text] with `<bos>` and `<eos>`, at most [maxTokens] in all (the text is cut, `<eos>` kept). */
    fun encode(text: String, maxTokens: Int = Int.MAX_VALUE): IntArray {
        val body = pieces(text.replace(' ', '▁'))
        val keep = minOf(body.size, (maxTokens - 2).coerceAtLeast(0))
        val out = IntArray(keep + 2)
        out[0] = bos
        for (i in 0 until keep) out[i + 1] = body[i]
        out[keep + 1] = eos
        return out
    }

    private class Symbol(var text: String, var prev: Int, var next: Int, var alive: Boolean = true)

    private fun pieces(text: String): List<Int> {
        if (text.isEmpty()) return emptyList()
        // One symbol per Unicode character (surrogate pairs kept together).
        val symbols = ArrayList<Symbol>()
        var i = 0
        while (i < text.length) {
            val step = if (text[i].isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()) 2 else 1
            symbols += Symbol(text.substring(i, i + step), symbols.size - 1, symbols.size + 1)
            i += step
        }
        symbols.last().next = -1
        // Candidate merges, best score first, leftmost first on ties.
        val queue = PairQueue()
        fun offer(left: Int) {
            if (left < 0) return
            val right = symbols[left].next
            if (right < 0) return
            val joined = symbols[left].text + symbols[right].text
            val id = ids[joined] ?: return
            queue.add(scores[id], left, right, joined.length)
        }
        for (s in 0 until symbols.size - 1) offer(s)
        while (true) {
            val (left, right, length) = queue.poll() ?: break
            val l = symbols[left]
            val r = symbols[right]
            // Stale: one side already merged into something else.
            if (!l.alive || !r.alive || l.next != right || l.text.length + r.text.length != length) continue
            l.text += r.text
            r.alive = false
            l.next = r.next
            if (r.next >= 0) symbols[r.next].prev = left
            offer(l.prev)
            offer(left)
        }
        val out = ArrayList<Int>(symbols.size)
        var s = 0
        while (s >= 0 && s < symbols.size) {
            val sym = symbols[s]
            val id = ids[sym.text]
            if (id != null) {
                out += id
            } else {
                for (b in sym.text.encodeToByteArray()) out += byteIds[b.toInt() and 0xff].takeIf { it >= 0 } ?: unk
            }
            s = sym.next
        }
        return out
    }

    /** A small binary heap of (score, left, right, joined length): higher score first, then smaller left. */
    private class PairQueue {
        private var scores = FloatArray(64)
        private var lefts = IntArray(64)
        private var rights = IntArray(64)
        private var lengths = IntArray(64)
        private var size = 0

        private fun before(a: Int, b: Int) = scores[a] > scores[b] || (scores[a] == scores[b] && lefts[a] < lefts[b])

        private fun swap(a: Int, b: Int) {
            val s = scores[a]; scores[a] = scores[b]; scores[b] = s
            val l = lefts[a]; lefts[a] = lefts[b]; lefts[b] = l
            val r = rights[a]; rights[a] = rights[b]; rights[b] = r
            val n = lengths[a]; lengths[a] = lengths[b]; lengths[b] = n
        }

        fun add(score: Float, left: Int, right: Int, length: Int) {
            if (size == scores.size) {
                scores = scores.copyOf(size * 2); lefts = lefts.copyOf(size * 2)
                rights = rights.copyOf(size * 2); lengths = lengths.copyOf(size * 2)
            }
            scores[size] = score; lefts[size] = left; rights[size] = right; lengths[size] = length
            var c = size++
            while (c > 0) {
                val p = (c - 1) / 2
                if (!before(c, p)) break
                swap(c, p); c = p
            }
        }

        fun poll(): Triple<Int, Int, Int>? {
            if (size == 0) return null
            val top = Triple(lefts[0], rights[0], lengths[0])
            size--
            if (size > 0) {
                swap(0, size)
                var p = 0
                while (true) {
                    val a = 2 * p + 1
                    val b = a + 1
                    var best = p
                    if (a < size && before(a, best)) best = a
                    if (b < size && before(b, best)) best = b
                    if (best == p) break
                    swap(p, best); p = best
                }
            }
            return top
        }
    }

    companion object {
        /**
         * Reads Hugging Face's `tokenizer.json` (a BPE model converted from SentencePiece). A piece's priority is the
         * rank of the first merge that makes it, so the earliest merge wins as in the original. Special tokens and
         * byte pieces are never produced by merging.
         */
        fun fromJson(bytes: ByteArray): GemmaTokenizer {
            val r = Json(bytes)
            val ids = HashMap<String, Int>(300_000)
            val byteIds = IntArray(256) { -1 }
            val special = HashSet<String>()
            var scores = FloatArray(0)
            var unk = 0
            var sawMerges = false
            r.obj { key ->
                when (key) {
                    "added_tokens" -> r.arr {
                        var content = ""
                        var isSpecial = false
                        r.obj { k ->
                            when (k) {
                                "content" -> content = r.string()
                                "special" -> isSpecial = r.bool()
                                else -> r.skip()
                            }
                        }
                        if (isSpecial) special += content
                    }
                    "model" -> r.obj { k ->
                        when (k) {
                            "vocab" -> r.obj { piece ->
                                val id = r.int()
                                val byte = if (piece.length == 6 && piece.startsWith("<0x") && piece.endsWith(">")) piece.substring(3, 5).toIntOrNull(16) else null
                                when {
                                    byte != null -> byteIds[byte] = id
                                    piece == "<unk>" -> unk = id
                                    else -> ids[piece] = id
                                }
                            }
                            "merges" -> {
                                sawMerges = true
                                scores = FloatArray((ids.values.maxOrNull() ?: 0) + 1) { Float.NEGATIVE_INFINITY }
                                var rank = 0
                                r.arr {
                                    var left = ""
                                    var right = ""
                                    var n = 0
                                    r.arr { if (n++ == 0) left = r.string() else right = r.string() }
                                    val id = ids[left + right]
                                    if (id != null && scores[id] == Float.NEGATIVE_INFINITY) scores[id] = -rank.toFloat()
                                    rank++
                                }
                            }
                            else -> r.skip()
                        }
                    }
                    else -> r.skip()
                }
            }
            val bos = ids["<bos>"] ?: -1
            val eos = ids["<eos>"] ?: -1
            require(bos >= 0 && eos >= 0 && sawMerges && ids.isNotEmpty()) { "not a Gemma tokenizer.json" }
            special.forEach { ids.remove(it) }
            // A piece no merge makes is never a merge result: keep it out of the merge candidates.
            val mergeable = HashMap<String, Int>(ids.size)
            for ((piece, id) in ids) if (id < scores.size && scores[id] != Float.NEGATIVE_INFINITY || piece.length == 1 || isOneCodePoint(piece)) mergeable[piece] = id
            return GemmaTokenizer(mergeable, scores, byteIds, bos, eos, unk)
        }

        private fun isOneCodePoint(s: String) = s.length == 2 && s[0].isHighSurrogate() && s[1].isLowSurrogate()
    }

    /** A small pull reader for tokenizer.json: objects, arrays, strings, numbers, booleans, null. */
    private class Json(private val b: ByteArray) {
        private var pos = 0

        private fun ws() { while (pos < b.size && b[pos].toInt().toChar() in " \t\r\n") pos++ }
        private fun peek(): Char { ws(); require(pos < b.size) { "truncated tokenizer.json" }; return b[pos].toInt().toChar() }
        private fun expect(c: Char) { require(peek() == c) { "tokenizer.json: expected $c at $pos" }; pos++ }

        fun obj(onKey: (String) -> Unit) {
            expect('{')
            if (peek() == '}') { pos++; return }
            while (true) {
                val key = string()
                expect(':')
                onKey(key)
                if (peek() == ',') { pos++; continue }
                expect('}'); return
            }
        }

        fun arr(onItem: () -> Unit) {
            expect('[')
            if (peek() == ']') { pos++; return }
            while (true) {
                onItem()
                if (peek() == ',') { pos++; continue }
                expect(']'); return
            }
        }

        fun string(): String {
            expect('"')
            val start = pos
            // Fast path: no escapes.
            while (pos < b.size && b[pos] != '"'.code.toByte() && b[pos] != '\\'.code.toByte()) pos++
            require(pos < b.size) { "truncated tokenizer.json" }
            if (b[pos] == '"'.code.toByte()) return b.decodeToString(start, pos).also { pos++ }
            val out = StringBuilder(b.decodeToString(start, pos))
            while (true) {
                require(pos < b.size) { "truncated tokenizer.json" }
                val c = b[pos]
                when (c) {
                    '"'.code.toByte() -> { pos++; return out.toString() }
                    '\\'.code.toByte() -> {
                        val e = b[pos + 1].toInt().toChar()
                        pos += 2
                        when (e) {
                            'n' -> out.append('\n'); 't' -> out.append('\t'); 'r' -> out.append('\r')
                            'b' -> out.append('\b'); 'f' -> out.append('\u000C')
                            'u' -> { out.append(b.decodeToString(pos, pos + 4).toInt(16).toChar()); pos += 4 }
                            else -> out.append(e)
                        }
                    }
                    else -> {
                        val s = pos
                        while (pos < b.size && b[pos] != '"'.code.toByte() && b[pos] != '\\'.code.toByte()) pos++
                        out.append(b.decodeToString(s, pos))
                    }
                }
            }
        }

        fun int(): Int {
            ws()
            val s = pos
            while (pos < b.size && (b[pos].toInt().toChar().isDigit() || b[pos].toInt().toChar() == '-')) pos++
            return b.decodeToString(s, pos).toInt()
        }

        fun bool(): Boolean = when (peek()) {
            't' -> { pos += 4; true }
            'f' -> { pos += 5; false }
            else -> error("tokenizer.json: expected a boolean at $pos")
        }

        fun skip() {
            when (peek()) {
                '{' -> obj { skip() }
                '[' -> arr { skip() }
                '"' -> string()
                't', 'f' -> bool()
                'n' -> pos += 4
                else -> { while (pos < b.size && b[pos].toInt().toChar() !in ",}] \t\r\n") pos++ }
            }
        }
    }
}
