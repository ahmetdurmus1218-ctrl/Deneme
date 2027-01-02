package io.github.ahmetdurmus1218.jarvis.ui

import kotlin.test.*

class FullCheckTest {
    @Test fun batteryAndThermalLimits() {
        assertNull(FullCheck.limit(DeviceLoad(heat = 2, batteryC = 35.5), 25))
        assertNotNull(FullCheck.limit(DeviceLoad(heat = 3), 80))
        assertNotNull(FullCheck.limit(DeviceLoad(batteryC = 40.0), 80))
        assertNotNull(FullCheck.limit(DeviceLoad(pressure = true), 80))
        assertNotNull(FullCheck.limit(DeviceLoad(), 15))
        assertNull(FullCheck.limit(DeviceLoad(charging = true), 15))
    }

    @Test fun onePieceHasNoFakeThroughput() {
        assertEquals("?", FullCheck.rate(4, 0))
        assertEquals("?", FullCheck.rate(0, 2))
        assertEquals("25.0", FullCheck.rate(50, 2000))
        assertNull(FullCheck.p95(emptyList()))
        assertEquals(19L, FullCheck.p95((20L downTo 1L).toList()))
    }
}
