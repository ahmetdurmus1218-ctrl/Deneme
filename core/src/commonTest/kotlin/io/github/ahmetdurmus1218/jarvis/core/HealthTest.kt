package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.health.Health
import io.github.ahmetdurmus1218.jarvis.core.health.LabReport
import io.github.ahmetdurmus1218.jarvis.core.health.LabStatus
import io.github.ahmetdurmus1218.jarvis.core.health.LabText
import io.github.ahmetdurmus1218.jarvis.core.router.Route
import io.github.ahmetdurmus1218.jarvis.core.router.Router
import io.github.ahmetdurmus1218.jarvis.core.scene.GorselTip
import io.github.ahmetdurmus1218.jarvis.core.verify.Verifier
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HealthTest {

    private val report = """
        T.C. SAĞLIK BAKANLIĞI — BİYOKİMYA LABORATUVARI
        Hasta Adı: ÖRNEK KİŞİ        Protokol No: 2025-118734
        Doğum Tarihi: 01-05-1980     Tel: 0212-555 12 34
        Numune Tarihi: 12.03.2025 08:41
        Test Adı                Sonuç    Birim      Referans Aralığı
        HEMOGLOBİN (HGB)        11,2     g/dL       12 - 15,5        L
        Lökosit (WBC)           7,4      10³/µL     4 - 10
        TROMBOSİT (PLT)         245      10^3/uL    150 - 400
        Açlık Kan Şekeri        132      mg/dL      74 - 106         H
        HbA1c                   6,1      %          4 - 5,6
        Kreatinin               0,82     mg/dL      0,51 - 0,95
        ALT (SGPT)              18       U/L        0 - 33
        LDL Kolesterol          165      mg/dL      <130
        HDL Kolesterol          52       mg/dL      >40
        TSH: 5,8 µIU/mL (0,27-4,2)
        Ferritin                8        ng/mL      [13 - 150]
        Vitamin B12             180      pg/mL      197 - 771
        25-OH Vitamin D         18,4     ng/mL      30 - 100
        Potasyum                4,2      mmol/L     3,5 - 5,1
        MCHC                    33,1     g/dL       32 - 36
        Sayfa 1 / 2
    """.trimIndent()

    @Test
    fun readsEveryResultOfAReport() {
        val v = LabReport.parse(report).associateBy { it.key ?: it.name }
        assertEquals(15, v.size, v.keys.toString())
        assertEquals("11,2", v["hgb"]!!.value)
        assertEquals("g/dL", v["hgb"]!!.unit)
        assertEquals("12", v["hgb"]!!.low)
        assertEquals("15,5", v["hgb"]!!.high)
        assertEquals(LabStatus.LOW, v["hgb"]!!.status)
        assertEquals(LabStatus.NORMAL, v["wbc"]!!.status)
        assertEquals(LabStatus.HIGH, v["glu"]!!.status)
        assertEquals(LabStatus.HIGH, v["a1c"]!!.status)
        assertEquals(LabStatus.NORMAL, v["crea"]!!.status)
        assertEquals("130", v["ldl"]!!.high)
        assertEquals(LabStatus.HIGH, v["ldl"]!!.status)
        assertEquals("40", v["hdl"]!!.low)
        assertEquals(LabStatus.NORMAL, v["hdl"]!!.status)
        assertEquals("5,8", v["tsh"]!!.value)
        assertEquals("0,27", v["tsh"]!!.low)
        assertEquals(LabStatus.HIGH, v["tsh"]!!.status)
        assertEquals(LabStatus.LOW, v["ferr"]!!.status)
        assertEquals(LabStatus.LOW, v["b12"]!!.status)
        assertEquals("18,4", v["vitd"]!!.value)
        assertEquals(LabStatus.LOW, v["vitd"]!!.status)
        // A test Rick does not know is still read, because its line has a range.
        assertEquals(LabStatus.NORMAL, v["MCHC"]!!.status)
        // Dates, phone numbers, page numbers and the protocol number are not results.
        assertTrue(v.values.none { it.critical })
        assertTrue(v.keys.none { it.contains("Tarih", true) || it.contains("Tel") || it.contains("Sayfa") || it.contains("Protokol") })
    }

    @Test
    fun numbersInEitherNotation() {
        assertEquals(11.2, LabText.parse("11,2"))
        assertEquals(1234.5, LabText.parse("1.234,5"))
        assertEquals(250000.0, LabText.fit("250.000", 150000.0, 400000.0))
        assertEquals(1.25, LabText.fit("1.250", 0.6, 1.2))
        assertEquals(4500.0, LabText.fit("4.500", 4000.0, 10000.0))
    }

    @Test
    fun emergencyLevelsOnlyWhenTheScaleIsSure() {
        val k = LabReport.parseLine("Potasyum 6,8 mmol/L 3,5 - 5,1")!!
        assertTrue(k.critical)
        val glu = LabReport.parseLine("Glukoz 32 mg/dL 70-100")!!
        assertTrue(glu.critical)
        // Glucose in mmol/L: 9 is high, but the mg/dL emergency levels must not be applied to it.
        val mmol = LabReport.parseLine("Glukoz 9,0 mmol/L 3,9 - 5,6")!!
        assertEquals(LabStatus.HIGH, mmol.status)
        assertFalse(mmol.critical)
        val trop = LabReport.parseLine("hs Troponin I 87 ng/L 0 - 19,8")!!
        assertTrue(trop.critical)
    }

    @Test
    fun generalRangeWhenTheReportHasNone() {
        val v = LabReport.parseLine("Hemoglobin 9,8 g/dL")!!
        assertTrue(v.generalRange)
        assertEquals(LabStatus.LOW, v.status)
        // An unknown unit: no general range, the status stays unknown.
        val u = LabReport.parseLine("Hemoglobin 98 g/L")!!
        assertEquals(LabStatus.UNKNOWN, u.status)
    }

    @Test
    fun valuesTypedInTheChat() {
        val v = Health.spokenResults("hemoglobinim 11,2, ferritin 8 ve b12 180 çıktı")
        assertNotNull(v)
        assertEquals(listOf("hgb", "ferr", "b12"), v.map { it.key })
        assertTrue(v.all { it.generalRange })
        assertNull(Health.spokenResults("saat 11,2 de geldim"))
        assertNull(Health.spokenResults("Atatürk 1881 yılında doğdu"))
    }

    @Test
    fun explanationShowsAndSaysOnlyWhatIsInTheReport() {
        val values = LabReport.parse(report)
        val reply = Health.explain(values, "tahlil.pdf")
        val verified = reply.sahneler.map { Verifier.verifyScene(it, listOf(report), false) }
        assertTrue(verified.none { it.downgraded }, verified.toString())
        val overview = reply.sahneler.first { it.gorsel?.tip == GorselTip.OLCUM }
        assertEquals(14, overview.gorsel!!.olcumler!!.size)
        // Out-of-range values come first.
        assertEquals("dusuk", overview.gorsel!!.olcumler!!.first().durum)
        assertTrue(reply.sahneler.any { it.ses.startsWith("Hemoglobin 11,2, aralığın altında.") })
        assertTrue(reply.detay!!.contains("teşhis ya da tedavi değildir"))
        // A drawn value that is not in the source is dropped.
        val forged = overview.copy(gorsel = overview.gorsel!!.copy(olcumler = overview.gorsel!!.olcumler!! + overview.gorsel!!.olcumler!!.first().copy(deger = "99,9")))
        val checked = Verifier.verifyScene(forged, listOf(report), false)
        assertTrue(checked.downgraded)
        assertEquals(14, checked.sahne.gorsel!!.olcumler!!.size)
    }

    @Test
    fun criticalValueComesFirstWith112() {
        val values = LabReport.parse("Potasyum 6,9 mmol/L 3,5-5,1\nSodyum 139 mmol/L 136-145")
        val reply = Health.explain(values, "x")
        assertTrue(reply.sahneler.first().ses.contains("112"))
    }

    @Test
    fun healthQuestionsGoToTheBooks() {
        assertTrue(Health.isQuestion("Zencefilin faydaları nelerdir?"))
        assertTrue(Health.isQuestion("ibuprofenin yan etkileri"))
        assertTrue(Health.isQuestion("Kahve tansiyona iyi gelir mi"))
        assertFalse(Health.isQuestion("Yarın hava nasıl olacak"))
        assertTrue(Router.route("Ilacımın yan etkileri neler?") is Route.Knowledge)
        assertTrue(Router.route("Ispanağın faydası ne") is Route.Knowledge)
    }
}
