package io.github.ahmetdurmus1218.jarvis.core.assistant

import io.github.ahmetdurmus1218.jarvis.core.router.QuickCommandRouter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AskFirstTest {
    private fun cmd(text: String) = QuickCommandRouter.route(text) ?: error("no command for: $text")

    @Test
    fun everyPhoneTaskHasItsKind() {
        assertEquals(AskFirst.Kind.ALARM, AskFirst.kindOf(cmd("yarın sabah 7'ye alarm kur")))
        assertEquals(AskFirst.Kind.ALARM, AskFirst.kindOf(cmd("5 dakikalık zamanlayıcı kur")))
        assertEquals(AskFirst.Kind.SETTINGS, AskFirst.kindOf(cmd("feneri aç")))
    }

    @Test
    fun onlyTheChosenKindsWait() {
        val torch = cmd("feneri aç")
        assertFalse(AskFirst.asks(torch, emptySet()))
        assertTrue(AskFirst.asks(torch, setOf("SETTINGS")))
        assertFalse(AskFirst.asks(torch, setOf("ALARM")))
    }

    @Test
    fun theTimeAndSumsNeverAsk() {
        assertNull(AskFirst.kindOf(cmd("saat kaç")))
        assertNull(AskFirst.kindOf(cmd("12 çarpı 7")))
        assertFalse(AskFirst.asks(cmd("saat kaç"), AskFirst.Kind.entries.map { it.name }.toSet()))
    }

    @Test
    fun theQuestionRepeatsWhatWasAsked() {
        assertEquals("Önce soruyorum: \"feneri aç\" yapayım mı?", AskFirst.question("feneri aç."))
    }
}
