package io.github.ahmetdurmus1218.jarvis.core.knowledge

import io.github.ahmetdurmus1218.jarvis.core.text.HtmlText
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import kotlin.math.ln

/** A piece of an article that speaks about what was asked. */
data class WikiPassage(val title: String, val path: String, val text: String, val source: String = "", val score: Double = 0.0)

/**
 * What a question asks the encyclopedia (D143). The library's word search wants every word of a query on one page, so
 * "Ankara ne zaman başkent oldu?" found ice hockey leagues ("zaman", "oldu") and not the page called Ankara.
 */
class WikiQuestion(question: String) {
    val text: String = question

    /** The words that say something, as typed: "Ankara", "başkent". */
    val words: List<String> = WikiQuery.clean(question).split(' ').filter { w -> w.length > 1 && Turkish.normalize(w) !in EMPTY }

    /** Each word by its root, and by the noun of the same thing: "fethetti" is also "fetih". */
    val roots: List<Set<String>> = words.map { w -> (listOf(w) + forms(w) + sameThing(w)).flatMap { Terms.roots(it) }.toSet() }.filter { it.isNotEmpty() }.distinct()

    /** Proper names: "Mona Lisa", "Nemrut Dağı", "15 Temmuz Şehitler Köprüsü". */
    val names: List<String> = names(question)

    /** The names as the pages write them: "II. Dünya Savaşı" for "İkinci Dünya Savaşı". */
    val numberedNames: List<String> = names.mapNotNull(::numbered)

    /** What the answer must look like, when the question says so. */
    val wants: Regex? = WANTS.firstOrNull { it.first.containsMatchIn(Turkish.normalize(question)) }?.second

    /** Searches for the pages' titles: the names, then each word by itself, as typed and as its root. */
    val titleSearches: List<String> = buildList {
        addAll(numberedNames)
        addAll(names)
        // "Atatürk Samsun'a çıktı": two names side by side are also looked up apart.
        names.filter { ' ' in it }.flatMapTo(this) { n -> n.split(' ').filter { it.length > 2 } }
        add(words.joinToString(" "))
        val rest = words.filter { w -> names.none { w in it.split(' ') } }.sortedByDescending { it.length }
        // "İstanbul fethi" is the page "İstanbul'un Fethi".
        names.take(2).forEach { n -> rest.take(3).forEach { w -> add("$n ${forms(w).firstOrNull() ?: w}") } }
        rest.forEach { w -> add(w); addAll(forms(w)) }
    }.filter { it.length > 1 }.distinct()

    /** "İkinci Dünya Savaşı" is the page "II. Dünya Savaşı". */
    private fun numbered(name: String): String? = name.split(' ').let { w ->
        val n = ORDINALS.indexOf(Turkish.normalize(w[0])).takeIf { it >= 0 && w.size > 1 } ?: return null
        (listOf(ROMAN[n]) + w.drop(1)).joinToString(" ")
    }

    /** Searches in the text: everything, then the names with one word at a time, then two words at a time. */
    val textSearches: List<String> = buildList {
        add(words.joinToString(" "))
        val rest = words.filter { w -> names.none { w in it.split(' ') } }
        names.forEach { n -> rest.forEach { w -> (listOf(w) + forms(w)).forEach { add("$n $it") } } }
        words.indices.forEach { i -> (i + 1 until words.size).forEach { add(words[i] + " " + words[it]) } }
    }.filter { it.isNotBlank() }.distinct()

