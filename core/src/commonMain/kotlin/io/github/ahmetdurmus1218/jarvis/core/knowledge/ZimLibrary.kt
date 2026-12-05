package io.github.ahmetdurmus1218.jarvis.core.knowledge

import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish

/** One offline book (a ZIM): the Turkish Wikipedia, MDWiki, iFixit… */
class ZimBook(
    /** The book's lock group ("wiki-tr", "kitap-saglik"); also the prefix of its paths. */
    val id: String,
    /** Short name shown with every hit and source: "Türkçe Wikipedia", "Sağlık: MDWiki". */
    val label: String,
    val backend: ZimBackend,
    /** An English book: a Turkish query is searched with its English words ([SearchTerms]) first. */
    val english: Boolean = false,
)

/**
 * The offline library: every installed book behind one [ZimBackend], so wiki_ara / wiki_oku, the idle
 * research and the source chips work across all of them.
 *
 * The first book (the Turkish Wikipedia) keeps its plain paths ("Atatürk"), exactly as before, so saved
 * notes and sources still open. Every other book's paths carry its id: "@kitap-saglik/Diabetes".
 */
class ZimLibrary(private val books: List<ZimBook>) : ZimBackend, AutoCloseable {

    /** The books whose verified ZIM is installed right now (a download can finish while Rick runs). */
    fun installed(): List<ZimBook> = books.filter { runCatching { it.backend.isReady() }.getOrDefault(false) }

    override fun isReady(): Boolean = installed().isNotEmpty()

    override suspend fun titleSearch(query: String, limit: Int): List<WikiHit> = merged(query, limit) { b, q -> b.backend.titleSearch(q, limit) }

    override suspend fun fullTextSearch(query: String, limit: Int): List<WikiHit> = merged(query, limit) { b, q -> b.backend.fullTextSearch(q, limit) }

    override suspend fun article(path: String): Pair<String, String>? {
        val (book, inner) = route(path) ?: return null
        if (!book.backend.isReady()) return null
        return book.backend.article(inner)
    }

    /** Stops what the books started (on the PC, one local kiwix-serve per opened book). */
    override fun close() {
        books.forEach { b -> runCatching { (b.backend as? AutoCloseable)?.close() } }
    }

    /** The book a [path] belongs to and the path inside that book. */
    fun route(path: String): Pair<ZimBook, String>? {
        if (path.startsWith(PREFIX)) {
            val id = path.removePrefix(PREFIX).substringBefore('/')
            val book = books.firstOrNull { it.id == id } ?: return null
            return book to path.removePrefix("$PREFIX$id/")
        }
        val first = books.firstOrNull() ?: return null
        return first to path
    }

    /** The label of the book a [path] belongs to ("Türkçe Wikipedia" for plain paths). */
    fun labelOf(path: String): String? = route(path)?.first?.label

    /**
     * Hits from every installed book: an exact title match from any book first, then the books' hits
     * taken in turn (Wikipedia, then the others), so one large book cannot push the rest out.
     */
    private suspend fun merged(query: String, limit: Int, search: suspend (ZimBook, String) -> List<WikiHit>): List<WikiHit> {
        val english = SearchTerms.toEnglish(query)
        val perBook = installed().map { b ->
            // An English book is searched with the English words first, then (if that finds nothing) as asked.
            val hits = if (b.english && english != null) {
                runCatching { search(b, english) }.getOrDefault(emptyList()).ifEmpty { runCatching { search(b, query) }.getOrDefault(emptyList()) }
            } else {
                runCatching { search(b, query) }.getOrDefault(emptyList())
            }
            hits.map { h -> h.copy(path = outerPath(b, h.path), source = b.label) }
        }
        val wanted = setOfNotNull(Turkish.normalize(query), english?.let(Turkish::normalize))
        val exact = perBook.flatten().filter { Turkish.normalize(it.title) in wanted }
        val interleaved = buildList {
            val longest = perBook.maxOfOrNull { it.size } ?: 0
            for (i in 0 until longest) perBook.forEach { hits -> hits.getOrNull(i)?.let(::add) }
        }
        return (exact + interleaved).distinctBy { it.path }.take(limit)
    }

    private fun outerPath(book: ZimBook, inner: String): String =
        if (book === books.firstOrNull()) inner else "$PREFIX${book.id}/$inner"

    companion object {
        const val PREFIX = "@"

        /** "Türkçe Wikipedia (resimsiz)" → "Türkçe Wikipedia"; "Sağlık: MDWiki tıp…" stays readable. */
        fun labelFor(item: LockedItem): String = item.title.substringBefore(" (").trim()

        /**
         * The library for a platform: one book per locked ZIM group, the Turkish Wikipedia first.
         * [backendFor] opens a book's ZIM (it reports not ready until the file is installed).
         */
        fun of(zims: List<LockedItem>, backendFor: (LockedItem) -> ZimBackend): ZimLibrary {
            val ordered = zims.filter { it.kind == "zim" }.distinctBy { it.group }
                .sortedBy { if (it.group == WIKIPEDIA_GROUP) 0 else 1 }
            return ZimLibrary(ordered.map { ZimBook(it.group, labelFor(it), backendFor(it), english = isEnglish(it)) })
        }

        const val WIKIPEDIA_GROUP = "wiki-tr"

        /** Kiwix names carry the language: "mdwiki_en_all_maxi_2025-11.zim". */
        fun isEnglish(item: LockedItem): Boolean = "_en_" in item.fileName
    }
}
