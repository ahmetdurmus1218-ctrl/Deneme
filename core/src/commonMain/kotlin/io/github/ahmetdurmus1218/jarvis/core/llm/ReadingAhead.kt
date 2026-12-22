package io.github.ahmetdurmus1218.jarvis.core.llm

import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate

/**
 * The chat being read ahead of the next question (D136) and that question (D143). A question that came while its own chat
 * was still being read was put into an empty place by the server, which read the whole chat a second time while both
 * readings slowed each other down (measured on a processor: 11 to 15 s for 1,630 words' pieces instead of 2 s for 190).
 */
class ReadingAhead {
    private class Reading(val start: List<ChatMessage>, val job: Job)

    private val now = MutableStateFlow<Reading?>(null)

    /** [job] (not started yet) reads [start]; an older reading is out of date and is given up. */
    fun begin(start: List<ChatMessage>, job: Job) {
        now.getAndUpdate { Reading(start, job) }?.job?.cancel()
        job.start()
    }

    /**
     * Called before [asked] is sent, as the server will see it. The reading is awaited when it is the start of the question,
     * and given up when another chat is being read. A request with other instructions (no chat question) leaves it alone.
     */
    suspend fun before(asked: List<ChatMessage>) {
        val r = now.value?.takeIf { it.job.isActive } ?: return
        when {
            asked.size > r.start.size && asked.subList(0, r.start.size) == r.start -> r.job.join()
            asked.firstOrNull() == r.start.firstOrNull() -> r.job.cancelAndJoin()
        }
    }
}