    companion object {
        /** The word without its endings, in the shapes a page would be called: "gezegeni" → "gezegen", "altının" → "altın", "fethetti" → "fethi". */
        private fun forms(word: String): List<String> {
            val root = root(word)
            val noun = DOES.find(Turkish.lowercase(word))?.groupValues?.get(1)?.let { it + if (it.last { c -> c in "aıoueiöü" } in "aıou") "ı" else "i" }?.takeIf(::known)
            return (Terms.owners(word) + listOfNotNull(noun, root)).filter { Turkish.normalize(it) != Turkish.normalize(word) }.distinct()
        }

        /** What a page calls the same event: asked "ne zaman bitti?", it speaks of the "bitiş tarihi". */
        private fun sameThing(word: String): List<String> = Turkish.normalize(word).let { w -> EVENTS.firstOrNull { it.first.matches(w) }?.second }.orEmpty()

        private val EVENTS = listOf(
            Regex("bit(?:ti|mis|er)\\w*") to listOf("bitiş", "bitirdi", "sonlandı"),
            Regex("basla(?:di|mis|r)\\w*") to listOf("başlangıç"),
            Regex("ol(?:du|mus)") to listOf("ölüm", "vefat"),
            Regex("dog(?:du|mus)\\w*") to listOf("doğum"),
            Regex("kurul(?:du|mus)\\w*") to listOf("kuruluş"),
        )

        /** "fethetti", "keşfeden", "reddedildi": the noun before the "etmek". */
        private val DOES = Regex("^(\\p{L}*[aıoueiöü]\\p{L}*)(?:et(?:ti|mi|me)|ed(?:er|en|il|iyor|ecek|ip))\\p{L}*$")

        private fun known(word: String): Boolean = runCatching { io.github.ahmetdurmus1218.jarvis.core.text.TurkishWords.installed?.root(word) }.getOrNull() != null

        private fun isName(word: String): Boolean = runCatching { io.github.ahmetdurmus1218.jarvis.core.text.TurkishWords.installed?.isName(word) }.getOrNull() == true

        private fun root(word: String): String? = runCatching {
            io.github.ahmetdurmus1218.jarvis.core.text.TurkishWords.installed?.root(Turkish.lowercase(word))
        }.getOrNull()?.takeIf { Turkish.normalize(it) != Turkish.normalize(word) }

        /** Words that only shape the question; no page is about them. Normalized. */
        private val EMPTY = setOf(
            "zaman", "yil", "yilda", "yili", "yillarda", "tarih", "tarihte", "gun", "gunu", "kadar", "en", "ilk", "oldu", "olur", "olan", "olarak", "var", "vardir", "yok",
            "demek", "denir", "ad", "adi", "ismi", "ile", "ve", "veya", "bir", "bu", "su", "o", "icin", "gibi", "daha", "cok", "acaba", "peki", "yapildi", "yapilir", "ettigi", "eden", "etti", "iste",
        ).minus("su")

        private val ORDINALS = listOf("birinci", "ikinci", "ucuncu", "dorduncu", "besinci", "altinci", "yedinci", "sekizinci", "dokuzuncu", "onuncu")
        private val ROMAN = listOf("I.", "II.", "III.", "IV.", "V.", "VI.", "VII.", "VIII.", "IX.", "X.")

        private const val YEAR = "\\b(?:1\\d{3}|20\\d{2})\\b"
        private val WANTS = listOf(
            Regex("\\bne zaman|hangi (?:yil|tarih)|kac yilinda|hangi gun") to Regex(YEAR),
            Regex("\\bkac|ne kadar") to Regex("\\d"),
        )

        private val token = Regex("[^\\s,.;:!?()\"“”«»]+")

        internal fun names(question: String): List<String> {
            val out = mutableListOf<String>()
            val run = mutableListOf<String>()
            fun close() { if (run.any { it[0].isLetter() }) out += run.joinToString(" "); run.clear() }
            val all = token.findAll(question).map { it.value }.toList()
            all.forEachIndexed { i, t ->
                val base = t.substringBefore('\'').substringBefore('’')
                val next = all.getOrNull(i + 1)
                val capital = base.firstOrNull()?.isUpperCase() == true
                val opensName = base.firstOrNull()?.isDigit() == true && run.isEmpty() && next?.firstOrNull()?.isUpperCase() == true
                // The first word of a sentence is always written with a capital: it is a name only if something else says so.
                val sure = i > 0 || base.length < t.length || next?.firstOrNull()?.isUpperCase() == true || base.length > 1 && base.all { it.isUpperCase() } ||
                    capital && isName(base)
                if (base.isNotEmpty() && ((capital && sure && Turkish.normalize(base) !in ASKS) || opensName)) run += base else close()
                if (base.length < t.length) close()
            }
            close()
            return out.distinct()
        }

        private val ASKS = setOf("kim", "ne", "nerede", "hangi", "kac", "nasil", "rick", "neden", "nicin")
    }
}

