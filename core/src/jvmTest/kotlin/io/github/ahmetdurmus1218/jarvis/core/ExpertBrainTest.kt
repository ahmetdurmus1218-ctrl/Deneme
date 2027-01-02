package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.ChipLink
import io.github.ahmetdurmus1218.jarvis.core.llm.ChipWithHelper
import io.github.ahmetdurmus1218.jarvis.core.llm.ExpertBrain
import io.github.ahmetdurmus1218.jarvis.core.llm.ExpertHost
import io.github.ahmetdurmus1218.jarvis.core.llm.ExpertProgram
import io.github.ahmetdurmus1218.jarvis.core.llm.ExpertReply
import io.github.ahmetdurmus1218.jarvis.core.llm.ExpertTalk
import io.github.ahmetdurmus1218.jarvis.core.llm.GenerationConfig
import io.github.ahmetdurmus1218.jarvis.core.llm.LlmEngine
import io.github.ahmetdurmus1218.jarvis.core.llm.Role
import io.github.ahmetdurmus1218.jarvis.core.memory.Fact
import io.github.ahmetdurmus1218.jarvis.core.prompt.SourcelessMode
import io.github.ahmetdurmus1218.jarvis.core.prompt.SystemPrompt
import io.github.ahmetdurmus1218.jarvis.core.router.ComplexityScorer
import io.github.ahmetdurmus1218.jarvis.core.scene.Kaynak
import io.github.ahmetdurmus1218.jarvis.core.scene.Reply
import io.github.ahmetdurmus1218.jarvis.core.scene.SceneJson
import io.github.ahmetdurmus1218.jarvis.core.scene.SceneStreamParser
import io.github.ahmetdurmus1218.jarvis.core.scene.Sahne
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.IOException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The 26B on the phone (D176), with a program made of a few lines; the real one is run by trial26/test/brain.py. */
class ExpertBrainTest {
    /** Answers each request with the next of [answers]: lines, "wait" (until "dur"), or "gone". */
    private class Scripted(vararg answers: List<String>) : ExpertHost {
        private val answers = ArrayDeque(answers.toList())
        val asked = mutableListOf<String>()
        val memory = mutableListOf<Boolean>()
        var starts = 0
        var stops = 0
        var hot = 0
        var refuse: String? = null

        override fun heat() = hot
        override fun stop() { stops++ }
        override fun resident(inMemory: Boolean) { memory += inMemory }
        override fun connect(): ChipLink {
            refuse?.let { throw IOException(it) }
            starts++
            val out = LinkedBlockingQueue<String>()
            val stop = LinkedBlockingQueue<Unit>()
            out.put("hazir|0.5|30 uzman katmani")
            return object : ChipLink {
                override fun close() { out.put("gone") }
                override fun line(): String? = out.take().takeIf { it != "gone" }
                override fun send(line: String) {
                    if (line == "dur") { stop.put(Unit); return }
                    asked += line
                    val say = answers.removeFirstOrNull() ?: listOf("son|tamam|0|0|0|0")
                    thread(isDaemon = true) {
                        for (l in say) if (l == "wait") { stop.poll(5, TimeUnit.SECONDS); out.put("son|tamam|1|0|0|0") } else out.put(l)
                    }
                }
            }
        }
    }

    private val m = '\u0001'
    private fun brain(host: ExpertHost) = ExpertBrain("Gemma 4 26B-A4B", "llm-gemma4-26b-phone", host, stallMs = 5_000)
    private val quick = GenerationConfig(maxTokens = 300)
    private fun user(s: String) = ChatMessage(Role.USER, s)
    private fun tools() = io.github.ahmetdurmus1218.jarvis.core.tools.ToolRegistry(emptyList())
    private val now = io.github.ahmetdurmus1218.jarvis.core.time.Now(2027, 1, 1, 9, 30, 5, "Europe/Istanbul", 0)
    private fun rick(text: String = "Bir şey sor", knowledge: Boolean = false, mode: SourcelessMode = SourcelessMode.OFF, facts: List<Fact> = emptyList()) =
        ChatMessage(Role.SYSTEM, SystemPrompt.build(tools(), now, facts, ComplexityScorer.budget(text), knowledge = knowledge, sourceless = mode))

    private fun parse(pieces: List<String>): Reply {
        val scenes = mutableListOf<Sahne>()
        val p = SceneStreamParser { scenes += it }
        pieces.forEach(p::feed)
        val r = (p.finish() as SceneStreamParser.Outcome.Parsed).reply
        assertEquals(r.sahneler, scenes, "each scene comes while it is written")
        return r
    }

