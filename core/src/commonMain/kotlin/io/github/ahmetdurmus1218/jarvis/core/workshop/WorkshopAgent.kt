package io.github.ahmetdurmus1218.jarvis.core.workshop

import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.GenerationConfig
import io.github.ahmetdurmus1218.jarvis.core.llm.LlmEngine
import io.github.ahmetdurmus1218.jarvis.core.llm.ThinkStripper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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
    private val generationTimeoutMs: Long = GENERATION_TIMEOUT_MS,
    /** Called with every token count while the model writes (for "yazıyor… 1.2 bin karakter"). */
    private val onWriting: (WorkshopProject, Int) -> Unit = { _, _ -> },
) {
    /** A new project for [request]. */
    fun start(id: String, request: String, language: CodeLanguage = CodeLanguage.guess(request)): WorkshopProject {
        val t = now()
        return WorkshopProject(id, WorkshopProject.titleOf(request), request.trim(), language, createdAt = t, updatedAt = t)
            .step(t, "İstek alındı: ${language.label}")
    }

    /** The same project with a change to make; [run] then makes it. */
    fun change(project: WorkshopProject, text: String): WorkshopProject =
        project.copy(stage = Stage.WRITING, round = 0, change = text.trim(), changes = project.changes + text.trim())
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
        p.files.isEmpty() -> Stage.WRITING
        p.report == null || p.versions.lastOrNull()?.files != p.files -> Stage.CHECKING
        p.report.ok -> Stage.READY
        else -> Stage.FIXING
    }

    private suspend fun write(p: WorkshopProject): WorkshopProject {
        val first = p.change == null || p.files.isEmpty()
        val messages = if (first) WorkshopPrompts.build(p) else WorkshopPrompts.change(p, budget())
        val writing = p.step(now(), if (first) "Program yazılıyor" else "Değişiklik yazılıyor")
        save(writing)
        val files = withTimeoutOrNull(generationTimeoutMs) { generate(writing, messages, p.language) }
            ?: return writing.copy(stage = if (p.files.isEmpty()) Stage.FAILED else Stage.NEEDS_WORK)
                .step(now(), "Model kodu zamanında bitiremedi; eldeki dosyalar korundu.")
        if (files.isEmpty()) {
            return if (p.files.isEmpty()) writing.copy(stage = Stage.FAILED).step(now(), "Beyin dosya yazmadı; isteği biraz daha açık yazıp tekrar deneyin")
            else writing.copy(stage = Stage.NEEDS_WORK).step(now(), "Değişiklik yazılamadı; önceki hâli duruyor")
        }
        return writing.copy(files = FileBlocks.merge(p.files, files), stage = Stage.CHECKING)
            .step(now(), "${files.size} dosya yazıldı: " + files.joinToString(", ") { it.path })
    }

    private suspend fun check(p: WorkshopProject): WorkshopProject {
        val checks = CodeSafety.check(p)
        val ran = try {
            if (p.file(p.entry) == null) RunReport() else runCatchingRun(p)
        } catch (e: BoxUnavailable) {
            return p.copy(stage = Stage.FAILED).step(now(), "Kapalı kutu açılamadı: ${e.message}")
        }
        val report = ran.copy(checks = checks + ran.checks)
        val version = Version(p.versions.size + 1, p.change ?: "İlk sürüm", p.files, report)
        val checked = p.copy(report = report, versions = (p.versions + version).takeLast(WorkshopProject.MAX_VERSIONS))
            .step(now(), "Denendi: ${report.summary()}")
        return when {
            report.ok -> checked.copy(stage = Stage.READY).step(now(), "Hazır")
            p.round >= maxRounds -> best(checked)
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
        RunReport(errors = listOf("Kapalı kutu çalıştıramadı: ${e.message ?: e::class.simpleName}"))
    }

    /** The rounds ran out: back to the version with the fewest problems of this job. */
    private fun best(p: WorkshopProject): WorkshopProject {
        val job = p.versions.takeLast(p.round + 1)
        val b = job.minByOrNull { it.report?.badness ?: Int.MAX_VALUE } ?: return p.copy(stage = Stage.NEEDS_WORK)
        return p.copy(files = b.files, report = b.report, stage = Stage.NEEDS_WORK)
            .step(now(), "En iyi hâli tutuldu (${b.report?.summary() ?: "denenmedi"}); kalan sorunlar Ayrıntılar'da")
    }

    private suspend fun fix(p: WorkshopProject): WorkshopProject {
        val report = p.report ?: return p.copy(stage = Stage.CHECKING)
        val fixing = p.copy(round = p.round + 1).step(now(), "Düzeltiliyor (${p.round + 1}/$maxRounds): " + report.problems().take(2).joinToString("; "))
        save(fixing)
        val files = withTimeoutOrNull(generationTimeoutMs) {
            generate(fixing, WorkshopPrompts.fix(fixing, report, budget()), p.language)
        } ?: return best(fixing.step(now(), "Model düzeltmeyi zamanında bitiremedi."))
        val revised = FileBlocks.merge(p.files, files)
        if (revised == p.files) {
            return best(fixing.step(now(), "Model farklı bir düzeltme yazamadı; aynı hatalar tekrar çalıştırılmadı."))
        }
        return fixing.copy(files = revised, stage = Stage.CHECKING)
    }

    private suspend fun generate(p: WorkshopProject, messages: List<ChatMessage>, language: CodeLanguage): List<CodeFile> {
        val strip = ThinkStripper()
        val sb = StringBuilder()
        var last = 0
        engine.stream(messages, GenerationConfig(maxTokens = MAX_TOKENS, thinking = false, temperature = 0.3f)).collect { chunk ->
            sb.append(strip.feed(chunk))
            if (sb.length - last > 200) { last = sb.length; onWriting(p, sb.length) }
        }
        return FileBlocks.parse(sb.toString(), language)
    }

    /** Characters of code that fit next to the instructions and the answer. */
    private fun budget(): Int = ((engine.contextTokens() - MAX_TOKENS - 1500).coerceAtLeast(1500) * 3)

    companion object {
        const val GENERATION_TIMEOUT_MS = 150_000L
        const val MAX_ROUNDS = 6
        const val MAX_TOKENS = 8192
    }
}
