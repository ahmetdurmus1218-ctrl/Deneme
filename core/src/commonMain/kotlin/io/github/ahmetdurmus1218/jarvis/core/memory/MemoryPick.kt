package io.github.ahmetdurmus1218.jarvis.core.memory

import io.github.ahmetdurmus1218.jarvis.core.text.Turkish

/**
 * Which remembered facts go into the prompt. Only the newest used to go, so anything said more than
 * 30 facts ago was invisible when answering (docs/research/COMPISHCO.md 6B). Now the facts that share
 * words with the question come first, whatever their age, then the newest ones fill the rest.
 */
object MemoryPick {
    fun select(facts: List<Fact>, question: String, max: Int, relevantMax: Int = max / 3): List<Fact> {
        if (facts.size <= max) return facts
        val q = roots(question)
        val newest = facts.takeLast(max - relevantMax)
        val older = facts.dropLast(newest.size)
        val relevant = if (q.isEmpty()) emptyList() else older
            .map { it to roots(it.text).count { r -> r in q } }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<Fact, Int>> { it.second }.thenByDescending { it.first.id })
            .take(relevantMax)
            .map { it.first }
        // Older relevant facts first, then the newest: the order the prompt has always had (oldest → newest).
        val fill = facts.takeLast(max - relevant.size)
        return relevant.sortedBy { it.id } + fill.filter { it !in relevant }
    }

    /** Word roots: the first four letters of longer words, so "kızımın" and "kızının" meet at "kizi"; common words left out. */
    private fun roots(text: String): Set<String> =
        Turkish.normalize(text).split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 4 && it !in STOP }
            .map { it.take(4) }
            .toSet()

    private val STOP = setOf(
        "kullanici", "kullanicinin", "kullaniciya", "benim", "senin", "bana", "sana", "neydi", "nedir", "nerede",
        "nasil", "zaman", "hangi", "kadar", "olarak", "icin", "gibi", "daha", "cok", "biraz", "bunu", "sunu",
        "seviyor", "sever", "hatirliyor", "musun", "misin", "biliyor",
    )
}
