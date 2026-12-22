package io.github.ahmetdurmus1218.jarvis.core.knowledge

import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import io.github.ahmetdurmus1218.jarvis.core.text.TurkishWords
import io.github.ahmetdurmus1218.jarvis.core.tools.Tool
import io.github.ahmetdurmus1218.jarvis.core.tools.ToolOutput
import io.github.ahmetdurmus1218.jarvis.core.tools.Trust
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.math.ln

/** Where the index is kept (the app's private files; encrypted storage arrives with v0.4). */
interface TextStore {
    fun read(name: String): String?
    fun write(name: String, text: String)
}

@Serializable
data class DocInfo(val id: Long, val title: String, val chunks: Int, val chars: Int, val addedAtMillis: Long)

@Serializable
data class DocChunk(val docId: Long, val ordinal: Int, val text: String)

@Serializable
private data class DocState(val nextId: Long = 1, val docs: List<DocInfo> = emptyList(), val chunks: List<DocChunk> = emptyList())

data class DocHit(val doc: DocInfo, val chunk: DocChunk, val score: Double)

/** Meaning vectors of the pieces (D124), by "docId:ordinal", and the model that made them. */
@Serializable
private data class VectorState(val model: String = "", val vectors: MutableMap<String, String> = mutableMapOf())

/**
 * The user's own documents (PDF/TXT/MD): split into ~700-character pieces and searched with BM25.
 * Turkish words carry many suffixes, so terms are cut to their first five letters ("Ankara'nın",
 * "Ankara'da" → "ankar"), which works well for Turkish retrieval without a dictionary.
 *
 * With a [TextEmbedder] installed (D124) every piece also gets a meaning vector, made in the background and kept
 * next to the index; a search then joins the word matches and the meaning matches (reciprocal rank fusion), so a
 * question finds a passage that says the same thing in other words. Without one, search is word search alone.
 */
class DocumentIndex(private val store: TextStore, private val clock: () -> Long) {
    private val lock = Mutex()
    @kotlin.concurrent.Volatile private var state: DocState = load()
    private var index: InvertedIndex = InvertedIndex(state.chunks)
    private var vectors: VectorState = loadVectors()
    private val decoded = HashMap<String, FloatArray>()
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var fillJob: Job? = null

    private fun load(): DocState = store.read(FILE)?.let { runCatching { json.decodeFromString(DocState.serializer(), it) }.getOrNull() } ?: DocState()

    private fun save() = store.write(FILE, json.encodeToString(DocState.serializer(), state))

    private fun loadVectors(): VectorState =
        store.read(VECTORS)?.let { runCatching { json.decodeFromString(VectorState.serializer(), it) }.getOrNull() } ?: VectorState()

    private fun saveVectors() = store.write(VECTORS, json.encodeToString(VectorState.serializer(), vectors))

    private fun key(c: DocChunk) = "${c.docId}:${c.ordinal}"

    private fun vectorOf(key: String): FloatArray? =
        decoded[key] ?: vectors.vectors[key]?.let(MeaningVectors::decode)?.also { decoded[key] = it }

    fun list(): List<DocInfo> = state.docs

    fun isEmpty(): Boolean = state.docs.isEmpty()

    suspend fun add(title: String, text: String): DocInfo = lock.withLock {
        val clean = text.replace("\r\n", "\n").replace('\u0000', ' ').trim()
        require(clean.isNotBlank()) { "Belgede okunabilir metin yok" }
        require(state.docs.size < MAX_DOCS) { "En fazla $MAX_DOCS belge eklenebilir" }
        val id = state.nextId
        val pieces = Chunker.split(clean)
        require(state.chunks.size + pieces.size <= MAX_CHUNKS) { "Belge dizini dolu; önce eski belgelerden silin" }
        val info = DocInfo(id, title.ifBlank { "Belge $id" }, pieces.size, clean.length, clock())
        state = state.copy(
            nextId = id + 1,
            docs = state.docs + info,
            chunks = state.chunks + pieces.mapIndexed { i, p -> DocChunk(id, i, p) },
        )
        index = InvertedIndex(state.chunks)
        save()
        scheduleMeaning()
        info
    }