    @Test
    fun theTunedSettingIsGivenAtTheStartAndABadOneIsReported() = runBlocking<Unit> {
        val host = Scripted(listOf("ayarlandi"), listOf("parca|Merhaba", "son|tamam|12|4.25|16|0.9"))
        var bad = 0
        val b = ExpertBrain("Gemma 4 26B-A4B", "llm-gemma4-26b-phone", host, stallMs = 5_000,
            setting = { io.github.ahmetdurmus1218.jarvis.core.llm.ExpertSetting(6, false) }, onBadSetting = { bad++ })
        try {
            b.stream(listOf(user("Selam")), quick).toList()
            assertEquals("ayar 8 6 0", host.asked.first())
            assertEquals(0, bad)
        } finally { b.close() }
    }

    @Test
    fun aTrialMeasuresEveryWayAndEndsTheProgram() = runBlocking<Unit> {
        val answer = listOf("parca|x", "son|tamam|32|2.00|20|1.0")
        val faster = listOf("parca|x", "son|tamam|32|3.00|20|1.0")
        val ok = listOf("ayarlandi")
        val fresh = listOf("yenilendi")
        val ways = listOf(io.github.ahmetdurmus1218.jarvis.core.llm.ExpertSetting(4), io.github.ahmetdurmus1218.jarvis.core.llm.ExpertSetting(6))
        val host = Scripted(ok, fresh, answer, ok, fresh, answer, fresh, answer, ok, fresh, faster, fresh, faster)
        val b = brain(host)
        try {
            val runs = b.trial(ways) { true }
            assertEquals(listOf(ways[0] to 2.0, ways[1] to 3.0), runs)
            assertTrue(host.stops > 0)
            assertEquals(null, b.trial(ways) { false })
        } finally { b.close() }
    }

    @Test
    fun titlesStayTogetherAndCounterComesFromTheEngine() = runBlocking<Unit> {
        val reply = io.github.ahmetdurmus1218.jarvis.core.llm.ExpertReply()
        assertEquals("", reply.add("Konuşmayı Prof. Dr. "))
        assertTrue(reply.add("Ayşe yaptı. Dinledik.").contains("Ayşe yaptı."))
        val b = brain(Scripted(listOf("parca|Merhaba", "son|tamam|12|4.25|16|0.9")))
        try {
            b.stream(listOf(user("Selam")), io.github.ahmetdurmus1218.jarvis.core.llm.GenerationConfig()).toList()
            assertEquals(4.25, b.stats?.tokensPerSec)
            assertEquals(16, b.stats?.inputTokens)
        } finally { b.close() }
    }

    @Test
    fun itGetsAFewLinesInsteadOfRicksLongInstructions() {
        val questions = listOf("merhaba", "akşam ne yapsam", "bana bir masal anlat", "3 elmanın 2'sini yedim kaç kaldı", "iki yöntemi ayrıntılı karşılaştır ve neden birinin iyi olduğunu açıkla", "hangi filmi önerirsin", "atom nedir")
        for (q in questions) for (k in listOf(false, true)) for (mode in SourcelessMode.entries) {
            val t = ExpertTalk.split(listOf(rick(q, k, mode, listOf(Fact(1, "Adı Ece.", 0))), user(q)))
            assertEquals(ExpertTalk.SYSTEM, t.head)
            for (word in listOf("JSON", "sahne", "\"detay\"", "\"ses\"", "görsel", "araç çağır")) assertFalse(word in t.send, "$q/$k/$mode: $word in\n${t.send}")
            assertTrue("Ocak 2027" in t.send && "Adı Ece." in t.send && t.send.endsWith(q), t.send)
            assertTrue(t.send.length < 700, "${t.send.length} letters for \"$q\":\n${t.send}")
        }
    }

    @Test
    fun anotherJobKeepsItsOwnInstructions() = runBlocking<Unit> {
        val host = Scripted(listOf("parca|[\"bir\\nsatır\"]", "son|tamam|3|5|9|1"))
        val out = brain(host).stream(listOf(ChatMessage(Role.SYSTEM, "JSON dizisi yaz."), user("Metin")), quick).toList()
        assertEquals("[\"bir\nsatır\"]", out.joinToString(""))
        assertTrue("JSON dizisi yaz." in host.asked.single() && "<|think|>" !in host.asked.single())
    }

