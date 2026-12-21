package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.workshop.BoxRunner
import io.github.ahmetdurmus1218.jarvis.core.workshop.CodeFile
import io.github.ahmetdurmus1218.jarvis.core.workshop.CodeLanguage
import io.github.ahmetdurmus1218.jarvis.core.workshop.CodeSafety
import io.github.ahmetdurmus1218.jarvis.core.workshop.RunReport
import io.github.ahmetdurmus1218.jarvis.core.workshop.TestResult
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopBox
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopProject
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopPrompts
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The phone's snake game failed on Rick's own test setup: these keep those causes away. */
class WorkshopTestToolsTest {
    private fun web(tests: String, app: String = "let n = 0;") = WorkshopProject(
        "p", "Yılan", "yılan oyunu", CodeLanguage.WEB,
        listOf(CodeFile("index.html", "<!doctype html><html><body><script src=\"app.js\"></script></body></html>"), CodeFile("app.js", app), CodeFile("tests.js", tests)),
    )

    @Test
    fun aHomeMadeExpectOrRunnerIsCaughtBeforeRunning() {
        val own = CodeSafety.check(web("function expect(v) { return { toBe(x) {} }; }\ntest('a', () => expect(1).toBe(1));"))
        assertTrue(own.any { it.startsWith("tests.js: ") && it.endsWith(CodeSafety.OWN_TOOLS) }, own.toString())
        val consoleOnly = CodeSafety.check(web("const ok = 1 === 1;\nconsole.log(ok ? '✓ Başlangıç' : '❌ Başlangıç');"))
        assertTrue(consoleOnly.any { it.endsWith(CodeSafety.NO_TEST_CALLS) }, consoleOnly.toString())
        assertFalse(RunReport(checks = own).leaves, "this is a test problem, not a program leaving the box")
    }

    @Test
    fun ordinaryTestsAndAppNamesPass() {
        val fine = CodeSafety.check(web(
            "test('Başlar', () => { click('#basla'); expect(text('#durum')).toBe('Oyun devam ediyor...'); });\nit(\"İkinci\", async () => { await wait(10); });",
            app = "function text(x) { return x; }\nconst testMode = false;\nfunction tester() {}",
        ))
        assertTrue(fine.isEmpty(), fine.toString())
    }

    @Test
    fun aLocalVariableNamedLikeATestToolIsNotATestRunner() {
        val local = CodeSafety.check(web(
            "test('Ekler', () => { expect(1).toBe(1); });",
            app = "function toggle(id) {\n  const it = items.find(x => x.id === id);\n  if (it) it.done = !it.done;\n}",
        ))
        assertTrue(local.isEmpty(), local.toString())
        val global = CodeSafety.check(web("test('a', () => { expect(1).toBe(1); });", app = "var expect = null;\nwindow.test = function () {};"))
        assertTrue(global.any { it.startsWith("app.js: ") && it.endsWith(CodeSafety.OWN_TOOLS) }, global.toString())
    }

    @Test
    fun aFailedTestIsRunAloneAndItsFreshResultCounts() = runTest {
        val project = web("test('a', () => {}); test('b', () => {}); test('c', () => {});")
        val all = RunReport(errors = listOf("app hatası"), tests = listOf(
            TestResult("a", true), TestResult("b", false, "gelen Oyun devam ediyor"), TestResult("c", false, "gerçek hata"),
        ))
        val asked = mutableListOf<Int>()
        val out = BoxRunner.isolate(project, all) { i ->
            asked += i
            RunReport(tests = listOf(if (i == 1) TestResult("b", true) else TestResult("c", false, "gerçek hata")))
        }
        assertEquals(listOf(1, 2), asked)
        assertEquals(listOf(true, true, false), out.tests.map { it.passed })
        assertEquals(listOf("app hatası"), out.errors)
    }

    @Test
    fun incompatibleTestsAreNotRerunButBehaviorFailuresStillAre() = runTest {
        val p = web("test('x', () => {});")
        val all = RunReport(tests = listOf(
            TestResult("bilinmeyen araç", false, incompatible = true),
            TestResult("gerçek fark", false),
        ))
        val replayed = mutableListOf<Int>()
        val out = BoxRunner.isolate(p, all) { index ->
            replayed += index
            RunReport(tests = listOf(TestResult("gerçek fark", true)))
        }
        assertEquals(listOf(1), replayed)
        assertEquals(1, out.inconclusive)
        assertFalse(out.ok)
        assertTrue(out.repairTestsFirst(p.testFile))
    }

    @Test
    fun parserSeparatesBadTestContractFromAppErrors() {
        val raw = """{"nonce":"n","type":"report","errors":[],"testIssues":["tests.js:1: Sözdizimi"],"tests":[{"name":"x","passed":false,"incompatible":true,"message":"NaN"}]}"""
        val report = (WorkshopBox.parse(raw, "n") as WorkshopBox.Message.Report).report
        assertEquals(listOf("tests.js:1: Sözdizimi"), report.testIssues)
        assertEquals(2, report.inconclusive)
        assertTrue(report.problems().any { "Test doğrulanamadı" in it && "NaN" in it })
        assertTrue(report.repairTestsFirst("tests.js"))
        assertFalse(report.copy(errors = listOf("app.js:1: hata")).repairTestsFirst("tests.js"))
        assertFalse(report.ok)
    }

    @Test
    fun nothingIsRunAgainWhenAllPassedOrForPython() = runTest {
        val ok = RunReport(tests = listOf(TestResult("a", true), TestResult("b", true)))
        assertEquals(ok, BoxRunner.isolate(web(""), ok) { error("not needed") })
        val py = web("").copy(language = CodeLanguage.PYTHON)
        val bad = RunReport(tests = listOf(TestResult("a", false), TestResult("b", false)))
        assertEquals(bad, BoxRunner.isolate(py, bad) { error("not for Python") })
    }

    @Test
    fun theCheckPageLocksTheToolsAndRunsTheClockOnlyThere() {
        val project = web("test('a', () => {});")
        val check = WorkshopBox.page(project, WorkshopBox.Mode.CHECK, "n", only = 2)
        assertTrue("ONLY=2, CLOCK=true" in check, "the only-one test and the clock are set")
        val use = WorkshopBox.page(project, WorkshopBox.Mode.USE, "n")
        assertTrue("ONLY=-1, CLOCK=false" in use, "the program in use keeps real time")
    }

    @Test
    fun theModelIsToldEveryMatcherTheClockAndToUseRicksTests() {
        val p = WorkshopPrompts.system(CodeLanguage.WEB)
        for (m in listOf("toBeGreaterThanOrEqual", "toBeLessThanOrEqual", ".not", "advance(ms)", "never write", "freshly loaded page")) assertTrue(m in p, m)
    }
}
