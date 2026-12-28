package io.github.ahmetdurmus1218.jarvis.core.vision

import kotlin.math.abs

/**
 * Foreign writing in a photo, read letter by letter in the right alphabet (D152). Tesseract has to be told which
 * languages to expect, and nobody knows that before the first look. So the quick Turkish and English pass goes first:
 * on writing in Latin letters it is sure of what it reads (82-96 of 100 on measured signs), on any other alphabet it is
 * not (56 at most). Only then are the other alphabets tried, and the surest reading wins.
 */
object SignReader {
    /** Alphabets tried, with the language files of each. English goes with all: most signs abroad carry it too. */
    enum class Script(val langs: String) {
        LATIN("tur+eng+deu+fra+spa+ita+por"),
        CYRILLIC("rus+eng"),
        GREEK("ell+eng"),
        ARABIC("ara+fas+eng"),
        EAST_ASIA("jpn+kor+chi_sim"),
        ;

        fun owns(c: Char): Boolean = when (this) {
            LATIN -> c in 'A'..'Z' || c in 'a'..'z' || c in '\u00C0'..'\u024F'
            CYRILLIC -> c in '\u0400'..'\u052F'
            GREEK -> c in '\u0370'..'\u03FF' || c in '\u1F00'..'\u1FFF'
            ARABIC -> c in '\u0600'..'\u06FF' || c in '\u0750'..'\u077F' || c in '\uFB50'..'\uFDFF' || c in '\uFE70'..'\uFEFF'
            EAST_ASIA -> c in '\u3040'..'\u30FF' || c in '\u3400'..'\u9FFF' || c in '\uAC00'..'\uD7AF' || c in '\u1100'..'\u11FF'
        }
    }

    /** The first look. */
    const val QUICK = "tur+eng"

    /** Every language file the passes need. */
    val LANGS: Set<String> = (listOf(QUICK) + Script.entries.map { it.langs }).flatMap { it.split('+') }.toSet()

    /** Surer than this, a Latin first look is trusted without trying the other alphabets. */
    private const val TRUSTED = 78
    /** Words less sure than this are marks, not writing. */
    private const val WORD = 40.0
    /** A whole reading less sure than this is noise. */
    const val READABLE = 55

    private class Word(val line: String, val x: Int, val y: Int, val w: Int, val h: Int, val conf: Double, val text: String) {
        val letters = text.count { it.isLetterOrDigit() }
    }

    /** A piece of writing (a sign's line, a paragraph) and where it is, as parts (0..1) of the upright picture. */
    data class Block(val text: String, val x: Float, val y: Float, val w: Float, val h: Float, val lines: Int = 1)

    /** [confidence]: how sure the reading is, 0..100. */
    data class Reading(val blocks: List<Block>, val confidence: Int, val script: Script) {
        val text: String get() = blocks.joinToString("\n") { it.text }
    }

