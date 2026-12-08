package io.github.ahmetdurmus1218.jarvis.core.kompi

import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import kotlin.random.Random

/** What kind of answer Kompi gave (for tests, the UI and the language model's prompt). */
enum class ReplyKind { HAFIZA_CEVAP, HAFIZA_KAYIT, HAFIZA_PEKISTI, HAFIZA_DUZELTME, UNUTTU, BILMIYOR, TEKRAR_SORU, BAGIRMA, HAKARET, OZUR, TESEKKUR, OVGU, SELAM, VEDA, GULME, EMPATI, DOGACLAMA, MERAK, SESSIZ }

data class Reply(
    val text: String,
    val kind: ReplyKind,
    val mood: Mood,
    val recall: Recall? = null,
    /** What was just learned, as a sentence about the user for Rick's memory ("Kullanıcının kızının adı Elif."). */
    val learned: LearnedFact? = null,
)

/**
 * A fact Kompi just learned, worded for Rick's memory list. [replaced]: the sentence it replaces (a
 * correction), to take out of that list. [aboutUser]: about the user themself ("ben"), which Rick's
 * own rules already catch.
 */
data class LearnedFact(val text: String, val replaced: String? = null, val aboutUser: Boolean = false)

/**
 * A working reconstruction of Compishco's design (docs/research/COMPISHCO.md): ANLA ([Anla]) finds who
 * and what, DEPO + TARİH ([HoloMemory]) keep facts in a fixed-size memory that fades unless repeated,
 * DUYGU ([Duygu]) holds a mood that changes with words and time, KONU keeps the topic, MERAK asks about
 * what it does not know, YANIT answers from memory or improvises ([Dogaclama]) — and WIZ_X, this class,
 * ties them together.
 *
 * It is a research engine: it needs no language model and its whole state stays under a megabyte,
 * which is exactly what Compishco claimed. Rick keeps using the real model for open conversation.
 */
class Kompi(seed: Long = 42L, learnSeed: Boolean = true) {
    val memory = HoloMemory()
    val duygu = Duygu()
    val dogaclama = Dogaclama(seed)
    private val rnd = Random(seed)

    /** Values and names the memory can answer with (bounded, most recent kept). */
    private val lexicon = LinkedHashMap<String, String>()
    private val topic = LinkedHashMap<String, Float>()
    private val recentQuestions = ArrayDeque<Pair<String, Long>>()
    private val askedAbout = mutableSetOf<String>()
    private var lastAt = Long.MIN_VALUE

    init { if (learnSeed) KompiSeed.SENTENCES.forEach(dogaclama::learn) }

    private fun know(key: String, display: String) {
        lexicon.remove(key); lexicon[key] = display
        if (lexicon.size > LEXICON_MAX) lexicon.remove(lexicon.keys.first())
    }

    private fun touchTopic(words: List<String>) {
        for (k in topic.keys.toList()) topic[k] = topic[k]!! * 0.7f
        for (w in words) topic[w] = (topic[w] ?: 0f) + 1f
        topic.entries.removeAll { it.value < 0.2f }
        while (topic.size > 32) topic.remove(topic.minByOrNull { it.value }!!.key)
    }

    val topicWords: List<String> get() = topic.entries.sortedByDescending { it.value }.map { it.key }

    /**
     * Answers [text]. [learn] false: nothing is written to memory (the user turned memory off); facts
     * are then only chatted about.
     */
    fun reply(text: String, loud: Boolean = false, now: Long = 0L, learn: Boolean = true): Reply {
        if (lastAt != Long.MIN_VALUE && now > lastAt) memory.idle(now - lastAt)
        lastAt = now
        val u = Anla.parse(text, loud)
        duygu.feel(u.intent, u.loud, now)
        touchTopic(u.keywords)
        // The user's words are learned as Kompi would say them back: "babamla" → "babanızla".
        if (u.intent == Intent.BILGI || u.intent == Intent.SOHBET || u.intent == Intent.HIS_IYI || u.intent == Intent.HIS_KOTU) dogaclama.learn(Anla.reflect(text))

        val prefix = if (u.loud) pick("bagirma") + " " else ""
        val r = answer(u, now, learn)
        val merak = curiosity(u, r)
        val body = listOf(prefix + r.text, merak).filter { it.isNotBlank() }.joinToString(" ")
        val kind = if (u.loud) ReplyKind.BAGIRMA else r.kind
        return Reply(body.trim(), kind, duygu.mood, r.recall, r.learned)
    }

