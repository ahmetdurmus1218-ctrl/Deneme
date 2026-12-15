package io.github.ahmetdurmus1218.jarvis.core.knowledge

/**
 * Text of imported documents: TXT, MD, CSV, HTML, RTF, Word / Excel / PowerPoint and OpenDocument (D114).
 * PDF text comes from the platform's PDF library.
 */
object DocText {
    /** UTF-8 when valid (BOM removed); otherwise Windows-1254, the classic Turkish encoding. */
    fun decode(bytes: ByteArray): String {
        val text = try {
            bytes.decodeToString(throwOnInvalidSequence = true)
        } catch (_: CharacterCodingException) {
            cp1254(bytes)
        }
        return text.removePrefix("﻿")
    }

    /**
     * The readable text of a file. Throws [IllegalArgumentException] with a Turkish reason when the file cannot
     * be read (an old or password-protected Office file, a ZIP that unpacks too large).
     * A file that is not text at all gives "" (the caller then says it could not read it), never binary noise.
     */
    fun forFile(fileName: String, bytes: ByteArray): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (OfficeText.isZipped(fileName)) return OfficeText.read(fileName, bytes)
        if (ext == "rtf" || startsWith(bytes, "{\\rtf")) return RtfText.plain(bytes)
        val text = utf16(bytes) ?: if (looksBinary(bytes)) return "" else decode(bytes)
        return when (ext) {
            "md", "markdown" -> markdown(text)
            "html", "htm", "xhtml" -> html(text)
            else -> text
        }
    }

    /** Text saved as UTF-16 with a byte-order mark (Windows Notepad's "Unicode"), else null. */
    internal fun utf16(bytes: ByteArray): String? {
        if (bytes.size < 2) return null
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val little = when {
            b0 == 0xFF && b1 == 0xFE -> true
            b0 == 0xFE && b1 == 0xFF -> false
            else -> return null
        }
        val sb = StringBuilder(bytes.size / 2)
        var i = 2
        while (i + 1 < bytes.size) {
            val lo = bytes[if (little) i else i + 1].toInt() and 0xFF
            val hi = bytes[if (little) i + 1 else i].toInt() and 0xFF
            sb.append(((hi shl 8) or lo).toChar())
            i += 2
        }
        return sb.toString()
    }

    private fun startsWith(bytes: ByteArray, prefix: String) =
        bytes.size >= prefix.length && prefix.indices.all { bytes[it] == prefix[it].code.toByte() }

    /**
     * True when the start of the file holds control bytes that text never has (an image, a ZIP, an old .doc):
     * reading those as text would hand the model noise.
     */
    internal fun looksBinary(bytes: ByteArray): Boolean {
        val n = minOf(bytes.size, 8_192)
        if (n == 0) return false
        var bad = 0
        for (i in 0 until n) {
            val b = bytes[i].toInt() and 0xFF
            if (b == 0) return true
            if (b < 0x20 && b != 0x09 && b != 0x0A && b != 0x0D && b != 0x0C && b != 0x1B) bad++
        }
        return bad * 50 > n // more than 2 %
    }

    /** HTML → plain text: scripts, styles and comments dropped, block ends as line breaks, cells as tabs. */
    fun html(source: String): String {
        val ic = setOf(RegexOption.IGNORE_CASE)
        var x = source
        x = x.replace(Regex("<!--[\\s\\S]*?-->"), "")
        x = x.replace(Regex("<(script|style|head|noscript|template|svg)\\b[\\s\\S]*?</\\1\\s*>", ic), "")
        x = x.replace(Regex("\\s*\\n\\s*"), " ") // source line breaks are spaces in HTML
        x = x.replace(Regex("<br\\b[^>]*>", ic), "\n")
        x = x.replace(Regex("</(p|div|li|h[1-6]|tr|section|article|blockquote|pre|table|ul|ol|header|footer|dd|dt)\\s*>", ic), "\n")
        x = x.replace(Regex("<li\\b[^>]*>", ic), "• ")
        x = x.replace(Regex("</t[dh]\\s*>", ic), "\t")
        return OfficeText.tidy(
            Xml.plain(x).lines().map { it.replace(Regex("[ \\u00A0]{2,}"), " ").trim() }.filter { it.isNotEmpty() }.joinToString("\n"),
        )
    }

    /** Markdown → plain text: headings, emphasis, code fences, links and images reduced to their words. */
    fun markdown(md: String): String = md.lines().joinToString("\n") { raw ->
        var l = raw
        l = l.replace(Regex("^\\s{0,3}#{1,6}\\s*"), "")          // # Heading
        l = l.replace(Regex("^\\s{0,3}>\\s?"), "")               // > quote
        l = l.replace(Regex("^\\s*([-*+]|\\d+[.)])\\s+"), "• ")  // list items
        l = l.replace(Regex("^\\s*(```|~~~).*$"), "")            // code fences
        l = l.replace(Regex("!\\[([^\\]]*)]\\([^)]*\\)"), "$1")  // images
        l = l.replace(Regex("\\[([^\\]]+)]\\([^)]*\\)"), "$1")   // links
        l = l.replace(Regex("(\\*\\*|__|\\*|_|`)(\\S(?:.*?\\S)?)\\1"), "$2")
        l = l.replace(Regex("^\\s*([-*_]\\s*){3,}$"), "")        // horizontal rules
        l
    }

    private val cp1254High = charArrayOf(
        '€', '�', '‚', 'ƒ', '„', '…', '†', '‡', 'ˆ', '‰', 'Š', '‹', 'Œ', '�', '�', '�',
        '�', '‘', '’', '“', '”', '•', '–', '—', '˜', '™', 'š', '›', 'œ', '�', '�', 'Ÿ',
    )

    internal fun cp1254String(bytes: ByteArray): String = cp1254(bytes)

    /** Windows-1252 (Western): Latin-1 with the Windows punctuation at 0x80–0x9F. */
    internal fun cp1252String(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(if (v in 0x80..0x9F) cp1252High[v - 0x80] else v.toChar())
        }
        return sb.toString()
    }

    private val cp1252High = charArrayOf(
        '€', '�', '‚', 'ƒ', '„', '…', '†', '‡', 'ˆ', '‰', 'Š', '‹', 'Œ', '�', 'Ž', '�',
        '�', '‘', '’', '“', '”', '•', '–', '—', '˜', '™', 'š', '›', 'œ', '�', 'ž', 'Ÿ',
    )

    /** Latin-1 with the Turkish letters at 0xD0 Ğ, 0xDD İ, 0xDE Ş, 0xF0 ğ, 0xFD ı, 0xFE ş. */
    private fun cp1254(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(
                when (v) {
                    in 0x80..0x9F -> cp1254High[v - 0x80]
                    0xD0 -> 'Ğ'
                    0xDD -> 'İ'
                    0xDE -> 'Ş'
                    0xF0 -> 'ğ'
                    0xFD -> 'ı'
                    0xFE -> 'ş'
                    else -> v.toChar()
                },
            )
        }
        return sb.toString()
    }
}
