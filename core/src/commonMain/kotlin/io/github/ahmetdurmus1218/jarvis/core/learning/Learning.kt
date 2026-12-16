package io.github.ahmetdurmus1218.jarvis.core.learning

import io.github.ahmetdurmus1218.jarvis.core.knowledge.Terms
import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore
import io.github.ahmetdurmus1218.jarvis.core.knowledge.WikiQuery
import io.github.ahmetdurmus1218.jarvis.core.knowledge.Wikipedia
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Something the user taught Rick about one question: a correction ("hayır, doğrusu …") or an
 * answer they liked (👍). Similar later questions get it in the prompt, so the same mistake is not
 * made twice. Only the user's own words and Rick's own answers are kept, on the device, sealed.
 */
@Serializable
data class Lesson(
    val id: Long,
    val question: String,
    /** The answer the user corrected (or liked). */
    val answer: String,
    /** The user's correction; null for a liked answer. */
    val correction: String? = null,
    val at: Long = 0,
    /** How often it helped answer since (used knowledge stays, unused fades: Kompişko's forgetting). */
    val uses: Int = 0,
    val lastUsed: Long = 0,
    /** Night study (D112): when Rick was last examined on it, and whether it got it right then. */
    val examAt: Long = 0,
    val examPassed: Boolean? = null,
    /** Failed the exam even with the correction given: answered from the user's own words, not the model. */
    val pinned: Boolean = false,
    /**
     * A prepared answer (D136, "gece cevap bankası"): the PC's strongest brain wrote it while idle, for a question the
     * user asked or a gap; null for the user's own corrections and likes. Used like a liked answer: as an example for
     * the fast brain, never as evidence for numbers or quotes.
     */
    val by: String? = null,
) {
    val liked: Boolean get() = correction == null
    val prepared: Boolean get() = by != null
}

/** A passage Rick read by itself while idle: verbatim from the offline Wikipedia, with its source. */
@Serializable
data class ResearchNote(
    val id: Long,
    /** Why it was read (the user's interest it came from). */
    val topic: String,
    val title: String,
    val path: String,
    val text: String,
    val at: Long = 0,
    val uses: Int = 0,
    val lastUsed: Long = 0,
)

/**
 * Rick's self-improvement, entirely on the device: lessons from the user's corrections and likes,
 * and a research notebook filled while idle. No model weights change; what improves is what Rick
 * is given to work with (section 5.5's idea, extended).
 */
