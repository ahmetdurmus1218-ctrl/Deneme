package io.github.ahmetdurmus1218.jarvis.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore
import io.github.ahmetdurmus1218.jarvis.core.learning.Learning
import io.github.ahmetdurmus1218.jarvis.core.learning.NightStudy
import io.github.ahmetdurmus1218.jarvis.core.llm.MockLlmEngine
import io.github.ahmetdurmus1218.jarvis.ui.AppGraph
import io.github.ahmetdurmus1218.jarvis.ui.JarvisController
import io.github.ahmetdurmus1218.jarvis.ui.screens.LearningSection
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisColors
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertTrue

/** D111 / D112 on screen: the night-study switch and button with a pinned lesson; a song request where there is no engine. */
class NightAndMusicUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val outDir = File("build/ui-screens").apply { mkdirs() }

    private class MemStore : TextStore {
        val m = mutableMapOf<String, String>()
        override fun read(name: String) = m[name]
        override fun write(name: String, text: String) { m[name] = text }
    }

    @Test
    fun theNightSwitchAndButtonShowWhatHappened() {
        val g = AppGraph(AppUiTest.UiTestBridge(), MockLlmEngine(tokenDelayMs = 0))
        val learning = Learning(MemStore())
        learning.correct("En sevdiğim renk ne?", "Mavi.", "Lacivert")
        val l2 = learning.correct("Kardeşimin adı ne?", "Bilmiyorum.", "Elif")
        learning.examined(l2.id, passed = false, at = 1)
        rule.setContent {
            io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisTheme {
              androidx.compose.material3.Surface(color = JarvisColors.Background, contentColor = JarvisColors.Text) {
                Column(
                    Modifier.testTag("section").width(420.dp).background(JarvisColors.Background).padding(12.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    LearningSection(learning, g.settings, study = { NightStudy.summary(NightStudy.Result(2, 1, 1, 3)) })
                }
              }
            }
        }
        rule.onNodeWithText("🌙 Gece kendini sına").assertExists()
        rule.onNodeWithText("📌 Kardeşimin adı ne?").assertExists()
        rule.onNodeWithText("Şimdi sına").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("1 tanesinde artık doğrudan sizin sözünüzle", substring = true).assertExists()
        val img = rule.onNodeWithTag("section").captureToImage().toAwtImage()
        val rgb = BufferedImage(img.getWidth(null), img.getHeight(null), BufferedImage.TYPE_INT_RGB)
        rgb.createGraphics().apply { drawImage(img, 0, 0, null); dispose() }
        ImageIO.write(rgb, "jpg", File(outDir, "night-study.jpg"))
    }

    @Test
    fun aSongRequestWithoutAnEngineSaysWhere() {
        val g = AppGraph(AppUiTest.UiTestBridge(), MockLlmEngine(tokenDelayMs = 0))
        g.settings.update { it.copy(wizardDone = true, handsFree = false) }
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default)
        val c = g.newController(scope)
        c.send("yaz tatili hakkında neşeli bir şarkı yap")
        val said = runBlocking {
            kotlinx.coroutines.withTimeout(10_000) {
                while (c.turns.value.lastOrNull()?.done != true) kotlinx.coroutines.delay(20)
                c.turns.value.last().scenes.joinToString(" ") { it.sahne.ses }
            }
        }
        scope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
        assertTrue(said == JarvisController.MUSIC_PC_ONLY || "bilgisayar" in said, said)
    }
}
