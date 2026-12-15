package io.github.ahmetdurmus1218.jarvis.core.knowledge

/**
 * Plain text of Office (Word, Excel, PowerPoint) and OpenDocument files (D114).
 *
 * These are ZIP files of XML. Only the parts holding the text are unpacked, each with a size cap, and the XML is
 * read as text with patterns: no XML parser (so no external entities), nothing in the file is ever run (macros in
 * .docm/.xlsm/.pptm stay untouched bytes in the ZIP).
 */
object OfficeText {
    val WORD = setOf("docx", "docm")
    val EXCEL = setOf("xlsx", "xlsm")
    val POWERPOINT = setOf("pptx", "pptm")
    val OPEN_DOCUMENT = setOf("odt", "ods", "odp")
    val ZIPPED = WORD + EXCEL + POWERPOINT + OPEN_DOCUMENT

    /** Caps on what one document may unpack to; a ZIP bomb stops at these with a clear message. */
    const val MAX_PART_BYTES = 32L * 1024 * 1024
    const val MAX_TOTAL_BYTES = 64L * 1024 * 1024
    const val MAX_ENTRIES = 20_000
    private const val MAX_ROWS_PER_SHEET = 5_000
    private const val MAX_COLUMNS = 200

    /** Office 97-2003 files and password-protected Office files start with this (an OLE container, not a ZIP). */
    private val OLE = byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte())

    fun isZipped(fileName: String) = ext(fileName) in ZIPPED

    /** The text of [bytes], a file named [fileName] whose extension is in [ZIPPED]. */
    fun read(fileName: String, bytes: ByteArray): String {
        val ext = ext(fileName)
        require(!(bytes.size >= 4 && (0 until 4).all { bytes[it] == OLE[it] })) {
            "parola korumalı ya da eski biçim (Office 97-2003) bir belge. Office'te açıp .docx / .xlsx / .pptx olarak kaydedip yeniden verin"
        }
        require(bytes.size >= 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) { "belge bozuk ya da bu biçimde değil" }
        val parts = unzipParts(bytes, { wants(ext, it) }, MAX_PART_BYTES, MAX_TOTAL_BYTES, MAX_ENTRIES)
        return text(ext, parts)
    }

    /** True for the ZIP entries that hold the text of a file of this extension. */
    fun wants(ext: String, name: String): Boolean = when (ext) {
        in WORD -> name == "word/document.xml"
        in EXCEL -> name == "xl/sharedStrings.xml" || name == "xl/workbook.xml" || name == "xl/_rels/workbook.xml.rels" ||
            SHEET_FILE.matches(name)
        in POWERPOINT -> SLIDE_FILE.matches(name)
        in OPEN_DOCUMENT -> name == "content.xml"
        else -> false
    }

    /** The text from the unpacked [parts] (entry name → bytes) of a file of extension [ext]. */
    fun text(ext: String, parts: Map<String, ByteArray>): String = tidy(
        when (ext) {
            in WORD -> parts["word/document.xml"]?.let { word(it.decodeToString()) }
            in EXCEL -> excel(parts)
            in POWERPOINT -> powerPoint(parts)
            in OPEN_DOCUMENT -> parts["content.xml"]?.let { openDocument(it.decodeToString()) }
            else -> null
        }.orEmpty(),
    )

    private val SHEET_FILE = Regex("xl/worksheets/sheet\\d+\\.xml")
    private val SLIDE_FILE = Regex("ppt/slides/slide(\\d+)\\.xml")

    // --- Word -------------------------------------------------------------------------------------------------

    internal fun word(xml: String): String {
        // Paragraph and run settings hold no text (and <w:tabs> there would add stray tabs); field codes and
        // deleted (tracked) text are not what the reader sees.
        var x = xml.replace(Regex("<w:(pPr|rPr|instrText|delText)\\b[^>]*?/>"), "")
        x = x.replace(Regex("<w:(pPr|rPr|instrText|delText)\\b[^>]*>[\\s\\S]*?</w:\\1>"), "")
        // Only the text runs count: the whitespace between elements is layout of the XML file, not text.
        return tokens(x, WORD_TOKENS) { m ->
            when {
                m.groups[1] != null -> Xml.entities(m.groupValues[1])
                m.value.startsWith("<w:tab") -> "\t"
                m.value == "</w:tc>" -> "\t"
                else -> "\n"
            }
        }
    }

    private val WORD_TOKENS = Regex("<w:t\\b[^>/]*>([^<]*)</w:t>|<w:tab\\b[^>]*/>|<w:(?:br|cr)\\b[^>]*/>|</w:p>|</w:tc>")
    private val SLIDE_TOKENS = Regex("<a:t\\b[^>/]*>([^<]*)</a:t>|<a:tab\\b[^>]*/>|<a:br\\b[^>]*/>|</a:p>")

    private inline fun tokens(x: String, pattern: Regex, piece: (MatchResult) -> String): String {
        val sb = StringBuilder()
        for (m in pattern.findAll(x)) sb.append(piece(m))
        return sb.toString()
    }

    // --- PowerPoint -------------------------------------------------------------------------------------------

    private fun powerPoint(parts: Map<String, ByteArray>): String =
        parts.entries.mapNotNull { (name, bytes) -> SLIDE_FILE.matchEntire(name)?.let { it.groupValues[1].toInt() to bytes } }
            .sortedBy { it.first }
            .joinToString("\n\n") { (n, bytes) -> "— Slayt $n —\n" + slide(bytes.decodeToString()).trim() }

    internal fun slide(xml: String): String = tokens(xml, SLIDE_TOKENS) { m ->
        when {
            m.groups[1] != null -> Xml.entities(m.groupValues[1])
            m.value.startsWith("<a:tab") -> "\t"
            else -> "\n"
        }
    }

    // --- Excel ------------------------------------------------------------------------------------------------

    private fun excel(parts: Map<String, ByteArray>): String {
        val shared = parts["xl/sharedStrings.xml"]?.let { sharedStrings(it.decodeToString()) }.orEmpty()
        val sheets = sheetOrder(parts["xl/workbook.xml"]?.decodeToString(), parts["xl/_rels/workbook.xml.rels"]?.decodeToString())
        val files = parts.keys.filter { SHEET_FILE.matches(it) }
            .sortedBy { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val ordered = sheets.filter { it.second in parts } +
            files.filter { f -> sheets.none { it.second == f } }.map { f -> f.substringAfterLast('/').removeSuffix(".xml") to f }
        return ordered.joinToString("\n\n") { (name, file) ->
            val rows = sheetRows(parts.getValue(file).decodeToString(), shared)
            "— Sayfa: $name —\n" + rows.joinToString("\n")
        }
    }

    internal fun sharedStrings(xml: String): List<String> =
        Regex("<si\\b[^>]*>([\\s\\S]*?)</si>").findAll(xml).map { si ->
            // Phonetic hints (<rPh>) repeat the reading of East Asian text; they are not the cell's text.
            val body = si.groupValues[1].replace(Regex("<rPh\\b[\\s\\S]*?</rPh>"), "")
            Regex("<t\\b[^>]*>([\\s\\S]*?)</t>").findAll(body).joinToString("") { Xml.entities(it.groupValues[1]) }
        }.toList()

    /** Sheet names with their part, in the workbook's tab order. */
    internal fun sheetOrder(workbook: String?, rels: String?): List<Pair<String, String>> {
        if (workbook == null) return emptyList()
        val targets = rels?.let { r ->
            Regex("<Relationship\\b[^>]*/?>").findAll(r).mapNotNull { m ->
                val id = Xml.attr(m.value, "Id") ?: return@mapNotNull null
                val target = Xml.attr(m.value, "Target") ?: return@mapNotNull null
                id to (if (target.startsWith("/")) target.removePrefix("/") else "xl/$target")
            }.toMap()
        }.orEmpty()
        return Regex("<sheet\\b[^>]*/?>").findAll(workbook).mapIndexedNotNull { i, m ->
            val name = Xml.attr(m.value, "name")?.let(Xml::entities) ?: "Sayfa ${i + 1}"
            val file = Xml.attr(m.value, "r:id")?.let(targets::get) ?: "xl/worksheets/sheet${i + 1}.xml"
            name to file
        }.toList()
    }

    internal fun sheetRows(xml: String, shared: List<String>): List<String> {
        val rows = mutableListOf<String>()
        for (row in Regex("<row\\b[^>]*>([\\s\\S]*?)</row>").findAll(xml)) {
            if (rows.size >= MAX_ROWS_PER_SHEET) {
                rows += "… (sayfanın geri kalanı çok uzun, okunmadı)"
                break
            }
            val cells = mutableListOf<String>()
            for (c in Regex("<c\\b([^>]*?)(?:/>|>([\\s\\S]*?)</c>)").findAll(row.groupValues[1])) {
                val attrs = c.groupValues[1]
                val body = c.groupValues[2]
                val value = when (Xml.attr(attrs, "t")) {
                    "s" -> Regex("<v>([\\s\\S]*?)</v>").find(body)?.groupValues?.get(1)?.trim()?.toIntOrNull()?.let(shared::getOrNull).orEmpty()
                    "inlineStr" -> Regex("<t\\b[^>]*>([\\s\\S]*?)</t>").findAll(body).joinToString("") { Xml.entities(it.groupValues[1]) }
                    else -> Regex("<v>([\\s\\S]*?)</v>").find(body)?.groupValues?.get(1)?.let(Xml::entities).orEmpty()
                }
                val column = Xml.attr(attrs, "r")?.let(::columnIndex)
                if (column != null && column < MAX_COLUMNS) while (cells.size < column) cells += ""
                if (cells.size < MAX_COLUMNS) cells += value.replace('\n', ' ').replace('\t', ' ')
            }
            while (cells.isNotEmpty() && cells.last().isBlank()) cells.removeAt(cells.lastIndex)
            if (cells.isNotEmpty()) rows += cells.joinToString("\t")
        }
        return rows
    }

    /** "C7" → 2 (zero-based column of a cell reference). */
    internal fun columnIndex(ref: String): Int? {
        val letters = ref.takeWhile { it in 'A'..'Z' }
        if (letters.isEmpty() || letters.length > 3) return null
        return letters.fold(0) { acc, ch -> acc * 26 + (ch - 'A' + 1) } - 1
    }

    // --- OpenDocument (odt / ods / odp) -----------------------------------------------------------------------

    internal fun openDocument(xml: String): String {
        var x = xml
        // Styles hold no text; tracked deletions are not what the reader sees.
        x = x.replace(Regex("<office:automatic-styles\\b[\\s\\S]*?</office:automatic-styles>"), "")
        x = x.replace(Regex("<text:tracked-changes\\b[\\s\\S]*?</text:tracked-changes>"), "")
        // ODF collapses white space in text like HTML; extra spaces are written as <text:s/>.
        x = x.replace(Regex("[ \\t\\r\\n]+"), " ")
        x = Regex("<text:s\\b([^>]*)/>").replace(x) { m ->
            " ".repeat((Xml.attr(m.groupValues[1], "text:c")?.toIntOrNull() ?: 1).coerceIn(1, 100))
        }
        x = x.replace(Regex("<text:tab\\b[^>]*/>"), "\t")
        x = x.replace(Regex("<text:line-break\\b[^>]*/>"), "\n")
        // A cell's last paragraph ends with the cell, not with a new line; cells are tab-separated, rows lines.
        x = x.replace(Regex("</text:p>\\s*</table:table-cell>"), "</table:table-cell>")
        x = x.replace("</table:table-cell>", "\t")
        x = x.replace("</table:table-row>", "\n")
        x = x.replace("</text:p>", "\n").replace("</text:h>", "\n")
        var slide = 0
        x = Regex("<draw:page\\b[^>]*>").replace(x) { "\n— Slayt ${++slide} —\n" }
        return Xml.plain(x).lines().joinToString("\n") { it.trim(' ') }
    }

    // --- Shared -----------------------------------------------------------------------------------------------

    private fun ext(fileName: String) = fileName.substringAfterLast('.', "").lowercase()

    /** Trailing spaces and tabs off every line, at most one empty line in a row, no empty start or end. */
    internal fun tidy(text: String): String =
        text.lines().joinToString("\n") { it.trimEnd(' ', '\t', '\u00A0') }
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
}

