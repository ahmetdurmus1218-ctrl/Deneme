package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.llm.BrainCommand
import io.github.ahmetdurmus1218.jarvis.core.llm.BrainCommands
import io.github.ahmetdurmus1218.jarvis.core.llm.BrainLadder
import io.github.ahmetdurmus1218.jarvis.core.llm.BrainSpeed
import io.github.ahmetdurmus1218.jarvis.core.llm.ThinkLevel
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.models.Platform
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BrainsTest {
    private val pc = ModelRegistry.bundled.forPlatform(Platform.DESKTOP).filter { it.kind == "llm" }
    private val phone = ModelRegistry.bundled.forPlatform(Platform.ANDROID).filter { it.kind == "llm" }
    private fun ids(vararg id: String) = id.toSet()

    @Test
    fun theLadderHoldsOnlyInstalledBrainsThatFitWeakestFirst() {
        val installed = ids("llm-qwen35-9b-q4km", "llm-gemma4-26b-a4b-qat", "llm-qwen35-4b-q4km")
        val rungs = BrainLadder.rungs(pc, { it.id in installed }, ramGb = 15.9)
        assertEquals(listOf("llm-qwen35-4b-q4km", "llm-qwen35-9b-q4km", "llm-gemma4-26b-a4b-qat"), rungs.map { it.id })
        // 26B needs 16 GB: an 8 GB PC never gets it on its ladder.
        assertEquals(listOf("llm-qwen35-4b-q4km", "llm-qwen35-9b-q4km"), BrainLadder.rungs(pc, { it.id in installed }, 8.0).map { it.id })
        // Phone: 12B needs 16 GB.
        val all = phone.map { it.id }.toSet()
        assertEquals(listOf("llm-gemma4-e2b-litertlm", "llm-gemma4-e4b-litertlm"), BrainLadder.rungs(phone, { it.id in all }, 11.7).map { it.id })
        assertEquals(3, BrainLadder.rungs(phone, { it.id in all }, 15.6).size)
    }

    @Test
    fun upDownAndTopMoveOneRungAndStopAtTheEnds() {
        val rungs = BrainLadder.rungs(pc, { true }, 31.0)
        val nine = rungs.first { it.id == "llm-qwen35-9b-q4km" }
        assertEquals("llm-gemma4-12b-qat", BrainLadder.up(rungs, nine)?.id)
        assertEquals("llm-gemma4-e4b-gguf", BrainLadder.down(rungs, nine)?.id)
        assertNull(BrainLadder.up(rungs, rungs.last()))
        assertNull(BrainLadder.down(rungs, rungs.first()))
        assertEquals("llm-qwen4-35b-a3b", BrainLadder.top(rungs)?.id)
    }

    @Test
    fun rickPicksTheStrongestBrainThatStillAnswersAtOnce() {
        val rungs = BrainLadder.rungs(pc, { true }, 31.0)
        val usual = rungs.first { it.id == "llm-qwen35-9b-q4km" }
        // Nothing measured: the usual brain.
        assertEquals(usual.id, BrainLadder.normal(rungs, emptyMap(), usual)?.id)
        val speeds = mapOf(
            "llm-qwen35-9b-q4km" to BrainSpeed(900, 38.0, samples = 3),
            "llm-gemma4-26b-a4b-qat" to BrainSpeed(1_200, 22.0, samples = 2),
            // Strongest, but its first word takes too long for a conversation.
            "llm-qwen4-35b-a3b" to BrainSpeed(4_000, 15.0, samples = 2),
        )
        assertEquals("llm-gemma4-26b-a4b-qat", BrainLadder.normal(rungs, speeds, usual)?.id)
        assertEquals("llm-qwen4-35b-a3b", BrainLadder.forLevel(ThinkLevel.HIGH, rungs, speeds, usual)?.id)
        assertEquals("llm-qwen35-9b-q4km", BrainLadder.forLevel(ThinkLevel.LOW, rungs, speeds, usual)?.id)
        // A slow measured brain never beats the usual one.
        val slow = mapOf("llm-gemma4-26b-a4b-qat" to BrainSpeed(3_000, 4.0, samples = 2))
        assertEquals(usual.id, BrainLadder.normal(rungs, slow, usual)?.id)
    }

    @Test
    fun speedsAreAveragedNotReplacedByOneAnswer() {
        val s = BrainSpeed().with(1_000, 30.0, 1).with(4_000, 6.0, 2)
        assertEquals(2, s.samples)
        assertEquals(2_000, s.firstTokenMs)
        assertEquals(22.0, s.tokensPerSec, 0.01)
    }

    @Test
    fun voiceCommandsAreUnderstood() {
        assertEquals(BrainCommand.Up, BrainCommands.parse("Üst beyne geç"))
        assertEquals(BrainCommand.Up, BrainCommands.parse("daha güçlü beyne geç"))
        assertEquals(BrainCommand.Top, BrainCommands.parse("En güçlü beyne geç."))
        assertEquals(BrainCommand.Down, BrainCommands.parse("alt beyne geç"))
        assertEquals(BrainCommand.Auto, BrainCommands.parse("Normal beyne dön"))
        assertEquals(BrainCommand.Retry, BrainCommands.parse("Kendini zorla"))
        assertEquals(BrainCommand.Retry, BrainCommands.parse("hadi daha iyi cevap ver"))
        assertEquals(BrainCommand.Retry, BrainCommands.parse("Bu yeterli değil"))
        assertEquals(BrainCommand.Think(ThinkLevel.HIGH), BrainCommands.parse("Düşünmeyi yüksek yap"))
        assertEquals(BrainCommand.Think(ThinkLevel.LOW), BrainCommands.parse("düşük düşünme moduna geç"))
        assertEquals(BrainCommand.Pick(listOf("gemma")), BrainCommands.parse("Gemma'ya geç"))
        assertEquals(BrainCommand.Pick(listOf("qwen", "9b")), BrainCommands.parse("Qwen 9B'yi kullan"))
        assertEquals(BrainCommand.Pick(emptyList(), pc = true), BrainCommands.parse("PC'nin beynine geç"))
    }

    @Test
    fun ordinaryQuestionsAreNotBrainCommands() {
        listOf(
            "Gemma nedir?", "Gemma nasıl kullanılır", "Bana daha iyi bir tarif ver", "Kendini nasıl hissediyorsun",
            "Üst kattaki komşuya ne diyeyim", "beynin nasıl çalışıyor", "qwen ile gemma arasındaki fark ne, açıkla bana lütfen",
            "Bu yeterli değil mi sence de bu kadar para",
        ).forEach { assertNull(BrainCommands.parse(it), it) }
    }

    @Test
    fun aBrainIsFoundByTheWordsSaid() {
        assertEquals("llm-gemma4-26b-a4b-qat", BrainCommands.find(listOf("gemma", "26b"), pc)?.id)
        assertEquals("llm-qwen35-9b-q4km", BrainCommands.find(listOf("qwen", "9b"), pc)?.id)
        // "Gemma" alone: the strongest Gemma.
        assertEquals("llm-gemma4-26b-a4b-qat", BrainCommands.find(listOf("gemma"), pc)?.id)
        assertEquals("llm-gemma4-e2b-litertlm", BrainCommands.find(listOf("e2b"), phone)?.id)
        assertNull(BrainCommands.find(listOf("llama"), pc))
        assertTrue(BrainLadder.shortName(pc.first { it.id == "llm-qwen35-9b-q4km" }).startsWith("Qwen 3.5 9B"))
        assertEquals("Qwen 3.5 9B", BrainLadder.shortName(pc.first { it.id == "llm-qwen35-9b-q4km" }))
        assertEquals("Qwen 3.5 9B MTP", BrainLadder.shortName(pc.first { it.id == "llm-qwen35-9b-mtp" }))
        assertEquals("Gemma 4 12B", BrainLadder.shortName(pc.first { it.id == "llm-gemma4-12b-qat" }))
        assertEquals("Gemma 4 26B-A4B", BrainLadder.shortName(pc.first { it.id == "llm-gemma4-26b-a4b-qat" }))
    }

    @Test
    fun theSameBrainRunTwoWaysIsOneRung() {
        val rungs = BrainLadder.rungs(pc, { true }, 31.0)
        val mtp = rungs.first { it.id == "llm-qwen35-9b-mtp" }
        assertEquals("llm-gemma4-12b-qat", BrainLadder.up(rungs, mtp)?.id)
        assertEquals("llm-gemma4-e4b-gguf", BrainLadder.down(rungs, mtp)?.id)
        val pick = BrainCommands.parse("Qwen 9B MTP'ye geç") as BrainCommand.Pick
        assertEquals("llm-qwen35-9b-mtp", BrainCommands.find(pick.words, rungs)?.id)
    }
}
