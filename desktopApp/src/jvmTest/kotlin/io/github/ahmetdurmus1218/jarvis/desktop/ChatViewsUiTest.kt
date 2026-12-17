package io.github.ahmetdurmus1218.jarvis.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.geometry.Offset
import io.github.ahmetdurmus1218.jarvis.ui.PlatformBridge
import io.github.ahmetdurmus1218.jarvis.ui.Pocket
import androidx.compose.ui.unit.dp
import io.github.ahmetdurmus1218.jarvis.core.llm.MockLlmEngine
import io.github.ahmetdurmus1218.jarvis.ui.AppGraph
import io.github.ahmetdurmus1218.jarvis.ui.JarvisApp
import io.github.ahmetdurmus1218.jarvis.ui.SpeechInput
import org.junit.Rule
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * D94: typed, the chat is a message list with the core small at the bottom; a tap on the small core
 * listens and the big core comes back. In the Studio the small core stands where the microphone was.
 */
class ChatViewsUiTest {
    @get:Rule
    val rule = createComposeRule()

    /** Hears one sentence as soon as it is opened. */
    private class Mic(var heard: String) : SpeechInput {
        override val engineName = "test"
        override fun isAvailable() = true
        override val canTranscribe = true
        override fun start(listener: SpeechInput.Listener) { listener.onFinal(heard) }
        override fun stop() {}
        override fun cancel() {}
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        val img = rule.onNodeWithTag("app").captureToImage().toAwtImage()
        val rgb = BufferedImage(img.width, img.height, BufferedImage.TYPE_INT_RGB)
        rgb.createGraphics().apply { drawImage(img, 0, 0, null); dispose() }
        ImageIO.write(rgb, "jpg", File("build/ui-screens").apply { mkdirs() }.resolve("$name.jpg"))
    }

    private fun waitForText(text: String, substring: Boolean = true) {
        rule.waitUntil(10_000) { rule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty() }
    }

    /** The big core is on screen (D130: it writes out neither the question nor the answer). */
    private fun waitForStage() {
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("rick-stage").fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
    }

    @Test
    fun typingShrinksTheCoreAndTalkingBringsItBack() {
        val graph = AppGraph(AppUiTest.UiTestBridge(Mic("Bugün günlerden ne?")), MockLlmEngine(tokenDelayMs = 0))
        graph.settings.update { it.copy(wizardDone = true, handsFree = false) }
        rule.setContent {
            Box(Modifier.size(400.dp, 780.dp).testTag("app")) {
                JarvisApp(graph) { "14 Ara 2026 10:20" }
            }
        }
        waitForText("efendim.")

        // Typed: the message list, the small core under it.
        rule.chatBox().performTextInput("12 çarpı 7 sonucunu söyler misin")
        rule.onNodeWithText("Gönder").performClick()
        waitForText("Sonuç 84 efendim.")
        rule.onNodeWithContentDescription("Konuşmak için dokunun").assertExists()
        rule.waitForIdle()
        rule.chatBox().performTextInput("Saat kaç?")
        rule.onNodeWithText("Gönder").performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Saat ", substring = true).fetchSemanticsNodes().size >= 2 }
        shot("36a-sohbet-yazili")

        // A tap on the small core: Rick listens, and the big core is back for the spoken turn.
        rule.onNodeWithContentDescription("Konuşmak için dokunun").performClick()
        waitForStage()
        assertTrue(rule.onAllNodesWithContentDescription("Konuşmak için dokunun").fetchSemanticsNodes().isEmpty())
        shot("36b-sohbet-sesli")

        // Drawing: the Studio, with the small core where the microphone button was.
        rule.chatBox().performTextInput("güneş sistemi çiz")
        rule.onNodeWithText("Gönder").performClick()
        waitForText("🎨 Stüdyo'da aç")
        rule.onNodeWithText("🎨 Stüdyo'da aç").performClick()
        waitForText("gezegen")
        rule.onNodeWithContentDescription("Stüdyo mikrofonu").assertExists()
        shot("36c-studyo-kucuk-kure")

        // Back in the chat the drawing request is a message, the core still small.
        rule.backToChat()
        waitForText("🎨 güneş sistemi çiz")
        rule.onNodeWithContentDescription("Konuşmak için dokunun").assertExists()
        shot("36d-sohbet-cizim-sonrasi")
    }

