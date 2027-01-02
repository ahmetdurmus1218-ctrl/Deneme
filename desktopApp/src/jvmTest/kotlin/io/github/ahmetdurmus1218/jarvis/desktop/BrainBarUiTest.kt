package io.github.ahmetdurmus1218.jarvis.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import io.github.ahmetdurmus1218.jarvis.core.llm.MockLlmEngine
import io.github.ahmetdurmus1218.jarvis.core.llm.SpeedSample
import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.ui.AppGraph
import io.github.ahmetdurmus1218.jarvis.ui.ImportOutcome
import io.github.ahmetdurmus1218.jarvis.ui.JarvisApp
import io.github.ahmetdurmus1218.jarvis.ui.ModelStorage
import io.github.ahmetdurmus1218.jarvis.ui.PlatformBridge
import org.junit.Rule
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** D136: the brain and thinking pickers under the message box, as the user sees them (screenshots 36-39). */
class BrainBarUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val installed = setOf("llm-qwen35-4b-q4km", "llm-qwen35-9b-q4km", "llm-gemma4-12b-qat", "bin-llama-server-vulkan")

    private class Bridge(private val base: PlatformBridge, installed: Set<String>, phoneRamGb: Double? = null, override val chipBrain: Boolean = false, override val storageBrain: Boolean = false) : PlatformBridge by base {
        override val platform = if (phoneRamGb != null) io.github.ahmetdurmus1218.jarvis.core.models.Platform.ANDROID else base.platform
        private val ram = phoneRamGb
        override fun deviceInfo() = base.deviceInfo().let { d -> if (ram != null) d.copy(totalRamGb = ram) else d }
        override val models = object : ModelStorage {
            override fun isInstalled(item: LockedItem) = item.id in installed
            override fun pathOf(item: LockedItem) = "/models/" + item.fileName
            override fun commit(item: LockedItem, tempPath: String) {}
            override fun delete(item: LockedItem) {}
            override fun deleteTemp(tempPath: String) {}
            override fun importedUnverifiedFiles() = emptyList<String>()
            override fun keepUnverified(tempPath: String, fileName: String) {}
            override suspend fun pickAndImport(): ImportOutcome = ImportOutcome.Cancelled
        }
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        // The menus open in their own popup: the whole window is captured.
        val img = rule.onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage()
        val rgb = BufferedImage(img.width, img.height, BufferedImage.TYPE_INT_RGB)
        rgb.createGraphics().apply { drawImage(img, 0, 0, null); dispose() }
        ImageIO.write(rgb, "jpg", File("build/ui-screens").apply { mkdirs() }.resolve("$name.jpg"))
    }

    @Test
    fun brainsArePickedByNameAndThinkingByLevel() {
        val graph = AppGraph(Bridge(AppUiTest.UiTestBridge(), installed), MockLlmEngine(tokenDelayMs = 0))
        graph.settings.update { it.copy(wizardDone = true, handsFree = false, listenOnOpen = false) }
        graph.brains.record(SpeedSample("llm-qwen35-9b-q4km", null, 700, 32.0, null))
        graph.brains.record(SpeedSample("llm-gemma4-12b-qat", null, 1300, 14.0, null))
        rule.setContent {
            Box(Modifier.size(420.dp, 780.dp).testTag("app")) {
                JarvisApp(graph) { "16 Ara 2026 21:40" }
            }
        }
        // The pickers stand under the message box.
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("brain-picker").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Otomatik", substring = true).assertExistsCompat()
        rule.onNodeWithText("Düşünme: Orta", substring = true).assertExistsCompat()
        shot("36-beyin-secici")

        rule.onNodeWithTag("brain-picker").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("kurulu değil · indir").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(rule.onAllNodesWithText("Gemma 4 12B", substring = false).fetchSemanticsNodes().isNotEmpty())
        shot("37-beyin-listesi")
        rule.onAllNodesWithText("Gemma 4 12B", substring = false).onFirst().performClick()
        rule.waitForIdle()
        assertEquals("llm-gemma4-12b-qat", graph.settings.state.value.llmId)

        rule.onNodeWithTag("think-picker").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Yüksek", substring = false).fetchSemanticsNodes().isNotEmpty() }
        shot("38-dusunme-secici")
        rule.onAllNodesWithText("Yüksek", substring = false).onFirst().performClick()
        rule.waitForIdle()
        assertEquals("HIGH", graph.settings.state.value.thinkLevel)
        assertEquals("llm-gemma4-12b-qat", graph.settings.state.value.llmId, "the level never changes a picked brain")
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Düşünme: Yüksek", substring = true).fetchSemanticsNodes().isNotEmpty() }
        shot("39-secildi")

        // Back to Otomatik.
        rule.onNodeWithTag("brain-picker").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Rick seçer", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodesWithText("Otomatik", substring = false).onFirst().performClick()
        rule.waitForIdle()
        assertNull(graph.settings.state.value.llmId)
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertExistsCompat() { assertExists() }

    /** The user's phone (v1.26.0 report): 12B picked by name, the chip showed E4B. Now it shows 12B (screenshot 40). */
    @Test
    fun aPhonesPickedBrainIsTheOneOnTheChip() {
        val phone = setOf("llm-gemma4-e4b-litertlm", "llm-gemma4-12b-litertlm")
        val graph = AppGraph(Bridge(AppUiTest.UiTestBridge(), phone, phoneRamGb = 11.2), MockLlmEngine(tokenDelayMs = 0))
        graph.settings.update { it.copy(wizardDone = true, handsFree = false, listenOnOpen = false) }
        rule.setContent {
            Box(Modifier.size(420.dp, 780.dp).testTag("app")) {
                JarvisApp(graph) { "17 Ara 2026 08:40" }
            }
        }
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("brain-picker").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("brain-picker").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Gemma 4 12B", substring = false).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(rule.onAllNodesWithText("belleğe ağır gelebilir", substring = true).fetchSemanticsNodes().isNotEmpty())
        rule.onAllNodesWithText("Gemma 4 12B", substring = false).onFirst().performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("🧠 Gemma 4 12B ▾", substring = false).fetchSemanticsNodes().isNotEmpty() }
        assertEquals("llm-gemma4-12b-litertlm", graph.settings.state.value.llmId)
        rule.onNodeWithTag("brain-picker").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("✓ Gemma 4 12B", substring = false).fetchSemanticsNodes().isNotEmpty() }
        shot("40-telefon-12b-secili")
    }

    private fun phone(installed: Set<String>, chip: Boolean, storage: Boolean = false): AppGraph {
        val graph = AppGraph(Bridge(AppUiTest.UiTestBridge(), installed, phoneRamGb = 15.5, chipBrain = chip, storageBrain = storage), MockLlmEngine(tokenDelayMs = 0))
        graph.settings.update { it.copy(wizardDone = true, handsFree = false, listenOnOpen = false) }
        rule.setContent {
            Box(Modifier.size(420.dp, 900.dp).testTag("app")) {
                JarvisApp(graph) { "31 Ara 2026 18:40" }
            }
        }
        return graph
    }

    private val gemmas = setOf("llm-gemma4-e2b-litertlm", "llm-gemma4-e4b-litertlm", "llm-gemma4-12b-litertlm")

    private fun openPage(title: String) {
        if (shown("‹ Ayarlar")) {
            rule.onAllNodesWithText("‹ Ayarlar", substring = true).onFirst().performClick()
        } else {
            rule.waitUntil(10_000) { rule.onAllNodesWithContentDescription("Araçlar").fetchSemanticsNodes().isNotEmpty() }
            rule.openFromMenu("Ayarlar")
        }
        rule.waitUntil(5_000) { shown(title, part = false) }
        rule.onAllNodesWithText(title, substring = false).onFirst().performScrollTo().performClick()
        rule.waitForIdle()
    }

    private fun shown(text: String, part: Boolean = true) = rule.onAllNodesWithText(text, substring = part).fetchSemanticsNodes().isNotEmpty()

    /** The 35B on the phone's AI chip (D169): the fourth brain, by name, only when picked (screenshots 41 and 42). */
    @Test
    fun theChipsBrainIsAFourthLine() {
        val graph = phone(gemmas + "llm-qwen4-35b-chip", chip = true)
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("brain-picker").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("brain-picker").performClick()
        rule.waitUntil(5_000) { shown("Qwen4 35B (çip)", part = false) }
        assertTrue(shown("yalnız siz seçince"))
        shot("41-cip-beyin-secici")
        rule.onAllNodesWithText("Qwen4 35B (çip)", substring = false).onFirst().performClick()
        rule.waitUntil(5_000) { shown("🧠 Qwen4 35B (çip) ▾", part = false) }
        assertEquals("llm-qwen4-35b-chip", graph.settings.state.value.llmId)
        shot("42-cip-secili")
    }

    /** Settings → Beyin and Modeller (screenshots 43 and 44): what it costs is said before it is switched on or fetched. */
    @Test
    fun theChipsBrainInSettingsAndModels() {
        phone(gemmas, chip = true)
        openPage("Beyin")
        rule.onAllNodesWithText("Belleğin çoğunu alır", substring = true).onFirst().performScrollTo()
        assertTrue(shown("Qwen4 35B"))
        shot("43-cip-ayarlar-beyin")
        openPage("Modeller")
        rule.waitUntil(5_000) { shown("Qwen4 35B (yapay zekâ çipinde)") }
        rule.onAllNodesWithText("Qwen4 35B (yapay zekâ çipinde)", substring = true).onFirst().performScrollTo()
        shot("44-cip-modeller")
    }

    /** The 26B from the phone's storage (D176, screenshots 45 to 47). */
    @Test
    fun the26BIsTheSlowButBestBrain() {
        val graph = phone(gemmas + "llm-gemma4-26b-phone", chip = true, storage = true)
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("brain-picker").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("brain-picker").performClick()
        rule.waitUntil(5_000) { shown("en doğru cevap · yavaş") }
        shot("45-26b-beyin-secici")
        rule.onAllNodesWithText("Gemma 4 26B-A4B", substring = false).onFirst().performClick()
        rule.waitUntil(5_000) { shown("🧠 Gemma 4 26B-A4B ▾", part = false) }
        assertEquals("llm-gemma4-26b-phone", graph.settings.state.value.llmId)
        openPage("Beyin")
        rule.onAllNodesWithText("En doğru cevabı verir ama yavaştır", substring = true).onFirst().performScrollTo()
        shot("46-26b-ayarlar-beyin")
        openPage("Modeller")
        rule.waitUntil(5_000) { shown("Gemma 4 26B-A4B (telefonda") }
        rule.onAllNodesWithText("Gemma 4 26B-A4B (telefonda", substring = true).onFirst().performScrollTo()
        shot("47-26b-modeller")
    }

    /** 1.33 / 1.34 (screenshots 80 and 81): the permission to tune, and the exam of the installed brains. */
    @Test
    fun selfTuningAndTheExamAreInSettings() {
        phone(gemmas + "llm-gemma4-26b-phone", chip = false, storage = true)
        openPage("Beyin")
        rule.onAllNodesWithText("kendini ayarlamasına izin ver", substring = true).onFirst().performScrollTo()
        assertTrue(shown("Henüz ölçülmedi"))
        shot("80-kendini-ayarlama")
        openPage("Rick hakkında")
        rule.onAllNodesWithText("Ölçümleri dosyaya kaydet", substring = true).onFirst().performScrollTo()
        assertTrue(shown("Performans ve doğruluk"))
        shot("81-performans")
    }

    /** Any other phone never hears of it. */
    @Test
    fun anotherPhoneIsNotOfferedTheChipsBrain() {
        phone(gemmas, chip = false)
        openPage("Beyin")
        assertTrue(!shown("35B") && !shown("26B"))
        openPage("Modeller")
        rule.waitUntil(5_000) { shown("Gemma 4 12B") }
        assertTrue(!shown("35B"))
    }
}