    suspend fun remove(id: Long): Boolean = lock.withLock {
        if (state.docs.none { it.id == id }) return@withLock false
        state = state.copy(docs = state.docs.filter { it.id != id }, chunks = state.chunks.filter { it.docId != id })
        index = InvertedIndex(state.chunks)
        save()
        val prefix = "$id:"
        if (vectors.vectors.keys.any { it.startsWith(prefix) }) {
            vectors.vectors.keys.removeAll { it.startsWith(prefix) }
            decoded.keys.removeAll { it.startsWith(prefix) }
            saveVectors()
        }
        true
    }

    /** The question's meaning, outside the lock (a few tens of milliseconds); only when vectors of this model exist. */
    private suspend fun meaningOf(query: String): FloatArray? {
        val embedder = TextEmbedder.installed ?: return null
        val model = embedder.model ?: return null
        if (query.isBlank() || !lock.withLock { vectors.model == model && vectors.vectors.isNotEmpty() }) return null
        return withContext(Dispatchers.Default) { embedder.embed(TextEmbedder.queryPrompt(query), query = true) }
    }

    suspend fun search(query: String, limit: Int = 4): List<DocHit> {
        val model = TextEmbedder.installed?.model
        val asked = meaningOf(query)
        return lock.withLock {
            // Word analysis arrived (or changed) since the index was built: build it again, off the caller's thread.
            if (index.version != TurkishWords.version) {
                val chunks = state.chunks
                index = withContext(Dispatchers.Default) { InvertedIndex(chunks) }
            }
            if (model != null && (vectors.model != model || vectors.vectors.size < state.chunks.size)) scheduleMeaning()
            val byId = state.docs.associateBy { it.id }
            val words = index.search(query, if (asked == null) limit else CANDIDATES)
            val meaning = if (asked == null || vectors.model != model) emptyList() else withContext(Dispatchers.Default) { meaningMatches(asked) }
            val ranked = if (meaning.isEmpty()) words else fuse(words, meaning).take(limit)
            ranked.take(limit).mapNotNull { (chunk, score) -> byId[chunk.docId]?.let { DocHit(it, chunk, score) } }
        }
    }

    /**
     * Whether the user's documents are what [question] is about (D143): Rick then reads them without being told to.
     * Its rare words must be in one piece or in the title; a question about the user's own things ("kiram",
     * "kaskomda") needs fewer of them, since no other source could know the answer.
     */
    suspend fun isAbout(question: String): Boolean {
        val asked = Terms.readings(WikiQuery.clean(question)).filter { r -> r.none { it in ASKING } }
        if (asked.isEmpty() || isEmpty()) return false
        val own = isOwn(question)
        val close = closeness(question) ?: 0.0
        // "Ev sahibimin adı neydi?" shares no word with "Kiraya veren Nermin Aksoy"; its meaning is close (measured, D143).
        if (close >= ABOUT_MEANING || own && asked.size >= 2 && close >= OWN_MEANING) return true
        return lock.withLock {
            val titles = state.docs.associate { it.id to Terms.roots(it.title).toSet() }
            val hits = index.search(WikiQuery.clean(question), 3)
            hits.any { (chunk, _) ->
                val words = Terms.roots(chunk.text).toSet()
                val title = titles[chunk.docId].orEmpty()
                val inTitle = asked.count { r -> r.any { it in title } }
                val covered = asked.count { r -> r.any { it in words || it in title } }.toDouble() / asked.size
                when {
                    inTitle > 0 && covered >= (if (own) 0.3 else 0.6) -> true
                    // "az", "iç": two letters are in every paper and point to none.
                    own -> covered >= 0.4 && asked.any { r -> r.any { it.length > 2 && it in words } }
                    else -> covered >= 0.75 && asked.size >= 2
                }
            }
        }
    }

