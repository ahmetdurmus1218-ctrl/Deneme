package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.GenerationConfig
import io.github.ahmetdurmus1218.jarvis.core.llm.LlmEngine
import io.github.ahmetdurmus1218.jarvis.core.workshop.CodeFile
import io.github.ahmetdurmus1218.jarvis.core.workshop.CodeLanguage
import io.github.ahmetdurmus1218.jarvis.core.workshop.CodeRunner
import io.github.ahmetdurmus1218.jarvis.core.workshop.FileBlocks
import io.github.ahmetdurmus1218.jarvis.core.workshop.RunReport
import io.github.ahmetdurmus1218.jarvis.core.workshop.Stage
import io.github.ahmetdurmus1218.jarvis.core.workshop.TestResult
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopAgent
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopProject
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopPrompts
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** D138: what real runs with a phone model showed, kept away. */
class WorkshopChangeSafetyTest {
    private class Scripted(vararg answers: String) : LlmEngine {
        val queue = ArrayDeque(answers.toList())
        val asked = mutableListOf<List<ChatMessage>>()
        override val id = "scripted"
        override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> = flow {
            asked += messages
            emit(queue.removeFirstOrNull() ?: "")
        }
    }

    /** Passes unless app.js says BROKEN. */
    private class Runner : CodeRunner {
        override fun available(language: CodeLanguage) = true
        override suspend fun run(project: WorkshopProject): RunReport {
            val broken = project.file("app.js")?.text?.contains("BROKEN") == true
            return RunReport(tests = listOf(TestResult("Oyun başlar", !broken, if (broken) "başlamadı" else "")))
        }
    }

    private val working = "<<<FILE index.html>>>\n<!doctype html><html><body><script src=\"app.js\"></script></body></html>\n<<<END>>>\n" +
        "<<<FILE app.js>>>\nlet skor = 0;\n<<<END>>>\n<<<FILE tests.js>>>\ntest('Oyun başlar', () => expect(1).toBe(1));\n<<<END>>>"

    private fun agent(engine: LlmEngine, rounds: Int = 2): WorkshopAgent {
        var t = 1000L
        return WorkshopAgent(engine, Runner(), { }, { t++ }, maxRounds = rounds)
    }

    @Test
    fun aChangeThatNeverPassesGivesTheWorkingProgramBack() = runTest {
        val broken = "<<<FILE app.js>>>\n// BROKEN 1\n<<<END>>>"
        val engine = Scripted(working, broken, broken.replace("1", "2"), broken.replace("1", "3"))
        val a = agent(engine)
        val ready = a.run(a.start("p", "Yılan oyunu yap"))
        assertEquals(Stage.READY, ready.stage)
        val done = a.run(a.change(ready, "duvarlardan geçsin"))
        assertEquals(Stage.READY, done.stage, done.steps.joinToString { it.text })
        assertEquals("let skor = 0;", done.file("app.js")!!.text)
        assertTrue(done.playable)
        assertTrue(done.steps.any { "çalışan önceki hâli" in it.text })
    }

    @Test
    fun aChangeTheModelCannotWriteLeavesTheProgramReady() = runTest {
        val a = agent(Scripted(working, ""))
        val ready = a.run(a.start("p", "Sayaç yap"))
        val done = a.run(a.change(ready, "renkli olsun"))
        assertEquals(Stage.READY, done.stage)
        assertTrue(done.playable)
    }

    @Test
    fun wrappersAroundAFileAreTakenOff() {
        val files = FileBlocks.parse(
            "<<<FILE app.js>>>\n```javascript\n<script>\nlet a = 1;\n</script>\n```\n<<<END>>>\n" +
                "<<<FILE style.css>>>\n<style>\nbody{color:red}\n</style>\n<<<END>>>\n" +
                "<<<FILE index.html>>>\n<!doctype html><html><body><script>let b = 2;</script></body></html>\n<<<END>>>",
            CodeLanguage.WEB,
        )
        assertEquals("let a = 1;", files.first { it.path == "app.js" }.text)
        assertEquals("body{color:red}", files.first { it.path == "style.css" }.text)
        assertTrue(files.first { it.path == "index.html" }.text.contains("<script>let b = 2;</script>"), "an HTML page keeps its tags")
    }

    /** What the platform does for a stuck job: the strong brain replaces the usual one behind the same engine. */
    private class Switch(var current: LlmEngine) : LlmEngine {
        override val id get() = current.id
        override fun stream(messages: List<ChatMessage>, config: GenerationConfig) = current.stream(messages, config)
    }

