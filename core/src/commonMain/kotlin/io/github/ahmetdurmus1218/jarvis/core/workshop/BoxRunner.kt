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
        val all = whoIsStuck(project, runOnce(project, -1))
        isolate(project, all) { i -> runOnce(project, i) }
    }

    /**
     * No report and the checks never started: a program that loops while it loads looks exactly like a broken test
     * window. A tiny program that surely works is run in the same window: when it passes, the window is fine and the
     * user's program is the one that hangs (it then goes to the fix round, and a change that hangs is undone).
     */
    private suspend fun whoIsStuck(project: WorkshopProject, r: RunReport): RunReport {
        if (!r.timedOut || r.testEnvironmentError == null) return r
        val control = try {
            runOnce(controlProgram(project.language), -1)
        } catch (_: BoxUnavailable) {
            return r
        }
        if (!control.ok) return r
        // The page never even answered: the window may just have failed to open that once, so the program gets a second go.
        if (r.testEnvironmentError == NO_START) {
            val again = runOnce(project, -1)
            if (again.testEnvironmentError == null) return again
        }
        return RunReport(timedOut = true, errors = listOf(HUNG_LOADING))
    }

    private suspend fun runOnce(project: WorkshopProject, only: Int): RunReport {
        val nonce = newNonce()
        val result = CompletableDeferred<WorkshopBox.Message>()
        val pageReady = CompletableDeferred<Unit>()
        val checksStarted = CompletableDeferred<Unit>()
        try {
            host.openForChecks(WorkshopBox.page(project, WorkshopBox.Mode.CHECK, nonce, only), WorkshopBox.csp(project.language), nonce) { text ->
                when (val m = WorkshopBox.parse(text, nonce)) {
                    is WorkshopBox.Message.Report, is WorkshopBox.Message.Unavailable -> result.complete(m)
                    WorkshopBox.Message.Ready -> pageReady.complete(Unit)
                    WorkshopBox.Message.CheckStarted -> checksStarted.complete(Unit)
                    else -> Unit
                }
            }
            val timeout = if (project.language == CodeLanguage.PYTHON) pythonTimeoutMs else webTimeoutMs
            return when (val m = withTimeoutOrNull(timeout) { result.await() }) {
                is WorkshopBox.Message.Report -> m.report
                is WorkshopBox.Message.Unavailable -> throw BoxUnavailable(m.text)
                // Checks that started and never ended mean the program (or a test) hangs the page: that is the
                // program's problem, for the fix round, not a broken test window.
                else -> if (checksStarted.isCompleted) RunReport(timedOut = true, errors = listOf(HUNG)) else RunReport(timedOut = true, testEnvironmentError = when {
                    pageReady.isCompleted -> NO_REPORT
                    else -> NO_START
                })
            }
        } finally {
            withContext(NonCancellable) { runCatching { host.close() } }
        }
    }

    companion object {
        /** At most this many failed tests are run again, each on a fresh page. */
        const val MAX_ISOLATED = 10

        /**
         * Web tests run one after another in one page, so one that starts a game leaves the next one a running
         * game. Each failed test is run again alone on a freshly loaded page: what it shows there is its result
         * (the program always starts fresh for its user). The first run's errors are kept.
         */
        suspend fun isolate(project: WorkshopProject, all: RunReport, alone: suspend (Int) -> RunReport): RunReport {
            if (project.language != CodeLanguage.WEB || all.timedOut || all.testIssues.isNotEmpty() || all.tests.size < 2 || all.failed == 0) return all
            val tests = all.tests.toMutableList()
            var tried = 0
            for (i in tests.indices) {
                if (tests[i].passed || tests[i].incompatible) continue
                if (tried++ >= MAX_ISOLATED) break
                val one = try {
                    alone(i)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    continue
                }
                val t = one.tests.singleOrNull() ?: continue
                if (one.timedOut || t.name != tests[i].name) continue
                tests[i] = t
            }
            return all.copy(tests = tests)
        }

        const val HUNG = "Testler başladı ama bitmedi: program ya da bir test sayfayı donduruyor (bitmeyen döngü ya da bekleme) ya da sayfayı yeniden yüklüyor"

        const val NO_REPORT = "Test sayfası açıldı ama test raporu gelmedi"
        const val NO_START = "Test penceresinden açılış yanıtı alınamadı"

        const val HUNG_LOADING = "Program açılırken takıldı ve testler hiç başlayamadı: açılışta çalışan kodda bitmeyen bir döngü (while/for) ya da bitmeyen bir bekleme var"

        /** The smallest program with a passing test, to see whether the test window itself works. */
        fun controlProgram(language: CodeLanguage): WorkshopProject = WorkshopProject(
            id = "rick-control", title = "Rick", request = "", language = language,
            files = if (language == CodeLanguage.PYTHON) listOf(CodeFile("main.py", "a = 1\n"), CodeFile("tests.py", "def test_ok():\n    assert 1 == 1\n"))
            else listOf(CodeFile("index.html", "<!doctype html><html><body></body></html>"), CodeFile("tests.js", "test('ok', () => expect(1).toBe(1));")),
        )

        const val WEB_TIMEOUT_MS = 60_000L
        const val PYTHON_TIMEOUT_MS = 150_000L

        fun newNonce(): String = Random.nextBytes(16).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
    }
}
