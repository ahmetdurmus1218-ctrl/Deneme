package io.github.ahmetdurmus1218.jarvis.ui.fx

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ahmetdurmus1218.jarvis.core.scene.SkyTopic
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisColors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** The points of the waiting answer: each has a place in the core, one in the galaxy and one on a world. */
private object Stars {
    const val N = 1900
    val core = FloatArray(N * 3); val disc = FloatArray(N * 3); val ball = FloatArray(N * 3)
    val far = FloatArray(N); val tone = IntArray(N); val big = BooleanArray(N); val late = FloatArray(N)

    init {
        val r = Random(2612); val golden = PI.toFloat() * (3f - sqrt(5f))
        for (i in 0 until N) {
            val y = 1f - 2f * (i + 0.5f) / N; val q = sqrt(1f - y * y); val a = i * golden
            val d = if (r.nextFloat() < 0.5f) 0.3f + 0.6f * r.nextFloat().pow(0.33f) else 1f
            core[i * 3] = q * cos(a) * d; core[i * 3 + 1] = y * d; core[i * 3 + 2] = q * sin(a) * d
            ball[i * 3] = q * cos(a); ball[i * 3 + 1] = y; ball[i * 3 + 2] = q * sin(a)
            // Three arms wound round a bright middle.
            val out = 0.10f + 2.1f * r.nextFloat().pow(0.92f); val arm = r.nextInt(3) * TAU / 3
            val loose = (r.nextFloat() - 0.5f) * (if (r.nextFloat() < 0.35f) 3f else 1.05f / (0.5f + out))
            val th = arm + out * 1.75f + loose
            disc[i * 3] = cos(th) * out; disc[i * 3 + 1] = (r.nextFloat() - 0.5f) * 0.34f * exp(-out * 0.7f); disc[i * 3 + 2] = sin(th) * out
            far[i] = out; late[i] = r.nextFloat(); big[i] = r.nextFloat() < 0.12f
            tone[i] = if (out < 0.55f) 0 else if (r.nextFloat() < 0.16f + 0.22f * out) 2 else 1
        }
    }
}

/** The lists the points are gathered into, by colour and size, used again for every frame. */
private class Batches { val lists = Array(6) { ArrayList<Offset>(400) }; fun clear() = lists.forEach { it.clear() } }

/** The core's glass ball: 30 pictures going round in two and a half seconds, each fading into the next. */
internal fun DrawScope.plasma(sheet: ImageBitmap?, c: Offset, size: Float, t: Float, alpha: Float) {
    if (sheet == null) {
        drawCircle(radial(0f to JarvisColors.CyanBright.copy(alpha = 0.8f * alpha), 0.5f to JarvisColors.Cyan.copy(alpha = 0.35f * alpha), 1f to Color.Transparent, center = c, radius = size / 2), size / 2, c)
        return
    }
    val f = t * 12f; val i = f.toInt(); val k = f - i; val filter = themeTurn()
    frame(sheet, 6, 5, i % 30, c, size, alpha, filter)
    frame(sheet, 6, 5, (i + 1) % 30, c, size, alpha * k, filter)
}

