package io.github.ahmetdurmus1218.jarvis.desktop.hands

import io.github.ahmetdurmus1218.jarvis.core.pc.PcFile
import io.github.ahmetdurmus1218.jarvis.desktop.vision.DesktopTextReader
import kotlinx.coroutines.runBlocking
import java.awt.Color
import java.awt.Font
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What of the PC work needs no Windows: which files may be opened, words found in a picture, noticing a game. */
class HandsFilesTest {
    private val home = createTempDirectory("rick-home").toFile()
    private val opened = mutableListOf<String>()
    private fun file(path: String) = File(home, path).apply { parentFile.mkdirs(); writeText("x") }

    @AfterTest fun clean() { home.deleteRecursively() }

    private fun hands() = WindowsHands(HandsProcess({ null }), null, { UserFolders.known(home, File(home, "OneDrive")) }, { opened += it.name }, { false })

    @Test
    fun onlyTheUsersOwnFoldersAreSearchedAndNothingThatRunsIsListed() = runBlocking {
        file("Documents/Okul/ödev taslağı.docx"); file("Downloads/kur.exe"); file("Downloads/fatura.pdf"); file("OneDrive/Desktop/liste.xlsx")
        file("secret/parola.txt"); file("Documents/node_modules/x.pdf"); file("Documents/betik.ps1")
        val names = hands().files(null).filter { !it.isFolder }.map { it.name }.toSet()
        assertEquals(setOf("ödev taslağı.docx", "fatura.pdf", "liste.xlsx"), names)
        assertEquals(setOf("fatura.pdf"), hands().files("Downloads").filter { !it.isFolder }.map { it.name }.toSet())
        assertTrue(hands().files("Downloads").any { it.isFolder && it.name == "Downloads" })
    }

    @Test
    fun openingLooksAgainAtTheFile() = runBlocking {
        val good = file("Documents/a.pdf"); val bad = file("Downloads/a.exe"); val out = file("secret/b.txt")
        fun f(x: File) = PcFile(x.path, x.name, "", 0)
        assertNull(hands().open(f(good)))
        assertNotNull(hands().open(f(bad)))
        assertNotNull(hands().open(f(out)))
        assertNotNull(hands().open(f(File(home, "Documents/../secret/b.txt"))))
        assertNotNull(hands().open(f(File(home, "Documents/yok.pdf"))))
        assertEquals(listOf("a.pdf"), opened)
    }

    @Test
    fun withoutTheHelperNothingIsDoneAndItIsSaid() = runBlocking {
        assertNull(hands().look())
        assertTrue(hands().showDesktop() is io.github.ahmetdurmus1218.jarvis.core.pc.PcResult.Refused)
    }

    @Test
    fun wordsInAPictureAreFoundWithTheirPlace() = runBlocking {
        val img = BufferedImage(900, 500, BufferedImage.TYPE_INT_RGB)
        img.createGraphics().apply {
            setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            color = Color.WHITE; fillRect(0, 0, 900, 500)
            color = Color.BLACK; font = Font("DejaVu Sans", Font.PLAIN, 26)
            drawString("Yeni oyun", 80, 120); drawString("Ayarlar", 600, 400)
            dispose()
        }
        val png = ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
        val dir = createTempDirectory("rick-ocr").toFile()
        val found = assertNotNull(DesktopTextReader(dir).pieces(png))
        val one = assertNotNull(found.firstOrNull { it.text == "Yeni oyun" }, found.toString())
        assertTrue(one.x in 70..95 && one.y in 90..115 && one.w in 90..180, one.toString())
        val two = assertNotNull(found.firstOrNull { it.text == "Ayarlar" }, found.toString())
        assertTrue(two.x in 590..615 && two.y in 370..395, two.toString())
        dir.deleteRecursively()
        Unit
    }

    @Test
    fun aGameIsNoticedOnceAndItsEndToo() {
        var front: String? = "C:\\Windows\\explorer.exe"
        val said = mutableListOf<Boolean>()
        val w = GameWatch({ front }) { said += it }
        w.check()
        front = "D:\\SteamLibrary\\steamapps\\common\\Portal 2\\portal2.exe"; w.check(); w.check()
        front = null; w.check()
        assertEquals(listOf(true, false), said)
    }
}
