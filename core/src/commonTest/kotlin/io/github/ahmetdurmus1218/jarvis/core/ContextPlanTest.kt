package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.llm.ContextPlan
import io.github.ahmetdurmus1218.jarvis.core.llm.ContextPlan.KvType
import io.github.ahmetdurmus1218.jarvis.core.llm.GgufMeta
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Builds a tiny GGUF header (version 3) with the given metadata, as llama.cpp writes it. */
private class GgufBuilder {
    private val out = ArrayList<Byte>()
    private var count = 0
    private val kv = ArrayList<Byte>()

    private fun MutableList<Byte>.le(v: Long, n: Int) { for (i in 0 until n) add(((v shr (8 * i)) and 0xFF).toByte()) }
    private fun MutableList<Byte>.str(s: String) { val b = s.encodeToByteArray(); le(b.size.toLong(), 8); addAll(b.toList()) }

    fun string(k: String, v: String) = apply { count++; kv.str(k); kv.le(8, 4); kv.str(v) }
    fun u32(k: String, v: Int) = apply { count++; kv.str(k); kv.le(4, 4); kv.le(v.toLong(), 4) }
    fun u32s(k: String, v: List<Int>) = apply { count++; kv.str(k); kv.le(9, 4); kv.le(4, 4); kv.le(v.size.toLong(), 8); v.forEach { kv.le(it.toLong(), 4) } }
    fun bools(k: String, v: List<Boolean>) = apply { count++; kv.str(k); kv.le(9, 4); kv.le(7, 4); kv.le(v.size.toLong(), 8); v.forEach { kv.add(if (it) 1 else 0) } }
    fun strings(k: String, v: List<String>) = apply { count++; kv.str(k); kv.le(9, 4); kv.le(8, 4); kv.le(v.size.toLong(), 8); v.forEach { kv.str(it) } }

    fun build(): ByteArray {
        out.addAll("GGUF".encodeToByteArray().toList())
        out.le(3, 4)
        out.le(0, 8)
        out.le(count.toLong(), 8)
        out.addAll(kv)
        return out.toByteArray()
    }
}

class ContextPlanTest {
    /** The header of Qwen 3.5 9B as read from the pinned file: 32 layers, full attention every 4th. */
    private fun qwen35() = GgufBuilder()
        .string("general.architecture", "qwen35")
        .u32("qwen35.block_count", 32)
        .u32("qwen35.context_length", 262_144)
        .u32("qwen35.embedding_length", 4096)
        .u32("qwen35.attention.head_count", 16)
        .u32("qwen35.attention.head_count_kv", 4)
        .u32("qwen35.attention.key_length", 256)
        .u32("qwen35.attention.value_length", 256)
        .u32("qwen35.full_attention_interval", 4)
        .strings("tokenizer.ggml.tokens", List(5000) { "t$it" })
        .build()

    /** Gemma 4 12B: 48 layers, 40 sliding (window 1024), full layers with one KV head. */
    private fun gemma12(): ByteArray {
        val pattern = List(48) { (it + 1) % 6 != 0 }
        return GgufBuilder()
            .string("general.architecture", "gemma4")
            .u32("gemma4.block_count", 48)
            .u32("gemma4.context_length", 262_144)
            .u32("gemma4.attention.head_count", 16)
            .u32s("gemma4.attention.head_count_kv", List(48) { if ((it + 1) % 6 == 0) 1 else 8 })
            .u32("gemma4.attention.key_length", 512)
            .u32("gemma4.attention.value_length", 512)
            .u32("gemma4.attention.sliding_window", 1024)
            .u32("gemma4.attention.shared_kv_layers", 0)
            .bools("gemma4.attention.sliding_window_pattern", pattern)
            .u32("gemma4.attention.key_length_swa", 256)
            .u32("gemma4.attention.value_length_swa", 256)
            .build()
    }

    @Test
    fun qwenHybridKeepsOnlyEveryFourthLayer() {
        val s = assertNotNull(ContextPlan.shape(qwen35()))
        assertEquals(8, s.growing.count { it })
        // 8 layers × 4 heads × (256 + 256) values × 2 bytes = 32 KiB per token.
        assertEquals(32_768, ContextPlan.kvBytesPerToken(s, KvType.F16))
        assertEquals(17_408, ContextPlan.kvBytesPerToken(s, KvType.Q8_0))
    }

    @Test
    fun choosesTheLargestWindowThatFits() {
        val s = assertNotNull(ContextPlan.shape(qwen35()))
        val gib = 1L shl 30
        // 1 GiB of q8_0 KV: 1 GiB / 17,408 B = 61,680 tokens → 61,440 (multiple of 4,096).
        assertEquals(61_440, ContextPlan.choose(s, gib, KvType.Q8_0))
        // Never under the floor, never over the model's own limit.
        assertEquals(8192, ContextPlan.choose(s, 1, KvType.Q8_0))
        assertEquals(262_144, ContextPlan.choose(s, 64 * gib, KvType.Q8_0))
        assertEquals(131_072, ContextPlan.choose(s, 64 * gib, KvType.Q8_0, cap = 131_072))
    }

    @Test
    fun gemmaSlidingLayersCostAFixedAmount() {
        val s = assertNotNull(ContextPlan.shape(gemma12()))
        assertEquals(8, s.growing.count { it })
        assertEquals(40, s.sliding.count { it })
        // Full layers: 8 × 1 head × 1,024 values × 2 bytes.
        assertEquals(16_384, ContextPlan.kvBytesPerToken(s, KvType.F16))
        // Sliding layers: 40 × 8 heads × 512 values × 1,024 tokens × 2 bytes = 320 MiB, whatever the context.
        assertEquals(335_544_320, ContextPlan.slidingBytes(s, KvType.F16))
    }

    @Test
    fun truncatedHeaderKeepsWhatWasRead() {
        val full = qwen35()
        // Cut inside the tokenizer list: the model keys before it are still there.
        val s = ContextPlan.shape(full.copyOf(full.size - 20_000))
        assertNotNull(s)
        assertEquals(32, s.layers)
    }

    @Test
    fun rejectsWhatIsNotGguf() {
        assertNull(GgufMeta.read(ByteArray(100)))
        assertNull(ContextPlan.shape("not a model at all, just text padding.....".encodeToByteArray()))
        // A string length larger than the file is refused, not allocated.
        val bad = GgufBuilder().string("general.architecture", "x").build()
        bad[24] = 0x7F
        val meta = GgufMeta.read(bad)
        assertTrue(meta == null || meta.isEmpty())
    }

    @Test
    fun wordsAndTokens() {
        assertEquals(30_720, ContextPlan.words(61_440))
        assertEquals(4, ContextPlan.estimateTokens("merhaba dü"))
    }
}
