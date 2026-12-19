package io.github.ahmetdurmus1218.jarvis.core.workshop

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.random.Random

/** A platform's hidden WebView for checks (Android: an off-screen WebView; PC: WebView2 in a hidden window). */
interface BoxHost {
    /** Python's runtime is in the app (it is bundled; false only on a broken install). */
    fun pythonInstalled(): Boolean

    /**
     * Loads [html] as [WorkshopBox.PAGE], next to the runtime files, with [csp] as a real header, and sends
     * every bridge message to [onMessage] (from any thread).
     */
    suspend fun open(html: String, csp: String, onMessage: (String) -> Unit)

    /** Platforms may also pull this run's pending reports when the native bridge drops an event. */
    suspend fun openForChecks(html: String, csp: String, token: String, onMessage: (String) -> Unit) = open(html, csp, onMessage)

    /** Throws the view away: this also ends a program stuck in an endless loop. */
    suspend fun close()
}

/** The box itself could not start (Python's runtime failed to load on this device, no WebView, …). */
class BoxUnavailable(message: String) : Exception(message)

/** Runs a project's tests in the closed box: one page load per run, one run at a time. */
class BoxRunner(
    private val host: BoxHost,
    private val webTimeoutMs: Long = WEB_TIMEOUT_MS,
    private val pythonTimeoutMs: Long = PYTHON_TIMEOUT_MS,
) : CodeRunner {
    private val lock = Mutex()

    override fun available(language: CodeLanguage): Boolean = language == CodeLanguage.WEB || host.pythonInstalled()

    override suspend fun run(project: WorkshopProject): RunReport = lock.withLock {
        if (!available(project.language)) throw BoxUnavailable("Python çalışma ortamı bu kurulumda yok")
        val nonce = newNonce()
        val result = CompletableDeferred<WorkshopBox.Message>()
        val pageReady = CompletableDeferred<Unit>()
        val checksStarted = CompletableDeferred<Unit>()
        try {
            host.openForChecks(WorkshopBox.page(project, WorkshopBox.Mode.CHECK, nonce), WorkshopBox.csp(project.language), nonce) { text ->
                when (val m = WorkshopBox.parse(text, nonce)) {
                    is WorkshopBox.Message.Report, is WorkshopBox.Message.Unavailable -> result.complete(m)
                    WorkshopBox.Message.Ready -> pageReady.complete(Unit)
                    WorkshopBox.Message.CheckStarted -> checksStarted.complete(Unit)
                    else -> Unit
                }
            }
            val timeout = if (project.language == CodeLanguage.PYTHON) pythonTimeoutMs else webTimeoutMs
            when (val m = withTimeoutOrNull(timeout) { result.await() }) {
                is WorkshopBox.Message.Report -> m.report
                is WorkshopBox.Message.Unavailable -> throw BoxUnavailable(m.text)
                else -> RunReport(timedOut = true, testEnvironmentError = when {
                    checksStarted.isCompleted -> "Test başladı ama süre içinde rapor dönmedi"
                    pageReady.isCompleted -> "Test sayfası açıldı ama test raporu gelmedi"
                    else -> "Test penceresinden açılış yanıtı alınamadı"
                })
            }
        } finally {
            withContext(NonCancellable) { runCatching { host.close() } }
        }
    }

    companion object {
        const val WEB_TIMEOUT_MS = 60_000L
        const val PYTHON_TIMEOUT_MS = 150_000L

        fun newNonce(): String = Random.nextBytes(16).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
    }
}
