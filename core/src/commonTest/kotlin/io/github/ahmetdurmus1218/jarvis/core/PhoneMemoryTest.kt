package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.llm.PhoneMemory
import io.github.ahmetdurmus1218.jarvis.core.llm.PhoneMemory.Kill
import io.github.ahmetdurmus1218.jarvis.core.llm.PhoneMemory.Trim
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PhoneMemoryTest {
    private val gib = 1_073_741_824L
    private val e4b = 3_700_000_000L
    private val b12 = 7_000_000_000L
    private val ram = 14.9 * gib

    @Test
    fun leavingTheScreenIsNotAMemoryWarning() {
        assertEquals(Trim.HIDDEN, PhoneMemory.trim(20))
        assertEquals(Trim.SHORT, PhoneMemory.trim(10))
        assertEquals(Trim.CRITICAL, PhoneMemory.trim(15))
        assertEquals(Trim.BACKGROUND, PhoneMemory.trim(40))
        assertEquals(Trim.BACKGROUND, PhoneMemory.trim(60))
        assertEquals(Trim.CRITICAL, PhoneMemory.trim(80))
        assertEquals(Trim.NONE, PhoneMemory.trim(5))
    }

    @Test
    fun aSmallBrainKeepsItsConversationAndItsSpeed() {
        assertFalse(PhoneMemory.dropSpeedUp(e4b, ram, paused = true, lowNow = true), "reopening it would only read everything again")
        assertTrue(PhoneMemory.speedUpAllowed(e4b, ram, paused = true, lowNow = true, freeAboveLimit = 0))
    }

    @Test
    fun aBigBrainIsSpedUpOnlyWithRealFreeMemory() {
        assertTrue(PhoneMemory.speedUpAllowed(b12, ram, paused = false, lowNow = false, freeAboveLimit = 3 * gib))
        assertFalse(PhoneMemory.speedUpAllowed(b12, ram, paused = false, lowNow = false, freeAboveLimit = 3 * gib - 1))
        assertFalse(PhoneMemory.speedUpAllowed(b12, ram, paused = true, lowNow = false, freeAboveLimit = 8 * gib))
        assertFalse(PhoneMemory.speedUpAllowed(b12, ram, paused = false, lowNow = true, freeAboveLimit = 8 * gib))
        assertTrue(PhoneMemory.dropSpeedUp(b12, ram, paused = false, lowNow = true))
        assertFalse(PhoneMemory.dropSpeedUp(b12, ram, paused = false, lowNow = false))
        // What is dropped is not opened again with the speed-up right away: no endless re-reading.
        for (paused in listOf(true, false)) for (low in listOf(true, false)) for (m in listOf(e4b, b12)) {
            if (PhoneMemory.dropSpeedUp(m, ram, paused, low)) assertFalse(PhoneMemory.speedUpAllowed(m, ram, paused, low, 8 * gib))
        }
    }

    @Test
    fun onlyAMemoryKillInUseCounts() {
        assertEquals(Kill.IN_USE, PhoneMemory.kill(3, null, 100))
        assertEquals(Kill.IN_USE, PhoneMemory.kill(3, null, 125), "the floating Rick is in use")
        assertEquals(Kill.BACKGROUND, PhoneMemory.kill(3, null, 400))
        assertEquals(Kill.IN_USE, PhoneMemory.kill(2, "OOM kill", 100))
        assertEquals(Kill.OTHER, PhoneMemory.kill(2, null, 100))
        assertEquals(Kill.IN_USE, PhoneMemory.kill(13, "MemoryLimiter:AnonSwap", 100), "Android 17.0")
        assertEquals(Kill.IN_USE, PhoneMemory.kill(17, null, 100), "Android 17.2 and later")
        assertEquals(Kill.OTHER, PhoneMemory.kill(10, "stop by user", 100))
    }
}