    /**
     * Reads a picture of [width] × [height]; [tsv] runs Tesseract with the given languages on scattered text and gives
     * its table of words. Null: no writing that can be read.
     */
    fun read(width: Int, height: Int, tsv: (langs: String) -> String?): Reading? {
        if (width <= 0 || height <= 0) return null
        val quick = words(tsv(QUICK).orEmpty())
        var best: Pair<Script, List<Word>>? = null
        if (quick.isNotEmpty() && sure(quick) >= TRUSTED && !strangeLine(quick)) {
            // Which language it is can often be told already; otherwise all of them together.
            val full = if (own(quick, Script.LATIN).isNotEmpty()) quick else words(tsv(Script.LATIN.langs).orEmpty())
            best = Script.LATIN to if (sure(full) >= sure(quick) - 2) full else quick
        } else {
            var bestSure = -1.0
            // Latin again with all its languages, only when no other alphabet fits.
            for (s in Script.entries.filter { it != Script.LATIN } + Script.LATIN) {
                if (s == Script.LATIN && bestSure >= 80) break
                val w = words(tsv(s.langs).orEmpty())
                // Another alphabet counts only when it really found its own letters: all of them read English too.
                if (s != Script.LATIN && w.filter { it.conf >= 60 }.sumOf { x -> x.text.count(s::owns) } < 2) continue
                val c = sure(w)
                if (c > bestSure) { bestSure = c; best = s to w }
                // Found: measured wrong alphabets stay below 60.
                if (c >= 88) break
            }
        }
        val (script, first) = best ?: return null
        // Read once more in the language found: "Verspâtung" becomes "Verspätung", "togue" becomes "toque".
        var all = first
        var now = sure(first) - 3
        for (langs in own(first, script)) if (langs != QUICK || first !== quick) {
            val w = words(tsv(langs).orEmpty())
            fun kept(l: List<Word>) = l.sumOf { x -> x.text.count(script::owns) }
            // It must find the same writing: a pass that loses the Japanese line of a sign is no better for being sure.
            if (kept(w) * 10 < kept(first) * 8) continue
            val persian = script == Script.ARABIC && langs.startsWith("fas") && PhotoTranslate.language(w.joinToString(" ") { it.text }) == "Farsça"
            if (sure(w) >= (if (persian) now - 1 else now)) { all = w; now = sure(w) }
        }
        // A doubtful word in a line that is otherwise clear stays: leaving out a "nicht" would turn the meaning around.
        val clear = all.groupBy { it.line }.filterValues { sure(it) >= 60 }.keys
        // Two or three doubtful letters by themselves are a leaf or a scratch.
        val specks = all.groupBy { it.line }.filterValues { l -> l.sumOf { it.letters } <= 3 && sure(l) < 60 }.keys
        val kept = all.filter { it.line in clear || (it.conf >= WORD && it.letters > 0 && (it.line !in specks || it.text.any(::cjk))) }
        if (kept.isEmpty()) return null
        val confidence = sure(kept).toInt()
        val blocks = blocks(kept, script, width, height)
        val real = blocks.sumOf { b -> b.text.count(Char::isLetterOrDigit) }
        if (confidence < READABLE || real < 2) return null
        // Crumbs all over a picture and none of them sure: gravel, leaves, a carpet. Not writing.
        if (confidence < 72 && script != Script.EAST_ASIA && blocks.size >= 3 && real < blocks.size * 5) return null
        return Reading(blocks, confidence, script)
    }

    /** The language files for the language [words] are in; none when it cannot be told. */
    private fun own(words: List<Word>, script: Script): List<String> {
        val text = words.filter { it.conf >= WORD }.joinToString(" ") { it.text }
        return when (val l = PhotoTranslate.language(text)) {
            "Türkçe", "İngilizce" -> listOf(QUICK)
            "Almanca" -> listOf("deu+eng"); "Fransızca" -> listOf("fra+eng"); "İspanyolca" -> listOf("spa+eng")
            "İtalyanca" -> listOf("ita+eng"); "Portekizce" -> listOf("por+eng")
            "Japonca" -> listOf("jpn"); "Korece" -> listOf("kor+eng"); "Çince" -> listOf("chi_sim+eng")
            // Arabic and Persian share their letters: the surer of the two.
            else -> if (script == Script.ARABIC) (if (l == "Farsça") listOf("fas+eng") else listOf("ara+eng", "fas+eng")) else emptyList()
        }
    }

    /** Mean sureness, longer words counting more. */
    private fun sure(words: List<Word>): Double {
        val n = words.sumOf { it.letters }
        return if (n == 0) 0.0 else words.sumOf { it.conf * it.letters } / n
    }

    /** A line nobody could read among sure ones: "Выход" above "Exit" comes out as "Bbixopg" with sureness 0. */
    private fun strangeLine(words: List<Word>): Boolean =
        words.groupBy { it.line }.values.any { l -> l.sumOf { it.letters } >= 2 && sure(l) < 45 }

    private fun words(tsv: String): List<Word> = tsv.lineSequence().mapNotNull { row ->
        val c = row.split('\t')
        if (c.size < 12 || c[0] != "5") return@mapNotNull null
        val n = c.subList(6, 10).map { it.toIntOrNull() ?: return@mapNotNull null }
        val conf = c[10].toDoubleOrNull() ?: return@mapNotNull null
        val text = c[11].filterNot { it in BIDI }.trim()
        if (text.none { it.isLetterOrDigit() } && text.none { it in KEEP }) return@mapNotNull null
        Word(c.subList(1, 5).joinToString("."), n[0], n[1], n[2], n[3], conf, text)
    }.toList()

    private val BIDI = setOf('\u200E', '\u200F', '\u202A', '\u202B', '\u202C', '\u202D', '\u202E', '\u2066', '\u2067', '\u2068', '\u2069')
    private const val KEEP = "€$£¥%&"

    private class Line(val text: String, val x: Int, val y: Int, val w: Int, val h: Int) {
        val right get() = x + w
        val bottom get() = y + h
    }

