package io.github.ahmetdurmus1218.jarvis.core.router

import io.github.ahmetdurmus1218.jarvis.core.text.Turkish

enum class Complexity { EASY, MEDIUM, HARD }

/** Generation budget chosen from the complexity score. */
data class Budget(
    val complexity: Complexity,
    val maxTokens: Int,
    val thinking: Boolean,
    /** Ask the model to review its own answer once before finalizing. */
    val selfCheck: Boolean,
    /** "naber", "nasılsın": a greeting gets no thinking, no inner council and short instructions on every level (D137). */
    val smallTalk: Boolean = false,
    /** A sum or a small puzzle told in words (D143): worked out in a hidden field before the first sentence. */
    val sum: Boolean = false,
    /** "Fıkra anlat", "bir teşekkür mesajı yaz", "daha kısa olsun" (D143): the thing itself is wanted now, not talk about it. */
    val make: Boolean = false,
    /** "Ne pişirsem?", "ne önerirsin?" (D143): suggestions first, no question back. */
    val advice: Boolean = false,
)

/**
 * A greeting or a few words of small talk ("naber", "selam Rick, nasılsın?", "iyi geceler"): every word is
 * one of these and at least one is a greeting. Anything else in the sentence ("selam, bana kod yaz") makes it
 * an ordinary question. The user (D137): a 12B "naber" on "Yüksek" thought for minutes and said nothing.
 */
object SmallTalk {
    const val MAX_WORDS = 8
    private val GREETING = setOf(
        "merhaba", "merhabalar", "mrb", "selam", "selamlar", "slm", "naber", "nbr", "napiyorsun", "napiyon", "naptin",
        "napiyosun", "nasilsin", "nasilsiniz", "nasilsn", "gunaydin", "tunaydin", "aksamlar", "geceler", "gunler",
        "tesekkurler", "tesekkur", "tesekkurederim", "sagol", "sagolun", "sagolasin", "eyvallah", "gorusuruz",
        "hosca", "haber", "gidiyor", "yapiyorsun", "yapiyorsunuz", "aleykum", "selamun", "aleykumselam", "iyiyim",
    )
    private val ALSO = setOf(
        "rick", "hey", "ya", "abi", "abla", "kanka", "dostum", "canim", "sen", "siz", "ben", "bende", "de", "da",
        "iyi", "misin", "misiniz", "nasil", "ne", "kal", "kalin", "ederim", "cok",
        "sana", "size", "hos", "geldin", "buldum", "bugun", "peki", "o", "zaman", "her", "sey", "yolunda", "mi",
        "tamam", "ok", "neler", "var", "yok", "nasilsin",
    )

    fun matches(text: String): Boolean {
        val words = Turkish.normalize(text).replace(Regex("[^a-z ]"), " ").trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty() || words.size > MAX_WORDS) return false
        return words.all { it in GREETING || it in ALSO } && words.any { it in GREETING }
    }
}

/**
 * Heuristic complexity score (idea from OpenJarvis complexity.py): looks for code, math and
 * reasoning signals ("açıkla", "karşılaştır", "neden") plus length.
 */
object ComplexityScorer {
    private val CODE = Regex("```|\\b(kod|kodu|fonksiyon|python|kotlin|java|javascript|sql|regex|algoritma|derle|hata ayikla|debug|class|def|stack trace)\\b|[{};]\\s*$")
    private val MATH = Regex("\\b(integral|turev|denklem|olasilik|ispat|kanitla|matris|limit|logaritma|istatistik|ortalama|varyans)\\b|\\d\\s*[+\\-*/^]\\s*\\d")
    private val REASONING = listOf(
        "acikla", "karsilastir", "neden", "nicin", "nasil calisir", "fark", "analiz", "degerlendir",
        "avantaj", "dezavantaj", "adim adim", "planla", "strateji", "yorumla", "ozetle", "tartis",
    )

    fun score(text: String): Int {
        val n = Turkish.normalize(text)
        var s = 0
        if (text.length > 120) s += 1
        if (text.length > 300) s += 1
        if (CODE.containsMatchIn(n) || text.contains("```")) s += 2
        if (MATH.containsMatchIn(n)) s += 2
        s += REASONING.count { n.contains(it) }.coerceAtMost(3)
        if (text.count { it == '?' } > 1) s += 1
        return s
    }

