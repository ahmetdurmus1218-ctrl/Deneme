package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore
import io.github.ahmetdurmus1218.jarvis.core.memory.InMemoryMemoryStore
import io.github.ahmetdurmus1218.jarvis.core.memory.PersistentMemoryStore
import io.github.ahmetdurmus1218.jarvis.core.tools.HafizaSilTool
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals

class MemoryRemovalTest {
    @Test
    fun emptyNormalizedKeysCannotEraseFacts() = runTest {
        val files = object : TextStore {
            var data: String? = null
            override fun read(name: String) = data
            override fun write(name: String, text: String) { data = text }
        }
        for (memory in listOf(InMemoryMemoryStore(), PersistentMemoryStore(files))) {
            memory.add("Adım Ayşe")
            memory.add("İstanbul'da yaşıyorum")
            for (q in listOf("", "   ", "...", "🎵", "+")) {
                assertEquals(0, memory.removeMatching(q))
                HafizaSilTool(memory).run(buildJsonObject { put("bilgi", q) })
                assertEquals(2, memory.list().size)
            }
            assertEquals(1, memory.removeMatching("ayse"))
        }
        assertEquals("İstanbul'da yaşıyorum", PersistentMemoryStore(files).list().single().text)
    }
}