private fun DrawScope.stars(b: Batches, c: Offset, r: Float, t: Float, galaxy: Float, world: Float, alpha: Float) {
    b.clear()
    // Clouds of light along the arms, so the galaxy is more than points.
    val mist = ease(galaxy, 0.35f, 1f) * (1f - world) * alpha
    if (mist > 0.01f) for (i in 0 until 21) {
        val out = 0.35f + 1.5f * (i / 3) / 6f; val a = (i % 3) * TAU / 3 + out * 1.75f - t * 0.9f / (0.55f + out) - 0.5f
        val gx = cos(a) * out; val gz = sin(a) * out; val hy = -gz * sin(1.08f); val hz = gz * cos(1.08f); val p = 4.6f / (4.6f - hz)
        val o = Offset(c.x + (gx * cos(-0.32f) - hy * sin(-0.32f)) * r * p, c.y - (gx * sin(-0.32f) + hy * cos(-0.32f)) * r * p)
        val q = r * (0.52f + 0.10f * (i % 4)) * p
        drawCircle(radial(0f to (if (out < 0.9f) JarvisColors.Cyan else JarvisColors.Violet).copy(alpha = 0.17f * mist), 1f to Color.Transparent, center = o, radius = q), q, o, blendMode = androidx.compose.ui.graphics.BlendMode.Plus)
    }
    val lean = 1.08f; val cl = cos(lean); val sl = sin(lean); val roll = -0.32f; val cr = cos(roll); val sr = sin(roll)
    for (i in 0 until Stars.N) {
        val a = ((galaxy * 1.5f - Stars.late[i] * 0.5f)).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
        val w = ((world * 1.7f - Stars.late[i] * 0.7f)).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
        val s1 = t * 0.6f; val x0 = Stars.core[i * 3]; val z0 = Stars.core[i * 3 + 2]
        var x = x0 * cos(s1) + z0 * sin(s1); var y = Stars.core[i * 3 + 1]; var z = z0 * cos(s1) - x0 * sin(s1)
        if (a > 0f) {
            val s2 = -t * 0.9f / (0.55f + Stars.far[i]) - 0.5f * a
            val dx = Stars.disc[i * 3]; val dz = Stars.disc[i * 3 + 2]
            val gx = dx * cos(s2) + dz * sin(s2); val gz = dz * cos(s2) - dx * sin(s2); val gy = Stars.disc[i * 3 + 1]
            val hy = gy * cl - gz * sl; val hz = gy * sl + gz * cl
            // On the way out they take a wider road.
            val bow = sin(a * PI.toFloat()) * 0.55f * (Stars.late[i] - 0.3f)
            x = mix(x, gx * cr - hy * sr, a) * (1 + bow); y = mix(y, gx * sr + hy * cr, a) * (1 + bow); z = mix(z, hz, a)
        }
        if (w > 0f) {
            val s3 = t * 0.5f; val px = Stars.ball[i * 3]; val pz = Stars.ball[i * 3 + 2]
            val turn = sin(w * PI.toFloat()) * 1.4f
            val qx = px * cos(s3 + turn) + pz * sin(s3 + turn); val qz = pz * cos(s3 + turn) - px * sin(s3 + turn)
            x = mix(x, qx, w); y = mix(y, Stars.ball[i * 3 + 1], w); z = mix(z, qz, w)
        }
        val p = 4.6f / (4.6f - z)
        val tone = if (w > 0.6f) 1 else Stars.tone[i]
        b.lists[tone + if (Stars.big[i] || z > 1.1f) 3 else 0] += Offset(c.x + x * r * p, c.y - y * r * p)
    }
    val tints = arrayOf(Color(0xFFFFE2CC), JarvisColors.Cyan, JarvisColors.Violet)
    val dot = density * 1.15f; val plus = androidx.compose.ui.graphics.BlendMode.Plus
    for (k in 0 until 6) if (b.lists[k].isNotEmpty()) {
        val c1 = tints[k % 3]; val l = b.lists[k]
        if (k < 3) drawPoints(l, PointMode.Points, androidx.compose.ui.graphics.lerp(c1, Color.White, 0.25f).copy(alpha = alpha * 0.9f), dot, StrokeCap.Round)
        else {
            // A bigger star: a small white heart in three ever fainter rounds of its colour.
            drawPoints(l, PointMode.Points, c1.copy(alpha = alpha * 0.07f), dot * 7f, StrokeCap.Round, blendMode = plus)
            drawPoints(l, PointMode.Points, c1.copy(alpha = alpha * 0.14f), dot * 4.4f, StrokeCap.Round, blendMode = plus)
            drawPoints(l, PointMode.Points, c1.copy(alpha = alpha * 0.38f), dot * 2.5f, StrokeCap.Round, blendMode = plus)
            drawPoints(l, PointMode.Points, androidx.compose.ui.graphics.lerp(c1, Color.White, 0.8f).copy(alpha = alpha), dot * 1.3f, StrokeCap.Round)
        }
    }
}

private fun moonAngle(i: Int, t: Float) = t * (0.95f - 0.16f * i) + i * 2.1f + 0.5f
private fun moonAt(i: Int, q: Float, c: Offset, r: Float): Offset {
    val far = r * (1.45f + 0.34f * i); val turn = -0.30f + 0.08f * i; val ct = cos(turn); val st = sin(turn)
    val x = cos(q) * far; val y = sin(q) * far * 0.30f
    return Offset(c.x + x * ct - y * st, c.y + x * st + y * ct)
}

/** The names of the moons, over everything else: the higher moon's name above it, the lower one's below, so they never meet. */
private fun DrawScope.moonNames(m: TextMeasurer, topic: SkyTopic, c: Offset, r: Float, t: Float, k: Float) {
    if (k <= 0.7f) return
    val spots = topic.moons.indices.map { i -> moonAt(i, moonAngle(i, t), c, r) }
    val top = if (spots.size > 1) spots.indices.minByOrNull { spots[it].y } else null
    topic.moons.forEachIndexed { i, name ->
        val p = spots[i]
        // Behind the world a moon cannot be seen, so it has no name there.
        if (sin(moonAngle(i, t)) <= 0 && hypot(p.x - c.x, p.y - c.y) < r * 1.05f) return@forEachIndexed
        val s = r * (0.115f - 0.012f * i); val gap = s + density * 3
        val l = m.measure(name, TextStyle(color = Color.White.copy(alpha = (k - 0.7f) / 0.3f * 0.9f), fontSize = 11.sp, fontWeight = FontWeight.Medium))
        drawText(l, topLeft = Offset((p.x - l.size.width / 2).coerceIn(2f, size.width - l.size.width - 2f), if (i == top) p.y - gap - l.size.height else p.y + gap))
    }
}

