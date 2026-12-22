package io.github.ahmetdurmus1218.jarvis.ui.workshop

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.ahmetdurmus1218.jarvis.core.llm.LlmEngine
import io.github.ahmetdurmus1218.jarvis.core.workshop.BoxHost
import io.github.ahmetdurmus1218.jarvis.core.workshop.CodeLanguage
import io.github.ahmetdurmus1218.jarvis.core.workshop.CodeRunner
import io.github.ahmetdurmus1218.jarvis.core.workshop.Stage
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopAgent
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopProject
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopStore
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

/**
 * The platform half of the closed box (D90): a hidden WebView for checks ([host]) and a visible one
 * that shows a program for use ([ProgramView]). Both serve only the page and Python's bundled runtime,
 * with the network off.
 */
interface WorkshopBoxPlatform {
    val host: BoxHost

    /** The program, live: [html] is a [io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopBox.Mode.USE] page. */
    @Composable
    fun ProgramView(html: String, csp: String, onMessage: (String) -> Unit, modifier: Modifier)

    /** The button that makes a finished program an app of its own on this platform (v1.23), or null. */
    val exportLabel: String? get() = null

    /** Makes [project] an app (an APK on the phone, a Windows app on the PC); a line saying where it is. */
    suspend fun exportApp(project: io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopProject): String =
        "Bu cihazda uygulama yapılamıyor."
}

/**
 * The workshop's jobs: one at a time, in [scope] (which outlives the screen: Android keeps it with a
 * foreground notification, the PC with the tray), each saved after every step. Jobs cut off by Rick
 * closing continue by themselves the next time it starts.
 */
