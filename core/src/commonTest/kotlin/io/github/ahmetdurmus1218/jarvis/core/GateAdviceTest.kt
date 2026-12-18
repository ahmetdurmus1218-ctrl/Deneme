package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.models.GateAdvice
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GateAdviceTest {
    @Test
    fun anOlderGateRefusingANewItemSaysToUpdateTheGate() {
        val m = GateAdvice.explain("Kilit dosyasında olmayan öğe reddedildi", "1.26.1", 12601, "1.26.4", 12604)
        assertTrue("Rick Kapı eski sürüm (1.26.1)" in m && "(1.26.4)" in m)
    }

    @Test
    fun otherErrorsAndASameVersionGateStayAsTheyAre() {
        assertEquals("Bağlantı koptu", GateAdvice.explain("Bağlantı koptu", "1.26.1", 12601, "1.26.4", 12604))
        assertEquals("Kilit dosyasında olmayan öğe reddedildi", GateAdvice.explain("Kilit dosyasında olmayan öğe reddedildi", "1.26.4", 12604, "1.26.4", 12604))
    }
}
