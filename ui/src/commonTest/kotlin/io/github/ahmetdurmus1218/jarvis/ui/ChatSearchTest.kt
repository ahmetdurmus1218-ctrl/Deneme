package io.github.ahmetdurmus1218.jarvis.ui

import io.github.ahmetdurmus1218.jarvis.core.chat.SavedChat
import io.github.ahmetdurmus1218.jarvis.core.chat.SavedTurn
import kotlin.test.Test
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ChatSearchTest {
    @Test
    fun reuseNormalizedWordsUntilAChatChanges() {
        val files = object : AppFiles {
            var reads = 0
            val data = mutableMapOf<String, String>()
            override fun read(name: String): String? { reads++; return data[name] }
            override fun write(name: String, text: String) { data[name] = text }
            override fun append(name: String, line: String) = error("unused")
        }
        val chats = ChatStore(files)
        val chat = SavedChat("1", "Şehir", 1, 2, listOf(SavedTurn("İstanbul")))
        chats.save(chat)
        assertEquals(1, chats.search("istan").size)
        val before = files.reads
        assertEquals(1, chats.search("İstanbul").size)
        assertEquals(before, files.reads)
        chats.save(chat.copy(turns = listOf(SavedTurn("Ankara"))))
        assertTrue(chats.search("istan").isEmpty())
        assertEquals(1, chats.search("ankara").size)
        chats.delete(chat.id)
        assertTrue(chats.search("ankara").isEmpty())
    }

    /** A chat saved in the background must not bring back a chat deleted at the same moment (release build failure, 16.12). */
    @Test
    fun aDeletedChatStaysDeletedWhileAnotherIsSaved() = kotlinx.coroutines.test.runTest {
        val files = object : AppFiles {
            val data = kotlinx.coroutines.flow.MutableStateFlow(mapOf<String, String>())
            override fun read(name: String): String? = data.value[name]
            override fun write(name: String, text: String) { data.update { it + (name to text) } }
            override fun append(name: String, line: String) = error("unused")
        }
        repeat(20) { round ->
            val chats = ChatStore(files)
            chats.save(SavedChat("a$round", "Kira", 1, 2, listOf(SavedTurn("Kira 12.000 TL"))))
            assertTrue(chats.memos().any { it.id == "a$round" })
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                val savers = List(8) { i ->
                    launch { repeat(25) { n -> chats.save(SavedChat("b$i", "Başka", 1, 3L + n, listOf(SavedTurn("Hava $n")))) } }
                }
                launch { chats.delete("a$round") }
                savers.forEach { it.join() }
            }
            assertTrue(chats.memos().none { it.id == "a$round" }, "round $round: the deleted chat came back")
        }
    }
}
