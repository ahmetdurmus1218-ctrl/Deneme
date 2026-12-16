package io.github.ahmetdurmus1218.jarvis.desktop

import io.github.ahmetdurmus1218.jarvis.desktop.firewall.WindowsFirewall
import io.github.ahmetdurmus1218.jarvis.desktop.kapi.KapiProcessDownloader
import io.github.ahmetdurmus1218.jarvis.ui.DownloadOutcome
import io.github.ahmetdurmus1218.jarvis.ui.DownloadProgress
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FirewallTest {
    @Test
    fun kapiOutputIsParsed() {
        val seen = mutableListOf<DownloadProgress>()
        assertEquals(null, KapiProcessDownloader.parseLine("P 10 100") { seen += it })
        assertEquals(DownloadProgress(10, 100), seen.single())
        assertEquals(DownloadOutcome.Done("C:\\Users\\a b\\x.part", 5, "ab12", "huggingface.co"), KapiProcessDownloader.parseLine("DONE 5 ab12 huggingface.co C:\\Users\\a b\\x.part") {})
        assertEquals(DownloadOutcome.Failed("HTTP 404 bulunamadı", 7), KapiProcessDownloader.parseLine("FAIL 7 HTTP 404 bulunamadı") {})
        assertEquals(null, KapiProcessDownloader.parseLine("random noise") {})
    }

    @Test
    fun scriptsQuotePathsSafely() {
        val fw = WindowsFirewall("Rick") { WindowsFirewall.ShellResult(0, "") }
        val s = fw.installScript(listOf(WindowsFirewall.Rule("x", File("C:\\Users\\O'Brien\\Rick.exe"))))
        assertTrue("O'Brien\\Rick.exe\"" in s, s) // on Linux the Windows path is relative, so only its end is checked
        assertTrue("dir=out action=block" in s && "\"name=Rick - x\"" in s, s)
    }

    /** D135: the phone may come in from the local network on the link's port only; Rick's outbound block stays. */
    @Test
    fun thePhoneMayComeInOnlyFromTheLocalNetwork() {
        val fw = WindowsFirewall("Rick") { WindowsFirewall.ShellResult(0, "") }
        val s = fw.linkScript(File("C:\\Users\\Ayşe\\AppData\\Local\\Rick\\Rick.exe"), 47313)
        val adds = s.lines().filter { it.startsWith("netsh advfirewall firewall add rule") }
        assertEquals(2, adds.size, s)
        for (line in adds) {
            assertTrue("dir=in action=allow" in line && "localport=47313" in line && "remoteip=localsubnet" in line && "edge=no" in line, line)
            assertTrue("Rick.exe\"" in line, line)
            assertFalse("dir=out" in line, "never an outbound allow: $line")
        }
        assertTrue(adds.any { "protocol=TCP" in it } && adds.any { "protocol=UDP" in it })
        assertEquals(listOf("Rick - telefon baglantisi TCP", "Rick - telefon baglantisi UDP"), fw.linkRuleNames())
    }

    /**
     * The real thing on a Windows runner (JARVIS_FIREWALL_TEST=1): a copy of curl is blocked by a rule
     * made exactly as Rick makes them, the kapi gate lets it out, closing the gate blocks it again
     * (and also blocks a newly added program), and the time limit closes a forgotten gate by itself.
     */
    @Test
    fun blockedProgramsCannotReachTheInternet() = runBlocking {
        assumeTrue(WindowsFirewall.isWindows && System.getenv("JARVIS_FIREWALL_TEST") == "1")
        val dir = Files.createTempDirectory("jarvis-fw").toFile()
        val curl = File(dir, "blocked-curl.exe").also { File("C:\\Windows\\System32\\curl.exe").copyTo(it) }
        val curl2 = File(dir, "new-program.exe").also { File("C:\\Windows\\System32\\curl.exe").copyTo(it) }
        fun reach(exe: File): Boolean {
            val p = ProcessBuilder(exe.path, "-s", "-o", "NUL", "-w", "%{http_code}", "--max-time", "12", "https://github.com").redirectErrorStream(true).start()
            val out = p.inputStream.readBytes().decodeToString()
            p.waitFor(30, TimeUnit.SECONDS)
            return p.exitValue() == 0 && out.trim().startsWith("200")
        }
        println("firewall profiles: " + WindowsFirewall.powershell("(Get-NetFirewallProfile | ForEach-Object { \$_.Name + '=' + \$_.Enabled }) -join ' '").out.trim())
        assertTrue(reach(curl), "baseline: the copy can connect before any rule")
        val fw = WindowsFirewall(prefix = "JarvisTest")
        val rule = WindowsFirewall.Rule("curl", curl)
        val gate = File(dir, "gate")
        try {
            assertTrue(fw.install(listOf(rule)), "rules installed: ${fw.lastOutput} · state ${fw.state()}")
            assertFalse(reach(curl), "blocked by the rule")

            assertTrue(fw.openGate(rule, gate), "gate opened: ${fw.lastOutput}")
            assertTrue(reach(curl), "allowed while the gate is open")
            assertTrue(fw.closeGate(gate, listOf(WindowsFirewall.Rule("new-program", curl2))), "gate closed")
            assertFalse(reach(curl), "blocked again after the session")
            assertFalse(reach(curl2), "the program added in the session is blocked too")

            assertTrue(fw.openGate(rule, gate, seconds = 6), "gate opened with a short limit")
            Thread.sleep(12_000)
            assertTrue(File(gate, "gate.closed").isFile, "the helper closed the gate by itself")
            assertFalse(reach(curl), "a forgotten gate closes after its time limit")
            println("firewall test: block, gate, re-block, new program, time limit all OK")
        } finally {
            fw.uninstall()
        }
        assertTrue(fw.state().isEmpty(), "rules removed")
    }

    /** A PowerShell literal cannot be ended early by any kind of single quote (security review, v1.24). */
    @Test
    fun powershellLiteralsDoubleEveryKindOfSingleQuote() {
        assertEquals("'C:\\Oyunlar\\Rick.lnk'", WindowsFirewall.quote("C:\\Oyunlar\\Rick.lnk"))
        assertEquals("'O''Brien'", WindowsFirewall.quote("O'Brien"))
        assertEquals("'Assassin\u2019\u2019s Creed'", WindowsFirewall.quote("Assassin\u2019s Creed"))
        assertEquals("'a\u2018\u2018b\u201A\u201Ac\u201B\u201Bd'", WindowsFirewall.quote("a\u2018b\u201Ac\u201Bd"))
        // A planted name stays one literal: every quote inside is doubled, so nothing after it runs.
        val evil = "x\u2019; Write-Output planted; \u2019"
        val q = WindowsFirewall.quote(evil)
        assertEquals(evil.length + 2 + 2, q.length)
    }
}