class Learning(private val store: TextStore, private val clock: () -> Long = { 0L }) {
    @Serializable
    private data class Saved(
        val nextId: Long = 1,
        val lessons: List<Lesson> = emptyList(),
        val notes: List<ResearchNote> = emptyList(),
        /** Topics already researched (normalized), so idle time moves on to new ones. */
        val done: List<String> = emptyList(),
        /** Questions the library could not answer: read about them first (learning from its own gaps). */
        val gaps: List<String> = emptyList(),
        /** What the other device read (phone ↔ PC link): read the same here, from this device's own library. */
        val wanted: List<String> = emptyList(),
        /** Names met in what was read: the next things to be curious about. */
        val curious: List<String> = emptyList(),
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private var state: Saved = store.read(FILE)?.let { runCatching { json.decodeFromString(Saved.serializer(), it) }.getOrNull() } ?: Saved()

    private var unsavedUses = 0

    private fun save() {
        unsavedUses = 0
        store.write(FILE, json.encodeToString(Saved.serializer(), state))
    }

    /**
     * How much an item is worth keeping when the notebook is full: what helped often and lately stays,
     * what was never used fades (half-life [HALF_LIFE_DAYS] days). The user's own corrections weigh more.
     */
    private fun worth(uses: Int, lastUsed: Long, at: Long, taught: Boolean): Double {
        val ageDays = ((clock() - maxOf(lastUsed, at)).coerceAtLeast(0)) / 86_400_000.0
        return (1.0 + uses) * (if (taught) 3.0 else 1.0) * kotlin.math.exp(-ageDays * kotlin.math.ln(2.0) / HALF_LIFE_DAYS)
    }

    private fun keepLessons(list: List<Lesson>): List<Lesson> =
        if (list.size <= MAX_LESSONS) list else (list - list.minBy { worth(it.uses, it.lastUsed, it.at, !it.liked) }).let(::keepLessons)

    private fun keepNotes(list: List<ResearchNote>): List<ResearchNote> =
        if (list.size <= MAX_NOTES) list else (list - list.minBy { worth(it.uses, it.lastUsed, it.at, false) }).let(::keepNotes)

    /** Marks what was just given to the model as useful (saved now and then, not on every question). */
    private fun used(lessonIds: Set<Long>, noteIds: Set<Long>) {
        if (lessonIds.isEmpty() && noteIds.isEmpty()) return
        val now = clock()
        state = state.copy(
            lessons = state.lessons.map { if (it.id in lessonIds) it.copy(uses = it.uses + 1, lastUsed = now) else it },
            notes = state.notes.map { if (it.id in noteIds) it.copy(uses = it.uses + 1, lastUsed = now) else it },
        )
        if (++unsavedUses >= SAVE_EVERY) save()
    }

    fun lessons(): List<Lesson> = state.lessons
    fun notes(): List<ResearchNote> = state.notes

    /** Stores a correction; a newer one for the same question replaces the older. */
    fun correct(question: String, answer: String, correction: String): Lesson = put(question, answer, correction.trim())

    /** Stores an answer the user liked (a good example for similar questions). */
    fun like(question: String, answer: String): Lesson = put(question, answer, null)

    private fun put(question: String, answer: String, correction: String?): Lesson {
        val key = key(question)
        val lesson = Lesson(state.nextId, question.trim(), answer.trim().take(MAX_ANSWER), correction?.take(MAX_ANSWER), clock())
        val kept = state.lessons.filterNot { key(it.question) == key }
        state = state.copy(nextId = state.nextId + 1, lessons = keepLessons(kept + lesson))
        save()
        return lesson
    }

    /**
     * A prepared answer (D136): [by] (the strongest brain's name) wrote [answer] for [question] while the PC was idle.
     * It never replaces the user's own correction or liked answer for the same question.
     */
    fun prepare(question: String, answer: String, by: String): Lesson? {
        val k = key(question)
        if (state.lessons.any { key(it.question) == k && !it.prepared }) return null
        val lesson = Lesson(state.nextId, question.trim(), answer.trim().take(MAX_ANSWER), null, clock(), by = by)
        state = state.copy(nextId = state.nextId + 1, lessons = keepLessons(state.lessons.filterNot { key(it.question) == k } + lesson))
        save()
        return lesson
    }

    /** Questions that still wait for a prepared answer (D136): the gaps and the user's recent questions, newest first. */
    fun toPrepare(recent: List<String>, limit: Int): List<String> {
        val have = state.lessons.map { key(it.question) }.toSet()
        return (state.gaps.reversed() + recent).map { it.trim() }.filter { it.length >= 8 }
            .distinctBy(::key).filter { key(it) !in have }.take(limit)
    }

    /** The night exam's verdict on a correction (D112): a failed one is pinned, a passed one unpinned. */
    fun examined(id: Long, passed: Boolean, at: Long) {
        state = state.copy(lessons = state.lessons.map { if (it.id == id) it.copy(examAt = at, examPassed = passed, pinned = !passed) else it })
        save()
    }

    fun removeLesson(id: Long) {
        state = state.copy(lessons = state.lessons.filter { it.id != id })
        save()
    }

    fun removeNote(id: Long) {
        state = state.copy(notes = state.notes.filter { it.id != id })
        save()
    }

    fun clear() {
        state = Saved(nextId = state.nextId)
        save()
    }

    /** Lessons about questions like [question], corrections first, best match first. */
    fun relevantLessons(question: String, limit: Int = 3): List<Lesson> {
        val q = QuestionMatch.shape(question)
        if (q.subject.isEmpty()) return emptyList()
        return state.lessons.map { it to QuestionMatch.shape(it.question) }
            // A lesson about another kind of question (where vs. who, how many vs. when) is no help (D113).
            .filterNot { (_, s) -> QuestionMatch.conflict(q, s) }
            .map { (l, s) -> l to QuestionMatch.shared(q.subject, s.subject) }
            // At least two shared subject words, or every word of a one/two-word subject.
            .filter { (_, shared) -> shared >= 2 || (q.subject.size <= 2 && shared >= q.subject.size) }
            .sortedWith(compareBy<Pair<Lesson, Int>> { it.first.liked }.thenByDescending { it.second })
            .map { it.first }
            .take(limit)
            .also { l -> used(l.map { it.id }.toSet(), emptySet()) }
    }

    /** Notes whose title or text share enough words with [question]. */
    fun relevantNotes(question: String, limit: Int = 2): List<ResearchNote> =
        ranked(question, state.notes) { it.title + " " + it.text.take(400) }.take(limit).also { n -> used(emptySet(), n.map { it.id }.toSet()) }

    /**
     * The lesson for this very question, if the user taught one: the same subject and the same kind of
     * question, however it is worded ("başkenti neresi" = "başkenti hangi şehir"; not "Ankara kimdir"
     * for "Ankara nerede"). The best match wins, the newest on a tie (D113).
     */
    fun exactCorrection(question: String): Lesson? {
        val q = QuestionMatch.shape(question)
        return state.lessons.filter { !it.liked }
            .map { it to QuestionMatch.sameQuestion(q, QuestionMatch.shape(it.question)) }
            .filter { it.second > 0.0 }
            .maxWithOrNull(compareBy<Pair<Lesson, Double>> { it.second }.thenBy { it.first.at })
            ?.first
    }

    private fun <T> ranked(question: String, items: List<T>, text: (T) -> String): List<T> {
        val q = Terms.of(question).toSet()
        if (q.isEmpty()) return emptyList()
        return items.map { it to Terms.of(text(it)).toSet() }
            .map { (item, t) -> item to (q intersect t).size }
            // At least two shared words, or every word of a one/two-word question.
            .filter { (_, shared) -> shared >= 2 || (q.size <= 2 && shared >= q.size) }
            .sortedByDescending { it.second }
            .map { it.first }
    }

    fun addNote(topic: String, title: String, path: String, text: String, uses: Int = 0): ResearchNote? {
        if (state.notes.any { it.path == path } || text.isBlank()) return null
        val note = ResearchNote(state.nextId, topic, title, path, text, clock(), uses = uses)
        state = state.copy(nextId = state.nextId + 1, notes = keepNotes(state.notes + note))
        save()
        return note
    }

    fun markResearched(topic: String) {
        val k = key(topic)
        if (k in state.done) return
        state = state.copy(done = (state.done + k).takeLast(MAX_DONE))
        save()
    }

    fun researched(topic: String): Boolean = key(topic) in state.done

    /** A question the library could not answer: researched first in idle time. */
    fun noteGap(question: String) {
        val q = question.trim()
        if (q.length < 3 || state.gaps.any { key(it) == key(q) }) return
        state = state.copy(gaps = (state.gaps + q).takeLast(MAX_QUEUE))
        save()
    }

    /** Titles the other device read: read here too (each device reads its own library). */
    fun want(titles: List<String>) {
        val have = state.notes.map { key(it.title) }.toSet()
        val add = titles.map { it.trim() }.filter { it.length >= 3 && key(it) !in have && !researched(it) && state.wanted.none { w -> key(w) == key(it) } }
        if (add.isEmpty()) return
        state = state.copy(wanted = (state.wanted + add).takeLast(MAX_QUEUE))
        save()
    }

    /** Names met while reading, for later curiosity. */
    fun curious(names: List<String>) {
        val add = names.map { it.trim() }.filter { it.length >= 3 && !researched(it) && state.curious.none { c -> key(c) == key(it) } }
        if (add.isEmpty()) return
        state = state.copy(curious = (state.curious + add).takeLast(MAX_QUEUE))
        save()
    }

    fun gaps(): List<String> = state.gaps.filterNot(::researched)
    fun wanted(): List<String> = state.wanted.filterNot(::researched)
    fun curiosities(): List<String> = state.curious.filterNot(::researched)

    /**
     * How far Rick has come by itself: grows with what it was taught, what it read and how often that
     * helped. The notebook never grows past its limits; the level grows with use.
     */
    fun level(): Int = 1 + kotlin.math.sqrt(points().toDouble()).toInt()

    /** How far toward the next level, 0…1 (the ring in the Hafıza tab). */
    fun levelProgress(): Float = kotlin.math.sqrt(points().toDouble()).let { (it - it.toInt()).toFloat() }

    private fun points(): Int =
        state.lessons.count { !it.liked } * 4 + state.lessons.count { it.liked } * 2 + state.notes.size +
            (state.lessons.sumOf { it.uses } + state.notes.sumOf { it.uses }) / 3 + state.done.size / 5

    /** Lessons made or changed after [since], for the other device. */
    fun lessonsSince(since: Long): List<Lesson> = state.lessons.filter { it.at > since }

    /** A lesson the other device was taught; kept as if taught here (a newer one for the same question wins). */
    fun mergeLesson(question: String, answer: String, correction: String?, at: Long, by: String? = null): Boolean {
        val old = state.lessons.firstOrNull { key(it.question) == key(question) }
        if (old != null && old.at >= at) return false
        // The user's own correction is never replaced by a prepared answer.
        if (old != null && by != null && !old.prepared) return false
        val lesson = Lesson(state.nextId, question.trim(), answer.trim().take(MAX_ANSWER), correction?.take(MAX_ANSWER), at, by = by)
        state = state.copy(nextId = state.nextId + 1, lessons = keepLessons(state.lessons.filterNot { key(it.question) == key(question) } + lesson))
        save()
        return true
    }

    fun syncKey(question: String) = key(question)

    /** Notes made since [since] (epoch ms), for the briefing. */
    fun notesSince(since: Long): List<ResearchNote> = state.notes.filter { it.at >= since }

    private fun key(s: String) = Turkish.normalize(s).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex(" +"), " ").trim()

