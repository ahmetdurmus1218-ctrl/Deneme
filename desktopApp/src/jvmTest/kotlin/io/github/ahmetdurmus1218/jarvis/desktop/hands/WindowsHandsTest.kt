package io.github.ahmetdurmus1218.jarvis.desktop.hands

import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore
import io.github.ahmetdurmus1218.jarvis.core.pc.PcDesk
import io.github.ahmetdurmus1218.jarvis.core.pc.PcMemory
import io.github.ahmetdurmus1218.jarvis.core.pc.PcReply
import io.github.ahmetdurmus1218.jarvis.core.pc.PcResult
import io.github.ahmetdurmus1218.jarvis.core.pc.PcScreen
import io.github.ahmetdurmus1218.jarvis.core.pc.PcSeen
import io.github.ahmetdurmus1218.jarvis.desktop.vision.DesktopTextReader
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assume
import java.awt.Rectangle
import java.awt.Robot
import java.awt.Toolkit
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.io.File
import javax.imageio.ImageIO
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Rick's hands on a real Windows with real programs (D150): sentences go in as the user would say them, a web page in
 * Edge and Chrome and the Notepad are used, and what happened is read back from the program itself. On CI's Windows
 * machine only.
 */
class WindowsHandsTest {
    private val exe = System.getenv("RICK_HANDS_EXE")?.let(::File)
    private val shots = File("build/hands-shots").apply { mkdirs() }
    private val temp = createTempDirectory("rick-hands").toFile()
    private val helper = HandsProcess({ exe }) { println("RickHands: $it") }
    private val hands = WindowsHands(helper, DesktopTextReader(File(temp, "ocr")), { emptyMap() }, {}, { false })
    private val started = mutableListOf<Process>()
    private val store = object : TextStore {
        val m = mutableMapOf<String, String>()
        override fun read(name: String) = m[name]
        override fun write(name: String, text: String) { m[name] = text }
    }
    private val desk = PcDesk(hands, PcMemory(store), { _, _, _ -> null }, { null }, { System.currentTimeMillis() })

    @AfterTest
    fun clean() {
        helper.close()
        started.forEach { p -> p.descendants().forEach { it.destroyForcibly() }; p.destroyForcibly() }
        temp.deleteRecursively()
    }

    private fun windowsOnly() = Assume.assumeTrue("needs a Windows screen of its own (CI job windows-hands)", System.getenv("RICK_HANDS_TEST") == "1")

    private suspend fun say(t: String): PcReply {
        assertTrue(desk.wants(t), "not for the screen: $t")
        val at = System.nanoTime()
        val r = assertNotNull(desk.handle(t), "no answer: $t")
        println("RickHands: \"$t\" -> \"${r.text}\" (${(System.nanoTime() - at) / 1_000_000} ms)")
        return r
    }

