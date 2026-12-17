package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.workshop.CodeFile
import io.github.ahmetdurmus1218.jarvis.core.workshop.CodeLanguage
import io.github.ahmetdurmus1218.jarvis.core.workshop.RunReport
import io.github.ahmetdurmus1218.jarvis.core.workshop.Stage
import io.github.ahmetdurmus1218.jarvis.core.workshop.TestResult
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopBox
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopExport
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopProject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WorkshopExportTest {
    private val ready = WorkshopProject(
        id = "p1", title = "Sayaç: oyun!", request = "sayaç yap", language = CodeLanguage.WEB,
        files = listOf(
            CodeFile("index.html", "<!doctype html><html><head><link rel=\"stylesheet\" href=\"style.css\"></head><body><button id=b>0</button><script src=\"app.js\"></script></body></html>"),
            CodeFile("style.css", "button{font-size:40px}"),
            CodeFile("app.js", "b.onclick=()=>b.textContent=+b.textContent+1"),
            CodeFile("data.json", "{\"best\":3}"),
            CodeFile("tests.js", "test('x',()=>{})"),
        ),
        stage = Stage.READY,
        report = RunReport(tests = listOf(TestResult("x", true))),
    )

    @Test
    fun theAppIsTheCheckedPageWithTheBoxRules() {
        assertNull(WorkshopExport.problem(ready))
        val files = WorkshopExport.files(ready)
        val index = files.getValue("index.html").decodeToString()
        assertTrue(WorkshopBox.WEB_CSP in index, "the page keeps the no-network rule")
        assertTrue("button{font-size:40px}" in index && "b.onclick" in index, "CSS and JS are inside the page")
        assertTrue(index.indexOf("Content-Security-Policy") < index.indexOf("<style"), "the rule comes before anything runs")
        assertEquals(setOf("index.html", "data.json"), files.keys, "tests stay out; inlined files are not copied twice")
        assertEquals("Sayaç oyun", WorkshopExport.fileName(ready.title))
    }

    @Test
    fun onlyFinishedWebProgramsBecomeApps() {
        assertNotNull(WorkshopExport.problem(ready.copy(language = CodeLanguage.PYTHON)))
        assertNotNull(WorkshopExport.problem(ready.copy(stage = Stage.WRITING)))
        assertNotNull(WorkshopExport.problem(ready.copy(stage = Stage.FAILED)))
        assertNotNull(WorkshopExport.problem(ready.copy(files = ready.files.filter { it.path != "index.html" })))
        assertNotNull(WorkshopExport.problem(ready.copy(report = RunReport(blocked = listOf("https://example.com: connect-src")))))
        assertNotNull(WorkshopExport.problem(ready.copy(stage = Stage.NEEDS_WORK)))
        assertNotNull(WorkshopExport.problem(ready.copy(report = RunReport(errors = listOf("SyntaxError")))))
    }
}
