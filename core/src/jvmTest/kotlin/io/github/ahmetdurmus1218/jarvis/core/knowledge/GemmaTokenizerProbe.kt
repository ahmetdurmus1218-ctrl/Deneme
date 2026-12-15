package io.github.ahmetdurmus1218.jarvis.core.knowledge

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * Hand-run (D124): the Kotlin Gemma tokenizer against Hugging Face's `tokenizers` on the same texts.
 * JARVIS_EG2_DIR holds model/tokenizer.json and ref/tokens.json ([{text, ids}]).
 */
class GemmaTokenizerProbe {
    @Test
    fun sameIdsAsTheReference() {
        val dir = System.getenv("JARVIS_EG2_DIR")?.let(::File) ?: return
        val t0 = System.nanoTime()
        val tok = GemmaTokenizer.fromJson(File(dir, "model/tokenizer.json").readBytes())
        println("load ms ${(System.nanoTime() - t0) / 1e6}")
        val cases = Json.parseToJsonElement(File(dir, "ref/tokens.json").readText()).jsonArray
        var bad = 0
        for (c in cases) {
            val text = c.jsonObject["text"]!!.jsonPrimitive.content
            val want = c.jsonObject["ids"]!!.jsonArray.map { it.jsonPrimitive.int }
            val got = tok.encode(text).toList()
            if (text.startsWith("<bos>")) {
                // The reference reads it as a control token; here it stays text.
                assertFalse(got.drop(1).dropLast(1).contains(tok.bos))
                continue
            }
            if (got != want) { bad++; println("DIFF ${text.take(40)}\n want $want\n got  $got") }
        }
        val long = cases.joinToString(" ") { it.jsonObject["text"]!!.jsonPrimitive.content }.repeat(20)
        val t1 = System.nanoTime()
        val n = tok.encode(long).size
        println("long ${long.length} chars -> $n tokens in ${(System.nanoTime() - t1) / 1e6} ms")
        assertEquals(0, bad)
    }
}
