package io.github.ahmetdurmus1218.jarvis.core.workshop

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The code workshop (v1.21, D90): the user says what program they want, Rick writes it, runs it in a
 * closed box (a WebView with no network), reads the errors and test results, fixes, and hands over a
 * working program. Two kinds of program run in that box on the phone and the PC alike: web pages
 * (HTML/CSS/JavaScript) and Python (Pyodide, CPython compiled to WebAssembly).
 *
 * Everything here is plain data and logic; no network code (the :core rule).
 */
@Serializable
enum class CodeLanguage(val label: String) {
    WEB("Web uygulaması"),
    PYTHON("Python");

    companion object {
        private val pythonWords = listOf(
            "python", "pandas", "numpy", "matplotlib", "veri analiz", "csv", "excel", "istatistik",
            "regresyon", "makine ogren", "tablo analiz", "hesaplama programi", "betik", "script",
        )

        /** Which kind of program fits the request: Python for data and calculations, else a web app. */
        fun guess(request: String): CodeLanguage {
            val t = normalize(request)
            return if (pythonWords.any { it in t }) PYTHON else WEB
        }

        fun normalize(s: String): String = s.lowercase()
            .replace('ç', 'c').replace('ğ', 'g').replace('ı', 'i').replace('ö', 'o').replace('ş', 's').replace('ü', 'u')
            .replace('İ', 'i')
    }
}

@Serializable
data class CodeFile(val path: String, val text: String)

@Serializable
data class TestResult(
    val name: String,
    val passed: Boolean,
    val message: String = "",
    /** The test did not make a valid observation (e.g. a matcher or operand was unsupported). */
    val incompatible: Boolean = false,
)

/** What one run in the closed box showed. */
@Serializable
data class RunReport(
    /** Uncaught errors and console errors, in order. */
    val errors: List<String> = emptyList(),
    val tests: List<TestResult> = emptyList(),
    /** What the program printed (Python) or logged (web), trimmed. */
    val output: String = "",
    val timedOut: Boolean = false,
    /** Problems found by reading the code (see [CodeSafety]), before it ran. */
    val checks: List<String> = emptyList(),
    /** What the box stopped while the program ran (an outside address, with the rule that stopped it). */
    val blocked: List<String> = emptyList(),
    val testEnvironmentError: String? = null,
    /** Failures confined to loading or registering tests, not errors reported by the app. */
    val testIssues: List<String> = emptyList(),
) {
    val passed: Int get() = tests.count { it.passed && !it.incompatible }
    val failed: Int get() = tests.size - passed
    val inconclusive: Int get() = testIssues.size + tests.count { it.incompatible }

    /** Prefer a test-file-only repair unless there is independent evidence of an app or sandbox problem. */
    fun repairTestsFirst(testFile: String): Boolean =
        errors.isEmpty() && blocked.isEmpty() && !timedOut && testEnvironmentError == null &&
            checks.all { it.startsWith("$testFile: ") || it.startsWith(CodeSafety.NO_TESTS) } &&
            // A button nobody listens to is the program's fault, however odd the test's numbers look (D143).
            tests.none { WorkshopBox.DEAD_CLICK in it.message || WorkshopBox.OFF_CLICK in it.message } &&
            (inconclusive > 0 || tests.isEmpty() || checks.isNotEmpty())

    /** Everything is fine: no error, no failed check, and at least one test, all passed. */
    val ok: Boolean get() = errors.isEmpty() && checks.isEmpty() && blocked.isEmpty() && !timedOut && testEnvironmentError == null && inconclusive == 0 && tests.isNotEmpty() && failed == 0

    /** The program tried to reach outside the box: it is never opened for the user (D90). */
    val leaves: Boolean get() = CodeSafety.leaves(checks) || blocked.any { "http:" in it || "https:" in it || "ws:" in it || "wss:" in it }

    /** Lower is better: used to keep the best version when the rounds run out. */
    val badness: Int get() = checks.size * 3 + blocked.size * 3 + errors.size * 2 + failed + inconclusive * 2 + (if (timedOut) 3 else 0) + (if (tests.isEmpty()) 2 else 0)

    /** The problems in words, for the fix prompt and the screen. */
    fun problems(): List<String> = buildList {
        checks.forEach { add("Kontrol: $it") }
        errors.forEach { add("Hata: $it") }
        blocked.forEach { add("Kapalı kutu engelledi: $it (internete ya da dışarıdaki bir dosyaya erişmeye çalıştı)") }
        testIssues.forEach { add("Test doğrulanamadı: $it") }
        tests.filter { !it.passed || it.incompatible }.forEach {
            add((if (it.incompatible) "Test doğrulanamadı: " else "Test kaldı: ") + it.name +
                if (it.message.isNotBlank()) " — ${it.message}" else "")
        }
        if (testEnvironmentError != null) add(testEnvironmentError)
        else if (timedOut) add("Test sonucu süre içinde gelmedi")
        if (!timedOut && testEnvironmentError == null && tests.isEmpty() && checks.none { it.startsWith(CodeSafety.NO_TESTS) }) add("Hiç test çalışmadı")
    }

    /** One short line for the screen: "12/12 test geçti" or what went wrong. */
    fun summary(): String = when {
        testEnvironmentError != null -> testEnvironmentError
        timedOut && tests.isEmpty() && errors.isNotEmpty() -> errors.first()
        inconclusive > 0 -> "$inconclusive test sorunu nedeniyle sonuç doğrulanamadı"
        ok -> "$passed/${tests.size} test geçti"
        tests.isNotEmpty() -> "$passed/${tests.size} test geçti" + (if (errors.isNotEmpty()) ", ${errors.size} hata" else "")
        errors.isNotEmpty() -> "${errors.size} hata"
        else -> problems().firstOrNull() ?: "Denenemedi"
    }
}

