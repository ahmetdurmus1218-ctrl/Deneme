package io.github.ahmetdurmus1218.jarvis.ui.studio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import io.github.ahmetdurmus1218.jarvis.core.studio.StudioScene
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** "#RRGGBB" → Color; [fallback] when it cannot be read. */
fun hexColor(hex: String?, fallback: Color): Color {
    val h = hex?.removePrefix("#") ?: return fallback
    if (h.length != 6) return fallback
    return h.toLongOrNull(16)?.let { Color(0xFF000000 or it) } ?: fallback
}

/**
 * A plain Compose drawing of a [StudioScene] for when no WebView is available (no WebView2 on the PC,
 * tests): 3D scenes as shaded discs in perspective that can be turned by dragging, diagrams as boxes
 * and arrows, charts as bars. The full renderer is the Three.js page.
 */
@Composable
fun StudioSketch(scene: StudioScene?, accent: Color, text: Color, dim: Color, bg: Color, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    // Seconds, wrapping every hour; an infinite transition (tests and "Hareketi azalt" can hold it).
    val moving = scene != null && scene.mode == StudioScene.MODE_3D && scene.animate && !io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisUi.reduceMotion
    val clock = if (moving) rememberInfiniteTransition().animateFloat(0f, 3600f, infiniteRepeatable(tween(3_600_000, easing = LinearEasing))).value else 0f
    val time = clock
    // A photo stood up in 3D (D65) is first seen almost from the front, like the photo itself.
    val photo = scene?.objects?.any { it.isUprightRelief() } == true
    var yaw by remember(scene) { mutableFloatStateOf(if (photo) 0.3f else 0.6f) }
    var pitch by remember(scene) { mutableFloatStateOf(if (photo) 0.12f else 0.45f) }
    Canvas(
        modifier.pointerInput(scene) {
            detectDragGestures { _, d -> yaw += d.x / 180f; pitch = (pitch + d.y / 180f).coerceIn(-1.4f, 1.4f) }
        },
    ) {
        drawRect(hexColor(scene?.bg, bg))
        scene ?: return@Canvas
        when (scene.mode) {
            StudioScene.MODE_CHART -> chart(scene, accent, text, dim, measurer)
            StudioScene.MODE_DIAGRAM -> diagram(scene, accent, text, dim, measurer)
            else -> threeD(scene, yaw + (scene.spin * time / 60.0 * 2 * PI).toFloat(), pitch, time, text, measurer)
        }
    }
}

private fun StudioScene.Obj.isUprightRelief() = shape == "relief" && (rot?.firstOrNull() ?: 0.0) in 45.0..135.0

private fun DrawScope.label(m: TextMeasurer, s: String, at: Offset, color: Color, size: Float = 12f, maxW: Int = 220) {
    val r = m.measure(s, TextStyle(color = color, fontSize = size.sp, textAlign = TextAlign.Center), constraints = Constraints(maxWidth = maxW.coerceAtLeast(1)))
    drawText(r, topLeft = Offset(at.x - r.size.width / 2f, at.y - r.size.height / 2f))
}