    private val NUMBER = Regex("\\b\\d[\\d.,]*|\\b(?:yarisi|yarisini|iki kati|uc kati|kati|ucte|dortte|beste|yuzde|duzine)\\b")
    /** "10 gün sonra hangi gün?" */
    private val DAYS_ON = Regex("\\b\\d+ (?:gun|hafta|ay|saat|dakika) (?:sonra|once)\\b.*\\b(?:hangi gun|hangi ay|saat kac|gunlerden)\\b")
    private val HOW_MANY = Regex("\\b(?:kac|ne kadar|toplam\\w*|kacta|kaca)\\b")

    /** "12 elması var, 5 daha aldı, kaç oldu?": two numbers and a question how many. */
    fun isSum(text: String): Boolean {
        val n = Turkish.normalize(text)
        if (Router.isPuzzle(text) || DAYS_ON.containsMatchIn(n)) return true
        return HOW_MANY.containsMatchIn(n) && NUMBER.findAll(n).count() >= 2
    }

    private val YEAR = Regex("(?:1\\d|20)\\d{2}")

    /**
     * "Saatte 80 kilometre giden bir araç 2 saat 30 dakikada kaç kilometre yol alır?" holds all it needs; "kaç kilometre" sent it to
     * the encyclopedia (D143). Not so with a name in it, or with years: "1923 ile 1938 arasında kaç seçim yapıldı?".
     */
    fun isWholeSum(text: String): Boolean = isSum(text) &&
        NUMBER.findAll(Turkish.normalize(text)).count { !YEAR.matches(it.value.trimEnd('.', ',')) } >= 2 &&
        io.github.ahmetdurmus1218.jarvis.core.knowledge.WikiQuestion.names(text).isEmpty()

    private val MAKE = Regex(
        "\\b(?:(?:anlat|yaz|hazirla|olustur|oner|listele|sirala|uydur|kisalt|uzat|duzelt|cevir|ozetle|genislet|acikla|planla|karsilastir|tamamla|soyle|devam et|" +
            "(?:ornek|ornegi|fikir|oneri|onerisi|tavsiye|tarif|tarifi|bilgi|liste|listesi|plan|plani|program|programi) (?:ver|yap|cikar|yaz)|(?:bilmece|soru|bulmaca) (?:sor|yap)|" +
            "(?:biraz|daha|detayli) (?:daha )?ac)(?:sana|sene|(?:i|a|e|abili|ebili|iveri)?r (?:misin|musun))?|(?:kisa|uzun|resmi|samimi|basit|sade|komik|guzel|ayrintili|detayli) olsun)$",
    )
    private val POLITE = Regex("^(?:rick|hadi|lutfen|peki|tamam|simdi)\\s+|\\s+(?:lutfen|rick|bana|hadi)$")

    /** The user wants something made or told: the sentence ends in that verb. */
    fun isMake(text: String): Boolean {
        var n = Turkish.normalize(text).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()
        repeat(3) { n = n.replace(POLITE, "").trim() }
        return MAKE.containsMatchIn(n)
    }

    /** "Ne önerirsin?", "nasıl sevdirebilirim?", "neden iyidir?": wants advice or a reason, more than one line of chat. */
    private val ADVICE = Regex("\\b(?:nasil \\w*(?:irim|arim|erim|urum|sem|sam|meliyim|maliyim)|neden|niye|nicin)\\b")
    private val SUGGEST = Regex("\\bne \\w*(?:sem|sam)\\b|\\b(?:ne (?:onerirsin|onerirsiniz|tavsiye edersin|yapayim|yapmaliyim|yapabilirim)|hangisini (?:secsem|alsam|onerirsin))\\b")

    private val WHAT_NOW = Regex("(?:(?:sence|peki|simdi|ben|ya|e) )*ne (?:yapayim|yapmaliyim|yapsam|yapsam ki)(?: sence| simdi| peki)?")