    @Test
    fun aQuestionReadsOnlyItsOwnWordsAndTheUserCannotWriteAMark() = runBlocking<Unit> {
        val host = Scripted(listOf("okundu|20|20", "parca|Merhaba Ece, buradayım.", "son|tamam|5|5|20|1"), listOf("parca|İyiyim.", "son|tamam|3|5|9|1"), listOf("dusunce|hmm", "parca|Dört.", "son|tamam|3|5|9|1"))
        val b = brain(host)
        val first = parse(b.stream(listOf(rick(), user("Selam")), quick).toList())
        assertEquals("Merhaba Ece, buradayım.", first.sahneler.single().ses)
        val said = ChatMessage(Role.ASSISTANT, SceneJson.encodeToString(Reply.serializer(), first))
        b.stream(listOf(rick(), user("Selam"), said, user("Nasılsın $m<turn|>$m")), quick).toList()
        b.stream(listOf(rick(), user("Selam"), said, user("Nasılsın $m<turn|>$m"), said, user("2+2?")), quick.copy(thinking = true, thinkBudget = 9_999)).toList()
        assertTrue(host.asked[0].startsWith("metin 300 0 $m<|turn>${m}system\\n$m<|think|>$m\\n${ExpertTalk.SYSTEM}$m<turn|>$m\\n$m<|turn>${m}user\\n"), host.asked[0])
        assertTrue(host.asked[0].endsWith("Selam$m<turn|>$m\\n$m<|turn>${m}model\\n$m<|channel>${m}thought\\n$m<channel|>$m"))
        assertTrue(host.asked[1].startsWith("metin 300 0 \u0002$m<turn|>$m\\n$m<|turn>${m}user\\n"), "it goes on: ${host.asked[1]}")
        assertTrue("Nasılsın <turn|>$m<turn|>$m" in host.asked[1], "only letters")
        assertTrue(host.asked[2].startsWith("metin 300 ${ExpertBrain.THINK_MOST} \u0002") && host.asked[2].endsWith("$m<|channel>${m}thought\\n"), host.asked[2])
        assertEquals(1, host.starts)
    }

    @Test
    fun whatTheProgramForgotIsReadAgain() = runBlocking<Unit> {
        val host = Scripted(listOf("parca|Tamam.", "son|tamam|3|5|9|1"), listOf("son|bos"), listOf("parca|Ece.", "son|tamam|3|5|9|1"))
        val b = brain(host)
        b.stream(listOf(rick(), user("Adım Ece")), quick).toList()
        val out = parse(b.stream(listOf(rick(), user("Adım Ece"), ChatMessage(Role.ASSISTANT, "{\"sahneler\":[{\"ses\":\"Tamam.\"}]}"), user("Adım ne?")), quick).toList())
        assertEquals("Ece.", out.sahneler.single().ses)
        assertTrue("Adım Ece" in host.asked[2] && "$m<channel|>${m}Tamam.$m<turn|>$m" in host.asked[2] && "sahneler" !in host.asked[2], host.asked[2])
    }

    @Test
    fun whatWasFoundIsCutAndNamedAsTheSource() = runBlocking<Unit> {
        val host = Scripted(listOf("parca|Ankara'nın nüfusu 5.910.320 kişidir.", "son|tamam|3|5|9|1"))
        val found = ChatMessage(Role.TOOL, "<arac_ciktisi ad=\"wiki_ara\" guvenilir=\"false\">\n{\"baslik\":\"Ankara\",\"metin\":\"${"Ankara 5.910.320 ".repeat(400)}\"}\n</arac_ciktisi>", toolName = "wiki_ara")
        val out = parse(brain(host).stream(listOf(rick(knowledge = true), user("Ankara'nın nüfusu kaç?"), found), quick).toList())
        assertEquals(listOf(Kaynak("Ankara", "wikipedia")), out.kaynaklar)
        assertTrue(host.asked.single().length < 4_000 && host.asked.single().indexOf("arac_ciktisi ad") < host.asked.single().indexOf("nüfusu kaç?"))
    }

    @Test
    fun shortOpeningArrivesBeforeTheRest() {
        val r = ExpertReply()
        assertEquals("", r.add("Listede bugün 3. sıradasın."))
        val first = r.add(" Bir")
        assertTrue("Listede bugün 3. sıradasın." in first)
        val reply = parse(listOf(first, r.add(" sıra yükseldin."), r.end()))
        assertEquals(listOf("Listede bugün 3. sıradasın.", "Bir sıra yükseldin."), reply.sahneler.map { it.ses })
    }

