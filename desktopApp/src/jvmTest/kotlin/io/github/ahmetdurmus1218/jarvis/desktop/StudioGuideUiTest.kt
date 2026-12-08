package io.github.ahmetdurmus1218.jarvis.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import io.github.ahmetdurmus1218.jarvis.core.llm.MockLlmEngine
import io.github.ahmetdurmus1218.jarvis.ui.AppGraph
import io.github.ahmetdurmus1218.jarvis.ui.JarvisApp
import org.junit.Rule
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * v1.9: the five tabs, the Studio (a drawing asked for in the chat opens the Studio and is drawn
 * there; edits by word) and the guide (Rick says where something is done and shows the way).
 * Without a WebView (Linux CI) the Studio draws with its plain Compose sketch.
 */
class StudioGuideUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val outDir = File("build/ui-screens").apply { mkdirs() }

    private fun shot(name: String) {
        rule.waitForIdle()
        val img = rule.onNodeWithTag("app").captureToImage().toAwtImage()
        val rgb = BufferedImage(img.width, img.height, BufferedImage.TYPE_INT_RGB)
        rgb.createGraphics().apply { drawImage(img, 0, 0, null); dispose() }
        ImageIO.write(rgb, "jpg", File(outDir, "$name.jpg"))
        val texts = mutableListOf<String>()
        fun collect(n: SemanticsNode) {
            n.config.getOrNull(SemanticsProperties.Text)?.forEach { texts += it.text }
            n.config.getOrNull(SemanticsProperties.EditableText)?.let { texts += "[${it.text}]" }
            n.children.forEach(::collect)
        }
        collect(rule.onNodeWithTag("app").fetchSemanticsNode())
        File(outDir, "$name.txt").writeText(texts.joinToString(" | "))
    }

    private fun waitForText(text: String, substring: Boolean = false, timeoutMs: Long = 10_000) {
        try {
            rule.waitUntil(timeoutMs) { rule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty() }
        } catch (e: Throwable) {
            shot("fail-${text.filter { it.isLetterOrDigit() }.take(20)}")
            throw e
        }
    }

    private fun graph(): AppGraph {
        val g = AppGraph(AppUiTest.UiTestBridge(), MockLlmEngine(tokenDelayMs = 0))
        g.settings.update { it.copy(wizardDone = true, handsFree = false) }
        return g
    }

    @Test
    fun aDrawingFromTheChatOpensTheStudio() {
        val graph = graph()
        rule.setContent { Box(Modifier.size(420.dp, 800.dp).testTag("app")) { JarvisApp(graph) { "" } } }
        waitForText("Gönder")
        shot("20-rick-3d-cekirdek")

        rule.onNode(hasSetTextAction()).performTextInput("Güneş sistemini çiz")
        rule.onNodeWithText("Gönder").performClick()
        // The Studio opens by itself and the ready drawing is there at once.
        waitForText("Güneş sistemi")
        waitForText("Çiz")
        rule.waitUntil(5_000) { graph.studio.scene.value?.objects?.any { it.label == "Satürn" } == true }
        shot("21-studyo-gunes-sistemi")

        // A change by word, in the Studio's own box.
        rule.onNode(hasSetTextAction() and hasContentDescription("Stüdyo isteği")).performTextInput("Mars'ı mavi yap")
        rule.onNodeWithText("Çiz").performClick()
        rule.waitUntil(5_000) { graph.studio.scene.value?.objects?.firstOrNull { it.label == "Mars" }?.color == "#3D8BFF" }
        assertEquals(2, graph.studio.history.value.size)
        waitForText("hızlı düzenleme", substring = true)

        // Charts from the user's own numbers.
        rule.onNodeWithText("Grafik").performClick()
        rule.onNode(hasSetTextAction() and hasContentDescription("Stüdyo isteği")).performTextInput("elma 3, armut 5, muz 2 grafiği")
        rule.onNodeWithText("Çiz").performClick()
        rule.waitUntil(5_000) { graph.studio.scene.value?.bars?.size == 3 }
        shot("22-studyo-grafik")
    }

    @Test
    fun rickShowsWhereThingsAreDone() {
        val graph = graph()
        rule.setContent { Box(Modifier.size(420.dp, 800.dp).testTag("app")) { JarvisApp(graph) { "" } } }
        waitForText("Gönder")
        rule.onNode(hasSetTextAction()).performTextInput("Kağıda çizdiğim şeyin fotoğrafından çizim yapmak istiyorum ama nasıl?")
        rule.onNodeWithText("Gönder").performClick()
        waitForText("🧭 Stüdyo → Görselden")
        waitForText("Aç ve başlat")
        shot("23-rehber-karti")

        rule.onNodeWithText("Yerini göster").performClick()
        waitForText("Oraya git")
        waitForText("1. Alttaki 2. sekmeye, Stüdyo'ya dokunun.")
        shot("24-rehber-yerini-goster")
        rule.onNodeWithText("Oraya git").performClick()
        waitForText("🖼 Fotoğraf seç")
        shot("25-studyo-gorselden")

        // The other tabs.
        rule.onNodeWithText("Araçlar").performClick()
        waitForText("Yapılacaklar")
        shot("26-araclar")
        rule.onNodeWithText("Hafıza").performClick()
        waitForText("Seviye 1")
        shot("27-hafiza")
        rule.onNodeWithText("Sistem").performClick()
        waitForText("Ağ kaydı")
        shot("28-sistem")
    }

    /** Text without a colour of its own (the Settings headings) must be readable on the dark page. */
    @Test
    fun settingsTextIsReadable() {
        val graph = graph()
        rule.setContent { Box(Modifier.size(420.dp, 760.dp).testTag("app")) { JarvisApp(graph) { "" } } }
        waitForText("Gönder")
        rule.onNodeWithText("Sistem").performClick()
        waitForText("Ayarlar")
        rule.onNodeWithText("Ayarlar").performClick()
        waitForText("Model")
        rule.waitForIdle()
        val img = rule.onNodeWithText("Model").captureToImage().toAwtImage()
        val rgb = BufferedImage(img.width, img.height, BufferedImage.TYPE_INT_RGB)
        rgb.createGraphics().apply { drawImage(img, 0, 0, null); dispose() }
        var light = 0
        for (y in 0 until rgb.height) for (x in 0 until rgb.width) {
            val c = rgb.getRGB(x, y)
            if (((c shr 16) and 0xFF) + ((c shr 8) and 0xFF) + (c and 0xFF) > 450) light++
        }
        shot("28b-ayarlar")
        kotlin.test.assertTrue(light > 20, "the heading \"Model\" has $light light pixels: dark text on the dark page")
    }
}
