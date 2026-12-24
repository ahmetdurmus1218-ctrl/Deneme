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

/** D150 and D151 as the user sees them: a press, the question before deleting, the state, the switch (screenshots 60-63), and the phone's own permission and folders (64-67). */
class PcHandsUiTest {
    @get:Rule
    val rule = createComposeRule()

    private open class Hands : PcHands {
        val did = mutableListOf<String>()
        protected open val win = PcWindow("1", "Hesabım", "chrome", w = 900, h = 700)
        private fun b(n: String) = PcElement(n, PcRole.BUTTON, n, 0, 0, 90, 30)
        override fun rickInFront() = true
        override suspend fun front(): PcWindow? = win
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
        override suspend fun state(): PcState = PcState(listOf(PcDisk("C:", 210L shl 30, 476L shl 30)), 9L shl 30, 16L shl 30, "AMD Radeon RX 6600", 2L shl 30, 8L shl 30, 12)
        override suspend fun files(folder: String?): List<PcFile> = emptyList()
        override suspend fun open(file: PcFile): String? = null
        override suspend fun begin(mouse: Boolean) {}
        override suspend fun end() {}
        override suspend fun watchStart() = true
        override suspend fun watchEnd() = emptyList<PcSeen>()
    }

    private class Bridge(base: PlatformBridge, override val pcHands: PcHands) : PlatformBridge by base

    /** The phone: the permission is off until the user opened it in Android's settings. */
    private class PhoneHands : Hands() {
        var on = false
        var opened = 0
        override val win = PcWindow("com.whatsapp", "Ali", "com.whatsapp", label = "WhatsApp", w = 400, h = 850)
        override val phone get() = true
        override fun missing() = if (on) null else "Bunun için Android'in bir iznini elinizle açmanız gerekiyor: “Rick ekran kontrolü”. Yalnız siz isteyince ekrana bakarım; okuduğum telefondan çıkmaz, banka ve şifre uygulamalarına hiç bakmam. İzin ekranını açayım mı?"
        override val permissionOff get() = !on
        override fun openPermission() { opened++ }
        override suspend fun state() = PcState(listOf(PcDisk("Telefon", 61L shl 30, 256L shl 30)), 9L shl 30, 16L shl 30, battery = 63, charging = true)
    }

    private class PhoneBridge(base: PlatformBridge, override val pcHands: PhoneHands) : PlatformBridge by base {
        override val platform = io.github.ahmetdurmus1218.jarvis.core.models.Platform.ANDROID
        val given = mutableListOf("Belgelerim", "WhatsApp Documents")
        override val screenAccess = object : io.github.ahmetdurmus1218.jarvis.ui.ScreenAccess {
            override fun on() = pcHands.on
            override fun openSettings() { pcHands.opened++ }
            override fun openAppInfo() {}
            override fun folders() = given.toList()
            override suspend fun addFolder() = given.add("Yeni")
            override fun removeFolder(index: Int) { given.removeAt(index) }
        }
    }

    @Test
    fun onThePhoneThePermissionIsExplainedAndTheRestIsTheSame() {
        val hands = PhoneHands()
        val bridge = PhoneBridge(AppUiTest.UiTestBridge(), hands)
        val graph = AppGraph(bridge, MockLlmEngine(tokenDelayMs = 0))
        graph.settings.update { it.copy(wizardDone = true, handsFree = false, listenOnOpen = false) }
        rule.setContent { Box(Modifier.size(412.dp, 860.dp)) { JarvisApp(graph) { "24 Ara 2026 21:40" } } }
        val chat = { requireNotNull(graph.shownController) }
        rule.waitUntil(8_000) { graph.shownController != null }

        rule.runOnIdle { chat().send("Kaydet düğmesine bas") }
        wait("İzin ekranını açayım mı?")
        shot("64-telefon-izin-sorusu")
        rule.onNode(hasText("Evet")).performClick()
        rule.waitUntil(8_000) { hands.opened == 1 }
        assertEquals(0, hands.did.size)
        rule.openFromMenu("Ayarlar")
        rule.onNode(hasText("İnternet ve güvenlik")).performScrollTo().performClick()
        rule.onNode(hasText("Dosya klasörü ekle")).performScrollTo()
        shot("65-telefon-izin-ayari-kapali")
        rule.runOnIdle { hands.on = true }
        wait("✓ İzin açık")
        rule.onNode(hasText("Dosya klasörü ekle")).performScrollTo()
        shot("66-telefon-izin-ayari-acik")
        rule.runOnIdle { chat().send("Kaydet düğmesine bas") }
        rule.waitUntil(8_000) { hands.did.size == 1 }
        rule.runOnIdle { chat().send("telefonun durumu nasıl") }
        rule.waitUntil(8_000) { chat().turns.value.lastOrNull()?.scenes?.any { "63" in it.sahne.ses } == true }
        rule.runOnIdle { chat().send("Hesabı sil düğmesine bas") }
        rule.waitUntil(8_000) { chat().turns.value.lastOrNull()?.offer != null }
        assertEquals(1, hands.did.size)
        rule.backToChat()
        shot("67-telefon-silmeden-once")
    }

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
