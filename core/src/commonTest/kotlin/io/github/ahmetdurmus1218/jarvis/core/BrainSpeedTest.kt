package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.assistant.Assistant
import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore
import io.github.ahmetdurmus1218.jarvis.core.learning.Learning
import io.github.ahmetdurmus1218.jarvis.core.link.LinkCodec
import io.github.ahmetdurmus1218.jarvis.core.link.LinkMessage
import io.github.ahmetdurmus1218.jarvis.core.link.LinkRole
import io.github.ahmetdurmus1218.jarvis.core.link.SyncLesson
import io.github.ahmetdurmus1218.jarvis.core.llm.BrainSpeed
import io.github.ahmetdurmus1218.jarvis.core.llm.BrainSpeeds
import io.github.ahmetdurmus1218.jarvis.core.llm.DraftChoice
import io.github.ahmetdurmus1218.jarvis.core.llm.ExpertCache
import io.github.ahmetdurmus1218.jarvis.core.llm.ExpertCacheChoice
import io.github.ahmetdurmus1218.jarvis.core.llm.SpeedSample
import io.github.ahmetdurmus1218.jarvis.core.llm.ThinkLevel
import io.github.ahmetdurmus1218.jarvis.core.llm.ThinkPlan
import io.github.ahmetdurmus1218.jarvis.core.router.Budget
import io.github.ahmetdurmus1218.jarvis.core.router.Complexity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

/** D136: thinking levels, the self-measured speed-ups, the relay opening and the night answer bank. */
class BrainSpeedTest {
    private val easy = Budget(Complexity.EASY, 400, thinking = false, selfCheck = false)
    private val hard = Budget(Complexity.HARD, 2000, thinking = true, selfCheck = true)

    @Test
    fun thinkingLevelsShapeTheBudgetForEveryBrain() {
        // Orta leaves the router's plan as it is, with a thinking cap so an answer always comes.
        assertEquals(easy, ThinkPlan.budget(easy, ThinkLevel.MEDIUM))
        val mid = ThinkPlan.config(hard, ThinkLevel.MEDIUM)
        assertTrue(mid.thinking)
        assertEquals(ThinkPlan.MEDIUM_CAP, mid.thinkBudget)
        // Düşük never thinks and stays short.
        val low = ThinkPlan.config(hard, ThinkLevel.LOW)
        assertFalse(low.thinking)
        assertEquals(-1, low.thinkBudget)
        assertTrue(low.maxTokens <= 1024)
        assertFalse(ThinkPlan.budget(hard, ThinkLevel.LOW).selfCheck)
        // Yüksek thinks even on an easy question, without a cap, and checks itself.
        val high = ThinkPlan.config(easy, ThinkLevel.HIGH)
        assertTrue(high.thinking)
        assertEquals(-1, high.thinkBudget)
        assertTrue(high.maxTokens >= ThinkPlan.HIGH_MIN_TOKENS)
        assertTrue(ThinkPlan.budget(easy, ThinkLevel.HIGH).selfCheck)
        // "Kendini zorla" thinks like Yüksek whatever the level.
        assertEquals(ThinkPlan.config(easy, ThinkLevel.HIGH), ThinkPlan.config(easy, ThinkLevel.LOW, boost = true))
        assertEquals(ThinkLevel.MEDIUM, ThinkLevel.of(null))
        assertEquals(ThinkLevel.HIGH, ThinkLevel.of("HIGH"))
        assertEquals(ThinkLevel.MEDIUM, ThinkLevel.of("bozuk"))
    }

    @Test
    fun aSpeedUpIsTriedThenTheFasterWayStays() {
        fun s(n: Int, tps: Double) = BrainSpeed(500, tps, null, n, 0)
        // Not measured yet: try it first.
        assertTrue(DraftChoice.use(null, null))
        assertTrue(DraftChoice.use(null, s(DraftChoice.MIN_SAMPLES - 1, 10.0)))
        // Measured with it, not yet without: the next load runs without.
        assertFalse(DraftChoice.use(null, s(DraftChoice.MIN_SAMPLES, 10.0)))
        // Both measured: the faster one wins.
        assertTrue(DraftChoice.use(s(5, 9.0), s(5, 12.0)))
        assertFalse(DraftChoice.use(s(5, 12.0), s(5, 9.0)))
    }

    @Test
    fun theExpertCacheIsMeasuredAndKeptOnlyWhenClearlyFaster() {
        val (a, b) = ExpertCacheChoice.TRIES
        fun s(n: Int, tps: Double) = BrainSpeed(500, tps, null, n, 0)
        val today = s(DraftChoice.MIN_SAMPLES, 10.0)
        fun next(vararg m: Pair<ExpertCache, BrainSpeed>, base: BrainSpeed? = today) =
            ExpertCacheChoice.next("b", BrainSpeeds(m.associate { (c, v) -> "b#${c.variant}" to v }), base)
        // Today's way is measured first.
        assertNull(next(base = null))
        assertNull(next(base = s(DraftChoice.MIN_SAMPLES - 1, 10.0)))
        // Then one setting after the other.
        assertEquals(a, next())
        assertEquals(a, next(a to s(2, 9.0)))
        assertEquals(b, next(a to s(3, 9.0)))
        // A setting far slower than today is given up after one answer.
        assertEquals(b, next(a to s(1, 5.0)))
        // The fastest stays, but only when it is clearly faster than today's way.
        assertEquals(a, next(a to s(3, 14.0), b to s(3, 12.0)))
        assertEquals(b, next(a to s(3, 11.5), b to s(3, 12.0)))
        assertNull(next(a to s(3, 10.5), b to s(1, 3.0)))
    }

