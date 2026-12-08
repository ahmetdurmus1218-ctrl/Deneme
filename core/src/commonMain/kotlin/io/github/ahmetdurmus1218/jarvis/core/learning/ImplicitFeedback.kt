package io.github.ahmetdurmus1218.jarvis.core.learning

import io.github.ahmetdurmus1218.jarvis.core.knowledge.Terms
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish

/**
 * Learning without being taught (D60): what the user says right after an answer already tells how it
 * went, so no 👍/👎 is needed. "Teşekkürler, süper" keeps the answer as a good example; "anlamadım",
 * or the same question asked again, puts it on the list of things to read about while idle.
 * Only the next message is looked at; nothing is ever sent anywhere.
 */
object ImplicitFeedback {
    enum class Verdict { LIKED, MISSED, NONE }

    private val THANKS = Regex(
        "\\b(tesekkur\\w*|sag ?ol\\w*|eyvallah|super|harika|mukemmel|bravo|aferin|eline saglik|cok iyi|cok guzel|guzel cevap|" +
            "tam istedigim|anladim tesekkur\\w*|tamam anladim|bu iyiydi|helal)\\b",
    )
    private val BUT = Regex("\\b(ama|fakat|ancak|lakin|degil)\\b")
    private val MISSED = Regex(
        "\\b(anlamadim|anlamadin|olmadi|sacma|alakasiz|yanlis|bilmiyorsun|cevap vermedin|soruma cevap ver|tekrar soruyorum|" +
            "bu degil|o degil|yine olmadi|hic olmadi|eksik)\\b",
    )

    /** How the answer to [prevQuestion] went, judged from [next], the user's following message. */
    fun judge(prevQuestion: String, next: String): Verdict {
        val n = Turkish.normalize(next).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex(" +"), " ").trim()
        if (n.isEmpty()) return Verdict.NONE
        val words = n.split(' ').size
        if (MISSED.containsMatchIn(n) && words <= 8) return Verdict.MISSED
        if (THANKS.containsMatchIn(n) && words <= 8 && !BUT.containsMatchIn(n)) return Verdict.LIKED
        // The same question again, in other words: the first answer did not help.
        val a = Terms.of(prevQuestion).toSet()
        val b = Terms.of(next).toSet()
        if (a.size >= 2 && b.size >= 2 && (a intersect b).size >= maxOf(a.size, b.size) * 0.7) return Verdict.MISSED
        return Verdict.NONE
    }
}
