package io.github.ahmetdurmus1218.jarvis.core.todo

import io.github.ahmetdurmus1218.jarvis.core.AssistantName
import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore
import io.github.ahmetdurmus1218.jarvis.core.link.SyncTodo
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class Todo(
    val id: Long,
    val text: String,
    val done: Boolean = false,
    val addedAt: Long = 0,
    /** Last added / ticked / unticked (for syncing with the other device; 0 in lists saved before 1.8). */
    val changedAt: Long = 0,
)

/** The user's to-do list (kept in the app's encrypted files). */
class TodoList(private val store: TextStore, private val clock: () -> Long = { 0L }) {
    @Serializable
    private data class Saved(
        val nextId: Long = 1,
        val items: List<Todo> = emptyList(),
        /** Items deleted here (normalized text → when), so syncing with the other device does not bring them back. */
        val gone: Map<String, Long> = emptyMap(),
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private var state = store.read(FILE)?.let { runCatching { json.decodeFromString(Saved.serializer(), it) }.getOrNull() } ?: Saved()

    fun items(): List<Todo> = state.items
    fun open(): List<Todo> = state.items.filter { !it.done }

    private fun save() = store.write(FILE, json.encodeToString(Saved.serializer(), state))
    private fun key(s: String) = Turkish.normalize(s).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex(" +"), " ").trim()

    fun add(text: String): Todo? {
        val t = text.trim().trimEnd('.').replaceFirstChar { it.uppercase() }
        if (t.isEmpty()) return null
        state.items.firstOrNull { !it.done && key(it.text) == key(t) }?.let { return it }
        val now = clock()
        val item = Todo(state.nextId, t, addedAt = now, changedAt = now)
        state = state.copy(nextId = state.nextId + 1, items = state.items + item)
        save()
        return item
    }

    /** The open item that best matches [text] ("sütü aldım" → "Süt al"). */
    fun find(text: String): Todo? {
        val words = key(text).split(' ').filter { it.length >= 3 }.map { it.take(4) }
        if (words.isEmpty()) return null
        return open().maxByOrNull { t -> key(t.text).split(' ').count { w -> words.any { w.startsWith(it) } } }
            ?.takeIf { t -> key(t.text).split(' ').any { w -> words.any { w.startsWith(it) } } }
    }

    fun setDone(id: Long, done: Boolean = true) {
        val now = clock()
        state = state.copy(items = state.items.map { if (it.id == id) it.copy(done = done, changedAt = now) else it })
        save()
    }

    fun remove(id: Long) {
        val gone = state.items.filter { it.id == id }
        state = state.copy(items = state.items.filter { it.id != id }, gone = withGone(gone))
        save()
    }

    /** Gives back what was just deleted ("Geri al"), at its old place; the other device hears of it as a new change. */
    fun restore(items: List<Todo>) {
        val have = state.items.map { it.id }.toSet()
        val back = items.filter { it.id !in have }.map { it.copy(changedAt = clock()) }
        if (back.isEmpty()) return
        state = state.copy(items = (state.items + back).sortedBy { it.id }, gone = state.gone - back.map { key(it.text) }.toSet())
        save()
    }

    fun clearDone(): Int {
        val done = state.items.filter { it.done }
        state = state.copy(items = state.items.filter { !it.done }, gone = withGone(done))
        save()
        return done.size
    }

    private fun withGone(items: List<Todo>): Map<String, Long> {
        val now = clock()
        return (state.gone + items.map { key(it.text) to now }).entries.sortedByDescending { it.value }.take(MAX_GONE).associate { it.key to it.value }
    }

    // ---- Syncing with the other device (D58) ---------------------------------------------------

    /** Items added or ticked after [t] (this device's clock). */
    fun changedSince(t: Long): List<Todo> = state.items.filter { maxOf(it.changedAt, it.addedAt) > t }

    /** Normalized texts of items deleted after [t], with when. */
    fun goneSince(t: Long): Map<String, Long> = state.gone.filter { it.value > t }

    fun syncKey(text: String) = key(text)

