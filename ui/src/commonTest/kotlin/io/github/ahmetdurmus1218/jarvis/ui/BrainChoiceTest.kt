package io.github.ahmetdurmus1218.jarvis.ui

import io.github.ahmetdurmus1218.jarvis.core.llm.SpeedSample
import io.github.ahmetdurmus1218.jarvis.core.llm.ThinkLevel
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.models.Platform
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** D136: the brain picker, "Otomatik", the step up for hard questions and the way back down. */
class BrainChoiceTest {
    private class Files : AppFiles {
        val m = mutableMapOf<String, String>()
        override fun read(name: String) = m[name]
        override fun write(name: String, text: String) { m[name] = text }
        override fun append(name: String, line: String) { m[name] = m[name].orEmpty() + line + "\n" }
    }

    private var now = 1_000_000L

    private fun choice(platform: Platform, installed: Set<String>, ram: Double, files: Files = Files()): Pair<BrainChoice, SettingsStore> {
        val settings = SettingsStore(files)
        return BrainChoice(ModelRegistry.bundled, platform, { it.id in installed }, { ram }, settings, files) { now } to settings
    }

    private val pcBrains = setOf("llm-qwen35-4b-q4km", "llm-qwen35-9b-q4km", "llm-gemma4-12b-qat")
    private val phoneBrains = setOf("llm-gemma4-e2b-litertlm", "llm-gemma4-e4b-litertlm", "llm-gemma4-12b-litertlm")

    @Test
    fun automaticUsesTheUsualBrainAndTheLevelMovesIt() {
        val (b, _) = choice(Platform.DESKTOP, pcBrains, 15.9)
        assertTrue(b.auto)
        assertEquals("llm-qwen35-9b-q4km", b.activeId(), "nothing measured: the brain Rick always used")
        b.setLevel(ThinkLevel.HIGH)
        assertEquals("llm-gemma4-12b-qat", b.activeId(), "Yüksek on Otomatik: the strongest")
        b.setLevel(ThinkLevel.LOW)
        assertEquals("llm-qwen35-4b-q4km", b.activeId(), "Düşük on Otomatik: the fastest")
    }

    @Test
    fun aPickedBrainStaysWhateverTheLevel() {
        val (b, settings) = choice(Platform.DESKTOP, pcBrains, 15.9)
        b.pick("llm-gemma4-12b-qat")
        assertFalse(b.auto)
        for (l in ThinkLevel.entries) {
            b.setLevel(l)
            assertEquals("llm-gemma4-12b-qat", b.activeId(), "the 12B thinks at every level: $l")
        }
        assertNull(b.raiseForHardQuestion(), "no stepping up over the user's own pick")
        b.pick(null)
        assertNull(settings.state.value.llmId)
    }

    @Test
    fun aPickedBrainThatCouldNotBeOpenedIsNeverReplacedInSilence() {
        val (b, _) = choice(Platform.ANDROID, phoneBrains, 15.5)
        var again = 0
        b.onPicked = { again++ }
        b.pick("llm-gemma4-12b-litertlm")
        assertEquals(1, again)
        assertNull(b.answered("llm-gemma4-12b-litertlm"))
        assertNull(b.standIn.value)
        val told = b.answered("llm-gemma4-e2b-litertlm")!!
        assertTrue("12B" in told && "E2B" in told && "açılamadı" in told, told)
        assertEquals("llm-gemma4-e2b-litertlm", b.standIn.value?.id)
        assertNull(b.answered("llm-gemma4-e2b-litertlm"), "said once")
        assertNull(b.answered(null))
        b.pick("llm-gemma4-12b-litertlm")
        assertEquals(2, again, "the same brain picked again is tried again")
        assertNull(b.standIn.value)
        b.pick(null)
        assertNull(b.answered("llm-gemma4-e2b-litertlm"), "Otomatik: Rick's own choice")
    }

    @Test
    fun aHardQuestionStepsUpAndThreeQuietMinutesStepDown() {
        val (b, _) = choice(Platform.DESKTOP, pcBrains, 15.9)
        assertEquals("llm-gemma4-12b-qat", b.raiseForHardQuestion()?.id)
        assertEquals("llm-gemma4-12b-qat", b.activeId())
        now += BrainChoice.RAISED_IDLE_MS - 1_000
        b.touch()
        now += BrainChoice.RAISED_IDLE_MS - 1_000
        assertFalse(b.raisedExpired(), "each question keeps it a while longer")
        assertEquals("llm-gemma4-12b-qat", b.activeId())
        now += 2_000
        assertTrue(b.raisedExpired())
        assertEquals("llm-qwen35-9b-q4km", b.activeId(), "back to the normal brain")
        assertNull(b.raisedId.value)
    }

    @Test
    fun aBrainMeasuredTooSlowToTalkIsNotSteppedUpTo() {
        val (b, _) = choice(Platform.DESKTOP, pcBrains, 15.9)
        repeat(3) { b.record(SpeedSample("llm-gemma4-12b-qat", null, 4000, 2.5, null)) }
        assertNull(b.raiseForHardQuestion())
        assertEquals("llm-qwen35-9b-q4km", b.activeId())
    }

