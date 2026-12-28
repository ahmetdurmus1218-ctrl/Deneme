package io.github.ahmetdurmus1218.jarvis.desktop.vision

import io.github.ahmetdurmus1218.jarvis.core.vision.PhotoText
import io.github.ahmetdurmus1218.jarvis.core.vision.PhotoTranslate
import io.github.ahmetdurmus1218.jarvis.core.vision.SignReader
import io.github.ahmetdurmus1218.jarvis.core.vision.TessData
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
    fun signsOfOtherLanguagesAreReadInTheirOwnLetters() = runBlocking {
        for ((lines, language) in listOf(
            listOf("ACHTUNG", "Vor Öffnen der Tür Gerät ausschalten!", "Nicht rauchen. Lebensgefahr") to "Almanca",
            listOf("Défense d'entrer sans autorisation", "La boulangerie est fermée le lundi") to "Fransızca",
            listOf("Не курить, опасная зона", "Посторонним вход воспрещён") to "Rusça",
            listOf("Απαγορεύεται το κάπνισμα", "Είσοδος 5 ευρώ") to "Yunanca",
            listOf("Yüksek gerilim, ölüm tehlikesi", "Lütfen çimlere basmayınız") to "Türkçe",
        )) {
            val r = reader.readSign(jpeg(lines))!!.reading!!
            // In some fonts a small Greek kappa is a small capital.
            fun told(s: String) = if (language == "Yunanca") s.lowercase() else s
            assertEquals(told(lines.joinToString(" ")), told(r.blocks.joinToString(" ") { it.text }))
            assertEquals(language, PhotoTranslate.language(r.text))
            // Tesseract is less sure of Greek, also where every letter is right.
            assertTrue(r.confidence >= (if (language == "Yunanca") 74 else 85), "$language ${r.confidence}")
            // Where the words stand, as parts of the picture.
            assertTrue(r.blocks.all { it.x in 0f..0.1f && it.w in 0.1f..1f && it.y in 0f..1f && it.h in 0.02f..0.9f })
        }
        assertNull(reader.readSign(jpeg(emptyList(), noise = true))!!.reading)
        assertNull(reader.readSign(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun aPhotoLyingOnItsSideIsTurnedFirst() = runBlocking {
        val upright = ImageIO.read(jpeg(listOf("Fatura No 2026/1188", "Bitte nicht rauchen")).inputStream())
        val side = BufferedImage(upright.height, upright.width, BufferedImage.TYPE_INT_RGB)
        // As a phone stores it: turned a quarter to the left, with the note "turn right to see it" (6).
        side.createGraphics().apply { translate(0.0, upright.width.toDouble()); rotate(-Math.PI / 2); drawImage(upright, 0, 0, null); dispose() }
        val plain = ByteArrayOutputStream().also { ImageIO.write(side, "jpg", it) }.toByteArray()
        val note = byteArrayOf(0xff.toByte(), 0xe1.toByte(), 0, 34) + "Exif".encodeToByteArray() + byteArrayOf(0, 0, 0x4d, 0x4d, 0, 42, 0, 0, 0, 8, 0, 1, 1, 0x12, 0, 3, 0, 0, 0, 1, 0, 6, 0, 0, 0, 0, 0, 0)
        val photo = plain.copyOf(2) + note + plain.copyOfRange(2, plain.size)
        assertEquals("Fatura No 2026/1188\nBitte nicht rauchen", reader.read(photo)!!.text)
        val sign = reader.readSign(photo)!!
        val shown = ImageIO.read(sign.picture.inputStream())
        assertTrue(shown.width > shown.height, "the picture in the chat stands upright")
    }

    @Test
    fun theBuildPutsInEveryLanguageFile() {
        assertEquals(TessData.PINS.keys, SignReader.LANGS.map { "$it.traineddata" }.toSet())
        for (name in TessData.PINS.keys) assertTrue(javaClass.getResource("/tessdata/$name") != null, name)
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
