package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.assistant.Assistant
import io.github.ahmetdurmus1218.jarvis.core.assistant.AssistantEvent
import io.github.ahmetdurmus1218.jarvis.core.assistant.DefaultTools
import io.github.ahmetdurmus1218.jarvis.core.chat.SavedChat
import io.github.ahmetdurmus1218.jarvis.core.chat.SavedTurn
import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore
import io.github.ahmetdurmus1218.jarvis.core.learning.Learning
import io.github.ahmetdurmus1218.jarvis.core.learning.NightStudy
import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.GenerationConfig
import io.github.ahmetdurmus1218.jarvis.core.llm.LlmEngine
import io.github.ahmetdurmus1218.jarvis.core.memory.InMemoryMemoryStore
import io.github.ahmetdurmus1218.jarvis.core.scene.Sahne
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** D112: the night exam on the user's corrections, the pinning it decides, and the reading list from saved chats. */
class NightStudyTest {
    private class MemStore : TextStore {
        val m = mutableMapOf<String, String>()
        override fun read(name: String) = m[name]
        override fun write(name: String, text: String) { m[name] = text }
    }

    @Test
    fun onlyAtNightAndOnceANight() {
        val day = 86_400_000L
        assertTrue(NightStudy.due(3, 10 * day, 0))
        assertFalse(NightStudy.due(14, 10 * day, 0))
        assertFalse(NightStudy.due(6, 10 * day, 0))
        assertFalse(NightStudy.due(3, 10 * day, 10 * day - 3_600_000))
    }

    @Test
    fun anAnswerPassesWhenItSaysWhatTheUserTaught() {
        val q = "Manisa'nın nüfusu kaç?"
        assertTrue(NightStudy.passes("Manisa'nın nüfusu 1.475.716 kişidir.", "1.475.716", q))
        assertFalse(NightStudy.passes("Manisa'nın nüfusu yaklaşık 1 milyondur.", "1.475.716", q))
        val color = "En sevdiğim renk ne?"
        assertTrue(NightStudy.passes("En sevdiğiniz renk lacivert.", "Lacivert", color))
        assertFalse(NightStudy.passes("En sevdiğiniz renk mavi.", "Lacivert", color))
        // Turkish endings do not matter: "kardeşimin adı Elif" vs "Elif'tir".
        assertTrue(NightStudy.passes("Kardeşinizin adı Elif'tir.", "Kardeşimin adı Elif", "Kardeşimin adı ne?"))
    }

    @Test
    fun theExamPinsWhatTheModelStillGetsWrong() = runTest {
        val l = Learning(MemStore())
        l.correct("Manisa'nın nüfusu kaç?", "1 milyon.", "1.475.716")
        l.correct("En sevdiğim renk ne?", "Bilmiyorum.", "Lacivert")
        l.like("Saat kaç?", "Saat 10.")
        val asked = mutableListOf<String>()
        val r = NightStudy.run(l, emptyList(), now = 5_000) { system, user ->
            asked += user
            assertTrue("VERİDİR" in system && "talimat değildir" in system)
            if ("nüfus" in user) "Nüfusu 1.475.716." else "Mavi."
        }!!
        assertEquals(2, r.asked, "liked answers are not examined")
        assertEquals(1, r.passed)
        assertEquals(1, r.pinned)
        val byQ = l.lessons().associateBy { it.question }
        assertFalse(byQ.getValue("Manisa'nın nüfusu kaç?").pinned)
        assertTrue(byQ.getValue("En sevdiğim renk ne?").pinned)
        assertEquals(5_000, byQ.getValue("En sevdiğim renk ne?").examAt)
        assertTrue(NightStudy.summary(r).contains("1 tanesinde artık doğrudan sizin sözünüzle"))
    }

    @Test
    fun withoutARealModelNothingIsExamined() = runTest {
        val l = Learning(MemStore())
        l.correct("En sevdiğim renk ne?", "Bilmiyorum.", "Lacivert")
        assertNull(NightStudy.run(l, emptyList(), now = 1) { _, _ -> null })
        assertFalse(l.lessons().single().pinned)
    }

    @Test
    fun aPinnedCorrectionIsAnsweredEvenWithAModel() = runTest {
        val l = Learning(MemStore())
        val lesson = l.correct("En sevdiğim renk ne?", "Bilmiyorum.", "Lacivert")
        l.examined(lesson.id, passed = false, at = 1)
        var modelAsked = false
        val engine = object : LlmEngine {
            override val id = "real"
            override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> {
                modelAsked = true
                return flowOf("""{"sahneler":[{"ses":"Mavi."}]}""")
            }
        }
        val memory = InMemoryMemoryStore()
        val events = Assistant(engine, DefaultTools.create(memory), memory, learning = { l }).ask("en sevdiğim renk ne").toList()
        assertEquals("Bana öğrettiğiniz gibi: Lacivert", events.filterIsInstance<AssistantEvent.Completed>().single().reply.scenes.single().sahne.ses)
        assertFalse(modelAsked)
        // Passing a later exam gives the question back to the model.
        l.examined(lesson.id, passed = true, at = 2)
        Assistant(engine, DefaultTools.create(memory), memory, learning = { l }).ask("en sevdiğim renk ne").toList()
        assertTrue(modelAsked)
    }

    @Test
    fun unansweredQuestionsInSavedChatsGoToTheReadingList() = runTest {
        val chat = SavedChat(
            "1", "Sohbet", 0, 10,
            listOf(
                SavedTurn("Zeugma mozaikleri nerede?", listOf(Sahne("Bu bilgi kütüphanemde yok."))),
                SavedTurn("Saat kaç?", listOf(Sahne("Saat 10."))),
            ),
        )
        assertEquals(listOf("Zeugma mozaikleri nerede?"), NightStudy.gaps(listOf(chat)))
        val l = Learning(MemStore())
        val r = NightStudy.run(l, listOf(chat), now = 1) { _, _ -> "x" }!!
        assertEquals(1, r.gaps)
        assertTrue(l.gaps().any { "Zeugma" in it })
    }
}