    @Test
    fun measuredSpeedsAreKeptAndShownInWords() {
        val files = Files()
        val (b, _) = choice(Platform.DESKTOP, pcBrains, 15.9, files)
        val nine = b.allBrains().first { it.id == "llm-qwen35-9b-q4km" }
        assertTrue(b.describe(nine).startsWith("hızı ölçülmedi"))
        b.record(SpeedSample("llm-qwen35-9b-q4km", null, 600, 25.0, null))
        assertFalse(b.describe(nine).startsWith("hızı ölçülmedi"))
        val (again, _) = choice(Platform.DESKTOP, pcBrains, 15.9, files)
        assertEquals(1, again.speeds.value["llm-qwen35-9b-q4km"]?.samples, "kept between starts")
        val big = b.allBrains().first { it.id !in pcBrains }
        assertEquals("kurulu değil · indir", b.describe(big))
    }

    @Test
    fun automaticPhoneKeepsBigModelForHardQuestionsOnly() {
        val (b, _) = choice(Platform.ANDROID, phoneBrains, 15.6)
        val big = "llm-gemma4-12b-litertlm"
        repeat(4) { b.record(SpeedSample(big, null, 100, 30.0, null)) }
        assertEquals("llm-gemma4-e4b-litertlm", b.activeId())
        repeat(2) { assertEquals(big, b.raiseForHardQuestion()?.id) }
        b.drop()
        assertEquals("llm-gemma4-e4b-litertlm", b.activeId())
        b.pick(big)
        assertNull(b.raiseForHardQuestion())
        assertEquals(big, b.activeId())
        assertFalse(b.usesPcBrain(true))
    }

    @Test
    fun thePhoneLadderAndThePcBrainAtHome() {
        val (small, _) = choice(Platform.ANDROID, phoneBrains, 11.7)
        assertEquals(listOf("llm-gemma4-e2b-litertlm", "llm-gemma4-e4b-litertlm"), small.rungs().map { it.id }, "12B needs 16 GB")
        assertEquals("llm-gemma4-e4b-litertlm", small.activeId())
        val (b, settings) = choice(Platform.ANDROID, phoneBrains, 15.6)
        assertEquals(3, b.rungs().size)
        assertEquals("llm-gemma4-12b-litertlm", b.raiseForHardQuestion()?.id)
        // "Evde PC'nin beynini kullan" is on by default, and only counts while the link is up.
        assertTrue(b.usesPcBrain(linkUp = true))
        assertFalse(b.usesPcBrain(linkUp = false))
        settings.update { it.copy(usePcBrain = false) }
        assertFalse(b.usesPcBrain(linkUp = true))
        b.pick(BrainChoice.PC_BRAIN)
        assertTrue(b.usesPcBrain(linkUp = true))
        assertTrue(b.auto, "the phone's own brain is still Rick's choice when the PC is away")
        // The PC never sends its questions anywhere.
        val (pc, _) = choice(Platform.DESKTOP, pcBrains, 15.9)
        assertFalse(pc.usesPcBrain(linkUp = true))
    }

    @Test
    fun theNightsStrongestBrainComesFirstThenThePickedOneReturns() {
        val (b, _) = choice(Platform.DESKTOP, pcBrains, 15.9)
        b.pick("llm-qwen35-4b-q4km")
        b.forced = "llm-gemma4-12b-qat"
        assertEquals("llm-gemma4-12b-qat", b.engineChoice())
        b.forced = null
        assertEquals("llm-qwen35-4b-q4km", b.engineChoice())
    }

    /**
     * The user's report (v1.26.0): "I pick 12B, it shows E4B". A 16 GB phone reports about 14.7 GiB, and a brain picked
     * by name must show and run as picked even where Rick would not choose it by itself.
     */
    @Test
    fun aPickedBrainShowsAsPickedWhateverTheMemory() {
        val (sixteen, _) = choice(Platform.ANDROID, phoneBrains, 14.7)
        assertEquals(3, sixteen.rungs().size, "a 16 GB phone reads under 16: the 12B is still on its ladder")
        val (twelve, settings) = choice(Platform.ANDROID, phoneBrains, 11.2)
        val big = twelve.allBrains().first { it.id == "llm-gemma4-12b-litertlm" }
        assertTrue(twelve.isInstalled(big))
        assertEquals("belleğe ağır gelebilir · yine de seçilebilir", twelve.describe(big))
        twelve.pick(big.id)
        assertEquals(big.id, settings.state.value.llmId)
        assertEquals(big.id, twelve.activeId(), "the chip shows the brain the user picked")
        assertEquals(big.id, twelve.engineChoice(), "and that brain answers")
        val e2b = twelve.allBrains().first { it.id == "llm-gemma4-e2b-litertlm" }
        assertFalse(choice(Platform.ANDROID, setOf("llm-gemma4-e4b-litertlm"), 11.2).first.isInstalled(e2b))
    }

