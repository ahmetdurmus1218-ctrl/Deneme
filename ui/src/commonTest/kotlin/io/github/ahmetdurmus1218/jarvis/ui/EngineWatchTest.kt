package io.github.ahmetdurmus1218.jarvis.ui

import io.github.ahmetdurmus1218.jarvis.core.studio.ImageTo3D
import io.github.ahmetdurmus1218.jarvis.core.studio.Studio
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.PictureMaker
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.PicturePipeline
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.PictureProgress
import io.github.ahmetdurmus1218.jarvis.ui.studio.EngineWatch
import io.github.ahmetdurmus1218.jarvis.ui.studio.PreferredPictureModel
import io.github.ahmetdurmus1218.jarvis.ui.studio.StudioModel
import io.github.ahmetdurmus1218.jarvis.ui.studio.watched
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** D82: a long picture shows its steps and a first look, and "Durdur" really stops the engine. */
class EngineWatchTest {
    /** An engine that walks through its phases as it is polled. */
    private class FakeWatch(private val script: List<EngineWatch.State>) : EngineWatch {
        var polls = 0
        var cancels = 0
        override fun state(): EngineWatch.State = script[minOf(polls++, script.lastIndex)]
        override fun preview(): ImageTo3D.Pixels = ImageTo3D.Pixels(1, 1, intArrayOf(7))
        override fun cancel() { cancels++ }
    }

    private fun st(phase: EngineWatch.Phase, done: Int = 0, total: Int = 0, version: Int = 0) = EngineWatch.State(phase, done, total, version)

    @Test
    fun aDrawingShowsItsStepsAndFirstLookAndIsNotStoppedWhenItFinishes() = runTest {
        val watch = FakeWatch(
            listOf(
                st(EngineWatch.Phase.LOADING, 3, 10), st(EngineWatch.Phase.READING),
                st(EngineWatch.Phase.SAMPLING, 0, 8), st(EngineWatch.Phase.SAMPLING, 2, 8, version = 1),
                st(EngineWatch.Phase.DECODING, 8, 8, version = 1),
            ),
        )
        val reported = MutableStateFlow<List<PictureProgress>>(emptyList())
        val out = watched(watch, { p -> reported.update { it + p } }, { p -> byteArrayOf(p.argb[0].toByte()) }) {
            withContext(Dispatchers.Default) { delay(2_800) }
            "picture"
        }
        assertEquals("picture", out)
        assertEquals(0, watch.cancels, "a finished drawing is never stopped")
        val seen = reported.value
        val stages = seen.map { it.stage }.distinct()
        assertEquals(
            listOf(PicturePipeline.Stage.LOADING, PicturePipeline.Stage.READING, PicturePipeline.Stage.DRAWING, PicturePipeline.Stage.FINISHING),
            stages,
        )
        val step = seen.first { it.stage == PicturePipeline.Stage.DRAWING && it.step == 2 }
        assertContentEquals(byteArrayOf(7), step.preview, "the first look comes with the step that made it")
        assertTrue(step.text().startsWith("Resmi çiziyorum · adım 2/8"), step.text())
    }

    @Test
    fun stoppingTheCallerStopsTheEngine() = runTest {
        val stopped = CompletableDeferred<Unit>()
        val watch = object : EngineWatch {
            var cancels = 0
            override fun state() = EngineWatch.State(EngineWatch.Phase.SAMPLING, 1, 8, 0)
            override fun preview(): ImageTo3D.Pixels? = null
            override fun cancel() { cancels++; stopped.complete(Unit) }
        }
        val drawing = async(Dispatchers.Default) {
            watched(watch, {}, { ByteArray(0) }) {
                // The engine keeps working until it is told to stop, like the native call.
                withContext(Dispatchers.Default) { withTimeout(10_000) { stopped.await() } }
                null
            }
        }
        withContext(Dispatchers.Default) { delay(700) }
        drawing.cancel()
        withContext(Dispatchers.Default) { withTimeout(5_000) { stopped.await() } }
        assertEquals(1, watch.cancels)
    }

    /** Many times and at every moment, also right at the start: the engine is told once, and never after a finished picture. */
    @Test
    fun aStopIsNeverLost() = runTest(timeout = kotlin.time.Duration.parse("60s")) {
        repeat(300) { round ->
            val stopped = CompletableDeferred<Unit>()
            val begun = CompletableDeferred<Unit>()
            val watch = object : EngineWatch {
                var cancels = 0
                override fun state() = EngineWatch.State(EngineWatch.Phase.SAMPLING, 1, 8, 0)
                override fun preview(): ImageTo3D.Pixels? = null
                override fun cancel() { cancels++; stopped.complete(Unit) }
            }
            val drawing = async(Dispatchers.Default) {
                watched(watch, {}, { ByteArray(0) }) { begun.complete(Unit); stopped.await(); null }
            }
            withContext(Dispatchers.Default) {
                begun.await()
                if (round % 3 == 1) delay(1)
                drawing.cancel()
                withTimeout(20_000) { stopped.await(); drawing.join() }
            }
            assertEquals(1, watch.cancels, "round $round")
            watched(watch, {}, { ByteArray(0) }) { 1 }
            assertEquals(1, watch.cancels, "a finished picture is not stopped, round $round")
        }
    }

    @Test
    fun theUserPicksTheQuickModelWhenTheBestOneIsSlow() = runTest {
        class M(override val slow: Boolean, val bytes: ByteArray) : PictureModel {
            override val group = "g"
            override fun ready() = true
            override val maker = PictureMaker { _, _, _ -> bytes }
        }
        val best = M(slow = true, byteArrayOf(9))
        val quick = M(slow = false, byteArrayOf(1))
        val both = PreferredPictureModel(listOf(best, quick))
        assertTrue(both.quickChoice)
        assertContentEquals(byteArrayOf(9), both.maker.make("x", 1) {}, "the best one by default")
        both.quick = true
        assertContentEquals(byteArrayOf(1), both.maker.make("x", 1) {})
        assertFalse(PreferredPictureModel(listOf(M(slow = false, byteArrayOf(9)), quick)).quickChoice, "nothing slow: no choice to offer")
    }

    @Test
    fun durdurStopsAPictureAndSaysSo() = runTest {
        val started = CompletableDeferred<Unit>()
        val maker = PictureMaker { _, _, _ -> started.complete(Unit); awaitCancellation() }
        val model = StudioModel(Studio(model = { null }, clock = { 0L }, pictures = { maker }))
        val result = async { model.draw("bir kedi çiz") }
        started.await()
        assertTrue(model.busy.value)
        model.stop()
        val r = result.await()
        assertEquals(StudioModel.STOPPED, r.said)
        assertFalse(model.busy.value)
        assertEquals(StudioModel.STOPPED, model.history.value.last().said)
    }
}
