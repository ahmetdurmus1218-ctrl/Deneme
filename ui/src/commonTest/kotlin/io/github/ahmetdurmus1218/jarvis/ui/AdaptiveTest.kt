package io.github.ahmetdurmus1218.jarvis.ui

import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.Role
import kotlin.test.*

class AdaptiveTest {
    @Test fun thermalPolicyAndReversal() {
        val cool = DeviceLoad(4200L, false, 0, true, 32.0)
        val hot = cool.copy(heat = 3)
        val pilot = IdlePilot()
        repeat(7) { assertNull(pilot.tick(cool,true,180)) }
        assertEquals(240,pilot.tick(cool,true,180))
        assertEquals(180,pilot.tick(hot,true,240))
        repeat(9) { assertNull(pilot.tick(cool.copy(charging=false),true,180)) }
        assertEquals(0L,hot.idleMs(Settings()))
        assertEquals(30000L,cool.copy(heat=2).idleMs(Settings()))
        assertEquals(180000L,cool.copy(pressure=true).idleMs(Settings(adaptiveIdle=false)))
    }

    @Test fun completeTurnsAndVerbatimInstructions() {
        val h = List(8) { i -> listOf(ChatMessage(Role.USER, if (i == 2) "Unutma: kodum 0315" else "soru"),
            ChatMessage(Role.ASSISTANT, "kısa ".repeat(40))) }.flatten()
        val reduced = compactForExpert(h)
        assertTrue(reduced.size < h.size)
        assertTrue(h[4] in reduced)
        assertEquals(h.takeLast(4),reduced.takeLast(4))
        assertTrue(followUp("Peki neden?"))
        assertFalse(followUp("Hava bugün nasıl?"))
        assertTrue(followUp("Aynı şeyi kısaca yaz"))
        assertTrue(followUp("İkincisi hangisiydi?"))
        assertFalse(followUp("Devamsızlık kaç gün?"))
        // Two capitalised words are a name and are kept; ordinary words are not.
        val named = h.toMutableList().also { it[6] = ChatMessage(Role.USER, "Ayşe Yılmaz aradı") }
        assertEquals(8, compactForExpert(h).size) // the first, the one with a number and the last two
        assertEquals(10, compactForExpert(named).size)
    }

    @Test fun noFalseCreditOrBrokenTitles() {
        assertFalse(ModelCheck.accepts("19 veya 29","29"))
        assertTrue(ModelCheck.accepts("29.","29"))
        assertTrue(ModelCheck.accepts("\"Soğuk\".","soğuk"))
        assertTrue(ModelCheck.accepts("Anne","anneme|anne"))
        assertFalse(ModelCheck.accepts("azalt ya da artır","azalt|azaltmak"))
        val quick = ModelCheck.Result("A", mapOf("hesap" to 3), mapOf("hesap" to 3), listOf(100L, 300L, 200L), listOf(900L), listOf(10.0), 5000L, null, 2000L, 1, 35.0, 1)
        val wrong = ModelCheck.Result("B", mapOf("hesap" to 1), mapOf("hesap" to 3), listOf(10L), listOf(20L), emptyList(), null, null, null, null, null, null)
        val table = ModelCheck.compare(listOf(wrong, quick))
        assertTrue(table.indexOf("A · 3/3") in 0 until table.indexOf("B · 1/3"))
        assertTrue("ilk parça 200 ms" in table)
        assertEquals(listOf("Prof. Dr. Ayşe geldi.", "Yeni haber var."),speechOpening("Prof. Dr. Ayşe geldi. Yeni haber var."))
        assertEquals(1, speechOpening("Bugün 3. gün.").size)
    }
}