    /** Qwen4 35B on the phone's AI chip (D169): there for the user to pick, never Rick's own choice. */
    @Test
    fun theChipsBrainAnswersOnlyWhenPicked() {
        val chip = "llm-qwen4-35b-chip"
        val files = Files()
        val settings = SettingsStore(files)
        fun on(fits: Boolean, installed: Set<String>) = BrainChoice(ModelRegistry.bundled, Platform.ANDROID, { it.id in installed }, { 15.5 }, settings, files, { fits }) { now }
        // Another phone: it is not shown at all, and a choice from an old phone's backup does nothing.
        val other = on(false, phoneBrains + chip)
        assertTrue(other.allBrains().none { it.id == chip })
        other.pick(chip)
        assertEquals("llm-gemma4-e4b-litertlm", other.activeId())
        other.pick(null)
        // The right phone: the fourth line, last.
        val b = on(true, phoneBrains + chip)
        val item = b.allBrains().last()
        assertEquals(chip, item.id)
        assertEquals("Qwen4 35B (çip)", io.github.ahmetdurmus1218.jarvis.core.llm.BrainLadder.shortName(item))
        assertTrue(b.isInstalled(item))
        assertTrue("yalnız siz seçince" in b.describe(item), b.describe(item))
        assertTrue("kurulu değil" in on(true, phoneBrains).describe(item))
        // Neither "Otomatik" at any level nor a hard question gets to it.
        for (l in ThinkLevel.entries) {
            b.setLevel(l)
            assertTrue(b.activeId() != chip, "$l")
            assertTrue(b.raiseForHardQuestion()?.id != chip)
            assertTrue(b.raiseOneRung()?.id != chip)
            b.drop()
        }
        assertTrue(b.rungs().none { it.id == chip })
        b.setLevel(ThinkLevel.MEDIUM)
        b.pick(chip)
        assertEquals(chip, b.activeId())
        assertEquals(chip, b.engineChoice())
        assertNull(b.answered(chip))
        assertTrue("Gemma 4 E4B" in b.answered("llm-gemma4-e4b-litertlm").orEmpty())
        // Deleted: Rick's own choice answers again.
        assertEquals("llm-gemma4-e4b-litertlm", on(true, phoneBrains).activeId())
    }

    /** Gemma 4 26B from the phone's storage (D176): the same rules. */
    @Test
    fun automaticExpertRequiresOptInAndRetainsItsFallback() {
        val id = "llm-gemma4-26b-phone"
        val files = Files()
        val settings = SettingsStore(files)
        val b = BrainChoice(ModelRegistry.bundled, Platform.ANDROID, { it.id in phoneBrains + id },
            { 15.5 }, settings, files, { it.id == id }) { now }
        assertNull(b.raiseExpert())
        assertNull(b.raiseForHardQuestion())
        settings.update { it.copy(dailyPair = false) }
        assertEquals("llm-gemma4-12b-litertlm", b.raiseForHardQuestion()?.id)
        b.drop()
        settings.update { it.copy(dailyPair = true) }
        settings.update { it.copy(autoExpert = true) }
        assertEquals(id, b.raiseExpert()?.id)
        assertEquals(id, b.activeId())
        assertEquals("llm-gemma4-e4b-litertlm", b.autoId())
        assertEquals(id, b.engineChoice())
        now += 180001L
        assertNull(b.engineChoice())
        b.setLevel(ThinkLevel.LOW)
        assertNull(b.raiseExpert())
    }

    @Test
    fun the26BAnswersOnlyWhenPicked() {
        val slow = "llm-gemma4-26b-phone"
        val files = Files()
        fun on(fits: Boolean) = BrainChoice(ModelRegistry.bundled, Platform.ANDROID, { it.id in phoneBrains + slow }, { 15.5 }, SettingsStore(files), files, { fits && it.id == slow }) { now }
        assertTrue(on(false).allBrains().none { it.id == slow })
        val b = on(true)
        val item = b.allBrains().last()
        assertEquals(slow, item.id)
        assertEquals("Gemma 4 26B-A4B", io.github.ahmetdurmus1218.jarvis.core.llm.BrainLadder.shortName(item))
        assertEquals("en doğru cevap · yavaş · yalnız siz seçince", b.describe(item))
        for (l in ThinkLevel.entries) {
            b.setLevel(l)
            assertTrue(b.activeId() != slow && b.raiseForHardQuestion()?.id != slow && b.raiseOneRung()?.id != slow, "$l")
            b.drop()
        }
        b.pick(slow)
        assertEquals(slow, b.activeId())
        // The PC's 26B is the same file: a file chosen on the phone becomes the phone's.
        val registry = ModelRegistry.bundled
        assertEquals(registry.byId("llm-gemma4-26b-a4b-qat")!!.sha256, item.sha256)
        assertEquals(item, registry.forPlatform(Platform.ANDROID).single { it.sha256 == item.sha256 })
    }
}
