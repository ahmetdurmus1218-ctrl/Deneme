package io.github.ahmetdurmus1218.jarvis.core.workshop

import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/** One line of the workshop's list. */
@Serializable
data class WorkshopSummary(
    val id: String,
    val title: String,
    val language: CodeLanguage,
    val stage: Stage,
    val summary: String = "",
    val updatedAt: Long = 0,
)

/**
 * The workshop's projects, each in its own file next to an index, through the app's sealed store
 * (encrypted like the rest of Rick's data). A project is saved after every step of its job.
 */
class WorkshopStore(private val store: TextStore) {
    private val json = WorkshopProject.json

    fun list(): List<WorkshopSummary> = store.read(INDEX)?.let {
        runCatching { json.decodeFromString(ListSerializer(WorkshopSummary.serializer()), it) }.getOrNull()
    }.orEmpty()

    fun load(id: String): WorkshopProject? = if (!safeId(id)) null else store.read(file(id))?.takeIf { it.isNotBlank() }?.let(WorkshopProject::decode)

    fun save(p: WorkshopProject) {
        require(safeId(p.id)) { "bad project id" }
        store.write(file(p.id), p.encode())
        val line = WorkshopSummary(p.id, p.title, p.language, p.stage, p.report?.summary().orEmpty(), p.updatedAt)
        val all = (listOf(line) + list().filter { it.id != p.id }).sortedByDescending { it.updatedAt }
        val kept = all.take(MAX_PROJECTS)
        (all - kept.toSet()).forEach { store.write(file(it.id), "") }
        writeIndex(kept)
    }

    fun delete(id: String) {
        if (!safeId(id)) return
        store.write(file(id), "")
        writeIndex(list().filter { it.id != id })
    }

    private fun writeIndex(items: List<WorkshopSummary>) =
        store.write(INDEX, json.encodeToString(ListSerializer(WorkshopSummary.serializer()), items))

    companion object {
        const val INDEX = "workshop-index.json"
        const val MAX_PROJECTS = 100
        fun file(id: String) = "workshop-$id.json"
        fun safeId(id: String) = id.isNotEmpty() && id.length <= 40 && id.all { it.isLetterOrDigit() || it == '-' }
    }
}
