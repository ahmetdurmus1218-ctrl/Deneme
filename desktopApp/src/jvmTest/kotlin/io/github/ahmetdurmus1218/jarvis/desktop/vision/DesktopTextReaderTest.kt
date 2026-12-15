package io.github.ahmetdurmus1218.jarvis.desktop.vision

import io.github.ahmetdurmus1218.jarvis.core.vision.PhotoText
import kotlinx.coroutines.runBlocking
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The real Tesseract (Linux build of the same library) on pictures drawn here: Turkish letters and numbers exact. */
class DesktopTextReaderTest {
    private fun jpeg(lines: List<String>, w: Int = 1100, size: Int = 40, noise: Boolean = false): ByteArray {
        val img = BufferedImage(w, 80 + lines.size * (size + 24), BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = Color(250, 248, 240)
        g.fillRect(0, 0, img.width, img.height)
        if (noise) {
            val rnd = java.util.Random(3)
            for (i in 0 until 4000) {
                g.color = Color(rnd.nextInt(256), rnd.nextInt(256), rnd.nextInt(256))
                g.fillRect(rnd.nextInt(img.width), rnd.nextInt(img.height), 3, 3)
            }
        }
        g.color = Color(20, 20, 30)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.font = Font("DejaVu Sans", Font.PLAIN, size)
        lines.forEachIndexed { i, s -> g.drawString(s, 30, 60 + i * (size + 24)) }
        g.dispose()
        return ByteArrayOutputStream().also { ImageIO.write(img, "jpg", it) }.toByteArray()
    }

    private val reader = DesktopTextReader(Files.createTempDirectory("ocr").toFile())

    @Test
    fun turkishLettersAndNumbersComeOutExactly() = runBlocking {
        val r = reader.read(jpeg(listOf("Çiğdem Öztürk", "Toplam: 8.848,86 TL", "İstanbul'da ışıklı şehir")))!!
        assertEquals("Çiğdem Öztürk\nToplam: 8.848,86 TL\nİstanbul'da ışıklı şehir", r.text)
        assertTrue(PhotoText.useful(r), "confidence ${r.confidence}")
    }

    @Test
    fun aPictureWithoutWritingGivesNothingUseful() = runBlocking {
        val r = reader.read(jpeg(emptyList(), noise = true))
        assertFalse(PhotoText.useful(r), "read: ${r?.text} (${r?.confidence})")
    }

    @Test
    fun notAPictureIsNull() = runBlocking {
        assertNull(reader.read(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun smallTextIsEnlargedFirst() = runBlocking {
        val r = reader.read(jpeg(listOf("Fatura No 2026/1188"), w = 360, size = 22))!!
        assertEquals("Fatura No 2026/1188", r.text)
    }
}
