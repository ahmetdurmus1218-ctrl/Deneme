package io.github.ahmetdurmus1218.jarvis.ui.fx

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** One tool on the wheel: its name, and the picture of its object (assets/fx/tool-[art]). */
class WheelTool(val title: String, val art: String, val onClick: () -> Unit)

/** The object of a tool by its title in the ＋ sheet; a tool without one is only in the list. */
fun toolArt(title: String): String? = when (title) {
    "Kamera" -> "kamera"; "Video ve ses" -> "video"; "Dosya ver" -> "dosya"; "Atölye" -> "atolye"; "Kitaplık" -> "kitaplik"; "El kontrolü" -> "el"
    "Uyku modu" -> "uyku"; "Belge ekle" -> "belge"; "Harita" -> "harita"; "Yazı çevir" -> "ceviri"; "Bulmacalar" -> "bulmaca"; "Faturalarım" -> "fatura"
    else -> null
}

/**
 * The tools as thick glass cards on a wheel, each with its own object (D160). Pushed left and right with a finger it
 * runs on and stops at a card; the card in front opens with a tap, one at the side comes to the front. The same tools
 * stay below as the tiles they were, which is also what a screen reader reads.
 */
@Composable
fun ToolWheel(tools: List<WheelTool>, start: Int = 0, modifier: Modifier = Modifier) {
    if (tools.size < 3) return
    val n = tools.size
    val load = LocalFxArt.current
    val art = remember { mutableStateMapOf<String, ImageBitmap>() }
    LaunchedEffect(tools.map { it.art }) { withContext(Dispatchers.Default) { for (t in tools) if (t.art !in art) runCatching { load("fx/tool-${t.art}.webp") }.getOrNull()?.let { art[t.art] = it } } }
    // In cards: 0 the first one is in front, 1 the second …
    val at = remember { Animatable(start - 2.6f) }
    LaunchedEffect(Unit) { at.animateTo(start.toFloat(), tween(1_300, easing = FastOutSlowInEasing)) }
    val scope = rememberCoroutineScope()
    val m = rememberTextMeasurer(24)
    val list by rememberUpdatedState(tools)
    val clock by rememberSeconds(true)
    // One card for about a thumb's width, on every screen.
    val step = 92f * LocalDensity.current.density
    val drag = rememberDraggableState { d -> scope.launch { at.snapTo(at.value - d / step) } }
    Canvas(
        modifier.fillMaxWidth().height(236.dp).clipToBounds()
            .clearAndSetSemantics { contentDescription = "Araç çarkı, sağa sola çevirin. Aynı araçlar aşağıda." }
            .draggable(drag, Orientation.Horizontal, onDragStopped = { v ->
                // Worked out after the last push has moved the wheel: a quick one comes with its end in the same frame.
                scope.launch {
                    val goal = (at.value - v / step * 0.32f).roundToInt().toFloat()
                    at.animateTo(goal.coerceIn(at.value - n, at.value + n), spring(dampingRatio = 0.82f, stiffness = 90f))
                }
            })
            .pointerInput(Unit) {
                detectTapGestures { p ->
                    // Which card is under the finger: the front ones first.
                    val hit = spots(list.size, at.value, size.width.toFloat(), size.height.toFloat(), density).sortedByDescending { it.depth }
                        .firstOrNull { abs(p.x - it.x) < it.w / 2 && abs(p.y - it.y) < it.h / 2 } ?: return@detectTapGestures
                    if (hit.depth > 0.985f) list[hit.i].onClick() else scope.launch { at.animateTo(at.value + hit.steps, spring(dampingRatio = 0.8f, stiffness = 110f)) }
                }
            },
    ) {
        val all = spots(n, at.value, size.width, size.height, density)
        // The wet floor under the wheel.
        val floor = size.height * 0.86f
        drawOval(radial(0f to JarvisColors.Cyan.copy(alpha = 0.30f), 1f to Color.Transparent, center = Offset(size.width / 2, floor), radius = size.width * 0.42f), Offset(size.width * 0.08f, floor - size.height * 0.10f), androidx.compose.ui.geometry.Size(size.width * 0.84f, size.height * 0.20f))
        for (s in all.sortedBy { it.depth }) glassCard(m, tools[s.i], art[tools[s.i].art], s, clock, floor)
    }
}

/** Where a card is: [depth] 1 in front, −1 behind; [steps] how many cards it is from the front. */
private class Spot(val i: Int, val x: Float, val y: Float, val w: Float, val h: Float, val angle: Float, val depth: Float, val steps: Float)

private fun spots(n: Int, at: Float, width: Float, height: Float, density: Float): List<Spot> = List(n) { i ->
    var d = (i - at) % n
    if (d > n / 2f) d -= n else if (d < -n / 2f) d += n
    val a = d / n * TAU; val z = cos(a)
    val near = 2.9f / (2.9f - z) / (2.9f / 1.9f) // 1 in front
    val h = 168 * density * near
    Spot(i, width / 2 + sin(a) * (width * 0.40f).coerceAtMost(250 * density) * (0.72f + 0.42f * near), height * 0.43f - (1 - near) * 34 * density, h * 0.72f, h, a, z, d)
}

