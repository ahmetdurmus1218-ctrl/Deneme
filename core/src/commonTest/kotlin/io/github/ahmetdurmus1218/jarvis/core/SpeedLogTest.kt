package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.assistant.Assistant
import io.github.ahmetdurmus1218.jarvis.core.assistant.DefaultTools
import io.github.ahmetdurmus1218.jarvis.core.assistant.SpeedLog
import io.github.ahmetdurmus1218.jarvis.core.assistant.SpeedSample
import io.github.ahmetdurmus1218.jarvis.core.llm.MockLlmEngine
import io.github.ahmetdurmus1218.jarvis.core.memory.InMemoryMemoryStore
import io.github.ahmetdurmus1218.jarvis.core.time.NowProvider
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SpeedLogTest {
    @Test
    fun aLineSaysTheWaitAndTheWhole() {
        val s = SpeedSample("Gemma 4 E4B · GPU", firstSceneMs = 3_240, firstTokenMs = 2_000, totalMs = 7_950, chars = 240, calls = 2)
        assertTrue(s.line().contains("model ilk parça 2000 ms"))
        assertTrue(s.line().contains("ilk doğrulanmış yanıt 3240 ms"))
        assertTrue(s.line().contains("ses başlangıcı ölçülmedi"))
        assertTrue(s.line().contains("toplam 7950 ms"))
    }

    @Test
    fun keepsTheNewestFirstAndOnlyAFew() {
        val log = SpeedLog(max = 3)
        repeat(5) { log.record(SpeedSample("m", null, it.toLong(), 10, 1, 1)) }
        assertEquals(listOf(4L, 3L, 2L), log.recent().map { it.firstTokenMs })
    }

    @Test
    fun theAssistantMeasuresAModelAnswer() = runTest {
        val memory = InMemoryMemoryStore()
        val a = Assistant(MockLlmEngine(tokenDelayMs = 0), DefaultTools.create(memory, NowProvider.System), memory, NowProvider.System)
        a.ask("Bana kısa bir şiir yazar mısın?").toList()
        val s = a.speed.recent().single()
        assertEquals("mock", s.engine)
        assertTrue(s.calls >= 1 && s.chars > 0 && s.totalMs >= s.firstTokenMs)
        assertTrue(s.firstFilteredMs != null && s.firstSceneMs != null)
        assertEquals(io.github.ahmetdurmus1218.jarvis.core.assistant.SpeedOutcome.COMPLETE, s.outcome)
    }
}
