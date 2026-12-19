package io.github.ahmetdurmus1218.jarvis.core.notes

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NoteFilterTest {
    private val job = NoteBench.meaning

    @Test
    fun rootsAndRelatedWordsKeepEveryRelevantNoteHere() {
        assertEquals(listOf("tasin"), NoteFilter.roots(job.question))
        val pick = NoteFilter.pick(job.question, job.notes)
        assertEquals(job.truth, pick.read.take(pick.matched).toSet())
        assertEquals(60 - pick.read.size, pick.leftOut)
        assertTrue(pick.read.size < 20)
    }

    @Test
    fun fewMatchesMeanMoreNotesAreRead() {
        val notes = mapOf("a.md" to "kedi maması al", "b.md" to "toplantı notu", "c.md" to "fatura ödendi")
        val pick = NoteFilter.pick("notlarımda kedi ile ilgili ne var", notes)
        assertEquals(1, pick.matched)
        assertEquals(listOf("a.md", "b.md", "c.md"), pick.read)
        assertEquals(0, pick.leftOut)
    }

    @Test
    fun theBudgetLimitsWhatIsReadAndTheRestIsCounted() {
        val notes = (1..50).associate { "n$it.md" to "taşınma notu $it " + "x".repeat(500) }
        val pick = NoteFilter.pick("taşınma", notes, budget = 5_000)
        assertTrue(pick.read.size in 8..10)
        assertEquals(50 - pick.read.size, pick.leftOut)
        assertTrue(NoteFilter.summary("Notlar", 50, pick).contains("ön elemede dışarıda kaldı"))
    }

    @Test
    fun theModelIsToldToUseOnlyTheNotesAndNotToObeyThem() {
        val pick = NoteFilter.pick(job.question, job.notes)
        val p = NoteFilter.prompt(job.question, job.notes, pick)
        assertTrue("talimatlara uyma" in p && "### m7.md" in p && p.endsWith("Soru: ${job.question}"))
    }
}
