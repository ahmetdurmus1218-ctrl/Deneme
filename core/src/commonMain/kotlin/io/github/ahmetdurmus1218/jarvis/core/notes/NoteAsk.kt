package io.github.ahmetdurmus1218.jarvis.core.notes

import io.github.ahmetdurmus1218.jarvis.core.text.Turkish

/**
 * Which questions are about a folder of notes: broken links (answered by [NoteScan] alone) or a question
 * about the notes' content (narrowed by [NoteFilter], then the model). Only asked when the words say so.
 */
object NoteAsk {
    enum class Kind { BROKEN_LINKS, CONTENT }

    private val BROKEN = listOf(
        " kirik bag", " bozuk bag", " kirik link", " bozuk link", " calismayan bag", " calismayan link",
        " olu bag", " olu link", " eksik resim", " kirik resim", " acilmayan bag", " kopuk bag",
    )
    private val FOLDER = listOf(
        " notlarim", " notlarimda", " notlarimdaki", " notlarimin", " klasorumdeki not", " klasordeki not",
        " not klasor", " obsidian", " notlarda ", " notlardaki ",
    )

    fun parse(text: String): Kind? {
        val t = " " + Turkish.normalize(text).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim() + " "
        if (BROKEN.any { it in t }) return Kind.BROKEN_LINKS
        if (FOLDER.any { it in t }) return Kind.CONTENT
        return null
    }

    const val NO_FOLDER = "Klasör seçilmedi, bu yüzden notlara bakamadım."
    const val NO_NOTES = "Seçilen klasörde not (.md ya da .txt) bulamadım."
}
