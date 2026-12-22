package io.github.ahmetdurmus1218.jarvis.core.workshop

import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.GenerationConfig
import io.github.ahmetdurmus1218.jarvis.core.llm.LlmEngine
import io.github.ahmetdurmus1218.jarvis.core.llm.ThinkStripper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Write → run → read the problems → fix, like a programmer (and like Claude Code). Each step is saved
 * through [save] before the next one starts, so a job stopped anywhere (Rick closed, the phone
 * restarted, the user pressing Durdur) continues from the step it was in: [run] picks up at
 * [WorkshopProject.stage].
 */
class WorkshopAgent(
    private val engine: LlmEngine,
    private val runner: CodeRunner,
    private val save: suspend (WorkshopProject) -> Unit,
    private val now: () -> Long,
    val maxRounds: Int = MAX_ROUNDS,
    /**
     * How long the model may stay silent (no new text at all) before writing is given up. A slow phone keeps
     * writing at a few tokens a second, so a whole program can take many minutes; only silence means trouble.
     */
    private val stallTimeoutMs: Long = STALL_TIMEOUT_MS,
    private val firstWordLimitMs: Long = FIRST_WORD_LIMIT_MS,
    /** The hard limit for one write or fix, however steadily the model writes. */
    private val generationLimitMs: Long = GENERATION_LIMIT_MS,
    /** Called with every token count while the model writes (for "yazıyor… 1.2 bin karakter"). */
    private val onWriting: (WorkshopProject, Int) -> Unit = { _, _ -> },
    /**
     * Hands the job to the strongest brain installed (D138): called when the usual brain is stuck (the same problems
     * twice, no different fix, nothing written, or its rounds are used up). The platform loads that brain for [engine]
     * and returns its name, or null when there is no stronger one. Asked once per job.
     */
    private val stronger: (suspend () -> String?)? = null,
) {
    /** A new project for [request]. */
    fun start(id: String, request: String, language: CodeLanguage = CodeLanguage.guess(request)): WorkshopProject {
        val t = now()
        return WorkshopProject(id, WorkshopProject.titleOf(request), request.trim(), language, createdAt = t, updatedAt = t)
            .step(t, "İstek alındı: ${language.label}")
    }

    /** The same project with a change to make; [run] then makes it. */
    fun change(project: WorkshopProject, text: String): WorkshopProject =
        project.newJob().copy(stage = Stage.WRITING, change = text.trim(), changes = project.changes + text.trim())
            .step(now(), "Değişiklik istendi: ${text.trim()}")

    /** Runs until the job is done (READY / NEEDS_WORK / FAILED), saving after every step. */
    suspend fun run(start: WorkshopProject): WorkshopProject {
        var p = if (start.stage == Stage.PAUSED) start.copy(stage = resumeStage(start)) else start
        while (p.stage.working) {
            currentCoroutineContext().ensureActive()
            p = when (p.stage) {
                Stage.WRITING -> write(p)
                Stage.CHECKING -> check(p)
                Stage.FIXING -> fix(p)
                else -> p
            }
            save(p)
        }
        return p
    }

    /** Where a paused job continues: checking if it has files that were not checked yet, else writing. */
    private fun resumeStage(p: WorkshopProject): Stage = when {
        // Stopped while a change was being written: the old program is still there and passes, but the change is not made.
        p.files.isEmpty() || p.changeUnwritten -> Stage.WRITING
        p.report == null || p.versions.lastOrNull()?.files != p.files -> Stage.CHECKING
        p.report.ok -> Stage.READY
        else -> Stage.FIXING
    }

    private suspend fun write(p: WorkshopProject): WorkshopProject {
        val first = p.change == null || p.files.isEmpty()
        val messages = if (first) WorkshopPrompts.build(p) else WorkshopPrompts.change(p, budget())
        val writing = p.step(now(), if (first) "Program yazılıyor" else "Değişiklik yazılıyor")
        save(writing)
        val written = generate(writing, messages, p.language)
        val files = written.files
        if (files.isEmpty()) escalate(writing, "Beyin dosya yazamadı")?.let { return it.copy(stage = Stage.WRITING) }
        // A change that could not be written leaves a working program working (it was READY before), not "needs work".
        val keptStage = if (p.report?.ok == true && p.files.isNotEmpty()) Stage.READY else Stage.NEEDS_WORK
        if (files.isEmpty() && !written.complete) {
            return writing.copy(stage = if (p.files.isEmpty()) Stage.FAILED else keptStage)
                .step(now(), "Model kodu zamanında bitiremedi; eldeki dosyalar korundu.")
        }
        if (files.isEmpty()) {
            return if (p.files.isEmpty()) writing.copy(stage = Stage.FAILED).step(now(), "Beyin dosya yazmadı; isteği biraz daha açık yazıp tekrar deneyin")
            else writing.copy(stage = keptStage).step(now(), "Değişiklik yazılamadı; önceki hâli duruyor")
        }
        val names = files.joinToString(", ") { it.path }
        return writing.copy(files = FileBlocks.standalone(FileBlocks.merge(p.files, files), p.testFile), stage = Stage.CHECKING)
            .step(now(), if (written.complete) "${files.size} dosya yazıldı: $names" else "Model yazmayı zamanında bitiremedi; tamamlanan ${files.size} dosya denenecek: $names")
    }

    private suspend fun check(p: WorkshopProject): WorkshopProject {
        val checks = CodeSafety.check(p)
        val ran = try {
            if (p.file(p.entry) == null) RunReport() else runCatchingRun(p)
        } catch (e: BoxUnavailable) {
            RunReport(testEnvironmentError = "Test penceresi açılamadı: ${e.message ?: "bilinmeyen hata"}")
        }
        val previous = p.versions.lastOrNull()
        val keepTests = previous != null && previous.report?.repairTestsFirst(p.testFile) == true &&
            previous.files.filter { it.path != p.testFile } == p.programFiles && previous.files != p.files &&
            p.round > 0 && !ran.timedOut && ran.testEnvironmentError == null
        val names = if (keepTests) previous?.report?.tests.orEmpty().groupingBy { it.name }.eachCount() else emptyMap()
        val namesNow = ran.tests.groupingBy { it.name }.eachCount()
        val removed = names.filter { (name, count) -> namesNow.getOrElse(name) { 0 } < count }.keys
        val retained = if (removed.isEmpty()) emptyList() else
            listOf("${p.testFile}: Önceki kontroller kayboldu: ${removed.joinToString(", ")}. Aynı adlarla gerçek doğrulamayı koruyun.")
        val report = ran.copy(checks = checks + ran.checks + retained)
        val version = Version(p.nextNumber, p.note, p.files, report)
        val checked = p.copy(report = report, versions = (p.versions + version).takeLast(WorkshopProject.MAX_VERSIONS))
            .step(now(), "Denendi: ${report.summary()}")
        return when {
            report.ok -> checked.copy(stage = Stage.READY).step(now(), "Hazır")
            report.testEnvironmentError != null || (report.timedOut && report.errors.isEmpty()) -> checked.copy(stage = Stage.NEEDS_WORK)
                .step(now(), "Dosyalar saklandı. Test sonucu alınamadığı için kod yeniden yazdırılmadı.")
            p.round >= limit(p) -> escalate(checked, "Düzeltme turları bitti")?.copy(stage = Stage.FIXING) ?: best(checked)
            noProgress(checked) -> escalate(checked, "Aynı sorunlar iki kez tekrarlandı")?.copy(stage = Stage.FIXING) ?: checked.copy(stage = Stage.FIXING)
            else -> checked.copy(stage = Stage.FIXING)
        }
    }

    private suspend fun runCatchingRun(p: WorkshopProject): RunReport = try {
        runner.run(p)
    } catch (e: CancellationException) {
        throw e
    } catch (e: BoxUnavailable) {
        throw e
    } catch (e: Throwable) {
        RunReport(testEnvironmentError = "Test penceresi çalıştırılamadı: ${e.message ?: e::class.simpleName}")
    }

    /**
     * The rounds ran out: back to the version with the fewest problems of this job. For a change, the working
     * program from before the change counts too: a change that never passed must not leave a broken program where
     * a working one was (the user asked for a small change, not for losing the program).
     */
    private fun best(p: WorkshopProject): WorkshopProject {
        val job = p.jobVersions
        val before = p.beforeChange()
        if (before != null && job.none { it.report?.ok == true }) {
            return p.copy(files = before.files, report = before.report, stage = Stage.READY)
                .step(now(), "İstenen değişiklik testlerden geçemedi; çalışan önceki hâli (sürüm ${before.number}) geri kondu. Değişikliği başka sözlerle tekrar isteyebilirsin.")
        }
        val b = job.minByOrNull { it.report?.badness ?: Int.MAX_VALUE } ?: return p.copy(stage = Stage.NEEDS_WORK)
        return p.copy(files = b.files, report = b.report, stage = Stage.NEEDS_WORK)
            .step(now(), "En iyi hâli tutuldu (${b.report?.summary() ?: "denenmedi"}); kalan sorunlar Ayrıntılar'da")
    }

    private suspend fun fix(p: WorkshopProject): WorkshopProject {
        val report = p.report ?: return p.copy(stage = Stage.CHECKING)
        val testOnly = report.repairTestsFirst(p.testFile)
        var fixing = p.copy(round = p.round + 1).step(now(), (if (testOnly) "Önce test düzeltiliyor" else "Düzeltiliyor") + " (${p.round + 1}/${limit(p)}): " + report.problems().take(2).joinToString("; "))
        save(fixing)
        // Going round in circles: the same words at the same temperature bring the same code back, so the brain is told
        // and given more freedom (D143: 3 of 3 stuck programs repeated themselves until the rounds ran out).
        val stuck = p.sameAnswer || sameProblems(p)
        // One or two tests still failing after a fix is a matter of working out a step (where the snake's head is, what
        // the clock did), not of typing: now the brain thinks first (D143). If that brings nothing, it answers directly.
        val puzzle = p.round > 0 && report.errors.isEmpty() && report.failed in 1..2
        val ask = WorkshopPrompts.fix(fixing, report, budget(), repeated = sameProblems(p))
        val temperature = if (stuck) FREER else CAREFUL
        val thought = if (stuck || puzzle) generate(fixing.step(now(), "Düşünülüyor: neden kaldı?").also { fixing = it; save(it) }, ask, p.language, temperature, thinking = true) else null
        val written = thought?.takeIf { it.files.isNotEmpty() } ?: generate(fixing, ask, p.language, temperature)
        val passed = report.tests.filter { it.passed }.map { it.name }.toSet()
        val files = written.files.map { f ->
            if (f.path != p.testFile || p.language != CodeLanguage.WEB) f else f.copy(text = FileBlocks.keepTests(p.file(p.testFile)?.text.orEmpty(), f.text, passed))
        }
        if (files.isEmpty() && !written.complete) {
            val late = fixing.step(now(), "Model düzeltmeyi zamanında bitiremedi.")
            return escalate(late, "Düzeltme yazılamadı")?.copy(stage = Stage.FIXING) ?: best(late)
        }
        // A broken test contract is not authorization to change unrelated behavior: the test file goes first. But a
        // model that changed only the program says the program was wrong (a test calling a function the program
        // never wrote looks like a test problem too); that answer is used rather than giving up the round.
        val testsWritten = files.any { it.path == p.testFile }
        val useOnlyTests = testOnly && testsWritten
        if (useOnlyTests && files.any { it.path != p.testFile }) {
            fixing = fixing.step(now(), "Test dışındaki dosya değişiklikleri uygulanmadı.")
        }
        val revised = FileBlocks.standalone(FileBlocks.merge(p.files, if (useOnlyTests) files.filter { it.path == p.testFile } else files), p.testFile)
        if (revised == p.files || p.jobVersions.any { it.files == revised }) {
            val same = fixing.step(now(), "Model farklı bir düzeltme yazamadı; aynı hatalar tekrar çalıştırılmadı.")
            escalate(same, "Farklı bir düzeltme bulunamadı")?.let { return it.copy(stage = Stage.FIXING, sameAnswer = false) }
            // The strongest brain gave the same files back once: it is told so and asked again while rounds are left
            // (12B did this on a space game whose only faults were in its own tests).
            if (!p.sameAnswer && fixing.round < limit(fixing)) {
                return same.copy(stage = Stage.FIXING, sameAnswer = true).step(now(), "Aynı kodu verdiğini söyleyip bir kez daha istiyorum")
            }
            return best(same)
        }
        return fixing.copy(files = revised, stage = Stage.CHECKING, sameAnswer = false)
    }

    /** Rounds this job may use: a stronger brain that took over gets [ESCALATED_ROUNDS] more. */
    private fun limit(p: WorkshopProject): Int = maxRounds + if (p.escalated) ESCALATED_ROUNDS else 0

    /** The last two checks of this job showed exactly the same problems: the usual brain is going round in circles. */
    private fun noProgress(p: WorkshopProject): Boolean {
        if (p.escalated || stronger == null || p.round < 1) return false
        return sameProblems(p)
    }

    /** The same problem a few lines further down is still the same problem. */
    private val lineNumber = Regex("""(?<=\.(?:js|py)):\d+(?::\d+)?""")

    private fun sameProblems(p: WorkshopProject): Boolean {
        val job = p.jobVersions
        if (job.size < 2) return false
        val (a, b) = job.takeLast(2).map { v -> v.report?.problems()?.map { lineNumber.replace(it, "") }?.toSet() }
        return a != null && a.isNotEmpty() && a == b
    }

    /** The job goes to a stronger brain if there is one and it was not asked yet; null otherwise. */
    private suspend fun escalate(p: WorkshopProject, why: String): WorkshopProject? {
        if (p.escalated) return null
        val helper = stronger ?: return null
        val name = try { helper() } catch (e: CancellationException) { throw e } catch (_: Exception) { null } ?: return null
        return p.copy(escalated = true).step(now(), "$why; işi daha güçlü beyin devraldı: $name")
    }

    /** What one write or fix gave: the finished files, and whether the model reached its end. */
    private class Written(val files: List<CodeFile>, val complete: Boolean)

    // Not a CancellationException: a child failing with one would not stop the scope around it.
    private class Stalled : Exception("the model stopped writing")

    /**
     * The model's files. When it falls silent for [stallTimeoutMs] or runs past [generationLimitMs], the files it
     * had finished (each closed with its end marker) are kept and checked; only the one cut off is lost.
     */
    private suspend fun generate(p: WorkshopProject, messages: List<ChatMessage>, language: CodeLanguage, temperature: Float = CAREFUL, thinking: Boolean = false): Written {
        val strip = ThinkStripper()
        val sb = StringBuilder()
        var last = 0
        var fresh = false
        val complete = try {
            withTimeoutOrNull(generationLimitMs) {
                coroutineScope {
                    // Before its first word the model reads the whole prompt. A fix prompt holds the program and its
                    // tests; read by a 12B model on a CPU at ~24 tokens a second it took 191 s, so a fix was cut off as
                    // "silent" before it began. Silence after the first word is still stopped at stallTimeoutMs.
                    val watchdog = launch {
                        val tick = minOf(stallTimeoutMs, 5_000L).coerceAtLeast(1L)
                        var started = false
                        var silent = 0L
                        while (true) {
                            delay(tick)
                            if (fresh) { fresh = false; started = true; silent = 0L; continue }
                            silent += tick
                            if (silent >= if (started) stallTimeoutMs else if (thinking) maxOf(stallTimeoutMs, minOf(firstWordLimitMs, THINK_LIMIT_MS)) else maxOf(stallTimeoutMs, firstWordLimitMs)) throw Stalled()
                        }
                    }
                    try {
                        engine.stream(messages, GenerationConfig(maxTokens = MAX_TOKENS, thinking = thinking, temperature = temperature, thinkBudget = if (thinking) THINK_TOKENS else -1)).collect { chunk ->
                            if (chunk.isNotEmpty()) fresh = true
                            sb.append(strip.feed(chunk))
                            if (sb.length - last > 200) { last = sb.length; onWriting(p, sb.length) }
                        }
                    } finally {
                        watchdog.cancel()
                    }
                }
                true
            } ?: false
        } catch (e: Stalled) {
            currentCoroutineContext().ensureActive()
            false
        }
        return Written(FileBlocks.parse(sb.toString(), language), complete)
    }

    /** Characters of code that fit next to the instructions and the answer. */
    private fun budget(): Int = codeBudgetChars(engine.contextTokens())

    companion object {
        /** Silence long enough for a cold model load on a phone (one run took 74 s to its first token). */
        const val STALL_TIMEOUT_MS = 150_000L

        /** Before the first word: reading a long fix prompt on a phone's CPU can take minutes. */
        const val FIRST_WORD_LIMIT_MS = 600_000L

        /** 20 minutes: a 2,500-token program at 2 tokens a second still fits. */
        const val GENERATION_LIMIT_MS = 1_200_000L

        /**
         * Characters of the current code shown to the model for a fix or change. The answer's room is at most half
         * the window: [MAX_TOKENS] alone filled a whole 8k window and left the code only 4,500 characters.
         */
        fun codeBudgetChars(contextTokens: Int): Int {
            val answerRoom = minOf(MAX_TOKENS, contextTokens / 2)
            return (contextTokens - answerRoom - 1500).coerceAtLeast(1500) * 3
        }
        const val MAX_ROUNDS = 6

        /** Writing code: little chance; once an answer repeats itself, more. */
        const val CAREFUL = 0.3f
        const val FREER = 0.8f

        /** Thinking before a hard fix; at a phone's 10 tokens a second this is two and a half minutes at most. */
        const val THINK_TOKENS = 1536

        /** The phone's engine has no token limit for thinking: after this long without a word it answers directly instead. */
        const val THINK_LIMIT_MS = 480_000L

        /** Extra repair rounds for the stronger brain after it takes a job over. */
        const val ESCALATED_ROUNDS = 3
        const val MAX_TOKENS = 8192
    }
}
