package io.github.ahmetdurmus1218.jarvis.voiceclone

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.text.Normalizer
import java.util.Locale

/**
 * Chatterbox's text side (D109): the same cleaning the model was trained with (punctuation, lower case,
 * NFKD, a language tag) and its tokenizer.json read here, not through Python: added tokens first, " " as
 * [SPACE], split on words and punctuation, then byte-pair merges. Golden ids from the reference tokenizer
 * are in the tests.
 */
class ChatterboxText(tokenizerJson: String) {
    private val vocab: Map<String, Int>
    private val ranks: Map<Pair<String, String>, Int>
    private val rawAdded: List<Pair<String, Int>>
    private val normalizedAdded: List<Pair<String, Int>>
    private val unk: Int

    init {
        val root = Json.parseToJsonElement(tokenizerJson).jsonObject
        val model = root.getValue("model").jsonObject
        vocab = model.getValue("vocab").jsonObject.mapValues { it.value.jsonPrimitive.int }
        ranks = model.getValue("merges").jsonArray.withIndex().associate { (i, m) ->
            val pair = when (m) {
                is JsonArray -> m[0].jsonPrimitive.content to m[1].jsonPrimitive.content
                else -> m.jsonPrimitive.content.split(' ', limit = 2).let { it[0] to it[1] }
            }
            pair to i
        }
        val added = root.getValue("added_tokens").jsonArray.map { it.jsonObject }
        // Longest first, so "[START]" never loses to a shorter token that begins the same way.
        fun pick(normalized: Boolean) = added.filter { it.flag("normalized") == normalized }
            .map { it.getValue("content").jsonPrimitive.content to it.getValue("id").jsonPrimitive.int }
            .sortedByDescending { it.first.length }
        rawAdded = pick(false)
        normalizedAdded = pick(true)
        unk = vocab[model["unk_token"]?.jsonPrimitive?.content ?: "[UNK]"] ?: 1
    }

    private fun JsonObject.flag(name: String) = this[name]?.jsonPrimitive?.boolean ?: false

    /** Model input ids for [text] in [language] ("tr"): <EXAGGERATION> <s> … </s> <START_SPEECH> <START_SPEECH>. */
    fun ids(text: String, language: String = "tr"): LongArray {
        val body = encode("[${language.lowercase(Locale.ROOT)}]" + prepare(text))
        return (listOf(EXAGGERATION, START_TEXT) + body + listOf(STOP_TEXT, START_SPEECH, START_SPEECH))
            .map { it.toLong() }.toLongArray()
    }

    /** The tokenizer alone (what the reference tokenizer gives for an already prepared string, no template). */
    fun encode(text: String): List<Int> {
        val out = ArrayList<Int>()
        for ((piece, id) in split(text, rawAdded)) {
            if (id != null) { out += id; continue }
            val normalized = piece.replace(" ", SPACE)
            for ((part, id2) in split(normalized, normalizedAdded)) {
                if (id2 != null) { out += id2; continue }
                WORDS.findAll(part).forEach { out += bpe(it.value) }
            }
        }
        return out
    }

    private fun split(text: String, tokens: List<Pair<String, Int>>): List<Pair<String, Int?>> {
        if (tokens.isEmpty()) return listOf(text to null)
        val out = ArrayList<Pair<String, Int?>>()
        var start = 0
        var i = 0
        while (i < text.length) {
            val hit = tokens.firstOrNull { text.startsWith(it.first, i) }
            if (hit == null) { i++; continue }
            if (i > start) out += text.substring(start, i) to null
            out += hit.first to hit.second
            i += hit.first.length
            start = i
        }
        if (start < text.length) out += text.substring(start) to null
        return out
    }

    private fun bpe(word: String): List<Int> {
        var parts = ArrayList<String>()
        var i = 0
        while (i < word.length) {
            val n = Character.charCount(word.codePointAt(i))
            parts += word.substring(i, i + n)
            i += n
        }
        while (parts.size > 1) {
            var best = -1
            var bestRank = Int.MAX_VALUE
            for (k in 0 until parts.size - 1) {
                val r = ranks[parts[k] to parts[k + 1]] ?: continue
                if (r < bestRank) { bestRank = r; best = k }
            }
            if (best < 0) break
            val a = parts[best]
            val b = parts[best + 1]
            val merged = ArrayList<String>(parts.size)
            var k = 0
            while (k < parts.size) {
                if (k < parts.size - 1 && parts[k] == a && parts[k + 1] == b) { merged += a + b; k += 2 } else { merged += parts[k]; k++ }
            }
            parts = merged
        }
        return parts.map { vocab[it] ?: unk }
    }

    companion object {
        const val START_TEXT = 255
        const val STOP_TEXT = 0
        const val START_SPEECH = 6561
        const val STOP_SPEECH = 6562
        const val EXAGGERATION = 6563
        private const val SPACE = "[SPACE]"

        /**
         * The pre-tokenizer: runs of word characters, or runs of other non-space characters (Unicode \w as the
         * tokenizers library has it). Spelled with classes: Android's regex engine has no (?U) flag.
         */
        private val WORDS = Regex("[\\p{L}\\p{M}\\p{Nd}\\p{Nl}\\p{Pc}]+|[^\\p{L}\\p{M}\\p{Nd}\\p{Nl}\\p{Pc}\\s\\p{Z}]+")

        /**
         * The model's training cleanup: one space between words, plain punctuation, a full stop at the end,
         * then lower case (as the trainer did: "I" → "i") and NFKD (ç → c + cedilla, as in its vocabulary).
         */
        fun prepare(text: String): String {
            var t = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
            if (t.isEmpty()) return ""
            for ((a, b) in PUNCTUATION) t = t.replace(a, b)
            t = t.trimEnd(' ')
            if (t.isNotEmpty() && t.last() !in ".!?-,") t += "."
            return Normalizer.normalize(t.lowercase(Locale.ROOT), Normalizer.Form.NFKD)
        }

        private val PUNCTUATION = listOf(
            "..." to ", ", "…" to ", ", ":" to ",", " - " to ", ", ";" to ", ", "—" to "-", "–" to "-",
            " ," to ",", "“" to "\"", "”" to "\"", "‘" to "'", "’" to "'",
        )
    }
}