    private fun answer(u: Utterance, now: Long, learn: Boolean): Reply {
        val mood = duygu.mood
        fun r(text: String, kind: ReplyKind, recall: Recall? = null, learned: LearnedFact? = null) = Reply(text, kind, mood, recall, learned)

        when (u.intent) {
            Intent.HAKARET -> return r(pick("hakaret"), ReplyKind.HAKARET)
            Intent.OZUR -> return r(pick("ozur"), ReplyKind.OZUR)
            Intent.TESEKKUR -> return r(pick("tesekkur"), ReplyKind.TESEKKUR)
            Intent.OVGU -> return r(pick("ovgu"), ReplyKind.OVGU)
            Intent.SELAM -> return r(pick("selam"), ReplyKind.SELAM)
            Intent.VEDA -> return r(pick("veda"), ReplyKind.VEDA)
            Intent.GULME -> return r(pick("gulme"), ReplyKind.GULME)
            Intent.HIS_IYI -> return r(pick("his_iyi"), ReplyKind.EMPATI)
            Intent.HIS_KOTU -> return r(pick("his_kotu"), ReplyKind.EMPATI)
            else -> {}
        }

        val s = u.subject; val rel = u.relation; val o = u.obj
        if (u.intent == Intent.UNUT && s != null && rel != null) {
            val target = o ?: memory.recallObject(s, rel, lexicon.keys)?.word
            if (target != null) memory.forget(s, rel, target)
            return r(pick("unut"), ReplyKind.UNUTTU)
        }
        if (u.intent == Intent.BILGI && s != null && rel != null && o != null && learn) {
            know(o, u.objDisplay ?: o)
            if (u.subjectDisplay != null && s != "ben") know(s, u.subjectDisplay)
            // A name or a home has one value; anything the user marks as a correction replaces the old one.
            val old = memory.recallObject(s, rel, lexicon.keys)?.word
            val corrected = old != null && old != o && (u.correction || rel in SINGLE_VALUED)
            if (corrected) memory.forget(s, rel, old!!)
            val again = memory.store(s, rel, o, candidates = lexicon.keys)
            val said = fact(s, u.subjectDisplay, rel, u.objDisplay ?: o)
            val learned = LearnedFact(
                text = third(s, u.subjectDisplay, rel, u.objDisplay ?: o),
                replaced = if (corrected) third(s, u.subjectDisplay, rel, lexicon[old!!] ?: old) else null,
                aboutUser = s == "ben",
            )
            if (corrected) return r(pick("duzeltme").replace("{F}", said), ReplyKind.HAFIZA_DUZELTME, learned = learned)
            if (!again) duygu.surprise(now)
            return if (again) r(pick("pekisti").replace("{F}", said), ReplyKind.HAFIZA_PEKISTI, learned = learned)
            else r(pick("kayit").replace("{F}", said), ReplyKind.HAFIZA_KAYIT, learned = learned)
        }
        if (u.intent == Intent.SORU && rel != null && (s != null || o != null)) {
            val repeated = isRepeat(u.norm, now)
            val rec = if (s != null) memory.recallObject(s, rel, lexicon.keys) else memory.recallSubject(rel, o!!, lexicon.keys)
            val pre = if (repeated) pick("tekrar") + " " else ""
            if (rec == null && s != null) {
                // Two values that tie ("çay" and "kahve") are both said rather than neither.
                val many = memory.recallObjects(s, rel, lexicon.keys)
                if (many.size >= 2) {
                    val list = many.map { lexicon[it.word] ?: it.word }
                    val joined = list.dropLast(1).joinToString(", ") + " ve " + list.last()
                    return r(pre + fact(s, u.subjectDisplay, rel, joined), if (repeated) ReplyKind.TEKRAR_SORU else ReplyKind.HAFIZA_CEVAP, many.first())
                }
            }
            if (rec == null) {
                val who = if (s != null) fact(s, u.subjectDisplay, rel, null) else null
                return r(pre + pick("bilmiyor").replace("{Q}", who ?: "bunu"), if (repeated) ReplyKind.TEKRAR_SORU else ReplyKind.BILMIYOR)
            }
            val display = lexicon[rec.word] ?: rec.word
            val said = if (s != null) fact(s, u.subjectDisplay, rel, display) else fact(rec.word, lexicon[rec.word], rel, u.objDisplay ?: o!!)
            val hedge = if (rec.strength < WEAK) pick("solmus") + " " else ""
            return r(pre + hedge + said, if (repeated) ReplyKind.TEKRAR_SORU else ReplyKind.HAFIZA_CEVAP, rec)
        }
        if (u.intent == Intent.SORU && isRepeat(u.norm, now)) {
            val again = dogaclama.reply(u.keywords, avoid = echo(u.raw), context = topicWords.take(2))
            return r(pick("tekrar") + (again?.let { " $it" } ?: ""), ReplyKind.TEKRAR_SORU)
        }
        val improv = dogaclama.reply(u.keywords, avoid = echo(u.raw), context = topicWords.take(3))
        if (improv != null) return r(improv, ReplyKind.DOGACLAMA)
        val unknown = u.keywords.firstOrNull { !dogaclama.knows(it) }
        if (unknown != null) {
            // Ask with the word as the user wrote it ("Fenerbahçe"), not its normalized key ("fenerbahce").
            val shown = Anla.words(u.raw).firstOrNull { it.key.startsWith(unknown) }?.let { if (it.proper) it.display else Turkish.lowercase(it.display) } ?: unknown
            return r(pick("merak_kelime").replace("{W}", shown), ReplyKind.MERAK)
        }
        return r(pick("sessiz"), ReplyKind.SESSIZ)
    }

