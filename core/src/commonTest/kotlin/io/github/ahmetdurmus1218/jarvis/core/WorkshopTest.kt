package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.GenerationConfig
import io.github.ahmetdurmus1218.jarvis.core.llm.LlmEngine
import io.github.ahmetdurmus1218.jarvis.core.workshop.BoxRunner
import io.github.ahmetdurmus1218.jarvis.core.workshop.CodeFile
import io.github.ahmetdurmus1218.jarvis.core.workshop.CodeLanguage
import io.github.ahmetdurmus1218.jarvis.core.workshop.CodeRunner
import io.github.ahmetdurmus1218.jarvis.core.workshop.CodeSafety
import io.github.ahmetdurmus1218.jarvis.core.workshop.FileBlocks
import io.github.ahmetdurmus1218.jarvis.core.workshop.RunReport
import io.github.ahmetdurmus1218.jarvis.core.workshop.Stage
import io.github.ahmetdurmus1218.jarvis.core.workshop.TestResult
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopAgent
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopBox
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopProject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WorkshopTest {
    // ---- reading files out of an answer ----

    @Test
    fun filesComeOutOfTheMarkers() {
        val answer = """
            Tamam, işte program:
            <<<FILE index.html>>>
            <!doctype html><html><body><button id="b">Bas</button><script src="app.js"></script></body></html>
            <<<END>>>
            <<<FILE app.js>>>
            let n = 0;
            <<<END>>>
        """.trimIndent()
        val files = FileBlocks.parse(answer, CodeLanguage.WEB)
        assertEquals(listOf("index.html", "app.js"), files.map { it.path })
        assertEquals("let n = 0;", files[1].text)
    }

    @Test
    fun markdownFencesAreUnderstoodToo() {
        val answer = "index.html\n```html\n<html><body>x</body></html>\n```\n\n```js tests.js\ntest('a', () => {})\n```"
        val files = FileBlocks.parse(answer, CodeLanguage.WEB)
        assertEquals(listOf("index.html", "tests.js"), files.map { it.path })
    }

    @Test
    fun unsafePathsAreDropped() {
        val answer = listOf("../../etc/passwd.txt", "/abs.js", "C:/x.js", "ok/fine.js", "evil.exe", "a..b.js")
            .joinToString("\n") { "<<<FILE $it>>>\nx\n<<<END>>>" }
        assertEquals(listOf("ok/fine.js"), FileBlocks.parse(answer, CodeLanguage.WEB).map { it.path })
        assertNull(FileBlocks.cleanPath("main.js", CodeLanguage.PYTHON), "a Python project takes no JavaScript")
    }

    @Test
    fun mergeReplacesAndDeletes() {
        val old = listOf(CodeFile("a.js", "1"), CodeFile("b.js", "2"))
        val merged = FileBlocks.merge(old, listOf(CodeFile("b.js", "DELETE"), CodeFile("c.js", "3"), CodeFile("a.js", "9")))
        assertEquals(listOf(CodeFile("a.js", "9"), CodeFile("c.js", "3")), merged)
    }

    // ---- reading the code before it runs ----

    private fun web(vararg files: Pair<String, String>) =
        WorkshopProject("p", "t", "r", CodeLanguage.WEB, files.map { CodeFile(it.first, it.second) })

    @Test
    fun networkAndCdnAreFlagged() {
        val p = web(
            "index.html" to "<html><script src=\"https://cdn.example.com/lib.js\"></script></html>",
            "app.js" to "fetch('/api')",
            "tests.js" to "test('x', () => {})",
        )
        val problems = CodeSafety.check(p)
        assertTrue(problems.any { "CDN" in it }, problems.toString())
        assertTrue(problems.any { "fetch" in it }, problems.toString())
    }

    @Test
    fun missingStartFileAndTestsAreFlagged() {
        val problems = CodeSafety.check(web("app.js" to "let a = 1"))
        assertTrue(problems.any { it.startsWith("index.html yok") }, problems.toString())
        assertTrue(problems.any { it.startsWith(CodeSafety.NO_TESTS) }, problems.toString())
    }

    @Test
    fun pythonNetworkAndInputAreFlagged() {
        val p = WorkshopProject(
            "p", "t", "r", CodeLanguage.PYTHON,
            listOf(CodeFile("main.py", "import requests\nx = input('?')"), CodeFile("tests.py", "def test_a(): assert True")),
        )
        val problems = CodeSafety.check(p)
        assertTrue(problems.any { "internete" in it }, problems.toString())
        assertTrue(problems.any { "input()" in it }, problems.toString())
    }

    @Test
    fun pythonIsPickedForDataWork() {
        assertEquals(CodeLanguage.PYTHON, CodeLanguage.guess("Bu CSV'deki satışların istatistiğini çıkar"))
        assertEquals(CodeLanguage.PYTHON, CodeLanguage.guess("python ile asal sayı bulan program"))
        assertEquals(CodeLanguage.WEB, CodeLanguage.guess("Bana bir yılan oyunu yap"))
    }

    // ---- the loop: write → run → fix ----

    /** Answers in order; records what it was asked. */
    private class Scripted(vararg answers: String) : LlmEngine {
        val queue = ArrayDeque(answers.toList())
        val asked = mutableListOf<List<ChatMessage>>()
        override val id = "scripted"
        override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> = flow {
            asked += messages
            emit(queue.removeFirstOrNull() ?: "")
        }
    }

    /** Passes when app.js has no "BUG"; counts runs. */
    private class Runner : CodeRunner {
        var runs = 0
        override fun available(language: CodeLanguage) = true
        override suspend fun run(project: WorkshopProject): RunReport {
            runs++
            val bug = project.file("app.js")?.text?.contains("BUG") == true
            return RunReport(tests = listOf(TestResult("Toplama doğru", !bug, if (bug) "2 bekleniyordu, 3 geldi" else ""), TestResult("Sayfa açılıyor", true)))
        }
    }

    private val page = "<<<FILE index.html>>>\n<!doctype html><html><body><script src=\"app.js\"></script></body></html>\n<<<END>>>\n" +
        "<<<FILE tests.js>>>\ntest('Toplama doğru', () => expect(1).toBe(1))\n<<<END>>>\n"
    private val buggy = page + "<<<FILE app.js>>>\nconst add = (a, b) => a + b + 1 // BUG\n<<<END>>>"
    private val fixed = "<<<FILE app.js>>>\nconst add = (a, b) => a + b\n<<<END>>>"

    private fun agent(engine: LlmEngine, runner: CodeRunner, saved: MutableList<WorkshopProject> = mutableListOf(), rounds: Int = 6): WorkshopAgent {
        var t = 1000L
        return WorkshopAgent(engine, runner, { saved += it }, { t++ }, maxRounds = rounds)
    }

    @Test
    fun aFailingTestIsFixedAndTheProgramIsReady() = runTest {
        val engine = Scripted(buggy, fixed)
        val runner = Runner()
        val a = agent(engine, runner)
        val done = a.run(a.start("p1", "İki sayıyı toplayan hesap makinesi yap"))
        assertEquals(Stage.READY, done.stage)
        assertEquals(2, runner.runs)
        assertEquals(1, done.round)
        assertTrue(done.file("app.js")!!.text.contains("a + b\n") || done.file("app.js")!!.text.endsWith("a + b"))
        assertEquals("2/2 test geçti", done.report!!.summary())
        // The fix prompt carried the failed test and its message.
        val fixPrompt = engine.asked[1].last().content
        assertTrue("Toplama doğru" in fixPrompt && "2 bekleniyordu" in fixPrompt, fixPrompt)
        assertEquals(2, done.versions.size)
    }

    @Test
    fun anIncompatibleTestIsFixedFirstWithoutApplyingAppEdits() = runTest {
        val p = web(
            "index.html" to "<html><body></body></html>",
            "app.js" to "const count = 1;",
            "tests.js" to "test('artan', () => expect(count).toBecome(1));",
        ).copy(stage = Stage.CHECKING)
        val repair = "<<<FILE tests.js>>>\ntest('artan', () => expect(count).toBe(1));\n<<<END>>>\n" +
            "<<<FILE app.js>>>\nconst count = 999;\n<<<END>>>"
        val engine = Scripted(repair)
        val runner = object : CodeRunner {
            override fun available(language: CodeLanguage) = true
            override suspend fun run(project: WorkshopProject): RunReport {
                assertEquals("const count = 1;", project.file("app.js")?.text)
                val incompatible = "toBecome" in project.file("tests.js")!!.text
                return RunReport(tests = listOf(TestResult("artan", !incompatible, incompatible = incompatible)))
            }
        }
        val done = agent(engine, runner).run(p)
        assertEquals(Stage.READY, done.stage)
        assertEquals(1, engine.asked.size)
        assertTrue("TEST CONTRACT PROBLEM" in engine.asked.single().last().content)
        assertTrue(done.steps.any { "Test dışındaki dosya" in it.text })
    }

    @Test
    fun aRepairCannotPassByDeletingAnExistingTest() = runTest {
        val p = web(
            "index.html" to "<html><body></body></html>",
            "tests.js" to "test('a', () => expect(1).toBecome(1)); test('b', () => expect(2).toBe(2));",
        ).copy(stage = Stage.CHECKING)
        val repair = "<<<FILE tests.js>>>\ntest('b', () => expect(2).toBe(2));\n<<<END>>>"
        val engine = Scripted(repair)
        val runner = object : CodeRunner {
            override fun available(language: CodeLanguage) = true
            override suspend fun run(project: WorkshopProject): RunReport = RunReport(tests =
                if ("toBecome" in project.file("tests.js")!!.text) listOf(
                    TestResult("a", false, incompatible = true), TestResult("b", true),
                ) else listOf(TestResult("b", true)),
            )
        }
        val done = agent(engine, runner, rounds = 1).run(p)
        assertEquals(Stage.NEEDS_WORK, done.stage)
        assertTrue(done.versions.any { v -> v.report?.checks.orEmpty().any { "Önceki kontroller kayboldu" in it } })
    }

    @Test
    fun aRepeatedPreviouslyTestedRevisionIsNotRunAgain() = runTest {
        val p = web(
            "index.html" to "<html><body></body></html>",
            "app.js" to "const count = 1;",
            "tests.js" to "test('artan', () => expect(count).toBe(3));",
        ).copy(stage = Stage.CHECKING)
        val engine = Scripted(
            "<<<FILE app.js>>>\nconst count = 2;\n<<<END>>>",
            "<<<FILE app.js>>>\nconst count = 1;\n<<<END>>>",
        )
        var runs = 0
        val runner = object : CodeRunner {
            override fun available(language: CodeLanguage) = true
            override suspend fun run(project: WorkshopProject): RunReport {
                runs++
                return RunReport(tests = listOf(TestResult("artan", false, "3 bekleniyordu")))
            }
        }
        val done = agent(engine, runner).run(p)
        assertEquals(2, runs)
        assertEquals(Stage.NEEDS_WORK, done.stage)
        assertTrue(done.steps.any { "tekrar çalıştırılmadı" in it.text })
    }

    @Test
    fun aMissingTestReportDoesNotRewriteTheProgram() = runTest {
        val engine = Scripted(buggy, fixed)
        val noReport = object : CodeRunner {
            override fun available(language: CodeLanguage) = true
            override suspend fun run(project: WorkshopProject) =
                RunReport(timedOut = true, testEnvironmentError = "Test penceresinden açılış yanıtı alınamadı")
        }
        val a = agent(engine, noReport)
        val done = a.run(a.start("p-timeout", "yılan oyunu"))
        assertEquals(Stage.NEEDS_WORK, done.stage)
        assertEquals(0, done.round)
        assertEquals(1, engine.asked.size)
        assertFalse(done.playable)
        assertTrue(done.file("app.js")!!.text.contains("BUG"))
    }

    @Test
    fun aProgramThatHangsTheChecksIsSentToTheFixRound() = runTest {
        val engine = Scripted(buggy, fixed)
        var runs = 0
        val hangsOnce = object : CodeRunner {
            override fun available(language: CodeLanguage) = true
            override suspend fun run(project: WorkshopProject) =
                if (runs++ == 0) RunReport(timedOut = true, errors = listOf(BoxRunner.HUNG)) else Runner().run(project)
        }
        val a = agent(engine, hangsOnce)
        val done = a.run(a.start("p-hang", "yılan oyunu"))
        assertEquals(2, engine.asked.size)
        assertTrue(engine.asked[1].any { "sayfayı donduruyor" in it.content })
        assertEquals(1, done.round)
    }

    @Test
    fun anUnchangedFixIsAskedForAgainOnce() = runTest {
        // The second answer gives app.js back as it was; the third really fixes it.
        val same = "<<<FILE app.js>>>\nconst add = (a, b) => a + b + 1 // BUG\n<<<END>>>"
        val engine = Scripted(buggy, same, fixed)
        val a = agent(engine, Runner(), rounds = 3)
        val done = a.run(a.start("p-same", "toplama"))
        assertEquals(Stage.READY, done.stage)
        assertEquals(3, engine.asked.size)
        assertTrue(engine.asked[2].any { "gave these files back unchanged" in it.content })
        assertFalse(engine.asked[1].any { "gave these files back unchanged" in it.content })
        assertFalse(done.sameAnswer)
    }

    @Test
    fun anUnchangedFixTwiceKeepsTheBestVersion() = runTest {
        val same = "<<<FILE app.js>>>\nconst add = (a, b) => a + b + 1 // BUG\n<<<END>>>"
        val engine = Scripted(buggy, same, same, fixed)
        val a = agent(engine, Runner(), rounds = 5)
        val done = a.run(a.start("p-same2", "toplama"))
        assertEquals(Stage.NEEDS_WORK, done.stage)
        assertEquals(3, engine.asked.size)
    }

    @Test
    fun whenRoundsRunOutTheBestVersionIsKept() = runTest {
        // Never fixed; the second answer even breaks the page (no index.html check passes, but fewer tests).
        val engine = Scripted(buggy, "<<<FILE app.js>>>\nconst add = 0 // BUG\n<<<END>>>", "<<<FILE app.js>>>\nBUG BUG\n<<<END>>>")
        val a = agent(engine, Runner(), rounds = 2)
        val done = a.run(a.start("p2", "hesap makinesi"))
        assertEquals(Stage.NEEDS_WORK, done.stage)
        assertEquals(2, done.round)
        assertTrue(done.report!!.problems().isNotEmpty())
    }

    @Test
    fun aChangeIsWrittenOnTheCurrentFilesAndChecked() = runTest {
        val engine = Scripted(page + "<<<FILE app.js>>>\nconst add = (a, b) => a + b\n<<<END>>>", "<<<FILE style.css>>>\nbutton { color: red }\n<<<END>>>")
        val a = agent(engine, Runner())
        val first = a.run(a.start("p3", "hesap makinesi"))
        assertEquals(Stage.READY, first.stage)
        val changed = a.run(a.change(first, "butonlar kırmızı olsun"))
        assertEquals(Stage.READY, changed.stage)
        assertEquals(setOf("index.html", "tests.js", "app.js", "style.css"), changed.files.map { it.path }.toSet())
        val prompt = engine.asked[1].last().content
        assertTrue("butonlar kırmızı olsun" in prompt && "<<<FILE app.js>>>" in prompt, prompt)
        assertEquals(listOf("butonlar kırmızı olsun"), changed.changes)
    }

    @Test
    fun noFilesAtAllFailsWithAClearWord() = runTest {
        val a = agent(Scripted("Üzgünüm, yapamam."), Runner())
        val done = a.run(a.start("p4", "bir şey yap"))
        assertEquals(Stage.FAILED, done.stage)
        assertTrue(done.steps.last().text.contains("tekrar deneyin"))
    }

    @Test
    fun aStoppedJobContinuesFromItsStep() = runTest {
        // The runner is interrupted (Rick closed while checking): the saved project is at CHECKING with files.
        val saved = mutableListOf<WorkshopProject>()
        val engine = Scripted(page + "<<<FILE app.js>>>\nconst add = (a, b) => a + b\n<<<END>>>")
        val stopping = object : CodeRunner {
            override fun available(language: CodeLanguage) = true
            override suspend fun run(project: WorkshopProject): RunReport = throw CancellationException("closed")
        }
        val a = agent(engine, stopping, saved)
        assertFailsWith<CancellationException> { a.run(a.start("p5", "hesap makinesi")) }
        val last = saved.last()
        assertEquals(Stage.CHECKING, last.stage)
        assertTrue(last.files.isNotEmpty())
        // Next start (a new Rick): no new writing, straight to the check.
        val again = WorkshopProject.decode(last.encode())!!
        val runner = Runner()
        val b = agent(Scripted(), runner)
        val done = b.run(again)
        assertEquals(Stage.READY, done.stage)
        assertEquals(1, runner.runs)
    }

    @Test
    fun aProjectSurvivesSavingAndLoading() {
        val p = WorkshopProject("id", "Hesap makinesi", "hesap makinesi", CodeLanguage.PYTHON, listOf(CodeFile("main.py", "print('merhaba')")))
        assertEquals(p, WorkshopProject.decode(p.encode()))
    }

    @Test
    fun titlesAreShort() {
        assertEquals("Bana bir yılan oyunu yap", WorkshopProject.titleOf("bana bir yılan oyunu yap"))
        assertEquals("Bir iki üç dört beş altı…", WorkshopProject.titleOf("bir iki üç dört beş altı yedi sekiz"))
    }

    // ---- a slow or silent model: finished files are kept (D: timeout scaled to the model) ----

    /** Writes [chunks], then either falls silent or keeps trickling text forever. */
    private class Slow(private val chunks: List<String>, private val trickle: Boolean = false) : LlmEngine {
        override val id = "slow"
        override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> = flow {
            for (c in chunks) { emit(c); delay(100) }
            if (!trickle) awaitCancellation()
            while (true) { delay(500); emit("// ...\n") }
        }
    }

    private fun slowAgent(engine: LlmEngine) =
        WorkshopAgent(engine, Runner(), { }, { 1000L }, stallTimeoutMs = 2_000, generationLimitMs = 10_000)

    @Test
    fun aStalledModelKeepsItsFinishedFiles() = runTest {
        val a = slowAgent(Slow(listOf(page, "<<<FILE app.js>>>\nconst add = (a, b) =>")))
        val done = a.run(a.start("s1", "hesap makinesi"))
        assertEquals(setOf("index.html", "tests.js"), done.files.map { it.path }.toSet())
        assertTrue(done.steps.any { "tamamlanan 2 dosya" in it.text }, done.steps.joinToString { it.text })
        assertTrue(done.report != null, "the kept files were checked")
    }

    @Test
    fun aSilentModelFailsWithAClearWord() = runTest {
        val a = slowAgent(Slow(emptyList()))
        val done = a.run(a.start("s2", "hesap makinesi"))
        assertEquals(Stage.FAILED, done.stage)
        assertTrue(done.steps.last().text.contains("zamanında bitiremedi"), done.steps.last().text)
    }

    @Test
    fun aLongReadBeforeTheFirstWordIsNotSilence() = runTest {
        // A 12B model read a fix prompt for 191 s before writing; that is not a stalled model.
        val late = object : LlmEngine {
            override val id = "late"
            override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> = flow { delay(5_000); emit(page) }
        }
        val a = WorkshopAgent(late, Runner(), { }, { 1000L }, stallTimeoutMs = 2_000, generationLimitMs = 60_000)
        val done = a.run(a.start("s4", "hesap makinesi"))
        assertEquals(setOf("index.html", "tests.js"), done.files.map { it.path }.toSet())
        assertTrue(done.steps.none { "zamanında bitiremedi" in it.text }, done.steps.joinToString { it.text })
    }

    @Test
    fun theHardLimitStopsEndlessWriting() = runTest {
        // Never silent for 2 s, so only the 10 s limit stops it; the finished files are still kept.
        val a = slowAgent(Slow(listOf(page), trickle = true))
        val done = a.run(a.start("s3", "hesap makinesi"))
        assertEquals(setOf("index.html", "tests.js"), done.files.map { it.path }.toSet())
        assertTrue(done.steps.any { "zamanında bitiremedi" in it.text })
    }

    @Test
    fun theCodeBudgetLeavesRoomForTheAnswer() {
        assertEquals(7788, WorkshopAgent.codeBudgetChars(8192))
        assertEquals(4500, WorkshopAgent.codeBudgetChars(1000))
        assertTrue(WorkshopAgent.codeBudgetChars(32768) > WorkshopAgent.codeBudgetChars(8192))
    }

    // ---- 1.26.11: a job never mixes its versions with an earlier one's ----

    private fun app(code: String) = "<<<FILE app.js>>>\n$code\n<<<END>>>"
    private fun code(p: WorkshopProject) = p.file("app.js")!!.text.trim()

    @Test
    fun aFailedChangeComesBackToTheLatestWorkingProgramNotTheFirst() = runTest {
        // v1 works, change A works, change B is broken and the brain repeats itself: A must stay.
        val a = agent(Scripted(page + app("let v = 1"), app("let v = 2 // A"), app("// BUG"), app("// BUG"), app("// BUG")), Runner())
        val v1 = a.run(a.start("p", "oyun"))
        val v2 = a.run(a.change(v1, "A"))
        assertEquals(Stage.READY, v2.stage)
        val end = a.run(a.change(v2, "B"))
        assertEquals("let v = 2 // A", code(end))
        assertEquals(Stage.READY, end.stage)
        assertTrue("sürüm 2" in end.steps.last().text, end.steps.last().text)
    }

    @Test
    fun aFailedChangeComesBackToTheVersionTheUserWentBackTo() = runTest {
        val a = agent(Scripted(page + app("let v = 1"), app("let v = 2 // A"), app("// BUG 1"), app("// BUG 2")), Runner(), rounds = 1)
        val v2 = a.run(a.change(a.run(a.start("p", "oyun")), "A"))
        // "Geri al" to version 1 (WorkshopModel.restore), then a change that fails.
        val back = v2.versions.first().let { v2.copy(files = it.files, report = it.report).newJob().copy(stage = Stage.READY) }
        val end = a.run(a.change(back, "B"))
        assertEquals("let v = 1", code(end))
        assertEquals(Stage.READY, end.stage)
    }

    @Test
    fun aHangingChangeGivesTheWorkingProgramBack() = runTest {
        val hangs = object : CodeRunner {
            override fun available(language: CodeLanguage) = true
            override suspend fun run(project: WorkshopProject) =
                if ("while(true)" in project.file("app.js")!!.text) RunReport(timedOut = true, errors = listOf(BoxRunner.HUNG_LOADING)) else Runner().run(project)
        }
        val loops = (1..3).map { app("while(true){} // $it") }.toTypedArray()
        val a = agent(Scripted(page + app("let v = 1"), *loops), hangs, rounds = 2)
        val end = a.run(a.change(a.run(a.start("p", "oyun")), "hızlansın"))
        assertEquals("let v = 1", code(end))
        assertEquals(Stage.READY, end.stage)
        assertTrue(end.playable)
    }

    @Test
    fun sameAnswerIsForgottenForTheNextChange() = runTest {
        val a = agent(Scripted(page + app("let v = 1"), app("// BUG"), app("// BUG"), app("// BUG")), Runner())
        val end = a.run(a.change(a.run(a.start("p", "oyun")), "B"))
        assertFalse(a.change(end, "C").sameAnswer)
    }

    @Test
    fun theRoundCounterNeverPassesItsMaximum() = runTest {
        val answers = (1..12).map { app("// BUG $it") }.toTypedArray()
        var t = 0L
        val a = WorkshopAgent(Scripted(page + app("// BUG 0"), *answers), Runner(), { }, { t++ }, maxRounds = 2, stronger = { "Gemma 4 12B" })
        val end = a.run(a.start("p", "oyun"))
        val rounds = end.steps.mapNotNull { Regex("""üzeltiliyor \((\d+)/(\d+)\)""").find(it.text)?.destructured?.let { (n, of) -> n.toInt() to of.toInt() } }
        assertTrue(rounds.size > 2 && rounds.all { (n, of) -> n <= of }, rounds.toString())
    }

    @Test
    fun aChangeStoppedWhileItWasWrittenIsWrittenWhenItGoesOn() = runTest {
        val a = agent(Scripted(page + app("let v = 1"), app("let v = 2 // A")), Runner())
        val stopped = a.change(a.run(a.start("p", "oyun")), "A").copy(stage = Stage.PAUSED)
        val end = a.run(WorkshopProject.decode(stopped.encode())!!)
        assertEquals("let v = 2 // A", code(end))
        // The same after "Tekrar dene" when the brain gave nothing.
        assertEquals(Stage.WRITING, a.change(end, "B").copy(stage = Stage.NEEDS_WORK).retried().stage)
        assertEquals(Stage.CHECKING, end.copy(stage = Stage.NEEDS_WORK).retried().stage)
    }

    @Test
    fun versionNumbersGoOnAfterTheListIsTrimmed() = runTest {
        val n = WorkshopProject.MAX_VERSIONS + 5
        val a = agent(Scripted(page + app("let v = 0"), *(1..n).map { app("let v = $it") }.toTypedArray()), Runner())
        var p = a.run(a.start("p", "oyun"))
        for (i in 1..n) p = a.run(a.change(p, "değişiklik $i"))
        assertEquals(WorkshopProject.MAX_VERSIONS, p.versions.size)
        assertEquals(p.versions.size, p.versions.map { it.number }.toSet().size, "each version can be told apart")
        assertEquals(n + 1, p.versions.last().number)
        val end = agent(Scripted(app("// BUG"), app("// BUG 2")), Runner(), rounds = 1).let { it.run(it.change(p, "son")) }
        assertEquals("let v = $n", code(end))
    }

    @Test
    fun aProjectSavedByAnOlderRickKeepsItsLatestWorkingProgram() = runTest {
        val a = agent(Scripted(page + app("let v = 1"), app("let v = 2 // A"), app("// BUG"), app("// BUG"), app("// BUG")), Runner())
        val v2 = a.run(a.change(a.run(a.start("p", "oyun")), "A"))
        // Closed in the middle of change B, saved without the new fields.
        val end = a.run(a.change(v2, "B").copy(jobStart = null, base = null))
        assertEquals("let v = 2 // A", code(end))
        assertEquals(Stage.READY, end.stage)
    }

    // ---- slips put right before anything runs (D143) ----

    @Test
    fun aDeclaredWindowMemberLosesItsKeyword() {
        fun app(js: String) = FileBlocks.tidy("app.js", js)
        assertEquals("window.app = {\n  a: 1\n};", app("const window.app = {\n  a: 1\n};"))
        assertEquals("  window.game.state = 1;", app("  let window.game.state = 1;"))
        assertEquals("window.app = {\n  a: 1\n};", app("window.app {\n  a: 1\n};"))
        for (fine in listOf("window.app.start();", "if (window.app) {\n}", "window.app = {", "const app = window.app = {};", "const w = window.innerWidth;", "let windowed = 1;", "if (x) window.app == y;")) assertEquals(fine, app(fine))
        assertEquals("<p>const window.app = 1</p>", FileBlocks.tidy("index.html", "<p>const window.app = 1</p>"))
    }

    @Test
    fun jqueryStyleTestStepsBecomeRicksOwn() {
        fun t(js: String) = FileBlocks.tidy("tests.js", js)
        assertEquals("type('#boy', '1.75');", t("$('#boy').val('1.75');"))
        assertEquals("expect(val('#ad')).toBe('Ali');", t("expect($('#ad').val()).toBe('Ali');"))
        assertEquals("expect(text(\"#s\")).toContain('x');", t("expect($(\"#s\").text()).toContain('x');"))
        assertEquals("setChecked('#k', false);", t("$('#k').prop('checked', false);"))
        assertEquals("expect($('#k').classList.contains('a')).toBe(true);", t("expect($('#k').hasClass('a')).toBe(true);"))
        for (fine in listOf("$('#b').click();", "$('#b').value = '3';", "val('#b')", "window.app.val(3);")) assertEquals(fine, t(fine))
        // Only the tests are rewritten: what the program itself does is the program's business.
        assertEquals("$('#boy').val('1');", FileBlocks.tidy("app.js", "$('#boy').val('1');"))
    }

    @Test
    fun aRepeatedProblemIsToldAndGivenMoreFreedom() = runTest {
        val asked = mutableListOf<Pair<String, Float>>()
        val thinking = mutableListOf<Boolean>()
        val answers = ArrayDeque(listOf(page + app("// BUG"), app("// BUG 2"), app("// BUG 3"), app("let v = 1")))
        val engine = object : LlmEngine {
            override val id = "test"
            override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> = flow {
                asked += messages.last().content to config.temperature
                thinking += config.thinking
                // The third fix's thinking leads nowhere: it is asked for once more without.
                emit(if (thinking.size == 4 && config.thinking) "Bilemedim." else answers.removeFirst())
            }
        }
        val a = agent(engine, Runner())
        val end = a.run(a.start("p", "oyun"))
        assertEquals(Stage.READY, end.stage)
        assertEquals(listOf(WorkshopAgent.CAREFUL, WorkshopAgent.CAREFUL, WorkshopAgent.FREER, WorkshopAgent.FREER, WorkshopAgent.FREER), asked.map { it.second })
        assertEquals(listOf(false, false, true, true, false), thinking)
        assertFalse("exactly these problems came back" in asked[1].first)
        assertTrue("exactly these problems came back" in asked[2].first)
    }

    @Test
    fun aProgramDoesNotLeanOnRicksTestHelpers() {
        fun web(js: String) = listOf(CodeFile("index.html", "<body></body>"), CodeFile("app.js", js), CodeFile("tests.js", "test('a', () => { expect($('#a')).toBeTruthy(); });"))
        fun plain(js: String) = FileBlocks.standalone(web(js), "tests.js")
        assertEquals("const b = document.querySelector('#boy');", plain("const b = $('#boy');")[1].text)
        assertEquals("document.querySelectorAll('.kart').forEach(f);", plain("$$('.kart').forEach(f);")[1].text)
        assertEquals("document.addEventListener('DOMContentLoaded', function() { basla(); });", plain("$(function() { basla(); });")[1].text)
        assertEquals("document.addEventListener('DOMContentLoaded', () => { basla(); });", plain("$(document).ready(() => { basla(); });")[1].text)
        assertEquals(web("").last(), plain("$('#a')").last(), "the tests keep Rick's helper")
        for (own in listOf("const $ = s => document.querySelector(s);\n$('#a').hidden = true;", "const f = `${'$'}{a} ${'$'}(x)`;", "el.$('#a');")) assertEquals(own, plain(own)[1].text)

        fun found(js: String) = CodeSafety.check(WorkshopProject("p", "", "", CodeLanguage.WEB, web(js)))
        assertEquals(listOf("app.js: ${CodeSafety.JQUERY}"), found("kilo.val('3');"))
        for (js in listOf("b.click(function() { f(); });", "b.on('click', f);", "k.addClass('a');", "p.text('Merhaba');", "b.click(() => f());")) assertEquals(1, found(js).size, js)
        assertEquals(listOf("app.js: ${CodeSafety.TEST_HELPERS}"), found("const ad = val('#ad');"))
        for (js in listOf("b.click();", "b.addEventListener('click', f);", "k.classList.add('a');", "const r = await blob.text();", "function click(s) {}\nclick('#a');", "const app = { change(f) {} };\napp.change(x => x);")) assertEquals(emptyList(), found(js), js)
    }

    @Test
    fun anInitNobodyCallsIsCalled() {
        val app = "window.app = {\n    on: false,\n    init: function() {\n        this.on = true;\n    }\n};\n\nwindow.app = window.app;\n"
        fun js(app: String, tests: String = "test('a', () => { expect(window.app.on).toBeTruthy(); });") =
            FileBlocks.standalone(listOf(CodeFile("index.html", "<body><script src=\"app.js\"></script></body>"), CodeFile("app.js", app), CodeFile("tests.js", tests)), "tests.js")[1].text
        val fixed = js(app)
        assertTrue(fixed.trimEnd().endsWith("window.app.init();"), fixed)
        assertEquals(fixed, js(fixed), "only once")
        assertTrue(js("// init() starts it\n$app").trimEnd().endsWith("window.app.init();"))
        for (own in listOf("$app\nwindow.app.init();\n", "$app\ndocument.addEventListener('DOMContentLoaded', app.init);\n", "window.app = { on: true };\n")) assertEquals(own, js(own))
        val inTests = "test('a', () => { window.app.init(); expect(1).toBe(1); });"
        assertEquals(app, js(app, inTests))
        fun found(app: String) = CodeSafety.check(WorkshopProject("p", "", "", CodeLanguage.WEB, listOf(CodeFile("index.html", "<body></body>"), CodeFile("app.js", app), CodeFile("tests.js", inTests))))
        assertTrue("yalnız testlerde" in found(app).single())
        assertEquals(emptyList(), found("$app\nwindow.app.init();"))
    }

    @Test
    fun aMessageForSomethingNeverDoneIsFound() {
        fun found(js: String) = CodeSafety.check(WorkshopProject("p", "", "", CodeLanguage.WEB, listOf(CodeFile("index.html", "<body></body>"), CodeFile("app.js", js), CodeFile("tests.js", "test('a', () => { expect(text('#m')).toBe('Şifre kopyalandı!'); });"))))
        assertEquals(listOf("app.js: ${CodeSafety.FAKE_COPY}"), found("m.textContent = 'Şifre kopyalandı!';"))
        assertEquals(listOf("app.js: ${CodeSafety.FAKE_DOWNLOAD}"), found("m.textContent = 'Liste indirildi';"))
        for (js in listOf("navigator.clipboard.writeText(s).then(() => { m.textContent = 'Kopyalandı'; });", "document.execCommand('copy'); m.textContent = 'KOPYALANDI';", "a.download = 'liste.txt'; m.textContent = 'İndirildi';", "m.textContent = 'Kaydedildi';")) assertEquals(emptyList(), found(js), js)
    }

    /** The three programs that were not finished on 2026-12-22 (D143): each stood on one small thing for five or six rounds. */
    @Test
    fun whatStandsBetweenMembersIsAComma() {
        val broken = "window.app = {\n    items: [],\n\n    add: function(x) {\n        const o = {\n            a: 1\n        };\n        this.items.push(o);\n    }\n\n    // draws\n    render: function() {\n        go();\n    };\n};\n\nconst f = () => {\n    if (a) {\n        b();\n    };\n};"
        val fixed = FileBlocks.tidy("app.js", broken)
        assertTrue("        this.items.push(o);\n    },\n\n    // draws" in fixed, fixed)
        assertTrue("        go();\n    },\n};" in fixed, fixed)
        assertTrue("            a: 1\n        };" in fixed, "an object inside a function keeps its semicolon")
        assertTrue("        b();\n    };\n};" in fixed, "and so does a function outside")
        assertEquals(fixed, FileBlocks.tidy("app.js", fixed))
        val right = "const chars = {\n    upper: \"A-Z\",\n    set: {\n        a: 1\n    }\n};"
        assertEquals(right, FileBlocks.tidy("app.js", right))
    }

    @Test
    fun aHyphenAmongSymbolsIsASymbol() {
        assertEquals("""expect(/[!@#${'$'}%^&*()\-_=+\[\]{}<>?]/.test(s)).toBeFalsy();""", FileBlocks.tidy("tests.js", """expect(/[!@#${'$'}%^&*()-_=+\[\]{}<>?]/.test(s)).toBeFalsy();"""))
        for (same in listOf("/[A-Za-z0-9]/", "/[!-~]/", "/[!@#a-z]/", "/[^!@#\\-_]/", "x[(i)-_off]")) assertEquals(same, FileBlocks.tidy("tests.js", same))
    }

    @Test
    fun aRepairOfOneTestKeepsTheOthers() {
        fun t(name: String, body: String = "expect(1).toBe(1);") = "test('$name', () => {\n    $body\n});"
        val before = listOf(t("Başlar"), t("Durur"), t("Süre", "expect(app.on).toBeFalsy();")).joinToString("\n\n")
        val passed = setOf("Başlar", "Durur")
        val one = FileBlocks.keepTests(before, t("Süre", "expect(app.on).toBe(false);"), passed)
        assertEquals(listOf("Süre", "Başlar", "Durur"), Regex("test\\('(.*?)'").findAll(one).map { it.groupValues[1] }.toList(), one)
        assertEquals(t("Süre 2") + "\n\n" + t("Başlar") + "\n\n" + t("Durur") + "\n", FileBlocks.keepTests(before, t("Süre 2"), passed), "a failing test may be replaced")
        assertTrue("'Süre'" in FileBlocks.keepTests(before, t("Başlar") + "\n" + t("Durur"), passed), "but not just dropped")
        assertEquals(before, FileBlocks.keepTests(before, before, passed))
        val shared = "const S = 1;\n" + before
        assertEquals(t("Süre"), FileBlocks.keepTests(shared, t("Süre"), passed), "tests that share something are not taken apart")
    }

    @Test
    fun aClickNobodyListensToIsTheProgramsFault() {
        fun report(message: String) = RunReport(tests = listOf(TestResult("VKİ", false, message, incompatible = true)))
        assertTrue(report("gelen null").repairTestsFirst("tests.js"))
        assertFalse(report("gelen null — \"#hesapla\" öğesine tıklandı ama ${WorkshopBox.DEAD_CLICK}").repairTestsFirst("tests.js"))
        assertFalse(report("gelen null — \"#tas\" düğmesi o anda ${WorkshopBox.OFF_CLICK}").repairTestsFirst("tests.js"))
        assertTrue(WorkshopBox.DEAD_CLICK in WorkshopBox.page(WorkshopProject("p", "", "", CodeLanguage.WEB, listOf(CodeFile("index.html", "<body></body>"))), WorkshopBox.Mode.CHECK, "t"), "the page uses the same words")
        assertTrue(WorkshopBox.OFF_CLICK in WorkshopBox.page(WorkshopProject("p", "", "", CodeLanguage.WEB, listOf(CodeFile("index.html", "<body></body>"))), WorkshopBox.Mode.CHECK, "t"), "the page uses the same words")
    }
}