    /**
     * Takes the other device's changes: new items are added, a later tick wins, deleted items go
     * (unless changed here afterwards). Returns how many items changed here.
     */
    fun merge(items: List<SyncTodo>, gone: List<String>): Int {
        var list = state.items
        var nextId = state.nextId
        var changed = 0
        for (g in gone) {
            val before = list.size
            list = list.filter { key(it.text) != g }
            changed += before - list.size
        }
        for (t in items) {
            val k = key(t.text)
            if (k.isEmpty()) continue
            val local = list.firstOrNull { key(it.text) == k }
            if (local == null) {
                if ((state.gone[k] ?: Long.MIN_VALUE) >= t.changedAt) continue
                list = list + Todo(nextId++, t.text, t.done, addedAt = t.changedAt, changedAt = t.changedAt)
                changed++
            } else if (t.changedAt > maxOf(local.changedAt, local.addedAt) && t.done != local.done) {
                list = list.map { if (it.id == local.id) it.copy(done = t.done, changedAt = t.changedAt) else it }
                changed++
            }
        }
        if (changed > 0) {
            state = state.copy(nextId = nextId, items = list)
            save()
        }
        return changed
    }

    private companion object {
        const val FILE = "todos.json"
        const val MAX_GONE = 300
    }
}

sealed interface TodoAction {
    data class Add(val text: String) : TodoAction
    data class Done(val text: String) : TodoAction
    data object List : TodoAction
    data object ClearDone : TodoAction
}

/** Turkish to-do commands, on normalized text. */
object TodoCommands {
    private const val J = "^(?:hey )?(?:${AssistantName.WAKE})?[ ,]*"
    private val ADD1 = Regex("${J}(?:yapilacaklar(?:im)?a|listeme|yapilacaklar listesine) (.+?) (?:ekle|yaz)$")
    private val ADD2 = Regex("${J}(?:yapilacaklar(?:im)?a ekle|listeme ekle|not al|hatirlatma ekle)[: ]+(.+)$")
    private val LIST = Regex("${J}(?:yapilacaklar(?:im)?|yapilacaklar listem|listem(?:de)?|notlarim)(?: neler| ne| nedir| ne var| var mi)?$")
    private val DONE = Regex("${J}(.+?) (?:yapildi|tamamlandi|tamam|bitti|hallettim|tamamladim)$")
    private val CLEAR = Regex("${J}(?:yapilanlari|tamamlananlari|listeyi) (?:temizle|sil)$")

    /** [raw] keeps the user's own words for the stored text. */
    fun parse(raw: String, list: TodoList): TodoAction? {
        val n = Turkish.normalize(raw).replace(Regex("[?.!]+$"), "").trim()
        if (LIST.matches(n)) return TodoAction.List
        if (CLEAR.matches(n)) return TodoAction.ClearDone
        ADD2.matchEntire(n)?.let { return TodoAction.Add(original(raw, it.groupValues[1])) }
        ADD1.matchEntire(n)?.let { return TodoAction.Add(original(raw, it.groupValues[1])) }
        DONE.matchEntire(n)?.let { m -> if (list.find(m.groupValues[1]) != null) return TodoAction.Done(m.groupValues[1]) }
        return null
    }

    /** The same words as [normalizedPart], cut from the original text (keeps ç, ğ, ı, ö, ş, ü and capitals). */
    private fun original(raw: String, normalizedPart: String): String {
        val norm = Turkish.normalize(raw)
        val i = norm.indexOf(normalizedPart)
        return if (i >= 0 && norm.length == raw.length) raw.substring(i, i + normalizedPart.length) else normalizedPart
    }

    fun apply(list: TodoList, a: TodoAction): String = when (a) {
        is TodoAction.Add -> list.add(a.text)?.let { "Listeye ekledim: ${it.text}." } ?: "Neyi ekleyeyim?"
        is TodoAction.Done -> list.find(a.text)?.let { list.setDone(it.id); "Harika, \"${it.text}\" tamamlandı." } ?: "Listede bulamadım."
        TodoAction.List -> list.open().let { o ->
            if (o.isEmpty()) "Yapılacaklar listeniz boş." else "${o.size} iş var: " + o.take(6).joinToString(", ") { it.text } + if (o.size > 6) " ve diğerleri." else "."
        }
        TodoAction.ClearDone -> "${list.clearDone()} tamamlanmış iş silindi."
    }
}
