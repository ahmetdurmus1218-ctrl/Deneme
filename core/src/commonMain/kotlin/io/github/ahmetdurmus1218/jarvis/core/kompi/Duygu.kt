package io.github.ahmetdurmus1218.jarvis.core.kompi

import kotlin.math.exp
import kotlin.math.ln

/** The mood that shows: chosen from the numbers in [Duygu]. */
enum class Mood { STANDART, MUTLU, NESELI, UZGUN, KIRGIN, SASKIN }

/**
 * Compishco's DUYGU_ame: a few numbers that change with what is said and fade with time ("all DUYGU
 * levels change in the time dimension… harsh words can anger the machine, constructive words soften it").
 * Valence −1 (sad) … +1 (glad), arousal 0 … 1, hurt 0 … 1. Fixed size: three floats and a clock.
 */
class Duygu(private val halfLifeMinutes: Double = 45.0) {
    var valence = 0.1f; private set
    var arousal = 0.2f; private set
    var hurt = 0f; private set
    private var lastAt = Long.MIN_VALUE

    /** Fades every number toward rest for the time since the last event. */
    fun settle(now: Long) {
        if (lastAt != Long.MIN_VALUE && now > lastAt) {
            val k = exp(-ln(2.0) * (now - lastAt) / 60_000.0 / halfLifeMinutes).toFloat()
            valence = REST_VALENCE + (valence - REST_VALENCE) * k
            arousal = REST_AROUSAL + (arousal - REST_AROUSAL) * k
            hurt *= k
        }
        lastAt = now
    }

    fun feel(intent: Intent, loud: Boolean, now: Long) {
        settle(now)
        // Every turn calms a little: surprise and agitation do not outlive a few exchanges.
        arousal = REST_AROUSAL + (arousal - REST_AROUSAL) * 0.7f
        when (intent) {
            Intent.TESEKKUR -> { valence += 0.3f; hurt -= 0.15f }
            Intent.OVGU -> { valence += 0.4f; arousal += 0.2f; hurt -= 0.2f }
            Intent.SELAM -> valence += 0.1f
            Intent.HAKARET -> { valence -= 0.5f; hurt += 0.5f; arousal += 0.3f }
            Intent.OZUR -> { hurt -= 0.6f; valence += 0.2f }
            Intent.GULME -> if (hurt > 0.2f) hurt += 0.2f else { valence += 0.15f; arousal += 0.1f }
            // Empathy: the user's good news lifts Rick a little, bad news makes him a little sad with them.
            Intent.HIS_IYI -> { valence += 0.25f; arousal += 0.1f }
            Intent.HIS_KOTU -> valence -= 0.15f
            else -> {}
        }
        if (loud) { valence -= 0.2f; hurt += 0.35f; arousal += 0.3f }
        valence = valence.coerceIn(-1f, 1f); arousal = arousal.coerceIn(0f, 1f); hurt = hurt.coerceIn(0f, 1f)
    }

    /** A small push from outside a conversation (the phone–PC link, D58): glad, excited or hurt a little. */
    fun nudge(dValence: Float, dArousal: Float, dHurt: Float, now: Long) {
        settle(now)
        valence = (valence + dValence).coerceIn(-1f, 1f)
        arousal = (arousal + dArousal).coerceIn(0f, 1f)
        hurt = (hurt + dHurt).coerceIn(0f, 1f)
    }

    /** Surprise: something new and big was learned. */
    fun surprise(now: Long) { settle(now); arousal = (arousal + 0.3f).coerceAtMost(1f) }

    val mood: Mood get() = when {
        hurt >= 0.45f -> Mood.KIRGIN
        valence <= -0.35f -> Mood.UZGUN
        arousal >= 0.7f && valence > -0.1f && valence < 0.5f -> Mood.SASKIN
        valence >= 0.55f -> Mood.NESELI
        valence >= 0.25f -> Mood.MUTLU
        else -> Mood.STANDART
    }

    fun snapshot(): FloatArray = floatArrayOf(valence, arousal, hurt)
    fun restore(a: FloatArray) { valence = a[0]; arousal = a[1]; hurt = a[2] }

    companion object {
        const val REST_VALENCE = 0.1f
        const val REST_AROUSAL = 0.2f
    }
}
