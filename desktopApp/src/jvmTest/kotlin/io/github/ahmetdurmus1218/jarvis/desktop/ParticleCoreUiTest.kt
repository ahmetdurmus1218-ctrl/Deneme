package io.github.ahmetdurmus1218.jarvis.desktop

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import io.github.ahmetdurmus1218.jarvis.core.assistant.Emotion
import io.github.ahmetdurmus1218.jarvis.ui.components.ParticleFeel
import io.github.ahmetdurmus1218.jarvis.ui.components.ParticleState
import io.github.ahmetdurmus1218.jarvis.ui.components.drawParticleCore
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisColors
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The particle core (v1.16): every state and feeling is drawn (a gallery for review, CLAUDE.md §10), the
 * points stay inside the core's square, each feeling has its own colour and shape (no drawn face), and a
 * cycle through all of them is written as frames for a short clip.
 */
class ParticleCoreUiTest {
    private val out = File("build/ui-screens").apply { mkdirs() }

    private fun render(px: Int, state: ParticleState): BufferedImage {
        val bmp = ImageBitmap(px, px)
        val canvas = androidx.compose.ui.graphics.Canvas(bmp)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, canvas, Size(px.toFloat(), px.toFloat())) {
            drawRect(JarvisColors.Background)
            drawParticleCore(state)
        }
        val img = bmp.toAwtImage()
        return BufferedImage(img.width, img.height, BufferedImage.TYPE_INT_RGB).also { it.createGraphics().apply { drawImage(img, 0, 0, null); dispose() } }
    }

    private fun state(
        t: Float = 3.3f, listen: Float = 0f, speak: Float = 0f, think: Float = 0f, asleep: Float = 0f, voice: Float = 0f,
        feel: ParticleFeel = ParticleFeel(),
    ) = ParticleState(t, listen, speak, think, asleep, voice, Offset.Zero, ACCENT, feel)

    /** Mean red, green, blue of the lit pixels, and how many are lit. */
    private fun lit(img: BufferedImage): DoubleArray {
        var r = 0.0; var g = 0.0; var b = 0.0; var n = 0
        val bg = JarvisColors.Background
        val bgR = (bg.red * 255).toInt(); val bgG = (bg.green * 255).toInt(); val bgB = (bg.blue * 255).toInt()
        for (y in 0 until img.height) for (x in 0 until img.width) {
            val c = img.getRGB(x, y)
            val cr = (c shr 16) and 255; val cg = (c shr 8) and 255; val cb = c and 255
            if (cr + cg + cb > bgR + bgG + bgB + 90) { r += cr; g += cg; b += cb; n++ }
        }
        return if (n == 0) doubleArrayOf(0.0, 0.0, 0.0, 0.0) else doubleArrayOf(r / n, g / n, b / n, n.toDouble())
    }

    @Test
    fun everyStateAndFeelingIsDrawn() {
        val tiles = listOf(
            "Sakin" to state(),
            "Dinliyor" to state(listen = 1f, voice = 0.8f),
            "Düşünüyor" to state(think = 1f),
            "Konuşuyor" to state(speak = 1f, voice = 0.9f),
            "Gülümseme" to state(feel = ParticleFeel.of(Emotion.HAPPY)),
            "Gülme" to state(t = 3.42f, feel = ParticleFeel.of(Emotion.JOY)),
            "Hüzün" to state(feel = ParticleFeel.of(Emotion.SAD)),
            "Sinirli" to state(feel = ParticleFeel.of(Emotion.ANGRY)),
            "Şaşkınlık" to state(feel = ParticleFeel.of(Emotion.SURPRISED)),
            "Uyku" to state(asleep = 1f),
        )
        val px = 360
        val images = tiles.map { (name, s) -> name to render(px, s) }
        val stats = images.associate { (name, img) -> name to lit(img) }
        // Everything is drawn, and asleep is the dimmest.
        for ((name, s) in stats) assertTrue(s[3] > 800, "$name: too few lit pixels (${s[3]})")
        assertTrue(stats.getValue("Uyku")[3] < stats.getValue("Sakin")[3], "asleep is dimmer")
        // Each feeling has its own colour: anger red, sadness blue, joy warm.
        val angry = stats.getValue("Sinirli"); val sad = stats.getValue("Hüzün"); val joy = stats.getValue("Gülme")
        assertTrue(angry[0] > angry[2] + 25, "anger is red: ${angry.toList()}")
        assertTrue(sad[2] > sad[0] + 25, "sadness is blue: ${sad.toList()}")
        assertTrue(joy[0] > joy[2] + 25, "joy is warm: ${joy.toList()}")
        // Nothing is drawn outside the core's square: the borders stay background.
        for ((name, img) in images) {
            val edge = (0 until px).flatMap { listOf(img.getRGB(it, 0), img.getRGB(it, px - 1), img.getRGB(0, it), img.getRGB(px - 1, it)) }
            val bright = edge.count { c -> ((c shr 16) and 255) + ((c shr 8) and 255) + (c and 255) > 200 }
            assertTrue(bright == 0, "$name draws on its border ($bright pixels)")
        }

        val cols = 5
        val sheet = BufferedImage(cols * px, ((tiles.size + cols - 1) / cols) * (px + 40), BufferedImage.TYPE_INT_RGB)
        val g = sheet.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.color = java.awt.Color((JarvisColors.Background.red * 255).toInt(), (JarvisColors.Background.green * 255).toInt(), (JarvisColors.Background.blue * 255).toInt())
        g.fillRect(0, 0, sheet.width, sheet.height)
        g.font = Font(Font.SANS_SERIF, Font.BOLD, 22)
        images.forEachIndexed { i, (name, img) ->
            val x = (i % cols) * px
            val y = (i / cols) * (px + 40)
            g.drawImage(img, x, y, null)
            g.color = java.awt.Color(230, 234, 245)
            g.drawString(name, x + (px - g.fontMetrics.stringWidth(name)) / 2, y + px + 28)
        }
        g.dispose()
        ImageIO.write(sheet, "jpg", File(out, "40-parcacik-duygular.jpg"))
    }

    @Test
    fun aCycleThroughEveryFeelingIsWrittenAsFrames() {
        // 0 calm, 1 listening, 2 thinking, 3 speaking, 4 happy, 5 joy, 6 sad, 7 angry, 8 surprised, 9 calm; 2.2 s each.
        val dir = File(out, "particle-frames").apply { deleteRecursively(); mkdirs() }
        val fps = 25
        val seg = 2.2f
        val n = (10 * seg * fps).toInt()
        // Each state holds for most of its segment and blends into the next over ~0.8 s.
        fun w(i: Int, x: Float): Float = (1f - (kotlin.math.abs(x - i) - 0.3f) * 2.8f).coerceIn(0f, 1f)
        for (f in 0 until n) {
            val t = f / fps.toFloat()
            val x = t / seg
            val voice = io.github.ahmetdurmus1218.jarvis.ui.components.mouthWave(t)
            val s = ParticleState(
                t, w(1, x), w(3, x), w(2, x), 0f, (w(1, x) * (0.5f + 0.5f * kotlin.math.sin(t * 7f)) + w(3, x) * voice).coerceIn(0f, 1f),
                Offset.Zero, ACCENT, ParticleFeel(w(4, x), w(5, x), w(6, x), w(7, x), w(8, x)),
            )
            ImageIO.write(render(480, s), "png", File(dir, "f_%04d.png".format(f)))
        }
        assertTrue(dir.listFiles().orEmpty().size == n)
    }

    private companion object {
        val ACCENT = Color(0xFF35E6FF)
    }
}
