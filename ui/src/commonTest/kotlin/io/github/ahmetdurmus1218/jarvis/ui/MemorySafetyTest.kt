package io.github.ahmetdurmus1218.jarvis.ui

import io.github.ahmetdurmus1218.jarvis.core.models.Platform
import io.github.ahmetdurmus1218.jarvis.ui.components.MIN_RADIUS
import io.github.ahmetdurmus1218.jarvis.ui.components.safeRadius
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** D128: what made the phone slow or closed Rick. */
class MemorySafetyTest {
    @Test
    fun aGlowNeverGetsARadiusAndroidRejects() {
        // "ending radius must be > 0" closed Rick when a light shrank to nothing.
        assertEquals(MIN_RADIUS, safeRadius(0f))
        assertEquals(MIN_RADIUS, safeRadius(-3f))
        assertEquals(MIN_RADIUS, safeRadius(Float.NaN))
        assertEquals(42f, safeRadius(42f))
        assertEquals(Float.POSITIVE_INFINITY, safeRadius(Float.POSITIVE_INFINITY), "\"fill the shape\" stays")
    }

    @Test
    fun theInnerCouncilIsOffOnThePhoneUnlessTheUserSwitchesItOn() {
        assertFalse(councilDefault(null, Platform.ANDROID))
        assertTrue(councilDefault(null, Platform.DESKTOP))
        assertTrue(councilDefault(true, Platform.ANDROID))
        assertFalse(councilDefault(false, Platform.DESKTOP))
    }
}
