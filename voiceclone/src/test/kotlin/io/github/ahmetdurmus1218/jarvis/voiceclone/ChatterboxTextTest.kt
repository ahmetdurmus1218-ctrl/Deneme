package io.github.ahmetdurmus1218.jarvis.voiceclone

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ChatterboxTextTest {
    private fun resource(name: String) = javaClass.classLoader.getResource(name)!!.readText()

    /** Golden ids from the reference tokenizer (HF tokenizers 0.22.1) on the model's own tokenizer.json. */
    @Test
    fun matchesReferenceTokenizer() {
        val text = ChatterboxText(resource("chatterbox-tokenizer.json"))
        val cases = Json.parseToJsonElement(resource("chatterbox-golden.json")).jsonArray
        assertTrue(cases.size >= 5)
        for (c in cases) {
            val o = c.jsonObject
            val said = o.getValue("text").jsonPrimitive.content
            assertEquals(o.getValue("prepared").jsonPrimitive.content, ChatterboxText.prepare(said), said)
            val want = o.getValue("ids").jsonArray.map { it.jsonPrimitive.long }
            assertEquals(want, text.ids(said).toList(), said)
        }
    }

    @Test
    fun cleanupLikeTraining() {
        assertEquals("merhaba.", ChatterboxText.prepare("  Merhaba  "))
        assertEquals("a,  b,  c!", ChatterboxText.prepare("a... b; c!")) // as the trainer did it
        assertEquals("", ChatterboxText.prepare("   "))
    }
}
