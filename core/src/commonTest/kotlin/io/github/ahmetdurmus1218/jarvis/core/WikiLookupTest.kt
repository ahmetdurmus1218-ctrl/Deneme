package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.assistant.Assistant
import io.github.ahmetdurmus1218.jarvis.core.assistant.AssistantEvent
import io.github.ahmetdurmus1218.jarvis.core.assistant.DefaultTools
import io.github.ahmetdurmus1218.jarvis.core.assistant.ToolTalk
import io.github.ahmetdurmus1218.jarvis.core.knowledge.DocumentIndex
import io.github.ahmetdurmus1218.jarvis.core.knowledge.WikiFinder
import io.github.ahmetdurmus1218.jarvis.core.knowledge.WikiHit
import io.github.ahmetdurmus1218.jarvis.core.knowledge.WikiQuestion
import io.github.ahmetdurmus1218.jarvis.core.knowledge.Wikipedia
import io.github.ahmetdurmus1218.jarvis.core.knowledge.ZimBackend
import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.GenerationConfig
import io.github.ahmetdurmus1218.jarvis.core.llm.LlmEngine
import io.github.ahmetdurmus1218.jarvis.core.llm.Role
import io.github.ahmetdurmus1218.jarvis.core.memory.InMemoryMemoryStore
import io.github.ahmetdurmus1218.jarvis.core.prompt.SystemPrompt
import io.github.ahmetdurmus1218.jarvis.core.scene.Sahne
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** D143: the encyclopedia is asked for the page and the line that answer, and Rick answers itself when it has neither. */
class WikiLookupTest {
    /** Like Kiwix: a text search finds only pages with every word, a title search by the beginnings of the title's words. */
    private class Zim(vararg pages: Pair<String, String>) : ZimBackend {
        val pages = pages.toMap()
        private fun words(s: String) = Turkish.normalize(s).split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
        override fun isReady() = true
        override suspend fun titleSearch(query: String, limit: Int) =
            pages.keys.filter { t -> words(query).all { q -> words(t).any { it.startsWith(q) } } }.map { WikiHit(it, it.replace(' ', '_')) }.take(limit)
        override suspend fun fullTextSearch(query: String, limit: Int) =
            pages.filter { (t, text) -> words(query).all { q -> q in words("$t $text") } }.keys.map { WikiHit(it, it.replace(' ', '_')) }.take(limit)
        override suspend fun article(path: String) = path.replace('_', ' ').let { t -> pages[t]?.let { "<html><body>$it</body></html>" to t } }
    }

    private val filler = (1..60).joinToString("") { "<p>Bu paragraf $it numaralıdır ve kentin parkları ile caddeleri üzerine uzun uzun, sorulanla ilgisi olmayan şeyler anlatır.</p>" }
    private val zim = Zim(
        "2007-08 Süper Lig" to "<p>Ankara takımları o zaman ligde başkent derbisi oynadı; şampiyon ne oldu, hepsi burada.</p>",
        "Ankara" to "<p>Ankara, Türkiye'nin bir kentidir. Türkiye buradan yönetilir.</p>$filler<h2>Tarih</h2><p>Ankara 13 Ekim 1923 günü başkent oldu.</p>$filler",
        "II. Dünya Savaşı" to "<p>II. Dünya Savaşı 1 Eylül 1939'da başladı ve 2 Eylül 1945'te bitti. İkinci büyük savaştır.</p>",
        "Başkent" to "<p>Başkent, bir ülkenin yönetildiği kenttir. Dünya üzerinde her ülkenin bir başkenti vardır; roman yazarları da oralarda oturur.</p>",
        "Everest Dağı" to "<p>Everest Dağı, Himalayalar'dadır.</p>$filler<p>Everest'in yüksekliği 8.849 metredir.</p>",
    )

    @Test
    fun namesAndWordsAreReadOutOfTheQuestion() {
        assertEquals(listOf("Mona Lisa"), WikiQuestion("Mona Lisa'yı kim çizdi?").names)
        assertEquals(listOf("15 Temmuz Şehitler Köprüsü"), WikiQuestion("15 Temmuz Şehitler Köprüsü ne zaman açıldı?").names)
        assertEquals(listOf("DNA"), WikiQuestion("DNA'nın yapısını kimler keşfetti?").names)
        assertEquals(emptyList(), WikiQuestion("Fotosentez nasıl olur?").names, "a sentence always begins with a capital")
        assertEquals(listOf("Ankara", "başkent"), WikiQuestion("Ankara ne zaman başkent oldu?").words)
        assertTrue("Atatürk" in WikiQuestion("Atatürk Samsun'a ne zaman çıktı?").titleSearches, "two names side by side are also looked up apart")
    }

