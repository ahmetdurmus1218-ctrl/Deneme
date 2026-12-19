package io.github.ahmetdurmus1218.jarvis.core.notes

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NoteBenchTest {
    @Test
    fun theScannerAloneIsScoredFullOnEveryJob() {
        for (job in NoteBench.jobs) {
            assertEquals(NoteBench.Score(job.truth.size, 0, 0), NoteBench.score(job, NoteBench.scannerAnswer(job)), job.name)
        }
    }

    @Test
    fun missesAndWrongReportsAreCountedApart() {
        val small = NoteBench.small
        assertEquals(NoteBench.Score(2, 2, 1), NoteBench.score(small, "eksik-3.md\neksik-14.md\nuydurma.md"))
        val c = NoteBench.meaning
        assertEquals(NoteBench.Score(1, 7, 1), NoteBench.score(c, "m1.md ve n3.md"))
    }

    @Test
    fun theLargeJobDoesNotFitAndTheScannerPromptIsSmall() {
        assertTrue(NoteBench.allNotesPrompt(NoteBench.large).encodeToByteArray().size > NoteBench.FITS_BYTES)
        assertTrue(NoteBench.allNotesPrompt(NoteBench.small).encodeToByteArray().size < NoteBench.FITS_BYTES)
        for (job in NoteBench.jobs) assertTrue(NoteBench.scannerPrompt(job).length < NoteBench.allNotesPrompt(job).length, job.name)
    }

    @Test
    fun theSetsAreTheSameEveryTime() {
        assertEquals(501, NoteBench.large.notes.size)
        assertEquals(60, NoteBench.meaning.notes.size)
    }
}