/** What was found: the pages, best first, and the pieces of them that speak about the question, best first. */
data class WikiLookup(
    val hits: List<WikiHit>,
    val lead: WikiArticle?,
    val passages: List<WikiPassage>,
    /** Words of the question that stand nowhere in the whole library: "Zorvanya". Made up, or typed wrong. */
    val unknown: List<String> = emptyList(),
)

/** Finds the pages a question leads to and the pieces of them that answer it. */
internal class WikiFinder(private val backend: ZimBackend, private val sourceOf: (String) -> String?) {

    suspend fun find(question: String): WikiLookup {
        val unknown = unknown(WikiQuestion(question))
        val q = WikiQuestion(unknown.fold(question) { text, w -> text.replace(w, " ") })
        // "Zorvanya'nın başkenti": a page about capitals is no answer. A slip in "yükseklii" is only left out.
        if (unknown.isNotEmpty() && (q.words.isEmpty() || unknown.any { it[0].isUpperCase() })) return WikiLookup(emptyList(), null, emptyList(), unknown)
        val pages = pages(question, q)
        // "ANKARA" only leads on to "Ankara": the same page twice would take the place of another.
        val read = mutableListOf<Pair<WikiHit, String>>()
        for (h in pages.take(PAGES * 2)) {
            if (read.size >= PAGES) break
            val (html, title) = runCatching { backend.article(h.path) }.getOrNull() ?: continue
            if (read.none { it.first.title == title && it.first.source == h.source }) read += h.copy(title = title) to HtmlText.toText(html)
        }
        if (read.isEmpty()) return WikiLookup(pages.take(SHOWN), null, emptyList(), unknown)
        val roots = q.roots
        val english = SearchTerms.toEnglish(question)?.let { Terms.roots(it) }.orEmpty().distinct().map(::setOf)
        val ranked = (rank(q, roots, read) + if (english.isEmpty()) emptyList() else rank(q, english, read.filter { it.first.path.startsWith(ZimLibrary.PREFIX) }))
            .sortedByDescending { it.score }
        // "İkinci Dünya Savaşı", "Mona Lisa": the page called exactly that leads, however often others speak of it. One word is
        // too little: "Türkiye'nin en uzun nehri" is not answered by the beginning of the page "Türkiye".
        val called = (q.numberedNames + q.names).filter { ' ' in it }.map(Turkish::normalize)
        val best = read.firstOrNull { Turkish.normalize(it.first.title) in called } ?: ranked.firstOrNull()?.path?.let { p -> read.first { it.first.path == p } } ?: read.first()
        // "Atatürk kimdir?" asks for the page itself, "Everest ne kadar yüksek?" for one line of it.
        val inTitle = Terms.roots(best.first.title).toSet()
        val topic = roots.all { r -> r.any { it in inTitle } }
        val leadChars = if (topic) Wikipedia.FIRST_ARTICLE_CHARS else LEAD_CHARS
        val lead = WikiArticle(best.first.title, best.first.path, cut(best.second, leadChars))
        val passages = mutableListOf<WikiPassage>()
        var room = (TOTAL_CHARS - lead.text.length)
        for (p in ranked) {
            if (passages.size >= PASSAGES || p.text.length > room) continue
            if (passages.count { it.path == p.path } >= PER_PAGE) continue
            if (p.path == lead.path && p.text.take(60) in lead.text) continue
            passages += p
            room -= p.text.length
        }
        val order = (listOf(best.first.path) + passages.map { it.path }).distinct()
        return WikiLookup(order.mapNotNull { path -> read.firstOrNull { it.first.path == path }?.first }.take(SHOWN), lead, passages, unknown)
    }

