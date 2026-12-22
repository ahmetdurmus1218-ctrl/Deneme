package io.github.ahmetdurmus1218.jarvis.core.link

import io.github.ahmetdurmus1218.jarvis.core.AssistantName
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish

/** Spoken or typed link commands (D58): "PC'ye sor: …", "PC ile eşitle", "PC bağlantısı". */
sealed interface LinkCommand {
    data class Ask(val question: String) : LinkCommand
    data object Sync : LinkCommand
    data object Open : LinkCommand

    companion object {
        private const val J = "^(?:hey )?(?:${AssistantName.WAKE})?[ ,]*"
        private const val PC = "(?:pc|pcye|pc ye|bilgisayar|bilgisayara|bilgisayarima|masaustu|masaustune)"
        private val ASK = Regex("${J}$PC (?:sor|danis)[ :,]+(.+)$")
        private val ASK_TAIL = Regex("${J}(.+?)[ ,]+(?:pc ye|pcye|bilgisayara) sor$")
        private val SYNC = Regex("${J}(?:(?:pc|bilgisayar|telefon)(?: ?(?:ile|la|le|yla|yle))? )?(?:esitle|esitlen|senkronize et|eslestir ve esitle)$")
        private val OPEN = Regex("${J}(?:(?:pc|bilgisayar|telefon) baglantisi(?:ni ac)?|(?:pc ye|pcye|bilgisayara|telefona) baglan)$")

        fun parse(text: String): LinkCommand? {
            // "PC ile eşitle lütfen", "Rick, …": the question itself ("PC'ye sor: …") keeps its own words.
            val raw = if (text.contains(':')) io.github.ahmetdurmus1218.jarvis.core.router.Addressed.withoutCall(text) else io.github.ahmetdurmus1218.jarvis.core.router.Addressed.command(text)
            val n = Turkish.normalize(raw).replace("'", " ").replace(Regex("[?.!]+$"), "").replace(Regex(" +"), " ").trim()
            if (ASK.containsMatchIn(n) || ASK_TAIL.containsMatchIn(n)) return question(raw)?.let(::Ask)
            if (SYNC.matches(n)) return Sync
            if (OPEN.matches(n)) return Open
            return null
        }

        private val PC_WORDS = setOf("pc", "pcye", "bilgisayar", "bilgisayara", "bilgisayarima", "masaustu", "masaustune")
        private val WAKE_WORD = Regex("^(?:hey|${AssistantName.WAKE})$")

        /** The question in the user's own letters: after "PC'ye sor", or before "… PC'ye sor". */
        private fun question(raw: String): String? {
            val words = raw.trim().trimEnd('?', '.', '!').split(Regex("\\s+")).filter { it.isNotEmpty() }
            val keys = words.map { Turkish.normalize(it).replace(Regex("[^a-z0-9]"), "") }
            val sor = keys.indexOfFirst { it == "sor" || it == "danis" }
            if (sor < 0) return null
            val text = if (sor > 0 && keys[sor - 1] in PC_WORDS && sor < words.size - 1 && keys.take(sor - 1).all { WAKE_WORD.matches(it) || it.isEmpty() }) {
                words.drop(sor + 1)
            } else {
                words.take(sor).dropLast(1).dropWhile { WAKE_WORD.matches(Turkish.normalize(it).replace(Regex("[^a-z0-9]"), "")) }
            }
            return text.joinToString(" ").trim(' ', ':', ',').ifBlank { null }
        }
    }
}
