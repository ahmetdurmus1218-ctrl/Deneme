package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopAgent
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Atölye's time limits held against a worst case for the Vivo X300 (MediaTek Dimensity 9500, 12 or 16 GB RAM).
 * These are ASSUMPTIONS, not measurements: nobody has timed Rick on an X300 yet.
 *
 * Sources for the numbers:
 *  - Google's LiteRT-LM Gemma 4 page (Samsung S26 Ultra): E4B decodes 22 tok/s on the GPU and 18 on the CPU,
 *    E2B 52 on the GPU and 47 on the CPU. No MediaTek phone is listed, so the worst case here takes a quarter of
 *    the slowest S26 figure (E4B on the CPU), for a hot phone that throttles.
 *  - The 74 s cold load to the first token is Rick's own slowest logged run on a phone (WorkshopAgent comment).
 */
class X300WorstCaseTest {
    private val worstTokensPerSec = 18.0 / 4 // E4B, CPU, throttled: 4.5 tok/s (assumed)
    private val coldLoadMs = 74_000L // Rick's own slowest first token on a phone
    private val programTokens = 2_500 // a whole small game written in one go

    @Test
    fun aColdLoadIsNotMistakenForASilentModel() {
        assertTrue(WorkshopAgent.STALL_TIMEOUT_MS > coldLoadMs * 3 / 2, "half again over the slowest cold load")
    }

    @Test
    fun aWholeProgramFitsTheHardLimitEvenWhenThrottled() {
        val writingMs = (programTokens / worstTokensPerSec * 1000).toLong() + coldLoadMs
        assertTrue(writingMs < WorkshopAgent.GENERATION_LIMIT_MS, "worst case ${writingMs / 1000} s")
    }

    @Test
    fun theTokensBetweenTwoChunksNeverLookLikeSilence() {
        // Even at 4.5 tok/s a chunk arrives every fraction of a second, far inside the stall window.
        assertTrue(1000.0 / worstTokensPerSec < WorkshopAgent.STALL_TIMEOUT_MS / 100.0)
    }
}
