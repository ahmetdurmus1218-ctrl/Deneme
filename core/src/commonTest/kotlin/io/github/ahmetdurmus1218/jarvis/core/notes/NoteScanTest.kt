package io.github.ahmetdurmus1218.jarvis.core.notes

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NoteScanTest {
    @Test
    fun theSmallAndTheLargeSetsAreFoundWholeWithoutWrongReports() {
        for (job in listOf(NoteBench.small, NoteBench.large)) {
            val found = NoteScan.brokenLinks(job.notes, job.all).map { it.target }.toSet()
            assertEquals(job.truth, found, job.name)
        }
        assertEquals(20, NoteBench.large.truth.size)
    }

    @Test
    fun eachKindOfLinkIsReadRight() {
        val notes = mapOf(
            "a/x.md" to "[ok](../b.md) [yok](../c.md) ![resim](foto.png) [web](https://x.y/z.md) [bölüm](#giris)\n" +
                "[[b]] [[b|ad]] [[b#bölüm]] [[yok]] `[[kod]]`\n```\n[kod](yok.md)\n```\n[boş](yeni%20not.md) [harf](../B.md)",
            "b.md" to "", "a/yeni not.md" to "",
        )
        val found = NoteScan.brokenLinks(notes).map { it.target to it.why }
        assertEquals(
            listOf("../c.md" to NoteScan.Why.MISSING, "foto.png" to NoteScan.Why.IMAGE, "[[yok]]" to NoteScan.Why.MISSING, "../B.md" to NoteScan.Why.CASE),
            found,
        )
    }

    @Test
    fun pathsAndEncodedNamesResolve() {
        assertEquals("c.md", NoteScan.resolve("a/b.md", "../c.md"))
        assertEquals("a/yeni not.md", NoteScan.resolve("a/b.md", "yeni%20not.md#x"))
        assertNull(NoteScan.resolve("b.md", "../../dışarı.md"))
        assertEquals(listOf(NoteScan.Why.OUTSIDE), NoteScan.brokenLinks(mapOf("b.md" to "[d](../../dışarı.md)")).map { it.why })
        assertEquals("çay.md", NoteScan.decode("%C3%A7ay.md"))
        assertEquals("100%", NoteScan.decode("100%"))
    }

    @Test
    fun theAnswerCountsAndListsWithLineNumbers() {
        assertEquals("12 notta kırık bağlantı bulamadım.", NoteScan.answer(emptyList(), 12))
        val a = NoteScan.answer(listOf(NoteScan.Broken("x.md", 4, "eski.md", NoteScan.Why.MISSING)), 12)
        assertTrue(a.startsWith("12 notta 1 kırık bağlantı buldum:") && "x.md, satır 4: eski.md (dosya yok)" in a)
    }

    @Test
    fun onlyQuestionsAboutNotesAreTaken() {
        assertEquals(NoteAsk.Kind.BROKEN_LINKS, NoteAsk.parse("Notlarımdaki kırık bağlantıları bul"))
        assertEquals(NoteAsk.Kind.BROKEN_LINKS, NoteAsk.parse("bozuk linkleri göster"))
        assertEquals(NoteAsk.Kind.CONTENT, NoteAsk.parse("Notlarımda taşınmayla ilgili neler var?"))
        assertNull(NoteAsk.parse("taşınma için ne yapmalıyım"))
        assertNull(NoteAsk.parse("saat kaç"))
    }
}
