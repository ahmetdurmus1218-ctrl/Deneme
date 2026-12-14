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
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import io.github.ahmetdurmus1218.jarvis.core.link.SoundModem
import io.github.ahmetdurmus1218.jarvis.core.llm.MockLlmEngine
import io.github.ahmetdurmus1218.jarvis.ui.AppGraph
import io.github.ahmetdurmus1218.jarvis.ui.JarvisApp
import io.github.ahmetdurmus1218.jarvis.ui.MicStream
import org.junit.Rule
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test

/**
 * The link screen (D93): beeps reach the microphone but nothing can be decoded (too far, an echoing
 * room). The screen says so and what to do, instead of staying silent.
 */
class LinkUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val outDir = File("build/ui-screens").apply { mkdirs() }

    private fun shot(name: String) {
        rule.waitForIdle()
        val img = rule.onNodeWithTag("app").captureToImage().toAwtImage()
        val rgb = BufferedImage(img.width, img.height, BufferedImage.TYPE_INT_RGB)
        rgb.createGraphics().apply { drawImage(img, 0, 0, null); dispose() }
        ImageIO.write(rgb, "jpg", File(outDir, "$name.jpg"))
        val texts = mutableListOf<String>()
        fun collect(n: SemanticsNode) {
            n.config.getOrNull(SemanticsProperties.Text)?.forEach { texts += it.text }
            n.children.forEach(::collect)
        }
        collect(rule.onNodeWithTag("app").fetchSemanticsNode())
        File(outDir, "$name.txt").writeText(texts.joinToString(" | "))
    }

    /** Modem tones without a preamble: heard as beeps, never as a message. Played faster than real time. */
    private class GarbledBeeps : MicStream {
        @Volatile private var running = false
        override suspend fun start(onSamples: (FloatArray, Int) -> Unit): Boolean {
            running = true
            Thread {
                val rnd = Random(1)
                val rate = 16_000
                val perSym = rate * SoundModem.SYMBOL_MS / 1000
                var t = 0L
                var sent = 0
                while (running && sent < rate * 14) {
                    val set = rnd.nextInt(SoundModem.SETS)
                    val fa = SoundModem.toneHz(set, 0, rnd.nextInt(16))
                    val fb = SoundModem.toneHz(set, 1, rnd.nextInt(16))
                    val buf = FloatArray(perSym) { i -> val x = (t + i).toDouble() / rate; (0.2 * (sin(2 * PI * fa * x) + sin(2 * PI * fb * x))).toFloat() }
                    t += perSym; sent += perSym
                    onSamples(buf, buf.size)
                    Thread.sleep(2)
                }
            }.apply { isDaemon = true }.start()
            return true
        }
        override fun stop() { running = false }
    }

    @Test
    fun beepsThatCannotBeDecodedAreExplained() {
        val bridge = AppUiTest.UiTestBridge().apply {
            mic2 = GarbledBeeps()
            speaker = object : io.github.ahmetdurmus1218.jarvis.ui.LinkSpeaker {
                override val rate = 48_000
                override suspend fun play(pcm: ShortArray) {}
            }
        }
        val graph = AppGraph(bridge, MockLlmEngine(tokenDelayMs = 0))
        graph.settings.update { it.copy(wizardDone = true, handsFree = false) }
        rule.setContent { Box(Modifier.size(420.dp, 800.dp).testTag("app")) { JarvisApp(graph) { "" } } }
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Hazır · internetsiz").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("Araçlar").performClick()
        rule.onNodeWithText("Bağlantı").performScrollTo().performClick()
        try {
            rule.waitUntil(20_000) { rule.onAllNodesWithText("Bip sesini duyuyorum", substring = true).fetchSemanticsNodes().isNotEmpty() }
        } catch (e: Throwable) {
            shot("fail-33")
            throw e
        }
        shot("33-baglanti-bip-cozulemiyor")
    }
}