    @Test
    fun speedsAreKeptPerBrainAndPerWayOfRunning() {
        var speeds = BrainSpeeds()
        speeds = speeds.with(SpeedSample("b", "yardimci", 400, 20.0, null), 1)
        speeds = speeds.with(SpeedSample("b", null, 300, 10.0, null), 2)
        assertEquals(1, speeds.drafted("b")?.samples)
        assertEquals(1, speeds.plain("b")?.samples)
        assertEquals(2, speeds["b"]?.samples)
        assertEquals(setOf("b"), speeds.forLadder.keys)
        // A cold start only teaches the loading time.
        val cold = BrainSpeeds().with(SpeedSample("c", null, 0, 8.0, 5000), 3)
        assertEquals(5000, cold["c"]?.loadMs)
        assertEquals(0, cold["c"]?.samples)
    }

    @Test
    fun aSampleNeedsEnoughPiecesAndKnowsAColdStart() {
        assertNull(SpeedSample.of("b", null, 200.milliseconds, 900.milliseconds, 3, cold = false))
        assertNull(SpeedSample.of("b", null, null, 900.milliseconds, 30, cold = false))
        val warm = assertNotNull(SpeedSample.of("b", null, 200.milliseconds, 1200.milliseconds, 21, cold = false))
        assertEquals(200, warm.firstMs)
        assertEquals(20.0, warm.tokensPerSec, 0.01)
        assertNull(warm.coldMs)
        val cold = assertNotNull(SpeedSample.of("b", null, 7000.milliseconds, 8000.milliseconds, 21, cold = true))
        assertEquals(7000, cold.coldMs)
    }

    @Test
    fun theRelayOpeningIsOnlyAPlainFirstSentence() {
        assertEquals("Güzel bir soru, hemen anlatayım.", Assistant.relayOpening("Güzel bir soru, hemen anlatayım. Sonra"))
        assertNull(Assistant.relayOpening("Daha cümle bitmedi"))
        assertNull(Assistant.relayOpening("Everest 8848 metredir."), "a number must come from the sources, not the relay")
        assertNull(Assistant.relayOpening("{\"sahneler\": 1}."))
        assertNull(Assistant.relayOpening("Evet."))
    }

    private class MemStore : TextStore {
        private val m = mutableMapOf<String, String>()
        override fun read(name: String): String? = m[name]
        override fun write(name: String, text: String) { m[name] = text }
    }

    @Test
    fun preparedAnswersNeverReplaceTheUsersOwnWords() {
        val l = Learning(MemStore()) { 100 }
        assertNotNull(l.prepare("Kuantum dolanıklığı nedir?", "Hazır cevap", by = "Gemma 4 26B"))
        assertTrue(l.lessons().single().prepared)
        l.correct("Ankara'nın nüfusu kaç?", "yanlış", "doğrusu bu")
        assertNull(l.prepare("Ankara'nın nüfusu kaç?", "gece cevabı", by = "Gemma 4 26B"))
        assertFalse(l.mergeLesson("Ankara'nın nüfusu kaç?", "gece cevabı", null, at = 999, by = "Gemma 4 26B"))
        assertEquals("doğrusu bu", l.lessons().first { it.question.startsWith("Ankara") }.correction)
        // What to prepare: not already answered, not too short, newest gaps first.
        l.noteGap("Mars'ta su var mı acaba?")
        val todo = l.toPrepare(listOf("selam", "Kuantum dolanıklığı nedir?", "Kara delikler nasıl oluşur?"), limit = 8)
        assertTrue("selam" !in todo)
        assertTrue("Kuantum dolanıklığı nedir?" !in todo)
        assertTrue("Kara delikler nasıl oluşur?" in todo)
    }

    @Test
    fun theLevelTheOpeningAndThePreparerCrossTheLink() {
        val key = ByteArray(32) { it.toByte() }
        val phone = LinkCodec(key, LinkRole.PHONE)
        val pc = LinkCodec(key, LinkRole.PC)
        val ask = LinkMessage.Ask(7, "Neden gökyüzü mavi?", level = "HIGH", opening = "Güzel bir soru.")
        assertEquals(ask, pc.decode(phone.encode(ask)))
        val lesson = SyncLesson("soru", "cevap", null, 5, by = "Qwen 3.5 9B")
        assertEquals("Qwen 3.5 9B", lesson.by)
    }
}
