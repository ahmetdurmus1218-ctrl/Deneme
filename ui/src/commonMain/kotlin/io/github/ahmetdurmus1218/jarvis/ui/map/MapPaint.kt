package io.github.ahmetdurmus1218.jarvis.ui.map

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import io.github.ahmetdurmus1218.jarvis.core.map.Geo
import io.github.ahmetdurmus1218.jarvis.core.map.LatLon
import io.github.ahmetdurmus1218.jarvis.core.map.MapOverlay
import io.github.ahmetdurmus1218.jarvis.core.map.MapPainter
import io.github.ahmetdurmus1218.jarvis.core.map.MapScene
import io.github.ahmetdurmus1218.jarvis.core.map.MapSpot
import io.github.ahmetdurmus1218.jarvis.core.map.MapStyle
import io.github.ahmetdurmus1218.jarvis.core.map.MapView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.pow

/** Draws the map scene on a Compose canvas; used off the main thread, onto a picture. */
class ComposePainter(private val measurer: TextMeasurer) : MapPainter {
    private lateinit var canvas: Canvas
    private var path = Path().apply { fillType = PathFillType.EvenOdd }
    private val paint = Paint().apply { isAntiAlias = true; strokeJoin = StrokeJoin.Round }
    private val measured = HashMap<Triple<String, Int, Boolean>, TextLayoutResult>()

    fun on(picture: ImageBitmap) = apply { canvas = Canvas(picture) }
    private fun fresh() { path.reset(); path.fillType = PathFillType.EvenOdd }

    override fun moveTo(x: Float, y: Float) = path.moveTo(x, y)
    override fun lineTo(x: Float, y: Float) = path.lineTo(x, y)
    override fun close() = path.close()

    override fun fill(color: Int) {
        paint.style = PaintingStyle.Fill; paint.color = Color(color); paint.pathEffect = null
        canvas.drawPath(path, paint); fresh()
    }

    override fun stroke(width: Float, color: Int, dash: Float, gap: Float) {
        paint.style = PaintingStyle.Stroke; paint.color = Color(color); paint.strokeWidth = width
        paint.strokeCap = if (dash > 0 && dash >= width) StrokeCap.Butt else StrokeCap.Round
        paint.pathEffect = if (dash > 0) PathEffect.dashPathEffect(floatArrayOf(dash, gap)) else null
        canvas.drawPath(path, paint); fresh()
    }

    private fun measure(text: String, size: Float, bold: Boolean): TextLayoutResult {
        val half = (size * 2).toInt() // half pixels are fine enough, and the zoom does not measure everything anew
        if (measured.size > 1_500) measured.clear()
        return measured.getOrPut(Triple(text, half, bold)) { measurer.measure(text, TextStyle(fontSize = (half / 2f).sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium), softWrap = false, maxLines = 1) }
    }

    override fun textWidth(text: String, size: Float, bold: Boolean): Float = measure(text, size, bold).size.width.toFloat()

    override fun text(text: String, x: Float, y: Float, size: Float, bold: Boolean, color: Int, halo: Int, angle: Float) {
        val t = measure(text, size, bold)
        canvas.save()
        canvas.translate(x, y)
        if (angle != 0f) canvas.rotate(angle)
        canvas.translate(-t.size.width / 2f, -t.size.height / 2f)
        if (halo != 0) t.multiParagraph.paint(canvas, color = Color(halo), drawStyle = Stroke(width = size * 0.26f, join = StrokeJoin.Round))
        t.multiParagraph.paint(canvas, color = Color(color), drawStyle = Fill)
        canvas.restore()
    }
}

/** A drawn part of the map, somewhat larger than the screen, so it can be moved and turned at once. */
private class Drawn(val image: ImageBitmap, val view: MapView, val spots: List<MapSpot>, val made: Any)

/** What is asked to be drawn; a new one with the same view but other routes is drawn too. */
private data class Wanted(val view: MapView, val look: Any)

/** Where the user is shown: the blue dot, or the arrow while driving. */
class Puck(val at: LatLon, val accuracy: Double, val bearing: Double?, val driving: Boolean)

/**
 * The map itself. It is drawn in the background onto a picture; between two pictures the last one is moved,
 * turned and enlarged, so the finger always has the map under it, on slow phones too.
 */
