package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.llm.DeviceProfile
import io.github.ahmetdurmus1218.jarvis.core.llm.ExpertSetting
import io.github.ahmetdurmus1218.jarvis.core.llm.ExpertTuning
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExpertTuningTest {
    private val usual = ExpertTuning.usual(8)

    @Test
    fun theUsualWayIsMeasuredFirstAndLast() {
        val plan = ExpertTuning.plan(8)
        assertEquals(usual, plan.first())
        assertEquals(usual, plan.last())
        assertTrue(ExpertSetting(6) in plan && ExpertSetting(4, false) in plan)
        assertTrue(ExpertTuning.plan(4).none { it.threads > 4 })
    }

    @Test
    fun onlyAClearlyFasterWayIsKept() {
        val six = ExpertSetting(6)
        val close = ExpertTuning.choose(8, listOf(usual to 2.0, six to 2.1, usual to 2.0), 5, "1.33.0")!!
        assertNull(close.setting)
        val clear = ExpertTuning.choose(8, listOf(usual to 2.0, six to 2.6, usual to 2.2), 5, "1.33.0")!!
        assertEquals(six, clear.setting)
        assertEquals(2.1, clear.baseTps, 1e-9)
        assertNull(ExpertTuning.choose(8, listOf(usual to 2.0, six to 9.0), 5, "1.33.0"))
        assertEquals(clear, DeviceProfile.decode(clear.encode()))
    }

    @Test
    fun aSettingThatIsSlowInRealUseIsTakenBack() {
        val kept = DeviceProfile(ExpertSetting(6), baseTps = 2.0, bestTps = 2.6)
        assertFalse(ExpertTuning.shouldRevert(kept, listOf(0.5, 0.5)))
        assertFalse(ExpertTuning.shouldRevert(kept, listOf(0.5, 2.0, 2.4)))
        assertTrue(ExpertTuning.shouldRevert(kept, listOf(2.4, 0.9, 1.0)))
        assertFalse(ExpertTuning.shouldRevert(kept.copy(setting = null), listOf(0.1, 0.1, 0.1)))
    }
}
