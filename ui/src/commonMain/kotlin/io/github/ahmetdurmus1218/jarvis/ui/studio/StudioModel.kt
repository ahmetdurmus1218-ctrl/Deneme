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
class StudioModel(
    private val studio: Studio,
    /**
     * Where the last drawing and a drawing in progress are kept (D92), so a picture is not lost when
     * Android ends Rick in the background; null: memory only (tests).
     */
    private val store: io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore? = null,
) {
    /** One request and its result, newest last. */
    data class Entry(val request: String, val said: String, val how: Studio.How, val ms: Long)

    private val _scene = MutableStateFlow<StudioScene?>(
        store?.let { st -> runCatching { st.read(LAST)?.takeIf { it.isNotBlank() }?.let(StudioScene::fromJson) }.getOrNull() },
    )
    private val _interrupted = MutableStateFlow(
        store?.let { st -> runCatching { st.read(PENDING)?.trim()?.takeIf { it.isNotEmpty() } }.getOrNull() },
    )
    /** A drawing that was cut off last time (Rick was closed while it ran): offered again, never redone by itself. */
    val interrupted: StateFlow<String?> = _interrupted.asStateFlow()

    fun dismissInterrupted() {
        _interrupted.value = null
        runCatching { store?.write(PENDING, "") }
    }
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
    suspend fun draw(request: String, onStarted: () -> Unit = {}): Studio.Result = run(request, onStarted) { studio.draw(request, _scene.value) }

    /** Turns a photo (a sketch on paper, an object) into a drawing. */
    suspend fun fromImage(jpeg: ByteArray, hint: String = "", onStarted: () -> Unit = {}): Studio.Result =
        run(if (hint.isBlank()) "🖼 Görselden çiz" else "🖼 $hint", onStarted) { studio.fromImage(jpeg, hint, _scene.value) }

    /** "Durdur" (D82): stops the drawing in progress; the engine frees the phone's cores at its next step. */
    fun stop() {
        val job = running ?: return
        _stopping.value = true
        job.cancel()
    }

    private suspend fun run(label: String, onStarted: () -> Unit, work: suspend () -> Studio.Result): Studio.Result = lock.withLock {
        _busy.value = true
        _interrupted.value = null
        try {
            onStarted()
            // Written before the work and cleared after it: still there at the next start means it was cut off.
            if (!label.startsWith("🖼")) persist(PENDING, label)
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
            val made = r.scene
            if (made != null && made != _scene.value) {
                past.addLast(_scene.value)
                if (past.size > UNDO) past.removeFirst()
                _scene.value = made
                // Encoding and sealing an image/video can be large; never make the UI thread wait on it.
                persist(LAST) { made.toJson() }
            }
            _history.value = (_history.value + Entry(label, r.said, r.how, r.ms)).takeLast(HISTORY)
            r
        } finally {
            try { persist(PENDING, "") } finally { _busy.value = false }
        }
    }

    /** Reopen a saved drawing without discarding the current canvas. */
    fun select(scene: StudioScene) {
        if (_scene.value == scene || busy.value) return
        past.addLast(_scene.value)
        if (past.size > UNDO) past.removeFirst()
        _scene.value = scene
        saveScene()
    }

    fun canUndo(): Boolean = past.isNotEmpty()

    fun undo(): Boolean {
        if (busy.value || past.isEmpty()) return false
        _scene.value = past.removeLast()
        saveScene()
        return true
    }

    fun clear() {
        if (busy.value) return
        if (_scene.value != null) past.addLast(_scene.value)
        _scene.value = null
        saveScene()
    }

    private suspend fun persist(name: String, text: String) = persist(name) { text }
    private suspend fun persist(name: String, text: () -> String) {
        val target = store ?: return
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            runCatching { target.write(name, text()) }
        }
    }

    private fun saveScene() { runCatching { store?.write(LAST, _scene.value?.toJson() ?: "") } }

    companion object {
        const val STOPPED = "Durdurdum efendim."
        private const val UNDO = 20
        private const val HISTORY = 30
        const val LAST = "studio-last.json"
        const val PENDING = "studio-pending.txt"
    }
}
