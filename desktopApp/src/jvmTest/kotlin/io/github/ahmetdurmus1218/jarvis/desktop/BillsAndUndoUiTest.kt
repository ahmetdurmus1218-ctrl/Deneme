package io.github.ahmetdurmus1218.jarvis.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import io.github.ahmetdurmus1218.jarvis.core.bills.BillDraft
import io.github.ahmetdurmus1218.jarvis.core.bills.Days
import io.github.ahmetdurmus1218.jarvis.core.llm.MockLlmEngine
import io.github.ahmetdurmus1218.jarvis.core.time.NowProvider
import io.github.ahmetdurmus1218.jarvis.ui.AppGraph
import io.github.ahmetdurmus1218.jarvis.ui.JarvisApp
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Bills by a sentence (D165), taking back what was deleted (D156) and copying an answer (D157), in the whole app. */
class BillsAndUndoUiTest {
    @get:Rule
    val rule = createComposeRule()

    private fun seen(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String) = rule.waitUntil(10_000) { seen(text) }
    private fun tap(text: String) { val n = rule.onAllNodesWithText(text).onLast(); runCatching { n.performScrollTo() }; n.performClick(); rule.waitForIdle() }
    private fun ask(text: String) { rule.chatBox().performTextInput(text); rule.onNodeWithText("Gönder").performClick() }

    private fun start(before: (AppGraph) -> Unit = {}): AppGraph {
        val g = AppGraph(AppUiTest.UiTestBridge(), MockLlmEngine(tokenDelayMs = 0))
        g.settings.update { it.copy(wizardDone = true, handsFree = false) }
        before(g)
        rule.setContent { Box(Modifier.size(420.dp, 900.dp).testTag("app")) { JarvisApp(g) { "14 Ara 2026 10:20" } } }
        waitFor("Hazır · internetsiz")
        return g
    }

    @Test
    fun aBillIsWrittenDownBySayingItAndPaidWithATap() {
        val g = start()
        ask("Elektrik faturası 640,50 lira")
        waitFor("640,50")
        assertTrue(g.bills.open().isEmpty(), "nothing is written down before the user says so")
        tap("Kaydet")
        rule.waitUntil(5_000) { g.bills.open().size == 1 }
        assertEquals(64_050, g.bills.open().single().kurus)

        ask("faturalarımı göster")
        waitFor("🧾 FATURALARIM")
        // The next bill to be paid already stands out of the wallet.
        waitFor("✓ Ödedim")
        tap("✓ Ödedim")
        rule.waitUntil(10_000) { g.bills.open().isEmpty() }
        waitFor("Geri al")
        tap("Geri al")
        rule.waitUntil(5_000) { g.bills.open().size == 1 }
    }

    @Test
    fun rickRemindsWhenItIsOpened() {
        start { it.bills.add(BillDraft("Su", 21_000, Days.of(NowProvider.System.now()) + 1)) }
        waitFor("🧾 Su: 210")
        assertTrue(!seen("🏠 🧾"))
    }

    @Test
    fun aDeletedNoteComesBack() {
        val g = start { it.todos.add("Ekmek al") }
        rule.onAllNodes(hasContentDescription("Araçlar")).onFirst().performClick()
        waitFor("Yapılacaklar")
        tap("Yapılacaklar")
        waitFor("Ekmek al")
        tap("sil")
        assertTrue(g.todos.open().isEmpty())
        waitFor("Silindi: Ekmek al")
        tap("Geri al")
        rule.waitUntil(5_000) { g.todos.open().size == 1 }
    }

    @Test
    fun anAnswerIsCopied() {
        start()
        ask("12 çarpı 7 sonucunu söyler misin")
        waitFor("Sonuç 84 efendim.")
        waitFor("Kopyala")
        runCatching { rule.onAllNodesWithText("Kopyala").onLast().performScrollTo() }
        rule.waitForIdle()
        // The word stands for two seconds of the test's own clock, which runs ahead while a test waits: it is stopped here.
        rule.mainClock.autoAdvance = false
        rule.onAllNodesWithText("Kopyala").onLast().performClick()
        rule.mainClock.advanceTimeBy(500)
        assertTrue(seen("Kopyalandı"))
        rule.mainClock.autoAdvance = true
    }
}
