package io.github.ahmetdurmus1218.jarvis.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import io.github.ahmetdurmus1218.jarvis.core.llm.MockLlmEngine
import io.github.ahmetdurmus1218.jarvis.core.pc.PcDisk
import io.github.ahmetdurmus1218.jarvis.core.pc.PcElement
import io.github.ahmetdurmus1218.jarvis.core.pc.PcFile
import io.github.ahmetdurmus1218.jarvis.core.pc.PcHands
import io.github.ahmetdurmus1218.jarvis.core.pc.PcKey
import io.github.ahmetdurmus1218.jarvis.core.pc.PcMove
import io.github.ahmetdurmus1218.jarvis.core.pc.PcResult
import io.github.ahmetdurmus1218.jarvis.core.pc.PcRole
import io.github.ahmetdurmus1218.jarvis.core.pc.PcScreen
import io.github.ahmetdurmus1218.jarvis.core.pc.PcScroll
import io.github.ahmetdurmus1218.jarvis.core.pc.PcSeen
import io.github.ahmetdurmus1218.jarvis.core.pc.PcState
import io.github.ahmetdurmus1218.jarvis.core.pc.PcWindow
import io.github.ahmetdurmus1218.jarvis.ui.AppGraph
import io.github.ahmetdurmus1218.jarvis.ui.JarvisApp
import io.github.ahmetdurmus1218.jarvis.ui.PlatformBridge
import org.junit.Rule
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** D150 as the user sees it: a press, the question before deleting, the PC's state, the switch (screenshots 60-63). */
class PcHandsUiTest {
    @get:Rule
    val rule = createComposeRule()

    private class Hands : PcHands {
        val did = mutableListOf<String>()
        private val win = PcWindow("1", "Hesabım", "chrome", w = 900, h = 700)
        private fun b(n: String) = PcElement(n, PcRole.BUTTON, n, 0, 0, 90, 30)
        override fun rickInFront() = true
        override suspend fun front() = win
        override suspend fun windows() = listOf(win)
        override suspend fun look(links: Boolean) = PcScreen("l", win, listOf(b("Kaydet"), b("Hesabı sil")))
        override suspend fun lookAtPicture(): PcScreen? = null
        override suspend fun pageText(max: Int): String? = null
        override suspend fun press(screen: PcScreen, element: PcElement): PcResult { did += element.name; return PcResult.Done() }
        override suspend fun type(window: PcWindow, screen: PcScreen?, field: PcElement?, text: String, replace: Boolean): PcResult = PcResult.Done(true)
        override suspend fun scroll(window: PcWindow, how: PcScroll): PcResult = PcResult.Done(true)
        override suspend fun key(window: PcWindow, key: PcKey): PcResult = PcResult.Done()
        override suspend fun move(window: PcWindow, how: PcMove): PcResult = PcResult.Done()
        override suspend fun showDesktop(): PcResult = PcResult.Done()
        override suspend fun point(screen: PcScreen, element: PcElement): PcResult = PcResult.Done()
        override suspend fun state() = PcState(listOf(PcDisk("C:", 210L shl 30, 476L shl 30)), 9L shl 30, 16L shl 30, "AMD Radeon RX 6600", 2L shl 30, 8L shl 30, 12)
        override suspend fun files(folder: String?): List<PcFile> = emptyList()
        override suspend fun open(file: PcFile): String? = null
        override suspend fun begin(mouse: Boolean) {}
        override suspend fun end() {}
        override suspend fun watchStart() = true
        override suspend fun watchEnd() = emptyList<PcSeen>()
    }

    private class Bridge(base: PlatformBridge, override val pcHands: PcHands) : PlatformBridge by base

    private fun shot(name: String) {
        rule.waitForIdle()
        val img = rule.onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage()
        val rgb = BufferedImage(img.width, img.height, BufferedImage.TYPE_INT_RGB)
        rgb.createGraphics().apply { drawImage(img, 0, 0, null); dispose() }
        ImageIO.write(rgb, "jpg", File("build/ui-screens").apply { mkdirs() }.resolve("$name.jpg"))
    }

    private fun wait(text: String) = rule.waitUntil(8_000) { rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun pressesAsksAndCanBeSwitchedOff() {
        val hands = Hands()
        val graph = AppGraph(Bridge(AppUiTest.UiTestBridge(), hands), MockLlmEngine(tokenDelayMs = 0))
        graph.settings.update { it.copy(wizardDone = true, handsFree = false, listenOnOpen = false) }
        rule.setContent { Box(Modifier.size(420.dp, 780.dp)) { JarvisApp(graph) { "24 Ara 2026 21:40" } } }
        val chat = { requireNotNull(graph.shownController) }
        rule.waitUntil(8_000) { graph.shownController != null }

        rule.runOnIdle { chat().send("Kaydet düğmesine bas") }
        wait("bastım")
        assertEquals(listOf("Kaydet"), hands.did)
        rule.runOnIdle { chat().send("bilgisayarın durumu nasıl") }
        wait("RX 6600")
        shot("60-bilgisayar-durumu")
        rule.runOnIdle { chat().send("Hesabı sil düğmesine bas") }
        wait("elinizle basın")
        shot("61-silmeden-once-sorar")
        assertEquals(1, hands.did.size)
        rule.onNode(hasText("Evet")).performClick()
        rule.waitUntil(8_000) { hands.did.size == 2 }
        shot("62-onaydan-sonra")

        rule.openFromMenu("Ayarlar")
        rule.onNode(hasText("İnternet ve güvenlik")).performScrollTo().performClick()
        wait("Ekran kontrolü")
        shot("63-ekran-kontrolu-ayari")
        assertTrue(graph.settings.state.value.pcControl)
        rule.runOnIdle { chat().send("ekran kontrolünü kapat") }
        rule.waitUntil(8_000) { !graph.settings.state.value.pcControl }
        assertFalse(graph.settings.state.value.pcControl)
    }
}
