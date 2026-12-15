package io.github.ahmetdurmus1218.jarvis.core.media

import io.github.ahmetdurmus1218.jarvis.core.text.Turkish

/**
 * Voice cloning's rule and words (D109). Rick learns a voice only after the user says, for that recording,
 * that it is their own voice or that its owner allowed it. Nothing is learned on silence or on a vague
 * answer; a "no" drops the recording. What Rick makes in a learned voice is marked as made by Rick.
 */
object VoiceConsent {
    const val QUESTION =
        "Bu kayıttaki ses sizin mi, ya da sesin sahibi öğrenmeme izin verdi mi? Başkasının sesini izinsiz " +
            "kopyalamam. \"Evet, benim sesim\" ya da \"Evet, izni var\" derseniz öğrenirim; \"Hayır\" derseniz kaydı bırakırım."

    const val DECLINED = "Tamam, bu sesi öğrenmedim. Kayıt hiçbir yerde saklanmadı."

    /** What Rick says in a newly learned voice, saved as a sample file. */
    const val SAMPLE = "Merhaba, ben Rick. Bu sesi sahibinin izniyle öğrendim; yazdıklarınızı artık bu sesle okuyabilirim."

    /** true: consent given; false: refused; null: the sentence is not an answer to the question. */
    fun answer(text: String): Boolean? {
        val t = words(text)
        fun has(vararg w: String) = w.any { t.contains(" $it ") }
        return when {
            has("hayir", "yok", "izni yok", "izin yok", "degil", "vazgec", "vazgectim", "iptal", "istemiyorum", "olmaz") -> false
            has("evet", "benim sesim", "sesim", "benim", "izni var", "izin var", "izin verdi", "izin veriyor", "izin veriyorum",
                "onayliyorum", "onay", "tamam", "olur", "kabul") -> true
            else -> null
        }
    }

    /** "öğrendiğin sesi unut", "klon sesimi sil": the learned voice is deleted. */
    fun isForget(text: String): Boolean {
        val t = words(text)
        val voice = listOf(" klon ses", " ogrendigin ses", " ogrendigin sesimi", " sesimi ", " klonu ", " klon sesimi").any { t.contains(it) }
        val forget = listOf(" unut", " sil ", " silin", " kaldir", " yok et").any { t.contains(it) }
        return voice && forget
    }

    /**
     * "benim sesimle oku: …", "klon sesle söyle …", "öğrendiğin sesle şunu oku …": the words to say, or null.
     * The words are taken from the original text (after the command), so their spelling is kept.
     */
    fun speakRequest(text: String): String? {
        // Lower case one character at a time, so the match's positions are the original text's.
        val m = SPEAK.find(String(CharArray(text.length) { text[it].lowercaseChar() })) ?: return null
        val rest = text.substring(m.range.last + 1).trim().trimStart(':', ',', '-', '–', ' ').trim().trim('"', '“', '”', '\'')
        return rest.takeIf { it.any(Char::isLetterOrDigit) }
    }

    private fun words(text: String) = " " + Turkish.normalize(text).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim() + " "

    private val SPEAK = Regex(
        "(benim\\s+sesimle|sesimle|klon\\s+sesimle|klon\\s+sesle|öğrendiğin\\s+sesle|ogrendigin\\s+sesle|öğrendiğin\\s+sesimle)\\s+" +
            "(şunu\\s+|sunu\\s+|bunu\\s+)?(oku|söyle|soyle|seslendir|konuş|konus)(\\s*[:,-])?",
    )
}
