package io.github.ahmetdurmus1218.jarvis.core.pc

import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** A command the user made: said by its name, done step by step. The steps are plain sentences, so they can be read. */
@Serializable
data class PcOwnCommand(val name: String, val steps: List<String>)

/** One thing Rick did on the screen. What was typed is never in it, only how many letters. */
@Serializable
data class PcLogEntry(val at: Long, val app: String, val what: String)

/** The user's own commands and the log of what Rick did, sealed with the rest of the app's files. */
class PcMemory(private val store: TextStore) {
    private val json = Json { ignoreUnknownKeys = true }
    private val ownList = ListSerializer(PcOwnCommand.serializer())
    private val logList = ListSerializer(PcLogEntry.serializer())
    private var own: List<PcOwnCommand> = runCatching { store.read(OWN)?.let { json.decodeFromString(ownList, it) } }.getOrNull().orEmpty()
    private var log: List<PcLogEntry> = runCatching { store.read(LOG)?.let { json.decodeFromString(logList, it) } }.getOrNull().orEmpty()

    fun commands(): List<PcOwnCommand> = own
    fun find(said: String): PcOwnCommand? {
        val n = PcNames.fold(said).removeSuffix(" komutunu calistir").removeSuffix(" komutunu yap").removeSuffix(" komutu")
        return own.firstOrNull { PcNames.fold(it.name) == n }
    }

    fun save(c: PcOwnCommand) {
        own = (own.filter { PcNames.fold(it.name) != PcNames.fold(c.name) } + c).takeLast(MAX_OWN)
        store.write(OWN, json.encodeToString(ownList, own))
    }

    fun delete(name: String): Boolean {
        val c = PcNames.forms(name).firstNotNullOfOrNull { f -> own.firstOrNull { PcNames.fold(it.name) == f } } ?: return false
        own = own - c
        store.write(OWN, json.encodeToString(ownList, own))
        return true
    }

    fun entries(): List<PcLogEntry> = log
    fun note(e: PcLogEntry) {
        log = (log + e.copy(what = e.what.take(120))).takeLast(MAX_LOG)
        store.write(LOG, json.encodeToString(logList, log))
    }

    companion object {
        const val OWN = "pc-commands.json"
        const val LOG = "pc-log.json"
        const val MAX_OWN = 60
        const val MAX_LOG = 200
    }
}
