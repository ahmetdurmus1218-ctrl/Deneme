package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.assistant.Assistant
import io.github.ahmetdurmus1218.jarvis.core.assistant.AssistantEvent
import io.github.ahmetdurmus1218.jarvis.core.assistant.DefaultTools
import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore
import io.github.ahmetdurmus1218.jarvis.core.kompi.Kompi
import io.github.ahmetdurmus1218.jarvis.core.kompi.Mood
import io.github.ahmetdurmus1218.jarvis.core.kompi.RickKompi
import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.GenerationConfig
import io.github.ahmetdurmus1218.jarvis.core.llm.LlmEngine
import io.github.ahmetdurmus1218.jarvis.core.llm.MockLlmEngine
import io.github.ahmetdurmus1218.jarvis.core.llm.Role
import io.github.ahmetdurmus1218.jarvis.core.memory.InMemoryMemoryStore
import io.github.ahmetdurmus1218.jarvis.core.router.Complexity
import io.github.ahmetdurmus1218.jarvis.core.time.Now
import io.github.ahmetdurmus1218.jarvis.core.time.NowProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RickKompiTest {
    private class Mem : TextStore {
        val m = HashMap<String, String>()
        override fun read(name: String) = m[name]
        override fun write(name: String, text: String) { m[name] = text }
    }

    private val fixedNow = NowProvider { Now(2026, 12, 8, 14, 5, 1, "Europe/Istanbul", 1_000_000L) }

    private class Spy(val reply: String = "{\"sahneler\":[{\"ses\":\"Tamam.\"}]}") : LlmEngine {
        override val id = "spy"
        val calls = mutableListOf<List<ChatMessage>>()
        override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> {
            calls += messages
            return flowOf(reply)
        }
    }

    private fun text(events: List<AssistantEvent>) =
        events.filterIsInstance<AssistantEvent.Completed>().single().reply.scenes.joinToString(" ") { it.sahne.ses }

    @Test
    fun learnedFactsAreWordedAboutTheUser() {
        val k = Kompi(seed = 7)
        assertEquals("Kullanıcının kızının adı Elif.", k.reply("Kızımın adı Elif").learned?.text)
        assertEquals("Kullanıcının annesi çay sever.", k.reply("Annem çay sever").learned?.text)
        assertEquals("Kullanıcının babası Ankara'da yaşıyor.", k.reply("Babam Ankara'da yaşıyor").learned?.text)
        assertEquals("Kullanıcının oğlunun adı Can.", k.reply("Oğlumun adı Can").learned?.text)
        val fix = k.reply("Hayır, kızımın adı Ece").learned
        assertEquals("Kullanıcının kızının adı Ece.", fix?.text)
        assertEquals("Kullanıcının kızının adı Elif.", fix?.replaced)
    }

    @Test
    fun theStateIsSavedAndStaysTheSameSize() = runTest {
        val disk = Mem()
        val a = RickKompi(disk)
        a.hear("Kızımın adı Elif", 0L, learn = true)
        val small = disk.m[RickKompi.FILE]!!.length
        repeat(200) { a.hear("Arkadaşım$it futbol sever", 60_000L * it, learn = true) }
        val big = disk.m[RickKompi.FILE]!!.length
        // The memory part never grows; only the capped list of names does (a few KB here).
        assertTrue(big - small < 16_000, "grew by ${big - small}")
        val b = RickKompi(disk)
        val r = b.hear("Kızımın adı ne?", 60_000L * 201, learn = true)
        assertTrue(r.text.contains("Elif"), r.text)
    }

    @Test
    fun peopleFactsReachRicksMemoryAndAreAnsweredAtOnce() = runTest {
        val memory = InMemoryMemoryStore()
        val spy = Spy()
        val a = Assistant(spy, DefaultTools.create(memory, fixedNow), memory, fixedNow, kompi = RickKompi())
        a.ask("Kızımın adı Elif").toList()
        assertTrue(memory.list().any { it.text == "Kullanıcının kızının adı Elif." })
        val calls = spy.calls.size
        val answer = text(a.ask("Kızımın adı ne?").toList())
        assertTrue(answer.contains("Elif"), answer)
        assertEquals(calls, spy.calls.size, "answered without the model")
    }

    @Test
    fun aCorrectionReplacesTheOldFact() = runTest {
        val memory = InMemoryMemoryStore()
        val a = Assistant(Spy(), DefaultTools.create(memory, fixedNow), memory, fixedNow, kompi = RickKompi())
        a.ask("Kızımın adı Elif").toList()
        a.ask("Hayır, kızımın adı Ece").toList()
        val texts = memory.list().map { it.text }
        assertTrue("Kullanıcının kızının adı Ece." in texts, texts.toString())
        assertFalse("Kullanıcının kızının adı Elif." in texts, texts.toString())
    }

    @Test
    fun whatTheUserDeletedIsNotSaidFromKompisMemory() = runTest {
        val memory = InMemoryMemoryStore()
        val spy = Spy()
        val a = Assistant(spy, DefaultTools.create(memory, fixedNow), memory, fixedNow, kompi = RickKompi())
        a.ask("Kızımın adı Elif").toList()
        memory.add("Kullanıcı kahve sever.")
        memory.removeMatching("kizinin adi elif")
        val before = spy.calls.size
        a.ask("Kızımın adı ne?").toList()
        assertEquals(before + 1, spy.calls.size, "the model answers; Kompi's trace alone is not enough")
    }

    @Test
    fun withMemoryOffNothingIsLearned() = runTest {
        val memory = InMemoryMemoryStore()
        memory.setEnabled(false)
        val k = RickKompi()
        val a = Assistant(Spy(), DefaultTools.create(memory, fixedNow), memory, fixedNow, kompi = k)
        a.ask("Kızımın adı Elif").toList()
        assertTrue(memory.list().isEmpty())
        memory.setEnabled(true)
        memory.add("Kullanıcı kahve sever.")
        val r = k.hear("Kızımın adı ne?", 2_000_000L, learn = true)
        assertFalse(r.text.contains("Elif"), r.text)
    }

    @Test
    fun emptyingRicksMemoryEmptiesKompisToo() = runTest {
        val memory = InMemoryMemoryStore()
        val k = RickKompi()
        val a = Assistant(Spy(), DefaultTools.create(memory, fixedNow), memory, fixedNow, kompi = k)
        a.ask("Kızımın adı Elif").toList()
        memory.clear()
        a.ask("Merhaba").toList()
        val r = k.hear("Kızımın adı ne?", 3_000_000L, learn = true)
        assertFalse(r.text.contains("Elif"), r.text)
    }

    @Test
    fun withoutAModelKompiChats() = runTest {
        val memory = InMemoryMemoryStore()
        val a = Assistant(MockLlmEngine(tokenDelayMs = 0), DefaultTools.create(memory, fixedNow), memory, fixedNow, kompi = RickKompi())
        val said = text(a.ask("Annem çay sever").toList())
        assertTrue(said.contains("çay"), said)
        val again = text(a.ask("Annem ne sever?").toList())
        assertTrue(again.contains("çay"), again)
    }

    @Test
    fun theMoodReachesTheModel() = runTest {
        val memory = InMemoryMemoryStore()
        val spy = Spy()
        val a = Assistant(spy, DefaultTools.create(memory, fixedNow), memory, fixedNow, kompi = RickKompi())
        a.ask("Çok teşekkür ederim, harikasın").toList()
        val last = spy.calls.last().last { it.role == Role.SYSTEM || it.role == Role.USER }
        val all = spy.calls.last().joinToString("\n") { it.content }
        assertTrue(all.contains("Ruh hâlin:"), all.takeLast(600))
        assertNotNull(last)
        assertNull(RickKompi.moodLine(Mood.STANDART))
    }

    @Test
    fun hardQuestionsAreTalkedOverByTheCouncil() = runTest {
        val memory = InMemoryMemoryStore()
        val seen = mutableListOf<String>()
        val engine = object : LlmEngine {
            override val id = "spy"
            override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> {
                val last = messages.last().content
                seen += last
                return when {
                    last.contains(Assistant.COUNCIL_PROPOSE) -> flowOf("Önce sayıları topla, sonra ikiye böl.")
                    last.contains(Assistant.COUNCIL_DOUBT) -> flowOf("- Tek sayılar unutulmuş.")
                    else -> flowOf("{\"sahneler\":[{\"ses\":\"Tamam.\"}]}")
                }
            }
        }
        val q = "Bu Kotlin kodunu adım adım açıkla ve neden çalışmadığını analiz et: fun f() {}"
        val budget = io.github.ahmetdurmus1218.jarvis.core.router.Router.route(q)
        val hard = (budget as? io.github.ahmetdurmus1218.jarvis.core.router.Route.Chat)?.budget?.selfCheck
            ?: (budget as? io.github.ahmetdurmus1218.jarvis.core.router.Route.Knowledge)?.budget?.selfCheck
        assertEquals(true, hard, "the test question must count as hard: $budget")
        val a = Assistant(engine, DefaultTools.create(memory, fixedNow), memory, fixedNow, council = { true })
        val events = a.ask(q).toList()
        assertEquals(listOf("iç meclis: öneri", "iç meclis: eleştiri"), events.filterIsInstance<AssistantEvent.Deliberating>().map { it.step })
        assertEquals(3, seen.size)
        assertTrue(seen.last().contains("Öneri: Önce sayıları topla") && seen.last().contains("Eleştiri: - Tek sayılar"), seen.last())
        // Off: one call only.
        seen.clear()
        Assistant(engine, DefaultTools.create(memory, fixedNow), memory, fixedNow, council = { false }).ask(q).toList()
        assertEquals(1, seen.size)
        assertEquals(Complexity.HARD, Complexity.HARD)
    }
}