    fun budget(text: String): Budget {
        val s = score(text)
        return when {
            s >= 4 -> Budget(Complexity.HARD, maxTokens = 2048, thinking = true, selfCheck = true)
            // Said at once, E4B only announced it ("Hadi hesaplayalım") or guessed. Its thinking mode got it right but took
            // one to two and a half minutes on a processor; a short working-out in the answer itself takes seconds.
            isSum(text) -> Budget(Complexity.MEDIUM, maxTokens = 768, thinking = false, selfCheck = false, sum = true)
            isMake(text) -> Budget(Complexity.MEDIUM, maxTokens = 1024, thinking = false, selfCheck = false, make = true)
            // "Sence ne yapmalıyım?" alone is about what was just told: talk, not a list of ideas.
            WHAT_NOW.matches(Turkish.normalize(text).trim().trimEnd('?', '.', ' ')) -> Budget(Complexity.EASY, maxTokens = 640, thinking = false, selfCheck = false)
            SUGGEST.containsMatchIn(Turkish.normalize(text)) -> Budget(Complexity.MEDIUM, maxTokens = 768, thinking = false, selfCheck = false, advice = true)
            s >= 2 || ADVICE.containsMatchIn(Turkish.normalize(text)) -> Budget(Complexity.MEDIUM, maxTokens = 768, thinking = false, selfCheck = false)
            // The JSON frame alone takes ~40 tokens: 256 cut answers off mid-sentence.
            else -> Budget(Complexity.EASY, maxTokens = 640, thinking = false, selfCheck = false)
        }
    }

    /** A knowledge question is answered from sources at some length, however short the question ("Atatürk kimdir?"). */
    fun forKnowledge(b: Budget): Budget = if (b.complexity == Complexity.EASY) b.copy(complexity = Complexity.MEDIUM, maxTokens = 768) else b
}

sealed interface Route {
    data class Quick(val command: QuickCommand) : Route
    /** Factual question: search local sources first and answer only from them. */
    data class Knowledge(
        val budget: Budget,
        /** Known only by its shape (D143, [WorldQuestion]): in the middle of a talk it may lean on what was said before. */
        val byShape: Boolean = false,
    ) : Route
    data class Chat(val budget: Budget) : Route
}

object Router {
    private val KNOWLEDGE = Regex(
        "\\b(kimdir|kim|nedir|ne zaman|nerede|nerededir|kac yilinda|hangi yil|nufusu|baskenti|yuzolcumu|" +
            "yuksekligi|uzunlugu|tarihi|kurucusu|yazari|baskani|kac kilometre|kac metre|ne kadar buyuk|" +
            "hakkinda bilgi|anlat bana|bilgi ver)\\b",
    )
    /** "Ayşe Banu'dan uzun, Banu Ceren'den uzun. En kısa kim?": a statement, then a question with no subject of its own. */
    private val PUZZLE = Regex("[.;:!]\\s+(?:En\\s+\\p{L}+|Hangisi|Kim|Kaç|Toplam)\\b(?:\\s+\\p{Ll}+){0,4}\\s*\\?$")
    private val HELLO = Regex("^\\s*(?:merhaba|selam|günaydın|iyi akşamlar|iyi geceler|iyi günler)(?:\\s+rick)?\\s*[,.!]+\\s+", RegexOption.IGNORE_CASE)
    private val CHITCHAT = Regex("^(merhaba|selam|gunaydin|iyi aksamlar|iyi geceler|nasilsin|tesekkurler|tesekkur ederim|sagol|eyvallah)\\b")

    /**
     * Questions about the user, their people and things, or Rick itself ("Sen kimsin?", "Annem nerede
     * yaşıyor?", "Anahtarım nerede?"): they carry "kim" or "nerede" but no encyclopedia knows them.
     * They go to the conversation, where memory answers, instead of a Wikipedia search that must fail.
     */
    private val PERSONAL = Regex(
        "\\b(ben|benim|bana|beni|bende|sen|senin|sana|seni|sende|siz|sizin|size|sizi|biz|bizim|kendim|kendin|" +
            "kimim|kimsin|nasilsin|adim|adin|ismim|ismin|yasim|yasin|" +
            "(annem|babam|esim|kizim|oglum|kardesim|ablam|abim|dedem|ninem|anneannem|babaannem|teyzem|halam|dayim|amcam|" +
            "kuzenim|arkadasim|sevgilim|kocam|karim|cocugum|cocuklarim|torunum|patronum|komsum|kopegim|kedim|" +
            "telefonum|anahtarim|arabam|evim|cuzdanim|gozlugum|kitabim|dogum gunum|randevum|toplantim|ilacim|ilaclarim)\\w*)\\b",
    )

