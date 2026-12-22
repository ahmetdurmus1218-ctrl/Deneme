package io.github.ahmetdurmus1218.jarvis.desktop.workshop

import io.github.ahmetdurmus1218.jarvis.core.workshop.BoxRunner
import io.github.ahmetdurmus1218.jarvis.core.workshop.CodeFile
import io.github.ahmetdurmus1218.jarvis.core.workshop.CodeLanguage
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopBox
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopProject
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WindowsWorkshopSnakeProbeTest {
    @Test
    fun smokeThenSnakeThroughWindowsTestWindow() {
        if (!System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) return
        watchForACrash()
        runBlocking {
            BoxServer(preferredPort = 0).use { server ->
                val desktop = DesktopBox(server, supported = true)
                val runner = BoxRunner(desktop.host, webTimeoutMs = 30_000L)
                val smoke = WorkshopProject("probe", "Probe", "Probe", CodeLanguage.WEB, listOf(
                    CodeFile("index.html", "<!doctype html><html><body><p id='probe'>ready</p></body></html>"),
                    CodeFile("tests.js", "test('page started',()=>expect(text('#probe')).toBe('ready'));"),
                ))
                val first = withTimeout(45_000L) { runner.run(smoke) }
                assertTrue(first.ok, "WebView smoke/bridge (${desktop.checkDiagnostic}): " + first.problems().joinToString("; "))
                // Rick's own button-and-key check (D138) runs after the program's tests.
                assertEquals(1, first.tests.count { it.name != WorkshopBox.SMOKE_TEST })
                val snake = smoke.copy(id = "snake", title = "Yılan", files = listOf(
                    CodeFile("index.html", """<!doctype html><html><body><button id="start">Başla</button><p id="score">0</p><p id="status">Bekliyor</p><script src="app.js"></script></body></html>"""),
                    CodeFile("app.js", """
                        let snake=[[2,2]], dir=[1,0], food=[3,2], score=0, timer;
                        function step(){
                            const next=[snake[0][0]+dir[0],snake[0][1]+dir[1]];
                            if(next.some(n=>n<0||n>=6)||snake.some(p=>p[0]===next[0]&&p[1]===next[1])){
                                clearInterval(timer);
                                document.querySelector('#status').textContent='Bitti';
                                return;
                            }
                            snake.unshift(next);
                            if(next[0]===food[0]&&next[1]===food[1]){score++;food=[3,3];}else snake.pop();
                            document.querySelector('#score').textContent=score;
                        }
                        document.querySelector('#start').onclick=()=>{
                            clearInterval(timer);snake=[[2,2]];dir=[1,0];food=[3,2];score=0;
                            document.querySelector('#score').textContent='0';
                            document.querySelector('#status').textContent='Oynanıyor';
                            timer=setInterval(step,10000);
                        };
                        document.addEventListener('keydown',e=>{if(e.key==='ArrowDown')dir=[0,1];});
                    """.trimIndent()),
                    CodeFile("tests.js", """
                        test('Başlatma',()=>{click('#start');expect(text('#status')).toBe('Oynanıyor');});
                        test('Yemi toplama',()=>{step();expect(text('#score')).toBe('1');expect(snake.length).toBe(2);});
                        test('Yön değiştirme',()=>{key(document.body,'ArrowDown');step();expect(snake[0]).toEqual([3,3]);});
                        test('Duvara çarpma',()=>{step();step();step();expect(text('#status')).toBe('Bitti');});
                    """.trimIndent()),
                ))
                val result = withTimeout(45_000L) { runner.run(snake) }
                assertTrue(result.ok, "Snake in WebView (${desktop.checkDiagnostic}): " + result.problems().joinToString("; "))
                assertEquals(4, result.tests.count { it.name != WorkshopBox.SMOKE_TEST })
                // 1.26.11: a program that loops while it loads is its own fault, not the window's, and the next test still runs.
                val short = BoxRunner(desktop.host, webTimeoutMs = 20_000L)
                val hung = withTimeout(120_000L) {
                    short.run(smoke.copy(id = "hang", files = listOf(
                        CodeFile("index.html", "<!doctype html><html><body><p id='probe'>ready</p><script src=\"app.js\"></script></body></html>"),
                        CodeFile("app.js", "while (true) {}"),
                        CodeFile("tests.js", "test('page started',()=>expect(text('#probe')).toBe('ready'));"),
                    )))
                }
                assertEquals(listOf(BoxRunner.HUNG_LOADING), hung.errors, "a hanging program (${desktop.checkDiagnostic}): " + hung.problems().joinToString("; "))
                val after = withTimeout(45_000L) { short.run(smoke) }
                assertTrue(after.ok, "after a hanging program (${desktop.checkDiagnostic}): " + after.problems().joinToString("; "))
            }
        }
    }

    /** Every page is closed only after its own thread has ended (D143); before that Rick could end with it, now and then. */
    @Test
    fun manyPagesOpenAndCloseSafely() {
        if (!System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) return
        runBlocking {
            BoxServer(preferredPort = 0).use { server ->
                val runner = BoxRunner(DesktopBox(server, supported = true).host, webTimeoutMs = 30_000L)
                val page = WorkshopProject("many", "Many", "Many", CodeLanguage.WEB, listOf(
                    CodeFile("index.html", "<!doctype html><html><body><p id='probe'>ready</p></body></html>"),
                    CodeFile("tests.js", "test('page started',()=>expect(text('#probe')).toBe('ready'));"),
                ))
                repeat(12) { n ->
                    val r = withTimeout(45_000L) { runner.run(page) }
                    assertTrue(r.ok, "page $n: " + r.problems().joinToString("; "))
                }
                assertEquals(0, PageClosing.leftAlone, "every page's thread ended in time")
            }
        }
    }

    /** Temporary (windows-repeat.yml, D143): a debugger writes down where the process ends; RICK_GC makes Java move its objects all the time. */
    private fun watchForACrash() {
        System.getenv("RICK_CDB")?.let { cdb ->
            val log = System.getenv("RICK_CDB_LOG") ?: return@let
            val where = ".lastevent; r; kn 80; ~*kn 40; lm"
            val script = java.io.File("$log.txt").apply {
                writeText("sxd av\nsxd e06d7363\nbp ntdll!NtTerminateProcess \".echo ##TERMINATE; $where; g\"\n.echo ##ATTACHED\ng\n.echo ##SECONDCHANCE\n$where\nq\n")
            }
            ProcessBuilder(
                cdb, "-logo", log, "-y", "srv*C:\\sym*https://msdl.microsoft.com/download/symbols", "-p", ProcessHandle.current().pid().toString(),
                "-cf", script.path,
            ).redirectErrorStream(true).redirectOutput(java.io.File("$log.out")).start()
            val until = System.currentTimeMillis() + 60_000
            while (System.currentTimeMillis() < until && runCatching { java.io.File(log).readLines() }.getOrDefault(emptyList()).none { it.trim() == "##ATTACHED" }) Thread.sleep(200)
            Thread.sleep(2_000)
        }
        if (System.getenv("RICK_GC") != null) Thread { while (true) { System.gc(); Thread.sleep(50) } }.apply { isDaemon = true; start() }
    }
}
