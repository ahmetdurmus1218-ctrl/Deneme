package io.github.ahmetdurmus1218.jarvis.core.knowledge

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Office, OpenDocument, RTF, HTML and UTF-16 files read to plain text, and the guards (D114). */
class DocTextFormatsTest {
    private fun zip(vararg entries: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            for ((name, body) in entries) {
                z.putNextEntry(ZipEntry(name))
                z.write(body.encodeToByteArray())
                z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test
    fun wordDocument() {
        val xml = """<?xml version="1.0"?><w:document xmlns:w="x"><w:body>
            <w:p><w:pPr><w:tabs><w:tab w:val="left" w:pos="720"/></w:tabs></w:pPr><w:r><w:t>Kira sözleşmesi</w:t></w:r></w:p>
            <w:p><w:r><w:t xml:space="preserve">Aylık bedel: </w:t></w:r><w:r><w:rPr><w:b/></w:rPr><w:t>12.500 TL</w:t></w:r><w:r><w:tab/><w:t>&amp; depozito</w:t></w:r></w:p>
            <w:p><w:r><w:instrText> HYPERLINK "http://x" </w:instrText></w:r><w:r><w:delText>silinen</w:delText></w:r><w:r><w:t>Şişli, İstanbul</w:t><w:br/><w:t>Çarşı</w:t></w:r></w:p>
            </w:body></w:document>"""
        val text = DocText.forFile("Kira.docx", zip("[Content_Types].xml" to "<Types/>", "word/document.xml" to xml))
        assertEquals("Kira sözleşmesi\nAylık bedel: 12.500 TL\t& depozito\nŞişli, İstanbul\nÇarşı", text)
    }

    @Test
    fun excelWorkbookKeepsSheetsColumnsAndSharedStrings() {
        val workbook = """<workbook><sheets><sheet name="Gider" sheetId="1" r:id="rId2"/><sheet name="Gelir" sheetId="2" r:id="rId1"/></sheets></workbook>"""
        val rels = """<Relationships><Relationship Id="rId1" Type="ws" Target="worksheets/sheet1.xml"/><Relationship Id="rId2" Type="ws" Target="/xl/worksheets/sheet2.xml"/></Relationships>"""
        val shared = """<sst><si><t>Kalem</t></si><si><r><t>Tu</t></r><r><t>tar</t></r></si><si><t>Kira</t><rPh><t>x</t></rPh></si><si><t>Maaş</t></si></sst>"""
        val gider = """<worksheet><sheetData>
            <row r="1"><c r="A1" t="s"><v>0</v></c><c r="C1" t="s"><v>1</v></c></row>
            <row r="2"><c r="A2" t="s"><v>2</v></c><c r="C2"><v>12500</v></c></row>
            <row r="3"><c r="A3"/></row>
            </sheetData></worksheet>"""
        val gelir = """<worksheet><sheetData><row r="1"><c r="B1" t="inlineStr"><is><t>Maaş &lt;net&gt;</t></is></c><c r="C1" t="str"><v>40000</v></c></row></sheetData></worksheet>"""
        val text = DocText.forFile(
            "Bütçe.xlsx",
            zip(
                "xl/workbook.xml" to workbook, "xl/_rels/workbook.xml.rels" to rels, "xl/sharedStrings.xml" to shared,
                "xl/worksheets/sheet1.xml" to gelir, "xl/worksheets/sheet2.xml" to gider, "xl/styles.xml" to "<styles/>",
            ),
        )
        assertEquals("— Sayfa: Gider —\nKalem\t\tTutar\nKira\t\t12500\n\n— Sayfa: Gelir —\n\tMaaş <net>\t40000", text)
    }

    @Test
    fun powerPointSlidesInNumberOrder() {
        fun slide(vararg lines: String) = "<p:sld><p:cSld><p:spTree>" +
            lines.joinToString("") { "<a:p><a:r><a:t>$it</a:t></a:r></a:p>" } + "</p:spTree></p:cSld></p:sld>"
        val text = DocText.forFile(
            "Sunum.pptx",
            zip("ppt/slides/slide10.xml" to slide("Son"), "ppt/slides/slide2.xml" to slide("İkinci", "madde"), "ppt/slides/slide1.xml" to slide("Başlık")),
        )
        assertEquals("— Slayt 1 —\nBaşlık\n\n— Slayt 2 —\nİkinci\nmadde\n\n— Slayt 10 —\nSon", text)
    }

    @Test
    fun openDocumentTextSpreadsheetAndSlides() {
        val odt = """<office:document-content><office:automatic-styles><style:style/></office:automatic-styles><office:body><office:text>
            <text:h>Başlık</text:h><text:p>Bir<text:s text:c="2"/>iki<text:tab/>üç</text:p><text:p>Satır<text:line-break/>sonu</text:p>
            </office:text></office:body></office:document-content>"""
        assertEquals("Başlık\nBir  iki\tüç\nSatır\nsonu", DocText.forFile("not.odt", zip("mimetype" to "x", "content.xml" to odt)))

        val ods = """<office:spreadsheet><table:table table:name="A"><table:table-row><table:table-cell><text:p>Ad</text:p></table:table-cell><table:table-cell><text:p>Yaş</text:p></table:table-cell><table:table-cell table:number-columns-repeated="16000"/></table:table-row>
            <table:table-row><table:table-cell><text:p>Ece</text:p></table:table-cell><table:table-cell><text:p>9</text:p></table:table-cell></table:table-row></table:table></office:spreadsheet>"""
        assertEquals("Ad\tYaş\nEce\t9", DocText.forFile("tablo.ods", zip("content.xml" to ods)))

        val odp = """<office:presentation><draw:page draw:name="a"><draw:frame><draw:text-box><text:p>Giriş</text:p></draw:text-box></draw:frame></draw:page><draw:page draw:name="b"><text:p>Sonuç</text:p></draw:page></office:presentation>"""
        assertEquals("— Slayt 1 —\nGiriş\n\n— Slayt 2 —\nSonuç", DocText.forFile("sunu.odp", zip("content.xml" to odp)))
    }

    @Test
    fun zipBombStopsAtTheCap() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry("word/document.xml"))
            val zeros = ByteArray(1 shl 20)
            repeat((OfficeText.MAX_PART_BYTES / zeros.size + 2).toInt()) { z.write(zeros) }
            z.closeEntry()
        }
        assertTrue(out.size() < 1_000_000, "the test file itself is small: ${out.size()}")
        val e = assertFailsWith<IllegalArgumentException> { DocText.forFile("bomba.docx", out.toByteArray()) }
        assertTrue("büyüyor" in e.message.orEmpty())
    }

    @Test
    fun oldOrPasswordProtectedOfficeFilesSayWhy() {
        val ole = byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte()) + ByteArray(512)
        val e = assertFailsWith<IllegalArgumentException> { DocText.forFile("gizli.docx", ole) }
        assertTrue("parola korumalı" in e.message.orEmpty())
        assertFailsWith<IllegalArgumentException> { DocText.forFile("bozuk.xlsx", "bu bir zip değil".encodeToByteArray()) }
            .let { assertTrue(it.message.orEmpty().isNotBlank()) }
    }

    @Test
    fun rtfTurkishCodePageUnicodeAndHiddenGroups() {
        val rtf = """{\rtf1\ansi\ansicpg1254\deff0{\fonttbl{\f0 Calibri;}}{\colortbl;\red0\green0\blue0;}
{\*\generator Riched20;}\pard\f0\fs22 Merhaba d\'fcnya\par
\'c7ok g\'fczel \b kal\'fdn\b0\tab son\par
{\field{\*\fldinst HYPERLINK "http://x"}{\fldrslt Ba\u287?lant\u305?}}\par
\{parantez\} \\ ters}"""
        assertEquals("Merhaba dünya\nÇok güzel kalın\tson\nBağlantı\n{parantez} \\ ters", DocText.forFile("mektup.rtf", rtf.encodeToByteArray()))
    }

    @Test
    fun htmlDropsScriptsAndKeepsBlocks() {
        val html = """<html><head><title>x</title><style>p{color:red}</style></head><body>
            <h1>Başlık</h1><script>alert('x')</script><!-- yorum -->
            <p>Birinci   paragraf &amp; <b>kalın</b>&nbsp;yazı</p><ul><li>Bir</li><li>İki</li></ul>
            <table><tr><td>A</td><td>B</td></tr></table></body></html>"""
        assertEquals("Başlık\nBirinci paragraf & kalın yazı\n• Bir\n• İki\nA\tB", DocText.forFile("sayfa.html", html.encodeToByteArray()))
    }

    @Test
    fun utf16TextAndBinaryNoise() {
        val utf16 = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "Şule ığdır".toByteArray(Charsets.UTF_16LE)
        assertEquals("Şule ığdır", DocText.forFile("not.txt", utf16))
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D) + ByteArray(100) { it.toByte() }
        assertEquals("", DocText.forFile("resim.txt", png))
        assertTrue(DocText.looksBinary(png))
        assertFalse(DocText.looksBinary("Merhaba\r\n\tdünya".encodeToByteArray()))
        // Classic Turkish text files still read.
        assertEquals("ğüşıöç", DocText.forFile("eski.txt", byteArrayOf(0xF0.toByte(), 0xFC.toByte(), 0xFE.toByte(), 0xFD.toByte(), 0xF6.toByte(), 0xE7.toByte())))
    }

    @Test
    fun onlyTheTextPartsAreUnpacked() {
        assertTrue(OfficeText.wants("docx", "word/document.xml"))
        assertFalse(OfficeText.wants("docx", "word/vbaProject.bin"))
        assertFalse(OfficeText.wants("docm", "word/media/image1.png"))
        assertTrue(OfficeText.wants("xlsx", "xl/worksheets/sheet12.xml"))
        assertFalse(OfficeText.wants("xlsx", "xl/worksheets/_rels/sheet1.xml.rels"))
        assertTrue(OfficeText.wants("pptx", "ppt/slides/slide3.xml"))
        assertFalse(OfficeText.wants("pptx", "ppt/slides/_rels/slide3.xml.rels"))
        assertEquals(0, OfficeText.columnIndex("A1"))
        assertEquals(27, OfficeText.columnIndex("AB12"))
    }
}