    fun isPuzzle(text: String): Boolean = PUZZLE.containsMatchIn(text.trim())

    fun route(text: String): Route {
        QuickCommandRouter.route(text)?.let { return Route.Quick(it) }
        val n = Turkish.normalize(text)
        val budget = ComplexityScorer.budget(text)
        if (SmallTalk.matches(text)) return Route.Chat(budget.copy(smallTalk = true))
        // "Selam Rick. Everest nerede?": the greeting does not turn the question into small talk (D143).
        HELLO.find(text)?.let { h -> text.substring(h.range.last + 1).takeIf { it.trim().contains(' ') && it.trim().endsWith("?") }?.let { return route(it.trim()) } }
        if (CHITCHAT.containsMatchIn(n)) return Route.Chat(budget)
        // "Zencefilin faydası ne?", "ilacımın yan etkileri": a health question is answered from the books,
        // even when it is about the user's own medicine (D101).
        if (io.github.ahmetdurmus1218.jarvis.core.health.Health.isQuestion(text)) return Route.Knowledge(ComplexityScorer.forKnowledge(budget))
        // Everything needed was just told; no encyclopedia knows this Ayşe (D143).
        if (isPuzzle(text) || ComplexityScorer.isWholeSum(text)) return Route.Chat(budget)
        if (KNOWLEDGE.containsMatchIn(n) && !PERSONAL.containsMatchIn(n)) return Route.Knowledge(ComplexityScorer.forKnowledge(budget))
        if (WorldQuestion.matches(text) && (WorldQuestion.tells(text) || !PERSONAL.containsMatchIn(n))) return Route.Knowledge(ComplexityScorer.forKnowledge(budget), byShape = true)
        return Route.Chat(budget)
    }
}

/**
 * A question about the world by its shape (D143). The word list of [Router] knew "kimdir" and "nedir" but not
 * "Malazgirt Savaşı hangi yılda yapıldı?" or "Everest ne kadar yüksek?": half of the exam's fact questions were
 * answered from the brain's memory although the library had the answer. Questions about the speaker, about what to
 * do, sums and requests to write something are not of this kind.
 */
object WorldQuestion {
    private val ASK = Regex(
        "\\b(kim|kimdir|kimdi|kimler|kimlerdir|kime|kimin|nedir|ne|nerede|neresi|neresidir|nereden|nereye|kac|kactir|kacinci|hangi|hangisi|hangisidir|nasil|neden|niye|nicin|neler|nelerdir|hangileri)\\b",
    )
    /** Nouns that only look like "-im", "-sek" or "-tin" words of the speaker. */
    private const val NOUN = "(?!(?:birim|mevsim|iklim|resim|cisim|isim|bilim|egitim|uretim|tuketim|yatirim|devrim|evrim|verim|bolum|olum|dogum|akim|" +
        "takim|kurum|yorum|durum|toplum|uzum|olcum|cozum|tarim|iletim|denetim|yonetim|ogretim|dagitim|basim|kasim|" +
        "gerilim|iletisim|gelisim|degisim|secim|yarim|yuksek|kadin|altin|aydin|yakin|butun|dalgin|yardim|sinif|kaldirim|" +
        "esek|orumcek|eserim|kursun|uzum)\\w*\\b)"

    /** "ne pişireyim", "nasıl yapabilirim", "ne dersin", "çayımı": the speaker, Rick or their things are meant. */
    private val YOU_AND_ME = Regex(
        "\\b$NOUN\\w+(?:[iu]yorum|[iu]yoruz|yorsun|yorsunuz|[ae]yim|[ae]lim|s[ae]m|s[ae]k|l[iu]yim|l[iu]yiz|m[ae]liyim|[iuae]rim|[ae]rsin|[iu]rsin|[ae]rsiniz|[iu]rsiniz|[iu]rsun|[iu]rsunuz|c[ae]gim|c[ae]giz|c[ae]ksin|[dt][iu]n|[dt][iu]niz|[dt][iu]m|[dt][iu]k|[a-z]{2}s[iu]n(?:iz)?)\\b" +
        "|\\b(?:misin|musun|misiniz|musunuz|miyim|muyum|miyiz|muyuz)\\b" +
        "|\\b$NOUN\\w{2,}(?:[iu]m|[iu]m[iu]z)(?:i|u|in|un|a|e|da|de|dan|den|la|le)?\\b" +
        "|\\b(?:arabam|kiram|kartim|sozlesmem|annem|babam)\\w*\\b",
    )
    /** Advice, taste, writing and translating: the brain's own work. */
    private val OWN_WORK = Regex(
        "\\b(?:sence|tavsiye\\w*|oner\\w*|fikir|fikri|saka|fikra|siir\\w*|hikaye|masal|yaz|cevir\\w*|ingilizcesi|almancasi|turkcesi|rica|lutfen|bugun|yarin|dun|simdi|hava)\\b",
    )