    companion object {
        const val FILE = "learning.json"
        const val MAX_LESSONS = 200
        const val MAX_NOTES = 300
        const val MAX_DONE = 1000
        const val MAX_ANSWER = 600
        const val MAX_QUEUE = 60
        const val HALF_LIFE_DAYS = 30.0
        private const val SAVE_EVERY = 5
    }
}

/** Recognizes a correction of the previous answer: "hayır, doğrusu …", "yanlış, … olacak". */
object CorrectionDetector {
    private val PATTERNS = listOf(
        Regex("^(?:hayir|yok|yanlis|olmadi|oyle degil|bu yanlis|yanlis bildin|hatali)[ ,.!:;-]+(?:dogrusu|aslinda|dogru cevap|dogru olan)?[ ,:]*(?:su[ ,:]+)?(.{2,})$"),
        Regex("^(?:dogrusu|dogru cevap|dogru olan|aslinda)[ ,:]+(.{2,})$"),
    )

    /** The corrected fact in the user's own words, or null if [text] is not a correction. */
    fun parse(text: String): String? {
        val n = Turkish.normalize(text)
        for (p in PATTERNS) {
            val m = p.matchEntire(n) ?: continue
            val part = Turkish.cutOriginal(text, m.groupValues[1]).trim().trimEnd('.')
            if (part.length >= 2) return part.replaceFirstChar { it.uppercase() }
        }
        return null
    }
}

