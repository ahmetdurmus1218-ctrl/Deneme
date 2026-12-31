package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.ChipLines
import io.github.ahmetdurmus1218.jarvis.core.llm.GenerationConfig
import io.github.ahmetdurmus1218.jarvis.core.llm.Qwen4Reply
import io.github.ahmetdurmus1218.jarvis.core.llm.Qwen4Talk
import io.github.ahmetdurmus1218.jarvis.core.llm.Qwen4Words
import io.github.ahmetdurmus1218.jarvis.core.llm.Role
import io.github.ahmetdurmus1218.jarvis.core.models.BundleFolder
import io.github.ahmetdurmus1218.jarvis.core.models.FileBundle
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.models.PieceSet
import io.github.ahmetdurmus1218.jarvis.core.models.listSha256
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Qwen4's words and chat format (D169), against numbers from the model's own tokenizer and template (tools/chip-list.py). */
class Qwen4WordsTest {
    private fun resource(name: String) = javaClass.getResourceAsStream("/qwen4/$name")!!.readBytes()

    /** The committed list has only the words these texts can touch; the others are filled with bytes no text can have. */
    private val words: Qwen4Words by lazy {
        val known = resource("words.txt").decodeToString().lines().filter { it.isNotEmpty() }.associate { l -> l.substringAfter(' ').toInt() to l.substringBefore(' ') }
        val text = StringBuilder()
        for (rank in 0 until Qwen4Words.END_OF_TEXT) {
            val word = known[rank] ?: Base64.getEncoder().encodeToString(byteArrayOf(-1, -2, (rank shr 16).toByte(), (rank shr 8).toByte(), rank.toByte()))
            text.append(word).append(' ').append(rank).append('\n')
        }
        Qwen4Words.parse(text.toString().encodeToByteArray())
    }

    private fun ids(a: JsonArray) = a.map { it.jsonPrimitive.int }

    private fun compare(words: Qwen4Words, cases: JsonArray) {
        for (c in cases) {
            val text = c.jsonArray[0].jsonPrimitive.content
            val got = words.encode(text)
            assertEquals(ids(c.jsonArray[1].jsonArray), got.toList(), "\"$text\"")
            assertEquals(text, words.decode(got))
        }
    }

    @Test
    fun wordsAreTheModelsOwn() =
        compare(words, Json.parseToJsonElement(resource("cases.json").decodeToString()).jsonObject.getValue("texts").jsonArray)

    /** Only where the whole word list is (the chip-list workflow): thousands of lines more. */
    @Test
    fun manyMoreWordsWithTheWholeList() {
        val dir = System.getenv("QWEN4_DIR")?.let(::File) ?: return
        val whole = Qwen4Words.parse(File(dir, "tiktoken.model").readBytes())
        assertEquals(Qwen4Words.END_OF_TEXT, whole.size)
        val cases = Json.parseToJsonElement(File(dir, "many.json").readText()).jsonArray
        assertTrue(cases.size > 5000)
        compare(whole, cases)
    }

    @Test
    fun chatsAreTheModelsOwn() {
        val chats = Json.parseToJsonElement(resource("cases.json").decodeToString()).jsonObject.getValue("chats").jsonArray
        assertTrue(chats.size >= 4)
        for (c in chats) {
            val o = c.jsonObject
            val messages = o.getValue("messages").jsonArray.map { m ->
                ChatMessage(Role.valueOf(m.jsonObject.getValue("role").jsonPrimitive.content.uppercase()), m.jsonObject.getValue("content").jsonPrimitive.content)
            }
            val effort = o.getValue("effort").jsonPrimitive.content
            val system = messages.firstOrNull { it.role == Role.SYSTEM }?.content
            val start = Qwen4Talk.start(words, system, messages.drop(if (system == null) 0 else 1).dropLast(1), effort)
            val all = start.ids + Qwen4Talk.ask(words, messages.last().content, effort != "off")
            assertEquals(ids(o.getValue("ids").jsonArray), all.toList(), o.getValue("text").jsonPrimitive.content)
        }
    }

    @Test
    fun lettersComeOutWhole() {
        val d = words.Decoder()
        val parts = words.encode("👨‍👩‍👧‍👦 İğ 🇹🇷").map { d.add(it) }
        assertEquals("👨‍👩‍👧‍👦 İğ 🇹🇷", parts.joinToString("") + d.end())
        assertTrue(parts.none { '\uFFFD' in it })
    }

    @Test
    fun thoughtsStayInside() {
        val r = Qwen4Reply(words, thinking = true)
        assertEquals("", r.add(words.encode("bugün")))
        assertTrue(r.thinks)
        val answer = r.add(intArrayOf(Qwen4Words.THINK_END) + words.encode("\n\nMerhaba") + Qwen4Words.IM_END)
        assertEquals("Merhaba", answer)
        assertFalse(r.thinks)
        assertEquals("", r.end())
        // Its limit is reached: the answer begins without more thoughts.
        val cut = Qwen4Reply(words, thinking = true)
        cut.add(words.encode("bugün"))
        cut.endThinking()
        assertEquals("nasıl", cut.add(words.encode("nasıl")))
        assertEquals(Qwen4Words.THINK_END, cut.ids.toArray()[words.encode("bugün").size])
    }

