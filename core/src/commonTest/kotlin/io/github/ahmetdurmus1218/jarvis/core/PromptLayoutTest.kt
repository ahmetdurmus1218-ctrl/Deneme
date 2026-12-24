package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.assistant.DefaultTools
import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.ConversationTracker
import io.github.ahmetdurmus1218.jarvis.core.llm.PromptLayout
import io.github.ahmetdurmus1218.jarvis.core.llm.Role
import io.github.ahmetdurmus1218.jarvis.core.memory.Fact
import io.github.ahmetdurmus1218.jarvis.core.memory.InMemoryMemoryStore
import io.github.ahmetdurmus1218.jarvis.core.prompt.SystemPrompt
import io.github.ahmetdurmus1218.jarvis.core.router.ComplexityScorer
import io.github.ahmetdurmus1218.jarvis.core.time.Now
import io.github.ahmetdurmus1218.jarvis.core.time.NowProvider
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PromptLayoutTest {
    private val tools = DefaultTools.create(InMemoryMemoryStore())

    private fun system(now: Now, facts: List<Fact>) = SystemPrompt.build(tools, now, facts, ComplexityScorer.budget("Merhaba"))

    @Test
    fun theFixedPartStaysTheSameFromTurnToTurn() {
        val a = PromptLayout.split(listOf(ChatMessage(Role.SYSTEM, system(NowProvider.System.now(), emptyList())), ChatMessage(Role.USER, "Merhaba")))
        val later = Now(2030, 1, 2, 23, 59, 3, "UTC", 0L)
        val b = PromptLayout.split(listOf(ChatMessage(Role.SYSTEM, system(later, listOf(Fact(1, "Kullanıcının adı Ahmet.", 0)))), ChatMessage(Role.USER, "Nasılsın?")))
        assertEquals(a.system, b.system, "time and memory must not change the part a model keeps")
        assertFalse(a.system!!.contains(PromptLayout.DYNAMIC_MARK))
        // The changing part travels with the newest question, the question itself last.
        assertTrue(b.send.startsWith(PromptLayout.DYNAMIC_MARK))
        assertTrue(b.send.contains("Kullanıcının adı Ahmet."))
        assertTrue(b.send.endsWith("Nasılsın?"))
        assertNotEquals(a.send, b.send)
    }

    @Test
    fun earlierTurnsAndToolResultsAreSentAsTheyWere() {
        val msgs = listOf(
            ChatMessage(Role.SYSTEM, "Sabit\n\n${PromptLayout.DYNAMIC_MARK}\nsaat 10:00"),
            ChatMessage(Role.USER, "Atatürk kimdir?"),
            ChatMessage(Role.ASSISTANT, "{\"arac_cagrilari\":[]}"),
            ChatMessage(Role.TOOL, "<arac_ciktisi>…</arac_ciktisi>"),
        )
        val t = PromptLayout.split(msgs)
        assertEquals("Sabit", t.system)
        assertEquals(msgs.subList(1, 3), t.history)
        assertEquals("<arac_ciktisi>…</arac_ciktisi>", t.send, "a tool result is not prefixed again")
        val re = PromptLayout.relayout(msgs)
        assertEquals(listOf(Role.SYSTEM, Role.USER, Role.ASSISTANT, Role.TOOL), re.map { it.role })
        assertEquals("Sabit", re[0].content)
    }

    @Test
    fun trackerContinuesOnlyWhenNothingWasMissed() {
        val tr = ConversationTracker()
        val sys = "Sabit"
        assertFalse(tr.canContinue(sys, emptyList()))
        tr.started(sys, emptyList())
        tr.completed("Merhaba", "DURUM… Merhaba", "{\"sahneler\":[]}")
        val h1 = listOf(ChatMessage(Role.USER, "Merhaba"), ChatMessage(Role.ASSISTANT, "Selam"))
        assertTrue(tr.canContinue(sys, h1), "the next question only adds to the live conversation")
        tr.completed("Nasılsın?", "…", "İyiyim")
        // The app's history window moved on and dropped the first turn: still the same conversation.
        assertTrue(tr.canContinue(sys, listOf(ChatMessage(Role.USER, "Nasılsın?"), ChatMessage(Role.ASSISTANT, "İyiyim"))))
        // A turn the app left out (interrupted), another system prompt, or a cleared chat: start again.
        assertFalse(tr.canContinue(sys, listOf(ChatMessage(Role.USER, "Başka bir şey"))))
        assertFalse(tr.canContinue("Başka", h1))
        assertFalse(tr.canContinue(sys, emptyList()))
        tr.reset()
        assertFalse(tr.canContinue(sys, h1))
    }

    @Test
    fun trackerStartsAgainWhenTheConversationGetsLong() {
        val tr = ConversationTracker(maxChars = 100)
        tr.started("S", emptyList())
        tr.completed("Soru", "x".repeat(80), "y".repeat(80))
        assertFalse(tr.canContinue("S", listOf(ChatMessage(Role.USER, "Soru"))))
    }

    @Test
    fun notesFromEarlierChatsTravelWithTheQuestionSoTheKeptConversationGoesOn() {
        // D128: the note used to sit before the history; the start changed and the phone re-read the whole chat.
        val tracker = ConversationTracker(10_000)
        val now = NowProvider.System.now()
        fun turn(history: List<ChatMessage>, q: String, recall: String?) = PromptLayout.split(
            listOf(ChatMessage(Role.SYSTEM, SystemPrompt.build(tools, now, emptyList(), ComplexityScorer.budget(q), recall = recall))) +
                history + ChatMessage(Role.USER, q),
        )
        val history = listOf(ChatMessage(Role.USER, "Merhaba"), ChatMessage(Role.ASSISTANT, "{\"sahneler\":[{\"ses\":\"Selam\"}]}"))
        val first = turn(history, "Kira hesabını hatırlıyor musun?", "Kullanıcıyla daha önceki sohbetlerden notlar: kira 12.000 TL")
        tracker.started(first.system, first.history)
        tracker.completed(first.last!!.content, first.send, "{}")
        assertTrue(first.send.contains("kira 12.000 TL"), "the note goes with the question")
        assertFalse(first.system!!.contains("kira 12.000 TL"), "and never into the part the model keeps")
        val next = turn(history + ChatMessage(Role.USER, "Kira hesabını hatırlıyor musun?") + ChatMessage(Role.ASSISTANT, "{}"), "Peki yüzde 25 artarsa?", null)
        assertEquals(first.system, next.system)
        assertTrue(tracker.canContinue(next.system, next.history), "the next question only adds to the kept conversation")
    }

    @Test
    fun aHintFitsTheKindOfTalk() {
        val h = io.github.ahmetdurmus1218.jarvis.core.prompt.TalkHints
        for (t in listOf("iş yerinde müdür bana bağırdı", "sevgilim benimle konuşmuyor", "arkadaşımla kavga ettik", "eşim bana küstü", "komşum yüzünden şikayet yedim")) assertEquals(h.PEOPLE_RULE, h.of(t), t)
        for (t in listOf("canım sıkılıyor", "canım çok sıkıldı", "yapacak bir şey yok")) assertEquals(h.BORED_RULE, h.of(t), t)
        for (t in listOf("araba almak istiyorum 800 bin liram var", "30 bin tl ile hangi telefonu alsam")) assertEquals(h.MONEY_RULE, h.of(t), t)
        assertEquals(h.TIRED_RULE, h.of("bugün çok yoruldum ya"))
        assertEquals(h.PEOPLE_RULE, h.of("sence ne yapmalıyım?", before = "iş yerinde müdür bana bağırdı"))
        for (t in listOf("sence ne yapmalıyım?", "müdürün telefonunu bul", "arkadaşım yarın geliyor", "Atatürk kimdir", "borç alıp vermek faiz mi", "saat kaç", "kedim niye küçük")) assertNull(h.of(t), t)
    }
}