    suspend fun unknown(q: WikiQuestion): List<String> = q.words.filter { w ->
        w.length >= 4 && w.all { it.isLetter() } && nowhere { backend.titleSearch(w, 1) } && nowhere { backend.fullTextSearch(w, 1) }
    }.takeIf { it.isNotEmpty() && !nowhere { backend.fullTextSearch(EVERYWHERE, 1) } }.orEmpty()

    /** A search that failed is no proof. */
    private suspend fun nowhere(search: suspend () -> List<WikiHit>): Boolean = runCatching { search().isEmpty() }.getOrDefault(false)

    /** Pages of every search, the ones several searches agree on first; a page called exactly what was asked about wins. */
    private suspend fun pages(question: String, q: WikiQuestion): List<WikiHit> {
        val score = LinkedHashMap<String, Double>()
        val hit = HashMap<String, WikiHit>()
        val named = (q.names + q.titleSearches.take(1) + q.words.joinToString(" ")).map(Turkish::normalize).toSet()
        fun add(hits: List<WikiHit>, weight: Double) = hits.forEachIndexed { rank, h ->
            hit.getOrPut(h.path) { h }
            val exact = if (Turkish.normalize(h.title) in named) EXACT else 0.0
            score[h.path] = maxOf(score[h.path] ?: 0.0, exact) + weight / (RANK + rank + 1)
        }
        for (s in q.titleSearches.take(TITLE_SEARCHES)) add(runCatching { backend.titleSearch(s, 4) }.getOrDefault(emptyList()), 1.0)
        for (s in q.textSearches.take(TEXT_SEARCHES)) add(runCatching { backend.fullTextSearch(s, 6) }.getOrDefault(emptyList()), 1.0)
        if (score.isEmpty()) add(runCatching { backend.fullTextSearch(WikiQuery.clean(question), SHOWN) }.getOrDefault(emptyList()), 1.0)
        return score.entries.sortedByDescending { it.value }.mapNotNull { hit[it.key] }
    }

    /** Neighbouring words of the question that are neighbours in [text] too: "en büyük gezegen" says more than the three words apart. */
    private fun pairs(text: String): Set<String> = Turkish.normalize(text.replace('’', '\'').replace(Regex("'\\p{L}+"), " ")).split(Regex("[^a-z0-9]+"))
        .filter { it.isNotEmpty() }.map { it.take(5) }.zipWithNext { a, b -> if (HELPER.matches(a) || HELPER.matches(b)) null else "$a $b" }.filterNotNull().toSet()