    @Test
    fun aBrokenWordListIsRefused() {
        assertFailsWith<IllegalArgumentException> { Qwen4Words.parse("<html>".encodeToByteArray()) }
        assertFailsWith<IllegalArgumentException> { Qwen4Words.parse("IQ== 0\nIg== 5\n".encodeToByteArray()) }
        assertFailsWith<IllegalArgumentException> { Qwen4Words.parse(ByteArray(0)) }
    }

    @Test
    fun theEnginesLines() {
        assertEquals(ChipLines.Line.Load(3, 15), ChipLines.parse("LOAD 3 15"))
        assertEquals(ChipLines.Line.Read(64, 512), ChipLines.parse("READ 64 512"))
        assertEquals(listOf(5, 6), (ChipLines.parse("WORDS 5 6") as ChipLines.Line.Words).ids.toList())
        assertEquals(ChipLines.Line.Done("stop"), ChipLines.parse("DONE stop {\"a\":1}"))
        assertEquals(ChipLines.Line.Fail("no chip library"), ChipLines.parse("FAIL no chip library"))
        assertEquals(ChipLines.Line.Other, ChipLines.parse("LOAD x"))
        val turkish = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("tr-TR"))
            assertEquals("t=0.70 p=0.8 k=20", ChipLines.taste(GenerationConfig(temperature = 0.9f)))
        } finally {
            java.util.Locale.setDefault(turkish)
        }
        assertEquals("GEN t=0.70 p=0.8 k=20 9 2 1 2 3", ChipLines.ask(9, 2, "t=0.70 p=0.8 k=20", intArrayOf(1, 2, 3)))
    }

    // ---- The list of its files ----

    @Test
    fun theModelsFileList() {
        val item = ModelRegistry.bundled.byId("llm-qwen4-35b-chip")!!
        val b = FileBundle.parse(File("../bundles/qwen4-35b-chip.txt").readText())
        assertEquals(642, b.files.size)
        assertEquals(item.size, b.bytes)
        assertEquals(item.sha256, b.listSha256())
        assertEquals(b.pieces.map { it.sha256 }, FileBundle.of(item)!!.pieces.map { it.sha256 })
    }

    @Test
    fun aListWithAForbiddenFileOrAddressIsRefused() {
        val sha = "a".repeat(64)
        val base = "B https://huggingface.co/a/b/resolve/c"
        assertEquals(1, FileBundle.parse("$base\nF x.net 10\n0 10 $sha\n").files.size)
        for (bad in listOf(
            "B https://evil.example/x\nF x.net 10\n0 10 $sha", "B http://huggingface.co/x\nF x.net 10\n0 10 $sha",
            "$base\nF ../x.net 10\n0 10 $sha", "$base\nF a/x.net 10\n0 10 $sha", "$base\nF x.so 10\n0 10 $sha", "$base\nF .x 10\n0 10 $sha",
            "$base\nF x.net 10\n0 11 $sha", "$base\nF x.net 10\n5 5 $sha\n4 1 $sha", "$base\nF x.net 10\n-1 5 $sha", "$base\nF x.net 10\n0 10 abc",
            "$base\nF x.net 10\n0 10 $sha\nF X.NET 10\n0 10 $sha", "F x.net 10\n0 10 $sha", "0 10 $sha", "", "$base\nF x.net 10\n9223372036854775807 10 $sha",
        )) assertFailsWith<IllegalArgumentException>(bad) { FileBundle.parse(bad) }
    }

    @Test
    fun theRecordOfPieces() {
        val s = PieceSet(11)
        s[0] = true; s[10] = true; s[3] = true; s[3] = false
        val t = PieceSet.decode(s.encode(), 11)!!
        assertEquals(listOf(0, 10), (0 until 11).filter { t[it] })
        assertFalse(t.full)
        assertNull(PieceSet.decode(s.encode(), 12))
        assertNull(PieceSet.decode("11|zz11", 11))
        assertNull(PieceSet.decode(null, 11))
    }

    @Test
    fun aDamagedPieceIsFound() {
        val dir = kotlin.io.path.createTempDirectory("bundle").toFile()
        try {
            val data = ByteArray(5000) { it.toByte() }
            fun sha(a: Int, z: Int) = java.security.MessageDigest.getInstance("SHA-256").digest(data.copyOfRange(a, z)).joinToString("") { "%02x".format(it) }
            val b = FileBundle.parse("B https://huggingface.co/a/b/resolve/c\nF x.net 5000\n0 2000 ${sha(0, 2000)}\n3000 2000 ${sha(3000, 5000)}\n")
            val f = BundleFolder(b, dir)
            assertFalse(f.looksWhole())
            assertEquals(setOf(0, 1), f.damaged())
            f.prepare(0).writeBytes(data)
            assertTrue(f.looksWhole())
            assertEquals(emptySet(), f.damaged())
            data[3500] = 0
            File(dir, "x.net").writeBytes(data)
            assertEquals(setOf(1), f.damaged())
            assertNull(f.damaged(keepGoing = { false }))
        } finally {
            dir.deleteRecursively()
        }
    }
}
