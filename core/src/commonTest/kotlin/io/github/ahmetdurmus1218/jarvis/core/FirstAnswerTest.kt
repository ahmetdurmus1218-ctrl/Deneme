package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.assistant.Assistant
import io.github.ahmetdurmus1218.jarvis.core.assistant.DefaultTools
import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.ConversationTracker
import io.github.ahmetdurmus1218.jarvis.core.llm.EngineSelector
import io.github.ahmetdurmus1218.jarvis.core.llm.GenerationConfig
import io.github.ahmetdurmus1218.jarvis.core.llm.LlmEngine
import io.github.ahmetdurmus1218.jarvis.core.llm.MockLlmEngine
import io.github.ahmetdurmus1218.jarvis.core.llm.PromptLayout
import io.github.ahmetdurmus1218.jarvis.core.llm.Role
import io.github.ahmetdurmus1218.jarvis.core.memory.InMemoryMemoryStore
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
import kotlin.test.assertTrue

/** D129: the model reads Rick's instructions before the first question, so "merhaba" is answered at once. */
class FirstAnswerTest {
    private val now = NowProvider { Now(2026, 12, 16, 9, 30, 3, "Europe/Istanbul", 0L) }

    private class Recording : LlmEngine {
        override val id = "recording"
        var primed: Triple<String, List<ChatMessage>, GenerationConfig>? = null
        var asked: Pair<List<ChatMessage>, GenerationConfig>? = null
        override fun prime(system: String, history: List<ChatMessage>, config: GenerationConfig) {
            primed = Triple(system, history, config)
        }
        override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> {
            if (asked == null) asked = messages to config
            return flowOf("{\"sahneler\":[{\"ses\":\"İyiyim, teşekkürler.\"}]}")
        }
    }

    private fun primesWhatTheQuestionSends(history: List<ChatMessage>) = runTest {
        val model = Recording()
        val memory = InMemoryMemoryStore()
        val assistant = Assistant(model, DefaultTools.create(memory), memory, now)
        assistant.prime(history)
        assistant.ask("Merhaba, nasılsın?", history).toList()
        val primed = assertNotNull(model.primed, "the model is primed")
        val (messages, config) = assertNotNull(model.asked, "the question reached the model")
        val turn = PromptLayout.split(messages)
        assertEquals(turn.system, primed.first, "the instructions read beforehand are exactly the ones the question starts with")
        assertEquals(turn.history, primed.second, "and so is the chat so far")
        assertEquals(config.temperature, primed.third.temperature, "the same sampler, so the kept conversation is used")
        assertFalse(primed.first.contains(PromptLayout.DYNAMIC_MARK), "the time and memory never go into the part read beforehand")
        // The engine's own check: the primed conversation takes this question as it is.
        val tracker = ConversationTracker()
        tracker.started(primed.first + config.temperature, primed.second)
        assertTrue(tracker.canContinue(turn.system + config.temperature, turn.history))
    }

    @Test
    fun aFreshChatIsPrimedWithExactlyWhatTheFirstQuestionSends() = primesWhatTheQuestionSends(emptyList())

    @Test
    fun anOpenChatIsPrimedWithItsHistoryToo() = primesWhatTheQuestionSends(
        listOf(ChatMessage(Role.USER, "Merhaba"), ChatMessage(Role.ASSISTANT, "{\"sahneler\":[{\"ses\":\"Merhaba efendim.\"}]}")),
    )

    @Test
    fun aPrimedConversationTakesOnlyTheFirstQuestionOfAFreshChat() {
        val tr = ConversationTracker()
        tr.started("Sabit", emptyList())
        assertTrue(tr.canContinue("Sabit", emptyList()), "primed for a fresh chat: the first question goes on in it")
        tr.completed("Merhaba", "DURUM… Merhaba", "{}")
        assertFalse(tr.canContinue("Sabit", emptyList()), "a new chat after that starts clean")
        assertFalse(ConversationTracker().canContinue("Sabit", emptyList()), "nothing primed: nothing to go on with")
    }

    @Test
    fun engineSelectorPassesPrimingAndStatusToTheRealModel() {
        val model = object : LlmEngine {
            override val id = "real"
            var primed = false
            override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> = flowOf("")
            override fun prime(system: String, history: List<ChatMessage>, config: GenerationConfig) { primed = true }
            override fun preparing() = "Beyin belleğe yükleniyor…"
        }
        val selector = EngineSelector(MockLlmEngine()) { model }
        selector.prime("Sabit", emptyList(), GenerationConfig())
        assertTrue(model.primed)
        assertEquals("Beyin belleğe yükleniyor…", selector.preparing())
    }
}
