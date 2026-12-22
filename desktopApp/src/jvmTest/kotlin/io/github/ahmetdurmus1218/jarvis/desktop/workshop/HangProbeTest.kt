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
        fun cpu(): String {
            val all = ProcessHandle.current().descendants().toList().filter { it.info().command().orElse("").contains("webview2", true) }
            val before = all.associateWith { it.info().totalCpuDuration().orElse(java.time.Duration.ZERO) }
            Thread.sleep(1_000)
            return "webview processes, ms of cpu in 1 s: " + all.joinToString { "${it.pid()}=" + (it.info().totalCpuDuration().orElse(java.time.Duration.ZERO) - before.getValue(it)).toMillis() }
        }
        if (System.getenv("RICK_CLOSE") == "program") {
            // The program itself, opened by the user in the Workshop's window, then closed while it hangs.
            BoxServer(preferredPort = 0).use { server ->
                repeat(6) { i ->
                    val html = "<!doctype html><html><body><p>x</p><script>" + (if (i % 2 == 0) "while(true){}" else "document.title='ok'") + "</script></body></html>"
                    var w: javax.swing.JWindow? = null
                    var v: ca.weblite.webview.swing.WebViewComponent? = null
                    javax.swing.SwingUtilities.invokeAndWait {
                        v = DesktopBox(server, supported = true).openForProbe(html)
                        w = javax.swing.JWindow().apply { contentPane.add(v); setSize(600, 500); isVisible = true }
                    }
                    Thread.sleep(6_000)
                    say("program $i open; " + cpu())
                    javax.swing.SwingUtilities.invokeAndWait { v!!.dispose(); w!!.dispose() }
                    Thread.sleep(3_000)
                    say("program $i closed; " + cpu())
                }
                say("END WITHOUT A CRASH")
            }
            return
        }
        runBlocking {
            BoxServer(preferredPort = 0).use { server ->
                val box = DesktopBox(server, supported = true)
                val runner = BoxRunner(box.host, webTimeoutMs = 20_000L)
                say("first ok: " + runner.run(ok).problems())
                repeat(3) { i ->
                    say("hang $i: " + runner.run(hang).problems() + " " + box.checkDiagnostic)
                    say(cpu())
                    say("after $i: " + runner.run(ok).problems() + " " + box.checkDiagnostic)
                }
                kotlinx.coroutines.delay(5_000)
                say("END WITHOUT A CRASH")
            }
        }
    }
}
