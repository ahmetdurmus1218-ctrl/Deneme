package io.github.ahmetdurmus1218.jarvis.ui

import io.github.ahmetdurmus1218.jarvis.core.chat.SavedChat
import io.github.ahmetdurmus1218.jarvis.core.chat.SavedTurn
import kotlin.test.Test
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
}
