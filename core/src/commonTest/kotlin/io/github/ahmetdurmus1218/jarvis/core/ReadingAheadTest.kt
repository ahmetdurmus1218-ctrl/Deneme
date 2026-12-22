package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.ReadingAhead
import io.github.ahmetdurmus1218.jarvis.core.llm.Role
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ReadingAheadTest {
    private val rules = ChatMessage(Role.SYSTEM, "talimat")
    private val chat = listOf(rules, ChatMessage(Role.USER, "Merhaba"), ChatMessage(Role.ASSISTANT, "Selam"))
    private fun ask(q: String) = ChatMessage(Role.USER, q)

    @Test
    fun aQuestionWaitsForItsOwnChat() = runTest {
        val ahead = ReadingAhead()
        val job = launch(start = CoroutineStart.LAZY) { delay(2_000) }
        ahead.begin(chat, job)
        ahead.before(chat + ask("Nasılsın?"))
        assertEquals(2_000, currentTime)
        assertFalse(job.isCancelled)
        ahead.before(chat + ask("Peki?"))
        assertEquals(2_000, currentTime, "a finished reading holds nothing up")
    }

    @Test
    fun anotherChatIsNotWaitedFor() = runTest {
        val ahead = ReadingAhead()
        val job = launch(start = CoroutineStart.LAZY) { awaitCancellation() }
        ahead.begin(chat, job)
        ahead.before(listOf(rules, ask("Başka sohbet")))
        assertEquals(0, currentTime)
        assertTrue(job.isCancelled)
    }

    @Test
    fun workThatIsNoQuestionLeavesTheReadingAlone() = runTest {
        val ahead = ReadingAhead()
        val job = launch(start = CoroutineStart.LAZY) { delay(500) }
        ahead.begin(chat, job)
        ahead.before(listOf(ChatMessage(Role.SYSTEM, "başka iş"), ask("metin")))
        assertEquals(0, currentTime)
        assertTrue(job.isActive)
    }

    @Test
    fun aNewerReadingReplacesTheOlder() = runTest {
        val ahead = ReadingAhead()
        val old = launch(start = CoroutineStart.LAZY) { awaitCancellation() }
        val new = launch(start = CoroutineStart.LAZY) { delay(100) }
        ahead.begin(chat, old)
        ahead.begin(chat + ask("a"), new)
        old.join()
        assertTrue(old.isCancelled)
        ahead.before(chat + ask("a") + ask("b"))
        assertFalse(new.isCancelled)
    }
}
