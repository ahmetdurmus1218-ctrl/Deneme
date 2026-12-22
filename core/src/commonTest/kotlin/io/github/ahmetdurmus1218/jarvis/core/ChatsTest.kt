package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.chat.ChatCompactor
import io.github.ahmetdurmus1218.jarvis.core.chat.Chats
import io.github.ahmetdurmus1218.jarvis.core.chat.SavedChat
import io.github.ahmetdurmus1218.jarvis.core.chat.SavedTurn
import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.GenerationConfig
import io.github.ahmetdurmus1218.jarvis.core.llm.LlmEngine
import io.github.ahmetdurmus1218.jarvis.core.scene.Sahne
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** D103: saved chats (titles, groups, search) and the summary of a long chat. */
class ChatsTest {
    private fun turn(user: String, said: String) = SavedTurn(user, listOf(Sahne(said)))

    @Test
    fun titlesComeFromTheFirstRequest() {
        assertEquals("Saat kaç", Chats.title("Rick, saat kaç?"))
        assertEquals("Tahlil.pdf", Chats.title("📎 tahlil.pdf"))
        assertEquals("İstanbul'un nüfusu ne kadar", Chats.title("istanbul'un nüfusu ne kadar"))
        assertEquals("Yeni sohbet", Chats.title("🎨 "))
        val long = Chats.title("bana kırmızı bir arabanın dağ yolunda gün batımında giderken resmini çiz lütfen")
        assertTrue(long.length <= Chats.TITLE_CHARS + 1 && long.endsWith("…"), long)
        assertFalse(long.contains("  "))
    }

    @Test
    fun theFirstExchangeNamesTheChatAndTheListIsNewestFirst() {
        var chat = SavedChat("a", Chats.NEW, 0, 0)
        chat = Chats.append(chat, turn("Kahvenin faydası ne?", "Kahve uyanıklığı artırır."), 10)
        assertEquals("Kahvenin faydası ne", chat.title)
        chat = Chats.append(chat, turn("Peki zararı?", "Fazlası uykuyu bozar."), 20)
        assertEquals("Kahvenin faydası ne", chat.title, "later exchanges keep the title")
        val other = SavedChat("b", "Saat kaç", 0, 30)
        assertEquals(listOf("b", "a"), Chats.entries(listOf(chat, other)).map { it.id })
    }

    @Test
    fun searchFindsTitlesAndWordsWithTurkishLettersFolded() {
        val chat = SavedChat("a", "Kahve", 0, 0, listOf(turn("Ölçü birimi çevir", "Bir fincan 240 mililitredir.")))
        assertTrue(Chats.matches(chat, "olcu"))
        assertTrue(Chats.matches(chat, "MİLİLİTRE"))
        assertTrue(Chats.matches(chat, "kahve"))
        assertFalse(Chats.matches(chat, "pizza"))
    }

    @Test
    fun groupsByDay() {
        val day = 24 * 60 * 60 * 1000L
        val start = 100 * day
        val now = start + 5_000
        assertEquals("Bugün", Chats.group(start + 1, now, start))
        assertEquals("Dün", Chats.group(start - day / 2, now, start))
        assertEquals("Son 7 gün", Chats.group(start - 3 * day, now, start))
        assertEquals("Bu ay", Chats.group(start - 20 * day, now, start))
        assertEquals("Daha eski", Chats.group(start - 60 * day, now, start))
    }

    @Test
    fun aLongChatIsSummarisedAndTheLatestExchangesAreKept() = runTest {
        var chat = SavedChat("a", Chats.NEW, 0, 0)
        repeat(ChatCompactor.KEEP + ChatCompactor.TRIGGER - 1) { i -> chat = Chats.append(chat, turn("Soru $i nedir?", "Cevap $i budur. Ek bilgi."), i.toLong()) }
        assertFalse(ChatCompactor.needs(chat), "not yet")
        chat = Chats.append(chat, turn("Son soru?", "Son cevap."), 99)
        assertTrue(ChatCompactor.needs(chat))
        val squeezed = ChatCompactor.compact(chat, model = null)
        assertEquals(chat.turns.size - ChatCompactor.KEEP, squeezed.summarized)
        assertEquals(chat.turns.size, squeezed.turns.size, "the screen keeps every exchange")
        assertTrue(squeezed.summary.contains("Soru 0 nedir? → Rick: Cevap 0 budur."), squeezed.summary)
        assertFalse(squeezed.summary.contains("Son soru"), "the kept exchanges are not in the summary")
        assertFalse(ChatCompactor.needs(squeezed))
    }

    @Test
    fun theModelWritesTheSummaryWhenItCanAndRulesStepInWhenNot() = runTest {
        var chat = SavedChat("a", Chats.NEW, 0, 0)
        repeat(ChatCompactor.KEEP + ChatCompactor.TRIGGER) { i -> chat = Chats.append(chat, turn("Soru $i", "Cevap $i."), i.toLong()) }
        val good = object : LlmEngine {
            override val id = "test"
            override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> =
                flowOf("• Kullanıcı altı soru sordu, hepsi cevaplandı.\n• Rakamlar 0'dan 5'e.")
        }
        assertTrue(ChatCompactor.compact(chat, good).summary.startsWith("• Kullanıcı altı soru sordu"))
        val chatty = object : LlmEngine {
            override val id = "test"
            override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> = flowOf("Tabii!")
        }
        assertTrue(ChatCompactor.compact(chat, chatty).summary.startsWith("• Kullanıcı: Soru 0"))
    }

    @Test
    fun aVeryLongSummaryKeepsItsNewestLines() {
        val turns = (1..80).map { turn("Uzun bir soru numarası $it hakkında", "Uzun bir cevap numarası $it burada.") }
        val s = ChatCompactor.byRules("", turns)
        assertTrue(s.length <= ChatCompactor.MAX_CHARS)
        assertTrue(s.contains("numarası 80"))
        assertFalse(s.contains("numarası 1 "))
    }

    @Test
    fun theReadConversationMovesInStepsAndLosesNothing() {
        val starts = (0..30).map { n -> ChatCompactor.windowStart(List(n) { 100 }) }
        for ((n, start) in starts.withIndex()) {
            assertTrue(n - start in minOf(n, ChatCompactor.KEEP)..<ChatCompactor.KEEP + ChatCompactor.TRIGGER, "$n exchanges start at $start")
        }
        // The start moves once in TRIGGER questions, to where the summary ends.
        assertEquals(listOf(0, 6, 12, 18, 24), starts.distinct())
        assertEquals(6, ChatCompactor.windowStart(List(10) { 100 }))
        // A long paste is not carried along with nine exchanges.
        assertEquals(4, ChatCompactor.windowStart(List(8) { if (it == 1) 9_000 else 100 }))
    }
}
