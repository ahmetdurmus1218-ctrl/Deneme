package io.github.ahmetdurmus1218.jarvis.core.kompi

import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import kotlin.random.Random

/**
 * A fixed-size table of "after this context came these words": [buckets] × [slots] cells, each a context
 * fingerprint, a word hash and a count. When a bucket is full the weakest cell gives way (Misra–Gries), so the table keeps
 * what is said often and lets the rare fade: it never grows. 
 */
internal class FixedTable(private val buckets: Int, private val slots: Int) {
    private val fps = ShortArray(buckets * slots)
    private val words = IntArray(buckets * slots)
    private val counts = ShortArray(buckets * slots)

    private fun bucket(ctx: Int) = ((ctx.toLong() and 0xffffffffL) % buckets).toInt() * slots
    /** A 16-bit fingerprint of the context, so two contexts that share a bucket do not mix. */
    private fun fp(ctx: Int): Short = ((ctx ushr 16) xor (ctx * 0x9E37)).toShort().let { if (it.toInt() == 0) 1 else it }

    fun add(ctx: Int, word: Int) {
        val b = bucket(ctx)
        val f = fp(ctx)
        for (i in b until b + slots) if (counts[i] > 0 && fps[i] == f && words[i] == word) {
            if (counts[i] < Short.MAX_VALUE) counts[i]++
            return
        }
        for (i in b until b + slots) if (counts[i].toInt() == 0) { fps[i] = f; words[i] = word; counts[i] = 1; return }
        for (i in b until b + slots) counts[i]--
    }

    fun next(ctx: Int, rnd: Random, exclude: Int? = null): Int? {
        val b = bucket(ctx)
        val f = fp(ctx)
        var total = 0
        for (i in b until b + slots) if (counts[i] > 0 && fps[i] == f && words[i] != exclude) total += counts[i]
        if (total == 0) return null
        var r = rnd.nextInt(total)
        for (i in b until b + slots) if (counts[i] > 0 && fps[i] == f && words[i] != exclude) {
            r -= counts[i]
            if (r < 0) return words[i]
        }
        return null
    }

    fun has(ctx: Int): Boolean {
        val b = bucket(ctx)
        val f = fp(ctx)
        for (i in b until b + slots) if (counts[i] > 0 && fps[i] == f) return true
        return false
    }

    val sizeBytes: Int get() = buckets * slots * 8
}

/**
 * Improvised speech without a language model, the way 1990s–2000s chatbots did it (MegaHAL, 1998):
 * every sentence heard or read is cut into word triples and counted in fixed tables, forward and
 * backward. To answer, a keyword from the user's sentence is taken as a seed, the sentence is grown to
 * the right from the forward table and to the left from the backward table, many times; the candidate
 * that carries the most of the user's keywords and is not a copy of something already said wins.
 *
 * This is the most likely mechanism behind Compishco's "it improvises, it is influenced by the words
 * used, it gains a personality": it speaks with the words it was spoken to with. Everything is
 * fixed-size: the tables, the dictionary (capped) and the set of seen sentences.
 */
class Dogaclama(private val seed: Long = 1L, buckets: Int = 2048, slots: Int = 8) {
    private val f2 = FixedTable(buckets, slots)
    private val f1 = FixedTable(buckets, slots)
    private val b2 = FixedTable(buckets, slots)
    private val b1 = FixedTable(buckets, slots)
    private val dict = LinkedHashMap<Int, String>()
    /** How often each dictionary word was heard: rare words are the interesting keywords (MegaHAL's "surprise"). */
    private val occ = HashMap<Int, Int>()
    /** Dictionary words seen in lowercase mid-sentence: never shown capitalized. */
    private val common = HashSet<Int>()
    private val seen = IntArray(SEEN) // hashes of sentences learned, ring buffer
    private var seenAt = 0
    private var rnd = Random(seed)
    /** Hashes of Kompi's own last replies: it should not say the same thing twice in a row. */
    private val said = ArrayDeque<Int>()

    private fun h(word: String): Int = (Hv.hash64(word) xor (Hv.hash64(word) ushr 32)).toInt().let { if (it == START || it == END) it + 7 else it }
    private fun pair(a: Int, b: Int): Int = a * 31 + b * 1_000_003 + 17

