package io.github.ahmetdurmus1218.jarvis.core.learning

import io.github.ahmetdurmus1218.jarvis.core.knowledge.Terms
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish

/**
 * Does a new question ask the same thing as a question the user taught Rick about? (D113)
 *
 * Two parts must agree, after the edit layer of wtable-lm (a lesson fires only when its subject is in
 * the question *and* the question means the same): the subject (the content words, Turkish stems) and
 * what is asked about it (a place, a person, a number, a time, a reason, a way, a definition). Word
 * overlap alone answered "Ankara nerede?" with a lesson taught for "Ankara kimdir?", and missed
 * "başkenti hangi şehir?" for "başkenti neresi?".
 */
object QuestionMatch {
    enum class Asks { TIME, PLACE, PERSON, NUMBER, WHY, HOW, WHAT }

    data class Shape(val asks: Set<Asks>, val subject: Set<String>)

    // Order matters: longer phrases first, each removed before the next is looked for.
    private val patterns: List<Pair<Asks?, Regex>> = listOf(
        Asks.TIME to Regex("\\b(ne zaman|hangi (yil|tarih|yuzyil|gun|ay|donem|cag|sene)\\w*|kac (yilinda|yilindan|tarihinde|senesinde))\\b"),
        Asks.WHY to Regex("\\b(neden|nicin|niye|ne icin)\\b"),
        Asks.NUMBER to Regex("\\b(ne kadar|kac tane|yuzde kac|kac\\w*)\\b"),
        Asks.PLACE to Regex("\\b(nere\\w*|hangi (sehir|ulke|il|ilce|kita|yer|bolge|semt|mahalle)\\w*)\\b"),
        Asks.PERSON to Regex("\\b(kim|kimdir|kimin|kime|kimi|kimler\\w*|hangi kisi\\w*)\\b"),
        Asks.HOW to Regex("\\b(nasil\\w*)\\b"),
        Asks.WHAT to Regex("\\b(ne|nedir|neler|nelerdir|neyi|neyin|neye)\\b"),
        // "hangi …" / "hangisi" picks one of something: says nothing about what kind.
        null to Regex("\\b(hangi|hangisi\\w*)\\b"),
    )

    fun shape(question: String): Shape {
        var text = Turkish.normalize(question.replace('’', '\'').replace(Regex("'\\p{L}+"), " "))
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        val asks = mutableSetOf<Asks>()
        for ((kind, re) in patterns) {
            if (re.containsMatchIn(text)) {
                kind?.let(asks::add)
                text = re.replace(text, " ")
            }
        }
        return Shape(asks, Terms.of(text).toSet())
    }

    /** Both say what they ask and it differs: a lesson for one must not answer the other. */
    fun conflict(a: Shape, b: Shape): Boolean = a.asks.isNotEmpty() && b.asks.isNotEmpty() && a.asks.intersect(b.asks).isEmpty()

    /** Subject words of [from] also in [to] (a stem, or a short word that is the other's start: "dag"/"dagi"). */
    fun shared(from: Set<String>, to: Set<String>): Int = from.count { w -> to.any { same(w, it) } }

    private fun same(a: String, b: String): Boolean =
        a == b || (minOf(a.length, b.length) >= 3 && !a[0].isDigit() && (a.startsWith(b) || b.startsWith(a)))

    /**
     * How surely [question] is the taught [lesson] question, 0…1; 0 when it is not. Same kind of question,
     * at least 80% of the lesson's subject in the question and 75% of the question's subject in the lesson.
     */
    fun sameQuestion(question: Shape, lesson: Shape): Double {
        if (question.asks != lesson.asks || lesson.subject.isEmpty() || question.subject.isEmpty()) return 0.0
        val lessonCovered = shared(lesson.subject, question.subject).toDouble() / lesson.subject.size
        val questionCovered = shared(question.subject, lesson.subject).toDouble() / question.subject.size
        return if (lessonCovered >= 0.8 && questionCovered >= 0.75) (lessonCovered + questionCovered) / 2 else 0.0
    }
}
