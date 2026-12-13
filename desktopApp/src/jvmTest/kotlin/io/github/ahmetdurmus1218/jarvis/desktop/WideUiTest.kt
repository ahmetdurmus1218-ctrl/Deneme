package io.github.ahmetdurmus1218.jarvis.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import io.github.ahmetdurmus1218.jarvis.core.llm.MockLlmEngine
import io.github.ahmetdurmus1218.jarvis.ui.AppGraph
import io.github.ahmetdurmus1218.jarvis.ui.JarvisApp
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test

/**
 * A PC-sized window (1280 px; the default test window is 1024): the sidebar, the side panel next
 * to the chat, and Mark 2 with its panels beside the sidebar.
 */
@OptIn(ExperimentalTestApi::class)
class WideUiTest {
    private val outDir = File("build/ui-screens").apply { mkdirs() }

    private fun ComposeUiTest.shot(name: String) {
        waitForIdle()
        val img = onNodeWithTag("app").captureToImage().toAwtImage()
        val rgb = BufferedImage(img.width, img.height, BufferedImage.TYPE_INT_RGB)
        rgb.createGraphics().apply { drawImage(img, 0, 0, null); dispose() }
        ImageIO.write(rgb, "jpg", File(outDir, "$name.jpg"))
    }

    private fun ComposeUiTest.waitForText(text: String, substring: Boolean = false) {
        try {
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty() }
        } catch (e: Throwable) {
            shot("fail-wide-${text.filter { it.isLetterOrDigit() }.take(20)}")
            throw e
        }
    }

    private fun graph(hudMark: Int = 1): AppGraph {
        val g = AppGraph(AppUiTest.UiTestBridge(), MockLlmEngine(tokenDelayMs = 0))
        g.settings.update { it.copy(wizardDone = true, handsFree = false, hudMark = hudMark, city = "Manisa") }
        return g
    }

    /** A full-HD monitor: the core grows with the window and the answer keeps a readable width (v1.20.1). */
    @Test
    fun aBigMonitorGetsABigCore() = runDesktopComposeUiTest(1920, 1040) {
        val graph = graph()
        setContent { Box(Modifier.fillMaxSize().testTag("app")) { JarvisApp(graph) { "" } } }
        waitForText("Hazır · internetsiz")
        shot("29a-pc-buyuk-ekran-bekliyor")
        onNode(hasSetTextAction()).performTextInput("12 çarpı 7 kaç")
        onNodeWithText("Gönder").performClick()
        waitForText("84")
        shot("29b-pc-buyuk-ekran-cevap")
    }

    @Test
    fun theTourAndTheSidePanel() = runDesktopComposeUiTest(1280, 760) {
        val graph = graph()
        setContent { Box(Modifier.fillMaxSize().testTag("app")) { JarvisApp(graph) { "" } } }
        waitForText("Hazır · internetsiz")
        // The side panel of a wide window.
        waitForText("SON ÇİZİM")
        onNode(hasSetTextAction()).performTextInput("Ne yapabilirim burada?")
        onNodeWithText("Gönder").performClick()
        waitForText("Nereden başlamak istersiniz?")
        shot("29-pc-genis-tur")
        onNodeWithText("Rick → Yapılacaklar").performClick()
        waitForText("Yapılacaklar", substring = true)
        shot("30-pc-yapilacaklar")
    }

    @Test
    fun mark2ShowsRealPanels() = runDesktopComposeUiTest(1280, 800) {
        val graph = graph(hudMark = 2)
        setContent { Box(Modifier.fillMaxSize().testTag("app")) { JarvisApp(graph) { "3 Kas 2026 14:05" } } }
        waitForText("SİSTEM")
        waitForText("Manisa ·", substring = true)
        waitForText("EV · SİMÜLASYON")
        shot("17-mark2")
    }
}
