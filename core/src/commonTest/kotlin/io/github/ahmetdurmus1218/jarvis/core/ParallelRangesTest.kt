package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.net.ParallelRanges
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ParallelRangesTest {

    @Test
    fun piecesCoverTheRestOfTheFileExactlyOnce() = runTest {
        val plan = ParallelRanges(from = 5, size = 100, chunk = 16)
        val got = mutableListOf<Pair<Long, Long>>()
        val prefixes = mutableListOf<Long>()
        plan.run(connections = 3, onPrefix = { prefixes += it }) { s, e ->
            delay((100 - s) % 7) // finish out of order
            got += s to e
        }
        val sorted = got.sortedBy { it.first }
        assertEquals(5L, sorted.first().first)
        assertEquals(100L, sorted.last().second)
        sorted.zipWithNext().forEach { (a, b) -> assertEquals(a.second, b.first) }
        assertTrue(sorted.all { it.second - it.first <= 16 })
        assertEquals(6, plan.pieces)
        assertEquals(100L, plan.prefix)
        // The gap-free part only grows, and ends at the file size.
        assertEquals(prefixes.sorted(), prefixes)
        assertEquals(100L, prefixes.last())
    }

    @Test
    fun afterAFailureThePrefixIsWhatIsSafeToKeep() = runTest {
        val plan = ParallelRanges(from = 0, size = 64, chunk = 16)
        val e = assertFailsWith<IllegalStateException> {
            plan.run(connections = 2) { s, _ ->
                if (s == 16L) { delay(5); error("connection dropped") }
            }
        }
        assertEquals("connection dropped", e.message)
        // Piece 0 is done; piece 1 failed, so nothing after 16 can be trusted (later pieces may have gaps).
        assertEquals(16L, plan.prefix)
    }

    @Test
    fun nothingLeftMeansNothingToFetch() = runTest {
        val plan = ParallelRanges(from = 50, size = 50, chunk = 16)
        plan.run { _, _ -> error("must not be called") }
        assertEquals(0, plan.pieces)
        assertEquals(50L, plan.prefix)
    }

    @Test
    fun oneConnectionFetchesInOrder() = runTest {
        val plan = ParallelRanges(from = 0, size = 40, chunk = 16)
        val starts = mutableListOf<Long>()
        plan.run(connections = 1) { s, _ -> starts += s }
        assertEquals(listOf(0L, 16L, 32L), starts)
    }

    @Test
    fun onlyBigFilesAreSplit() {
        assertFalse(ParallelRanges.worthIt(10L shl 20))
        assertTrue(ParallelRanges.worthIt(500L shl 20))
    }

    @Test
    fun contentRangeHeaders() {
        assertEquals(100L, ParallelRanges.contentRangeStart("bytes 100-199/1000"))
        assertEquals(1000L, ParallelRanges.contentRangeTotal("bytes 100-199/1000"))
        assertEquals(0L, ParallelRanges.contentRangeStart("bytes 0-15/*"))
        assertNull(ParallelRanges.contentRangeTotal("bytes 0-15/*"))
        assertNull(ParallelRanges.contentRangeStart("items 1-2/3"))
        assertNull(ParallelRanges.contentRangeStart(null))
    }
}