    @Test
    fun aStuckJobIsHandedToTheStrongerBrain() = runTest {
        val broken = "<<<FILE app.js>>>\n// BROKEN\n<<<END>>>"
        val small = Scripted(working.replace("let skor = 0;", "// BROKEN"), broken, broken)
        val strong = Scripted("<<<FILE app.js>>>\nlet skor = 1;\n<<<END>>>")
        val engine = Switch(small)
        var asked = 0
        var t = 0L
        val a = WorkshopAgent(engine, Runner(), { }, { t++ }, maxRounds = 6, stronger = { asked++; engine.current = strong; "Gemma 4 12B" })
        val done = a.run(a.start("p", "Yılan oyunu yap"))
        assertEquals(Stage.READY, done.stage, done.steps.joinToString { it.text })
        assertEquals(1, asked)
        assertEquals(1, strong.asked.size, "the strong brain wrote the fix")
        assertTrue(done.escalated)
        assertTrue(done.steps.any { "Gemma 4 12B" in it.text })
        assertTrue(small.asked.size <= 3, "the small brain was not kept going in circles: ${small.asked.size}")
    }

    @Test
    fun withNoStrongerBrainTheJobEndsAsBefore() = runTest {
        val broken = "<<<FILE app.js>>>\n// BROKEN\n<<<END>>>"
        var t = 0L
        val a = WorkshopAgent(Scripted(working.replace("let skor = 0;", "// BROKEN"), broken, broken), Runner(), { }, { t++ }, maxRounds = 2, stronger = { null })
        val done = a.run(a.start("p", "Yılan oyunu yap"))
        assertEquals(Stage.NEEDS_WORK, done.stage)
        assertTrue(!done.escalated)
    }

    @Test
    fun nothingWrittenIsTriedAgainByTheStrongerBrain() = runTest {
        val engine = Switch(Scripted(""))
        var t = 0L
        val a = WorkshopAgent(engine, Runner(), { }, { t++ }, stronger = { engine.current = Scripted(working); "Qwen 3.5 9B" })
        val done = a.run(a.start("p", "Not defteri yap"))
        assertEquals(Stage.READY, done.stage, done.steps.joinToString { it.text })
    }

    @Test
    fun filesMarkedWithoutTheWordFileAreRead() {
        val files = FileBlocks.parse(
            "<<<index.html>>>\n<!doctype html><html><body></body></html>\n<<<END>>>\n<<<app.js>>>\nlet a = 1;\n<<<END>>>\n<<< tests.js >>>\ntest('a', () => expect(1).toBe(1));\n<<<END>>>",
            CodeLanguage.WEB,
        )
        assertEquals(listOf("index.html", "app.js", "tests.js"), files.map { it.path })
        assertEquals(emptyList(), FileBlocks.parse("<<<END>>>\nx\n<<<END>>>", CodeLanguage.WEB))
    }

    @Test
    fun filesWithOneEndAtTheBottomAreEachRead() {
        // Gemma 4 12B: four files, one END after the last; everything used to land in index.html.
        val files = FileBlocks.parse(
            "<<<FILE index.html>>>\n<!doctype html><html><body></body></html>\n<<<FILE app.js>>>\nlet a = 1;\n\n<<<FILE tests.js>>>\ntest('a', () => expect(1).toBe(1));\n<<<END>>>",
            CodeLanguage.WEB,
        )
        assertEquals(listOf("index.html", "app.js", "tests.js"), files.map { it.path })
        assertEquals("let a = 1;", files[1].text)
        // A last file with no END was cut off and is not used.
        assertEquals(listOf("app.js"), FileBlocks.parse("<<<FILE app.js>>>\nlet a = 1;\n<<<END>>>\n<<<FILE b.js>>>\nlet b =", CodeLanguage.WEB).map { it.path })
    }

    @Test
    fun aHomeMadeTestRunnerIsTakenOutOfTheTests() {
        val js = "function test(name, fn) {\n  try { fn(); } catch (e) { assert(false, `x \${e} }`); }\n}\nfunction expect(v) {\n  return { toBe: (x) => assert(v === x, \"}\") };\n}\n" +
            "test('a', () => expect(1).toBe(1));\nfunction helper() { return 1; }\n"
        val out = FileBlocks.tidy("tests.js", js)
        assertEquals("test('a', () => expect(1).toBe(1));\nfunction helper() { return 1; }\n", out)
        assertEquals(js, FileBlocks.tidy("app.js", js), "only the tests file")
        val copied = "function ${'$'}('#id') { return document.querySelector('#id'); }\nfunction click('#id') { ${'$'}('#id').click(); }\ntest('b', () => expect(text('#n')).toBe('0'));\n"
        assertEquals("test('b', () => expect(text('#n')).toBe('0'));\n", FileBlocks.tidy("tests.js", copied))
    }

    @Test
    fun theFixShowsTheLinesAnErrorPointsTo() {
        val p = WorkshopProject(
            "p", "Yılan", "yılan", CodeLanguage.WEB,
            listOf(CodeFile("app.js", (1..10).joinToString("\n") { "satir$it();" }), CodeFile("tests.js", "test('a', () => expect(1).toBe(1));")),
        )
        val report = RunReport(errors = listOf("app.js:6:3: Uncaught SyntaxError: Invalid or unexpected token"), tests = listOf(TestResult("a", true)))
        val shown = WorkshopPrompts.excerpts(p, report)
        assertTrue(shown.contains(">6| satir6();"), shown)
        assertTrue(shown.contains(" 3| satir3();") && shown.contains(" 9| satir9();"), shown)
        assertTrue(WorkshopPrompts.fix(p, report, 10_000).last().content.contains(">6| satir6();"))
    }