/** The companions of a world on their rings; [front] ones pass before it. */
private fun DrawScope.moons(topic: SkyTopic, c: Offset, r: Float, t: Float, k: Float, front: Boolean) {
    topic.moons.forEachIndexed { i, _ ->
        val a = moonAngle(i, t)
        val here = sin(a) > 0
        fun at(q: Float) = moonAt(i, q, c, r)
        // The trail behind it, brighter close to the moon.
        val tail = 34
        for (j in 0 until tail) {
            val q = a - j * 0.085f * k
            if ((sin(q) > 0) == front) drawLine(topic.glow().copy(alpha = 0.55f * k * (1f - j.toFloat() / tail).pow(1.6f)), at(q), at(q - 0.09f), density * 1.3f, StrokeCap.Round)
        }
        if (here == front) {
            val p = at(a); val s = r * (0.115f - 0.012f * i) * overshoot(k)
            if (s < 0.5f) return@forEachIndexed
            drawCircle(radial(0f to Color(0xFFF3ECE6), 0.55f to Color(0xFFA8968A), 1f to Color(0xFF3A302C), center = p - Offset(s * 0.35f, s * 0.35f), radius = s * 1.7f), s, p)
        }
    }
}

/**
 * The place of an answer that is still coming (D159). The question flies into the glass core, the core opens into a
 * galaxy, and for a question about a world of the sky the galaxy gathers into that world. When the first words come
 * ([answered]) the stage folds away and the answer grows out of it; a world stays above the answer, smaller.
 * It never holds the answer back. A tap ends it.
 */
