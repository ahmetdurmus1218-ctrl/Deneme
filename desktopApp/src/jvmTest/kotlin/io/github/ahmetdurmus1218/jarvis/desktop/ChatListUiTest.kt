package io.github.ahmetdurmus1218.jarvis.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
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
import kotlin.test.assertTrue

/**
 * D103: what was said and done stays as chats, like a ChatGPT or Claude window: the ☰ menu lists them
 * (a drawer on a phone, on the left on a PC), with a new chat, search, rename and delete. The Studio and
 * Ayarlar are in the same menu; on a wide PC window the Studio opens beside the chat.
 */
@OptIn(ExperimentalTestApi::class)
class ChatListUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val outDir = File("build/ui-screens").apply { mkdirs() }

    private fun save(img: java.awt.Image, w: Int, h: Int, name: String) {
        val rgb = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        rgb.createGraphics().apply { drawImage(img, 0, 0, null); dispose() }
        ImageIO.write(rgb, "jpg", File(outDir, "$name.jpg"))
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        val img = rule.onNodeWithTag("app").captureToImage().toAwtImage()
        save(img, img.width, img.height, name)
    }

    private fun ComposeUiTest.wideShot(name: String) {
        waitForIdle()
        val img = onNodeWithTag("app").captureToImage().toAwtImage()
        save(img, img.width, img.height, name)
    }

    private val CLOCK_ANSWER = SemanticsMatcher("a clock answer") { n ->
        n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { Regex("""^Saat \d{1,2}:\d\d""").containsMatchIn(it.text) }
    }

    private fun SemanticsNodeInteractionsProvider.has(text: String, substring: Boolean = false) =
        onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()

    private fun graph(): AppGraph {
        val g = AppGraph(AppUiTest.UiTestBridge(), MockLlmEngine(tokenDelayMs = 0))
        g.settings.update { it.copy(wizardDone = true, handsFree = false, city = "Manisa") }
        return g
    }

    private fun SemanticsNodeInteractionsProvider.ask(text: String, answer: String, wait: (() -> Boolean) -> Unit) {
        chatBox().performTextInput(text)
        onNodeWithText("Gönder").performClick()
        wait { has(answer, substring = true) }
    }

    @Test
    fun chatsOnAPhone() {
        val graph = graph()
        rule.setContent { Box(Modifier.size(400.dp, 800.dp).testTag("app")) { JarvisApp(graph) { "14 Ara 2026 10:20" } } }
        rule.waitUntil(10_000) { rule.has("Hazır · internetsiz") }
        val wait: (() -> Boolean) -> Unit = { c -> rule.waitUntil(10_000, c) }

        rule.ask("12 çarpı 7 sonucunu söyler misin", "Sonuç 84 efendim.", wait)
        rule.ask("Peki 9 çarpı 9?", "81", wait)
        rule.waitUntil(10_000) { graph.chats.entries.value.singleOrNull()?.count == 2 }

        // ☰ → the drawer: this chat, already titled from its first question.
        rule.onNodeWithContentDescription("Menü").performClick()
        rule.waitUntil(5_000) { rule.has("12 çarpı 7 sonucunu", substring = true) }
        assertTrue(rule.has("Bugün"))
        shot("60a-telefon-menu-tek-sohbet")

        // A new chat: the screen empties, the first one stays in the list.
        rule.onNodeWithText("Yeni sohbet").performClick()
        rule.waitUntil(5_000) { !rule.has("Sonuç 84 efendim.") }
        shot("60b-telefon-yeni-sohbet")
        rule.ask("Saat kaç?", "Saat", wait)
        rule.ask("Güneş sistemini çiz", "Güneş sistemi", wait)
        rule.backToChat()
        rule.waitUntil(10_000) { graph.chats.entries.value.size == 2 }

        rule.onNodeWithContentDescription("Menü").performClick()
        rule.waitUntil(5_000) { rule.has("Saat kaç", substring = true) }
        shot("60c-telefon-sohbet-listesi")

        // ⋯ → rename or delete.
        rule.onNodeWithContentDescription("Sohbet seçenekleri: Saat kaç").performClick()
        rule.waitUntil(5_000) { rule.has("Yeniden adlandır") }
        shot("60d-telefon-sohbet-secenekleri")
        rule.onNodeWithText("Yeniden adlandır").performClick()
        rule.onNode(hasSetTextAction() and hasContentDescription("Sohbetin yeni adı")).performTextInput(" ve çizim")
        rule.onNodeWithText("Tamam").performClick()
        rule.waitUntil(5_000) { graph.chats.entries.value.any { it.title == "Saat kaç ve çizim" } }

        // Search reads the chats themselves, not only their titles.
        rule.onNode(hasSetTextAction() and hasContentDescription("Sohbetlerde ara")).performTextInput("carpi 9")
        rule.waitUntil(5_000) { rule.has("1 sohbet bulundu") && !rule.has("Saat kaç ve çizim") }
        assertTrue(rule.has("12 çarpı 7 sonucunu", substring = true))
        shot("60e-telefon-sohbet-arama")

        // The old chat opens again with every exchange, as a message list.
        rule.onNodeWithText("12 çarpı 7 sonucunu", substring = true).performClick()
        rule.waitUntil(5_000) { rule.has("Sonuç 84 efendim.") && rule.has("Peki 9 çarpı 9?") }
        shot("60f-telefon-eski-sohbet-acildi")
        assertEquals(2, graph.shownController!!.turns.value.size)
    }

    @Test
    fun chatsOnAPc() = runDesktopComposeUiTest(1280, 800) {
        val graph = graph()
        setContent { Box(Modifier.fillMaxSize().testTag("app")) { JarvisApp(graph) { "14 Ara 2026 10:20" } } }
        waitUntil(timeoutMillis = 10_000) { has("Hazır · internetsiz") }
        val wait: (() -> Boolean) -> Unit = { c -> waitUntil(timeoutMillis = 10_000, condition = c) }
        // No ☰ on a wide window: the menu is always on the left.
        assertTrue(onAllNodesWithContentDescription("Menü").fetchSemanticsNodes().isEmpty())

        ask("12 çarpı 7 sonucunu söyler misin", "Sonuç 84 efendim.", wait)
        waitUntil(timeoutMillis = 10_000) { graph.chats.entries.value.size == 1 }
        onNodeWithText("Yeni sohbet").performClick()
        // The answer is the real time ("Saat 20:11."): matched by its shape, never by a fixed hour.
        chatBox().performTextInput("Saat kaç?")
        onNodeWithText("Gönder").performClick()
        wait { onAllNodes(CLOCK_ANSWER).fetchSemanticsNodes().isNotEmpty() }
        waitUntil(timeoutMillis = 10_000) { graph.chats.entries.value.size == 2 }
        wideShot("61a-pc-sohbet-listesi")

        // The Studio beside the chat, like a canvas next to the conversation.
        openFromMenu("Stüdyo")
        waitUntil(timeoutMillis = 10_000) { has("Çiz") }
        assertTrue(has("Sohbet")  || has("Rick'e yazın…"))
        wideShot("61b-pc-studyo-yaninda")
        onNodeWithContentDescription("Stüdyoyu kapat").performClick()
        waitUntil(timeoutMillis = 5_000) { !has("✕ Kapat") }

        // Ayarlar from the bottom of the menu; the switch that keeps chats is in İnternet ve güvenlik.
        openFromMenu("Ayarlar")
        waitUntil(timeoutMillis = 5_000) { has("İnternet ve güvenlik") }
        onNodeWithText("İnternet ve güvenlik").performScrollTo().performClick()
        waitUntil(timeoutMillis = 5_000) { has("Sohbetleri kaydet", substring = true) }
        wideShot("61c-pc-gizlilik-sohbet-kaydi")
    }
}