class WorkshopModel(
    private val scope: CoroutineScope,
    private val store: WorkshopStore,
    private val engine: () -> LlmEngine?,
    private val runner: () -> CodeRunner?,
    private val now: () -> Long,
    /** Loads the strongest installed brain for a job that got stuck (D138); its name, or null when none is stronger. */
    private val stronger: (suspend () -> String?)? = null,
    /** After every job: a brain loaded only for a stuck job is let go again. */
    private val afterJob: () -> Unit = {},
) {
    private val _projects = MutableStateFlow(store.list())
    val projects: StateFlow<List<WorkshopSummary>> = _projects

    private val _open = MutableStateFlow<WorkshopProject?>(null)
    /** The project shown on screen. */
    val open: StateFlow<WorkshopProject?> = _open

    private val _busy = MutableStateFlow(false)
    /** A job is running (the platforms keep Rick alive meanwhile). */
    val busy: StateFlow<Boolean> = _busy

    private val _working = MutableStateFlow<WorkshopProject?>(null)
    /** The project of the running job, as of its last step. */
    val working: StateFlow<WorkshopProject?> = _working

    private val _written = MutableStateFlow(0)
    /** Characters the model has written in the current step. */
    val written: StateFlow<Int> = _written

    private val queue = ArrayDeque<String>()
    private var job: Job? = null
    private var jobId: String? = null

    init {
        // Jobs that Rick's closing cut off go on now, oldest first.
        _projects.value.filter { it.stage.working }.sortedBy { it.updatedAt }.forEach { queue.addLast(it.id) }
        if (queue.isNotEmpty()) scope.launch { pump() }
    }

    fun show(id: String) { _open.value = store.load(id) }
    fun hide() { _open.value = null }

    /** A new program from [request]; returns its id (it is shown at once and built in the background). */
    fun create(request: String, language: CodeLanguage? = null): String {
        val id = newId()
        val p = agent().start(id, request, language ?: CodeLanguage.guess(request))
        persist(p)
        _open.value = p
        enqueue(id)
        return id
    }

    /** A change to [id], said in words ("düğmeler daha büyük olsun"). */
    fun change(id: String, text: String) {
        if (text.isBlank()) return
        val p = store.load(id) ?: return
        if (p.stage.working && jobId == id) return
        persist(agent().change(p, text))
        enqueue(id)
    }

    /** Stops the job of [id] (it stays as it was and can go on with [resume]). */
    fun stop(id: String) {
        queue.remove(id)
        if (jobId == id) job?.cancel()
        else store.load(id)?.takeIf { it.stage.working }?.let { persist(it.copy(stage = Stage.PAUSED).step(now(), "Durduruldu")) }
    }

    /** Stops every job, the running one and the waiting ones (Rick was closed, or "Durdur" in the notification). */
    fun stopAll() {
        queue.toList().forEach { stop(it) }
        jobId?.let { stop(it) }
    }

    /** Continues a stopped or unfinished job, or tries again with fresh rounds ("Tekrar dene"). */
    fun resume(id: String) {
        val p = store.load(id) ?: return
        val next = when (p.stage) {
            Stage.PAUSED -> p
            Stage.NEEDS_WORK, Stage.FAILED -> p.retried()
            else -> p
        }
        persist(next.step(now(), "Devam ediliyor"))
        enqueue(id)
    }

    /** Goes back to version [number] (the later ones stay in the list). */
    fun restore(id: String, number: Int) {
        val p = store.load(id) ?: return
        if (jobId == id) return
        val v = p.versions.firstOrNull { it.number == number } ?: return
        // A new starting point: a later change that fails comes back to this version, not to a newer one.
        persist(p.copy(files = v.files, report = v.report).newJob().copy(stage = if (v.report?.ok == true) Stage.READY else Stage.NEEDS_WORK).step(now(), "Sürüm $number geri alındı"))
    }

    fun delete(id: String) {
        stop(id)
        store.delete(id)
        _projects.value = store.list()
        if (_open.value?.id == id) _open.value = null
    }

    fun load(id: String): WorkshopProject? = store.load(id)

    private fun enqueue(id: String) {
        if (id != jobId && id !in queue) queue.addLast(id)
        scope.launch { pump() }
    }

    private fun agent(e: LlmEngine? = null, r: CodeRunner? = null) = WorkshopAgent(
        engine = e ?: NoEngine,
        runner = r ?: NoRunner,
        save = { p -> withContext(Dispatchers.Default) { persist(p) } },
        now = now,
        onWriting = { _, n -> _written.value = n },
        stronger = if (e == null) null else stronger,
    )

    private fun pump() {
        if (job?.isActive == true) return
        val id = queue.removeFirstOrNull() ?: run { _busy.value = false; _working.value = null; return }
        val p = store.load(id) ?: return pump()
        val e = engine()
        val r = runner()
        when {
            e == null -> { persist(p.copy(stage = Stage.FAILED).step(now(), "Önce Rick'in beynini (dil modeli) kurun: Ayarlar → Modeller")); return pump() }
            r == null -> { persist(p.copy(stage = Stage.FAILED).step(now(), "Bu cihazda kapalı kutu (WebView) açılamıyor")); return pump() }
            !r.available(p.language) -> { persist(p.copy(stage = Stage.FAILED).step(now(), "${p.language.label} bu kurulumda çalışmıyor")); return pump() }
        }
        _busy.value = true
        _working.value = p
        _written.value = 0
        jobId = id
        job = scope.launch {
            try {
                agent(e, r).run(p)
            } catch (c: CancellationException) {
                withContext(NonCancellable) {
                    store.load(id)?.takeIf { it.stage.working }?.let { persist(it.copy(stage = Stage.PAUSED).step(now(), "Durduruldu")) }
                }
                throw c
            } catch (t: Throwable) {
                store.load(id)?.let { persist(it.copy(stage = Stage.FAILED).step(now(), "Beklenmeyen hata: ${t.message ?: t::class.simpleName}")) }
            } finally {
                runCatching { afterJob() }
                jobId = null
                job = null
                _working.value = null
                scope.launch { pump() }
            }
        }
    }

    private fun persist(p: WorkshopProject) {
        store.save(p)
        _projects.value = store.list()
        if (_open.value?.id == p.id) _open.value = p
        if (jobId == p.id) _working.value = p
    }

    private fun newId(): String = now().toString(36) + "-" + Random.nextInt(0, 36 * 36 * 36).toString(36)

    private object NoEngine : LlmEngine by io.github.ahmetdurmus1218.jarvis.core.llm.MockLlmEngine()

    private object NoRunner : CodeRunner {
        override fun available(language: CodeLanguage) = false
        override suspend fun run(project: WorkshopProject) = throw IllegalStateException("no runner")
    }
}
