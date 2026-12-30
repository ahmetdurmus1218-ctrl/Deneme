package io.github.ahmetdurmus1218.jarvis.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import io.github.ahmetdurmus1218.jarvis.core.llm.MockLlmEngine
import io.github.ahmetdurmus1218.jarvis.ui.AppGraph
import io.github.ahmetdurmus1218.jarvis.ui.JarvisApp
import io.github.ahmetdurmus1218.jarvis.ui.SpeechInput
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisUi
import org.junit.Rule
import org.junit.Test

/** Everything new in the whole app, by typing and by speaking (D166): the screen asked for really comes up. */
class OwnScreensUiTest {
    @get:Rule
    val rule = createComposeRule()

    /** Hears what the test puts in [next]. */
    private class Ear : SpeechInput {
        var next: String? = null
        override val engineName = "test"
        override fun isAvailable() = true
        override fun start(listener: SpeechInput.Listener) { next?.let { next = null; listener.onFinal(it) } ?: listener.onError("Bir şey duyamadım.") }
        override fun stop() {}
        override fun cancel() {}
    }

    private val ear = Ear()
    private fun seen(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String) = rule.waitUntil("\"$text\" is on the screen", 10_000) { seen(text) }
    private fun type(text: String) { rule.chatBox().performTextInput(text); rule.onNodeWithText("Gönder").performClick() }
    /** Through the microphone on the screen: beside the text box, or the orb itself when it is large. */
    private fun speak(text: String) {
        ear.next = text
        rule.waitForIdle()
        val mic = listOf("Mikrofon", "Konuşmak için dokunun").map { rule.onAllNodesWithContentDescription(it) }.first { it.fetchSemanticsNodes().isNotEmpty() }
        mic[0].performClick()
    }
    private fun back() { rule.runOnIdle { JarvisUi.backHandler!!.invoke() }; rule.waitForIdle() }

    private val screens = listOf(
        "araçları aç" to "Yazı çevir",
        "haritayı aç" to "OpenStreetMap",
        "faturalarımı göster" to "🧾 FATURALARIM",
        "sudoku aç" to "KAPAT",
        "kitaplığı aç" to "📚 KİTAPLIK",
        "yapılacakları aç" to "✅ YAPILACAKLAR",
    )

    private fun start(): AppGraph {
        val g = AppGraph(AppUiTest.UiTestBridge(ear), MockLlmEngine(tokenDelayMs = 0))
        g.settings.update { it.copy(wizardDone = true, handsFree = false) }
        rule.setContent { Box(Modifier.size(420.dp, 900.dp).testTag("app")) { JarvisApp(g) { "14 Ara 2026 10:20" } } }
        waitFor("Hazır · internetsiz")
        return g
    }

    @Test
    fun typed() {
        start()
        for ((said, title) in screens) {
            type(said)
            waitFor(title)
            back()
        }
    }

    @Test
    fun spoken() {
        start()
        for ((said, title) in screens) {
            speak(said)
            waitFor(title)
            back()
        }
    }

    @Test
    fun aDeletedNoteComesBackInWords() {
        val g = start()
        g.todos.add("Ekmek al")
        type("yapılacakları aç")
        waitFor("✅ YAPILACAKLAR")
        rule.onAllNodesWithText("sil").onFirst().performClick()
        rule.waitUntil("deleted", 5_000) { g.todos.open().isEmpty() }
        back()
        type("geri al")
        rule.waitUntil("it is back", 5_000) { g.todos.open().size == 1 }
        waitFor("Geri aldım: Ekmek al.")
    }
}
