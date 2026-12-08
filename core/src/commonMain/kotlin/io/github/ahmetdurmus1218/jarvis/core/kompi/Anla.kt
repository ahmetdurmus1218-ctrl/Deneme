package io.github.ahmetdurmus1218.jarvis.core.kompi

import io.github.ahmetdurmus1218.jarvis.core.text.Turkish

/** One word as written (for display) and as a key (normalized root, for memory). */
data class Word(val display: String, val key: String, val proper: Boolean)

/** What the user meant, in Compishco's ANLA terms: who, what relation, what; and the kind of turn. */
data class Utterance(
    val raw: String,
    val norm: String,
    val intent: Intent,
    /** A fact told ("Annem çay sever") or asked about ("Annem ne sever?"); null parts are the question. */
    val subject: String? = null,
    val relation: String? = null,
    val obj: String? = null,
    /** Display form of the object (names keep their capitals). */
    val objDisplay: String? = null,
    val subjectDisplay: String? = null,
    /** Content words, for the topic and for improvising. */
    val keywords: List<String> = emptyList(),
    /** Relatives / people mentioned with "my" ("kızım"): root → display. */
    val mine: Map<String, String> = emptyMap(),
    val loud: Boolean = false,
    /** The user is correcting something said before ("Hayır, …", "… artık …"): the new value replaces the old. */
    val correction: Boolean = false,
)

enum class Intent { SELAM, VEDA, TESEKKUR, OVGU, HAKARET, OZUR, GULME, HIS_IYI, HIS_KOTU, BILGI, SORU, UNUT, SOHBET }

/**
 * Compishco's ANLA_ame for Turkish: splits a sentence into subject, object and verb (Turkish is
 * subject–object–verb) and strips case and possessive endings, so "Annemin adı Ayşe", "annem ne sever"
 * and "İstanbul'da yaşıyor" become memory keys. Small and rule based on purpose: it only has to find the
 * slots of a fact; free conversation is left to the language model (or to [Dogaclama]).
 */
object Anla {
    /** People and things one says "my …" about; key → stem as it appears before suffixes. */
    private val RELATIVES = linkedMapOf(
        "anneanne" to "anneanne", "babaanne" to "babaanne", "anne" to "anne", "baba" to "baba",
        "kiz" to "kiz", "ogul" to "ogl", "es" to "es", "kardes" to "kardes", "abla" to "abla", "abi" to "abi",
        "agabey" to "agabey", "dede" to "dede", "nine" to "nine", "teyze" to "teyze", "hala" to "hala",
        "amca" to "amca", "dayi" to "dayi", "arkadas" to "arkadas", "sevgili" to "sevgili", "patron" to "patron",
        "kedi" to "kedi", "kopek" to "kopeg", "torun" to "torun", "yegen" to "yegen", "kuzen" to "kuzen",
    )
    private val RELATIVE_DISPLAY = mapOf(
        "anneanne" to "anneanne", "babaanne" to "babaanne", "anne" to "anne", "baba" to "baba", "kiz" to "kız",
        "ogul" to "oğul", "es" to "eş", "kardes" to "kardeş", "abla" to "abla", "abi" to "abi", "agabey" to "ağabey",
        "dede" to "dede", "nine" to "nine", "teyze" to "teyze", "hala" to "hala", "amca" to "amca", "dayi" to "dayı",
        "arkadas" to "arkadaş", "sevgili" to "sevgili", "patron" to "patron", "kedi" to "kedi", "kopek" to "köpek",
        "torun" to "torun", "yegen" to "yeğen", "kuzen" to "kuzen",
    )
    private val POSSESSIVE_1SG = listOf("imin", "umun", "min", "mun", "imi", "umu", "mi", "mu", "ime", "ume", "me", "ma", "imde", "imden", "imle", "umla", "mle", "mla", "im", "um", "m")
    private val NOUN_SUFFIXES = listOf(
        "lerinden", "larindan", "lerinde", "larinda", "leri", "lari", "ler", "lar",
        "ndan", "nden", "nda", "nde", "dan", "den", "tan", "ten", "da", "de", "ta", "te",
        "nin", "nun", "in", "un", "yi", "yu", "ni", "nu", "ya", "ye", "si", "su", "yla", "yle", "la", "le",
    )
    private val SINGLE_VOWEL = listOf("i", "u", "a", "e")
    private val QWORDS = setOf("kim", "kimi", "kime", "ne", "neyi", "nerede", "nerde", "neresi", "nereli", "neden", "niye", "nicin", "nasil", "kac", "hangi", "zaman")
    private val STOP = setOf(
        "ve", "ile", "bir", "bu", "su", "o", "da", "de", "mi", "mu", "ben", "sen", "biz", "siz", "onlar", "benim", "senin",
        "cok", "az", "daha", "en", "ama", "fakat", "gibi", "icin", "kadar", "ki", "ya", "hem", "ne", "nasil", "neden",
        "evet", "hayir", "tamam", "peki", "yani", "simdi", "bugun", "dun", "yarin", "artik", "hep", "her", "hic", "var", "yok",
        "mi", "mu", "misin", "musun", "miyim", "muyum", "acaba", "lutfen", "efendim", "olur", "oldu", "olarak", "seni", "beni",
        "sana", "bana", "kim", "nerede", "zaman", "kac", "hangi", "diye", "bunu", "sunu", "onu", "rick", "jarvis",
    )