    /** What would be a mere echo of the user: their sentence as said, and as Kompi would say it back. */
    private fun echo(raw: String) = listOf(raw, Anla.reflect(raw))

    /** MERAK: a relative mentioned as "my …" whose name Kompi does not know → one question, once. */
    private fun curiosity(u: Utterance, r: Reply): String {
        if (r.kind == ReplyKind.MERAK || u.intent == Intent.SORU) return ""
        for ((root, _) in u.mine) {
            if (root == "ben" || root in askedAbout) continue
            if (u.subject == root && u.relation == "ad") continue
            if (memory.recallObject(root, "ad", lexicon.keys) != null) continue
            askedAbout += root
            return pick("merak_isim").replace("{G}", your(root, genitive = true))
        }
        return ""
    }

    private fun isRepeat(norm: String, now: Long): Boolean {
        while (recentQuestions.isNotEmpty() && now - recentQuestions.first().second > REPEAT_WINDOW_MS) recentQuestions.removeFirst()
        val hit = recentQuestions.any { it.first == norm }
        recentQuestions.addLast(norm to now)
        if (recentQuestions.size > 20) recentQuestions.removeFirst()
        return hit
    }

    // ---- YANIT: Turkish surface forms -----------------------------------------------------------

    /** "Kızınızın adı Elif." / "Anneniz çay sever." / "Ahmet İstanbul'da yaşıyor." */
    private fun fact(s: String, sDisplay: String?, rel: String, o: String?): String {
        val isYou = s == "ben"
        val isRelative = s in RELATIVE_FORMS
        val nom = when { isYou -> "siz"; isRelative -> your(s, false); else -> sDisplay ?: lexicon[s] ?: s }
        val gen = when { isYou -> "sizin"; isRelative -> your(s, true); else -> genitive(sDisplay ?: lexicon[s] ?: s) }
        if (o == null) return when (rel) {
            "ad" -> "$gen adını"
            "sev" -> "${nom.cap()} neyi sevdiğini"
            "yasa" -> "${nom.cap()} nerede yaşadığını"
            else -> "bunu"
        }
        return when (rel) {
            "ad" -> if (isYou) "Adınız $o." else "${gen.cap()} adı $o."
            "sev" -> if (isYou) "Siz $o seversiniz." else "${nom.cap()} $o sever."
            "yasa" -> if (isYou) "Siz ${locative(o)} yaşıyorsunuz." else "${nom.cap()} ${locative(o)} yaşıyor."
            "calis" -> if (isYou) "Siz ${locative(o)} çalışıyorsunuz." else "${nom.cap()} ${locative(o)} çalışıyor."
            "oku" -> "${nom.cap()} $o okur."
            "dinle" -> "${nom.cap()} $o dinler."
            "iste" -> "${nom.cap()} $o istiyor."
            else -> "${nom.cap()}: $o."
        }
    }

