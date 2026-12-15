package io.github.ahmetdurmus1218.jarvis.core.knowledge

/**
 * Plain text of an RTF file (D114): control words read for line breaks, tabs and characters; font tables,
 * pictures, field codes and other hidden groups skipped. Nothing in the file is run.
 */
object RtfText {
    /** Groups whose content is not text the reader sees. */
    private val HIDDEN = setOf(
        "fonttbl", "colortbl", "stylesheet", "info", "pict", "object", "objdata", "themedata", "colorschememapping",
        "latentstyles", "datastore", "xmlnstbl", "listtable", "listoverridetable", "rsidtbl", "generator", "fldinst",
        "header", "headerl", "headerr", "headerf", "footer", "footerl", "footerr", "footerf", "bkmkstart", "bkmkend",
        "filetbl", "revtbl", "pgdsctbl", "mmathPr", "shppict", "nonshppict", "blipuid", "xe", "tc", "template",
    )

    private const val MAX_CHARS = 5_000_000

    fun plain(bytes: ByteArray): String {
        val out = StringBuilder()
        val pendingBytes = ArrayList<Byte>()
        var codePage = 1252
        // Per group: hidden (skipped) and how many fallback characters follow a \u (\ucN).
        val hiddenStack = ArrayDeque<Boolean>()
        val ucStack = ArrayDeque<Int>()
        var hidden = false
        var uc = 1
        var skipFallback = 0
        var groupStart = false

        fun flushBytes() {
            if (pendingBytes.isEmpty()) return
            val raw = pendingBytes.toByteArray()
            pendingBytes.clear()
            if (!hidden) out.append(decode(raw, codePage))
        }

        fun emit(s: String) {
            flushBytes()
            if (!hidden && out.length < MAX_CHARS) out.append(s)
        }

        var i = 0
        val n = bytes.size
        while (i < n) {
            val c = (bytes[i].toInt() and 0xFF).toChar()
            when (c) {
                '{' -> {
                    flushBytes()
                    hiddenStack.addLast(hidden)
                    ucStack.addLast(uc)
                    groupStart = true
                    skipFallback = 0
                    i++
                    continue
                }
                '}' -> {
                    flushBytes()
                    hidden = hiddenStack.removeLastOrNull() ?: false
                    uc = ucStack.removeLastOrNull() ?: 1
                    skipFallback = 0
                    i++
                }
                '\\' -> {
                    if (i + 1 >= n) break
                    val next = (bytes[i + 1].toInt() and 0xFF).toChar()
                    when {
                        next == '\'' && i + 3 < n -> {
                            val hex = "${(bytes[i + 2].toInt() and 0xFF).toChar()}${(bytes[i + 3].toInt() and 0xFF).toChar()}".toIntOrNull(16)
                            if (skipFallback > 0) skipFallback-- else if (hex != null) pendingBytes += hex.toByte()
                            i += 4
                        }
                        next == '*' -> {
                            // An ignorable destination: skip the group unless it is one we know (none are text).
                            if (groupStart) hidden = true
                            i += 2
                        }
                        next == '\\' || next == '{' || next == '}' -> {
                            if (skipFallback > 0) skipFallback-- else emit(next.toString())
                            i += 2
                        }
                        next == '~' -> { emit(" "); i += 2 }
                        next == '_' -> { emit("-"); i += 2 }
                        next == '-' -> i += 2
                        next == '\n' || next == '\r' -> { emit("\n"); i += 2 }
                        next.isLetter() -> {
                            var j = i + 1
                            while (j < n && (bytes[j].toInt() and 0xFF).toChar().isLetter() && j - i < 33) j++
                            val word = bytes.copyOfRange(i + 1, j).decodeToString()
                            var k = j
                            if (k < n && (bytes[k].toInt() and 0xFF).toChar() == '-') k++
                            while (k < n && (bytes[k].toInt() and 0xFF).toChar().isDigit() && k - j < 11) k++
                            val param = if (k > j) bytes.copyOfRange(j, k).decodeToString().toIntOrNull() else null
                            if (k < n && (bytes[k].toInt() and 0xFF).toChar() == ' ') k++ // the delimiter space
                            i = k
                            if (groupStart && word in HIDDEN) hidden = true
                            when (word) {
                                "ansicpg" -> param?.let { codePage = it }
                                "uc" -> uc = (param ?: 1).coerceIn(0, 10)
                                "u" -> param?.let { p ->
                                    emit(((if (p < 0) p + 65536 else p)).toChar().toString())
                                    skipFallback = uc
                                }
                                "par", "line", "sect", "page", "row" -> emit("\n")
                                "tab", "cell" -> emit("\t")
                                "emdash" -> emit("—")
                                "endash" -> emit("–")
                                "bullet" -> emit("•")
                                "lquote" -> emit("‘")
                                "rquote" -> emit("’")
                                "ldblquote" -> emit("“")
                                "rdblquote" -> emit("”")
                            }
                        }
                        else -> i += 2
                    }
                }
                '\r', '\n' -> i++
                else -> {
                    if (skipFallback > 0) skipFallback-- else {
                        // Plain bytes in an RTF are in the document's code page, like \'hh escapes.
                        if (c.code >= 0x80) pendingBytes += bytes[i] else emit(c.toString())
                    }
                    i++
                }
            }
            groupStart = false
        }
        flushBytes()
        return OfficeText.tidy(out.toString())
    }

    /** Bytes in a Windows code page: Turkish (1254) and UTF-8 (65001) exactly, others as Windows-1252. */
    internal fun decode(raw: ByteArray, codePage: Int): String = when (codePage) {
        65001 -> raw.decodeToString()
        1254 -> DocText.cp1254String(raw)
        else -> DocText.cp1252String(raw)
    }
}