    private fun rank(q: WikiQuestion, roots: List<Set<String>>, pages: List<Pair<WikiHit, String>>): List<WikiPassage> {
        class Piece(val hit: WikiHit, val pageRank: Int, val text: String, val terms: List<String>, val title: Set<String>, val titleShare: Double)
        val pieces = pages.flatMapIndexed { i, (h, text) ->
            val title = Terms.roots(h.title).toSet()
            // "Ankara" is all about Ankara, "Başkent Üniversitesi Ankara Hastanesi" only a quarter.
            val share = if (title.isEmpty()) 0.0 else title.count { t -> roots.any { t in it } }.toDouble() / title.size
            split(text).map { Piece(h, i, it, Terms.roots(it), title, share) }
        }
        if (pieces.isEmpty()) return emptyList()
        val n = pieces.size.toDouble()
        val average = pieces.sumOf { it.terms.size } / n
        val idf = roots.associateWith { r -> val k = pieces.count { p -> p.terms.any { it in r } }; ln(1.0 + (n - k + 0.5) / (k + 0.5)) }
        val asked = pairs(q.text)
        val named = (q.names + q.numberedNames).map(Turkish::normalize).toSet()
        return pieces.map { p ->
            var score = 0.0
            var covered = 0
            for (r in roots) {
                val f = p.terms.count { it in r }
                val inTitle = r.any { it in p.title }
                if (f == 0 && !inTitle) continue
                covered++
                val tf = f.toDouble().let { it / (it + WORD * (0.25 + 0.75 * p.terms.size / average)) }.let { if (inTitle) it + IN_TITLE * p.titleShare else it }
                score += idf.getValue(r) * tf
            }
            if (roots.isNotEmpty()) score *= covered.toDouble() / roots.size
            if (q.wants?.containsMatchIn(p.text) == true) score *= WANTED
            if (asked.isNotEmpty() && score > 0) score *= 1.0 + PHRASE * pairs(p.text).count { it in asked }
            // Lists of names and tables of scores say little about anything.
            if (p.text.count { it == '•' || it == '|' } > 3 || p.text.count { it == '\n' } > 7) score *= LIST
            if (Turkish.normalize(p.hit.title) in named) score *= NAMED
            score *= 1.0 + 0.4 / (1 + p.pageRank)
            WikiPassage(p.hit.title, p.hit.path, p.text, sourceOf(p.hit.path) ?: p.hit.source, score)
        }.filter { it.score > 0 }.sortedByDescending { it.score }
    }

    companion object {
        const val PAGES = 8
        const val SHOWN = 5
        const val PASSAGES = 5
        const val PIECE_CHARS = 550
        const val LEAD_CHARS = 700
        const val TOTAL_CHARS = 3_600
        const val TITLE_SEARCHES = 10
        const val TEXT_SEARCHES = 8
        private const val RANK = 4

        /** Stands in every Turkish encyclopedia: when even this is not found, the search itself is not working. */
        private const val EVERYWHERE = "Türkiye"
        private const val EXACT = 0.5
        private const val PHRASE = 0.4
        private const val WORD = 0.5
        private const val IN_TITLE = 0.6
        private const val LIST = 0.6
        private const val WANTED = 1.6
        private const val NAMED = 1.4
        private const val PER_PAGE = 3

        /** "ilan edildi" is said of anything. */
        private val HELPER = Regex("(?:et|ed|ol|yap)\\w*|ne|zaman|kim|hangi|nasil|kac")

        private val sentenceEnd = Regex("(?<=[.!?])\\s+")

        /** Pieces of at most about [PIECE_CHARS], whole lines and sentences, with their section's heading. */
        internal fun split(text: String): List<String> {
            val out = mutableListOf<String>()
            var heading = ""
            val now = StringBuilder()
            fun close() { if (now.length > 20) out += (if (heading.isEmpty()) "" else "$heading: ") + now.toString().trim(); now.clear() }
            for (line in text.lines()) {
                if (line.startsWith("## ")) { close(); heading = line.drop(3); continue }
                for (s in if (line.length <= PIECE_CHARS) listOf(line) else line.split(sentenceEnd).flatMap { it.chunked(PIECE_CHARS) }) {
                    if (now.length + s.length > PIECE_CHARS) close()
                    if (now.isNotEmpty()) now.append(if (now.last() in ".!?:") ' ' else '\n')
                    now.append(s)
                }
            }
            close()
            return out
        }

        /** The first [chars], ended at a sentence. */
        internal fun cut(text: String, chars: Int): String {
            if (text.length <= chars) return text
            val part = text.take(chars)
            val end = maxOf(part.lastIndexOf(". "), part.lastIndexOf(".\n"), part.lastIndexOf('\n'))
            return if (end > chars / 2) part.take(end + 1).trim() else part
        }
    }
}