    /** The words of a sentence as they were written (case kept, punctuation split off). */
    private fun rawTokens(sentence: String): List<String> =
        sentence.replace(Regex("[\"“”()…]"), " ").replace(Regex("([,.!?])"), " $1 ")
            .split(Regex("\\s+")).filter { it.isNotBlank() }

    private fun tokens(sentence: String): List<String> = rawTokens(sentence).map { Turkish.lowercase(it) }

    /**
     * Learns [raw] under its lowercase key. A word seen capitalized in the middle of a sentence
     * ("…Türkiye teknoloji…") is a name and keeps its capital when spoken, unless it has also been seen
     * in lowercase mid-sentence ("bir", "her"): then it is a common word.
     */
    private fun remember(raw: String, midSentence: Boolean): Int {
        val word = Turkish.lowercase(raw)
        val id = h(word)
        val capital = raw.first().isUpperCase() && raw.any(Char::isLowerCase)
        if (midSentence && !capital) common += id
        val display = when {
            id in common -> word
            midSentence && capital -> raw
            else -> dict[id] ?: word
        }
        dict.remove(id)
        dict[id] = display
        occ[id] = (occ[id] ?: 0) + 1
        if (dict.size > DICT_MAX) dict.keys.first().let { dict.remove(it); occ.remove(it); common.remove(it) }
        return id
    }

    /** Learns one sentence (or several, split at . ! ?). */
    fun learn(text: String) {
        for (s in text.split(Regex("(?<=[.!?])\\s+"))) {
            val raw = rawTokens(s)
            if (raw.size < 3) continue
            val t = raw.map { Turkish.lowercase(it) }
            val ids = listOf(START) + raw.mapIndexed { i, w -> remember(w, i > 0 && raw[i - 1] !in setOf(".", "!", "?")) } + END
            for (i in 1 until ids.size) {
                f1.add(ids[i - 1], ids[i])
                b1.add(ids[i], ids[i - 1])
                if (i >= 2) {
                    f2.add(pair(ids[i - 2], ids[i - 1]), ids[i])
                    b2.add(pair(ids[i], ids[i - 1]), ids[i - 2])
                }
            }
            seen[seenAt] = sentenceHash(t)
            seenAt = (seenAt + 1) % SEEN
        }
    }

    private fun sentenceHash(t: List<String>) = Hv.hash64(t.filter { it.any(Char::isLetter) }.joinToString(" ") { Turkish.lowercase(it) }).toInt()

    /** Whether any learned word has this normalized root ("fenerbahce" knows "Fenerbahçe"). */
    fun knows(word: String): Boolean {
        val k = Turkish.normalize(word)
        return dict.entries.any { (id, w) -> Turkish.normalize(w).let { it == k || (it.startsWith(k) && it.length - k.length <= 4) } && f1.has(id) }
    }

    /** One grown sentence and how many times the walk had to fall back from a two-word to a one-word context. */
    private class Grown(val ids: List<Int>, val backoffs: Int, val ended: Boolean)

    /** Grows one sentence around [seedWord]: to the right with the forward tables, to the left with the backward ones. */
    private fun grow(seedWord: Int): Grown? {
        var backoffs = 0
        val right = mutableListOf(seedWord)
        var prev = b1.next(seedWord, rnd) ?: START
        val leftAnchor = prev
        var cur = seedWord
        var ended = false
        while (right.size < MAX_LEN) {
            val nxt = f2.next(pair(prev, cur), rnd) ?: f1.next(cur, rnd)?.also { backoffs++ } ?: return null
            if (nxt == END) { ended = true; break }
            right += nxt; prev = cur; cur = nxt
        }
        val left = mutableListOf<Int>()
        var a = seedWord
        var b = leftAnchor
        if (b != START) {
            left += b
            while (left.size + right.size < MAX_LEN) {
                val p = b2.next(pair(a, b), rnd) ?: b1.next(b, rnd)?.also { backoffs++ } ?: return null
                if (p == START) break
                left += p; a = b; b = p
            }
        }
        return Grown(left.reversed() + right, backoffs, ended)
    }

    private fun weight(id: Int): Double = 1.0 / (1.0 + kotlin.math.ln((occ[id] ?: 1).toDouble()))

    private fun idsFor(keys: List<String>): List<Int> = dict.entries.filter { (_, w) ->
        val n = Turkish.normalize(w)
        n.length >= 3 && keys.any { k -> k.length >= 3 && (n == k || (n.startsWith(k) && n.length - k.length <= 4)) }
    }.map { it.key }.filter { f1.has(it) }