@Composable
fun MapCanvas(
    scene: MapScene,
    /** Read afresh at every touch: several touches can come between two frames. */
    viewState: State<MapView>,
    style: MapStyle,
    overlay: MapOverlay,
    puck: Puck?,
    calm: Boolean,
    /** The map was moved by hand, or (first size) needs its size: the new view. */
    onView: (MapView) -> Unit,
    onHand: () -> Unit,
    onTap: (MapSpot?, LatLon) -> Unit,
    onHold: (LatLon) -> Unit,
    modifier: Modifier = Modifier,
    /** A picture of this view is on the screen now. */
    onDrawn: (MapView) -> Unit = {},
) {
    val density = LocalDensity.current.density
    val fonts = LocalFontFamilyResolver.current
    // One painter for one scene: a picture begun is finished, so for a moment the old scene and the new one are both drawn.
    val painter = remember(fonts, scene) { ComposePainter(TextMeasurer(fonts, Density(1f), LayoutDirection.Ltr, 0)) }
    var drawn by remember(scene) { mutableStateOf<Drawn?>(null) }
    val now by viewState
    val view = viewState.value
    val look = remember(style, overlay, calm) { Any() }
    val shownLook by rememberUpdatedState(look)
    val currentStyle by rememberUpdatedState(style); val currentOverlay by rememberUpdatedState(overlay); val currentCalm by rememberUpdatedState(calm)
    val change by rememberUpdatedState(onView); val hand by rememberUpdatedState(onHand); val tap by rememberUpdatedState(onTap); val hold by rememberUpdatedState(onHold); val shown by rememberUpdatedState(onDrawn)
    val scope = rememberCoroutineScope()

    LaunchedEffect(scene, painter) {
        snapshotFlow { Wanted(now, shownLook) }.collectLatest { w ->
            if (w.view.width < 8 || w.view.height < 8) return@collectLatest
            val d = drawn
            if (d != null && d.made === w.look && !far(d.view, w.view)) {
                if (same(d.view, w.view)) return@collectLatest
                // Close enough to be shown moved; drawn sharp once the hand rests.
                delay(180)
            }
            // A picture begun is finished even when the finger moves on; otherwise a long drag would never get one.
            withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Default) {
                val big = bigger(w.view)
                val image = ImageBitmap(big.width.toInt(), big.height.toInt())
                val spots = runCatching { scene.draw(big, currentStyle, painter.on(image), currentOverlay, currentCalm) }.getOrNull()
                if (spots != null) { drawn = Drawn(image, big, spots, w.look); shown(w.view) }
            }
        }
    }

    Canvas(
        modifier.fillMaxSize()
            .onSizeChanged { s -> if (s.width.toFloat() != now.width || s.height.toFloat() != now.height || now.density != density) change(now.copy(width = s.width.toFloat(), height = s.height.toFloat(), density = density)) }
            .pointerInput(scene) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    val speed = VelocityTracker()
                    var moved = 0f; var zoomed = 1f; var turned = 0f; var turning = false; var active = false; var fingers = 1
                    do {
                        val e = awaitPointerEvent()
                        val pan = e.calculatePan(); val zoom = e.calculateZoom(); val turn = e.calculateRotation()
                        fingers = maxOf(fingers, e.changes.count { it.pressed })
                        moved += hypot(pan.x, pan.y); zoomed *= zoom; turned += turn
                        if (!active && (moved > viewConfiguration.touchSlop || abs(zoomed - 1) > 0.03f)) { active = true; hand() }
                        // A small turn comes with every pinch; the map only turns when it is meant.
                        if (!turning && abs(turned) > 14f) turning = true
                        if (active || turning) {
                            val c = e.calculateCentroid(useCurrent = true)
                            if (c != Offset.Unspecified) {
                                change(now.moved(c.x - pan.x, c.y - pan.y, pan.x, pan.y, zoom.toDouble(), if (turning) -turn.toDouble() else 0.0))
                                if (fingers == 1) speed.addPosition(e.changes[0].uptimeMillis, e.changes[0].position)
                            }
                            e.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (e.changes.any { it.pressed })
                    if (active && fingers == 1) {
                        val v = speed.calculateVelocity()
                        if (hypot(v.x, v.y) > 300) scope.launch {
                            // The map runs on a little after the finger, and stops at once when it is touched again.
                            var vx = v.x.coerceIn(-6_000f, 6_000f); var vy = v.y.coerceIn(-6_000f, 6_000f); var last = 0L
                            var expected: MapView? = null
                            while (hypot(vx, vy) > 30) {
                                val t = withFrameNanos { it }
                                if (last != 0L) {
                                    if (expected != null && now != expected) break
                                    val dt = ((t - last) / 1e9f).coerceAtMost(0.05f)
                                    val next = now.moved(0f, 0f, vx * dt, vy * dt); change(next); expected = next
                                    val f = exp(-4.5f * dt); vx *= f; vy *= f
                                }
                                last = t
                            }
                        }
                    }
                }
            }
            .pointerInput(scene) {
                detectTapGestures(
                    onDoubleTap = { p -> hand(); change(now.moved(p.x, p.y, 0f, 0f, 2.0)) },
                    onLongPress = { p -> hold(now.at(p.x, p.y)) },
                    onTap = { p ->
                        val d = drawn
                        val spot = d?.spots?.map { s -> val (x, y) = place(d.view, now, s.x, s.y); s to hypot(x - p.x, y - p.y) }?.filter { it.second <= it.first.reach + 8 * density }?.minByOrNull { it.second }?.first
                        tap(spot, now.at(p.x, p.y))
                    },
                )
            }
            .pointerInput(scene) {
                // The mouse wheel, on the PC.
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent()
                        if (e.type != PointerEventType.Scroll) continue
                        val c = e.changes.firstOrNull() ?: continue
                        val p = c.position
                        hand(); change(now.moved(p.x, p.y, 0f, 0f, 2.0.pow(-c.scrollDelta.y.toDouble().coerceIn(-3.0, 3.0) * 0.3)))
                        c.consume()
                    }
                }
            },
    ) {
        drawRect(Color(style.land))
        drawn?.let { d ->
            val s = (view.scale / d.view.scale).toFloat()
            val x = view.screenX(d.view.x, d.view.y); val y = view.screenY(d.view.x, d.view.y)
            // From the whole country to a street the old picture would only be a few huge blots: the bare ground is calmer.
            if (s < 5f) withTransform({
                translate(x, y)
                rotate((d.view.turn - view.turn).toFloat(), Offset.Zero)
                scale(s, s, Offset.Zero)
                translate(-d.view.width / 2, -d.view.height * (0.5f + d.view.low))
            }) { drawImage(d.image) }
        }
        if (puck != null) {
            val (x, y) = view.screen(puck.at); val c = Offset(x, y)
            val blue = Color(0xFF2E7DFF)
            val r = (puck.accuracy / view.metersPerDp * density).toFloat()
            if (!puck.driving && r > 14 * density && r < size.maxDimension) { drawCircle(blue.copy(alpha = 0.14f), r, c); drawCircle(blue.copy(alpha = 0.4f), r, c, style = Stroke(1 * density)) }
            val turn = puck.bearing?.let { (it - view.turn).toFloat() }
            withTransform({ translate(x, y); if (turn != null) rotate(turn, Offset.Zero) }) {
                val k = density * if (puck.driving) 1.5f else 1f
                if (puck.driving && turn != null) {
                    fun arrow(g: Float) = Path().apply { moveTo(0f, -(15 + g) * k); lineTo((11 + g) * k, (12 + g) * k); lineTo(0f, (6 + g / 2) * k); lineTo(-(11 + g) * k, (12 + g) * k); close() }
                    drawPath(arrow(2.4f), Color.White); drawPath(arrow(0f), blue)
                } else {
                    if (turn != null) drawPath(Path().apply { moveTo(-7 * k, -10 * k); lineTo(0f, -19 * k); lineTo(7 * k, -10 * k); close() }, blue)
                    drawCircle(Color.White, 10 * k, Offset.Zero); drawCircle(blue, 7.5f * k, Offset.Zero)
                }
            }
        }
    }
}

