package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.assistant.Assistant
import io.github.ahmetdurmus1218.jarvis.core.assistant.AssistantEvent
import io.github.ahmetdurmus1218.jarvis.core.assistant.DefaultTools
import io.github.ahmetdurmus1218.jarvis.core.knowledge.DocumentIndex
import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore
import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.GenerationConfig
import io.github.ahmetdurmus1218.jarvis.core.llm.LlmEngine
import io.github.ahmetdurmus1218.jarvis.core.llm.Role
import io.github.ahmetdurmus1218.jarvis.core.memory.InMemoryMemoryStore
import io.github.ahmetdurmus1218.jarvis.core.prompt.SystemPrompt
import io.github.ahmetdurmus1218.jarvis.core.router.Route
import io.github.ahmetdurmus1218.jarvis.core.router.Router
import io.github.ahmetdurmus1218.jarvis.core.router.WorldQuestion
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** D143: Rick looks into the library and the user's documents by itself, and only when the question is about them. */
class LookItUpTest {
    private class MemStore : TextStore {
        val files = mutableMapOf<String, String>()
        override fun read(name: String) = files[name]
        override fun write(name: String, text: String) { files[name] = text }
    }

    private suspend fun papers() = DocumentIndex(MemStore()) { 0L }.apply {
        add("Kira sözleşmesi", "Süre. Sözleşme 1 Eylül 2026 tarihinde başlar ve 31 Ağustos 2027 tarihinde sona erer.\n\nKira bedeli. Aylık bedel 24.500 Türk lirasıdır ve her ayın ilk beş günü içinde yatırılır.")
        add("Araç kasko poliçesi", "Her hasarda 3.750 TL tutarındaki muafiyet sigortalı tarafından karşılanır. Cam hasarları anlaşmalı servislerde yılda iki kez karşılanır.")
        add("Buzdolabı kullanım kılavuzu", "Su filtresi altı ayda bir yenilenmelidir. E4: kapak iki dakikadan uzun süredir açık, kapatınca uyarı silinir. Isı kaynaklarına yakın yere koymayın.")
    }

    @Test
    fun questionsAboutTheWorldGoToTheLibraryHoweverTheyAreAsked() {
        for (q in listOf(
            "Everest ne kadar yüksek?", "Atatürk hangi yılda öldü?", "Türkiye'nin en büyük gölü hangisi?", "Fotosentez nasıl olur?",
            "Türkiye'nin en uzun nehri hangisi?", "Malazgirt Savaşı hangi yılda yapıldı?", "Güneş sisteminin en büyük gezegeni hangisi?",
            "Nemrut Dağı hangi ilde?", "Kanda oksijeni ne taşır?", "Mimar Sinan'ın ustalık eserim dediği cami hangisi?",
            "Gökyüzü neden mavi?", "Yunuslar nasıl uyur?",
            "Balinalar memeli mi?", "Van Gölü'nün suyu tuzlu mu?", "Bana Göbeklitepe'yi anlat", "Piramitleri kimler yaptı?", "Mısır'ın para birimi ne?",
        )) assertIs<Route.Knowledge>(Router.route(q), q)
    }

    @Test
    fun adviceSumsAndOwnThingsStayAConversation() {
        for (q in listOf(
            "Akşama ne pişireyim?", "Bugün ne yapsam?", "Sence hangi renk güzel?", "Ne yapıyorsun?", "Nasıl yardımcı olabilirsin?",
            "Bu cümleyi nasıl yazarım?", "Ali'nin 12 elması var, 5 daha aldı, kaç elması oldu?", "Çayımı nasıl içerim?", "Neye alerjim vardı?",
            "Kızımın adı ne?", "Ben ne iş yapıyorum?", "1200 liralık ayakkabıda yüzde 25 indirim var, kaç lira öderim?", "Bana ne önerirsin?",
            "Dün ne yedim?", "Bana bir masal anlat", "Bana dünkü toplantıyı anlat", "Ahmet'in mesajı geldi mi?", "Arkadaşlar toplandı mı?", "Bu doğru mu?", "Az önce ne sordum?", "Arkadaşıma ne hediye alsam?", "Ne dedin?", "Neden üzgünsün?", "Şimdi ne yapmalıyım?",
        )) assertIs<Route.Chat>(Router.route(q), q)
    }

    @Test
    fun aQuestionThatLeansOnTheTalkIsNotSearchedAlone() {
        for (q in listOf("Peki kaç yaşında öldü?", "O nerede doğdu?", "Onun kaç çocuğu vardı?", "Peki ya bu ne demek?")) assertFalse(WorldQuestion.standsAlone(q), q)
        for (q in listOf("Fotosentez nasıl olur?", "Everest ne kadar yüksek?")) assertTrue(WorldQuestion.standsAlone(q), q)
    }

