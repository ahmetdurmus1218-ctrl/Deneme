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
import androidx.compose.ui.unit.dp
import io.github.ahmetdurmus1218.jarvis.core.llm.MockLlmEngine
import io.github.ahmetdurmus1218.jarvis.core.models.Platform
import io.github.ahmetdurmus1218.jarvis.ui.AppGraph
import io.github.ahmetdurmus1218.jarvis.ui.JarvisApp
import io.github.ahmetdurmus1218.jarvis.ui.PlatformBridge
import io.github.ahmetdurmus1218.jarvis.ui.screens.SettingsPage
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisUi
import org.junit.Rule
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Every place of the app, once, at a phone's size (the phone's tool list) and at a PC's size:
 * each card under ＋ opens and comes back with the back key, each Ayarlar page opens and comes back
 * with "‹ Ayarlar", each Studio kind draws. Nothing may crash, and each place shows what it is for.
 * The pictures go to build/ui-screens/50-… (phone) and 51-… (PC) for the gallery.
 */
class EveryScreenUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val outDir = File("build/ui-screens").apply { mkdirs() }

    private fun texts(): List<String> {
        val texts = mutableListOf<String>()
        fun collect(n: SemanticsNode) {
            n.config.getOrNull(SemanticsProperties.Text)?.forEach { texts += it.text }
            n.config.getOrNull(SemanticsProperties.EditableText)?.let { texts += "[${it.text}]" }
            n.config.getOrNull(SemanticsProperties.ContentDescription)?.forEach { texts += "($it)" }
            n.children.forEach(::collect)
        }
        collect(rule.onNodeWithTag("app").fetchSemanticsNode())
        return texts
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        val img = rule.onNodeWithTag("app").captureToImage().toAwtImage()
        val rgb = BufferedImage(img.width, img.height, BufferedImage.TYPE_INT_RGB)
        rgb.createGraphics().apply { drawImage(img, 0, 0, null); dispose() }
        ImageIO.write(rgb, "jpg", File(outDir, "$name.jpg"))
        File(outDir, "$name.txt").writeText(texts().joinToString(" | "))
    }

    private fun has(text: String, substring: Boolean = true) =
        rule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(where: String, text: String, timeoutMs: Long = 10_000) {
        try {
            rule.waitUntil(timeoutMs) { has(text) }
        } catch (e: Throwable) {
            shot("fail-$where")
            fail("$where: \"$text\" görünmedi. Ekranda: ${texts().joinToString(" | ").take(600)}")
        }
    }

    /** Back to the Rick tab's start, with the system back key (Android) as the user would press it. */
    private fun backHome(where: String) {
        repeat(6) {
            val went = rule.runOnIdle { JarvisUi.backHandler?.invoke() == true }
            if (!went) return@repeat
        }
        rule.waitForIdle()
        if (rule.onAllNodesWithContentDescription("Araçlar").fetchSemanticsNodes().isEmpty()) {
            shot("fail-geri-$where")
            fail("$where: geri tuşu Rick'e dönmedi. Ekranda: ${texts().joinToString(" | ").take(600)}")
        }
    }

    private fun openTool(title: String) {
        rule.onNodeWithContentDescription("Araçlar").performClick()
        waitFor("araçlar", "Diğer")
        val node = rule.onAllNodesWithText(title)[0]
        runCatching { node.performScrollTo() }
        node.performClick()
        rule.waitForIdle()
    }

    /** File names without Turkish letters (some file systems show them as "?"). */
    private fun ascii(s: String) = s.lowercase().map { c ->
        when (c) { 'ç' -> 'c'; 'ğ' -> 'g'; 'ı' -> 'i'; 'ö' -> 'o'; 'ş' -> 's'; 'ü' -> 'u'; else -> c }
    }.filter { it in 'a'..'z' }.joinToString("")

    private class Phone(base: AppUiTest.UiTestBridge) : PlatformBridge by base {
        override val platform = Platform.ANDROID
    }

    private fun walk(prefix: String, phone: Boolean, width: Int, height: Int) {
        val bridge: PlatformBridge = if (phone) Phone(AppUiTest.UiTestBridge()) else AppUiTest.UiTestBridge()
        val graph = AppGraph(bridge, MockLlmEngine(tokenDelayMs = 0))
        graph.settings.update { it.copy(wizardDone = true, handsFree = false) }
        rule.setContent { Box(Modifier.size(width.dp, height.dp).testTag("app")) { JarvisApp(graph) { "14 Ara 2026 10:00" } } }
        waitFor("açılış", "Hazır · internetsiz")
        shot("$prefix-00-rick")

        // Each tool, with what its screen must show (null: it only asks for a file, which the test cancels).
        val tools = buildList {
            add("Kamera" to null)
            add("Video ve ses" to null)
            add("Atölye" to "Ne yapalım?")
            add("Kitaplık" to "KİTAPLIK")
            add("El kontrolü" to "EL KONTROLÜ")
            add("Uyku modu" to null)
            add("Belge ekle" to "‹ Ayarlar")
            add("Acil durum" to "ACİL DURUM")
            add("Harita" to "Çevrimdışı harita")
            add("Resim seç" to null)
            if (!phone) add("Ekranı göster" to null)
            add("Yazı çevir" to null)
            add("Bulmacalar" to "BULMACALAR")
            add("Kahve falı" to null)
            // 1.26.11: Rick opens as the written chat, so the briefing's cards come straight into the message list.
            add("Günlük brifing" to "Hepsi bu kadar")
            add("Yapılacaklar" to "YAPILACAKLAR")
            add("Bağlantı" to "BAĞLANTISI")
            add("Ev" to "SİMÜLASYON")
        }
        tools.forEachIndexed { i, (title, expect) ->
            openTool(title)
            if (expect != null) waitFor(title, expect)
            shot("$prefix-1${'a' + i}-${ascii(title)}")
            backHome(title)
        }
        // The phone's card list and the PC's differ only by "Ekranı göster".
        rule.onNodeWithContentDescription("Araçlar").performClick()
        waitFor("araçlar", "Diğer")
        assertTrue(has("Ekranı göster") != phone, "Ekranı göster yalnız PC'de")
        shot("$prefix-10-araclar")
        backHome("araçlar")

        // Ayarlar: every page and back.
        rule.openFromMenu("Ayarlar")
        waitFor("ayarlar", "Tam offline mod")
        shot("$prefix-20-ayarlar")
        SettingsPage.entries.forEachIndexed { i, p ->
            rule.onNodeWithText(p.title).performScrollTo().performClick()
            waitFor(p.title, "‹ Ayarlar")
            rule.waitForIdle()
            shot("$prefix-2${'a' + i}-${p.name.lowercase()}")
            rule.onNodeWithText("‹ Ayarlar").performClick()
            waitFor("${p.title} geri", "Tam offline mod")
        }

        // Stüdyo: each kind of drawing from its own box.
        rule.openFromMenu("Stüdyo")
        waitFor("stüdyo", "Çiz")
        shot("$prefix-30-studyo")
        listOf(
            "3d" to "Güneş sistemini çiz",
            "sema" to "fikir -> taslak -> test -> yayın",
            "grafik" to "elma 3, armut 5, muz 2 grafiği",
        ).forEachIndexed { i, (name, ask) ->
            rule.onNode(hasSetTextAction() and hasContentDescription("Stüdyo isteği")).performTextInput(ask)
            rule.onNodeWithText("Çiz").performClick()
            rule.waitUntil(10_000) { graph.studio.history.value.size == i + 1 }
            shot("$prefix-3${'a' + i}-studyo-$name")
        }
        backHome("stüdyo")

        // The chat both ways, and a reply with a number checked against its source.
        rule.chatBox().performTextInput("12 çarpı 7 sonucunu söyler misin")
        rule.onNodeWithText("Gönder").performClick()
        waitFor("hesap", "Sonuç 84 efendim.")
        shot("$prefix-40-sohbet")
        // Lab results typed in: the chart against the ranges, every number from what was written (D101).
        rule.chatBox().performTextInput("hemoglobinim 11,2, ferritin 8, b12 180 ve potasyum 4,2 çıktı")
        rule.onNodeWithText("Gönder").performClick()
        waitFor("tahlil", "TAHLİL ÖZETİ")
        waitFor("tahlil kartı", "Hemoglobin 11,2, aralığın altında.")
        runCatching { rule.onAllNodesWithText("TAHLİL ÖZETİ")[0].performScrollTo() }
        shot("$prefix-42-tahlil")
        runCatching { rule.onAllNodesWithText("Ferritin (demir deposu) 8, aralığın altında.", substring = true)[0].performScrollTo() }
        shot("$prefix-43-tahlil-kartlar")
        // A file given: Rick asks what to do and offers what fits it.
        rule.runOnIdle { graph.shownController!!.giveFile(io.github.ahmetdurmus1218.jarvis.ui.GivenFile("tahlil.pdf", "application/pdf", "/yok/tahlil.pdf", 1200)) }
        waitFor("dosya", "Tahlili açıkla")
        shot("$prefix-44-dosya-verildi")
        rule.onNodeWithContentDescription("Büyük küre").performClick()
        rule.waitForIdle()
        shot("$prefix-41-buyuk-kure")
    }

    @Test
    fun everyPlaceAtAPhonesSize() = walk("50", phone = true, width = 400, height = 800)

    @Test
    fun everyPlaceAtAPcsSize() = walk("51", phone = false, width = 1024, height = 768)
}