    /**
     * Whether the documents have anything to do with [question]. The search always finds some piece: "Ay'a ilk kim
     * bastı?" brought a school trip and a car insurance, Rick took them for its sources and said it did not know
     * instead of answering from its own knowledge (D143). One shared title word, two fifths of the words or a close
     * meaning is enough here; [isAbout] asks for more.
     */
    suspend fun isNear(question: String): Boolean {
        if (isEmpty()) return false
        val query = WikiQuery.clean(question)
        val asked = Terms.roots(query).filter { it !in ASKING }.distinct()
        if ((closeness(question) ?: 0.0) >= NEAR_MEANING) return true
        return lock.withLock {
            val titles = state.docs.associate { it.id to Terms.roots(it.title).toSet() }
            index.search(query, 3).any { (chunk, _) ->
                val words = Terms.roots(chunk.text).toSet()
                val title = titles[chunk.docId].orEmpty()
                val shared = asked.filter { it.length > 2 && (it in words || it in title) }
                shared.any { it in title } || (shared.isNotEmpty() && shared.size.toDouble() / asked.size >= 0.4)
            }
        }
    }

    /** How close in meaning the nearest piece is to [question] (0 to 1); null when no meaning model is installed. */
    suspend fun closeness(question: String): Double? {
        val asked = meaningOf(WikiQuery.clean(question)) ?: return null
        return lock.withLock { state.chunks.mapNotNull { c -> vectorOf(key(c))?.let { MeaningVectors.cosine(asked, it) } }.maxOrNull() }
    }

    /** Pieces close in meaning to [asked]: near the best one and above [MIN_MEANING], best first. */
    private fun meaningMatches(asked: FloatArray): List<Pair<DocChunk, Double>> {
        val scored = state.chunks.mapNotNull { c -> vectorOf(key(c))?.let { c to MeaningVectors.cosine(asked, it) } }
        val best = scored.maxOfOrNull { it.second } ?: return emptyList()
        return scored.filter { it.second >= MIN_MEANING && it.second >= best - MEANING_SPREAD }
            .sortedByDescending { it.second }.take(CANDIDATES)
    }

    /** Reciprocal rank fusion: a piece high in either list rises, one high in both rises most. */
    private fun fuse(a: List<Pair<DocChunk, Double>>, b: List<Pair<DocChunk, Double>>): List<Pair<DocChunk, Double>> {
        val score = LinkedHashMap<DocChunk, Double>()
        for (list in listOf(a, b)) list.forEachIndexed { rank, (c, _) -> score[c] = (score[c] ?: 0.0) + 1.0 / (RRF_K + rank + 1) }
        return score.entries.sortedByDescending { it.value }.map { it.key to it.value }
    }

    private fun scheduleMeaning() {
        if (fillJob?.isActive == true) return
        if (TextEmbedder.installed?.model == null) return
        fillJob = background.launch { runCatching { fillMeaning() } }
    }

    /**
     * Gives every piece without a vector its vector, a few at a time so search and adding are never held up.
     * Returns how many were made. Vectors of another model are thrown away first.
     */
    suspend fun fillMeaning(embedder: TextEmbedder? = TextEmbedder.installed): Int {
        val e = embedder ?: return 0
        val model = e.model ?: return 0
        var made = 0
        var unsaved = 0
        var snapshot: DocState? = null
        var titles = emptyMap<Long, String>()
        var cursor = 0
        val failed = HashSet<String>()
        val target = lock.withLock {
            if (vectors.model != model) {
                vectors = VectorState(model)
                decoded.clear()
                saveVectors()
            }
            vectors
        }
        while (true) {
            val batch = lock.withLock {
                if (vectors !== target) return made
                // Only additions and deletions replace the immutable document snapshot.
                if (state !== snapshot) {
                    snapshot = state
                    cursor = 0
                    titles = state.docs.associate { it.id to it.title }
                }
                buildList {
                    while (size < BATCH && cursor < state.chunks.size) {
                        val c = state.chunks[cursor++]
                        val k = key(c)
                        if (k !in target.vectors && k !in failed) add(c)
                    }
                }
            }
            if (batch.isEmpty()) break
            val out = batch.map { c ->
                val text = TextEmbedder.documentPrompt(titles[c.docId], c.text)
                c to e.embed(text, query = false)?.let(MeaningVectors::shorten)?.let(MeaningVectors::encode)
            }
            lock.withLock {
                if (vectors !== target) return made
                val live = if (state === snapshot) null else state.docs.mapTo(HashSet()) { it.id }
                for ((c, value) in out) {
                    val k = key(c)
                    if (value == null) failed += k
                    else if ((live == null || c.docId in live) && k !in target.vectors) {
                        target.vectors[k] = value
                        made++
                        unsaved++
                    }
                }
                // Keep the existing encrypted JSON format. Double the checkpoint interval
                // as the index grows instead of rewriting the whole file every 256 pieces.
                if (unsaved >= maxOf(SAVE_EVERY, target.vectors.size - unsaved)) {
                    saveVectors()
                    unsaved = 0
                }
            }
            if (out.all { it.second == null }) break
        }
        if (unsaved > 0) lock.withLock { if (vectors === target) saveVectors() }
        return made
    }