    /**
     * D95: the core follows the finger. Small, pulled up: big, and it stays big while typing. Big, pulled
     * down: small again. Big, pulled up: Rick goes to the notification bar (here a stand-in that counts).
     */
    @Test
    fun theCoreIsPulledUpAndDown() {
        var pocketed = 0
        val bridge = object : PlatformBridge by AppUiTest.UiTestBridge(Mic("Bugün günlerden ne?")) {
            override val pocket: Pocket = object : Pocket {
                override val label = "bildirim çubuğunda"
                override fun enter(): Boolean { pocketed++; return true }
            }
        }
        val graph = AppGraph(bridge, MockLlmEngine(tokenDelayMs = 0))
        graph.settings.update { it.copy(wizardDone = true, handsFree = false) }
        rule.setContent {
            Box(Modifier.size(400.dp, 780.dp).testTag("app")) {
                JarvisApp(graph) { "14 Ara 2026 10:20" }
            }
        }
        waitForText("efendim.")
        rule.chatBox().performTextInput("12 çarpı 7 sonucunu söyler misin")
        rule.onNodeWithText("Gönder").performClick()
        waitForText("Sonuç 84 efendim.")
        val dock = "Konuşmak için dokunun"
        rule.onNodeWithContentDescription(dock).assertExists()

        // Small core pulled up (while held: what letting go does), then let go: big, and kept big.
        rule.onNodeWithContentDescription(dock).performTouchInput { down(center); moveBy(Offset(0f, -60f)); moveBy(Offset(0f, -80f)) }
        waitForText("Bırakın: küre büyük kalsın", substring = false)
        shot("37a-kure-yukari-cekiliyor")
        rule.onNodeWithContentDescription(dock).performTouchInput { up() }
        rule.waitUntil(5_000) { rule.onAllNodesWithContentDescription(dock).fetchSemanticsNodes().isEmpty() }
        assertTrue(graph.settings.state.value.coreBig)
        rule.chatBox().performTextInput("Saat kaç?")
        rule.onNodeWithText("Gönder").performClick()
        waitForStage()
        assertTrue(rule.onAllNodesWithContentDescription(dock).fetchSemanticsNodes().isEmpty(), "typing keeps it big now")

        // Big core pulled down: small, the messages again.
        rule.onNodeWithTag("rick-stage").performTouchInput { down(Offset(centerX, 40f)); moveBy(Offset(0f, 70f)); moveBy(Offset(0f, 90f)) }
        waitForText("Bırakın: küre küçülsün", substring = false)
        shot("37b-kure-asagi-cekiliyor")
        rule.onNodeWithTag("rick-stage").performTouchInput { up() }
        rule.onNodeWithContentDescription(dock).assertExists()
        assertTrue(!graph.settings.state.value.coreBig)

        // Big again by talking, then flicked up: the notification bar.
        rule.onNodeWithContentDescription(dock).performClick()
        waitForStage()
        rule.onNodeWithTag("rick-stage").performTouchInput { down(Offset(centerX, height - 40f)); moveBy(Offset(0f, -70f)); moveBy(Offset(0f, -90f)) }
        waitForText("Bırakın: Rick bildirim çubuğunda sürsün", substring = false)
        shot("37c-bildirime-gonderiliyor")
        rule.onNodeWithTag("rick-stage").performTouchInput { up() }
        rule.waitUntil(5_000) { pocketed == 1 }

        // A short pull springs back and changes nothing.
        rule.onNodeWithTag("rick-stage").performTouchInput { swipeDown(startY = 20f, endY = 60f) }
        rule.waitForIdle()
        assertTrue(rule.onAllNodesWithContentDescription(dock).fetchSemanticsNodes().isEmpty())
        assertTrue(pocketed == 1)
    }

