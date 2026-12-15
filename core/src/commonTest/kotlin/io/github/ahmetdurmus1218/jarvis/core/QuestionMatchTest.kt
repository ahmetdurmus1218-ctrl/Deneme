package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore
import io.github.ahmetdurmus1218.jarvis.core.learning.Learning
import io.github.ahmetdurmus1218.jarvis.core.learning.QuestionMatch
import io.github.ahmetdurmus1218.jarvis.core.learning.QuestionMatch.Asks
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QuestionMatchTest {
    private class MemStore : TextStore {
        val m = mutableMapOf<String, String>()
        override fun read(name: String) = m[name]
        override fun write(name: String, text: String) { m[name] = text }
    }

    @Test
    fun whatIsAskedIsSeparatedFromTheSubject() {
        val s = QuestionMatch.shape("Türkiye'nin başkenti hangi şehir?")
        assertEquals(setOf(Asks.PLACE), s.asks)
        assertEquals(setOf("turki", "baske"), s.subject)
        assertEquals(setOf(Asks.TIME), QuestionMatch.shape("Cumhuriyet kaç yılında ilan edildi").asks)
        assertEquals(setOf(Asks.NUMBER), QuestionMatch.shape("Manisa'nın nüfusu ne kadar").asks)
        assertEquals(setOf(Asks.PERSON), QuestionMatch.shape("Nutuk'u kim yazdı").asks)
        assertEquals(setOf(Asks.WHY), QuestionMatch.shape("Gökyüzü neden mavi").asks)
        assertEquals(setOf(Asks.WHAT), QuestionMatch.shape("En sevdiğim renk ne?").asks)
        assertTrue(QuestionMatch.shape("En yüksek dağ hangisi").asks.isEmpty(), "'hangisi' says nothing about the kind")
    }

    @Test
    fun aRewordedQuestionGetsTheCorrection() {
        val l = Learning(MemStore())
        l.correct("Türkiye'nin başkenti neresi?", "İstanbul.", "Ankara")
        assertEquals("Ankara", l.exactCorrection("Türkiyenin başkenti hangi şehir")?.correction)
        assertEquals("Ankara", l.exactCorrection("türkiye'nin başkenti nerede")?.correction)
        l.correct("Türkiye'nin en yüksek dağı?", "Erciyes", "Ağrı Dağı")
        assertEquals("Ağrı Dağı", l.exactCorrection("Türkiye'nin en yüksek dağı hangisi")?.correction)
    }

    @Test
    fun theSameSubjectAskedSomethingElseDoesNot() {
        val l = Learning(MemStore())
        l.correct("Ankara kimdir?", "Bir şehir.", "Bir kişi değil, bir şehir")
        assertNull(l.exactCorrection("Ankara nerede"), "a place question is not the person lesson")
        l.correct("Manisa'nın nüfusu kaç?", "1 milyon.", "1.475.716")
        assertNull(l.exactCorrection("Manisa'nın nüfusu ne zaman arttı"))
        assertTrue(l.relevantLessons("Manisa nerede").isEmpty(), "a how-many lesson is no hint for a where question")
        assertEquals("1.475.716", l.relevantLessons("Manisa nüfusu ne kadar")[0].correction)
    }

    @Test
    fun moreSubjectInTheQuestionIsAnotherQuestion() {
        val l = Learning(MemStore())
        l.correct("Türkiye'nin başkenti neresi?", "İstanbul.", "Ankara")
        assertNull(l.exactCorrection("Türkiye'nin eski başkenti neresi"), "the old capital is another question")
        assertNull(l.exactCorrection("Fransa'nın başkenti neresi"))
    }

    @Test
    fun theBestAndThenTheNewestLessonWins() {
        var t = 0L
        val l = Learning(MemStore()) { ++t }
        l.correct("Türkiye'nin en kalabalık şehri hangisi", "Ankara", "İstanbul")
        l.correct("Türkiye'nin en kalabalık şehri", "Ankara", "İstanbul, 15 milyonu aşkın nüfusla")
        assertEquals("İstanbul, 15 milyonu aşkın nüfusla", l.exactCorrection("Türkiye'nin en kalabalık şehri hangisi")?.correction)
    }
}
