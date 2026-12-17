package io.github.ahmetdurmus1218.jarvis.desktop.workshop

import io.github.ahmetdurmus1218.jarvis.core.workshop.CodeFile
import io.github.ahmetdurmus1218.jarvis.core.workshop.CodeLanguage
import io.github.ahmetdurmus1218.jarvis.core.workshop.Stage
import io.github.ahmetdurmus1218.jarvis.core.workshop.RunReport
import io.github.ahmetdurmus1218.jarvis.core.workshop.TestResult
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopProject
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WindowsAppExporterTest {
    private val project = WorkshopProject(
        id = "p1", title = "Not defteri", request = "not defteri", language = CodeLanguage.WEB,
        files = listOf(CodeFile("index.html", "<html><head></head><body>Merhaba</body></html>"), CodeFile("tests.js", "")),
        stage = Stage.READY,
        report = RunReport(tests = listOf(TestResult("page renders", true))),
    )

    @Test
    fun theProgramIsWrittenToItsOwnFolderAndAnOldCopyReplaced() = runBlocking {
        val root = Files.createTempDirectory("apps").toFile()
        val stale = File(root, "Not defteri/old.js").apply { parentFile.mkdirs(); writeText("x") }
        // On Windows this also makes the shortcuts (the CI Windows job runs it there).
        val exporter = WindowsAppExporter(root)
        val line = exporter.export(project)
        val page = File(root, "Not defteri/index.html")
        assertTrue(page.isFile, line)
        assertTrue("Merhaba" in page.readText() && "connect-src 'none'" in page.readText())
        assertFalse(stale.exists(), "the old copy is gone")
        assertFalse(File(root, "Not defteri/tests.js").exists())
        if (WindowsAppExporter.isWindows()) {
            assertTrue("Windows uygulaması hazır" in line, line + "\nPowerShell: " + exporter.lastError)
            val lnk = File(System.getenv("APPDATA"), "Microsoft/Windows/Start Menu/Programs/Rick Programları/Not defteri.lnk")
            assertTrue(lnk.isFile, "Start menu shortcut: $lnk")
            lnk.delete()
            File(System.getProperty("user.home"), "Desktop/Not defteri.lnk").delete()
        }
        root.deleteRecursively()
        Unit
    }
}