    /** How many pieces have a meaning vector (for the Models screen and tests). */
    suspend fun meaningCount(): Int = lock.withLock { vectors.vectors.size }

    /** Every piece of document [id], in order (for reading a whole document). */
    suspend fun chunksOf(id: Long): List<DocChunk> = lock.withLock { state.chunks.filter { it.docId == id }.sortedBy { it.ordinal } }

    /**
     * The document a request names: by title (accents and case ignored), else the only document,
     * else the one whose pieces match [fallbackQuery] best.
     */
    suspend fun find(title: String?, fallbackQuery: String): DocInfo? {
        val docs = list()
        if (docs.isEmpty()) return null
        val want = title?.let { Turkish.normalize(it).trim() }.orEmpty()
        if (want.isNotEmpty()) {
            docs.firstOrNull { Turkish.normalize(it.title).trim() == want }?.let { return it }
            docs.firstOrNull { Turkish.normalize(it.title).contains(want) || want.contains(Turkish.normalize(it.title).trim()) }?.let { return it }
        }
        if (docs.size == 1) return docs[0]
        return search(fallbackQuery, 8).groupBy { it.doc.id }.maxByOrNull { (_, hits) -> hits.sumOf { it.score } }?.value?.first()?.doc
    }

    companion object {
        /** The user's own things: "sözleşmem", "kiramı", "poliçemde", "evimin". */
        private val OWN = Regex("\\b(?:benim|bizim|belge\\w*|dosya\\w*)\\b|\\b\\w{2,}(?:[iuao]m|em|imiz|umuz|miz|muz)(?:i|u|in|un|a|e|da|de|dan|den|la|le)?\\b")

        fun isOwn(question: String): Boolean = OWN.findAll(Turkish.normalize(question)).any { m ->
            // "iklim", "atom" end like "kiram" but belong to nobody.
            runCatching { TurkishWords.installed?.root(m.value) }.getOrNull()?.let(Turkish::normalize) != m.value
        }

        /** Words that only ask; they say nothing about which document. */
        private val ASKING = setOf("zaman", "ne", "kim", "kac", "ol", "olmak", "et", "etmek", "yap", "yapmak", "var", "yok", "demek", "de", "ad", "adi", "gun", "ay", "yil", "saat", "iste", "istemek",
            // Said to Rick, not about a paper: "önerir misin", "ne sordum", "ne yazıyor".
            "onermek", "oner", "onerir", "sormak", "sor", "sordu", "soylemek", "soyle", "anlatmak", "anlat", "yazmak", "yaz", "yaziy", "hatirlamak", "hatir",
            // "Altının simgesi" is no reason to open a paper that says "altı ayda bir".
            "kacta", "kaca", "kactan", "nere", "son", "lazim", "gerek", "icinde", "ben", "sen",
            "bir", "iki", "uc", "dort", "bes", "alti", "yedi", "sekiz", "dokuz", "on", "yirmi", "otuz", "kirk", "elli", "yuz", "bin", "ilk")

        const val FILE = "documents.json"
        const val VECTORS = "documents.vectors.json"
        private const val CANDIDATES = 30
        private const val BATCH = 16
        private const val SAVE_EVERY = 256
        private const val RRF_K = 60
        /** EmbeddingGemma 2 puts unrelated passages around 0.55, related ones from about 0.65 (probe, D124). */
        private const val MIN_MEANING = 0.6
        private const val MEANING_SPREAD = 0.1

        /** Measured with 170 questions: the ones about the world stay under 0.69, the ones about the papers begin there and mostly pass 0.71 (D143). */
        private const val NEAR_MEANING = 0.70
        private const val ABOUT_MEANING = 0.715
        private const val OWN_MEANING = 0.685
        const val MAX_DOCS = 200
        const val MAX_CHUNKS = 30_000
        private val json = Json { ignoreUnknownKeys = true }
    }
}