    /**
     * An improvised reply about [keywords] (normalized roots or words), or null when nothing known
     * connects to them. [context] (the running topic) counts half as much as the words just said.
     * [avoid] holds the user's own sentence (and its reflected form), never echoed back.
     */
    fun reply(keywords: List<String>, avoid: Collection<String> = emptyList(), tries: Int = 60, context: List<String> = emptyList()): String? {
        val factor = HashMap<Int, Double>()
        for (id in idsFor(context)) factor[id] = CONTEXT_WEIGHT
        for (id in idsFor(keywords)) factor[id] = 1.0
        val keyIds = factor.keys.toList()
        if (keyIds.isEmpty()) return null
        fun w(id: Int) = weight(id) * (factor[id] ?: 0.0)
        val avoidHashes = avoid.map { sentenceHash(tokens(it)) }.toSet()
        var best: Pair<List<Int>, Double>? = null
        var bestRepeat: Pair<List<Int>, Double>? = null
        lastNovel = false
        repeat(tries) {
            // Rare keywords are picked as seeds more often: "hava" before "güzel".
            val seedId = pickWeighted(keyIds, ::w)
            val g = grow(seedId) ?: return@repeat
            val s = g.ids
            val words = s.mapNotNull { dict[it] }
            if (words.size != s.size || words.size < 4 || !g.ended) return@repeat
            val hash = sentenceHash(words)
            if (hash in avoidHashes) return@repeat
            val relevance = keyIds.filter { it in s }.sumOf { w(it) } * 4.0
            val novel = seen.none { it == hash }
            val repeats = words.size - words.toSet().size
            // A new combination is welcome only while it stays on two-word context the whole way;
            // every fall-back to one word is where sentences come apart ("Mutfakta en güzel sofrasıdır").
            val score = relevance + (if (novel) NOVELTY else 0.0) - g.backoffs * BACKOFF_COST - repeats * 1.0 -
                (if (words.size > 16) (words.size - 16) * 0.5 else 0.0) + rnd.nextDouble() * 0.3
            if (hash in said) {
                // Said recently: kept only as a last resort, and never the very last reply again.
                if (hash != said.lastOrNull() && (bestRepeat == null || score > bestRepeat!!.second)) bestRepeat = s to score
                return@repeat
            }
            if (best == null || score > best!!.second) { best = s to score; lastNovel = novel; lastBackoffs = g.backoffs }
        }
        val chosen = best?.first ?: bestRepeat?.first ?: return null
        val words = chosen.mapNotNull { dict[it] }
        said.addLast(sentenceHash(words)); if (said.size > RECENT) said.removeFirst()
        return render(words)
    }

    /** Whether the last [reply] was a new sentence (not one learned word for word), and its fall-backs. */
    var lastNovel = false; private set
    var lastBackoffs = 0; private set

    private fun pickWeighted(ids: List<Int>, w: (Int) -> Double): Int {
        val total = ids.sumOf(w)
        var r = rnd.nextDouble() * total
        for (id in ids) { r -= w(id); if (r <= 0) return id }
        return ids.last()
    }

    private fun render(words: List<String>): String {
        val sb = StringBuilder()
        for (w in words) {
            if (sb.isNotEmpty() && w !in setOf(",", ".", "!", "?")) sb.append(' ')
            sb.append(w)
        }
        var s = sb.toString().trim().trimStart(',', '.', '!', '?').trim()
        if (s.isEmpty()) return s
        s = s.replaceFirstChar { if (it == 'i') 'İ' else it.uppercaseChar() }
        if (s.last() !in ".!?") s += "."
        return s
    }

    /** Fixed: the four tables + the capped dictionary + the seen ring. */
    val maxSizeBytes: Int get() = 4 * f1.sizeBytes + DICT_MAX * (4 + AVG_WORD) + SEEN * 4

    companion object {
        private const val START = 1
        private const val END = 2
        const val MAX_LEN = 18
        const val DICT_MAX = 6000
        const val SEEN = 2048
        const val AVG_WORD = 9
        const val NOVELTY = 0.8
        const val RECENT = 12
        const val BACKOFF_COST = 1.5
        /** Topic words carried over from earlier turns weigh this much against the words just said. */
        const val CONTEXT_WEIGHT = 0.5
    }
}