    /** "Bana Göbeklitepe'yi anlat", "Barış Manço'yu anlat": a named thing to be told about. */
    private val TELL = Regex("\\p{Lu}\\p{L}+['’]\\p{L}+\\s+(?:kısaca\\s+)?anlat\\p{L}*[.!?]*$")

    /** "Balinalar memeli mi?", "Van Gölü'nün suyu tuzlu mu?": yes or no about a kind or a named thing, not about this moment. */
    private val YES_NO = Regex("^(?:\\p{L}+l[ae]r\\s|.*\\p{Lu}\\p{L}+['’]\\p{L}+\\s).*\\s(?:mi|mu|mı|mü)(?:dir|dur|dır|dür)?\\s*\\?\\s*$", RegexOption.IGNORE_CASE)
    private val PAST = Regex("\\w+(?:[dt][iu]|iyor|uyor|mis|mus|acak|ecek)(?:lar|ler)?\\s+(?:mi|mu)\\b")

    /** "Bana X'i anlat": "bana" is only who listens. */
    fun tells(text: String): Boolean = TELL.containsMatchIn(text.trim())

    fun matches(text: String): Boolean {
        val n = Turkish.normalize(text)
        val asks = ASK.containsMatchIn(n) || tells(text) || (YES_NO.containsMatchIn(text.trim()) && !PAST.containsMatchIn(n))
        if (!asks || YOU_AND_ME.containsMatchIn(n) || OWN_WORK.containsMatchIn(n)) return false
        // "12 elması var, 5 daha aldı, kaç oldu": a sum, not a fact.
        if (Regex("\\d+").findAll(n).count() >= 2 || (n.contains("yuzde") && n.contains("kac"))) return false
        if (n.length > MAX_LENGTH || ComplexityScorer.budget(text).complexity == Complexity.HARD) return false
        return subject(text).isNotEmpty()
    }

    /** The words that say what the question is about; empty for "Peki kaç yaşında öldü?" ([Terms] roots). */
    fun subject(text: String): List<String> = io.github.ahmetdurmus1218.jarvis.core.knowledge.Terms
        .of(io.github.ahmetdurmus1218.jarvis.core.knowledge.WikiQuery.clean(text)).filter { it !in GENERAL }

    /** Stands on its own: it names its subject and does not point back ("o", "onun", "orada", "peki"). */
    fun standsAlone(text: String): Boolean = subject(text).isNotEmpty() && !BACK.containsMatchIn(Turkish.normalize(text))

    private val BACK = Regex("^(?:peki|ya|ve)\\b|\\b(?:o|onu|onun|ona|ondan|onlar|onlari|onlarin|bu|bunu|bunun|buna|bundan|bunlar|orada|orasi|oranin|burada|burasi|sonuncusu|digeri|digerleri)\\b")

    /** Five-letter roots that ask but name nothing. */
    private val GENERAL = setOf(
        "kim", "kime", "kimin", "zaman", "nerde", "nered", "neres", "nereye", "yil", "yilda", "yilin", "tarih", "yas", "yasin", "yasta",
        "oldu", "olur", "olmus", "olmak", "dogdu", "yapil", "yapti", "yapar", "kurul", "kuruc", "bitti", "biter", "basla", "peki", "neden", "niye",
        "nicin", "kisi", "tane", "saat", "gun", "ay", "sey", "var", "yok", "onun", "onu", "ona", "orada", "bunun", "bunu", "buna",
        "demek", "yarar", "buyuk", "uzun", "yukse", "geldi", "gitti",
    )

    private const val MAX_LENGTH = 200
}
