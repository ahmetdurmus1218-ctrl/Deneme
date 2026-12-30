package io.github.ahmetdurmus1218.jarvis.ui.fx

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.VertexMode
import androidx.compose.ui.graphics.Vertices
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ahmetdurmus1218.jarvis.core.map.CityAhead
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The flight over the last stretch of a way (D162): the real streets and buildings beside it as a hologram, the way as
 * a line of light, and a beam where it ends. A tap ends it; "Tekrar uçur" flies again.
 */
@Composable
fun CityFlight(city: CityAhead, title: String, said: String, onClose: () -> Unit) {
    var round by remember { mutableIntStateOf(0) }
    // Behind the clock and the buttons of the phone too, where the map would shine through.
    Box(Modifier.fillMaxSize().drawBehind { drawRect(Color(0xFF05060C), Offset(0f, -size.height * 0.2f), Size(size.width, size.height * 1.4f)) }.semantics { contentDescription = "Yolun üç boyutlu uçuşu: $title" }) {
        key(round) { Flight(city, Modifier.fillMaxSize().clickable(interactionSource = null, indication = null, onClickLabel = "Uçuşu bitir", onClick = onClose)) }
        Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(120.dp).background(Brush.verticalGradient(listOf(Color(0xE605060C), Color.Transparent))))
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(150.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF205060C)))))
        Column(Modifier.align(Alignment.TopStart).padding(18.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2)
            Text(said, color = Color(0xFFFFB3B0), fontSize = 14.sp)
        }
        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 26.dp, start = 16.dp, end = 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Key("Tekrar uçur", false) { round++ }
                Key("Haritaya dön", true, onClose)
            }
            Text("Sokaklar ve binaların yeri haritadan; yükseklikleri temsilidir.", color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp)
        }
    }
}

@Composable
private fun Key(text: String, filled: Boolean, onClick: () -> Unit) = Text(
    text, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
    modifier = Modifier.clip(RoundedCornerShape(22.dp)).background(if (filled) Color(0xFF2E7DFF) else Color.White.copy(alpha = 0.14f)).clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 11.dp),
)

@Composable
private fun Flight(city: CityAhead, modifier: Modifier) {
    val film = remember(city) { CityFilm(city) }
    val t by rememberSeconds(moving, film.last)
    Canvas(modifier) { film.draw(this, if (moving) t else film.last) }
}

/** The city as numbers, drawn anew for every frame. */
internal class CityFilm(private val city: CityAhead) {
    private val way: FloatArray = city.way
    private val n: Int = way.size / 2
    private val along: FloatArray = FloatArray(n).also { a -> for (i in 1 until n) a[i] = a[i - 1] + hypot(way[i * 2] - way[i * 2 - 2], way[i * 2 + 1] - way[i * 2 - 1]) }
    private val long: Float = along.last().coerceAtLeast(1f)
    /** The flight takes longer for a longer stretch, then circles the goal and rests. */
    private val fly: Float = (5.5f + long / 260f).coerceAtMost(9f)
    val last: Float = fly + 9f

    // The camera, set for every frame.
    private var ex = 0f; private var ey = 0f; private var ez = 0f; private var fx = 0f; private var fy = 1f; private var fz = 0f
    private var rx = 1f; private var ry = 0f; private var ux = 0f; private var uy = 0f; private var uz = 1f; private var lens = 1f; private var mx = 0f; private var my = 0f

    private val most = city.blocks.sumOf { it.outline.size / 2 * 6 + (it.outline.size / 2 - 2).coerceAtLeast(0) * 3 }
    private val at = FloatArray(most * 2); private val tint = LongArray(most); private val order = IntArray(most) { it }
    private val paint = Paint().apply { isAntiAlias = true }
    private val edges = ArrayList<Offset>(4_096)
    private val streets = Array(3) { ArrayList<Offset>(4_096) }
    private val sorted = city.blocks.toTypedArray()

    private fun spot(m: Float): FloatArray {
        val d = m.coerceIn(0f, long); var i = 1
        while (i < n - 1 && along[i] < d) i++
        val k = if (along[i] == along[i - 1]) 0f else (d - along[i - 1]) / (along[i] - along[i - 1])
        return floatArrayOf(way[i * 2 - 2] + (way[i * 2] - way[i * 2 - 2]) * k, way[i * 2 - 1] + (way[i * 2 + 1] - way[i * 2 - 1]) * k)
    }

