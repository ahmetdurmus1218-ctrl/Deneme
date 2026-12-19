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
    /** "naber", "nasılsın": a greeting gets no thinking, no inner council and short instructions on every level (D138). */
    val smallTalk: Boolean = false,
)

/**
 * A greeting or a few words of small talk ("naber", "selam Rick, nasılsın?", "iyi geceler"): every word is
 * one of these and at least one is a greeting. Anything else in the sentence ("selam, bana kod yaz") makes it
 * an ordinary question. The user (D138): a 12B "naber" on "Yüksek" thought for minutes and said nothing.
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

    fun budget(text: String): Budget {
        val s = score(text)
        return when {
            s >= 4 -> Budget(Complexity.HARD, maxTokens = 2048, thinking = true, selfCheck = true)
            s >= 2 -> Budget(Complexity.MEDIUM, maxTokens = 768, thinking = false, selfCheck = false)
            // The JSON frame alone takes ~40 tokens: 256 cut answers off mid-sentence.
            else -> Budget(Complexity.EASY, maxTokens = 384, thinking = false, selfCheck = false)
        }
    }

    /** A knowledge question is answered from sources at some length, however short the question ("Atatürk kimdir?"). */
    fun forKnowledge(b: Budget): Budget = if (b.complexity == Complexity.EASY) b.copy(complexity = Complexity.MEDIUM, maxTokens = 768) else b
}

sealed interface Route {
    data class Quick(val command: QuickCommand) : Route
    /** Factual question: search local sources first and answer only from them. */
    data class Knowledge(val budget: Budget) : Route
    data class Chat(val budget: Budget) : Route
}

object Router {
    private val KNOWLEDGE = Regex(
        "\\b(kimdir|kim|nedir|ne zaman|nerede|nerededir|kac yilinda|hangi yil|nufusu|baskenti|yuzolcumu|" +
            "yuksekligi|uzunlugu|tarihi|kurucusu|yazari|baskani|kac kilometre|kac metre|ne kadar buyuk|" +
            "hakkinda bilgi|anlat bana|bilgi ver)\\b",
    )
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

    fun route(text: String): Route {
        QuickCommandRouter.route(text)?.let { return Route.Quick(it) }
        val n = Turkish.normalize(text)
        val budget = ComplexityScorer.budget(text)
        if (SmallTalk.matches(text)) return Route.Chat(budget.copy(smallTalk = true))
        if (CHITCHAT.containsMatchIn(n)) return Route.Chat(budget)
        // "Zencefilin faydası ne?", "ilacımın yan etkileri": a health question is answered from the books,
        // even when it is about the user's own medicine (D101).
        if (io.github.ahmetdurmus1218.jarvis.core.health.Health.isQuestion(text)) return Route.Knowledge(ComplexityScorer.forKnowledge(budget))
        if (KNOWLEDGE.containsMatchIn(n) && !PERSONAL.containsMatchIn(n)) return Route.Knowledge(ComplexityScorer.forKnowledge(budget))
        return Route.Chat(budget)
    }
}
