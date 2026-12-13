package io.github.ahmetdurmus1218.jarvis.ui

import io.github.ahmetdurmus1218.jarvis.ui.screens.SleepPolicy
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SleepPolicyTest {
    @Test
    fun noSleepWhileAPictureIsDrawn() {
        // D86: the sleep screen came up during a long drawing; waking loaded speech models next to the
        // picture model and Android closed Rick, losing the picture.
        assertFalse(SleepPolicy.mayStartTimer(sleeping = false, waking = false, wizard = false, downloading = false, drawing = true, afterMin = 5))
        assertFalse(SleepPolicy.mayStartTimer(sleeping = false, waking = false, wizard = false, downloading = true, drawing = false, afterMin = 5))
        assertTrue(SleepPolicy.mayStartTimer(sleeping = false, waking = false, wizard = false, downloading = false, drawing = false, afterMin = 5))
        assertFalse(SleepPolicy.mayStartTimer(sleeping = false, waking = false, wizard = false, downloading = false, drawing = false, afterMin = 0))
    }

    @Test
    fun theGreetingIsOnlyShownWhileDrawing() {
        assertFalse(SleepPolicy.mayGreetAloud(drawing = true))
        assertTrue(SleepPolicy.mayGreetAloud(drawing = false))
    }
}