@Composable
fun AnswerStage(question: String, topic: SkyTopic?, answered: Boolean, modifier: Modifier = Modifier, height: androidx.compose.ui.unit.Dp = 236.dp, ground: Color = JarvisColors.Background, onSkip: () -> Unit = {}) {
    val small = 150.dp
    val tall by animateDpAsState(if (!answered) height else if (topic != null) small else 0.dp, tween(520, easing = FastOutSlowInEasing))
    val leave = remember { Animatable(0f) }
    LaunchedEffect(answered) { if (answered) leave.animateTo(1f, tween(560, easing = LinearEasing)) }
    val gone = answered && topic == null && leave.value >= 1f
    if (gone) return
    val core = rememberArt("core"); val skin = rememberArt(topic?.let { "planet-" + it.art })
    val ball = remember(skin) { skin?.let(::PlanetBall) }
    // A world above a finished answer turns a little longer, then rests: a still picture costs nothing.
    var restAt by remember { mutableStateOf(Float.MAX_VALUE) }
    val t by rememberSeconds(true, restAt)
    LaunchedEffect(answered) { if (answered) restAt = max(t, 4.2f) + 9f }
    val batches = remember { Batches() }
    val m = rememberTextMeasurer(16)
    val light = JarvisColors.palette.light
    Box(
        modifier.fillMaxWidth().height(tall).clipToBounds()
            .then(if (light) Modifier.background(Color(0xFF0E0F16), RoundedCornerShape(22.dp)) else Modifier)
            .clickable(interactionSource = null, indication = null, onClickLabel = "Animasyonu geç", onClick = onSkip)
            .semantics { contentDescription = if (answered) topic?.label ?: "" else "Rick düşünüyor" },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width; val h = size.height
            val full = height.toPx()
            val r = full * (if (topic != null) 0.225f else 0.21f) * (if (topic != null) mix(1f, small / height, if (answered) ease(leave.value, 0f, 1f) else 0f) else 1f)
            val c = Offset(w / 2, h / 2)
            val inn = ease(t, 0.05f, 0.75f); val open = ease(t, 0.95f, 2.0f); val gather = if (topic != null && ball != null) ease(t, 2.3f, 3.7f) else 0f
            val solid = ease(gather, 0.55f, 1f)
            val beat = exp(-((t - 0.78f) * 5f).pow(2)) + 0.8f * exp(-((t - 1.05f) * 6f).pow(2))
            val out = if (topic == null) leave.value else 0f
            val fade = 1f - ease(out, 0.25f, 1f)
            // The dark round the light, so it reads on every background.
            drawCircle(radial(0f to JarvisColors.Cyan.copy(alpha = (0.16f + 0.2f * beat) * (1f - 0.7f * solid) * fade), 1f to Color.Transparent, center = c, radius = r * 2.6f), r * 2.6f, c)
            val shown = min(1f, t * 4f)
            stars(batches, c, r * (1f + 1.6f * ease(out, 0f, 1f)), t, open, gather, (0.25f + 0.75f * open) * shown * fade * (1f - 0.9f * solid))
            // The core opens but its heart keeps burning in the middle of the galaxy.
            plasma(core, c, r * 2.35f * (1f + 0.07f * beat) * mix(1f, 0.62f, open) * (1f + 0.9f * ease(out, 0f, 0.6f)), t, shown * mix(1f, 0.72f, open) * (1f - ease(gather, 0f, 0.7f)) * (1f - ease(out, 0f, 0.6f)))
            if (topic != null && ball != null && solid > 0f) {
                val k = ease(t, 3.4f, 4.6f)
                moons(topic, c, r, t, k, front = false)
                if (topic == SkyTopic.SATURN) saturnRings(c, r * 0.72f, solid, near = false)
                ball.draw(this, c, if (topic == SkyTopic.SATURN) r * 0.72f else r, t * 0.045f + 0.2f, topic.tilt(), solid, topic.glow(), own = topic == SkyTopic.SUN)
                if (topic == SkyTopic.SATURN) saturnRings(c, r * 0.72f, solid, near = true)
                moons(topic, c, r, t, k, front = true)
                moonNames(m, topic, c, r, t, k)
            }
            // The galaxy fades out at the stage's upper and lower edge.
            val edge = if (light) Color(0xFF0E0F16) else ground; val soft = 26 * density
            drawRect(Brush.verticalGradient(listOf(edge, edge.copy(alpha = 0f)), 0f, soft), size = Size(w, soft))
            drawRect(Brush.verticalGradient(listOf(edge.copy(alpha = 0f), edge), h - soft, h), Offset(0f, h - soft), Size(w, soft))
            // The question itself, on its way from the bubble into the core.
            if (inn < 1f && !answered) {
                val l = m.measure(question.replace('\n', ' '), TextStyle(color = Color.White, fontSize = 13.sp), overflow = TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = (w * 0.62f).toInt().coerceAtLeast(1)))
                val k = 1f - 0.94f * ease(inn, 0.2f, 1f)
                val at = Offset(mix(w * 0.72f, c.x, inn), mix(density * 14, c.y, inn * inn))
                withTransform({ translate(at.x, at.y); scale(k, k, Offset.Zero); rotate(-7f * inn, Offset.Zero) }) {
                    val pw = l.size.width + density * 26; val ph = l.size.height + density * 16
                    drawRoundRect(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.22f), JarvisColors.Cyan.copy(alpha = 0.20f))), Offset(-pw / 2, -ph / 2), Size(pw, ph), CornerRadius(ph / 2), alpha = 1f - inn * 0.6f)
                    drawRoundRect(Color.White.copy(alpha = 0.55f * (1f - inn)), Offset(-pw / 2, -ph / 2), Size(pw, ph), CornerRadius(ph / 2), style = Stroke(density))
                    drawText(l, topLeft = Offset(-l.size.width / 2f, -l.size.height / 2f), alpha = 1f - inn)
                }
            }
        }
    }
}

/**
 * The first card of an answer comes out of the core (D159): small and tipped back, then flat, with a light running
 * round its edge once.
 */
@Composable
fun BornCard(content: @Composable () -> Unit) {
    val p = remember { Animatable(0f) }
    LaunchedEffect(Unit) { p.animateTo(1f, tween(1_150, easing = LinearEasing)) }
    val accent = JarvisColors.CyanBright; val second = JarvisColors.Violet
    Box(
        Modifier.graphicsLayer {
            val k = overshoot(ease(p.value, 0f, 0.72f))
            alpha = ease(p.value, 0f, 0.35f); scaleX = mix(0.32f, 1f, k); scaleY = mix(0.32f, 1f, k)
            rotationX = mix(62f, 0f, k); translationY = mix(-46f * density, 0f, k); cameraDistance = 9f * density
        }.drawWithContent {
            drawContent()
            val e = p.value
            if (e < 1f) {
                val a = sin(e * PI.toFloat()); val turn = e * 1.15f
                val stops = Array(13) { i -> val x = i / 12f; val d = abs(((x - turn) % 1f + 1.5f) % 1f - 0.5f); x to (if (i % 2 == 0) accent else second).copy(alpha = a * exp(-d * d * 60f)) }
                drawRoundRect(Brush.sweepGradient(*stops), cornerRadius = CornerRadius(16.dp.toPx()), style = Stroke(2.4f * density))
            }
        },
    ) { content() }
}