private fun DrawScope.threeD(sc: StudioScene, yaw: Float, pitch: Float, t: Float, text: Color, m: TextMeasurer) {
    data class P(val x: Double, val y: Double, val z: Double)
    fun place(o: StudioScene.Obj): P {
        var x = o.pos.getOrElse(0) { 0.0 }; val y = o.pos.getOrElse(1) { 0.0 }; var z = o.pos.getOrElse(2) { 0.0 }
        if (sc.animate && o.orbit != 0.0) {
            val c = o.orbitAround ?: listOf(0.0, 0.0, 0.0)
            val a = o.orbit * t * PI / 180
            val dx = x - c[0]; val dz = z - c.getOrElse(2) { 0.0 }
            x = c[0] + dx * cos(a) - dz * sin(a); z = c.getOrElse(2) { 0.0 } + dx * sin(a) + dz * cos(a)
        }
        return P(x, y, z)
    }
    val items = sc.objects.filter { it.shape != "stars" && it.shape != "text" && it.opacity > 0.05 }
    if (items.isEmpty()) return
    // A photo's subject (D65) is looked at where the scene says, not at the middle of the whole photo.
    val look = sc.target?.takeIf { items.any { it.isUprightRelief() } }
    val pts = items.map { place(it) }.map { p -> if (look == null) p else P(p.x - look[0], p.y - look[1], p.z - look.getOrElse(2) { 0.0 }) }
    // Where every shown cell of a relief is, relative to [base] (also used to size the view).
    fun cells(o: StudioScene.Obj, base: P): List<Pair<Int, P>> {
        val cols = o.cols.coerceAtLeast(2); val hs = o.heights.orEmpty(); val rows = hs.length / cols
        if (rows < 2) return emptyList()
        val levels = io.github.ahmetdurmus1218.jarvis.core.studio.ImageTo3D.LEVELS
        val w = o.size.first(); val top = o.size.getOrElse(1) { 1.5 }; val d = w * (rows - 1) / (cols - 1)
        val upright = o.isUprightRelief()
        return (0 until rows * cols).filter { !o.cut || levels.indexOf(hs[it]) > 0 }.map { idx ->
            val row = idx / cols; val cx = idx % cols
            val h = levels.indexOf(hs[idx]).coerceAtLeast(0) / 61.0 * top
            val along = -d / 2 + d * row / (rows - 1)
            val x = base.x - w / 2 + w * cx / (cols - 1)
            idx to (if (upright) P(x, base.y - along, base.z + h) else P(x, base.y + h, base.z + along))
        }
    }
    // How far a shape reaches from its position (a traced outline, a relief's width).
    fun reach(o: StudioScene.Obj): Double = when (o.shape) {
        "extrude" -> o.points.orEmpty().chunked(2).maxOfOrNull { (x, y) -> sqrt(x * x + y * y) } ?: 1.0
        "relief" -> o.size.first() * 0.7
        else -> o.size.first()
    }
    val radius = items.indices.maxOf { i ->
        if (items[i].shape == "relief" && look != null) cells(items[i], pts[i]).maxOfOrNull { (_, q) -> sqrt(q.x * q.x + q.y * q.y + q.z * q.z) } ?: 1.0
        else sqrt(pts[i].x * pts[i].x + pts[i].y * pts[i].y + pts[i].z * pts[i].z) + reach(items[i])
    }.coerceAtLeast(1.0)
    val cy = cos(yaw.toDouble()); val sy = sin(yaw.toDouble()); val cp = cos(pitch.toDouble()); val sp = sin(pitch.toDouble())
    val camD = radius * 3.2
    val scale = min(size.width, size.height) * 0.42f
    fun project(p: P): Triple<Offset, Double, Double> {
        val x1 = p.x * cy - p.z * sy; val z1 = p.x * sy + p.z * cy
        val y2 = p.y * cp - z1 * sp; val z2 = p.y * sp + z1 * cp
        val k = camD / (camD + z2) / radius
        return Triple(Offset(size.width / 2 + (x1 * k * scale).toFloat(), size.height / 2 - (y2 * k * scale).toFloat()), z2, k)
    }
    // the night sky, if any
    if (sc.objects.any { it.shape == "stars" }) {
        repeat(90) { i ->
            val h = (i * 2654435761L % 1000) / 1000f; val v = (i * 40503L % 997) / 997f
            drawCircle(Color.White.copy(alpha = 0.25f + 0.5f * v), 1.2f, Offset(h * size.width, v * size.height))
        }
    }
    // Far to near; a backdrop (the paper under a traced drawing) always first.
    val order = items.indices.sortedWith(compareBy<Int> { if (items[it].group == "Kâğıt") 0 else 1 }.thenByDescending { project(pts[it]).second })
    for (i in order) {
        val o = items[i]; val (c, _, k) = project(pts[i])
        val col = hexColor(o.color, text).copy(alpha = o.opacity.toFloat().coerceIn(0.1f, 1f))
        val r = max(2f, (o.size.first() * k * scale).toFloat())
        when (o.shape) {
            "extrude" -> {
                // The back face a little darker, then the front: enough to read the shape and its depth.
                val half = o.size.first() / 2
                fun outline(flat: List<Double>, dz: Double) = androidx.compose.ui.graphics.Path().apply {
                    flat.chunked(2).forEachIndexed { j, (x, y) ->
                        val q = project(P(pts[i].x + x, pts[i].y + y, pts[i].z + dz)).first
                        if (j == 0) moveTo(q.x, q.y) else lineTo(q.x, q.y)
                    }
                    close()
                }
                fun face(dz: Double) = androidx.compose.ui.graphics.Path().apply {
                    fillType = androidx.compose.ui.graphics.PathFillType.EvenOdd
                    addPath(outline(o.points.orEmpty(), dz))
                    o.holes.orEmpty().forEach { addPath(outline(it, dz)) }
                }
                drawPath(face(-half), col.copy(red = col.red * 0.5f, green = col.green * 0.5f, blue = col.blue * 0.5f))
                drawPath(face(half), col)
                drawPath(face(half), col.copy(alpha = 0.9f).let { Color(it.red * 0.6f, it.green * 0.6f, it.blue * 0.6f) }, style = Stroke(1.2f))
            }
            "relief" -> {
                val levels = io.github.ahmetdurmus1218.jarvis.core.studio.ImageTo3D.LEVELS
                val hs = o.heights.orEmpty()
                // Cells slightly larger than their spacing, so the surface reads as one piece, not dots.
                val cell = max(1.5f, (o.size.first() / o.cols.coerceAtLeast(2) * k * scale).toFloat() * 1.15f)
                // Stood up facing the viewer (a photo with its depth, D65): the low cells first, the near ones over them.
                val shown = cells(o, pts[i]).let { c -> if (o.isUprightRelief()) c.sortedBy { levels.indexOf(hs[it.first]) } else c }
                for ((idx, at) in shown) {
                    val q = project(at).first
                    val tint = o.tints?.substring(idx * 6, idx * 6 + 6)?.let { hexColor("#$it", col) } ?: col
                    drawRect(tint, Offset(q.x - cell / 2, q.y - cell / 2), Size(cell, cell))
                }
            }
            "ring", "torus", "circle" -> drawOval(col, Offset(c.x - r, c.y - r * 0.35f), Size(2 * r, 0.7f * r), style = Stroke(max(1.5f, r * 0.12f)))
            "plane" -> {}
            "box" -> if (o.size.size >= 3) {
                // Its front face in perspective (the size of a box is its edges).
                val (a, b2, c2) = Triple(o.size[0] / 2, o.size[1] / 2, o.size[2] / 2)
                val face = androidx.compose.ui.graphics.Path().apply {
                    listOf(-a to -b2, a to -b2, a to b2, -a to b2).forEachIndexed { j, (x, y) ->
                        val q = project(P(pts[i].x + x, pts[i].y + y, pts[i].z + c2)).first
                        if (j == 0) moveTo(q.x, q.y) else lineTo(q.x, q.y)
                    }
                    close()
                }
                drawPath(face, col)
            } else {
                val h = max(2f, (o.size.first() * k * scale).toFloat())
                drawRoundRect(Brush.verticalGradient(listOf(col, col.copy(alpha = col.alpha * 0.6f)), c.y - h / 2, c.y + h / 2), Offset(c.x - r, c.y - h / 2), Size(2 * r, h), CornerRadius(r * 0.15f))
            }
            "pyramid", "cylinder", "cone", "capsule" -> {
                val h = max(2f, ((o.size.getOrElse(1) { o.size.first() }) * k * scale).toFloat())
                drawRoundRect(Brush.verticalGradient(listOf(col, col.copy(alpha = col.alpha * 0.6f)), c.y - h / 2, c.y + h / 2), Offset(c.x - r, c.y - h / 2), Size(2 * r, h), CornerRadius(r * 0.15f))
            }
            "line", "tube" -> o.to?.let { to -> drawLine(col, c, project(P(to[0], to.getOrElse(1) { 0.0 }, to.getOrElse(2) { 0.0 })).first, max(1.5f, r * 0.5f)) }
            else -> {
                if (o.glow > 0.2) drawCircle(io.github.ahmetdurmus1218.jarvis.ui.components.safeRadialGradient(listOf(col.copy(alpha = 0.45f), Color.Transparent), c, r * 2.2f), r * 2.2f, c)
                drawCircle(io.github.ahmetdurmus1218.jarvis.ui.components.safeRadialGradient(listOf(col, col.copy(red = col.red * 0.35f, green = col.green * 0.35f, blue = col.blue * 0.35f)), Offset(c.x - r * 0.35f, c.y - r * 0.35f), r * 1.4f), r, c)
            }
        }
        if (sc.labels && o.label != null) label(m, o.label!!, Offset(c.x, c.y - r - 12f), text, 11f)
    }
}

