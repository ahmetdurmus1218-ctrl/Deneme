package io.github.ahmetdurmus1218.jarvis.core.studio.picture

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive

/**
 * CLIP's byte-level BPE tokenizer (D69), the one Stable Diffusion's text encoder reads: lower case,
 * split into words, each word's UTF-8 bytes mapped to printable characters and merged by rank, the
 * last piece ending in "</w>". Built from the model's own vocab.json and merges.txt.
 */
class ClipTokenizer(vocabJson: String, mergesTxt: String, private val padId: Int = 0) {
    private val vocab: Map<String, Int> =
        (Json.parseToJsonElement(vocabJson) as JsonObject).mapValues { it.value.jsonPrimitive.int }
    private val ranks: Map<Pair<String, String>, Int> = buildMap {
        var rank = 0
        for (line in mergesTxt.lineSequence()) {
            if (line.isBlank() || line.startsWith("#version")) continue
            val sp = line.indexOf(' ')
            if (sp <= 0) continue
            put(line.substring(0, sp) to line.substring(sp + 1).trim(), rank++)
        }
    }
    private val cache = HashMap<String, List<String>>()

    private val padIsBang = vocab["!"] == padId

    val startId: Int = vocab.getValue(START)
    val endId: Int = vocab.getValue(END)

    /** [prompt] → exactly [length] ids: start, the words (cut to fit), end, then padding. */
    fun encode(prompt: String, length: Int = 77): IntArray {
        val ids = ArrayList<Int>()
        for (word in words(prompt)) {
            if (word == START || word == END) { ids += vocab.getValue(word); continue }
            // SD 2.x's tokenizer has "!" as its padding token, an added token cut out before BPE
            // (what the reference tokenizer does, so what the model was used with).
            if (word == "!" && padIsBang) { ids += padId; continue }
            val mapped = word.encodeToByteArray().joinToString("") { BYTE_CHARS[it.toInt() and 0xFF].toString() }
            for (piece in bpe(mapped)) vocab[piece]?.let { ids += it }
        }
        val out = IntArray(length) { padId }
        out[0] = startId
        val n = minOf(ids.size, length - 2)
        for (i in 0 until n) out[i + 1] = ids[i]
        out[n + 1] = endId
        return out
    }

    /** CLIP's own word split, on cleaned lower-case text. */
    internal fun words(prompt: String): List<String> {
        val clean = prompt.replace(Regex("\\s+"), " ").trim().lowercase()
        return SPLIT.findAll(clean).map { it.value }.toList()
    }

    private fun bpe(token: String): List<String> {
        cache[token]?.let { return it }
        if (token.isEmpty()) return emptyList()
        var word: List<String> = token.dropLast(1).map { it.toString() } + (token.last() + "</w>")
        while (word.size > 1) {
            var best: Pair<String, String>? = null
            var bestRank = Int.MAX_VALUE
            for (i in 0 until word.size - 1) {
                val r = ranks[word[i] to word[i + 1]] ?: continue
                if (r < bestRank) { bestRank = r; best = word[i] to word[i + 1] }
            }
            val (a, b) = best ?: break
            val merged = ArrayList<String>(word.size)
            var i = 0
            while (i < word.size) {
                if (i < word.size - 1 && word[i] == a && word[i + 1] == b) { merged += a + b; i += 2 } else { merged += word[i]; i++ }
            }
            word = merged
        }
        if (cache.size < 10_000) cache[token] = word
        return word
    }

    companion object {
        const val START = "<|startoftext|>"
        const val END = "<|endoftext|>"

        private val SPLIT = Regex("<\\|startoftext\\|>|<\\|endoftext\\|>|!|'s|'t|'re|'ve|'m|'ll|'d|[\\p{L}]+|[\\p{N}]|[^\\s\\p{L}\\p{N}!]+")

        /** GPT-2's byte → printable character table. */
        private val BYTE_CHARS: CharArray = run {
            val bs = ArrayList<Int>()
            bs += '!'.code..'~'.code
            bs += '¡'.code..'¬'.code
            bs += '®'.code..'ÿ'.code
            val cs = ArrayList(bs)
            var n = 0
            for (b in 0..255) if (b !in bs) { bs += b; cs += 256 + n; n++ }
            val table = CharArray(256)
            for (i in bs.indices) table[bs[i]] = cs[i].toChar()
            table
        }
    }
}