    private val GREET = listOf("merhaba", "selam", "gunaydin", "iyi aksamlar", "iyi gunler", "nasilsin", "naber", "hey")
    private val BYE = listOf("gorusuruz", "hosca kal", "iyi geceler", "bay bay", "hoscakal", "kendine iyi bak", "sonra konusuruz")
    private val THANKS = listOf("tesekkur", "sagol", "sag ol", "eyvallah", "eline saglik", "minnettarim")
    private val PRAISE = listOf("harikasin", "cok iyisin", "aferin", "bravo", "super", "zekisin", "akillisin", "seni seviyorum", "mukemmelsin")
    private val INSULT = listOf("aptal", "salak", "gerizekali", "beceriksiz", "mal misin", "sacmalama", "kafasiz", "ise yaramaz", "seni sevmiyorum", "sus be")
    private val SORRY = listOf("ozur dilerim", "pardon", "kusura bakma", "affet", "bagisla")
    private val LAUGH = listOf("haha", "ahah", "hehe", "hihi", "kahkaha", "cok komik")
    private val FEEL_GOOD = listOf("mutluyum", "cok iyiyim", "harika hissediyorum", "keyfim yerinde", "sevincliyim", "heyecanliyim", "basardim", "kazandim")
    private val FEEL_BAD = listOf("yorgunum", "uzgunum", "moralim bozuk", "sikildim", "canim sikkin", "hastayim", "yalnizim", "kotu hissediyorum", "stresliyim", "uykum var", "agliyorum", "bitkinim")

    private fun hasAny(text: String, cues: List<String>) = cues.any { Regex("(^| )" + Regex.escape(it)).containsMatchIn(text) }

    /** Words of [raw] with apostrophe-aware keys: "İstanbul'da" → İstanbul / istanbul (proper). */
    fun words(raw: String): List<Word> = raw.split(Regex("\\s+")).mapNotNull { tok0 ->
        val tok = tok0.trim('.', ',', '!', '?', ';', ':', '"', '(', ')', '…')
        if (tok.isEmpty()) return@mapNotNull null
        val apo = tok.indexOfFirst { it == '\'' || it == '’' }
        val base = if (apo > 0) tok.substring(0, apo) else tok
        val proper = base.first().isUpperCase() || apo > 0
        Word(base, Turkish.normalize(if (proper) base else tok), proper)
    }

    /** "kızımın" → ("kiz", true); "annem" → ("anne", true); "kedi" → ("kedi", false). */
    fun relative(key: String): Pair<String, Boolean>? {
        for ((root, stem) in RELATIVES) {
            if (!key.startsWith(stem)) continue
            val rest = key.removePrefix(stem)
            if (rest.isEmpty()) return root to false
            if (POSSESSIVE_1SG.any { rest == it }) return root to true
            if (POSSESSIVE_1SG.any { rest.startsWith(it) && NOUN_SUFFIXES.contains(rest.removePrefix(it)) }) return root to true
            if (NOUN_SUFFIXES.contains(rest) || rest == "u" || rest == "i") return root to false
        }
        return null
    }