/**
 * Reads the offline Wikipedia while Rick is idle, about what the user cares about: places and names
 * from their memory, their books, their recent questions. Each note is the start of an article,
 * verbatim, with its title — nothing is summarized or invented.
 */
class Researcher(private val wiki: Wikipedia, private val learning: Learning) {
    /** Topics worth reading about, most recent interests first, without ones already done. */
    fun topics(facts: List<String>, books: List<String>, recentQuestions: List<String>): List<String> {
        val fromQuestions = recentQuestions.asReversed().map { WikiQuery.clean(it) }.filter { it.split(' ').size in 1..4 }
        val fromFacts = facts.asReversed().flatMap(::properNouns)
        // What it could not answer comes first, then what the other device read, then the user's interests,
        // and last what it became curious about while reading.
        val gaps = learning.gaps().map { WikiQuery.clean(it) }.filter { it.isNotBlank() }
        return (gaps + learning.wanted() + fromQuestions + books + fromFacts + learning.curiosities())
            .map { it.trim() }
            .filter { it.length >= 3 && !learning.researched(it) }
            .distinctBy { Turkish.normalize(it) }
    }

    /** One research step: the best article for [topic] not yet in the notebook. */
    suspend fun research(topic: String): ResearchNote? {
        // Read because a question could not be answered: worth keeping a little longer from the start.
        val fromGap = learning.gaps().any { WikiQuery.clean(it).equals(topic, ignoreCase = true) }
        learning.markResearched(topic)
        if (!wiki.isReady()) return null
        val known = learning.notes().map { it.path }.toSet()
        val hit = wiki.search(topic, 3).firstOrNull { it.path !in known } ?: return null
        val article = wiki.read(hit.path) ?: return null
        val lead = leadSentences(article.text)
        if (lead.length < 40) return null
        val note = learning.addNote(topic, article.title, hit.path, lead, uses = if (fromGap) 1 else 0) ?: return null
        // Curiosity: names in what was just read become the next things to read about.
        learning.curious(properNouns(lead).filter { Turkish.normalize(it) != Turkish.normalize(article.title) }.distinct().take(3))
        return note
    }

