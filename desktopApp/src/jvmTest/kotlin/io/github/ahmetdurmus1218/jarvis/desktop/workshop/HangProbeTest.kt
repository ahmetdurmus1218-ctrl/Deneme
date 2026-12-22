package io.github.ahmetdurmus1218.jarvis.desktop.workshop

import io.github.ahmetdurmus1218.jarvis.core.workshop.*
import kotlinx.coroutines.runBlocking
import kotlin.test.Test

class HangProbeTest {
    @Test
    fun probe() {
        val out = System.getenv("RICK_PROBE_OUT")?.let { java.io.File(it) } ?: return
        fun say(m: String) = out.appendText("${java.time.LocalTime.now()} == $m\n")
        val ok = WorkshopProject("probe", "Probe", "Probe", CodeLanguage.WEB, listOf(
            CodeFile("index.html", "<!doctype html><html><body><p id='probe'>ready</p></body></html>"),
            CodeFile("tests.js", "test('page started',()=>expect(text('#probe')).toBe('ready'));"),
        ))
        val hang = ok.copy(id = "hang", files = listOf(
            CodeFile("index.html", "<!doctype html><html><body><p id='probe'>ready</p><script src=\"app.js\"></script></body></html>"),
            CodeFile("app.js", "while (true) {}"), ok.files[1],
        ))
        runBlocking {
            BoxServer(preferredPort = 0).use { server ->
                val box = DesktopBox(server, supported = true)
                val runner = BoxRunner(box.host, webTimeoutMs = 20_000L)
                say("first ok: " + runner.run(ok).problems())
                repeat(3) { i ->
                    say("hang $i: " + runner.run(hang).problems() + " " + box.checkDiagnostic)
                    say("after $i: " + runner.run(ok).problems() + " " + box.checkDiagnostic)
                }
                kotlinx.coroutines.delay(5_000)
                say("END WITHOUT A CRASH")
            }
        }
    }
}