    /** A noun's root: relatives first, then up to two case/plural endings off (root kept ≥ 3 letters). */
    fun nounRoot(w: Word): String {
        relative(w.key)?.let { return it.first }
        if (w.proper) return w.key
        var k = w.key
        repeat(2) {
            val s = NOUN_SUFFIXES.firstOrNull { k.endsWith(it) && k.length - it.length >= 3 }
            if (s != null) k = k.removeSuffix(s)
        }
        val v = SINGLE_VOWEL.firstOrNull { k.endsWith(it) && k.length - 1 >= 4 && k.dropLast(1).last() !in "aeiou" }
        if (v != null && k.length > 4) k = k.dropLast(1)
        return k
    }

    /** A verb's root: tense and person endings off ("seviyorum" → "sev", "yaşıyor" → "yas", "sever" → "sev"). */
    fun verbRoot(key: String): String {
        var k = key
        for (p in listOf("iyorum", "iyorsun", "iyoruz", "iyorlar", "uyorum", "uyorsun", "uyoruz", "uyorlar", "iyor", "uyor", "yor")) {
            if (k.endsWith(p) && k.length - p.length >= 2) return k.removeSuffix(p).let { if (p == "yor") it.dropLast(1).ifEmpty { it } else it }
        }
        for (p in listOf("erim", "arim", "irim", "urum", "ersin", "arsin", "eriz", "ariz", "erler", "arlar", "erdi", "ardi", "er", "ar", "ir", "ur", "di", "du", "ti", "tu", "mis", "mus", "ecek", "acak")) {
            if (k.endsWith(p) && k.length - p.length >= 2) { k = k.removeSuffix(p); break }
        }
        return k
    }

    private val VERB_RELATIONS = mapOf("sev" to "sev", "yas" to "yasa", "otur" to "yasa", "calis" to "calis", "oku" to "oku", "dinle" to "dinle", "begen" to "sev", "iste" to "iste")

    private fun firstPerson(verbKey: String) = Regex("(im|um|rim|rum|yorum|iz|uz)$").containsMatchIn(verbKey)

    /** "Hayır, kızımın adı Ece" / "Annem artık kahve sever": the correction words, removed before parsing. */
    private val CORRECTION_LEAD = Regex("^\\s*(hayır|hayir|yok|aslında|aslinda|pardon|yanlış söyledim|yanlis soyledim)[,.!]?\\s+", RegexOption.IGNORE_CASE)
    private val CORRECTION_WORD = Regex("(^|\\s)(artık|artik|aslında|aslinda|şimdi|simdi)(?=\\s)", RegexOption.IGNORE_CASE)

