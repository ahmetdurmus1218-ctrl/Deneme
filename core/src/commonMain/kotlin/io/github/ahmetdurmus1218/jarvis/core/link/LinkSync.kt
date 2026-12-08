package io.github.ahmetdurmus1218.jarvis.core.link

import io.github.ahmetdurmus1218.jarvis.core.memory.Fact
import io.github.ahmetdurmus1218.jarvis.core.memory.MemoryStore
import io.github.ahmetdurmus1218.jarvis.core.todo.TodoList

/**
 * Rick's memory with a note of what the user deletes (D58): a sync must not bring a deleted fact back
 * from the other device. Everything else is passed through unchanged.
 */
class SyncedMemoryStore(
    private val inner: MemoryStore,
    private val link: LinkStateStore,
    private val clock: () -> Long,
) : MemoryStore by inner {
    override suspend fun remove(id: Long) {
        inner.list().firstOrNull { it.id == id }?.let { gone(listOf(it)) }
        inner.remove(id)
    }

    override suspend fun removeMatching(query: String): Int {
        val q = MemoryStore.dedupeKey(query)
        gone(inner.list().filter { MemoryStore.dedupeKey(it.text).contains(q) })
        return inner.removeMatching(query)
    }

    override suspend fun clear() {
        gone(inner.list())
        inner.clear()
    }

    private fun gone(facts: List<Fact>) {
        val now = clock()
        facts.forEach { link.factGone(MemoryStore.dedupeKey(it.text), now) }
    }
}

/** What a sync brought in, for the screen. */
data class SyncResult(val facts: Int, val todos: Int)

/**
 * Syncs memory facts and the to-do list (D58). Only what changed since the other side last confirmed
 * is sent, and nothing it just sent us is sent back: after the first sync a message is a few hundred
 * bytes at most.
 */
class LinkSync(
    private val memory: MemoryStore,
    private val todos: TodoList?,
    private val link: LinkStateStore,
    private val clock: () -> Long,
) {
    /** Keys that just came from the other side (not echoed back in our next message). */
    private val echo = mutableSetOf<String>()

    suspend fun outgoing(): LinkMessage.Sync {
        val s = link.state
        val since = s.sentUpTo
        val memoryOn = memory.enabled()
        val facts = if (memoryOn) {
            memory.list().filter { it.createdAtMillis > since }.map { it.text }.filter { MemoryStore.dedupeKey(it) !in echo }
        } else {
            emptyList()
        }
        val gone = if (memoryOn) s.factsGone.filter { it.value > since && it.key !in echo }.keys.toList() else emptyList()
        val list = todos
        val todoItems = list?.changedSince(since)?.filter { "todo:" + list.syncKey(it.text) !in echo }
            ?.map { SyncTodo(it.text, it.done, maxOf(it.changedAt, it.addedAt)) }.orEmpty()
        val todoGone = list?.goneSince(since)?.filter { "todo:$it" !in echo }.orEmpty()
        echo.clear()
        return LinkMessage.Sync(now = clock(), ack = s.peerNow, facts = facts, factsGone = gone, todos = todoItems, todosGone = todoGone)
    }

    /** Takes the other side's changes; also notes how far it has ours. */
    suspend fun apply(m: LinkMessage.Sync): SyncResult {
        link.update { st -> st.copy(sentUpTo = if (m.ack > st.sentUpTo) m.ack else st.sentUpTo, peerNow = m.now) }
        var facts = 0
        if (memory.enabled()) {
            for (g in m.factsGone) {
                echo += g
                memory.list().filter { MemoryStore.dedupeKey(it.text) == g }.forEach { memory.remove(it.id); facts++ }
            }
            val deletedHere = link.state.factsGone
            for (t in m.facts) {
                val k = MemoryStore.dedupeKey(t)
                echo += k
                if (k in deletedHere) continue
                if (memory.add(t)) facts++
            }
        }
        var todoCount = 0
        todos?.let { list ->
            m.todos.forEach { echo += "todo:" + list.syncKey(it.text) }
            m.todosGone.forEach { echo += "todo:$it" }
            todoCount = list.merge(m.todos, m.todosGone)
        }
        return SyncResult(facts, todoCount)
    }
}