private fun DrawScope.diagram(sc: StudioScene, accent: Color, text: Color, dim: Color, m: TextMeasurer) {
    if (sc.nodes.isEmpty()) return
    val pad = 0.08f
    fun at(n: StudioScene.Node) = Offset(size.width * (pad + (1 - 2 * pad) * (n.x / 100.0).toFloat()), size.height * (pad + (1 - 2 * pad) * (n.y / 100.0).toFloat()))
    val byId = sc.nodes.associateBy { it.id }
    // Boxes never overlap: a box is narrower than the gap to its neighbour on the same row, and
    // lower than the gap to the one above or below it (a narrow window used to stack them).
    val pts = sc.nodes.map(::at)
    var w = (size.width / max(3, sc.nodes.size / 2 + 1)).coerceIn(90f, 220f); var h = 46f
    for (i in pts.indices) for (j in i + 1 until pts.size) {
        val dx = kotlin.math.abs(pts[i].x - pts[j].x); val dy = kotlin.math.abs(pts[i].y - pts[j].y)
        if (dy < h && dx > 0f) w = kotlin.math.min(w, dx * 0.86f)
    }
    w = w.coerceAtLeast(40f)
    for (i in pts.indices) for (j in i + 1 until pts.size) {
        val dx = kotlin.math.abs(pts[i].x - pts[j].x); val dy = kotlin.math.abs(pts[i].y - pts[j].y)
        if (dx < w && dy > 0f) h = kotlin.math.min(h, dy * 0.8f)
    }
    h = h.coerceAtLeast(22f)
    for (e in sc.edges) {
        val a = byId[e.from]?.let(::at) ?: continue; val b = byId[e.to]?.let(::at) ?: continue
        val d = b - a; val len = d.getDistance().coerceAtLeast(1f); val u = d / len
        // From box edge to box edge: the arrow ends where it meets the box, not at its centre.
        val edge = kotlin.math.min(
            if (kotlin.math.abs(u.x) > 1e-3f) w / 2 / kotlin.math.abs(u.x) else Float.MAX_VALUE,
            if (kotlin.math.abs(u.y) > 1e-3f) h / 2 / kotlin.math.abs(u.y) else Float.MAX_VALUE,
        )
        val tip = b - u * (edge + 3f); val side = Offset(-u.y, u.x) * 6f
        drawLine(dim, a + u * edge, tip, 2f)
        drawLine(dim, tip, tip - u * 10f + side, 2f); drawLine(dim, tip, tip - u * 10f - side, 2f)
        e.text?.let { label(m, it, (a + b) / 2f, dim, 10f) }
    }
    for (n in sc.nodes) {
        val c = at(n); val col = hexColor(n.color, accent)
        drawRoundRect(col.copy(alpha = if (n.main) 0.32f else 0.16f), Offset(c.x - w / 2, c.y - h / 2), Size(w, h), CornerRadius(12f))
        drawRoundRect(col, Offset(c.x - w / 2, c.y - h / 2), Size(w, h), CornerRadius(12f), style = Stroke(if (n.main) 2.5f else 1.5f))
        label(m, n.text, c, text, 12f, (w - 10).toInt())
    }
}

private fun DrawScope.chart(sc: StudioScene, accent: Color, text: Color, dim: Color, m: TextMeasurer) {
    if (sc.bars.isEmpty()) return
    val top = size.height * 0.12f; val bottom = size.height * 0.82f; val left = size.width * 0.08f; val right = size.width * 0.96f
    val maxV = sc.bars.maxOf { it.value }.coerceAtLeast(1e-9)
    val slot = (right - left) / sc.bars.size; val bw = slot * 0.62f
    drawLine(dim, Offset(left, bottom), Offset(right, bottom), 1.5f)
    sc.bars.forEachIndexed { i, b ->
        val hh = ((b.value / maxV) * (bottom - top)).toFloat().coerceAtLeast(2f)
        val x = left + slot * i + (slot - bw) / 2
        val col = if (b.verified) accent else dim
        drawRoundRect(col, Offset(x, bottom - hh), Size(bw, hh), CornerRadius(6f))
        label(m, (b.text ?: b.value.toString()) + if (b.verified) "" else " ?", Offset(x + bw / 2, bottom - hh - 12f), text, 11f)
        label(m, b.label, Offset(x + bw / 2, bottom + 14f), dim, 11f, slot.toInt())
    }
}