    fun parse(raw: String, loud: Boolean = false): Utterance {
        val norm = Turkish.normalize(raw)
        val cleaned = raw.replace(CORRECTION_LEAD, "").replace(CORRECTION_WORD, " ").trim()
        val correction = cleaned != raw.trim()
        val ws = words(cleaned)
        val keys = ws.map { it.key }
        val isQuestion = raw.trim().endsWith("?") || keys.any { it in QWORDS } ||
            keys.any { it.matches(Regex("m[iu](s[iu]n|y[iu]m|y[iu]z|s[iu]n[iu]z|d[iu]r)?")) }
        val shouting = loud || (raw.count { it.isLetter() } >= 4 && raw.filter { it.isLetter() }.all { it.isUpperCase() }) || raw.contains("!!")

        val mine = buildMap {
            for (w in ws) relative(w.key)?.takeIf { it.second }?.let { put(it.first, RELATIVE_DISPLAY[it.first] ?: it.first) }
            if (keys.any { it.startsWith("adim") || it == "ismim" } || keys.contains("benim")) put("ben", "siz")
        }
        val keywords = ws.filter { it.key !in STOP && it.key !in QWORDS && it.key.length >= 3 }.map { nounRoot(it) }.distinct()

        fun base(intent: Intent) = Utterance(raw, norm, intent, keywords = keywords, mine = mine, loud = shouting, correction = correction)

        if (hasAny(norm, listOf("unut", "aklindan cikar", "sil bunu"))) return fact(ws, base(Intent.UNUT)) ?: base(Intent.UNUT)
        fact(ws, base(if (isQuestion) Intent.SORU else Intent.BILGI))?.let { return it }
        return when {
            hasAny(norm, INSULT) -> base(Intent.HAKARET)
            hasAny(norm, SORRY) -> base(Intent.OZUR)
            hasAny(norm, THANKS) -> base(Intent.TESEKKUR)
            hasAny(norm, PRAISE) -> base(Intent.OVGU)
            hasAny(norm, BYE) -> base(Intent.VEDA)
            hasAny(norm, LAUGH) -> base(Intent.GULME)
            hasAny(norm, FEEL_BAD) -> base(Intent.HIS_KOTU)
            hasAny(norm, FEEL_GOOD) -> base(Intent.HIS_IYI)
            hasAny(norm, GREET) && ws.size <= 4 -> base(Intent.SELAM)
            isQuestion -> base(Intent.SORU)
            else -> base(Intent.SOHBET)
        }
    }

    /** The fact a sentence tells or asks; null when it carries none of the shapes below. */
    private fun fact(ws: List<Word>, u: Utterance): Utterance? {
        if (ws.isEmpty()) return null
        val keys = ws.map { it.key }
        val q = u.intent == Intent.SORU
        fun isQ(k: String) = k in QWORDS || k.startsWith("ney") || k == "neydi" || k == "kimdi" || k == "neresi"
        fun owner(i: Int): Pair<String, String>? {
            // "benim adım", "adım", "annemin adı", "Ahmet'in adı"
            if (i < 0) return null
            val w = ws[i]
            if (w.key == "benim" || w.key == "ben") return "ben" to "siz"
            relative(w.key)?.let { return it.first to (RELATIVE_DISPLAY[it.first] ?: it.first) }
            return if (w.proper) w.key to w.display else nounRoot(w) to w.display
        }

        // 1) "X'in Y'si Z" / "adım Z" / "kızımın adı Z" / "annemin doğum günü 3 Mart" and their questions.
        val attrIdx = keys.indexOfFirst { it == "adi" || it == "adim" || it == "ismi" || it == "ismim" || it == "adin" }
        if (attrIdx >= 0) {
            val subj = when {
                keys[attrIdx] == "adim" || keys[attrIdx] == "ismim" -> "ben" to "siz"
                keys[attrIdx] == "adin" -> "sen" to "sen"
                else -> owner(attrIdx - 1) ?: return null
            }
            val rest = ws.drop(attrIdx + 1).filter { it.key !in setOf("da", "de", "ise") }
            val qHere = rest.isEmpty() || rest.any { isQ(it.key) } || q
            if (qHere) return u.copy(intent = if (u.intent == Intent.UNUT) Intent.UNUT else Intent.SORU, subject = subj.first, subjectDisplay = subj.second, relation = "ad")
            val value = rest.takeWhile { it.key !in setOf("ve", "ama") }.joinToString(" ") { it.display }.trimEnd('.')
            val vKey = Turkish.normalize(value)
            if (vKey.isEmpty()) return null
            return u.copy(subject = subj.first, subjectDisplay = subj.second, relation = "ad", obj = vKey, objDisplay = value)
        }
        // "ben kimim" / "beni tanıyor musun"
        if (keys.size <= 3 && keys.contains("kimim")) return u.copy(intent = Intent.SORU, subject = "ben", subjectDisplay = "siz", relation = "ad")

        // 2) Verb-final facts: "Annem çay sever", "Ben kahveyi severim", "Ahmet İstanbul'da yaşıyor", "Kim çay sever?"
        val last = ws.last().key
        val root = verbRoot(last)
        val rel = VERB_RELATIONS[root] ?: VERB_RELATIONS.entries.firstOrNull { last.startsWith(it.key) && last.length - it.key.length <= 6 }?.value ?: return null
        val body = ws.dropLast(1).filter { it.key != "cok" && it.key != "en" && it.key != "de" && it.key != "da" }
        val qPos = body.indexOfFirst { isQ(it.key) }
        val first = body.firstOrNull()
        return when {
            // "kim çay sever?" → who
            first != null && (first.key == "kim" || first.key == "kimler") -> {
                val o = body.drop(1).lastOrNull() ?: return null
                u.copy(intent = Intent.SORU, relation = rel, obj = nounRoot(o), objDisplay = o.display)
            }
            // "annem ne sever?", "Ahmet nerede yaşıyor?", "ben ne severim?"
            qPos >= 0 -> {
                val s = if (qPos == 0) (if (firstPerson(last)) "ben" to "siz" else return null) else owner(0) ?: return null
                u.copy(intent = Intent.SORU, subject = s.first, subjectDisplay = s.second, relation = rel)
            }
            body.isEmpty() -> null
            // "kahveyi severim" (no subject, first person)
            body.size == 1 && firstPerson(last) -> {
                val o = body[0]
                u.copy(subject = "ben", subjectDisplay = "siz", relation = rel, obj = nounRoot(o), objDisplay = displayRoot(o))
            }
            // "müzik dinlemeyi seviyorum": first person without "ben" → the whole body is the object
            firstPerson(last) && body[0].key != "ben" && body[0].key != "benim" && relative(body[0].key) == null -> {
                val phrase = body.joinToString(" ") { Turkish.lowercase(it.display) }
                u.copy(subject = "ben", subjectDisplay = "siz", relation = rel, obj = body.joinToString(" ") { nounRoot(it) }, objDisplay = phrase)
            }
            body.size >= 2 -> {
                val subj = if (body[0].key == "ben" || body[0].key == "benim") "ben" to "siz" else owner(0) ?: return null
                val rest = body.drop(1)
                val o = rest.last()
                val (key, display) = if (rest.size == 1) nounRoot(o) to displayRoot(o)
                    else rest.joinToString(" ") { nounRoot(it) } to rest.joinToString(" ") { if (it.proper) it.display else Turkish.lowercase(it.display) }
                u.copy(subject = subj.first, subjectDisplay = subj.second, relation = rel, obj = key, objDisplay = display)
            }
            else -> null
        }
    }

