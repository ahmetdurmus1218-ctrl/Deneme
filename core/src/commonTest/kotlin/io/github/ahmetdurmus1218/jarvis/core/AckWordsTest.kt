package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.assistant.AckWords
import io.github.ahmetdurmus1218.jarvis.core.assistant.Cannot
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class AckWordsTest {
    @Test
    fun theSameWordNeverComesTwiceInARow() {
        var before = AckWords.next()
        repeat(10) {
            val now = AckWords.next()
            assertNotEquals(before, now)
            before = now
        }
    }

    @Test
    fun theQuickWordsAreShortAndPromiseNothing() {
        for (w in AckWords.ALL) {
            assertTrue(w.split(' ').size <= 4, w)
            assertTrue("bakıyorum" in w.lowercase(), w)
            // "Yaptım", "tamam" or "açıyorum" would claim an outcome before the answer is known.
            assertFalse(listOf("yaptım", "tamam", "açıyorum", "gönderdim").any { it in w.lowercase() }, w)
            assertFalse(Cannot.isCannot(w), w)
        }
    }
}