    @Test
    fun theLineThatAnswersIsFoundDeepInTheRightPage() = runTest {
        val found = Wikipedia(zim).lookUp("Ankara ne zaman başkent oldu?")
        assertEquals("Ankara", found.lead?.title)
        assertTrue("13 Ekim 1923" in found.passages.first().text, found.passages.first().text)
        assertTrue(Wikipedia(zim).lookUp("Everest ne kadar yüksek?").let { f -> f.lead?.title == "Everest Dağı" && f.passages.any { "8.849" in it.text } })
        assertTrue(found.passages.sumOf { it.text.length } + found.lead!!.text.length <= WikiFinder.TOTAL_CHARS, "less to read than before")
        assertTrue(Wikipedia(zim).lookUp("Zorvanya nerede?").hits.isEmpty())
    }

    @Test
    fun writtenNumbersAreFoundUnderTheirRomanOnes() = runTest {
        assertEquals("II. Dünya Savaşı", Wikipedia(zim).lookUp("İkinci Dünya Savaşı ne zaman bitti?").lead?.title)
    }

    /** The real library: "ANKARA" and "Ankara" are one page and took two places. */
    @Test
    fun theSamePageUnderTwoNamesIsReadOnce() = runTest {
        val twice = object : ZimBackend {
            override fun isReady() = true
            override suspend fun titleSearch(query: String, limit: Int) = zim.titleSearch(query, limit).flatMap { listOf(it.copy(title = it.title.uppercase(), path = "again:" + it.path), it) }
            override suspend fun fullTextSearch(query: String, limit: Int) = zim.fullTextSearch(query, limit)
            override suspend fun article(path: String) = zim.article(path.removePrefix("again:"))
        }
        val found = Wikipedia(twice).lookUp("Ankara ne zaman başkent oldu?")
        assertEquals(found.hits.map { it.title }.distinct(), found.hits.map { it.title })
        assertEquals(found.passages.map { it.text }.distinct(), found.passages.map { it.text })
        assertTrue("13 Ekim 1923" in found.passages.first().text)
    }

    /** The real library (exam, "wwii"): other pages spoke more often of "İkinci Dünya Savaşı" than the page "II. Dünya Savaşı" itself. */
    @Test
    fun theNumberedPageLeadsAndItsLineAboutTheEndIsRead() = runTest {
        val library = Zim(
            "Dünya Savaşı filmleri" to "<p>İkinci Dünya Savaşı filmleri, İkinci Dünya Savaşı üzerine çekilen filmlerdir. Bu filmlerin çekimi 1950'de bitti.</p>",
            "II. Dünya Savaşı" to "<p>II. Dünya Savaşı küresel bir savaştır. İkinci büyük savaştır.</p>$filler<p>Savaşın bitiş tarihi 2 Eylül 1945 olarak kabul edilir.</p>$filler",
        )
        val found = Wikipedia(library).lookUp("İkinci Dünya Savaşı ne zaman bitti?")
        assertEquals("II. Dünya Savaşı", found.lead?.title)
        assertTrue(found.passages.any { "2 Eylül 1945" in it.text }, found.passages.joinToString { it.title })
    }

    @Test
    fun aNameThatStandsNowhereIsSaidToBeUnknown() = runTest {
        val wiki = Wikipedia(zim)
        assertEquals(listOf("Zorvanya"), wiki.unknownIn("Zorvanya'nın başkenti neresi?"))
        val found = wiki.lookUp("Zorvanya'nın başkenti neresi?")
        assertTrue(found.hits.isEmpty() && found.unknown == listOf("Zorvanya"), "a page about capitals does not answer it")
        assertEquals(emptyList(), wiki.unknownIn("Ankara ne zaman başkent oldu?"))
        assertEquals("Everest Dağı", wiki.lookUp("Everest ne kadar yükseklii?").lead?.title, "a slip of the finger is only left out")
        assertEquals(emptyList(), Wikipedia(Zim("Burn" to "<p>A burn is an injury.</p>")).unknownIn("Zorvanya nerede?"), "a library that knows nothing of Türkiye proves nothing")

        val engine = Script("""{"sahneler":[{"ses":"Zorvanya diye bir ülke bulamadım."}]}""")
        val events = rick(engine).ask("Zorvanya'nın başkenti neresi?").toList()
        assertEquals("Zorvanya diye bir ülke bulamadım.", events.filterIsInstance<AssistantEvent.Completed>().single().reply.scenes.single().sahne.ses)
        assertTrue(SystemPrompt.unknownRule(listOf("Zorvanya")) in engine.asked.single().first().content)
    }

