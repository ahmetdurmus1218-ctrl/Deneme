package io.github.ahmetdurmus1218.jarvis.core.vision

import io.github.ahmetdurmus1218.jarvis.core.assistant.Cannot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CodeAskTest {
    @Test
    fun askingForACodeIsRecognized() {
        assertTrue(CodeAsk.wanted("Bu QR kodda ne yazıyor?"))
        assertTrue(CodeAsk.wanted("barkodu oku"))
        assertTrue(CodeAsk.wanted("karekodu okur musun"))
        assertFalse(CodeAsk.wanted("bu ne"))
        assertFalse(CodeAsk.wanted("bunu nasıl tamir ederim"))
    }

    @Test
    fun whatTheCodeHoldsIsToldPlainly() {
        assertEquals("QR kodda şu yazıyor: Masa 12", CodeAsk.answer(listOf(CodeAsk.Code("Masa 12", "QR_CODE"))))
        assertTrue(CodeAsk.answer(listOf(CodeAsk.Code("https://ornek.com/menu", "QR_CODE"))).contains("internete çıkmam"))
        assertTrue(CodeAsk.answer(listOf(CodeAsk.Code("8690000123456", "EAN_13"))).startsWith("Barkodda ürün numarası: 8690000123456"))
        val wifi = CodeAsk.answer(listOf(CodeAsk.Code("WIFI:T:WPA;S:Ev Ağı;P:gizli123;;", "QR_CODE")))
        assertTrue("Ev Ağı" in wifi && "gizli123" !in wifi)
        assertTrue(CodeAsk.answer(listOf(CodeAsk.Code("a", "QR_CODE"), CodeAsk.Code("b", "CODE_128"))).startsWith("2 kod buldum"))
    }

    @Test
    fun noCodeIsAnHonestCannot() {
        assertTrue(Cannot.isCannot(CodeAsk.answer(emptyList())))
        assertTrue(Cannot.isCannot(CodeAsk.NO_READER))
    }
}