/** Small helpers for reading XML and HTML as text (no parser, so no entity expansion beyond the standard ones). */
internal object Xml {
    /** Tags removed, the five XML entities and numeric references decoded. */
    fun plain(x: String): String = entities(x.replace(Regex("<[^>]*>"), ""))

    fun attr(tag: String, name: String): String? =
        Regex("(?:^|\\s)" + Regex.escape(name) + "\\s*=\\s*\"([^\"]*)\"").find(tag)?.groupValues?.get(1)
            ?: Regex("(?:^|\\s)" + Regex.escape(name) + "\\s*=\\s*'([^']*)'").find(tag)?.groupValues?.get(1)

    private val NAMED = mapOf(
        "lt" to "<", "gt" to ">", "amp" to "&", "quot" to "\"", "apos" to "'",
        // HTML names that turn up in real documents.
        "nbsp" to " ", "ndash" to "–", "mdash" to "—", "hellip" to "…", "laquo" to "«", "raquo" to "»",
        "lsquo" to "‘", "rsquo" to "’", "ldquo" to "“", "rdquo" to "”", "bull" to "•", "middot" to "·",
        "copy" to "©", "reg" to "®", "trade" to "™", "euro" to "€", "deg" to "°", "times" to "×",
        "ccedil" to "ç", "Ccedil" to "Ç", "ouml" to "ö", "Ouml" to "Ö", "uuml" to "ü", "Uuml" to "Ü",
        "acirc" to "â", "Acirc" to "Â", "icirc" to "î", "Icirc" to "Î", "ucirc" to "û", "Ucirc" to "Û",
    )

