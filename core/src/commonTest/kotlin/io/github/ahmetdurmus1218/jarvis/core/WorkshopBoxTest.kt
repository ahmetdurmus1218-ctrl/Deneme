package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore
import io.github.ahmetdurmus1218.jarvis.core.workshop.BoxHost
import io.github.ahmetdurmus1218.jarvis.core.workshop.BoxRunner
import io.github.ahmetdurmus1218.jarvis.core.workshop.BoxUnavailable
import io.github.ahmetdurmus1218.jarvis.core.workshop.CodeFile
import io.github.ahmetdurmus1218.jarvis.core.workshop.CodeLanguage
import io.github.ahmetdurmus1218.jarvis.core.workshop.CodeSafety
import io.github.ahmetdurmus1218.jarvis.core.workshop.RunReport
import io.github.ahmetdurmus1218.jarvis.core.workshop.Stage
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopBox
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopProject
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WorkshopBoxTest {
    private fun web(vararg files: Pair<String, String>) =
        WorkshopProject("p1", "Deneme", "deneme", CodeLanguage.WEB, files.map { CodeFile(it.first, it.second) })

    private fun py(vararg files: Pair<String, String>) =
        WorkshopProject("p2", "Deneme", "deneme", CodeLanguage.PYTHON, files.map { CodeFile(it.first, it.second) })

    // ---- the page ----

    @Test
    fun localCssAndJsGoInsideThePageAndTheCspComesFirst() {
        val p = web(
            "index.html" to """<!doctype html><html><head><title>T</title><link rel="stylesheet" href="./style.css"></head><body><script src="app.js"></script></body></html>""",
            "style.css" to "body{color:red} </style> x",
            "app.js" to "var s = '</script>'; var c = '<!-- x';",
            "tests.js" to "test('a', () => {});",
        )
        val html = WorkshopBox.page(p, WorkshopBox.Mode.CHECK, "n1")
        val csp = html.indexOf("Content-Security-Policy")
        assertTrue(csp in 0 until html.indexOf("<title>"), "the CSP meta comes before anything of the program")
        assertTrue(html.indexOf("<script>") in csp until html.indexOf("<title>"), "the harness runs first")
        assertTrue("<style data-file=\"style.css\">" in html && "<\\/style> x" in html)
        assertTrue("<script data-file=\"app.js\">" in html && "'<\\/script>'" in html && "<\\!-- x" in html)
        assertFalse("src=\"app.js\"" in html)
        assertTrue("<script data-file=\"tests.js\">" in html, "tests are added when checking")
        assertTrue(html.indexOf("data-file=\"tests.js\"") < html.lastIndexOf("</body>"))
        val use = WorkshopBox.page(p, WorkshopBox.Mode.USE, "n1")
        assertFalse("data-file=\"tests.js\"" in use, "the user page does not load the test file")
        assertFalse("test('a', () => {});" in use, "the user page also omits the test body")
    }

    @Test
    fun outsideAndMissingFilesAreLeftAlone() {
        val p = web("index.html" to """<html><body><script src="https://cdn.example/x.js"></script><script src="yok.js"></script></body></html>""")
        val html = WorkshopBox.page(p, WorkshopBox.Mode.USE, "n")
        assertTrue("""src="https://cdn.example/x.js"""" in html)
        assertTrue("""src="yok.js"""" in html)
    }

    @Test
    fun aPageWithoutHeadStillGetsTheHarnessFirst() {
        val html = WorkshopBox.page(web("index.html" to "<button>Bas</button>"), WorkshopBox.Mode.USE, "n")
        assertTrue(html.startsWith("<!doctype html><head><meta charset"))
    }

    @Test
    fun pythonPageCarriesTheFilesAsData() {
        val p = py("main.py" to "print('</script><!--')", "tests.py" to "def test_a():\n    assert True\n")
        val html = WorkshopBox.page(p, WorkshopBox.Mode.CHECK, "n")
        assertTrue(WorkshopBox.PYTHON_CSP in html)
        assertTrue("""<script src="pyodide/pyodide.js"></script>""" in html)
        val data = html.substringAfter("""id="rick-files">""").substringBefore("</script>")
        assertFalse("</script" in data || "<!--" in data)
        assertTrue("tests.py" in data)
        assertFalse("tests.py" in WorkshopBox.page(p, WorkshopBox.Mode.USE, "n").substringAfter("""id="rick-files">""").substringBefore("</script>"))
    }

    @Test
    fun theHarnessGetsItsValuesAsStrings() {
        val h = WorkshopBox.harness(WorkshopBox.Mode.CHECK, "a\"b</script>", "id")
        val lt = "\\" + "u003c" // "<" written as a JS escape, so the value cannot end the script
        assertTrue("MODE=\"check\", NONCE=\"a\\\"b${lt}/script>\", SCOPE=\"id\"" in h, h.lines().take(4).joinToString("\n"))
    }

    // ---- messages ----

    @Test
    fun reportsAreReadOnlyWithTheRightNonce() {
        val text = """{"type":"report","nonce":"n1","errors":["x"],"tests":[{"name":"a","passed":true},{"name":"b","passed":false,"message":"m"}],"output":"çıktı","blocked":["https://e.com/ (connect-src)"]}"""
        val m = WorkshopBox.parse(text, "n1")
        assertIs<WorkshopBox.Message.Report>(m)
        assertEquals(1, m.report.passed)
        assertEquals("m", m.report.tests[1].message)
        assertEquals("çıktı", m.report.output)
        assertTrue(m.report.leaves)
        assertNull(WorkshopBox.parse(text, "other"), "a message without this run's nonce is ignored")
        assertNull(WorkshopBox.parse("not json", "n1"))
        // The PC's WebView passes the JS arguments as a JSON array.
        val wrapped = "[" + kotlinx.serialization.json.JsonPrimitive("""{"type":"ready","nonce":"n1"}""") + "]"
        assertEquals(WorkshopBox.Message.Ready, WorkshopBox.parse(wrapped, "n1"))
        assertIs<WorkshopBox.Message.Unavailable>(WorkshopBox.parse("""{"type":"unavailable","nonce":"n1","message":"wasm"}""", "n1"))
    }

    @Test
    fun hugeReportsAreCut() {
        val many = (1..100).joinToString(",") { "\"e$it\"" }
        val m = WorkshopBox.parse("""{"type":"report","nonce":"n","errors":[$many],"output":"${"x".repeat(10_000)}"}""", "n") as WorkshopBox.Message.Report
        assertEquals(WorkshopBox.MAX_ITEMS, m.report.errors.size)
        assertEquals(WorkshopBox.MAX_OUTPUT, m.report.output.length)
    }

    // ---- leaving the box ----

    @Test
    fun codeThatReachesOutIsNeverOpened() {
        fun leaves(js: String) = RunReport(checks = CodeSafety.check(web("index.html" to "<html></html>", "tests.js" to "", "app.js" to js))).leaves
        assertTrue(leaves("fetch('https://x')"))
        assertTrue(leaves("new RTCPeerConnection()"))
        assertTrue(leaves("document.createElement('iframe')"))
        assertTrue(leaves("location.href = 'https://evil.example'"))
        assertFalse(leaves("window.open('x')"), "a new window is refused anyway; it is a problem, not an escape")
        assertFalse(leaves("let a = 1;"))
        assertFalse(RunReport(checks = listOf("tests.js: " + CodeSafety.NO_TESTS)).leaves, "a missing test is a problem, not an escape")
        assertFalse(RunReport(checks = CodeSafety.check(py("main.py" to "x = input()", "tests.py" to ""))).leaves)
        assertTrue(RunReport(checks = CodeSafety.check(py("main.py" to "import socket", "tests.py" to ""))).leaves)
        assertFalse(RunReport(blocked = listOf("inline (script-src)")).leaves)
    }

    // ---- the runner ----

    private class FakeHost(private val answer: ((String) -> Unit, String, String) -> Unit) : BoxHost {
        var opened = 0
        var closed = 0
        override fun pythonInstalled() = false
        override suspend fun open(html: String, csp: String, onMessage: (String) -> Unit) {
            opened++
            val nonce = html.substringAfter("NONCE=\"").substringBefore('"')
            answer(onMessage, nonce, html)
        }
        override suspend fun close() { closed++ }
    }

    @Test
    fun theRunnerReturnsTheReportAndAlwaysClosesTheBox() = runTest {
        val host = FakeHost { post, nonce, _ ->
            post("""{"type":"report","nonce":"wrong","tests":[]}""")
            post("""{"type":"report","nonce":"$nonce","tests":[{"name":"a","passed":true}]}""")
        }
        val r = BoxRunner(host).run(web("index.html" to "<html></html>"))
        assertEquals(1, r.passed)
        assertEquals(1, host.closed)
    }

    @Test
    fun noAnswerIsATimeOut() = runTest {
        val host = FakeHost { _, _, _ -> }
        val r = BoxRunner(host, webTimeoutMs = 1_000).run(web("index.html" to "<html></html>"))
        assertTrue(r.timedOut)
        assertEquals("Test penceresinden açılış yanıtı alınamadı", r.summary(), "the control program did not answer either")
        assertEquals(2, host.closed)
    }

    /** Answers like a real window: a program with a loop at its start never reports; every other one passes. */
    private fun window(startsFor: (Int) -> Boolean = { true }): FakeHost {
        var n = 0
        return FakeHost { post, nonce, html ->
            if (startsFor(++n)) {
                post("""{"type":"ready","nonce":"$nonce"}""")
                if ("while(true)" !in html.substringAfter("data-file") && "while True" !in html) {
                    post("""{"type":"report","nonce":"$nonce","tests":[{"name":"ok","passed":true}]}""")
                }
            }
        }
    }

    @Test
    fun aProgramThatLoopsWhileLoadingIsTheProgramsFault() = runTest {
        val host = window()
        val r = BoxRunner(host, webTimeoutMs = 1_000).run(web("index.html" to "<html><body><script src=\"app.js\"></script></body></html>", "app.js" to "while(true){}"))
        assertNull(r.testEnvironmentError)
        assertEquals(BoxRunner.HUNG_LOADING, r.summary())
        assertFalse(r.ok)
        assertFalse(r.repairTestsFirst("tests.js"), "the program is fixed, not its tests")
        assertEquals(2, host.opened, "the program, then the control program")
        assertEquals(2, host.closed)
    }

    @Test
    fun aWindowThatFailedToOpenOnceIsNotBlamedOnTheProgram() = runTest {
        val host = window(startsFor = { it > 1 })
        val r = BoxRunner(host, webTimeoutMs = 1_000).run(web("index.html" to "<html></html>"))
        assertTrue(r.ok, r.summary())
        assertEquals(3, host.opened)
    }

    @Test
    fun aStartedTestWithoutReportIsSeparateFromMissingStartup() = runTest {
        val host = FakeHost { post, nonce, _ ->
            post("""{"type":"ready","nonce":"$nonce"}""")
            post("""{"type":"check_started","nonce":"$nonce"}""")
        }
        val r = BoxRunner(host, webTimeoutMs = 1_000).run(web("index.html" to "<html></html>"))
        assertTrue(r.timedOut)
        assertEquals(BoxRunner.HUNG, r.summary())
        assertNull(r.testEnvironmentError)
        assertEquals(1, host.opened, "the checks started: no need to ask whether the window works")
        assertEquals(1, host.closed)
    }

    @Test
    fun pythonWithoutItsRuntimeIsUnavailable() = runTest {
        val runner = BoxRunner(FakeHost { _, _, _ -> })
        assertFalse(runner.available(CodeLanguage.PYTHON))
        assertFailsWith<BoxUnavailable> { runner.run(py("main.py" to "print(1)")) }
        val failing = BoxRunner(FakeHost { post, nonce, _ -> post("""{"type":"unavailable","nonce":"$nonce","message":"no wasm"}""") })
        assertFailsWith<BoxUnavailable> { failing.run(web("index.html" to "<html></html>")) }
    }

    // ---- the store ----

    private class MapStore : TextStore {
        val map = mutableMapOf<String, String>()
        override fun read(name: String) = map[name]
        override fun write(name: String, text: String) { map[name] = text }
    }

    @Test
    fun projectsAreSavedListedAndDeleted() {
        val s = WorkshopStore(MapStore())
        val a = web("index.html" to "<html></html>").copy(id = "a", updatedAt = 1)
        val b = a.copy(id = "b", title = "İkinci", stage = Stage.READY, report = RunReport(tests = listOf(io.github.ahmetdurmus1218.jarvis.core.workshop.TestResult("t", true))), updatedAt = 2)
        s.save(a); s.save(b)
        assertEquals(listOf("b", "a"), s.list().map { it.id })
        assertEquals("1/1 test geçti", s.list().first().summary)
        assertEquals(b, s.load("b"))
        s.delete("a")
        assertEquals(listOf("b"), s.list().map { it.id })
        assertNull(s.load("a"))
        assertNull(s.load("../settings"), "ids are only letters, digits and dashes")
    }
}