    @Test
    fun anEmptyElementPointsTheFixAtTheCodeThatShouldFillIt() {
        // Su takibi: the app computed its message but never wrote it to #mesaj; three repair rounds missed it.
        val app = "window.app = { render() {\n  const m = document.getElementById('mesaj');\n  this.mesaj = 'Başla';\n} };"
        val p = WorkshopProject(
            "p", "Su", "su", CodeLanguage.WEB,
            listOf(CodeFile("app.js", app), CodeFile("tests.js", "test('a', () => expect(text('#mesaj')).toContain('Başla'));")),
        )
        val report = RunReport(tests = listOf(TestResult("a", false, "\"\" içinde Başla yok — \"#mesaj\" öğesinin metni boş; uygulama bu öğeye hiç yazmıyor olabilir")))
        val shown = WorkshopPrompts.excerpts(p, report)
        assertTrue(shown.contains("app.js:2| const m = document.getElementById('mesaj');"), shown)
        assertTrue(shown.contains("app.js:3| this.mesaj = 'Başla';"), shown)
        val none = WorkshopPrompts.excerpts(p, report.copy(tests = listOf(TestResult("a", false, "\"\" içinde x yok — \"#skor\" öğesinin metni boş; uygulama bu öğeye hiç yazmıyor olabilir"))))
        assertTrue(none.contains("hiçbiri"), none)
    }

    @Test
    fun theCodeAFailingTestCallsIsShown() {
        val app = "window.app = {\n  dx: 1, nextDx: 1,\n  update() {\n    this.dx = this.nextDx;\n    move(this.dx);\n  },\n};"
        val tests = "test('Duvara çarpınca biter', () => {\n  window.app.dx = -1;\n  window.app.update();\n  expect(window.app.over).toBeTruthy();\n});\ntest('Başka', () => expect(1).toBe(1));"
        val p = WorkshopProject("p", "Yılan", "yılan", CodeLanguage.WEB, listOf(CodeFile("app.js", app), CodeFile("tests.js", tests)))
        val report = RunReport(tests = listOf(TestResult("Duvara çarpınca biter", false, "doğru değer bekleniyordu, gelen false"), TestResult("Başka", true)))
        val shown = WorkshopPrompts.excerpts(p, report)
        assertTrue(shown.contains("update(), which a failing test calls") && shown.contains("4|     this.dx = this.nextDx;"), shown)
    }

    @Test
    fun aFunctionThatIsNeverCalledIsPointedOut() {
        // Yılan: handleInput applied the arrow keys but nothing called it, so the arrows did nothing.
        val app = "function update() { move(); }\nfunction move() {}\nfunction handleInput() { app.dx = app.nextDx; }\nsetInterval(update, 150);"
        val p = WorkshopProject(
            "p", "Yılan", "yılan", CodeLanguage.WEB,
            listOf(CodeFile("index.html", "<button onclick=\"start()\">Başla</button>"), CodeFile("app.js", app + "\nfunction start() {}"), CodeFile("tests.js", "test('a', () => expect(1).toBe(1));")),
        )
        assertEquals(listOf("handleInput"), WorkshopPrompts.unusedFunctions(p))
        val failed = RunReport(tests = listOf(TestResult("a", false, "beklenen 0, gelen 1")))
        assertTrue(WorkshopPrompts.excerpts(p, failed).contains("handleInput"))
        assertTrue(!WorkshopPrompts.excerpts(p, RunReport(tests = listOf(TestResult("a", true)))).contains("handleInput"))
    }

    @Test
    fun aModelThatFixesOnlyTheProgramInATestRoundIsHeard() = runTest {
        // The first check says only "a test could not be verified" (a test called a function the program lacks):
        // a test-first round. The model answers with app.js alone, and that answer is used.
        var runs = 0
        val runner = object : CodeRunner {
            override fun available(language: CodeLanguage) = true
            override suspend fun run(project: WorkshopProject): RunReport {
                runs++
                return if (project.file("app.js")!!.text.contains("function basla"))
                    RunReport(tests = listOf(TestResult("Başlar", true)))
                else RunReport(testIssues = listOf("tests.js:1: ReferenceError: basla is not defined"), tests = listOf(TestResult("Başlar", false)))
            }
        }
        var t = 0L
        val engine = Scripted(working, "<<<FILE app.js>>>\nfunction basla() {}\n<<<END>>>")
        val a = WorkshopAgent(engine, runner, { }, { t++ }, maxRounds = 2)
        val done = a.run(a.start("p", "Oyun yap"))
        assertEquals(Stage.READY, done.stage, done.steps.joinToString { it.text })
        assertEquals(2, runs)
    }
}
