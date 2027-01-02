package io.github.ahmetdurmus1218.jarvis.core.llm

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * How the phone's 26B program runs: the processor cores it uses and whether it asks storage for experts ahead of the
 * sum. Neither changes a word of an answer, only how long it takes; the experts used for a word are never changed.
 */
@Serializable
data class ExpertSetting(val threads: Int, val ahead: Boolean = true)

/** What this device measured for its 26B. [setting] null: the program's own way. Speeds are words (tokens) a second. */
@Serializable
data class DeviceProfile(
    val setting: ExpertSetting? = null,
    val baseTps: Double = 0.0,
    val bestTps: Double = 0.0,
    val at: Long = 0,
    val appVersion: String = "",
    /** A setting that did not hold in real use was taken back: nothing is tried again until a reset or a new version. */
    val reverted: Boolean = false,
) {
    fun encode(): String = json.encodeToString(serializer(), this)

    /** The plain sentence for the settings screen. */
    fun describe(): String = when {
        reverted -> "Denenen ayar günlük kullanımda yavaş kaldı ya da hata verdi; normal ayara dönüldü."
        setting == null && baseTps > 0 -> "Ölçüldü (${one(baseTps)} kelime/sn): normal ayar en iyisi."
        setting != null -> "${setting.threads} çekirdek, önden okuma ${if (setting.ahead) "açık" else "kapalı"}: " +
            "${one(baseTps)} → ${one(bestTps)} kelime/sn."
        else -> "Henüz ölçülmedi."
    }

    private fun one(v: Double) = (v * 10).toLong() / 10.0

    companion object {
        const val FILE = "device-profile.json"
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        fun decode(text: String?): DeviceProfile? = text?.let { runCatching { json.decodeFromString(serializer(), it) }.getOrNull() }
    }
}

object ExpertTuning {
    /** A new setting is kept only when it writes at least this much faster than the program's own way. */
    const val WORTH_IT = 1.1

    /** Taken back when real answers fall below this share of what the program's own way measured. */
    const val TOO_SLOW = 0.7
    const val ANSWERS_TO_JUDGE = 3

    /** The program's own way on a device with [cores] processors (as brain.cpp starts). */
    fun usual(cores: Int) = ExpertSetting(minOf(4, cores).coerceAtLeast(1), true)

    /**
     * The order of the runs: the usual way first and last, so that a phone that warms up (or a memory that fills)
     * does not make whatever came later look worse or better than it is.
     */
    fun plan(cores: Int): List<ExpertSetting> {
        val usual = usual(cores)
        val others = listOf(ExpertSetting(2), ExpertSetting(3), ExpertSetting(6), ExpertSetting(usual.threads, ahead = false))
            .filter { it.threads <= cores && it != usual }
        return listOf(usual) + others + usual
    }

    /** [runs]: the measured speed of each planned run, in plan order. Null when the usual way was not measured twice. */
    fun choose(cores: Int, runs: List<Pair<ExpertSetting, Double>>, now: Long, appVersion: String): DeviceProfile? {
        val usual = usual(cores)
        val base = runs.filter { it.first == usual }.map { it.second }
        if (base.size < 2) return null
        val baseTps = base.average()
        if (baseTps <= 0) return null
        val best = runs.filter { it.first != usual }.maxByOrNull { it.second }
        val keep = best?.takeIf { it.second >= baseTps * WORTH_IT }
        return DeviceProfile(keep?.first, baseTps, keep?.second ?: baseTps, now, appVersion)
    }

    /** True when [answers] (speeds of real answers since the tuning, newest last) say the setting should go. */
    fun shouldRevert(profile: DeviceProfile, answers: List<Double>): Boolean {
        if (profile.setting == null || answers.size < ANSWERS_TO_JUDGE) return false
        val last = answers.takeLast(ANSWERS_TO_JUDGE).sorted()
        return last[last.size / 2] < profile.baseTps * TOO_SLOW
    }
}