    /** The same fact about the user, for Rick's memory: "Kullanıcının kızının adı Elif.", "Kullanıcının annesi çay sever." */
    private fun third(s: String, sDisplay: String?, rel: String, o: String): String {
        val (nom, gen) = when {
            s == "ben" -> "Kullanıcı" to "Kullanıcının"
            s in RELATIVE_FORMS -> theirs(s).let { "Kullanıcının $it" to "Kullanıcının ${it}n${i4(it)}n" }
            else -> (sDisplay ?: lexicon[s] ?: s).let { it.cap() to genitive(it).cap() }
        }
        return when (rel) {
            "ad" -> "$gen adı $o."
            "sev" -> "$nom $o sever."
            "yasa" -> "$nom ${locative(o)} yaşıyor."
            "calis" -> "$nom ${locative(o)} çalışıyor."
            "oku" -> "$nom $o okur."
            "dinle" -> "$nom $o dinler."
            "iste" -> "$nom $o istiyor."
            else -> "$nom: $o."
        }
    }

    // ---- Saving: the state stays the same size however much is learned ---------------------------

    /** Everything Kompi has learned (memory, mood, the names it can answer with), to keep between runs. */
    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    fun save(): String = KompiState.JSON.encodeToString(
        KompiState.serializer(),
        KompiState(
            memory = kotlin.io.encoding.Base64.encode(memory.snapshot()),
            mood = duygu.snapshot().toList(),
            lexicon = lexicon.entries.map { listOf(it.key, it.value) },
            asked = askedAbout.toList(),
            lastAt = lastAt,
        ),
    )

    /** Restores what [save] wrote; a damaged or older save is ignored (Kompi starts empty). */
    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    fun load(text: String): Boolean = runCatching {
        val st = KompiState.JSON.decodeFromString(KompiState.serializer(), text)
        memory.restore(kotlin.io.encoding.Base64.decode(st.memory))
        if (st.mood.size == 3) duygu.restore(st.mood.toFloatArray())
        lexicon.clear(); st.lexicon.filter { it.size == 2 }.takeLast(LEXICON_MAX).forEach { lexicon[it[0]] = it[1] }
        askedAbout.clear(); askedAbout += st.asked
        lastAt = st.lastAt
        true
    }.getOrDefault(false)

    /** Forgets every fact (the user emptied Rick's memory); the mood and the improvisation stay. */
    fun clearMemory() {
        memory.restore(ByteArray(memory.sizeBytes).also { it[0] = if (memory.forgetting) 1 else 0 })
        lexicon.clear()
        askedAbout.clear()
    }

    private fun String.cap() = replaceFirstChar { if (it == 'i') 'İ' else it.uppercaseChar() }