    private val PRONOUNS = mapOf(
        "ben" to "siz", "benim" to "sizin", "bana" to "size", "beni" to "sizi", "bende" to "sizde", "benden" to "sizden",
        "benimle" to "sizinle", "kendim" to "kendiniz", "kendime" to "kendinize",
    )

    /**
     * ELIZA's reflection for Turkish: the user's "I / my" becomes "you / your" before Kompi learns or says it
     * ("babamla maç izlerim" → "babanızla maç izlersiniz"). Covers pronouns, "my relative" + case endings and the
     * common first-person verb endings; other words pass unchanged.
     */
    fun reflect(sentence: String): String = sentence.split(" ").joinToString(" ") { tok ->
        val core = tok.trimEnd('.', ',', '!', '?')
        val tail = tok.substring(core.length)
        val lower = Turkish.lowercase(core)
        val out = PRONOUNS[lower] ?: reflectRelative(lower) ?: reflectVerb(lower) ?: return@joinToString tok
        (if (core.firstOrNull()?.isUpperCase() == true) out.replaceFirstChar { it.uppercaseChar() } else out) + tail
    }

    private val POSS_CASES = listOf("imle" to "la", "umla" to "la", "mle" to "la", "mla" to "la", "imi" to "acc", "umu" to "acc", "mi" to "acc", "mu" to "acc",
        "ime" to "dat", "uma" to "dat", "me" to "dat", "ma" to "dat", "imde" to "loc", "umda" to "loc", "mde" to "loc", "mda" to "loc",
        "imden" to "abl", "umdan" to "abl", "mden" to "abl", "mdan" to "abl", "imin" to "gen", "umun" to "gen", "min" to "gen", "mun" to "gen",
        "im" to "", "um" to "", "m" to "")