/** Paragraph- and sentence-aware pieces of at most [target] characters. */
object Chunker {
    private val sentenceEnd = Regex("(?<=[.!?;:])\\s+")

    fun split(text: String, target: Int = 700): List<String> {
        val paragraphs = text.split(Regex("\\n\\s*\\n")).map { it.replace(Regex("\\s+"), " ").trim() }.filter { it.isNotEmpty() }
        val units = paragraphs.flatMap { p -> if (p.length <= target) listOf(p) else sentences(p, target) }
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        for (u in units) {
            if (cur.isNotEmpty() && cur.length + 1 + u.length > target) {
                out += cur.toString()
                cur.clear()
            }
            if (cur.isNotEmpty()) cur.append(' ')
            cur.append(u)
        }
        if (cur.isNotEmpty()) out += cur.toString()
        return out
    }

    /** Sentences of a long paragraph; a sentence longer than [target] is wrapped at spaces. */
    private fun sentences(p: String, target: Int): List<String> = p.split(sentenceEnd).flatMap { s ->
        if (s.length <= target) listOf(s) else wrap(s, target)
    }

    private fun wrap(s: String, target: Int): List<String> {
        val out = mutableListOf<String>()
        var rest = s
        while (rest.length > target) {
            val cut = rest.lastIndexOf(' ', target).takeIf { it > target / 2 } ?: target
            out += rest.substring(0, cut).trim()
            rest = rest.substring(cut).trim()
        }
        if (rest.isNotEmpty()) out += rest
        return out
    }
}

/** BM25 over chunks (k1 = 1.2, b = 0.75). */
internal class InvertedIndex(private val chunks: List<DocChunk>) {
    /** The word analysis the index was built with (D122); a later one means a rebuild. */
    val version: Int = TurkishWords.version
    private val postings = HashMap<String, MutableList<Pair<Int, Int>>>() // term → (chunk index, frequency)
    private val lengths = IntArray(chunks.size)
    private val avgLength: Double

    init {
        chunks.forEachIndexed { i, c ->
            val terms = Terms.roots(c.text)
            lengths[i] = terms.size
            terms.groupingBy { it }.eachCount().forEach { (t, f) -> postings.getOrPut(t) { mutableListOf() } += i to f }
        }
        avgLength = if (chunks.isEmpty()) 1.0 else lengths.average().coerceAtLeast(1.0)
    }

    fun search(query: String, limit: Int): List<Pair<DocChunk, Double>> {
        val n = chunks.size
        if (n == 0) return emptyList()
        val scores = HashMap<Int, Double>()
        for (t in Terms.roots(query).distinct()) {
            val list = postings[t] ?: continue
            val idf = ln(1.0 + (n - list.size + 0.5) / (list.size + 0.5))
            for ((i, f) in list) {
                val tf = f * (K1 + 1) / (f + K1 * (1 - B + B * lengths[i] / avgLength))
                scores[i] = (scores[i] ?: 0.0) + idf * tf
            }
        }
        return scores.entries.sortedByDescending { it.value }.take(limit).map { chunks[it.key] to it.value }
    }

    private companion object {
        const val K1 = 1.2
        const val B = 0.75
    }
}

/** Turkish-aware terms: normalized, apostrophe suffixes dropped, stop words out, first five letters. */
object Terms {
    private val stop = setOf(
        "ve", "veya", "ile", "bir", "bu", "o", "da", "de", "ki", "mi", "mu", "ne", "icin", "gibi", "daha", "cok",
        "olan", "olarak", "en", "ya", "ama", "fakat", "her", "hem", "kadar", "sonra", "once", "ise", "the", "and", "of", "to",
        "in", "is", "a", "an", "nedir", "kimdir", "nerede", "nasil", "hangi", "kac", "belge", "belgede", "belgemde",
    )
    private val split = Regex("[^\\p{L}\\p{N}]+")

    private val apostropheSuffix = Regex("'\\p{L}+")

    fun of(text: String): List<String> = Turkish.normalize(text.replace('’', '\'').replace(apostropheSuffix, " "))
        .split(split)
        .filter { it.isNotEmpty() && it !in stop && (it.length > 1 || it[0].isDigit()) }
        .map { if (it[0].isDigit()) it else it.take(5) }

