package io.github.ahmetdurmus1218.jarvis.ui.studio

import io.github.ahmetdurmus1218.jarvis.core.studio.ImageTo3D
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.PicturePipeline
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.PictureProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.time.TimeSource

/**
 * A native picture engine seen from outside while it draws (D82): what it is doing, a first look at the
 * picture, and a way to stop it. The platform polls its engine (stable-diffusion.cpp on the phone).
 */
interface EngineWatch {
    /** Phases as the engine reports them. */
    enum class Phase { IDLE, LOADING, READING, SAMPLING, DECODING }

    class State(val phase: Phase, val done: Int, val total: Int, val previewVersion: Int)

    fun state(): State
    /** The latest first look (a small picture from the half-drawn latents), or null. */
    fun preview(): ImageTo3D.Pixels?
    /** Asks the engine to stop at its next check; the draw then returns without a picture. */
    fun cancel()
}

/**
 * Runs a blocking [draw] while reporting the engine's progress every half second. When the caller is
 * cancelled ("Durdur", or the Studio closed) the engine is told to stop, so the phone's cores are freed
 * at once instead of after minutes.
 */
internal suspend fun <T> watched(
    watch: EngineWatch?,
    onProgress: (PictureProgress) -> Unit,
    jpeg: (ImageTo3D.Pixels) -> ByteArray,
    draw: suspend () -> T,
): T {
    if (watch == null) return draw()
    var finished = false
    return coroutineScope {
        // Waits for the caller to leave and does nothing else, so the stop is never behind a preview being read (D143). It is
        // started ATOMIC: a "Durdur" in the first instant, before it had begun, was not passed on and the engine drew on.
        @OptIn(ExperimentalCoroutinesApi::class, DelicateCoroutinesApi::class)
        val stopper = launch(Dispatchers.Default, CoroutineStart.ATOMIC) {
            try {
                awaitCancellation()
            } finally {
                if (!finished) runCatching { watch.cancel() }
            }
        }
        val poller = launch(Dispatchers.Default) {
            var version = -1
            var sampling: TimeSource.Monotonic.ValueTimeMark? = null
            var firstStep = 0
            while (isActive) {
                val s = runCatching { watch.state() }.getOrNull()
                if (s != null) {
                    var preview: ByteArray? = null
                    if (s.previewVersion != version) {
                        version = s.previewVersion
                        preview = runCatching { watch.preview()?.let(jpeg) }.getOrNull()
                    }
                    progressOf(s, preview, sampling, firstStep)?.let(onProgress)
                    if (s.phase == EngineWatch.Phase.SAMPLING && sampling == null) {
                        sampling = TimeSource.Monotonic.markNow()
                        firstStep = s.done
                    }
                }
                delay(POLL_MS)
            }
        }
        try {
            draw().also { finished = true }
        } catch (e: Throwable) {
            // A failed draw is over; one that was left (cancelled) may still be running, so the stopper tells the engine.
            if (e !is CancellationException) finished = true
            throw e
        } finally {
            poller.cancel()
            stopper.cancel()
        }
    }
}

/** The engine's state in the Studio's words; null for IDLE (nothing to say). */
internal fun progressOf(
    s: EngineWatch.State,
    preview: ByteArray?,
    sampling: TimeSource.Monotonic.ValueTimeMark?,
    firstStep: Int,
): PictureProgress? = when (s.phase) {
    EngineWatch.Phase.IDLE -> null
    EngineWatch.Phase.LOADING -> PictureProgress(PicturePipeline.Stage.LOADING, s.done, s.total, preview = preview)
    EngineWatch.Phase.READING -> PictureProgress(PicturePipeline.Stage.READING, preview = preview)
    EngineWatch.Phase.SAMPLING -> PictureProgress(
        PicturePipeline.Stage.DRAWING, s.done, s.total,
        secondsLeft = sampling?.let { PictureProgress.estimate(s.done - firstStep, s.total - firstStep, it.elapsedNow().inWholeMilliseconds) },
        preview = preview,
    )
    EngineWatch.Phase.DECODING -> PictureProgress(PicturePipeline.Stage.FINISHING, preview = preview)
}

private const val POLL_MS = 500L