    /** Looks from [ex],[ey],[ez] to a point; everything after is measured from there. */
    private fun look(tx: Float, ty: Float, tz: Float, w: Float, h: Float) {
        fx = tx - ex; fy = ty - ey; fz = tz - ez
        val l = sqrt(fx * fx + fy * fy + fz * fz).coerceAtLeast(0.001f); fx /= l; fy /= l; fz /= l
        val s = hypot(fx, fy).coerceAtLeast(0.001f); rx = fy / s; ry = -fx / s
        ux = ry * fz; uy = -rx * fz; uz = rx * fy - ry * fx
        lens = min(w, h * 0.75f) * 1.15f; mx = w / 2; my = h * 0.46f
    }

    private fun depth(x: Float, y: Float, z: Float) = (x - ex) * fx + (y - ey) * fy + (z - ez) * fz
    private fun put(x: Float, y: Float, z: Float, d: Float) = Offset(
        mx + ((x - ex) * rx + (y - ey) * ry) / d * lens,
        my - ((x - ex) * ux + (y - ey) * uy + (z - ez) * uz) / d * lens,
    )

    fun draw(s: DrawScope, t: Float) = with(s) {
        val w = size.width; val h = size.height
        // ---- where the light is and where the eye is ----
        val go = ease(t, 0.9f, fly); val m = long * go
        val head = spot(m); val ahead = spot(m + 60f); val behind = spot(m - 70f)
        var dx = ahead[0] - behind[0]; var dy = ahead[1] - behind[1]
        val l = hypot(dx, dy); if (l < 1f) { dx = 0f; dy = 1f } else { dx /= l; dy /= l }
        val end = ease(t, fly - 1.2f, fly + 1.4f)
        val a = atan2(dy, dx) + end * 0.55f + max(0f, t - fly) * 0.085f + (1f - ease(t, 0f, 2.6f)) * 0.9f
        val back = mix(mix(330f, 150f, ease(t, 0f, 2.6f)), 190f, end); val high = mix(mix(420f, 105f, ease(t, 0f, 2.8f)), 120f, end)
        ex = head[0] - cos(a) * back; ey = head[1] - sin(a) * back; ez = high
        look(head[0] + dx * 45f * (1 - end), head[1] + dy * 45f * (1 - end), 12f, w, h)

        drawRect(Brush.verticalGradient(listOf(Color(0xFF05060C), Color(0xFF120A1C), Color(0xFF1C0B14), Color(0xFF07070D)), endY = h))
        val near = 12f; val far = 900f
        fun fog(d: Float) = (1f - (d - 160f) / (far - 160f)).coerceIn(0f, 1f)

        // ---- the ground ----
        fun area(r: FloatArray, c: Color) {
            val p = Path(); var first = true; var close = 0f; var any = false
            for (i in r.indices step 2) { val d = depth(r[i], r[i + 1], 0f); if (d < near) return; close = max(close, fog(d)); any = any || d < far; val o = put(r[i], r[i + 1], 0f, d); if (first) { p.moveTo(o.x, o.y); first = false } else p.lineTo(o.x, o.y) }
            if (any) drawPath(p, c.copy(alpha = c.alpha * close))
        }
        for (r in city.green) area(r, Color(0x2230D08A))
        for (r in city.water) area(r, Color(0x552A6BFF))
        streets.forEach { it.clear() }
        for (r in city.streets) {
            val b = streets[if (r.rank <= 3) 0 else if (r.rank <= 7) 1 else 2]
            for (i in 0 until r.line.size / 2 - 1) {
                val d1 = depth(r.line[i * 2], r.line[i * 2 + 1], 0f); val d2 = depth(r.line[i * 2 + 2], r.line[i * 2 + 3], 0f)
                if (d1 < near || d2 < near || min(d1, d2) > far * 0.8f) continue
                b += put(r.line[i * 2], r.line[i * 2 + 1], 0f, d1); b += put(r.line[i * 2 + 2], r.line[i * 2 + 3], 0f, d2)
            }
        }
        drawPoints(streets[2], PointMode.Lines, Color(0xFF5866C8).copy(alpha = 0.22f), density * 0.8f, StrokeCap.Round)
        drawPoints(streets[1], PointMode.Lines, Color(0xFF7F8DFF).copy(alpha = 0.40f), density * 1.3f, StrokeCap.Round)
        drawPoints(streets[0], PointMode.Lines, Color(0xFFB9C2FF).copy(alpha = 0.55f), density * 2.2f, StrokeCap.Round)

        // ---- the way as light: walked part bright, the rest waiting ----
        fun line(from: Float, to: Float): Path {
            val p = Path(); var open = false; var q = from; val step = max(4f, (to - from) / 260f)
            while (true) {
                val g = spot(q); val d = depth(g[0], g[1], 1f)
                if (d < near) open = false else { val o = put(g[0], g[1], 1f, d); if (open) p.lineTo(o.x, o.y) else { p.moveTo(o.x, o.y); open = true } }
                if (q >= to) break
                q = min(to, q + step)
            }
            return p
        }
        fun glow(p: Path, k: Float) {
            drawPath(p, Color(0xFFFF2A3A).copy(alpha = 0.16f * k), style = Stroke(18 * density, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(p, Color(0xFFFF3B48).copy(alpha = 0.55f * k), style = Stroke(6.5f * density, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(p, Color(0xFFFFE9E4).copy(alpha = 0.95f * k), style = Stroke(2.2f * density, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        if (m < long) glow(line(m, long), 0.30f)

        // ---- the buildings, far ones first; they rise as the light comes by ----
        sorted.sortByDescending { (it.x - ex) * (it.x - ex) + (it.y - ey) * (it.y - ey) }
        var v = 0; edges.clear()
        fun corner(o: Offset, c: Color) { at[v * 2] = o.x; at[v * 2 + 1] = o.y; tint[v] = c.value.toLong(); v++ }
        fun flush(k: Float) {
            if (v > 0) drawContext.canvas.drawVertices(Vertices(VertexMode.Triangles, Points(at, v), Points(at, v), Tints(tint, v), Order(order, v)), BlendMode.Dst, paint)
            if (edges.isNotEmpty()) drawPoints(edges, PointMode.Lines, Color(0xFFFF7A78).copy(alpha = 0.20f + 0.55f * k), density * 0.9f, StrokeCap.Round)
            v = 0; edges.clear()
        }
        var drawn = 0; val bunch = (sorted.size / 9).coerceAtLeast(12)
        for (b in sorted) {
            val d0 = depth(b.x, b.y, 0f)
            if (d0 < near || d0 > far) continue
            val lift = overshoot(ease(t, 0.3f + d0 / 900f, 1.5f + d0 / 520f))
            val tall = b.tall * lift
            if (tall < 0.3f) continue
            val o = b.outline; val c = o.size / 2; val f = fog(d0)
            var behindEye = false
            for (i in 0 until c) if (depth(o[i * 2], o[i * 2 + 1], tall) < near || depth(o[i * 2], o[i * 2 + 1], 0f) < near) { behindEye = true; break }
            if (behindEye) continue
            val lit = (1f - hypot(b.x - head[0], b.y - head[1]) / 130f).coerceIn(0f, 1f)
            val foot = Color(red = mix(0.035f, 0.30f, lit) * f + 0.02f, green = 0.035f * f + 0.02f, blue = mix(0.10f, 0.12f, lit) * f + 0.035f, alpha = 0.94f)
            val head1 = Color(red = mix(0.16f, 0.95f, lit) * f + 0.02f, green = mix(0.15f, 0.25f, lit) * f + 0.02f, blue = mix(0.42f, 0.32f, lit) * f + 0.03f, alpha = 0.94f)
            val roof = Color(red = mix(0.11f, 0.42f, lit) * f + 0.02f, green = 0.11f * f + 0.02f, blue = mix(0.28f, 0.20f, lit) * f + 0.03f, alpha = 0.96f)
            // Which way round the outline goes tells which walls face the eye.
            var area = 0f
            for (i in 0 until c) { val j = (i + 1) % c; area += o[i * 2] * o[j * 2 + 1] - o[j * 2] * o[i * 2 + 1] }
            for (i in 0 until c) {
                val j = (i + 1) % c
                val nx = (o[j * 2 + 1] - o[i * 2 + 1]); val ny = -(o[j * 2] - o[i * 2])
                val facing = (nx * (ex - o[i * 2]) + ny * (ey - o[i * 2 + 1])) * (if (area > 0) 1 else -1)
                if (facing <= 0) continue
                val da = depth(o[i * 2], o[i * 2 + 1], 0f); val db = depth(o[j * 2], o[j * 2 + 1], 0f)
                val a0 = put(o[i * 2], o[i * 2 + 1], 0f, da); val b0 = put(o[j * 2], o[j * 2 + 1], 0f, db)
                val a1 = put(o[i * 2], o[i * 2 + 1], tall, depth(o[i * 2], o[i * 2 + 1], tall)); val b1 = put(o[j * 2], o[j * 2 + 1], tall, depth(o[j * 2], o[j * 2 + 1], tall))
                corner(a0, foot); corner(b0, foot); corner(b1, head1); corner(a0, foot); corner(b1, head1); corner(a1, head1)
                if (f > 0.25f) { edges += a1; edges += b1; if (d0 < 380f) { edges += a0; edges += a1 } }
            }
            val roofed = Array(c) { i -> put(o[i * 2], o[i * 2 + 1], tall, depth(o[i * 2], o[i * 2 + 1], tall)) }
            // A fan is right for most outlines; a hollow corner is covered by the same dark glass.
            for (i in 1 until c - 1) { corner(roofed[0], roof); corner(roofed[i], roof); corner(roofed[i + 1], roof) }
            if (f > 0.25f) for (i in 0 until c) { edges += roofed[i]; edges += roofed[(i + 1) % c] }
            if (++drawn % bunch == 0) flush(f)
        }
        flush(1f)

        if (m > 1f) glow(line(0f, m), 1f)
        // ---- the traveller, and the goal ----
        val hd = depth(head[0], head[1], 2f)
        if (hd > near && end < 0.98f) { val o = put(head[0], head[1], 2f, hd); drawCircle(radial(0f to Color.White, 0.25f to Color(0xFFFF6A6A), 1f to Color.Transparent, center = o, radius = 26 * density), 26 * density, o, alpha = 1f - end); drawCircle(Color.White, 5f * density, o, alpha = 1f - end) }
        val g = spot(long); val gd = depth(g[0], g[1], 0f)
        if (gd > near) {
            val k = ease(t, 1.2f, 2.4f); val foot = put(g[0], g[1], 0f, gd); val high1 = put(g[0], g[1], 260f * k, depth(g[0], g[1], 260f * k).coerceAtLeast(near))
            val wide = (9f / gd * lens).coerceIn(4 * density, 60 * density)
            drawRect(Brush.verticalGradient(0f to Color.Transparent, 1f to Color(0xFFFF4A55).copy(alpha = 0.55f), startY = high1.y, endY = foot.y), Offset(foot.x - wide / 2, high1.y), Size(wide, (foot.y - high1.y).coerceAtLeast(0f)))
            drawRect(Brush.verticalGradient(0f to Color.Transparent, 1f to Color.White.copy(alpha = 0.95f), startY = high1.y, endY = foot.y), Offset(foot.x - wide * 0.10f, high1.y), Size(wide * 0.2f, (foot.y - high1.y).coerceAtLeast(0f)))
            for (i in 0..2) {
                val q = ((t * 0.55f + i / 3f) % 1f); val rr = 34f * q; val pts = Path()
                for (j in 0..36) { val ang = j / 36f * TAU; val px = g[0] + cos(ang) * rr; val py = g[1] + sin(ang) * rr; val o = put(px, py, 0.5f, depth(px, py, 0.5f).coerceAtLeast(near)); if (j == 0) pts.moveTo(o.x, o.y) else pts.lineTo(o.x, o.y) }
                drawPath(pts, Color(0xFFFF6A70).copy(alpha = 0.8f * (1 - q) * k), style = Stroke(2f * density))
            }
        }
    }
}