    /**
     * When nothing the user cares about is left to read: a broad topic of general knowledge, so Rick
     * keeps learning by itself (the curiosity chain then goes on from what it read). Null when all are done.
     */
    fun explore(): String? = EXPLORE.firstOrNull { !learning.researched(it) }

    companion object {
        /** Broad starting points of general knowledge (science, history, geography, health, culture, technology). */
        val EXPLORE = listOf(
            "Fotosentez", "Hücre", "DNA", "Evrim", "Bağışıklık sistemi", "Beyin", "Kalp", "Vitamin", "Uyku", "Aşı",
            "Güneş Sistemi", "Kara delik", "Büyük Patlama", "Ay", "Mars", "Yerçekimi", "Işık", "Elektrik", "Atom", "Periyodik tablo",
            "Su döngüsü", "İklim değişikliği", "Deprem", "Volkan", "Okyanus", "Yağmur ormanı", "Çöl", "Kutup bölgesi",
            "Türkiye", "İstanbul", "Anadolu", "Göbeklitepe", "Hitit", "Truva", "Selçuklu İmparatorluğu", "Osmanlı İmparatorluğu",
            "Türkiye Cumhuriyeti", "Mustafa Kemal Atatürk", "Kurtuluş Savaşı", "İpek Yolu", "Mezopotamya", "Antik Mısır",
            "Antik Yunan", "Roma İmparatorluğu", "Rönesans", "Sanayi Devrimi", "Birinci Dünya Savaşı", "İkinci Dünya Savaşı",
            "Matematik", "Pi sayısı", "Asal sayı", "Geometri", "Olasılık", "İstatistik", "Algoritma", "Bilgisayar", "İnternet",
            "Yapay zekâ", "Programlama dili", "Yarı iletken", "Yenilenebilir enerji", "Güneş enerjisi", "Rüzgâr enerjisi",
            "Felsefe", "Psikoloji", "Ekonomi", "Enflasyon", "Demokrasi", "Hukuk", "Dil", "Türkçe", "Edebiyat", "Divan edebiyatı",
            "Yunus Emre", "Mevlânâ Celâleddîn-i Rûmî", "Mimar Sinan", "Müzik", "Resim", "Sinema", "Futbol", "Olimpiyat Oyunları",
            "Tarım", "Buğday", "Çay", "Kahve", "Arı", "Kuş", "Balina", "Dinozor", "Orman", "Toprak",
        )

        private val NOT_NAMES = setOf(
            "ben", "benim", "bana", "beni", "biz", "bizim", "sen", "senin", "o", "bu", "su", "bugun", "yarin", "dun",
            "evet", "hayir", "rick", "jarvis", "merhaba", "tamam", "lutfen", "cok", "her", "hep",
        )

        /** Capitalized words of the user's own sentence ("Manisa'da yaşıyorum" → Manisa). */
        fun properNouns(sentence: String): List<String> = Regex("\\b\\p{Lu}[\\p{L}]{2,}(?:['’]\\p{L}+)?").findAll(sentence)
            // A capital at the start of a sentence is just the start ("Kızımın adı…"), unless the word
            // carries a name's apostrophe ("Manisa'da yaşıyorum").
            .filterNot { m -> startsSentence(sentence, m.range.first) && '\'' !in m.value && '’' !in m.value }
            .map { it.value.substringBefore('\'').substringBefore('’') }
            .filter { Turkish.normalize(it) !in NOT_NAMES }
            .toList()

        private fun startsSentence(s: String, at: Int): Boolean {
            val before = s.substring(0, at).trimEnd()
            return before.isEmpty() || before.last() in ".!?:"
        }

        /** The first few sentences (up to about 600 characters), cut at a sentence end. */
        fun leadSentences(text: String, maxChars: Int = 600): String {
            val clean = text.replace(Regex("\\s+"), " ").trim()
            val sentences = Regex("(?<=[.!?])\\s+").split(clean)
            val out = StringBuilder()
            for (s in sentences) {
                if (out.isNotEmpty() && out.length + s.length + 1 > maxChars) break
                if (out.isNotEmpty()) out.append(' ')
                out.append(s)
                if (out.length >= maxChars) break
            }
            return out.toString().take(maxChars + 200)
        }
    }
}
