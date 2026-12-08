package io.github.ahmetdurmus1218.jarvis.core.assistant

import kotlin.math.roundToInt

/**
 * How fast the last answers came, measured on this device (nothing leaves it): how long the user waited
 * for the first word, how long the whole answer took, how many model calls it needed. Shown in Settings
 * so a slow phone or PC can be reported with real numbers instead of "it feels slow".
 */
data class SpeedSample(
    val engine: String,
    /** From the question to the first spoken sentence (what the user feels as the wait). */
    val firstSceneMs: Long?,
    /** From the question to the model's first token. */
    val firstTokenMs: Long,
    val totalMs: Long,
    /** Characters the model wrote in all rounds. */
    val chars: Int,
    /** Model calls for this answer (tool rounds and a JSON repair add one each). */
    val calls: Int,
) {
    /** One line for the screen, e.g. "Gemma 4 E4B · GPU · ilk cümle 3,2 sn · tamamı 7,9 sn · 2 çağrı · 41 harf/sn". */
    fun line(): String = buildString {
        append(engine)
        firstSceneMs?.let { append(" · ilk cümle ").append(sec(it)) } ?: append(" · ilk kelime ").append(sec(firstTokenMs))
        append(" · tamamı ").append(sec(totalMs))
        if (calls > 1) append(" · $calls çağrı")
        val writing = totalMs - firstTokenMs
        if (writing > 0 && chars > 0) append(" · ").append((chars * 1000.0 / writing).roundToInt()).append(" harf/sn")
    }

    private fun sec(ms: Long): String {
        val tenths = (ms + 50) / 100
        return "${tenths / 10},${tenths % 10} sn"
    }
}

class SpeedLog(private val max: Int = 10) {
    private val samples = ArrayDeque<SpeedSample>()

    fun record(s: SpeedSample) {
        samples.addLast(s)
        while (samples.size > max) samples.removeFirst()
    }

    /** Newest first. */
    fun recent(): List<SpeedSample> = samples.reversed()
}
