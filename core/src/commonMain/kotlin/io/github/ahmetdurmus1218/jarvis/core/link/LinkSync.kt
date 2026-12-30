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

    override suspend fun restore(fact: Fact) {
        link.factBack(MemoryStore.dedupeKey(fact.text))
        inner.restore(fact)
    }

    override suspend fun removeMatching(query: String): Int {
        val q = MemoryStore.dedupeKey(query)
        if (q.isBlank()) return 0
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
data class SyncResult(val facts: Int, val todos: Int, val lessons: Int = 0, val read: Int = 0)

/**
 * Syncs memory facts and the to-do list (D58). Only what changed since the other side last confirmed
 * is sent, and nothing it just sent us is sent back: after the first sync a message is a few hundred
 * bytes at most.
 */
private const val LIKED_ANSWER = 300

class LinkSync(
    private val memory: MemoryStore,
    private val todos: TodoList?,
    private val link: LinkStateStore,
    /** Lessons and the research notebook (D59); null or returning null: not shared. */
    private val learning: () -> io.github.ahmetdurmus1218.jarvis.core.learning.Learning? = { null },
    private val clock: () -> Long,
) {
    /** Keys that just came from the other side (not echoed back in our next message). */
    private val echo = mutableSetOf<String>()

    /**
     * This side's changes, oldest first, up to about [maxChars] characters (sound is slow). When more
     * are waiting the message says so and carries the time of the last change it holds, so the other
     * side's confirmation makes the next sync start right after it.
     */
    suspend fun outgoing(maxChars: Int = Int.MAX_VALUE): LinkMessage.Sync {
        val s = link.state
        val since = s.sentUpTo
        val memoryOn = memory.enabled()
        val changes = mutableListOf<Change>()
        if (memoryOn) {
            memory.list().filter { it.createdAtMillis > since && MemoryStore.dedupeKey(it.text) !in echo }
                .forEach { changes += Change(it.createdAtMillis, it.text.length, fact = it.text) }
            s.factsGone.filter { it.value > since && it.key !in echo }
                .forEach { changes += Change(it.value, it.key.length, factGone = it.key) }
        }
        todos?.let { list ->
            list.changedSince(since).filter { "todo:" + list.syncKey(it.text) !in echo }.forEach {
                val at = maxOf(it.changedAt, it.addedAt)
                changes += Change(at, it.text.length + 8, todo = SyncTodo(it.text, it.done, at))
            }
            list.goneSince(since).filter { "todo:${it.key}" !in echo }
                .forEach { changes += Change(it.value, it.key.length, todoGone = it.key) }
        }
        learning()?.let { l ->
            l.lessonsSince(since).filter { "lesson:" + l.syncKey(it.question) !in echo }.forEach {
                val answer = if (it.liked) it.answer.take(LIKED_ANSWER) else ""
                changes += Change(it.at, it.question.length + answer.length + (it.correction?.length ?: 0), lesson = SyncLesson(it.question, answer, it.correction, it.at, it.by))
            }
            l.notesSince(since + 1).filter { "read:" + l.syncKey(it.title) !in echo }
                .forEach { changes += Change(it.at, it.title.length, read = it.title) }
        }
        echo.clear()
        changes.sortBy { it.at }
        var taken = 0
        var chars = 0
        while (taken < changes.size && (taken == 0 || chars + changes[taken].size <= maxChars)) {
            chars += changes[taken].size
            taken++
        }
        // Never cut between two changes made at the same moment (the next sync starts after that moment).
        while (taken in 1 until changes.size && changes[taken].at == changes[taken - 1].at) taken++
        val more = taken < changes.size
        val send = changes.take(taken)
        return LinkMessage.Sync(
            now = if (more) send.last().at else clock(),
            ack = s.peerNow,
            facts = send.mapNotNull { it.fact },
            factsGone = send.mapNotNull { it.factGone },
            todos = send.mapNotNull { it.todo },
            todosGone = send.mapNotNull { it.todoGone },
            more = more,
            lessons = send.mapNotNull { it.lesson },
            read = send.mapNotNull { it.read },
            level = learning()?.level(),
        )
    }

    private class Change(
        val at: Long,
        val size: Int,
        val fact: String? = null,
        val factGone: String? = null,
        val todo: SyncTodo? = null,
        val todoGone: String? = null,
        val lesson: SyncLesson? = null,
        val read: String? = null,
    )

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
        var lessons = 0
        var read = 0
        learning()?.let { l ->
            for (x in m.lessons) {
                echo += "lesson:" + l.syncKey(x.question)
                if (l.mergeLesson(x.question, x.answer, x.correction, x.at, x.by)) lessons++
            }
            m.read.forEach { echo += "read:" + l.syncKey(it) }
            val before = l.wanted().size
            l.want(m.read)
            read = l.wanted().size - before
        }
        return SyncResult(facts, todoCount, lessons, read)
    }
}