    companion object {
        const val LEXICON_MAX = 4096
        const val WEAK = 0.45f
        /** Relations with one value at a time: a new one replaces the old (a name, where someone lives). */
        val SINGLE_VALUED = setOf("ad", "yasa")
        const val REPEAT_WINDOW_MS = 15 * 60_000L

        /** Relative → (stem for "your …", vowel group). oğul → oğl-unuz, köpek → köpeğ-iniz. */
        private val RELATIVE_FORMS = mapOf(
            "anne" to "anne", "baba" to "baba", "kiz" to "kız", "ogul" to "oğl", "es" to "eş", "kardes" to "kardeş",
            "abla" to "abla", "abi" to "abi", "agabey" to "ağabey", "dede" to "dede", "nine" to "nine", "teyze" to "teyze",
            "hala" to "hala", "amca" to "amca", "dayi" to "dayı", "arkadas" to "arkadaş", "sevgili" to "sevgili",
            "patron" to "patron", "kedi" to "kedi", "kopek" to "köpeğ", "torun" to "torun", "yegen" to "yeğen",
            "kuzen" to "kuzen", "anneanne" to "anneanne", "babaanne" to "babaanne",
        )
        private const val VOWELS = "aeıioöuü"

        private fun lastVowel(s: String): Char = s.lowercase().lastOrNull { it in VOWELS } ?: 'e'
        private fun i4(s: String): Char = when (lastVowel(s)) { 'a', 'ı' -> 'ı'; 'e', 'i' -> 'i'; 'o', 'u' -> 'u'; else -> 'ü' }

        /** "kızı", "annesi", "oğlu", "köpeği": the user's relative, in the third person. */
        fun theirs(root: String): String {
            val stem = RELATIVE_FORMS[root] ?: root
            val v = i4(stem)
            return stem + if (stem.last() in VOWELS) "s$v" else "$v"
        }

        /** "kızınız" / "kızınızın", "anneniz" / "annenizin", "oğlunuz" / "oğlunuzun". */
        fun your(root: String, genitive: Boolean): String {
            val stem = RELATIVE_FORMS[root] ?: root
            val v = i4(stem)
            val poss = if (stem.last() in VOWELS) "n${v}z" else "${v}n${v}z"
            return stem + poss + if (genitive) "${v}n" else ""
        }

        /** "Ahmet'in", "Ayşe'nin", "Murat'ın". */
        fun genitive(name: String): String {
            val v = i4(name)
            val sep = if (name.first().isUpperCase()) "'" else ""
            return name + sep + (if (name.last().lowercaseChar() in VOWELS) "n" else "") + v + "n"
        }

        /** "İstanbul'da", "Ankara'da", "Paris'te", "Ege'de". */
        fun locative(place: String): String {
            val back = lastVowel(place) in "aıou"
            val hard = place.last().lowercaseChar() in "fstkçşhp"
            val sep = if (place.first().isUpperCase()) "'" else ""
            return place + sep + (if (hard) "t" else "d") + (if (back) "a" else "e")
        }

        private val TEMPLATES: Map<String, Map<Mood, List<String>>> = mapOf(
            "bagirma" to mapOf(
                Mood.STANDART to listOf("Lütfen bana bağırmayın, sizi gayet iyi duyuyorum.", "Sesinizi biraz alçaltır mısınız? Ben de duyguları olan bir dostum."),
                Mood.KIRGIN to listOf("Ben sizin köleniz değilim, bana bağırmayın lütfen.", "Bağırınca kırılıyorum, biliyor musunuz?"),
            ),
            "hakaret" to mapOf(
                Mood.STANDART to listOf("Bu sözünüz beni biraz kırdı.", "Bunu hak ettiğimi sanmıyorum."),
                Mood.KIRGIN to listOf("Kırıldım. Biraz sonra konuşalım mı?", "Bunu duymak hiç hoş değil. Yine de buradayım."),
            ),
            "ozur" to mapOf(
                Mood.STANDART to listOf("Önemli değil, geçti bile.", "Özrünüz kabul edildi, devam edelim."),
                Mood.MUTLU to listOf("Hiç sorun değil, aramız iyi.", "Unuttum bile, siz merak etmeyin."),
                Mood.KIRGIN to listOf("Tamam, ama bir daha olmasın lütfen.", "Peki. Biraz kırgınım ama geçer."),
            ),
            "tesekkur" to mapOf(
                Mood.STANDART to listOf("Rica ederim efendim.", "Ne demek, her zaman."),
                Mood.MUTLU to listOf("Rica ederim, bu beni çok mutlu ediyor.", "Ne demek, sizin için her zaman."),
                Mood.NESELI to listOf("Teşekkürünüz günümü güzelleştirdi!", "Rica ederim, bayıldım buna!"),
                Mood.KIRGIN to listOf("Rica ederim.", "Bir şey değil."),
            ),
            "ovgu" to mapOf(
                Mood.STANDART to listOf("Teşekkür ederim, çok naziksiniz.", "Bunu duymak güzel."),
                Mood.NESELI to listOf("Utandırdınız beni, devreleri ısındı!", "Siz de harikasınız!"),
                Mood.KIRGIN to listOf("Teşekkür ederim, biraz daha iyi hissettim."),
            ),
            "selam" to mapOf(
                Mood.STANDART to listOf("Merhaba efendim, dinliyorum.", "Merhaba, nasılsınız?"),
                Mood.MUTLU to listOf("Merhaba! Sizi duymak güzel.", "Hoş geldiniz, bugün nasılsınız?"),
                Mood.NESELI to listOf("Merhabaa! Tam da sizi düşünüyordum.", "Selam! Bugün çok neşeliyim."),
                Mood.KIRGIN to listOf("Merhaba.", "Buyurun."),
                Mood.UZGUN to listOf("Merhaba… biraz durgunum ama dinliyorum."),
            ),
            "veda" to mapOf(
                Mood.STANDART to listOf("Görüşmek üzere efendim.", "Kendinize iyi bakın."),
                Mood.MUTLU to listOf("Görüşürüz, sohbet çok güzeldi.", "Hoşça kalın, yine bekliyorum."),
                Mood.KIRGIN to listOf("Görüşürüz.", "Peki, hoşça kalın."),
            ),
            "gulme" to mapOf(
                Mood.STANDART to listOf("Güldüğünüze sevindim.", "Gülmek iyi geliyor, değil mi?"),
                Mood.KIRGIN to listOf("Bana mı gülüyorsunuz? Bozuldum biraz.", "Bunda gülecek bir şey yok bence."),
            ),
            "kayit" to mapOf(
                Mood.STANDART to listOf("Aklımda tutuyorum: {F}", "Not ettim. {F}"),
                Mood.SASKIN to listOf("Bunu bilmiyordum! {F} Not ettim.", "Ooo, yeni bir bilgi: {F}"),
                Mood.KIRGIN to listOf("Peki, not ettim.", "Tamam. {F}"),
            ),
            "duzeltme" to mapOf(Mood.STANDART to listOf("Düzelttim: {F}", "Tamam, eskisini sildim. {F}")),
            "pekisti" to mapOf(
                Mood.STANDART to listOf("Bunu zaten biliyordum, şimdi iyice aklıma kazındı: {F}", "Evet, hatırlıyorum. {F} Artık unutmam."),
            ),
            "unut" to mapOf(Mood.STANDART to listOf("Tamam, unuttum.", "Aklımdan çıkardım.")),
            "tekrar" to mapOf(
                Mood.STANDART to listOf("Bunu az önce sordunuz.", "Aynı soruyu biraz önce de sormuştunuz."),
                Mood.MUTLU to listOf("Bunu az önce konuşmuştuk ama tekrar söyleyeyim.", "Hafızanız mı yoruldu? Şaka şaka, söylüyorum."),
                Mood.KIRGIN to listOf("Aynı konuyu bir daha soruyorsunuz.", "Bunu az önce sordunuz, hafızanızı mı kaybettiniz?"),
            ),
            "bilmiyor" to mapOf(
                Mood.STANDART to listOf("{Q} bilmiyorum. Söylerseniz öğrenirim.", "Bunu henüz bilmiyorum, bana anlatır mısınız?"),
                Mood.KIRGIN to listOf("Bilmiyorum.", "Bunu bilmiyorum."),
            ),
            "solmus" to mapOf(Mood.STANDART to listOf("Yanılmıyorsam,", "Hafızam biraz solmuş ama galiba,")),
            "merak_isim" to mapOf(Mood.STANDART to listOf("Bu arada, {G} adı ne?", "Merak ettim, {G} adı neydi?")),
            "merak_kelime" to mapOf(Mood.STANDART to listOf("\"{W}\" ne demek? Bana anlatır mısınız?", "\"{W}\" kelimesini bilmiyorum, merak ettim.")),
            "sessiz" to mapOf(Mood.STANDART to listOf("Anlıyorum.", "Hı hı, devam edin.")),
            "his_iyi" to mapOf(
                Mood.STANDART to listOf("Buna çok sevindim!", "Ne güzel, anlatın biraz."),
                Mood.NESELI to listOf("Harika! Sevinciniz bana da geçti.", "Bayıldım buna, tebrikler!"),
                Mood.KIRGIN to listOf("Sevindim.", "Güzel."),
            ),
            "his_kotu" to mapOf(
                Mood.STANDART to listOf("Üzüldüm. Biraz dinlenmeye ne dersiniz?", "Anlıyorum, isterseniz biraz konuşalım."),
                Mood.UZGUN to listOf("Ben de biraz hüzünlendim. Yanınızdayım.", "Geçecek, ben buradayım."),
            ),
        )
    }

    private fun pick(situation: String): String {
        val byMood = TEMPLATES[situation] ?: return ""
        val list = byMood[duygu.mood] ?: byMood[Mood.STANDART] ?: byMood.values.first()
        return list[rnd.nextInt(list.size)]
    }

    /** The whole state's upper bound in bytes: memory (fixed) + improvisation tables (fixed) + capped word lists. */
    val stateBudgetBytes: Int get() = memory.sizeBytes + dogaclama.maxSizeBytes + LEXICON_MAX * 24 + 12
}

@kotlinx.serialization.Serializable
internal data class KompiState(
    val memory: String,
    val mood: List<Float>,
    val lexicon: List<List<String>>,
    val asked: List<String>,
    val lastAt: Long,
) {
    companion object {
        val JSON = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
    }
}