@Serializable
enum class Stage {
    /** Writing the files from the request (or a change to them). */
    WRITING,
    /** Running the program and its tests in the closed box. */
    CHECKING,
    /** Asking for fixes after a failed check. */
    FIXING,
    /** Done: every test passed. */
    READY,
    /** The rounds ran out: the best version is kept, with what is still wrong. */
    NEEDS_WORK,
    /** The user stopped it; [WorkshopAgent.run] continues from where it was. */
    PAUSED,
    /** Nothing usable came back (no brain, or no files at all). */
    FAILED,
    ;

    val working: Boolean get() = this == WRITING || this == CHECKING || this == FIXING
}

@Serializable
data class Step(val at: Long, val text: String)

/** A kept state of the program: every finished check makes one. */
@Serializable
data class Version(val number: Int, val note: String, val files: List<CodeFile>, val report: RunReport? = null)

@Serializable
data class WorkshopProject(
    val id: String,
    val title: String,
    /** What the user asked first. */
    val request: String,
    val language: CodeLanguage,
    val files: List<CodeFile> = emptyList(),
    val stage: Stage = Stage.WRITING,
    /** Fix rounds done in this job (a change request starts again at 0). */
    val round: Int = 0,
    val report: RunReport? = null,
    /** A change the user asked for and that is being made now (null: the first build). */
    val change: String? = null,
    /** Every change asked so far, oldest first. */
    val changes: List<String> = emptyList(),
    /** A stronger brain took this job over when the usual one got stuck (D138); it is asked only once per job. */
    val escalated: Boolean = false,
    /** The last fix round gave the files back unchanged; the next one is told so. */
    val sameAnswer: Boolean = false,
    /** Number of the last version made before this job; the ones after it are this job's own (null: saved before 1.26.11). */
    val jobStart: Int? = null,
    /** The working version a change started from: what comes back when the change never passes (null: it did not work then). */
    val base: Int? = null,
    val steps: List<Step> = emptyList(),
    val versions: List<Version> = emptyList(),
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
) {
    fun file(path: String): CodeFile? = files.firstOrNull { it.path == path }

    /** The file the program starts from. */
    val entry: String get() = if (language == CodeLanguage.PYTHON) "main.py" else "index.html"

    /** A draft or a file from a failed run is not a playable program. */
    val playable: Boolean get() = stage == Stage.READY && report?.ok == true && file(entry) != null

    val testFile: String get() = if (language == CodeLanguage.PYTHON) "tests.py" else "tests.js"

    /** The versions this job made. A project saved before 1.26.11 has no [jobStart]: the last ones with its note are used. */
    val jobVersions: List<Version> get() = jobStart?.let { from -> versions.filter { it.number > from } }
        ?: versions.takeLastWhile { it.note == note }

    /** What the versions of this job are called in the list. */
    val note: String get() = change ?: "İlk sürüm"

    /** The next version's number: the list is trimmed to [MAX_VERSIONS], so its length does not count them. */
    val nextNumber: Int get() = (versions.lastOrNull()?.number ?: 0) + 1

    /** Marks where a new job starts, so that its versions are never mixed with those of an earlier one. */
    fun newJob(): WorkshopProject = copy(
        round = 0, escalated = false, sameAnswer = false, jobStart = versions.lastOrNull()?.number ?: 0,
        base = if (report?.ok == true) versions.lastOrNull { it.files == files && it.report?.ok == true }?.number else null,
    )

    /** The change of this job has not been written yet (stopped, or the brain gave nothing): the files are still the old ones. */
    val changeUnwritten: Boolean get() = change != null && files.isNotEmpty() && jobVersions.isEmpty() && versions.lastOrNull()?.files == files

    /** "Tekrar dene": the same job with fresh rounds, from the step it needs. */
    fun retried(): WorkshopProject = copy(
        stage = if (files.isEmpty() || changeUnwritten) Stage.WRITING else Stage.CHECKING,
        round = 0, escalated = false, sameAnswer = false,
    )

    /** The working program from before this change, if there was one. */
    fun beforeChange(): Version? {
        if (change == null) return null
        val own = jobVersions
        val earlier = versions.dropLast(own.size)
        return earlier.lastOrNull { it.number == base && it.report?.ok == true } ?: earlier.lastOrNull { it.report?.ok == true }
    }

    /** The program without its tests (what is shown and what is packaged). */
    val programFiles: List<CodeFile> get() = files.filter { it.path != testFile }

    fun step(at: Long, text: String) = copy(steps = (steps + Step(at, text)).takeLast(MAX_STEPS), updatedAt = at)

    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        const val MAX_STEPS = 200
        const val MAX_VERSIONS = 30
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        fun decode(text: String): WorkshopProject? = runCatching { json.decodeFromString(serializer(), text) }.getOrNull()

        /** A short title from the request: its first words. */
        fun titleOf(request: String): String {
            val words = request.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
            val t = words.take(6).joinToString(" ").trimEnd('.', ',', '!', '?')
            return (if (words.size > 6) "$t…" else t).replaceFirstChar { it.uppercase() }.ifBlank { "Program" }
        }
    }
}

/** Runs a project in the closed box (platform: a WebView with no network). */
interface CodeRunner {
    /** Whether [language] can run on this device now (Python needs its runtime installed). */
    fun available(language: CodeLanguage): Boolean

    suspend fun run(project: WorkshopProject): RunReport
}