/** A point of the drawn picture on the screen now. */
private fun place(from: MapView, to: MapView, x: Float, y: Float): Pair<Float, Float> { val wx = from.worldX(x, y); val wy = from.worldY(x, y); return to.screenX(wx, wy) to to.screenY(wx, wy) }

private const val EDGE = 0.22f

/** The view with a margin on every side, so a moved picture still fills the screen. */
private fun bigger(v: MapView): MapView {
    val m = (minOf(v.width, v.height) * EDGE).toInt().toFloat()
    val h = v.height + 2 * m
    return v.copy(width = v.width + 2 * m, height = h, low = (m + v.height * (0.5f + v.low)) / h - 0.5f)
}

private fun turned(a: MapView, b: MapView) = abs(Geo.turn(a.turn, b.turn))
private fun same(drawn: MapView, v: MapView) = drawn.x == v.x && drawn.y == v.y && drawn.zoom == v.zoom && drawn.turn == v.turn && bigger(v).let { it.width == drawn.width && it.height == drawn.height }

/** Whether the picture no longer covers the screen well enough to be shown moved. */
private fun far(drawn: MapView, v: MapView): Boolean {
    val dx = abs(v.x - drawn.x) * v.scale; val dy = abs(v.y - drawn.y) * v.scale
    val m = minOf(v.width, v.height) * EDGE
    return hypot(dx, dy) > m * 0.55 || abs(v.zoom - drawn.zoom) > 0.35 || turned(drawn, v) > 9 || bigger(v).let { it.width != drawn.width || it.height != drawn.height }
}
