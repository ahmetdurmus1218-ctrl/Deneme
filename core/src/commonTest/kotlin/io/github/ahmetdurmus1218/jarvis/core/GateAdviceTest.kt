package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.models.GateAdvice
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GateAdviceTest {
    @Test
    fun aChangedCertificateIsSaidInPlainWords() {
        val raw = "Certificate pinning failure!\n  Peer certificate chain:\n    sha256/wIMv=: CN=*.github.com\n  Pinned certificates for github.com:\n    sha256/sLVj="
        val old = GateAdvice.explain(raw, "1.28.0", 12800, "1.29.0", 12900)
        assertTrue(old.startsWith("github.com sitesi") && "1.28.0" in old && "1.29.0" in old && "sha256" !in old, old)
        val same = GateAdvice.explain(raw, "1.29.0", 12900, "1.29.0", 12900)
        assertTrue("indirme durduruldu" in same && "güncelleyin" !in same && "sha256" !in same, same)
    }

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