    /** Words to lines (a wide gap starts another), lines that stand under each other in one size to paragraphs. */
    private fun blocks(words: List<Word>, script: Script, width: Int, height: Int): List<Block> {
        val rtl = script == Script.ARABIC
        val lines = ArrayList<Line>()
        for (l in words.groupBy { it.line }.values) {
            val run = ArrayList<Word>()
            fun close() {
                if (run.isEmpty()) return
                val x = run.minOf { it.x }; val y = run.minOf { it.y }
                // Tesseract lists the words in reading order, also from right to left.
                lines += Line(join(run), x, y, run.maxOf { it.x + it.w } - x, run.maxOf { it.y + it.h } - y)
                run.clear()
            }
            for (w in l) {
                run.lastOrNull()?.let { p ->
                    val gap = if (rtl && w.x < p.x) p.x - (w.x + w.w) else w.x - (p.x + p.w)
                    if (gap > maxOf(p.h, w.h) * 2.2) close()
                }
                run += w
            }
            close()
        }
        lines.sortWith(compareBy({ it.y }, { it.x }))
        val groups = ArrayList<MutableList<Line>>()
        for (l in lines) {
            val home = groups.lastOrNull { g ->
                val p = g.last()
                val small = minOf(p.h, l.h); val big = maxOf(p.h, l.h)
                val gap = l.y - p.bottom
                val shared = minOf(p.right, l.right) - maxOf(p.x, l.x)
                big <= small * 1.7 && gap > -small * 0.6 && gap < small * 0.8 && shared > minOf(p.w, l.w) * 0.5 &&
                    // The next line of a paragraph starts with it; a list's items and a sign's rows are often of their own.
                    (abs(p.x - l.x) < big * 1.5 || abs(p.right - l.right) < big * 1.5 || abs((p.x + p.right) - (l.x + l.right)) < big * 2) &&
                    script.owned(p.text) == script.owned(l.text) &&
                    continues(p.text, l.text, g.maxOf { it.w }, p.w)
            }
            if (home != null) home += l else groups += mutableListOf(l)
        }
        return groups.filter { g -> g.any { l -> l.text.count(Char::isLetterOrDigit) > 1 || l.text.any(::cjk) } }.map { g ->
            val x = g.minOf { it.x }; val y = g.minOf { it.y }
            Block(
                paragraph(g.map { it.text }),
                x.toFloat() / width, y.toFloat() / height,
                (g.maxOf { it.right } - x).toFloat() / width, (g.maxOf { it.bottom } - y).toFloat() / height, g.size,
            )
        }
    }

    /** True when [text] is mostly in this alphabet: a sign's English line is not the end of its Arabic one. */
    private fun Script.owned(text: String): Boolean = text.count(::owns) * 2 > text.count { it.isLetter() }

    /** True when [next] goes on the sentence of [last], whose line is [w] of the paragraph's [widest] pixels wide. */
    private fun continues(last: String, next: String, widest: Int, w: Int): Boolean {
        val end = last.last()
        if (next.first() in "•·*-–—" || Regex("^\\d+[.)]").containsMatchIn(next)) return false
        if (end in ".!?:。！？؟") return w > widest * 0.75 && last.length > 25
        // A row that ends with a price or stands in capitals alone is a row of its own.
        if (end.isDigit() || end in "€$£¥") return false
        if (isCapitals(last) != isCapitals(next)) return false
        return true
    }

    private fun isCapitals(s: String): Boolean = s.any { it.isUpperCase() } && s.none { it.isLowerCase() }

    /** Chinese and Japanese are written without spaces and Tesseract cuts them into pieces, Korean words too. */
    private fun join(words: List<Word>): String {
        val out = StringBuilder()
        var last: Word? = null
        for (w in words) {
            val p = last
            val together = p != null && ((cjk(p.text.last()) && cjk(w.text.first())) ||
                (p.text.last() in '\uAC00'..'\uD7AF' && w.text.first() in '\uAC00'..'\uD7AF' && w.x - (p.x + p.w) < minOf(p.h, w.h) * 0.2))
            if (p != null && !together) out.append(' ')
            out.append(w.text)
            last = w
        }
        return out.toString()
    }

    private fun cjk(c: Char) = c in '\u3000'..'\u30FF' || c in '\u3400'..'\u9FFF' || c in '\uFF00'..'\uFFEF'

    /** The lines of a paragraph as running text; a word cut at the end of a line is one word again. */
    private fun paragraph(lines: List<String>): String {
        var out = lines.first()
        for (l in lines.drop(1)) {
            out = when {
                out.endsWith('-') && out.length > 2 && out[out.length - 2].isLetter() && l.first().isLowerCase() -> out.dropLast(1) + l
                else -> "$out $l"
            }
        }
        return out
    }
}