    fun entities(x: String): String {
        if ('&' !in x) return x
        return Regex("&(#[xX][0-9a-fA-F]{1,6}|#[0-9]{1,7}|[a-zA-Z]{2,8});").replace(x) { m ->
            val v = m.groupValues[1]
            when {
                v.startsWith("#x") || v.startsWith("#X") -> codePoint(v.drop(2).toIntOrNull(16)) ?: m.value
                v.startsWith("#") -> codePoint(v.drop(1).toIntOrNull()) ?: m.value
                else -> NAMED[v] ?: m.value
            }
        }
    }

    private fun codePoint(cp: Int?): String? = when {
        cp == null || cp == 0 || cp > 0x10FFFF || cp in 0xD800..0xDFFF -> null
        cp < 0x10000 -> cp.toChar().toString()
        else -> {
            val v = cp - 0x10000
            charArrayOf((0xD800 + (v shr 10)).toChar(), (0xDC00 + (v and 0x3FF)).toChar()).concatToString()
        }
    }
}

/**
 * Unpacks the entries of [zip] for which [want] is true, counting the bytes as they inflate (the sizes a ZIP
 * claims are not trusted). Throws [IllegalArgumentException] past the caps.
 */
internal expect fun unzipParts(
    zip: ByteArray,
    want: (String) -> Boolean,
    maxPartBytes: Long,
    maxTotalBytes: Long,
    maxEntries: Int,
): Map<String, ByteArray>
