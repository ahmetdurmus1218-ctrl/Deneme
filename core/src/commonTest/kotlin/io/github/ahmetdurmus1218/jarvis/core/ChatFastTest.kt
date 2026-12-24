package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.assistant.Assistant
import io.github.ahmetdurmus1218.jarvis.core.assistant.AssistantEvent
import io.github.ahmetdurmus1218.jarvis.core.assistant.DefaultTools
import io.github.ahmetdurmus1218.jarvis.core.llm.AnswerClock
import io.github.ahmetdurmus1218.jarvis.core.llm.AnswerStalled
import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.GenerationConfig
import io.github.ahmetdurmus1218.jarvis.core.llm.LlmEngine
import io.github.ahmetdurmus1218.jarvis.core.llm.PromptLayout
import io.github.ahmetdurmus1218.jarvis.core.llm.ThinkLevel
import io.github.ahmetdurmus1218.jarvis.core.llm.ThinkPlan
import io.github.ahmetdurmus1218.jarvis.core.memory.InMemoryMemoryStore
import io.github.ahmetdurmus1218.jarvis.core.router.Route
import io.github.ahmetdurmus1218.jarvis.core.router.Router
import io.github.ahmetdurmus1218.jarvis.core.router.SmallTalk
import io.github.ahmetdurmus1218.jarvis.core.time.Now
import io.github.ahmetdurmus1218.jarvis.core.time.NowProvider
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** D137: a greeting is answered without thinking, and no answer waits in silence for ever. */
class ChatFastTest {
    private val now = NowProvider { Now(2026, 12, 19, 17, 20, 6, "Europe/Istanbul", 0L) }
    private val answer = "{\"sahneler\":[{\"ses\":\"İyiyim, sen nasılsın?\"}]}"

    private class Counting(private val reply: (GenerationConfig) -> Flow<String>) : LlmEngine {
        override val id = "counting"
        val configs = mutableListOf<GenerationConfig>()
        val asked = mutableListOf<List<ChatMessage>>()
        var loadingNow = false
        override fun loadingModel() = loadingNow
        override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> {
            configs += config
            asked += messages
            return reply(config)
        }
    }

    private fun assistant(model: LlmEngine, level: ThinkLevel = ThinkLevel.HIGH): Assistant {
        val memory = InMemoryMemoryStore()
        return Assistant(model, DefaultTools.create(memory), memory, now, council = { true }, thinkLevel = { level })
    }

    private fun spoken(events: List<AssistantEvent>) =
        events.filterIsInstance<AssistantEvent.Completed>().single().reply.scenes.joinToString(" ") { it.sahne.ses }

    @Test
    fun greetingsAreSmallTalk() {
        listOf("naber", "Naber nasılsın?", "selam Rick", "Merhaba, nasılsınız", "iyi geceler", "günaydın", "teşekkürler Rick",
            "ne haber", "nasıl gidiyor", "sen ne yapıyorsun", "selamün aleyküm").forEach {
            assertTrue(SmallTalk.matches(it), it)
        }
        listOf("selam, bana python kodu yaz", "merhaba Atatürk kimdir", "naber, yarın 7'de alarm kur", "nasıl çalışır bu motor",
            "", "selam selam selam selam selam selam selam selam selam").forEach {
            assertFalse(SmallTalk.matches(it), it)
        }
        val route = Router.route("naber nasılsın") as Route.Chat
        assertTrue(route.budget.smallTalk)
        assertFalse((Router.route("Python'da listeyi nasıl sıralarım, neden böyle, adım adım açıkla") as Route.Chat).budget.smallTalk)
    }

    @Test
    fun aGreetingDoesNotThinkEvenOnHigh() {
        val b = (Router.route("naber") as Route.Chat).budget
        for (level in ThinkLevel.entries) {
            val c = ThinkPlan.config(b, level)
            assertFalse(c.thinking, "$level")
            assertFalse(ThinkPlan.budget(b, level).selfCheck, "$level")
        }
        assertTrue(ThinkPlan.config(b, ThinkLevel.MEDIUM, boost = true).thinking, "\"kendini zorla\" still thinks hard")
    }

    @Test
    fun aGreetingOnHighIsOneShortCallWithShortInstructions() = runTest {
        val model = Counting { flow { emit(answer) } }
        val events = assistant(model).ask("Naber nasılsın?").toList()
        assertEquals("İyiyim, sen nasılsın?", spoken(events))
        assertEquals(1, model.configs.size, "no inner council for a greeting")
        assertFalse(model.configs.single().thinking)
        assertTrue(events.none { it is AssistantEvent.Deliberating })

        val hard = Counting { flow { emit(answer) } }
        assistant(hard).ask("Python'da listeyi nasıl sıralarım, neden böyle, adım adım açıkla ve karşılaştır").toList()
        assertTrue(hard.configs.last().thinking, "a hard question still thinks on Yüksek")
        assertEquals(3, hard.configs.size, "and the council still talks it over")

        val greet = PromptLayout.split(model.asked.single())
        val other = PromptLayout.split(hard.asked.last())
        assertEquals(other.system, greet.system, "the fixed instructions stay the same, so what was read of them is kept")
        assertTrue(greet.send.length < 400, "only a few lines are read before the first word: ${greet.send.length}")
        assertTrue(greet.send.contains("selamlaşma"))
    }