    /**
     * Document search words by dictionary root where Turkish word analysis is installed (D122): "evlerinde" meets
     * "ev", "ağaçların" "ağaç", "gidiyorduk" "gitmek", and "bilgisayar" no longer meets "bilgi". A word typed
     * without Turkish letters ("kitaplarimizdan") is analysed with them put back. Unknown words, and everything
     * when no analysis is installed, keep the five-letter rule of [of]. Not used for anything saved to disk.
     */
    fun roots(text: String, words: TurkishWords? = TurkishWords.installed): List<String> {
        if (words == null) return of(text)
        return Turkish.lowercase(text.replace('’', '\'').replace(apostropheSuffix, " ")).split(split).mapNotNull { w ->
            val n = Turkish.normalize(w)
            when {
                n.isEmpty() || n in stop || (n.length == 1 && !n[0].isDigit()) -> null
                n[0].isDigit() -> n
                else -> when (val root = rootOf(w, words)?.let(Turkish::normalize)) {
                    null, "" -> n.take(5)
                    else -> root.takeUnless { it in stop || it.length == 1 }
                }
            }
        }
    }

    private val genitives = listOf(Regex("(?<=[aıoueiöü])n[ıiuü]n$"), Regex("(?<![aıoueiöü])[ıiuü]n$"))

    /** The other readings of a word with "-in" at its end: the analyser takes "altının" for six's and "gezinin" for "gezin", it may be gold and a trip. */
    fun owners(word: String): List<String> = if (word.length <= 5) emptyList() else genitives.mapNotNull { g ->
        g.find(Turkish.lowercase(word))?.let { word.dropLast(it.value.length) }?.takeIf { it.length > 2 && TurkishWords.installed?.root(Turkish.lowercase(it)) != null }
    }

    /** Every word of [text] with all its readings, any of which may meet a page. */
    fun readings(text: String): List<Set<String>> = text.split(Regex("\\s+")).map { w -> (roots(w) + owners(w).flatMap { roots(it) }).toSet() }.filter { it.isNotEmpty() }.distinct()

    private fun rootOf(word: String, words: TurkishWords): String? = runCatching {
        words.root(word) ?: if (word.all { it.code < 128 }) {
            words.restoreLetters(word).takeIf { it != word }?.let(words::root)
        } else {
            null
        }
    }.getOrNull()
}

private fun JsonObject.str(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull

/** belge_ara: searches the user's own documents. */
class BelgeAraTool(private val index: DocumentIndex?) : Tool {
    override val name = "belge_ara"
    override val description = "Kullanıcının içe aktardığı belgelerde (PDF, Word, Excel, PowerPoint, TXT) arama yapar ve ilgili parçaları verir."
    override val parameters = "{\"sorgu\": \"metin\"}"
    override val trust = Trust.UNTRUSTED

    /** See [DocumentIndex.isAbout]. */
    suspend fun isAbout(question: String): Boolean = index?.isAbout(question) == true

    /** "Kaskomda", "ev sahibim": something of the user's own, which no encyclopedia knows. */
    fun isOwn(question: String): Boolean = DocumentIndex.isOwn(question)

    /** See [DocumentIndex.isNear]. */
    suspend fun isNear(question: String): Boolean = index?.isNear(question) == true

    override suspend fun run(input: JsonObject): ToolOutput {
        val q = input.str("sorgu")?.trim().orEmpty()
        if (index == null || index.isEmpty()) {
            return ToolOutput(buildJsonObject { put("sonuclar", buildJsonArray { }); put("not", "Henüz belge eklenmedi") }.toString(), ok = false)
        }
        if (q.isEmpty()) return ToolOutput("{\"hata\":\"sorgu eksik\"}", ok = false)
        val hits = index.search(WikiQuery.clean(q))
        return ToolOutput(
            buildJsonObject {
                put("sorgu", q)
                put("sonuclar", buildJsonArray {
                    hits.forEach { h ->
                        add(buildJsonObject {
                            put("belge", h.doc.title)
                            put("parca", h.chunk.ordinal + 1)
                            put("metin", h.chunk.text)
                        })
                    }
                })
            }.toString(),
            ok = hits.isNotEmpty(),
        )
    }
}
