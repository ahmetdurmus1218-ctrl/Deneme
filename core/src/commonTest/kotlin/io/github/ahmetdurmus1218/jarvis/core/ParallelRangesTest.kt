package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.net.ParallelRanges
import io.github.ahmetdurmus1218.jarvis.core.net.PieceProgress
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
        val plan = ParallelRanges(PieceProgress(5, 16), size = 100)
        val got = mutableListOf<Pair<Long, Long>>()
        val prefixes = mutableListOf<Long>()
        assertEquals(6, plan.pieces)
        plan.run(connections = 3, onProgress = { prefixes += it.prefix }) { s, e ->
            delay((100 - s) % 7) // finish out of order
            got += s to e
        }
        val sorted = got.sortedBy { it.first }
        assertEquals(5L, sorted.first().first)
        assertEquals(100L, sorted.last().second)
        sorted.zipWithNext().forEach { (a, b) -> assertEquals(a.second, b.first) }
        assertTrue(sorted.all { it.second - it.first <= 16 })
        assertEquals(6, got.size)
        assertEquals(100L, plan.progress.prefix)
        assertEquals(prefixes.sorted(), prefixes)
        assertEquals(100L, prefixes.last())
    }

    @Test
    fun aFailedPieceIsFetchedAgainByAnotherLane() = runTest {
        val plan = ParallelRanges(PieceProgress(0, 16), size = 64)
        var bad = 0
        val good = mutableListOf<Long>()
        plan.runLanes(
            lanes = listOf(
                { _, _ -> bad++; error("mirror down") },
                { s, _ -> delay(1); good += s },
            ),
            retryDelayMs = 1,
        )
        assertEquals(64L, plan.progress.prefix)
        assertEquals(listOf(0L, 16L, 32L, 48L), good.sorted())
        assertTrue(bad in 1..ParallelRanges.MAX_LANE_FAILURES, "$bad") // the broken mirror stopped, the other finished
    }

    @Test
    fun whenEveryLaneGivesUpTheFinishedPiecesAreKept() = runTest {
        val plan = ParallelRanges(PieceProgress(0, 16), size = 64)
        val e = assertFailsWith<IllegalStateException> {
            plan.run(connections = 2, retryDelayMs = 1) { s, _ ->
                if (s == 16L) error("connection dropped")
            }
        }
        assertEquals("connection dropped", e.message)
        assertEquals(16L, plan.progress.prefix)
        // Pieces after the gap are remembered, so they are not fetched again next time.
        assertEquals(setOf(32L, 48L), plan.progress.done)
        assertEquals(16L + 32L, plan.progress.completeBytes(64))
    }

    @Test
    fun aResumedRunSkipsFinishedPieces() = runTest {
        val plan = ParallelRanges(PieceProgress(16, 16, setOf(32L, 48L)), size = 70)
        val fetched = mutableListOf<Long>()
        plan.run(connections = 1) { s, _ -> fetched += s }
        assertEquals(listOf(16L, 64L), fetched)
        assertEquals(70L, plan.progress.prefix)
        assertEquals(emptySet(), plan.progress.done)
    }

    @Test
    fun aFatalErrorStopsAtOnce() = runTest {
        val plan = ParallelRanges(PieceProgress(0, 16), size = 64)
        var calls = 0
        assertFailsWith<IllegalArgumentException> {
            plan.run(connections = 1, fatal = { it is IllegalArgumentException }) { _, _ ->
                calls++; throw IllegalArgumentException("wrong file")
            }
        }
        assertEquals(1, calls)
    }

    @Test
    fun nothingLeftMeansNothingToFetch() = runTest {
        val plan = ParallelRanges(PieceProgress(50, 16), size = 50)
        plan.run { _, _ -> error("must not be called") }
        assertEquals(0, plan.pieces)
        assertEquals(50L, plan.progress.prefix)
    }

    @Test
    fun oneConnectionFetchesInOrder() = runTest {
        val plan = ParallelRanges(PieceProgress(0, 16), size = 40)
        val starts = mutableListOf<Long>()
        plan.run(connections = 1) { s, _ -> starts += s }
        assertEquals(listOf(0L, 16L, 32L), starts)
    }

    @Test
    fun progressSurvivesBeingWrittenDown() {
        val p = PieceProgress(32, 16, setOf(64L, 96L))
        assertEquals(p, PieceProgress.decode(p.encode()))
        assertEquals(PieceProgress(32, 16), PieceProgress.decode(PieceProgress(32, 16).encode()))
        // 1.6.1 wrote only the prefix.
        assertEquals(PieceProgress(500, ParallelRanges.CHUNK_BYTES), PieceProgress.decode("500"))
        assertNull(PieceProgress.decode("x|y|z"))
        assertNull(PieceProgress.decode(null))
    }

    @Test
    fun lanesAreSharedBetweenMirrors() {
        assertEquals(ParallelRanges.CONNECTIONS, ParallelRanges.lanesPerSource(1))
        assertEquals(2, ParallelRanges.lanesPerSource(4))
        assertEquals(1, ParallelRanges.lanesPerSource(7))
        assertEquals(0, ParallelRanges.lanesPerSource(0))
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