    @Test
    fun piecesKeepTheirHeadingAndStayShort() {
        val pieces = WikiFinder.split("Giriş cümlesi burada duruyor.\n## Tarih\n" + "Bir cümle daha yazıldı. ".repeat(80))
        assertTrue(pieces.size > 2 && pieces.drop(1).all { it.startsWith("Tarih: ") })
        assertTrue(pieces.all { it.length <= WikiFinder.PIECE_CHARS + 20 })
    }

    @Test
    fun notFindingIsRecognisedAndAnAnswerIsNot() {
        for (s in listOf(
            "İstiklal Marşı'nın kim tarafından yazıldığını bulamadım. Belki başka bir yerden bakabiliriz?", "Anladım, bu bilgi ne bir araçta ne de belgelerde yok.",
            "İstanbul'un fethini kimin yaptığına dair elimde spesifik bir bilgi yok.", "Hmm, sanki bu bilgi elimde yok gibi.",
            "Tuz Gölü'nün hangi illerin arasında kaldığı bilgisine ulaşamadım.", "Kaynaklarda bu konuda bir şey yer almıyor.",
            "Altınla ilgili birkaç farklı bilgi buldum ama doğrudan bir simge belirtmiyor. Antik Mısır'da altının özel bir anlamı varmış.",
            "Türkiye'nin en uzun nehri hakkında bilgi buldum. Ama çıkan sonuçlar nehirler yerine köprülerle ilgiliymiş.",
        )) assertTrue(ToolTalk.saysNotThere(Sahne(s)), s)
        for (s in listOf(
            "Ankara 1923'te başkent oldu.", "Dünyada bundan yüksek dağ yok.", "Penguenler Kuzey Kutbu'nda yaşamaz, orada hiç yoktur.", "Fleming, küfün bakterileri öldürdüğünü buldu.",
            "Kaynakçaya göre eser 1912'de yazıldı.", "Su 100 derecede kaynar.", "Einstein, Almanya'nın Ulm kentinde doğdu; kesin tarih 14 Mart 1879.",
        )) assertFalse(ToolTalk.saysNotThere(Sahne(s)), s)
    }

    private class Script(vararg replies: String) : LlmEngine {
        override val id = "test"
        private val left = ArrayDeque(replies.toList())
        val asked = mutableListOf<List<ChatMessage>>()
        var pieces = 0
        override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> = flow {
            asked += messages.toList()
            left.removeFirst().chunked(12).forEach { pieces++; emit(it); delay(5) }
        }
    }

    private fun rick(engine: LlmEngine, general: Boolean = true) = InMemoryMemoryStore().let { m -> Assistant(engine, DefaultTools.create(m, wiki = Wikipedia(zim)), m, generalKnowledge = { general }) }
    private val notThere = """{"sahneler":[{"ses":"Everest'i ilk kimin tırmandığını bulamadım."},{"ses":"Başka bir şey sorabilir misin?"}],"detay":"${"Uzun bir özür. ".repeat(40)}"}"""

    @Test
    fun whatTheLibraryDoesNotSayIsAnsweredWithTheBadge() = runTest {
        val engine = Script(notThere, """{"sahneler":[{"ses":"Everest'e ilk Edmund Hillary ile Tenzing Norgay çıktı."}]}""")
        val events = rick(engine).ask("Everest'e ilk kim tırmandı?").toList()
        val scenes = events.filterIsInstance<AssistantEvent.SceneReady>()
        assertEquals(listOf("Everest'e ilk Edmund Hillary ile Tenzing Norgay çıktı."), scenes.map { it.scene.sahne.ses }, "the apology is never shown or spoken")
        assertTrue(scenes.single().scene.kaynakYok, "marked as not from a source")
        assertEquals(1, events.filterIsInstance<AssistantEvent.Completed>().size)
        assertTrue(SystemPrompt.SOURCELESS_RULE in engine.asked[1].first().content)
        assertFalse(engine.asked[1].any { it.role == Role.TOOL }, "the pages without the answer are not read again")
        assertTrue(engine.pieces < notThere.length / 12, "the apology was not written to its end")
    }

    @Test
    fun withoutLeaveToGuessRickSaysSo() = runTest {
        val engine = Script(notThere)
        val done = rick(engine, general = false).ask("Everest'e ilk kim tırmandı?").toList().filterIsInstance<AssistantEvent.Completed>().single()
        assertTrue("bulamadım" in done.reply.scenes.first().sahne.ses)
    }

    @Test
    fun theUsersOwnThingsAreNeverGuessed() {
        for (q in listOf("Ev sahibimin adı neydi?", "Kiram ne kadar?", "Kaskomda muafiyet var mı?")) assertTrue(DocumentIndex.isOwn(q), q)
        assertFalse(DocumentIndex.isOwn("Everest ne kadar yüksek?"))
    }
}
