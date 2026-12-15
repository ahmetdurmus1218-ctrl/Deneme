package io.github.ahmetdurmus1218.jarvis.core.knowledge

import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Text to a meaning vector (EmbeddingGemma 2, D124): texts about the same thing get close vectors even with no word
 * in common ("evin aylık ödemesi" ~ "kira bedeli"). The platform installs one; [model] is null while its files are
 * not installed, and then search is word search alone, as before.
 */
interface TextEmbedder {
    /** Which model makes the vectors; vectors made by another model are thrown away. Null: not available now. */
    val model: String?

    /** A unit-length vector of [MeaningVectors.DIMS] numbers, or null when the model is missing or failed. */
    fun embed(text: String, query: Boolean): FloatArray?

    companion object {
        @kotlin.concurrent.Volatile
        var installed: TextEmbedder? = null

        /** EmbeddingGemma's prompts: a question and a passage are written differently. */
        fun queryPrompt(text: String) = "task: search result | query: $text"
        fun documentPrompt(title: String?, text: String) = "title: ${title?.takeIf { it.isNotBlank() } ?: "none"} | text: $text"
    }
}

/**
 * Vectors kept small: the first [DIMS] numbers (EmbeddingGemma is trained so that a prefix still works),
 * made unit length again, stored as one byte each with one scale per vector.
 */
@OptIn(ExperimentalEncodingApi::class)
object MeaningVectors {
    const val DIMS = 256

    fun shorten(full: FloatArray): FloatArray? {
        if (full.size < DIMS) return null
        val v = full.copyOf(DIMS)
        val n = sqrt(v.sumOf { (it * it).toDouble() }).toFloat()
        if (n == 0f || n.isNaN()) return null
        for (i in v.indices) v[i] /= n
        return v
    }

    fun encode(v: FloatArray): String {
        val max = v.maxOf { abs(it) }.coerceAtLeast(1e-9f)
        val bytes = ByteArray(DIMS + 4)
        val bits = max.toRawBits()
        for (k in 0 until 4) bytes[k] = (bits ushr (8 * k)).toByte()
        for (i in 0 until DIMS) bytes[4 + i] = (v[i] / max * 127f).roundToInt().coerceIn(-127, 127).toByte()
        return Base64.encode(bytes)
    }

    fun decode(s: String): FloatArray? = runCatching {
        val b = Base64.decode(s)
        if (b.size != DIMS + 4) return null
        var bits = 0
        for (k in 0 until 4) bits = bits or ((b[k].toInt() and 0xff) shl (8 * k))
        val scale = Float.fromBits(bits) / 127f
        FloatArray(DIMS) { b[4 + it] * scale }
    }.getOrNull()

    fun cosine(a: FloatArray, b: FloatArray): Double {
        var dot = 0.0
        var na = 0.0
        var nb = 0.0
        for (i in 0 until minOf(a.size, b.size)) {
            dot += a[i] * b[i]
            na += a[i] * a[i]
            nb += b[i] * b[i]
        }
        return if (na == 0.0 || nb == 0.0) 0.0 else dot / sqrt(na * nb)
    }
}

/** EmbeddingGemma 2 (Google, Apache-2.0; D124): the files and settings both platforms use. */
object EmbeddingGemma {
    const val MODEL = "embed-gemma2"
    const val WEIGHTS = "embed-gemma2-data"
    const val TOKENIZER = "embed-gemma2-tokenizer"
    const val GROUP = "embed-gemma2"

    /** Names the stored vectors; a new model or a new vector size gets a new name. */
    const val VECTORS = "embeddinggemma-2-q4/${MeaningVectors.DIMS}"

    /** The weights file as the graph names it, and as Rick saves it (same length, see OnnxWeights). */
    const val ORIGINAL_WEIGHTS = "model_q4.onnx_data"
    const val STORED_WEIGHTS = "eg2-q4-w.onnx_data"

    /** A piece is about 700 characters (about 250 tokens); longer text is cut here. */
    const val MAX_TOKENS = 512
}
