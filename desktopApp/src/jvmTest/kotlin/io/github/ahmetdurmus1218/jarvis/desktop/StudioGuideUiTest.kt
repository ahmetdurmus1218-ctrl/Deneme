package io.github.ahmetdurmus1218.jarvis.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import io.github.ahmetdurmus1218.jarvis.core.llm.MockLlmEngine
import io.github.ahmetdurmus1218.jarvis.ui.AppGraph
import io.github.ahmetdurmus1218.jarvis.ui.JarvisApp
import io.github.ahmetdurmus1218.jarvis.ui.studio.StudioEvent
import io.github.ahmetdurmus1218.jarvis.ui.studio.WebStudioSurface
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

    private fun graph(bridge: AppUiTest.UiTestBridge = AppUiTest.UiTestBridge()): AppGraph {
        val g = AppGraph(bridge, MockLlmEngine(tokenDelayMs = 0))
        g.settings.update { it.copy(wizardDone = true, handsFree = false) }
        return g
    }

    @Test
    fun aDrawingFromTheChatCanBeOpenedInTheStudio() {
        val graph = graph()
        rule.setContent { Box(Modifier.size(420.dp, 800.dp).testTag("app")) { JarvisApp(graph) { "" } } }
        waitForText("Hazır · internetsiz")
        shot("20-rick-3d-cekirdek")

        rule.chatBox().performTextInput("Güneş sistemini çiz")
        rule.onNodeWithText("Gönder").performClick()
        // The result stays in the chat until explicitly opened.
        waitForText("🎨 Stüdyo'da aç")
        rule.onNodeWithText("🎨 Stüdyo'da aç").performClick()
        waitForText("Güneş sistemi")
        waitForText("Çiz")
        rule.waitUntil(5_000) { graph.studio.scene.value?.objects?.any { it.label == "Satürn" } == true }
        shot("21-studyo-gunes-sistemi")

        // A change by word, in the Studio's own box.
        rule.onNode(hasSetTextAction() and hasContentDescription("Stüdyo isteği")).performTextInput("Mars'ı mavi yap")
        rule.onNodeWithText("Çiz").performClick()
        rule.waitUntil(5_000) { graph.studio.scene.value?.objects?.firstOrNull { it.label == "Mars" }?.color == "#3D8BFF" }
        // The Studio shows the new scene a moment before it writes the line into its history (the scene is saved in
        // between), so the history is waited for, and then it must hold exactly the two requests.
        rule.waitUntil(5_000) { graph.studio.history.value.size >= 2 }
        assertEquals(2, graph.studio.history.value.size)
        waitForText("hızlı düzenleme", substring = true)

        // Charts from the user's own numbers, in the same box (no section bar since D87).
        rule.onNode(hasSetTextAction() and hasContentDescription("Stüdyo isteği")).performTextInput("elma 3, armut 5, muz 2 grafiği")
        rule.onNodeWithText("Çiz").performClick()
        rule.waitUntil(5_000) { graph.studio.scene.value?.bars?.size == 3 }
        shot("22-studyo-grafik")
    }

    /** A 3D page that answers only when told to; [gone] when Rick has given it up. */
    private class SlowPage : WebStudioSurface() {
        var gone = false
        override fun evalJs(script: String) {}
        override fun dispose() {}
        @Composable
        override fun Content(modifier: Modifier) {
            DisposableEffect(Unit) { onDispose { gone = true } }
            BasicText("3D", modifier)
        }
    }

    @Test
    fun aLate3dPageTakesOverFromThePlainSketch() {
        val page = SlowPage()
        val graph = graph(AppUiTest.UiTestBridge().apply { studio = page })
        rule.setContent { Box(Modifier.size(420.dp, 800.dp).testTag("app")) { JarvisApp(graph) { "" } } }
        waitForText("Hazır · internetsiz")
        rule.chatBox().performTextInput("Güneş sistemini çiz")
        rule.onNodeWithText("Gönder").performClick()
        waitForText("🎨 Stüdyo'da aç")
        rule.onNodeWithText("🎨 Stüdyo'da aç").performClick()
        waitForText("Güneş sistemi")
        // Nothing from the page for ten seconds: the plain sketch stands in, but the page is kept.
        waitForText("basit görünüm", timeoutMs = 30_000)
        assertEquals(false, page.gone)
        page.receive(StudioEvent.Ready("r"))
        rule.waitUntil(10_000) { rule.onAllNodesWithText("basit görünüm").fetchSemanticsNodes().isEmpty() }
        assertEquals(false, page.gone)
    }

    @Test
    fun rickShowsWhereThingsAreDone() {
        val graph = graph()
        rule.setContent { Box(Modifier.size(420.dp, 800.dp).testTag("app")) { JarvisApp(graph) { "" } } }
        waitForText("Hazır · internetsiz")
        rule.chatBox().performTextInput("Kağıda çizdiğim şeyin fotoğrafından çizim yapmak istiyorum ama nasıl?")
        rule.onNodeWithText("Gönder").performClick()
        waitForText("🧭 Stüdyo → Fotoğraftan")
        waitForText("Aç ve başlat")
        shot("23-rehber-karti")

        // The picker row under the message box (D136) leaves less room: the card's buttons may need a scroll.
        rule.onNodeWithText("Yerini göster").performScrollTo().performClick()
        waitForText("Oraya git")
        waitForText("☰ menüsünü açın", substring = true)
        shot("24-rehber-yerini-goster")
        rule.onNodeWithText("Oraya git").performClick()
        waitForText("Ne olduğunu yazın (isteğe bağlı)")
        shot("25-studyo-gorselden")

        // The tools under ＋ and the Ayarlar list (D87).
        rule.backToChat()
        rule.waitUntil(10_000) { rule.onAllNodesWithContentDescription("Araçlar").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("Araçlar").performClick()
        waitForText("Yapılacaklar")
        waitForText("Diğer")
        shot("26-arac-menusu")
        // The phone's back button closes the sheet.
        rule.runOnIdle { io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisUi.backHandler?.invoke() }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Diğer").fetchSemanticsNodes().isEmpty() }
        rule.openFromMenu("Ayarlar")
        waitForText("Hakkımda")
        shot("27-ayarlar-listesi")
        rule.onNodeWithText("Öğrendikleri").performScrollTo().performClick()
        waitForText("Seviye 1")
        shot("28-ogrendikleri")
    }

    /** Text without a colour of its own (the Settings headings) must be readable on the dark page. */
    @Test
    fun settingsTextIsReadable() {
        val graph = graph()
        rule.setContent { Box(Modifier.size(420.dp, 760.dp).testTag("app")) { JarvisApp(graph) { "" } } }
        waitForText("Hazır · internetsiz")
        rule.openFromMenu("Ayarlar")
        waitForText("Beyin")
        rule.onNodeWithText("Beyin").performScrollTo().performClick()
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

    /** A drawing on paper, photographed (here: drawn) and picked in "Görselden": drawn in 3D with no model at all (D64). */
    @Test
    fun aPhotoOfADrawingBecomes3dWithoutAModel() {
        val w = 600; val h = 420
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        img.createGraphics().apply {
            setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON)
            color = java.awt.Color(236, 236, 230); fillRect(0, 0, w, h)
            stroke = java.awt.BasicStroke(6f)
            color = java.awt.Color(30, 30, 40)
            drawRect(320, 180, 200, 170); drawPolygon(intArrayOf(300, 420, 540), intArrayOf(180, 80, 180), 3)
            color = java.awt.Color(230, 150, 20); drawOval(70, 60, 120, 120)
            dispose()
        }
        val bytes = java.io.ByteArrayOutputStream().also { ImageIO.write(img, "jpg", it) }.toByteArray()
        val bridge = AppUiTest.UiTestBridge().apply { picked = bytes }
        val graph = graph(bridge)
        rule.setContent { Box(Modifier.size(420.dp, 760.dp).testTag("app")) { JarvisApp(graph) { "" } } }
        waitForText("Hazır · internetsiz")
        rule.openFromMenu("Stüdyo")
        waitForText("🖼 Fotoğraftan")
        rule.onNodeWithText("🖼 Fotoğraftan").performClick()
        rule.waitUntil(10_000) { graph.studio.scene.value?.objects?.any { it.shape == "extrude" } == true }
        waitForText("modelsiz", substring = true)
        val scene = graph.studio.scene.value!!
        assertEquals(2, scene.objects.count { it.shape == "extrude" && it.group == "Çizim" })
        shot("25b-studyo-cizimden-3d")
    }

    /**
     * Rick was ended in the middle of a picture (D92): at the next start the last drawing is still there
     * and the cut-off request is offered again, not redone by itself.
     */
    @Test
    fun aDrawingCutOffIsOfferedAgain() {
        val bridge = AppUiTest.UiTestBridge()
        val first = graph(bridge)
        kotlinx.coroutines.runBlocking { first.studio.draw("güneş sistemini çiz") }
        bridge.files.write(io.github.ahmetdurmus1218.jarvis.ui.studio.StudioModel.PENDING, "gün batımında deniz kenarında bir deniz feneri")
        val graph = graph(bridge)
        rule.setContent { Box(Modifier.size(420.dp, 800.dp).testTag("app")) { JarvisApp(graph) { "" } } }
        waitForText("Hazır · internetsiz")
        rule.openFromMenu("Stüdyo")
        waitForText("Yarım kalan çizim", substring = true)
        rule.waitUntil(5_000) { graph.studio.scene.value?.objects?.any { it.label == "Satürn" } == true }
        shot("21b-studyo-yarim-kalan-cizim")
        rule.onNodeWithText("Kapat").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Yarım kalan çizim", substring = true).fetchSemanticsNodes().isEmpty() }
    }
}
