package io.github.ahmetdurmus1218.jarvis.core.llm

/**
 * How long a conversation or document the model can hold at once, from the model file itself.
 *
 * A model's "context" is limited by memory, not by the model: every token it holds keeps a key and a
 * value per attention layer (the KV cache). Newer models keep that small: Qwen 3.5 and Qwen4 give only
 * one layer in four full attention (the rest are linear "SSM" layers whose state does not grow), and
 * Gemma 4 lets most layers look only at the last 512–1,024 tokens. [shape] reads those facts from the
 * GGUF header, [kvBytesPerToken] turns them into bytes, and [choose] picks the largest window that
 * fits the memory budget. What still does not fit (a book, a long archive) is read in pieces by
 * [LongReader].
 */
object ContextPlan {
    /** Bytes per element of the KV cache: llama.cpp's f16, or q8_0 (32 values in 34 bytes). */
    enum class KvType(val bytesPerElement: Double) { F16(2.0), Q8_0(34.0 / 32.0) }

    data class ModelShape(
        val arch: String,
        val layers: Int,
        val nativeContext: Int,
        /** Per layer: number of KV heads. */
        val kvHeads: List<Int>,
        val keyLength: Int,
        val valueLength: Int,
        /** Per layer: true when the layer keeps a KV entry for every token it has seen. */
        val growing: List<Boolean>,
        /** Per layer: true for a sliding-window layer (keeps only [slidingWindow] tokens). */
        val sliding: List<Boolean>,
        val slidingWindow: Int,
        val keyLengthSwa: Int,
        val valueLengthSwa: Int,
    )

    /** Bytes the KV cache grows by for each token held. */
    fun kvBytesPerToken(s: ModelShape, kv: KvType): Long {
        var elements = 0L
        for (i in 0 until s.layers) if (s.growing[i]) elements += s.kvHeads[i].toLong() * (s.keyLength + s.valueLength)
        return kotlin.math.ceil(elements * kv.bytesPerElement).toLong()
    }

    /** Fixed bytes of the sliding-window layers (they stop growing at [ModelShape.slidingWindow] tokens). */
    fun slidingBytes(s: ModelShape, kv: KvType): Long {
        var elements = 0L
        for (i in 0 until s.layers) if (s.sliding[i]) elements += s.kvHeads[i].toLong() * (s.keyLengthSwa + s.valueLengthSwa)
        return kotlin.math.ceil(elements * s.slidingWindow * kv.bytesPerElement).toLong()
    }

    /**
     * The largest context (a multiple of [step]) whose KV cache fits [budgetBytes], between [floor] and
     * the model's own limit (and [cap]).
     */
    fun choose(s: ModelShape, budgetBytes: Long, kv: KvType, floor: Int = 8192, cap: Int = 262_144, step: Int = 4096): Int {
        val top = minOf(s.nativeContext.takeIf { it > 0 } ?: cap, cap)
        val per = kvBytesPerToken(s, kv).coerceAtLeast(1)
        val room = (budgetBytes - slidingBytes(s, kv)).coerceAtLeast(0)
        val fit = (room / per).coerceAtMost(top.toLong()).toInt() / step * step
        return fit.coerceIn(minOf(floor, top), top)
    }

    /** About how many Turkish words fit [tokens] (Turkish runs near two tokens a word in these tokenizers). */
    fun words(tokens: Int): Int = tokens / 2

    /** A rough token count for budgeting (Turkish text: about 3 characters a token; errs on the safe side). */
    fun estimateTokens(text: String): Int = (text.length + 2) / 3