    /**
     * D102: spoken, the screen is the core and the sentence being said; the chart of a lab report is in the
     * message list. A picture asked by voice is drawn with the big core and shown in the chat when ready.
     */
    @Test
    fun talkingShowsOnlyTheCoreAndADrawingComesToTheChatWhenReady() {
        val mic = Mic("hemoglobinim 11,2, ferritin 8, b12 180 ve potasyum 4,2 çıktı")
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val cat = io.github.ahmetdurmus1218.jarvis.desktop.picture.DesktopPictures.jpeg(
            io.github.ahmetdurmus1218.jarvis.core.studio.ImageTo3D.Pixels(96, 64, IntArray(96 * 64) { i ->
                val x = i % 96; val y = i / 96
                (0xFF shl 24) or ((200 - y) shl 16) or ((120 + x / 2) shl 8) or (90 + y)
            }),
        )
        val model = object : io.github.ahmetdurmus1218.jarvis.ui.PictureModel {
            override val group = "picture-sd-gguf"
            override val slow = false
            override val maker = io.github.ahmetdurmus1218.jarvis.core.studio.picture.PictureMaker { _, _, onProgress ->
                onProgress(io.github.ahmetdurmus1218.jarvis.core.studio.picture.PictureProgress(io.github.ahmetdurmus1218.jarvis.core.studio.picture.PicturePipeline.Stage.DRAWING, 2, 8))
                gate.await()
                cat
            }
            override fun ready() = true
        }
        val bridge = object : PlatformBridge by AppUiTest.UiTestBridge(mic) {
            override val pictures: io.github.ahmetdurmus1218.jarvis.ui.PictureModel = model
            override fun decodeBitmap(bytes: ByteArray): androidx.compose.ui.graphics.ImageBitmap? =
                runCatching { org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()
        }
        val graph = AppGraph(bridge, MockLlmEngine(tokenDelayMs = 0))
        graph.settings.update { it.copy(wizardDone = true, handsFree = false) }
        rule.setContent {
            Box(Modifier.size(400.dp, 780.dp).testTag("app")) {
                JarvisApp(graph) { "14 Ara 2026 10:20" }
            }
        }
        waitForText("efendim.")
        val dock = "Konuşmak için dokunun"

        // Lab values said aloud: the core and one line; the chart is not over the core.
        rule.onNodeWithContentDescription("Mikrofon").performClick()
        waitForText("Ayrıntılar aşağıda")
        assertTrue(rule.onAllNodesWithText("TAHLİL ÖZETİ").fetchSemanticsNodes().isEmpty(), "no cards on the big core")
        shot("38a-sesli-sadece-kure")
        rule.onNodeWithText("Ayrıntılar aşağıda", substring = true).performClick()
        waitForText("TAHLİL ÖZETİ")
        rule.onNodeWithContentDescription(dock).assertExists()
        shot("38b-ayrintilar-listede")

        // A picture by voice: the big core while it is drawn, nothing jumps to the Studio.
        mic.heard = "bir kedi resmi çiz"
        rule.onNodeWithContentDescription(dock).performClick()
        waitForText("Çiziyorum")
        assertTrue(rule.onAllNodesWithContentDescription(dock).fetchSemanticsNodes().isEmpty(), "the big core stays while drawing")
        shot("38c-cizim-buyuk-kure")

        // Ready: the core moves down and the picture is in the chat.
        gate.complete(Unit)
        rule.waitUntil(10_000) { rule.onAllNodesWithContentDescription("Çizilen resim").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription(dock).assertExists()
        waitForText("Stüdyo'da aç")
        shot("38d-resim-sohbette")
    }
}
