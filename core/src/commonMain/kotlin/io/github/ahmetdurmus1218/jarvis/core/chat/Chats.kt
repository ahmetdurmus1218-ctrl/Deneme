package io.github.ahmetdurmus1218.jarvis.core.chat

import io.github.ahmetdurmus1218.jarvis.core.scene.Kaynak
import io.github.ahmetdurmus1218.jarvis.core.scene.Sahne
import io.github.ahmetdurmus1218.jarvis.core.studio.StudioScene
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import kotlinx.serialization.Serializable

/**
 * Saved conversations (D103), like the chat list of ChatGPT or Claude: each one has a title, its
 * exchanges and, once it grows long, a short summary of its older part that the model reads instead
 * of them ([ChatCompactor]). Kept on the device only, in the app's encrypted files.
 */
@Serializable
data class SavedTurn(
    val user: String,
    val scenes: List<Sahne> = emptyList(),
    val detay: String? = null,
    val kaynaklar: List<Kaynak> = emptyList(),
    /** A picture or a clip drawn in this exchange (D102). */
    val drawing: StudioScene? = null,
    /** Files Rick made (name, where it is). */
    val made: List<SavedFile> = emptyList(),
    val at: Long = 0,
    /** A 3D scene, a diagram or a chart was drawn in the Studio. */
    val inStudio: Boolean = false,
    val workshopId: String? = null,
) {
    /** What Rick said in this exchange, as one text. */
    val said: String get() = scenes.joinToString(" ") { it.ses }.trim()
}

@Serializable
data class SavedFile(val name: String, val where: String)

@Serializable
data class SavedChat(
    val id: String,
    val title: String,
    val created: Long,
    val updated: Long,
    val turns: List<SavedTurn> = emptyList(),
    /** The older part of the conversation in a few lines, for the model (the screen keeps every turn). */
    val summary: String = "",
    /** How many of the first [turns] the summary covers. */
    val summarized: Int = 0,
)

/** One row of the chat list. */
@Serializable
data class ChatEntry(val id: String, val title: String, val updated: Long, val count: Int)

object Chats {
    /** Most chats kept; the oldest go first when there are more (the user can delete any of them). */
    const val MAX_CHATS = 300

    /** Most exchanges kept in one chat; older ones live on only in its summary. */
    const val MAX_TURNS = 400

    /** Longest title, in characters. */
    const val TITLE_CHARS = 42

    /**
     * A chat's title from its first request: "📎 tahlil.pdf" → "tahlil.pdf", "rick saat kaç" → "Saat kaç",
     * cut at a word before [TITLE_CHARS].
     */
    fun title(firstRequest: String): String {
        var t = firstRequest.trim()
        // Emoji and marks in front ("🎨 ", "📎 ", "› ").
        t = t.dropWhile { !it.isLetterOrDigit() }
        // The name in front: "Rick, …" says nothing about the chat.
        val name = Regex("^(?i)(rick|jarvis)[,!.:]?\\s+")
        t = t.replace(name, "")
        t = t.replace(Regex("\\s+"), " ").trim().trimEnd('?', '.', '!', ',')
        if (t.isEmpty()) return "Yeni sohbet"
        if (t.length > TITLE_CHARS) {
            val cut = t.take(TITLE_CHARS)
            val space = cut.lastIndexOf(' ')
            t = (if (space >= TITLE_CHARS / 2) cut.take(space) else cut).trimEnd(',', ' ') + "…"
        }
        return Turkish.capitalizeFirst(t)
    }

    /** Where a chat sits in the list: "Bugün", "Dün", "Son 7 gün", "Bu ay", "Daha eski". */
    fun group(updated: Long, now: Long, dayStart: Long): String = when {
        updated >= dayStart -> "Bugün"
        updated >= dayStart - DAY -> "Dün"
        updated >= dayStart - 6 * DAY -> "Son 7 gün"
        updated >= now - 30 * DAY -> "Bu ay"
        else -> "Daha eski"
    }

    /** Whether a chat matches a search: its title or anything said in it, Turkish letters folded. */
    fun matches(chat: SavedChat, query: String): Boolean {
        val q = Turkish.normalize(query).trim()
        if (q.isEmpty()) return true
        if (Turkish.normalize(chat.title).contains(q)) return true
        return chat.turns.any { Turkish.normalize(it.user).contains(q) || Turkish.normalize(it.said).contains(q) }
    }

    /** The list, newest first. */
    fun entries(chats: Collection<SavedChat>): List<ChatEntry> =
        chats.sortedByDescending { it.updated }.map { ChatEntry(it.id, it.title, it.updated, it.turns.size) }

    /** A chat with one more exchange; the oldest dropped past [MAX_TURNS] (the summary still covers them). */
    fun append(chat: SavedChat, turn: SavedTurn, now: Long): SavedChat {
        val all = chat.turns + turn
        val drop = (all.size - MAX_TURNS).coerceAtLeast(0)
        return chat.copy(
            turns = all.drop(drop),
            summarized = (chat.summarized - drop).coerceAtLeast(0),
            updated = now,
            title = if (chat.turns.isEmpty() && chat.title == NEW) title(turn.user) else chat.title,
        )
    }

    const val NEW = "Yeni sohbet"
    private const val DAY = 24 * 60 * 60 * 1000L
}
