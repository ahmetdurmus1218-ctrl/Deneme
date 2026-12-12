package io.github.ahmetdurmus1218.jarvis.ui.studio

import io.github.ahmetdurmus1218.jarvis.core.studio.Studio
import io.github.ahmetdurmus1218.jarvis.core.studio.StudioScene
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The Studio's state for the whole app (D61): the drawing on the canvas, what was asked so far and
 * one step of undo. The chat ("güneş sistemini çiz") and the Studio's own box both draw through it,
 * so a drawing asked for by voice is there when the Studio tab opens.
 */
class StudioModel(private val studio: Studio) {
    /** One request and its result, newest last. */
    data class Entry(val request: String, val said: String, val how: Studio.How, val ms: Long)

    private val _scene = MutableStateFlow<StudioScene?>(null)
    val scene: StateFlow<StudioScene?> = _scene.asStateFlow()
    private val _history = MutableStateFlow<List<Entry>>(emptyList())
    val history: StateFlow<List<Entry>> = _history.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()
    /** What a long drawing (a picture) is doing now; null when idle. */
    val stage: StateFlow<String?> = studio.stage
    /** A rough look at the picture being drawn (D82); null when there is none. */
    val preview: StateFlow<ByteArray?> = studio.preview
    private var running: kotlinx.coroutines.Job? = null
    private val _stopping = MutableStateFlow(false)
    /** "Durdur" was pressed: the engine stops at the end of its current step (seconds on a phone). */
    val stopping: StateFlow<Boolean> = _stopping.asStateFlow()
    private val past = ArrayDeque<StudioScene?>()
    private val lock = Mutex()

    /** Draws or changes the drawing as [request] says; returns what to tell the user. */
    suspend fun draw(request: String): Studio.Result = run(request) { studio.draw(request, _scene.value) }

    /** Turns a photo (a sketch on paper, an object) into a drawing. */
    suspend fun fromImage(jpeg: ByteArray, hint: String = ""): Studio.Result =
        run(if (hint.isBlank()) "🖼 Görselden çiz" else "🖼 $hint") { studio.fromImage(jpeg, hint, _scene.value) }

    /** "Durdur" (D82): stops the drawing in progress; the engine frees the phone's cores at its next step. */
    fun stop() {
        val job = running ?: return
        _stopping.value = true
        job.cancel()
    }

    private suspend fun run(label: String, work: suspend () -> Studio.Result): Studio.Result = lock.withLock {
        _busy.value = true
        try {
            val r = try {
                kotlinx.coroutines.coroutineScope {
                    val job = async { work() }
                    running = job
                    job.await()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                // Only the drawing was stopped, not the caller: say so and carry on.
                if (!kotlinx.coroutines.currentCoroutineContext().isActive) throw e
                Studio.Result(null, STOPPED, Studio.How.NONE, 0)
            } finally {
                running = null
                _stopping.value = false
            }
            if (r.scene != null && r.scene != _scene.value) {
                past.addLast(_scene.value)
                if (past.size > UNDO) past.removeFirst()
                _scene.value = r.scene
            }
            _history.value = (_history.value + Entry(label, r.said, r.how, r.ms)).takeLast(HISTORY)
            r
        } finally {
            _busy.value = false
        }
    }

    fun canUndo(): Boolean = past.isNotEmpty()

    fun undo(): Boolean {
        if (past.isEmpty()) return false
        _scene.value = past.removeLast()
        return true
    }

    fun clear() {
        if (_scene.value != null) past.addLast(_scene.value)
        _scene.value = null
    }

    companion object {
        const val STOPPED = "Durdurdum efendim."
        private const val UNDO = 20
        private const val HISTORY = 30
    }
}