private fun DrawScope.glassCard(m: TextMeasurer, tool: WheelTool, sheet: ImageBitmap?, s: Spot, t: Float, floor: Float) {
    val front = ((s.depth - 0.80f) / 0.2f).coerceIn(0f, 1f).pow(2)
    val seen = (0.16f + 0.84f * ((s.depth + 1) / 2).pow(1.7f))
    val y = s.y + sin(t * 1.5f + s.i * 1.7f) * 3f * density
    // The card turns with the wheel: its two sides are at different distances, so it is a trapeze.
    val half = s.w / 2 * abs(cos(s.angle)).coerceAtLeast(0.16f); val skew = sin(s.angle) * 0.13f
    val hl = s.h / 2 * (1 - skew); val hr = s.h / 2 * (1 + skew)
    fun pane(grow: Float): Path = Path().apply {
        val x0 = s.x - half - grow; val x1 = s.x + half + grow; val a = hl + grow; val b = hr + grow; val k = 16 * density * (s.h / (168 * density)); val kx = k * (half / (s.w / 2))
        moveTo(x0 + kx, y - a); lineTo(x1 - kx, y - b); quadraticTo(x1, y - b, x1, y - b + k); lineTo(x1, y + b - k); quadraticTo(x1, y + b, x1 - kx, y + b)
        lineTo(x0 + kx, y + a); quadraticTo(x0, y + a, x0, y + a - k); lineTo(x0, y - a + k); quadraticTo(x0, y - a, x0 + kx, y - a); close()
    }
    val p = pane(0f)
    if (front > 0.05f) drawPath(pane(5 * density), JarvisColors.Cyan.copy(alpha = 0.16f * front))
    // Thick glass: dark body, light from above, a reflex running across, a bright edge.
    drawPath(p, JarvisColors.SurfaceHigh.copy(alpha = 0.90f * seen + 0.08f))
    drawPath(p, Brush.linearGradient(0f to Color.White.copy(alpha = 0.26f * seen), 0.38f to Color.White.copy(alpha = 0.05f * seen), 0.7f to JarvisColors.Cyan.copy(alpha = 0.10f * seen), 1f to JarvisColors.Violet.copy(alpha = 0.22f * seen), start = Offset(s.x - half, y - hl), end = Offset(s.x + half, y + hr)))
    val gleam = ((t * 0.16f + s.i * 0.21f + s.angle * 0.4f) % 1f + 1f) % 1f
    drawPath(p, Brush.linearGradient((gleam - 0.10f).coerceIn(0f, 1f) to Color.Transparent, gleam to Color.White.copy(alpha = 0.16f * seen), (gleam + 0.06f).coerceIn(0f, 1f) to Color.Transparent, start = Offset(s.x - half * 2, y - hl), end = Offset(s.x + half * 2, y + hr)))
    drawPath(p, Brush.linearGradient(listOf(Color.White.copy(alpha = 0.75f * seen), JarvisColors.Cyan.copy(alpha = (0.35f + 0.6f * front) * seen), JarvisColors.Violet.copy(alpha = 0.6f * seen)), Offset(s.x, y - hl), Offset(s.x, y + hl)), style = Stroke((1f + 0.7f * front) * density))
    if (sheet != null) {
        // The object looks at the middle of the wheel and sways; twelve pictures from left to right.
        val look = ((-s.angle / 1.5f + 0.30f * sin(t * 1.1f + s.i)) * 0.5f + 0.5f).coerceIn(0f, 1f) * 11f
        val i = look.toInt().coerceAtMost(10); val k = look - i
        val c = Offset(s.x, y - s.h * 0.10f - front * 5 * density); val px = s.h * (0.70f + 0.08f * front)
        withTransform({ scale((half / (s.w / 2)).coerceAtLeast(0.45f), 1f, c) }) {
            if (s.depth > 0.4f) { drawOval(Color.Black.copy(alpha = 0.28f * seen), Offset(c.x - px * 0.27f, y + s.h * 0.19f), androidx.compose.ui.geometry.Size(px * 0.54f, px * 0.09f)) }
            frame(sheet, 4, 3, if (k < 0.5f) i else i + 1, c, px, seen)
            // Its faint image on the floor.
            if (s.depth > 0.2f) frame(sheet, 4, 3, if (k < 0.5f) i else i + 1, Offset(c.x, floor + px * 0.42f), px, 0.10f * seen, flip = true)
        }
    }
    if (s.depth > -0.2f) {
        val l = m.measure(tool.title, TextStyle(color = JarvisColors.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold), maxLines = 1)
        val k = (s.h / (168 * density)) * (half * 1.75f / l.size.width).coerceAtMost(1f)
        withTransform({ translate(s.x, y + s.h * 0.36f); scale(k, k, Offset.Zero) }) { drawText(l, topLeft = Offset(-l.size.width / 2f, -l.size.height / 2f), alpha = seen) }
    }
}
