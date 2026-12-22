package io.github.ahmetdurmus1218.jarvis.core.llm

/**
 * How the phone reads Android's memory signals (D142). Plain numbers in, so it is tested without a phone.
 *
 * Android's `onTrimMemory` levels are not one scale: 10 and 15 say memory is short, 20 only says that Rick's window is
 * no longer on screen, 40 and up are about background apps. Since Android 14 the 10, 15 and 80 levels are not sent any
 * more, so real shortness is read from `ActivityManager.MemoryInfo` instead (see `JarvisApplication`).
 */
object PhoneMemory {
    enum class Trim {
        NONE,
        /** Memory is short: nothing new and big should start. */
        SHORT,
        /** Android is about to close apps, Rick included. */
        CRITICAL,
        /** Rick's window left the screen; says nothing about memory. */
        HIDDEN,
        /** Android would like background apps to give memory back. */
        BACKGROUND,
    }

    fun trim(level: Int): Trim = when {
        level < 10 -> Trim.NONE
        level < 15 -> Trim.SHORT
        level < 20 -> Trim.CRITICAL
        level < 40 -> Trim.HIDDEN
        level < 80 -> Trim.BACKGROUND
        else -> Trim.CRITICAL
    }

    /** What Android's record of Rick's last end means for the brain that was in memory. */
    enum class Kill {
        /** Not for lack of memory. */
        OTHER,
        /** For memory, while Rick was only a background app: Android does this to every app; the brain is not to blame. */
        BACKGROUND,
        /** For memory while the user was using Rick (on screen, floating, or working in the notification bar). */
        IN_USE,
    }

    /** [reason], [description] and [importance] as in `ApplicationExitInfo`. */
    fun kill(reason: Int, description: String?, importance: Int): Kill {
        val said = description.orEmpty()
        val memory = reason == REASON_LOW_MEMORY || reason == REASON_MEMORY_LIMITER ||
            (reason == REASON_SIGNALED && said.contains("oom", ignoreCase = true)) ||
            // Android 17 before its own reason code existed.
            (reason == REASON_OTHER && said.contains("MemoryLimiter", ignoreCase = true))
        return when {
            !memory -> Kill.OTHER
            importance > IMPORTANCE_PERCEPTIBLE -> Kill.BACKGROUND
            else -> Kill.IN_USE
        }
    }

    /**
     * May a conversation use the speed-up (multi-token prediction)? A small model always may; one taking more than
     * [SPEED_UP_MAX_SHARE] of the RAM only while there is real free memory and it was not short a moment ago.
     */
    fun speedUpAllowed(modelBytes: Long, ramBytes: Double, paused: Boolean, lowNow: Boolean, freeAboveLimit: Long): Boolean =
        !isBig(modelBytes, ramBytes) || (!paused && !lowNow && freeAboveLimit >= BIG_SPEED_UP_FREE_BYTES)

    /** Must a kept, sped-up conversation be reopened without the speed-up? Never for a small model: it would only read everything again. */
    fun dropSpeedUp(modelBytes: Long, ramBytes: Double, paused: Boolean, lowNow: Boolean): Boolean =
        isBig(modelBytes, ramBytes) && (paused || lowNow)

    fun isBig(modelBytes: Long, ramBytes: Double): Boolean = modelBytes > ramBytes * SPEED_UP_MAX_SHARE

    /** Multi-token prediction for any model up to this share of the phone's RAM (D128). */
    const val SPEED_UP_MAX_SHARE = 0.3

    /** Real free memory above Android's low-memory line needed to speed up a big model (D140). */
    const val BIG_SPEED_UP_FREE_BYTES = 3L * 1_073_741_824L

    const val REASON_SIGNALED = 2
    const val REASON_LOW_MEMORY = 3
    const val REASON_OTHER = 13
    const val REASON_MEMORY_LIMITER = 17
    const val IMPORTANCE_PERCEPTIBLE = 230
}
