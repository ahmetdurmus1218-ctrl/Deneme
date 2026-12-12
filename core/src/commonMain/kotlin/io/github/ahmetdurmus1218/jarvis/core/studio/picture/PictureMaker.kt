package io.github.ahmetdurmus1218.jarvis.core.studio.picture

/** The platform's picture model (D69): an English prompt → a JPEG, or null when it failed. */
fun interface PictureMaker {
    suspend fun make(prompt: String, seed: Long, onProgress: (PictureProgress) -> Unit): ByteArray?
}

/**
 * Where a picture is (D82). A picture can take minutes on a phone, so the screen shows the step, the time
 * left and a first look instead of a spinner that seems stuck.
 */
class PictureProgress(
    val stage: PicturePipeline.Stage,
    /** Steps done and in all; 0 of 0 when the engine does not count them. For LOADING: parts of the model read. */
    val step: Int = 0,
    val steps: Int = 0,
    /** Seconds still needed at the pace so far; null while unknown. */
    val secondsLeft: Int? = null,
    /** A rough JPEG of the picture so far (made from the half-drawn latents), when the engine gives one. */
    val preview: ByteArray? = null,
) {
    /** What the Studio shows under the canvas. */
    fun text(): String = when (stage) {
        PicturePipeline.Stage.LOADING -> if (steps > 0) "Resim modelini açıyorum · %${(step * 100L / steps).coerceIn(0, 100)}" else "Resim modelini açıyorum…"
        PicturePipeline.Stage.READING -> "İsteğinizi okuyorum…"
        PicturePipeline.Stage.DRAWING -> buildString {
            append("Resmi çiziyorum")
            if (steps > 1) append(" · adım ${step.coerceIn(0, steps)}/$steps")
            secondsLeft?.let { append(" · ").append(left(it)).append(" kaldı") }
            if (steps <= 1 && secondsLeft == null) append("…")
        }
        PicturePipeline.Stage.FINISHING -> "Son rötuşlar…"
    }

    companion object {
        /** "~40 sn", "~3 dk". */
        fun left(seconds: Int): String = when {
            seconds < 60 -> "~${maxOf(5, (seconds + 4) / 5 * 5)} sn"
            else -> "~${(seconds + 30) / 60} dk"
        }

        /** Seconds left after [done] of [total] steps took [elapsedMs]; null before the first step. */
        fun estimate(done: Int, total: Int, elapsedMs: Long): Int? =
            if (done <= 0 || total <= 0 || done >= total) null else ((elapsedMs / done) * (total - done) / 1000).toInt()
    }
}