    @Test
    fun noFirstWordIn40SecondsEndsHonestly() = runTest {
        val model = Counting { flow { awaitCancellation() } }
        val start = testScheduler.currentTime
        val events = assistant(model).ask("naber").toList()
        val waited = testScheduler.currentTime - start
        assertTrue(waited in 40_000..41_000, "waited $waited ms")
        val said = spoken(events)
        assertTrue(said.contains("40 saniyedir cevap vermiyor"), said)
        assertTrue(said.contains("Küçük beyne geç"), said)
    }

    @Test
    fun foundPagesGetTheTimeToBeRead() {
        val c = GenerationConfig(maxTokens = 400)
        assertEquals(40_000L, AnswerClock.firstLimit(c, 300), "a greeting waits 40 seconds")
        assertEquals(90_000L, AnswerClock.firstLimit(c, 8_000), "two pages on a phone that cannot say how far it has read")
        assertEquals(300_000L, AnswerClock.firstLimit(c, 60_000))
    }

    @Test
    fun aBrainThatIsStillReadingIsNotGivenUp() = runTest {
        val slow = Counting { flow { repeat(5) { delay(25_000); emit("") }; emit(answer) } }
        assertEquals("İyiyim, sen nasılsın?", spoken(assistant(slow).ask("naber").toList()), "125 seconds of reading, then the answer")

        val endless = Counting { flow { while (true) { delay(25_000); emit("") } } }
        val start = testScheduler.currentTime
        val said = spoken(assistant(endless).ask("naber").toList())
        assertTrue(testScheduler.currentTime - start in 240_000..241_000, "but not for ever")
        assertTrue(said.contains("4 dakikadır cevap vermiyor"), said)
    }

    @Test
    fun theLoadDoesNotCountAgainstTheFirstWord() = runTest {
        lateinit var model: Counting
        model = Counting {
            flow {
                model.loadingNow = true
                delay(50_000)
                model.loadingNow = false
                delay(30_000)
                emit(answer)
            }
        }
        assertEquals("İyiyim, sen nasılsın?", spoken(assistant(model).ask("naber").toList()))
    }

    @Test
    fun aLoadOverAMinuteSaysTheModelDidNotOpen() = runTest {
        lateinit var model: Counting
        model = Counting { flow { model.loadingNow = true; awaitCancellation() } }
        val start = testScheduler.currentTime
        val said = spoken(assistant(model).ask("naber").toList())
        val waited = testScheduler.currentTime - start
        assertTrue(waited in 90_000..91_000, "waited $waited ms")
        assertTrue(said.contains("Model bir buçuk dakikada açılamadı"), said)
    }

    @Test
    fun aLoadOverAMinuteBeforeTheCouncilStopsAtOnce() = runTest {
        lateinit var model: Counting
        model = Counting { flow { model.loadingNow = true; awaitCancellation() } }
        val start = testScheduler.currentTime
        val said = spoken(assistant(model).ask("Python'da listeyi nasıl sıralarım, neden böyle, adım adım açıkla ve karşılaştır").toList())
        assertTrue(testScheduler.currentTime - start in 90_000..91_000, "not a second minute for the answer")
        assertTrue(said.contains("açılamadı"), said)
    }

    @Test
    fun writingThatStopsEndsWithWhatWasSaid() = runTest {
        val model = Counting {
            flow {
                emit("{\"sahneler\":[{\"ses\":\"Birinci cümle.\"},")
                awaitCancellation()
            }
        }
        val said = spoken(assistant(model, ThinkLevel.MEDIUM).ask("naber").toList())
        assertTrue(said.startsWith("Birinci cümle."), said)
        assertTrue(said.contains("40 saniye durdu"), said)
    }

    @Test
    fun aSlowButSteadyAnswerIsNotCut() = runTest {
        val pieces = answer.chunked(3)
        val model = Counting { flow { delay(35_000); pieces.forEachIndexed { i, p -> if (i > 0) delay(30_000); emit(p) } } }
        assertEquals("İyiyim, sen nasılsın?", spoken(assistant(model).ask("naber").toList()))
    }

    @Test
    fun thinkingGetsMoreTimeForItsFirstWord() = runTest {
        assertEquals(AnswerClock.THINKING_FIRST_MS, AnswerClock.firstLimit(GenerationConfig(thinking = true)))
        assertEquals(40_000, AnswerClock.firstLimit(GenerationConfig(thinking = false)))
        val slow = flow { delay(100_000); emit("tamam") }
        assertEquals(listOf("tamam"), AnswerClock.watch(slow, { false }, firstMs = AnswerClock.THINKING_FIRST_MS).toList())
        val e = assertFailsWith<AnswerStalled> { AnswerClock.watch(flow { delay(100_000); emit("x") }, { false }).toList() }
        assertEquals(AnswerStalled.Stage.FIRST, e.stage)
        assertEquals(120_000, AnswerClock.THINKING_FIRST_MS, "at most 2 minutes, the user asked")
        val long = assertFailsWith<AnswerStalled> {
            AnswerClock.watch(flow { delay(125_000); emit("x") }, { false }, firstMs = AnswerClock.THINKING_FIRST_MS).toList()
        }
        assertTrue(AnswerClock.say(long).contains("2 dakikadır cevap vermiyor"), AnswerClock.say(long))
    }

    @Test
    fun theEnginesOwnErrorStillComesThrough() = runTest {
        val e = assertFailsWith<IllegalStateException> { AnswerClock.watch(flow<String> { error("yüklenemedi") }, { false }).toList() }
        assertEquals("yüklenemedi", e.message)
        assertEquals(listOf("a", "b"), AnswerClock.watch(flow { emit("a"); emit("b") }, { false }).toList())
    }
}