    /** Reads the [ModelShape] from the start of a GGUF file (the header and metadata; tensors are not needed). */
    fun shape(head: ByteArray): ModelShape? {
        val kv = GgufMeta.read(head) ?: return null
        val arch = kv["general.architecture"] as? String ?: return null
        fun int(key: String): Int? = (kv["$arch.$key"] as? Number)?.toInt()
        val layers = int("block_count") ?: return null
        val heads = int("attention.head_count") ?: 0
        val kvHeads = when (val v = kv["$arch.attention.head_count_kv"]) {
            is Number -> List(layers) { v.toInt() }
            is List<*> -> v.map { (it as? Number)?.toInt() ?: 0 }.takeIf { it.size == layers }
            else -> null
        } ?: List(layers) { heads }
        val embd = int("embedding_length") ?: 0
        val keyLength = int("attention.key_length") ?: if (heads > 0) embd / heads else 0
        val valueLength = int("attention.value_length") ?: keyLength
        val interval = int("full_attention_interval")
        val pattern = (kv["$arch.attention.sliding_window_pattern"] as? List<*>)?.map { it == true }?.takeIf { it.size == layers }
        val window = int("attention.sliding_window") ?: 0
        val shared = int("attention.shared_kv_layers") ?: 0
        val sliding = pattern ?: List(layers) { false }
        // Layers after (layers - shared) reuse earlier layers' KV and keep none of their own.
        val ownKv = List(layers) { it < layers - shared }
        val growing = List(layers) { i ->
            ownKv[i] && !sliding[i] && (interval == null || interval <= 1 || (i + 1) % interval == 0)
        }
        return ModelShape(
            arch = arch,
            layers = layers,
            nativeContext = int("context_length") ?: 0,
            kvHeads = kvHeads,
            keyLength = keyLength,
            valueLength = valueLength,
            growing = growing,
            sliding = List(layers) { sliding[it] && ownKv[it] },
            slidingWindow = window,
            keyLengthSwa = int("attention.key_length_swa") ?: keyLength,
            valueLengthSwa = int("attention.value_length_swa") ?: valueLength,
        )
    }
}

/**
 * A minimal GGUF metadata reader: magic, version, counts, then the key/value pairs, read from a byte
 * array that holds the start of the file. Stops cleanly (returns what it has) when the array ends
 * before the metadata does, e.g. in a long tokenizer list after the keys that matter. Every length is
 * checked against the bytes that are there, so a damaged file cannot make it allocate or loop wildly.
 */
object GgufMeta {
    private const val MAX_STRING = 1 shl 20

    fun read(b: ByteArray): Map<String, Any?>? {
        val r = Reader(b)
        if (b.size < 24 || r.u32() != 0x46554747L) return null // "GGUF"
        val version = r.u32()
        if (version < 2 || version > 3) return null
        r.u64() // tensor count
        val count = r.u64()
        val out = LinkedHashMap<String, Any?>()
        for (i in 0 until count) {
            val key = r.string() ?: break
            val type = r.u32OrNull() ?: break
            val value = runCatching { r.value(type.toInt(), depth = 0) }.getOrElse { break }
            out[key] = value
        }
        return out
    }

    private class End : RuntimeException()

    private class Reader(val b: ByteArray) {
        var p = 0

        fun need(n: Long) { if (n < 0 || n > b.size - p) throw End() }

        fun u8(): Int { need(1); return b[p++].toInt() and 0xFF }
        fun u16(): Int { need(2); val v = (b[p].toInt() and 0xFF) or ((b[p + 1].toInt() and 0xFF) shl 8); p += 2; return v }
        fun u32(): Long { need(4); var v = 0L; for (i in 0 until 4) v = v or ((b[p + i].toLong() and 0xFF) shl (8 * i)); p += 4; return v }
        fun u32OrNull(): Long? = runCatching { u32() }.getOrNull()
        fun u64(): Long { need(8); var v = 0L; for (i in 0 until 8) v = v or ((b[p + i].toLong() and 0xFF) shl (8 * i)); p += 8; return v }

        fun string(): String? = runCatching {
            val n = u64()
            if (n > MAX_STRING) throw End()
            need(n)
            val s = b.decodeToString(p, p + n.toInt())
            p += n.toInt()
            s
        }.getOrNull()

        fun value(type: Int, depth: Int): Any? = when (type) {
            0 -> u8().toByte().toLong()
            1 -> u8().toLong()
            2 -> u16().toShort().toLong()
            3 -> u16().toLong()
            4 -> u32()
            5 -> u32().toInt().toLong()
            6 -> Float.fromBits(u32().toInt()).toDouble()
            7 -> u8() != 0
            8 -> string() ?: throw End()
            9 -> {
                if (depth > 2) throw End()
                val inner = u32().toInt()
                val n = u64()
                if (n < 0 || n > b.size.toLong()) throw End()
                if (n > 4096) { // long lists (tokenizer) are skipped, not kept
                    repeat(n.toInt()) { value(inner, depth + 1) }
                    null
                } else List(n.toInt()) { value(inner, depth + 1) }
            }
            10 -> u64()
            11 -> u64()
            12 -> Double.fromBits(u64())
            else -> throw End()
        }
    }
}