    @Test
    fun documentsAreRecognisedByWhatIsAsked() = runTest {
        val d = papers()
        for (q in listOf(
            "Kira sözleşmem ne zaman bitiyor?", "Aylık kiram ne kadar?", "Kaskomda muafiyet ne kadar?", "Buzdolabında E4 hatası ne demek?",
            "Buzdolabının su filtresini ne sıklıkla değiştirmeliyim?", "Kasko cam hasarını karşılıyor mu?",
        )) assertTrue(d.isAbout(q), q)
        for (q in listOf(
            "Everest ne kadar yüksek?", "Ay'a ilk ayak basan insan kimdir?", "Işık saniyede kaç kilometre yol alır?", "Fotosentez nasıl olur?",
            "Türkiye'nin en büyük gölü hangisi?", "Çayımı nasıl içerim?", "Kızımın adı ne?", "Neye alerjim vardı?", "Akşama ne pişireyim?",
            "Türk edebiyatının ilk romanı hangisi?", "Az önce ne sordum?", "Kızıma isim önerir misin?",
        )) assertFalse(d.isAbout(q), q)
    }

    @Test
    fun papersThatHaveNothingToDoWithItAreNoSource() = runTest {
        val d = papers()
        for (q in listOf("Muafiyeti kim ödüyor?", "Cam hasarları ne olur?", "Aylık kira ne kadar?")) assertTrue(d.isNear(q), q)
        for (q in listOf("Ay'a ilk ayak basan insan kimdir?", "Altının simgesi nedir?", "Everest ne kadar yüksek?", "Fotosentez nasıl olur?")) assertFalse(d.isNear(q), q)
        assertIs<Route.Chat>(Router.route("Ayşe Banu'dan uzun, Banu Ceren'den uzun. En kısa kim?"))
        for (q in listOf("Selam Rick. Everest nerede?", "Kitap okuyorum. Atatürk kimdir?", "Merhaba! En uzun nehir hangisi, Nil mi?")) assertIs<Route.Knowledge>(Router.route(q), q)

        val memory = InMemoryMemoryStore()
        val engine = Remembering("""{"sahneler":[{"ses":"Neil Armstrong."}]}""")
        val rick = Assistant(engine, DefaultTools.create(memory, documents = d), memory, generalKnowledge = { true })
        assertEquals(listOf("wiki_ara"), rick.ask("Ay'a ilk ayak basan insan kimdir?").toList().filterIsInstance<AssistantEvent.ToolCall>().map { it.name })
        assertTrue(engine.seen.first().content.contains(SystemPrompt.SOURCELESS_RULE), "it may answer from its own knowledge")
        assertTrue(engine.seen.none { it.role == Role.TOOL }, "and is not told about a missing library")
    }

    private class Remembering(val reply: String) : LlmEngine {
        override val id = "test"
        var seen: List<ChatMessage> = emptyList()
        override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> { seen = messages; return flowOf(reply) }
    }

    @Test
    fun theLeaseIsReadWithoutBeingToldTo() = runTest {
        val memory = InMemoryMemoryStore()
        val engine = Remembering("""{"sahneler":[{"ses":"Aylık kiran 24.500 lira.","gorsel":{"tip":"sayi","deger":"24.500","birim":"TL"}}]}""")
        val rick = Assistant(engine, DefaultTools.create(memory, documents = papers()), memory)
        val events = rick.ask("Aylık kiram ne kadar?").toList()
        // Only the documents: an encyclopedia's article on rent would only be in the way.
        assertEquals(listOf("belge_ara"), events.filterIsInstance<AssistantEvent.ToolCall>().map { it.name })
        assertTrue(engine.seen.any { it.role == Role.TOOL && "24.500" in it.content })
        val scene = events.filterIsInstance<AssistantEvent.SceneReady>().single().scene
        assertFalse(scene.downgraded || scene.kaynakYok)
    }

    @Test
    fun inTheMiddleOfATalkAShortQuestionStaysInTheTalk() = runTest {
        val memory = InMemoryMemoryStore()
        val engine = Remembering("""{"sahneler":[{"ses":"57 yaşındaydı."}]}""")
        val rick = Assistant(engine, DefaultTools.create(memory, documents = papers()), memory)
        val history = listOf(ChatMessage(Role.USER, "Atatürk kimdir?"), ChatMessage(Role.ASSISTANT, "{\"sahneler\":[{\"ses\":\"Cumhuriyetin kurucusu.\"}]}"))
        assertTrue(rick.ask("Peki kaç yaşında öldü?", history).toList().none { it is AssistantEvent.ToolCall })
        assertTrue(rick.ask("Malazgirt Savaşı hangi yılda yapıldı?", history).toList().any { it is AssistantEvent.ToolCall })
    }
}
