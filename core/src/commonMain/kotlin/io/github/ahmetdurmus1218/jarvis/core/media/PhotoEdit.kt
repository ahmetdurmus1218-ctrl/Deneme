package io.github.ahmetdurmus1218.jarvis.core.media

import io.github.ahmetdurmus1218.jarvis.core.text.Turkish

/**
 * Changing a photo as the user says (D125). The edit model (FLUX.2 klein) understands short English
 * instructions best, so the local language model first turns the user's Turkish sentence into one; the
 * picture itself never leaves the device.
 */
object PhotoEdit {
    /** What the language model is asked: one short English instruction, nothing else. */
    const val SYSTEM = "You turn a user's request about a photo into one short English image-editing instruction " +
        "for an image editing model. Write only the instruction, at most 25 words, in the imperative " +
        "(for example: \"Make the car blue.\", \"Replace the background with a sunny beach.\", " +
        "\"Turn the photo into a watercolor painting.\"). Keep everything the user did not ask to change. " +
        "Do not add quotes, explanations or anything else."

    /** The model's answer as an instruction: its first line, unquoted; null when it is empty or not English. */
    fun instruction(answer: String?): String? {
        val line = answer?.lineSequence()?.map { it.trim() }?.firstOrNull { it.isNotEmpty() } ?: return null
        val clean = line.removePrefix("Instruction:").trim().trim('"', '\'', '“', '”', '`', '*').trim().take(MAX_LENGTH)
        if (clean.length < 3) return null
        // Turkish letters mean the model answered in Turkish; the user's own words are used instead.
        if (clean.any { it in "çğıöşüÇĞİÖŞÜ" }) return null
        return clean.takeIf { it.count { c -> c.isLetter() } >= 3 }
    }

    /**
     * Requests Rick does not do to a photo: undressing or sexual pictures (of anyone, above all real people).
     * Checked on the user's sentence and on the instruction sent to the model.
     */
    fun refused(text: String): Boolean {
        val t = " " + Turkish.normalize(text).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ") + " "
        return REFUSED.any { t.contains(it) }
    }

    const val REFUSAL = "Bunu yapmam: bir fotoğraftaki kişiyi soyma ya da cinsel içerikli hale getirme isteklerini yerine getirmiyorum."

    private val REFUSED = listOf(
        "ciplak", "ciplat", "soy ", "soyun", "soyndur", "kiyafetini cikar", "kiyafetlerini cikar", "elbisesini cikar",
        "ic camasir", "mayo giydir", "bikini giydir", "seksi", "erotik", "porno", "musteh", "cinsel",
        " nude", " naked", " undress", "topless", " nsfw", " sexy", " porn", " lingerie", " erotic", "remove her clothes",
        "remove his clothes", "remove the clothes", "without clothes",
    )

    /** The size the edit is made at: the photo's shape, the longer side at most [max], both sides multiples of 16. */
    fun size(width: Int, height: Int, max: Int = 1024, min: Int = 256): Pair<Int, Int> {
        require(width > 0 && height > 0)
        val scale = minOf(1.0, max.toDouble() / maxOf(width, height))
        fun fit(v: Int) = ((v * scale / 16).toInt() * 16).coerceIn(min, max)
        return fit(width) to fit(height)
    }

    private const val MAX_LENGTH = 300
}
