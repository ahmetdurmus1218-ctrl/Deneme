package io.github.ahmetdurmus1218.jarvis.core.studio.picture

import io.github.ahmetdurmus1218.jarvis.core.text.Turkish

/**
 * The platform's video model (D76): an English prompt → a short clip, as JPEG frames, or null when it
 * failed. Phone and PC run the same model (Self-Forcing, a 4-step Wan 2.1 1.3B) through
 * stable-diffusion.cpp; the PC makes larger clips on its graphics card.
 */
fun interface VideoMaker {
    suspend fun make(request: VideoRequest, onStage: (VideoStage) -> Unit): VideoClip?
}

data class VideoRequest(val prompt: String, val seed: Long, val seconds: Int)

enum class VideoStage { READING, DRAWING, FINISHING }

/** A finished clip: JPEG frames in order. */
class VideoClip(val frames: List<ByteArray>, val fps: Int, val width: Int, val height: Int) {
    val seconds: Double get() = if (fps > 0) frames.size.toDouble() / fps else 0.0
}

/** Sizes and lengths the video model takes (Wan: a multiple of 16 pixels, 4n+1 frames). */
object VideoSpec {
    /** The model was trained at 16 frames a second. */
    const val FPS = 16

    /** Frames for [seconds] at [fps], as Wan wants them (4n + 1). */
    fun frames(seconds: Int, fps: Int = FPS): Int {
        val raw = (seconds.coerceAtLeast(1) * fps)
        return raw / 4 * 4 + 1
    }

    /** Self-Forcing: 4 steps of "predict the clean video, add fresh noise" (LCM), shift 5, no guidance. */
    const val STEPS = 4
    const val SHIFT = 5.0f
    const val METHOD = "lcm"
    const val CFG = 1.0f

    /** What the model should avoid (Wan's own list, shortened). */
    const val NEGATIVE = "blurry, low quality, static, still picture, distorted, deformed, extra limbs, extra legs, watermark, text, subtitles"

    /** Prompt additions that help a short clip move naturally. */
    fun prompt(english: String): String = "$english, natural motion, realistic, detailed, high quality video"
}

/** When a request is a video and how long (D76). */
object VideoWords {
    fun asksVideo(norm: String): Boolean {
        val n = " $norm "
        return listOf(" video", " videosu", " videoyu", " videosunu", " hareketli ", " animasyon", " klip", " kisa film", " canli goruntu").any { n.contains(it) }
    }

    /** "5 saniyelik", "3 sn": the length asked for, else null. */
    fun seconds(norm: String): Int? {
        val m = Regex("(\\d{1,2})\\s*(saniye|sn\\b|san\\b)").find(norm) ?: return null
        return m.groupValues[1].toIntOrNull()?.coerceIn(1, 10)
    }

    /** The request without the video words, for the picture prompt ("koşan at videosu yap" → "koşan at"). */
    fun subject(request: String): String {
        var s = " " + request.trim() + " "
        for (w in listOf("videosunu", "videosu", "videoyu", "videoda", "video", "hareketli", "animasyonu", "animasyon", "klibi", "klip")) {
            s = s.replace(Regex("(?i)\\s$w(?=[\\s,.!?])"), " ")
        }
        s = s.replace(Regex("(?i)\\b\\d{1,2}\\s*(saniyelik|saniye|sn)\\b"), " ")
        return s.replace(Regex("\\s+"), " ").trim().ifEmpty { request.trim() }
    }

    fun isVideo(request: String): Boolean = asksVideo(Turkish.normalize(request))
}