    private fun reflectRelative(lower: String): String? {
        val key = Turkish.normalize(lower)
        val (root, mine) = relative(key) ?: return null
        if (!mine) return null
        val stem = RELATIVES[root] ?: return null
        val rest = key.removePrefix(stem)
        val case = POSS_CASES.firstOrNull { rest == it.first }?.second ?: return null
        val your = Kompi.your(root, genitive = false) // "babanız"
        val v = your.dropLast(1).last() // ı / i / u / ü of -nız
        val back = v == 'ı' || v == 'u'
        return your + when (case) {
            "la" -> if (back) "la" else "le"
            "acc" -> "$v"
            "dat" -> if (back) "a" else "e"
            "loc" -> if (back) "da" else "de"
            "abl" -> if (back) "dan" else "den"
            "gen" -> "${v}n"
            else -> ""
        }
    }

    private fun reflectVerb(lower: String): String? {
        val rules = listOf(
            Regex("(.+)yorum$") to "$1yorsunuz", Regex("(.+)(e)rim$") to "$1ersiniz", Regex("(.+)(a)rım$") to "$1arsınız",
            Regex("(.+)(i)rim$") to "$1irsiniz", Regex("(.+)(ı)rım$") to "$1ırsınız", Regex("(.+)(u)rum$") to "$1ursunuz", Regex("(.+)(ü)rüm$") to "$1ürsünüz",
            Regex("(.+)([dt])im$") to "$1$2iniz", Regex("(.+)([dt])ım$") to "$1$2ınız", Regex("(.+)([dt])um$") to "$1$2unuz", Regex("(.+)([dt])üm$") to "$1$2ünüz",
            Regex("(.+)yim$") to "$1siniz", Regex("(.+)yım$") to "$1sınız", Regex("(.+)(i)m$") to "$1siniz", Regex("(.+)(ı)m$") to "$1sınız",
        )
        if (lower.length < 5) return null
        // "sevdiğim" → "sevdiğiniz", "okuduğum" → "okuduğunuz"
        Regex("(.+[dt])([iıuü])ğ([iıuü])m$").matchEntire(lower)?.let { m -> val v = m.groupValues[3]; return m.groupValues[1] + m.groupValues[2] + "ğ" + v + "n" + v + "z" }
        for ((re, rep) in rules.take(11)) if (re.matches(lower)) return re.replace(lower, rep)
        // adjectives + "-im" ("yorgunum" → "yorgunsunuz") only for a few known feelings
        if (Regex("(yorgun|mutlu|uzgun|üzgün|hasta|aç|tok|iyi|kötü|yalnız|heyecanlı|stresli|mutsuz)(um|im|ım|üm|yim|yım)$").matches(lower))
            return lower.replace(Regex("(um|im|ım|üm|yim|yım)$")) { m -> when (m.value.last()) { 'm' -> when (m.value.dropLast(1).last()) { 'u' -> "sunuz"; 'ü' -> "sünüz"; 'ı' -> "sınız"; else -> "siniz" }; else -> "" } }
        return null
    }

    /** "İstanbul'da" → "İstanbul", "kahveyi" → "kahve" (display with Turkish letters kept). */
    /**
     * The word as it would be said bare: case endings off ("kahveyi" → "kahve", "çayı" → "çay"), but a word
     * that simply ends in a vowel keeps it ("kahve", not "kahv": only ı/i/u/ü can be the accusative ending).
     */
    private fun displayRoot(w: Word): String {
        if (w.proper) return w.display
        relative(w.key)?.let { return RELATIVE_DISPLAY[it.first] ?: it.first }
        val lower = Turkish.lowercase(w.display)
        var k = w.key
        repeat(2) {
            val s = NOUN_SUFFIXES.firstOrNull { k.endsWith(it) && k.length - it.length >= 3 }
            if (s != null) k = k.removeSuffix(s)
        }
        if (k == w.key && k.length >= 4 && k.last() in "iu" && k[k.length - 2] !in "aeiou") k = k.dropLast(1)
        return lower.take(k.length)
    }
}