    private suspend fun until(what: String, ms: Long = 8_000, ok: suspend () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!ok()) {
            if (System.currentTimeMillis() > end) { shot("failed"); error("not seen: $what; windows from the front: ${hands.windows().joinToString { "${it.title} (${it.exe})" }}") }
            delay(150)
        }
    }

    private fun shot(name: String) = ImageIO.write(Robot().createScreenCapture(Rectangle(Toolkit.getDefaultToolkit().screenSize)), "jpg", File(shots, "$name.jpg"))
    private suspend fun title(part: String) = until("title $part") { hands.front()?.title?.contains(part) == true }
    private suspend fun screen(): PcScreen = assertNotNull(hands.look(links = true))

    private val page = """<!doctype html><html lang="tr"><meta charset="utf-8"><title>Rick deneme</title>
        <style>body{font:18px sans-serif;margin:24px}button,input{font:18px sans-serif;margin:6px;padding:8px}</style>
        <h1>Deneme sayfası</h1><p>Bu sayfada 4.217 kitap ve 36 yazar var.</p>
        <button onclick="document.title='Kaydedildi'">Kaydet</button>
        <button onclick="document.title='Silindi'">Hesabı sil</button>
        <button onclick="document.title='Atlandı'">Atla</button>
        <a href="#x" onclick="document.title='Link'">Daha fazla göster</a>
        <p><label>Ad soyad <input id="ad"></label> <label>Şifre <input type="password" value="cokgizli"></label></p>
        <p><label><input type="checkbox" onchange="document.title=this.checked?'Seçildi':'Kaldırıldı'"> Beni hatırla</label></p>
        <canvas id="c" width="420" height="90" onclick="document.title='Tuval'"></canvas>
        <div style="height:4200px"></div><h2>Yorumlar</h2><p>İlk yorum.</p><div style="height:600px"></div>
        <script>const g=document.getElementById('c').getContext('2d');g.fillStyle='#fff';g.fillRect(0,0,420,90);g.fillStyle='#000';g.font='30px Arial';g.fillText('Maceraya devam',40,55)</script></html>"""

    private fun browser(exe: File): Process {
        val html = File(temp, "deneme.html").apply { writeText(page) }
        return ProcessBuilder(
            exe.path, "--user-data-dir=${File(temp, exe.nameWithoutExtension).path}", "--no-first-run", "--no-default-browser-check", "--disable-sync",
            "--disable-features=msEdgeFirstRunExperience,TranslateUI", "--window-position=20,20", "--window-size=960,700", html.toURI().toString(),
        ).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().also { started += it }
    }

    private fun programs(vararg tail: String) = tail.flatMap { t -> listOfNotNull(System.getenv("ProgramFiles"), System.getenv("ProgramFiles(x86)")).map { File(it, t) } }.firstOrNull { it.isFile }

    private fun onPage(file: File) = runBlocking {
        val name = file.nameWithoutExtension
        browser(file)
        // Windows may open a program behind the others; it is brought to the front as the user would do it.
        until("the page in $name", 60_000) { hands.windows().any { "Rick deneme" in it.title && it.exe == name } }
        hands.move(hands.windows().first { "Rick deneme" in it.title && it.exe == name }, io.github.ahmetdurmus1218.jarvis.core.pc.PcMove.FRONT)
        title("Rick deneme")
        delay(1_500)

        assertTrue("bastım" in say("Kaydet düğmesine bas").text)
        title("Kaydedildi")

        assertEquals("Yazdım; alana bakıp doğru yazıldığını gördüm.", say("ad soyad alanına Ayşe Çiğdem Öğüt İpek yaz").text)
        shot("$name-1-yazdi")

        // Passwords: not seen, not typed into.
        assertTrue(screen().elements.none { "şifre" in it.name.lowercase() && it.role == io.github.ahmetdurmus1218.jarvis.core.pc.PcRole.FIELD })
        assertTrue(screen().elements.none { "cokgizli" in it.name })
        assertTrue("dokunmuyorum" in say("şifre alanına 1234 yaz").text || "yazmıyorum" in desk.handle("şifre alanına 1234 yaz")!!.text)

        // Deleting: a spoken yes is not enough, the button's is.
        val ask = assertNotNull(say("Hesabı sil düğmesine bas").ask)
        assertTrue(ask.byHand)
        assertEquals(PcDesk.NOT_BY_VOICE, desk.approve(ask.id, spoken = true)?.text)
        delay(300)
        assertTrue("Kaydedildi" in hands.front()!!.title)
        assertTrue("bastım" in desk.approve(ask.id, spoken = false)!!.text)
        title("Silindi")

        say("beni hatırla kutucuğuna bas"); title("Seçildi")
        say("geri al"); title("Kaldırıldı")
        say("reklamı geç"); title("Atlandı")
        say("Daha fazla göster linkine bas"); title("Link")

        assertTrue("halka" in say("Kaydet düğmesi nerede göster").text)
        delay(700)
        shot("$name-2-goster")
        title("Link")

        assertTrue("ekranda" in say("yorumlara in").text)
        shot("$name-3-yorumlar")
        say("sayfanın başına çık")
        until("the top") { screen().elements.first { it.name == "Kaydet" }.onScreen }
        assertEquals("Aşağı kaydırdım.", say("sayfayı aşağı kaydır").text)
        say("sayfanın başına çık")

        assertTrue("4.217 kitap" in assertNotNull(hands.pageText(5_000)))

        say("yeni sekme aç"); until("a new tab") { hands.front()?.title?.contains("Link") == false }
        say("sekmeyi kapat"); title("Link")

        // Words in a picture only (the canvas): read and pressed where they are.
        assertTrue("bastım" in say("“Maceraya devam” yazısına bas").text)
        title("Tuval")

        assertTrue("kapattım" in say("pencereyi kapat").text)
        until("$name closed") { hands.windows().none { "Tuval" in it.title } }
    }

    @Test
    fun aRealPageInEdge() {
        windowsOnly()
        onPage(assertNotNull(programs("Microsoft\\Edge\\Application\\msedge.exe")))
    }

    @Test
    fun aRealPageInChrome() {
        windowsOnly()
        onPage(assertNotNull(programs("Google\\Chrome\\Application\\chrome.exe")))
    }

    @Test
    fun notepadWindowsStoppingAndWatching() = runBlocking {
        windowsOnly()
        // Two text files, two windows.
        val a = File(temp, "birinci.txt").apply { writeText("") }
        val b = File(temp, "ikinci.txt").apply { writeText("merhaba") }
        for (f in listOf(a, b)) { started += ProcessBuilder("notepad.exe", f.path).start(); until(f.name, 20_000) { hands.front()?.title?.contains(f.nameWithoutExtension) == true } }

        val beside = say("pencereleri yan yana koy").text
        assertTrue("solda" in beside && "sağda" in beside, beside)
        val two = hands.windows().filter { it.exe == "notepad" }.sortedBy { it.x }
        assertTrue(two.size == 2 && two[0].x + two[0].w <= two[1].x + 20 && two[0].w > 200, two.toString())
        shot("not-defteri-yan-yana")

        val front = assertNotNull(hands.front())
        assertTrue("doğru" in say("buraya Güneş doğdu, şıp şıp yağmur yağıyor yaz").text)

        // Esc in the middle of a long text: it stops at once.
        val long = "uzun metin ".repeat(700)
        hands.begin(false)
        val typing = async(kotlinx.coroutines.Dispatchers.IO) { hands.type(front, null, null, long, false) }
        delay(1_500)
        Robot().apply { keyPress(KeyEvent.VK_ESCAPE); keyRelease(KeyEvent.VK_ESCAPE) }
        assertEquals(PcResult.Stopped, typing.await())
        hands.end()
        // Rick's own "dur" too.
        hands.begin(false)
        val again = async(kotlinx.coroutines.Dispatchers.IO) { hands.type(front, null, null, long, false) }
        delay(1_000)
        helper.stopNow()
        assertEquals(PcResult.Stopped, again.await())
        hands.end()
        // And the user's hand on the mouse.
        hands.begin(true)
        delay(1_100)
        val third = async(kotlinx.coroutines.Dispatchers.IO) { hands.type(front, null, null, long, false) }
        delay(500)
        Robot().apply { for (i in 0..12) { mouseMove(200 + i * 25, 300 + i * 10); Thread.sleep(25) } }
        assertEquals(PcResult.Stopped, third.await())
        hands.end()

        // "Beni izle": a click of the user's own.
        assertTrue(hands.watchStart())
        val menu = screen().elements.first { it.onScreen && it.role == io.github.ahmetdurmus1218.jarvis.core.pc.PcRole.MENU }
        delay(200)
        Robot().apply {
            mouseMove(menu.x + menu.w / 2, menu.y + menu.h / 2); delay(150)
            mousePress(InputEvent.BUTTON1_DOWN_MASK); delay(120); mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
        }
        delay(900)
        val seen = hands.watchEnd()
        println("RickHands: watched $seen")
        assertTrue(seen.any { it is PcSeen.Pressed && it.name == menu.name }, seen.toString())
        Robot().apply { keyPress(KeyEvent.VK_ESCAPE); keyRelease(KeyEvent.VK_ESCAPE); delay(200); keyPress(KeyEvent.VK_ESCAPE); keyRelease(KeyEvent.VK_ESCAPE) }

        assertTrue("küçülttüm" in say("pencereyi küçült").text)
        assertTrue(hands.front()?.id != front.id)

        val state = hands.state()
        println("RickHands: $state")
        assertTrue(state.disks.isNotEmpty())
        println("RickHands: ${say("bilgisayarın durumu nasıl").text}")
    }
}