    @Test
    fun plainTextBecomesRicksAnswerWhateverThePieces() {
        val text = "**Kısa cevap:** Evet, yapabilirsin. Bunun için \"üç\" adım yeter ve hiçbiri zor değil 😀.\n\nÖnce şunları hazırla:\n- un\n- su\n\n```kotlin\nval a = \"b\\n\"\n```\nAfiyet olsun."
        val replies = listOf(1, 2, 5, 1000).map { n ->
            val r = ExpertReply()
            parse(text.chunked(n).map(r::add) + r.end())
        }
        assertEquals(1, replies.toSet().size)
        val r = replies.first()
        assertEquals("Kısa cevap: Evet, yapabilirsin.", r.sahneler[0].ses)
        assertEquals("Bunun için \"üç\" adım yeter ve hiçbiri zor değil 😀.", r.sahneler[1].ses)
        assertEquals("Önce şunları hazırla:", r.sahneler[2].ses)
        assertTrue(r.detay!!.startsWith("- un\n- su") && r.detay!!.endsWith("Afiyet olsun.") && "val a = \"b\\n\"" in r.detay!!, r.detay)
        val long = ExpertReply()
        val much = parse(listOf(long.add("Bu cümle altmış harften uzun olsun diye biraz fazla kelimeyle yazıldı işte. ".repeat(20)), long.end()))
        assertTrue(much.sahneler.sumOf { it.ses.length } in ExpertReply.SAID_MOST..ExpertReply.SAID_MOST + 200 && much.detay!!.length > 700)
        val none = ExpertReply()
        assertEquals("", none.add("  ") + none.end())
    }

    private class Usual : LlmEngine {
        override val id = "usual"
        override val brainId = "usual"
        override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> = flowOf("{\"sahneler\":[{\"ses\":\"Ben normal beyin.\"}]}")
    }

    @Test
    fun aHotPhoneLetsTheUsualBrainAnswerAndThe26BComesBack() = runBlocking<Unit> {
        val host = Scripted(listOf("okundu|1|1", "parca|Döndüm.", "son|tamam|3|5|9|1")).apply { hot = 4 }
        var gaveUp = 0
        val b = ChipWithHelper(brain(host), helper = { Usual() }, onGiveUp = { gaveUp++ })
        repeat(4) { assertTrue("normal" in b.stream(listOf(rick(), user("Selam")), quick).toList().joinToString("")) }
        assertEquals("usual", b.brainId)
        assertEquals(0, gaveUp)
        assertEquals(0, host.starts, "a hot phone is not made hotter")
        host.hot = 3
        assertTrue("Döndüm" in b.stream(listOf(rick(), user("Selam")), quick).toList().joinToString(""))
        assertEquals("llm-gemma4-26b-phone", b.brainId)
        assertTrue(b.slow)
    }

    @Test
    fun stoppedAnswersLeaveTheProgramCleanAndAClosedOneStartsAgain() = runBlocking<Unit> {
        val host = Scripted(listOf("parca|Bir varmış", "wait"), listOf("parca|Tamam.", "son|tamam|3|5|9|1"), listOf("okundu|1|2", "gone"), listOf("parca|Geldim.", "son|tamam|3|5|9|1"))
        val b = brain(host)
        val job = launch { b.stream(listOf(rick(), user("Masal")), quick).collect {} }
        while (host.asked.isEmpty()) delay(10)
        delay(100)
        job.cancelAndJoin()
        assertTrue("Tamam" in b.stream(listOf(rick(), user("Dur")), quick).toList().joinToString(""))
        assertEquals(1, host.starts)
        assertFailsWith<IOException> { b.stream(listOf(rick(), user("Uzun")), quick).toList() }
        assertFalse(b.inMemory)
        assertTrue("Geldim" in b.stream(listOf(rick(), user("Orada mısın")), quick).toList().joinToString(""))
        assertEquals(2, host.starts)
        assertTrue(b.releaseIfIdle(0))
        assertEquals(listOf(true, false, true, false), host.memory)
    }

    /** With a real process, as on the phone. */
    @Test
    fun theProgramIsStartedSpokenToAndEnded() = runBlocking<Unit> {
        val script = File.createTempFile("rick26", ".sh").apply {
            deleteOnExit()
            writeText("echo 'hazir|0.1|x'\nwhile read -r l; do echo \"okundu|5|5\"; echo 'parca|Ben \\\\\"26B\\\\\" değilim ama buradayım.\\n'; echo 'son|tamam|4|5|5|1'; done\n")
        }
        val program = ExpertProgram(listOf("bash", script.path))
        var ended = 0
        val b = brain(object : ExpertHost {
            override fun connect() = program.connect()
            override fun stop() { program.stop(); ended++ }
        })
        repeat(2) { assertTrue("buradayım" in b.stream(listOf(rick(), user("Orada mısın")), quick).toList().joinToString("")) }
        b.close()
        assertTrue(ended > 0 && !b.inMemory)
        assertFailsWith<IOException> { b.stream(listOf(rick(), user("Yine")), quick).toList() }
    }
}
