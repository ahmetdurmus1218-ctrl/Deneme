package io.github.ahmetdurmus1218.jarvis.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import io.github.ahmetdurmus1218.jarvis.core.llm.MockLlmEngine
import io.github.ahmetdurmus1218.jarvis.core.studio.ImageTo3D
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.PictureMaker
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.PicturePipeline
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.PictureProgress
import io.github.ahmetdurmus1218.jarvis.desktop.picture.DesktopPictures
import io.github.ahmetdurmus1218.jarvis.ui.AppGraph
import io.github.ahmetdurmus1218.jarvis.ui.JarvisApp
import io.github.ahmetdurmus1218.jarvis.ui.PictureModel
import io.github.ahmetdurmus1218.jarvis.ui.PlatformBridge
import io.github.ahmetdurmus1218.jarvis.ui.studio.PreferredPictureModel
import io.github.ahmetdurmus1218.jarvis.ui.studio.StudioModel
import kotlinx.coroutines.awaitCancellation
import org.junit.Rule
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * D82: a long picture shows its step, the time left and the picture as it forms; "Durdur" stops it; with a
 * slow best model and a quick one both ready, the Studio lets the user pick.
 */
class PictureProgressUiTest {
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

    private fun waitForText(text: String, substring: Boolean = false, timeoutMs: Long = 10_000) {
        try {
            rule.waitUntil(timeoutMs) { rule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty() }
        } catch (e: Throwable) {
            shot("fail-${text.filter { it.isLetterOrDigit() }.take(20)}")
            throw e
        }
    }

    /** A soft sunset as the "first look": what the engine's latent preview looks like, blurry and dim. */
    private fun firstLook(): ByteArray {
        val w = 64
        val argb = IntArray(w * w) { i ->
            val x = i % w; val y = i / w
            val r = 120 + y; val g = 60 + y / 2; val b = 140 - y
            val sun = if ((x - 32) * (x - 32) + (y - 40) * (y - 40) < 90) 0xF0D080 else (r shl 16) or (g shl 8) or b
            (0xFF shl 24) or sun
        }
        return DesktopPictures.jpeg(ImageTo3D.Pixels(w, w, argb))
    }

    private class Model(override val slow: Boolean, override val maker: PictureMaker) : PictureModel {
        override val group = if (slow) "picture-zimage" else "picture-sd-gguf"
        override fun ready() = true
    }

    @Test
    fun aLongPictureShowsItsStepsAndCanBeStoppedOrDrawnQuickly() {
        var quickDrew = 0
        val best = Model(slow = true) { _, _, onProgress ->
            onProgress(PictureProgress(PicturePipeline.Stage.LOADING, 4, 10))
            onProgress(PictureProgress(PicturePipeline.Stage.DRAWING, 3, 8, secondsLeft = 100, preview = firstLook()))
            awaitCancellation()
        }
        val quick = Model(slow = false) { _, _, _ ->
            quickDrew++
            DesktopPictures.jpeg(ImageTo3D.Pixels(4, 4, IntArray(16) { 0xFF3366AA.toInt() }))
        }
        val pictures = PreferredPictureModel(listOf(best, quick))
        val bridge = object : PlatformBridge by AppUiTest.UiTestBridge() {
            override val pictures: PictureModel = pictures
            // As the PC app decodes pictures (the shared test bridge shows none).
            override fun decodeBitmap(bytes: ByteArray): androidx.compose.ui.graphics.ImageBitmap? =
                runCatching { org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()
        }
        val graph = AppGraph(bridge, MockLlmEngine(tokenDelayMs = 0))
        graph.settings.update { it.copy(wizardDone = true, handsFree = false) }
        rule.setContent { Box(Modifier.size(420.dp, 800.dp).testTag("app")) { JarvisApp(graph) { "" } } }
        waitForText("Hazır · internetsiz")
        rule.onNodeWithText("Stüdyo").performClick()
        waitForText("✨ En iyi (birkaç dk)")
        shot("29-studyo-resim-secimi")

        // The best model: steps, time left, the picture as it forms, and "Durdur".
        rule.onNode(hasSetTextAction() and hasContentDescription("Stüdyo isteği")).performTextInput("gün batımında deniz")
        rule.onNodeWithText("Çiz").performClick()
        waitForText("Resmi çiziyorum · adım 3/8 · ~2 dk kaldı")
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Durdur").fetchSemanticsNodes().isNotEmpty() }
        shot("29b-studyo-resim-cizilirken")
        rule.onNodeWithText("Durdur").performClick()
        waitForText(StudioModel.STOPPED, substring = true)
        rule.waitUntil(5_000) { !graph.studio.busy.value }
        shot("29c-studyo-durduruldu")

        // The quick one, picked by the user.
        rule.onNodeWithText("⚡ Hızlı (~30 sn)").performClick()
        assertTrue(pictures.quick)
        rule.onNode(hasSetTextAction() and hasContentDescription("Stüdyo isteği")).performTextInput("gün batımında deniz")
        rule.onNodeWithText("Çiz").performClick()
        rule.waitUntil(10_000) { graph.studio.scene.value?.image != null }
        assertEquals(1, quickDrew)
        shot("29d-studyo-hizli-resim")
    }
}
