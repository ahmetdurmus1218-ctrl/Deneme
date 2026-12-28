package io.github.ahmetdurmus1218.jarvis.core.vision

import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Turns a [SignReader.Reading] into another language with the brains on the device (D152): [text] is the language
 * model (null: none installed), [look] a brain that sees, for writing the letters of which could not be read.
 */
class PhotoTranslator(
    private val text: suspend (system: String, user: String, maxTokens: Int) -> String?,
    private val look: suspend (prompt: String, jpeg: ByteArray, maxTokens: Int) -> String?,
) {
    /** [said] is spoken and shown first, [detail] stands under it, [pairs] go over the picture. */
    data class Result(val said: String, val detail: String?, val pairs: List<PhotoTranslate.Pair> = emptyList())

    suspend fun translate(r: SignReader.Reading?, jpeg: ByteArray, to: String, limitMs: Long = LIMIT_MS, step: (String) -> Unit = {}): Result {
        if (r == null) {
            step("Yazıya bakıyorum…")
            val seen = withTimeoutOrNull(limitMs.milliseconds) { look(PhotoTranslate.lookPrompt(to), jpeg, 500) }?.replace("**", "")?.trim()
            if (seen.isNullOrBlank() || Regex("^\\W*${PhotoTranslate.LOOK_PROMPT_NONE}\\b").containsMatchIn(Turkish.normalize(seen).uppercase())) return Result(PhotoTranslate.NOTHING, null)
            return Result(PhotoTranslate.BY_EYE, seen)
        }
        val from = PhotoTranslate.language(r.text)
        if (from == to) return Result("Bu yazı zaten $to: ${PhotoText.spokenPart(r.text)}", r.text)
        val blocks = PhotoTranslate.fitting(r.blocks)
        val cut = blocks.size < r.blocks.size || blocks.sumOf { it.text.length } < r.blocks.sumOf { it.text.length }
        val start = TimeSource.Monotonic.markNow()
        suspend fun ask(part: List<SignReader.Block>): List<PhotoTranslate.Pair>? {
            val left = limitMs - start.elapsedNow().inWholeMilliseconds
            if (left <= 0) return PhotoTranslate.parse(part, null, to)
            val budget = (part.sumOf(::weight) + part.size * 12 + 80).coerceIn(160, 1_600)
            var none = false
            val raw = withTimeoutOrNull(left.milliseconds) { text(PhotoTranslate.system(to), PhotoTranslate.request(part, from, to), budget).also { none = it == null } }
            return if (none) null else PhotoTranslate.parse(part, raw, to)
        }
        // A warning that is on the list of signs is not left to the model.
        val known = blocks.mapNotNull { b -> (if (to == "Türkçe") SignPhrases.of(b.text) else null)?.let { b to PhotoTranslate.Pair(b, it) } }.toMap()
        val rest = blocks.filter { it !in known }
        val done = ArrayList<PhotoTranslate.Pair>()
        val parts = parts(rest)
        for ((i, part) in parts.withIndex()) {
            step(if (parts.size == 1) "Çeviriyorum…" else "Çeviriyorum… ${i + 1}/${parts.size}")
            val got = ask(part) ?: if (known.isEmpty()) return Result(PhotoTranslate.NO_BRAIN, r.text) else {
                done += rest.drop(done.size).map { PhotoTranslate.Pair(it, null) }
                break
            }
            // What was left out, or came back with another number, is asked once more, by itself.
            val again = got.filter { it.text == null || it.lostNumber }
            val second = if (again.isEmpty()) emptyMap() else ask(again.map { it.block }).orEmpty().filter { it.text != null }.associateBy { it.block }
            done += got.map { p -> second[p.block]?.takeIf { p.text == null || !it.lostNumber } ?: p }
        }
        // Back in the order of the picture.
        val asked = done.toList().iterator()
        done.clear()
        blocks.mapTo(done) { known[it] ?: asked.next() }
        if (done.all { it.text == null }) return Result(PhotoTranslate.FAILED, r.text)
        return Result(
            PhotoText.spokenPart(PhotoTranslate.said(done), SPOKEN), PhotoTranslate.detail(done, from, to, PhotoTranslate.notes(r, done, cut)), done,
        )
    }

    private fun parts(blocks: List<SignReader.Block>): List<List<SignReader.Block>> {
        val out = ArrayList<MutableList<SignReader.Block>>()
        var n = 0
        for (b in blocks) {
            val w = weight(b)
            if (out.isEmpty() || n + w > PART || out.last().size >= 12) { out += mutableListOf(b); n = w } else { out.last() += b; n += w }
        }
        return out
    }

    /** About how many tokens a piece takes, there and back. */
    private fun weight(b: SignReader.Block): Int = b.text.sumOf { c -> (if (c.code > 0x2E00) 6 else 3).toInt() } / 4 + 4

    private companion object {
        const val LIMIT_MS = 150_000L
        const val PART = 500
        const val SPOKEN = 420
    }
}
