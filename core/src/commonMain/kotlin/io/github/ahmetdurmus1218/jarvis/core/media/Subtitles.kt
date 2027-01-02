package io.github.ahmetdurmus1218.jarvis.core.media

import io.github.ahmetdurmus1218.jarvis.core.text.Abbreviations
import kotlin.math.max
import kotlin.math.min

/**
 * Subtitles from a timed transcript (D100): Whisper gives a text for each piece of up to ~28 s; a
 * subtitle shows at most two short lines for a few seconds. Each piece is cut at sentence and clause
 * ends (then between words) and its time is shared out by the length of the text, so the lines follow
 * the speech closely enough to read along.
 */
object Subtitles {
    /** [speaker]: 1, 2, … when voices were told apart (D118); 0 when not. */
    data class Cue(val startMs: Long, val endMs: Long, val text: String, val speaker: Int = 0)

    /** Longest line, in characters (the usual subtitle limit). */
    const val LINE = 42
    /** A cue holds two lines at most. */
    const val CUE_CHARS = LINE * 2
    const val MIN_MS = 1_000L
    const val MAX_MS = 7_000L

    /**
     * Cues for [segments] (start of each piece, its text). A piece ends where the next starts; the
     * last ends at [endMs] (the length of the sound), or after a reading time if that is unknown.
     */
    fun cues(segments: List<Segment>, endMs: Long? = null): List<Cue> {
        val pieces = segments.filter { it.text.isNotBlank() }.sortedBy { it.startMs }
        val out = mutableListOf<Cue>()
        pieces.forEachIndexed { i, seg ->
            val text = clean(seg.text)
            if (text.isEmpty()) return@forEachIndexed
            val next = pieces.getOrNull(i + 1)?.startMs ?: endMs ?: (seg.startMs + readingMs(text))
            val span = max(MIN_MS, next - seg.startMs)
            val parts = split(text)
            val total = parts.sumOf { it.length }.coerceAtLeast(1)
            var at = seg.startMs
            parts.forEachIndexed { k, part ->
                val share = if (k == parts.lastIndex) seg.startMs + span - at else span * part.length / total
                val end = at + min(MAX_MS, max(MIN_MS, share))
                out += Cue(at, min(end, seg.startMs + span), wrap(part), seg.speaker)
                at += share
            }
        }
        // Never overlap: a cue ends no later than the next one starts.
        return out.mapIndexed { i, c ->
            val nextStart = out.getOrNull(i + 1)?.startMs ?: Long.MAX_VALUE
            c.copy(endMs = min(c.endMs, nextStart).coerceAtLeast(c.startMs + 200))
        }
    }

    /** The text of a .srt file. */
    fun srt(cues: List<Cue>): String = buildString {
        // With several voices each line says who speaks ("[Konuşmacı 2] …"), the usual way in subtitles.
        val several = cues.map { it.speaker }.filter { it > 0 }.toSet().size > 1
        cues.forEachIndexed { i, c ->
            append(i + 1).append('\n')
            append(time(c.startMs)).append(" --> ").append(time(c.endMs)).append('\n')
            if (several && c.speaker > 0) append("[Konuşmacı ").append(c.speaker).append("] ")
            append(c.text).append("\n\n")
        }
    }

    /** 3_723_456 → "01:02:03,456". */
    fun time(ms: Long): String {
        val t = ms.coerceAtLeast(0)
        fun pad(v: Long, n: Int) = v.toString().padStart(n, '0')
        return "${pad(t / 3_600_000, 2)}:${pad(t / 60_000 % 60, 2)}:${pad(t / 1000 % 60, 2)},${pad(t % 1000, 3)}"
    }

    /** Reads a .srt (ours or another program's) back into cues; lines that do not fit are skipped. */
    fun parse(text: String): List<Cue> {
        val rx = Regex("""(\d+):(\d\d):(\d\d)[,.](\d{1,3})\s*-->\s*(\d+):(\d\d):(\d\d)[,.](\d{1,3})""")
        val out = mutableListOf<Cue>()
        val blocks = text.replace("\r\n", "\n").split(Regex("\n\\s*\n"))
        for (b in blocks) {
            val lines = b.trim().lines()
            val at = lines.indexOfFirst { rx.containsMatchIn(it) }
            if (at < 0) continue
            val m = rx.find(lines[at])!!.groupValues
            fun ms(h: String, mi: String, s: String, f: String) =
                h.toLong() * 3_600_000 + mi.toLong() * 60_000 + s.toLong() * 1000 + f.padEnd(3, '0').toLong()
            val body = lines.drop(at + 1).joinToString("\n").trim()
            if (body.isNotEmpty()) out += Cue(ms(m[1], m[2], m[3], m[4]), ms(m[5], m[6], m[7], m[8]), body)
        }
        return out
    }

    /** Whisper's notes for non-speech ("(Müzik)", "[Alkış]") are kept; extra spaces go. */
    private fun clean(t: String) = t.replace(Regex("\\s+"), " ").trim()

    /** About 15 characters a second, the usual reading speed. */
    private fun readingMs(text: String) = (text.length * 1000L / 15).coerceIn(MIN_MS, MAX_MS)

    /** Pieces of at most [CUE_CHARS]: sentence ends first, then clause ends, then between words. */
    fun split(text: String): List<String> {
        if (text.length <= CUE_CHARS) return listOf(text)
        val sentences = Abbreviations.split(text, Regex("""(?<=[.!?…])\s+""")).filter { it.isNotBlank() }
        return sentences.flatMap { s ->
            if (s.length <= CUE_CHARS) listOf(s)
            else Regex("""(?<=[,;:])\s+""").split(s).filter { it.isNotBlank() }.flatMap { c -> if (c.length <= CUE_CHARS) listOf(c) else words(c) }
        }.let(::merge)
    }

    private fun words(t: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        for (w in t.split(' ')) {
            if (cur.isNotEmpty() && cur.length + 1 + w.length > CUE_CHARS) { out += cur.toString(); cur.clear() }
            if (cur.isNotEmpty()) cur.append(' ')
            cur.append(w)
        }
        if (cur.isNotEmpty()) out += cur.toString()
        return out
    }

    /** Short neighbours are joined back while they fit in one cue (no one-word flashes). */
    private fun merge(parts: List<String>): List<String> {
        val out = mutableListOf<String>()
        for (p in parts) {
            val last = out.lastOrNull()
            if (last != null && (last.length < 20 || p.length < 20) && last.length + 1 + p.length <= CUE_CHARS) out[out.lastIndex] = "$last $p"
            else out += p
        }
        return out
    }

    /** At most two lines of [LINE], broken at the space nearest the middle. */
    fun wrap(t: String): String {
        if (t.length <= LINE) return t
        val mid = t.length / 2
        var best = -1
        for (i in t.indices) if (t[i] == ' ' && (best < 0 || kotlin.math.abs(i - mid) < kotlin.math.abs(best - mid))) best = i
        return if (best < 0) t else t.substring(0, best) + "\n" + t.substring(best + 1)
    }
}
