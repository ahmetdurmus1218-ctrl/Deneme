package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.memory.Fact
import io.github.ahmetdurmus1218.jarvis.core.memory.MemoryPick
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MemoryPickTest {
    private val facts = listOf(Fact(1, "Kullanıcının kızının adı Elif.", 0)) +
        (2L..200L).map { Fact(it, "Kullanıcının $it numaralı notu: market listesi.", 0) }

    @Test
    fun anOldFactAboutTheQuestionIsGivenToo() {
        val picked = MemoryPick.select(facts, "Kızımın adı neydi?", 30)
        assertEquals(30, picked.size)
        assertTrue(picked.any { it.id == 1L }, "said 199 facts ago, still found")
        assertEquals(200L, picked.last().id, "the newest stay, last")
    }

    @Test
    fun withoutAMatchTheNewestAreGiven() {
        val picked = MemoryPick.select(facts, "Merhaba", 30)
        assertEquals((171L..200L).toList(), picked.map { it.id })
    }

    @Test
    fun aSmallMemoryIsGivenWhole() {
        assertEquals(facts.take(5), MemoryPick.select(facts.take(5), "x", 30))
    }
}
