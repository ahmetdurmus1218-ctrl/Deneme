package io.github.ahmetdurmus1218.jarvis.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import io.github.ahmetdurmus1218.jarvis.core.vision.PhotoTranslate
import io.github.ahmetdurmus1218.jarvis.core.vision.SignReader
import io.github.ahmetdurmus1218.jarvis.ui.PhotoTranslation
import io.github.ahmetdurmus1218.jarvis.ui.screens.TranslatedPhoto
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisColors
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisTheme
import org.junit.Rule
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertTrue

/** A translated menu in the chat: the Turkish stands where the German was, and comes off with one tap (D152). Pictures: 72-… */
class TranslatedPhotoUiTest {
    @get:Rule
    val rule = createComposeRule()
    private val outDir = File("build/ui-screens").apply { mkdirs() }

    private val menu = listOf(
        Triple("SPEISEKARTE", "MENÜ", 60), Triple("Tagessuppe mit Brot  4,50 €", "Ekmekli günün çorbası 4,50 €", 40),
        Triple("Schnitzel mit Pommes  12,90 €", "Patates kızartmalı şnitzel 12,90 €", 40), Triple("Montag Ruhetag", "Pazartesi kapalı", 34),
    )

    private fun photo(): PhotoTranslation {
        val img = BufferedImage(1000, 750, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.color = Color(120, 96, 70); g.fillRect(0, 0, 1000, 750)
        g.color = Color(250, 245, 230); g.fillRect(90, 60, 820, 630)
        g.color = Color(40, 30, 20)
        var y = 170
        val pairs = menu.map { (de, tr, size) ->
            g.font = Font("SansSerif", Font.PLAIN, size)
            val m = g.fontMetrics
            g.drawString(de, 140, y)
            val b = SignReader.Block(de, 140f / 1000, (y - m.ascent * 0.8f) / 750, m.stringWidth(de) / 1000f, m.ascent.toFloat() / 750)
            y += (size * 2.6).toInt()
            PhotoTranslate.Pair(b, tr)
        }
        g.dispose()
        return PhotoTranslation(ByteArrayOutputStream().also { ImageIO.write(img, "jpg", it) }.toByteArray(), pairs)
    }

    private fun picture(tag: String = "app"): BufferedImage {
        rule.waitForIdle()
        val img = rule.onNodeWithTag(tag).captureToImage().toAwtImage()
        return BufferedImage(img.width, img.height, BufferedImage.TYPE_INT_RGB).also { it.createGraphics().apply { drawImage(img, 0, 0, null); dispose() } }
    }

    private fun dark(b: BufferedImage) = (0 until b.width step 2).sumOf { x -> (0 until b.height step 2).count { y -> (b.getRGB(x, y) and 0xff) < 60 && x < b.width && y < b.height * 2 / 3 } }

    @Test
    fun turkishStandsOverTheForeignWords() {
        val p = photo()
        rule.setContent {
            JarvisTheme("gunisigi") {
                Box(Modifier.size(360.dp, 420.dp).background(JarvisColors.Background).testTag("app").padding(10.dp)) {
                    TranslatedPhoto(p) { ImageIO.read(it.inputStream()).toComposeImageBitmap() }
                }
            }
        }
        val translated = picture()
        ImageIO.write(translated, "jpg", File(outDir, "72-ceviri-foto.jpg"))
        assertTrue(rule.onAllNodesWithContentDescription("Çevrilmiş fotoğraf: MENÜ. Ekmekli", substring = true).fetchSemanticsNodes().isNotEmpty())
        rule.onNodeWithText("Aslını göster").performClick()
        val original = picture()
        ImageIO.write(original, "jpg", File(outDir, "72-ceviri-asli.jpg"))
        assertTrue(dark(translated) > dark(original) * 2, "the plates cover the German: ${dark(translated)} ${dark(original)}")
        rule.onNodeWithText("Çeviriyi göster").performClick()
        rule.onNodeWithText("Büyüt").performClick(); rule.waitForIdle()
        assertTrue(rule.onAllNodesWithText("İki parmakla yaklaştırın").fetchSemanticsNodes().isNotEmpty())
        rule.onNodeWithText("Kapat").performClick(); rule.waitForIdle()
        assertTrue(rule.onAllNodesWithText("İki parmakla yaklaştırın").fetchSemanticsNodes().isEmpty())
    }
}
