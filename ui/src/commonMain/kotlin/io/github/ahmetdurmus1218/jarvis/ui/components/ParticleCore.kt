package io.github.ahmetdurmus1218.jarvis.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import io.github.ahmetdurmus1218.jarvis.core.assistant.Emotion
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Rick's particle core (v1.16): a cloud of light points on a turning sphere that takes the shape of the
 * moment, never anything but points (no drawn face: the user wants the sign's own style kept). It breathes
 * while waiting; ripples with the voice while listening; drifts into a turning band while thinking; pulses
 * with the syllables while speaking. A feeling changes its body, its colour and how its points move:
 * happy, it glows warm, sways and lets sparks rise; laughing, it bounces in bursts of "ha-ha" and throws
 * sparks out; sad, it turns blue, sags into a drop and lets points fall; angry, it bristles red and
 * trembles; surprised, it jumps wide and sends a ring of points out. Asleep it shrinks and dims.
 *
 * Every point has a home on the sphere; the moods move it from there, so any mix of them blends smoothly.
 * The points are drawn in a few batches (by colour and depth), cheap enough for a phone at 60 fps.
 */
class ParticleFeel(
    val happy: Float = 0f,
    val joy: Float = 0f,
    val sad: Float = 0f,
    val angry: Float = 0f,
    val surprised: Float = 0f,
) {
    /** How strongly a feeling shows: the strongest one. */
    val strength: Float get() = max(max(happy, joy), max(max(sad, angry), surprised)).coerceIn(0f, 1f)

    companion object {
        /** The weights for one feeling (the UI animates between them). */
        fun of(e: Emotion): ParticleFeel = when (e) {
            Emotion.HAPPY -> ParticleFeel(happy = 1f)
            Emotion.JOY -> ParticleFeel(joy = 1f)
            Emotion.SAD -> ParticleFeel(sad = 1f)
            Emotion.ANGRY -> ParticleFeel(angry = 1f)
            Emotion.SURPRISED -> ParticleFeel(surprised = 1f)
            Emotion.NONE -> ParticleFeel()
        }
    }
}

/** What the core is doing, 0…1 each; [voice] is the microphone or the syllables right now. */
class ParticleState(
    val t: Float,
    val listen: Float,
    val speak: Float,
    val think: Float,
    val asleep: Float,
    val voice: Float,
    val gaze: Offset,
    val accent: Color,
    val feel: ParticleFeel,
)

/** The fixed cloud: positions, colour classes and phases, the same on every start (seeded). */
object ParticleCloud {
    const val COUNT = 2200

    val x = FloatArray(COUNT)
    val y = FloatArray(COUNT)
    val z = FloatArray(COUNT)
    /** 0 white, 1 accent, 2 second colour. */
    val tone = IntArray(COUNT)
    val phase = FloatArray(COUNT)
    /** A few points are larger, so the cloud reads as lights of many sizes. */
    val big = BooleanArray(COUNT)

    init {
        val r = Random(1218)
        val golden = PI.toFloat() * (3f - sqrt(5f))
        for (i in 0 until COUNT) {
            // Fibonacci sphere, most points on a thin shell (a bright rim like a real cloud), some inside.
            val fy = 1f - 2f * (i + 0.5f) / COUNT
            val ring = sqrt(1f - fy * fy)
            val th = i * golden
            val depth = if (r.nextFloat() < 0.8f) 0.9f + 0.1f * r.nextFloat() else 0.35f + 0.55f * r.nextFloat()
            x[i] = cos(th) * ring * depth
            y[i] = fy * depth
            z[i] = sin(th) * ring * depth
            // Mostly white; the accent gathers in a patch on one side (it turns with the sphere), a few
            // accent points elsewhere, and a sprinkle of the second colour.
            val patch = (x[i] * 0.62f + y[i] * 0.12f + z[i] * 0.77f) / depth
            val c = r.nextFloat()
            tone[i] = when {
                c < 0.035f -> 2
                patch > 0.5f && r.nextFloat() < (patch - 0.5f) * 2.2f -> 1
                c < 0.085f -> 1
                else -> 0
            }
            big[i] = r.nextFloat() < if (tone[i] == 1) 0.35f else 0.12f
            phase[i] = r.nextFloat()
        }
    }
}

private val WHITE = Color(0xFFF4F6FF)
private val WARM = Color(0xFFFFC65C)
private val SAD_BLUE = Color(0xFF4F7DFF)
private val ANGRY_RED = Color(0xFFFF3B3B)
private val SURPRISE_VIOLET = Color(0xFFB98CFF)
private val NIGHT = Color(0xFF101826)

/** One frame of the core into [size]. */
fun DrawScope.drawParticleCore(s: ParticleState) {
    val w = size.minDimension
    val f = s.feel
    val tau = 2f * PI.toFloat()
    val c = center + Offset(s.gaze.x * w * 0.03f, s.gaze.y * w * 0.03f)

    // The colour of the moment: the mode's accent, warmed by joy, cooled by sadness, reddened by anger.
    var tint = s.accent
    tint = lerp(tint, WARM, max(f.happy * 0.7f, f.joy))
    tint = lerp(tint, SAD_BLUE, f.sad)
    tint = lerp(tint, ANGRY_RED, f.angry)
    tint = lerp(tint, SURPRISE_VIOLET, f.surprised * 0.8f)
    tint = lerp(tint, NIGHT, 0.6f * s.asleep)
    val second = lerp(lerp(Color(0xFF4D5BFF), ANGRY_RED, f.angry * 0.5f), NIGHT, 0.6f * s.asleep)
    val white = lerp(lerp(WHITE, SAD_BLUE, f.sad * 0.35f), NIGHT, 0.55f * s.asleep)

    // Shape of the whole: breathing, laughing bounce, surprise burst, sleepy shrink.
    val breath = sin(s.t * tau / (if (s.asleep > 0.5f) 5.5f else 3.6f))
    val laugh = abs(sin(s.t * tau * 2.2f))
    val burst = f.surprised * (0.18f + 0.06f * sin(s.t * tau * 0.7f))
    val scale = (1f + 0.025f * breath + 0.09f * s.listen + burst + 0.06f * s.speak * s.voice) * (1f - 0.25f * s.asleep)
    val r = w * 0.33f * scale
    val stretchX = 1f + 0.07f * f.joy * laugh + 0.06f * f.sad
    val stretchY = 1f - 0.09f * f.joy * laugh + 0.02f * f.sad
    val bounce = -f.joy * laugh * w * 0.03f - f.happy * abs(sin(s.t * tau * 0.9f)) * w * 0.012f + f.sad * w * 0.025f + s.asleep * w * 0.03f
    val center = c + Offset(0f, bounce)

    // Glow behind, never past the core's own square (a cut glow shows as a box).
    val glow = min(r * (1.7f + 0.3f * s.listen * s.voice + 0.2f * f.surprised), w * 0.5f - abs(bounce))
    drawCircle(
        io.github.ahmetdurmus1218.jarvis.ui.components.safeRadialGradient(listOf(tint.copy(alpha = 0.035f + 0.12f * s.voice + 0.1f * f.strength - 0.05f * s.asleep), Color.Transparent), center, glow),
        glow, center,
    )

    // Turning: slow at rest, faster thinking or angry, slower sad or asleep.
    val spin = s.t * (0.32f + 0.9f * s.think + 0.8f * f.angry - 0.2f * f.sad) * (1f - 0.7f * s.asleep)
    val cs = cos(spin)
    val sn = sin(spin)
    val tilt = 0.32f + 0.1f * sin(s.t * 0.21f)
    val ct = cos(tilt)
    val st = sin(tilt)
    val n = ParticleCloud.COUNT
    // A feeling also gathers its colour on the side facing the user, like a heart showing through.
    val heart = f.strength * (1f - s.asleep)

    // Batches: 3 colours x 4 depth bands; the points that leave the sphere (sparks, tears, the ring)
    // in 3 fading steps.
    val batches = Array(24) { ArrayList<Offset>(n / 12) }
    val loose = Array(3) { ArrayList<Offset>(48) }
    val rnd = Random((s.t * 30f).toInt())
    val limit = w * 0.48f
    fun looseAt(p: Offset, fade: Float) {
        val dx = p.x - c.x; val dy = p.y - c.y
        if (dx * dx + dy * dy > limit * limit) return
        loose[min(2, (fade * 3f).toInt())] += p
    }

    for (i in 0 until n) {
        var px = ParticleCloud.x[i]
        var py = ParticleCloud.y[i]
        var pz = ParticleCloud.z[i]
        val ph = ParticleCloud.phase[i]
        // Thinking: the cloud flattens into a turning band, the poles flow around faster.
        if (s.think > 0f) {
            val swirl = s.think * (1.2f * py) * sin(s.t * 0.9f)
            val c2 = cos(swirl); val s2 = sin(swirl)
            val nx = px * c2 - pz * s2
            pz = px * s2 + pz * c2
            px = nx
            py *= 1f - 0.45f * s.think
        }
        // Turn around the vertical axis, then tilt toward the viewer.
        val rx = px * cs - pz * sn
        val rz0 = px * sn + pz * cs
        val ry = py * ct - rz0 * st
        val rz = py * st + rz0 * ct
        // How far out: ripples with the voice, spikes when angry, a breath of its own for each point.
        var d = 1f + 0.015f * sin(s.t * 2.1f + ph * tau)
        d += 0.1f * s.listen * s.voice * sin(ry * 9f - s.t * 9f)
        d += 0.08f * s.speak * s.voice * sin(ry * 7f + rx * 3f - s.t * 11f)
        // Laughing: the shell swells with every "ha".
        d += 0.07f * f.joy * laugh * (0.6f + 0.4f * ph)
        if (f.angry > 0f) {
            val spike = max(0f, sin(px * 7f + s.t * 3f) * sin(py * 6f + 1.3f) * sin(pz * 7f - s.t * 2f)).pow(2)
            d += f.angry * (0.55f * spike + 0.03f * (rnd.nextFloat() - 0.5f))
        }
        val sx = rx * d * stretchX
        var sy = ry * d * stretchY
        // Sad: the lower half sags into a drop.
        if (f.sad > 0f && sy > 0f) sy += f.sad * 0.28f * sy * sy
        val depth = ((rz + 1f) / 2f).coerceIn(0f, 1f)
        val at = Offset(center.x + sx * r, center.y + sy * r)

        // Points that leave the sphere for a moment: each feeling its own way.
        if (ph < 0.045f && f.strength > 0.05f) {
            val life = (s.t * 0.45f + ph * 61f) % 1f
            val dir = Offset(rx, ry)
            // Happy: sparks rise from the top half.
            if (f.happy > 0.2f && ry < 0.2f) looseAt(Offset(at.x, at.y - life * r * 0.45f), life)
            // Laughing: sparks fly straight out.
            if (f.joy > 0.2f) looseAt(at + dir * (life * r * 0.5f), life)
            // Sad: points fall from the bottom like tears.
            if (f.sad > 0.3f && ry > 0f) looseAt(Offset(center.x + rx * r * 0.45f, center.y + r * (0.95f + 0.2f * f.sad) + life * r * 0.3f), life)
            // Surprised: a ring of points goes out.
            if (f.surprised > 0.2f) looseAt(center + dir * (r * (1f + life * 0.35f)), life)
        }
        val tone = if (heart > 0.05f && rz > 0.15f && ph < 0.75f * heart * rz) 1 else ParticleCloud.tone[i]
        val band = min(3, (depth * 4f).toInt())
        batches[(if (ParticleCloud.big[i]) 12 else 0) + tone * 4 + band] += at
    }

    val unit = w * 0.0042f
    for (size in 0..1) for (tone in 0..2) {
        val base = when (tone) { 0 -> white; 1 -> tint; else -> second }
        for (band in 0..3) {
            val pts = batches[size * 12 + tone * 4 + band]
            if (pts.isEmpty()) continue
            val a = 0.22f + 0.26f * band
            val big = (if (size == 1) 1.7f else 0.75f) * (if (tone == 1) 1.15f else 1f)
            drawPoints(pts, PointMode.Points, base.copy(alpha = a), strokeWidth = unit * big * (0.55f + 0.3f * band), cap = StrokeCap.Round)
        }
    }
    for (k in 0..2) {
        if (loose[k].isEmpty()) continue
        drawPoints(loose[k], PointMode.Points, tint.copy(alpha = (0.85f - 0.28f * k) * f.strength), strokeWidth = unit * 1.1f, cap = StrokeCap.Round)
    }
}
