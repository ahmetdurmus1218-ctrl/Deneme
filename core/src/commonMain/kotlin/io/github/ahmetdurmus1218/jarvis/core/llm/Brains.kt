package io.github.ahmetdurmus1218.jarvis.core.llm

import io.github.ahmetdurmus1218.jarvis.core.models.FileBundle
import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import kotlinx.serialization.Serializable

/**
 * How much the brain thinks (D136), chosen under the message box like in the big chat apps. MEDIUM is
 * what Rick always did: short answers to easy questions, thinking on hard ones.
 */
enum class ThinkLevel(val label: String) {
    LOW("Düşük"),
    MEDIUM("Orta"),
    HIGH("Yüksek"),
    ;

    companion object {
        fun of(name: String?): ThinkLevel = entries.firstOrNull { it.name == name } ?: MEDIUM
    }
}

/** One brain's speed on this device, measured from its own answers (D136): nothing here is guessed. */
@Serializable
data class BrainSpeed(
    /** From the question to the first word, with the brain already loaded. */
    val firstTokenMs: Long = 0,
    /** Words (tokens) per second while it writes. */
    val tokensPerSec: Double = 0.0,
    /** Loading the brain into memory, when that was measured. */
    val loadMs: Long? = null,
    val samples: Int = 0,
    val at: Long = 0,
) {
    val measured: Boolean get() = samples > 0

    /** A new answer folded in: the newest counts a third, so one slow answer does not decide alone. */
    fun with(firstMs: Long, tps: Double, now: Long): BrainSpeed =
        if (samples == 0) BrainSpeed(firstMs, tps, loadMs, 1, now)
        else BrainSpeed((firstTokenMs * 2 + firstMs) / 3, (tokensPerSec * 2 + tps) / 3, loadMs, samples + 1, now)

    fun withLoad(ms: Long, now: Long): BrainSpeed = copy(loadMs = loadMs?.let { (it + ms) / 2 } ?: ms, at = now)
}

/**
 * The installed brains as a ladder, weakest first (D136). Only brains that are installed and fit this
 * device take part; the user's own files are never touched or replaced.
 */
object BrainLadder {
    /** Strength order of the brains Rick knows; an unknown brain is placed by its size. */
    private val RANK = mapOf(
        // phone
        "llm-gemma4-e2b-litertlm" to 10,
        "llm-gemma4-e4b-litertlm" to 20,
        "llm-gemma4-12b-litertlm" to 40,
        "llm-qwen4-35b-chip" to 60, // only when the user picks it (D169)
        "llm-gemma4-26b-phone" to 50, // the same (D176)
        // PC
        "llm-qwen35-4b-q4km" to 15,
        "llm-gemma4-e4b-gguf" to 20,
        "llm-qwen35-9b-q4km" to 30,
        "llm-qwen35-9b-mtp" to 31,
        "llm-gemma4-12b-qat" to 40,
        "llm-gemma4-26b-a4b-qat" to 50,
        "llm-qwen4-35b-a3b" to 60,
    )

    /** Answers faster than this are faster than Rick can say them (about three words a second). */
    const val SPEECH_TPS = 6.0

    /** The first word within this is "no wait" in a conversation. */
    const val QUICK_FIRST_MS = 1_500L

    fun rank(item: LockedItem): Int = RANK[item.id] ?: (10 + item.size / 400_000_000L).toInt()

    /**
     * A brain that needs more memory than the device has is left out of "Otomatik" (it would only be killed).
     * [ramGb] is what the system reports, and that is under the size on the box: Android counts in GiB and keeps
     * part for itself, so a 16 GB phone reads about 14.5–15 ("bu cihaza büyük" was shown for the 12B on one, D136).
     */
    fun fits(item: LockedItem, ramGb: Double): Boolean = item.minRamGb == null || ramGb + REPORTED_UNDER_LABEL_GB >= item.minRamGb

    /** How far the reported memory may be under the size on the box. */
    const val REPORTED_UNDER_LABEL_GB = 2.0

    /** The rungs: installed brains that fit, weakest first. */
    fun rungs(brains: List<LockedItem>, installed: (LockedItem) -> Boolean, ramGb: Double): List<LockedItem> =
        brains.filter { it.kind == "llm" && installed(it) && fits(it, ramGb) }.sortedBy(::rank)

    /**
     * How strong a brain is, ignoring how it is run: the same brain with MTP heads (Qwen 3.5 9B, rank 31) is as strong
     * as the plain one (30), so stepping up from one never lands on the other.
     */
    fun tier(item: LockedItem): Int = rank(item) / 10

    fun up(rungs: List<LockedItem>, from: LockedItem?): LockedItem? =
        if (from == null) rungs.lastOrNull() else rungs.firstOrNull { tier(it) > tier(from) }

    fun down(rungs: List<LockedItem>, from: LockedItem?): LockedItem? =
        if (from == null) rungs.firstOrNull() else rungs.lastOrNull { tier(it) < tier(from) }

    fun top(rungs: List<LockedItem>): LockedItem? = rungs.lastOrNull()

    /**
     * The everyday brain when the user leaves the choice to Rick (Claude's "self-measuring ladder"): the
     * strongest brain that, measured on this device, starts within [QUICK_FIRST_MS] and writes faster than
     * speech. Brains not measured yet keep the platform's usual choice ([usual]).
     */
    fun normal(rungs: List<LockedItem>, speeds: Map<String, BrainSpeed>, usual: LockedItem?): LockedItem? {
        val quick = rungs.filter { b ->
            val s = speeds[b.id]
            s != null && s.measured && s.firstTokenMs <= QUICK_FIRST_MS && s.tokensPerSec >= SPEECH_TPS
        }
        val best = quick.maxByOrNull(::rank)
        val base = usual?.takeIf { u -> rungs.any { it.id == u.id } } ?: rungs.firstOrNull()
        // A measured quick brain stronger than the usual one wins; otherwise the usual one stays.
        return if (best != null && (base == null || rank(best) >= rank(base))) best else base
    }

    /** For "Düşük": the fastest measured brain, else the weakest. */
    fun fastest(rungs: List<LockedItem>, speeds: Map<String, BrainSpeed>): LockedItem? =
        rungs.filter { speeds[it.id]?.measured == true }.maxByOrNull { speeds.getValue(it.id).tokensPerSec }
            ?: rungs.firstOrNull()

    /** The brain for a level when the choice is Rick's. */
    fun forLevel(level: ThinkLevel, rungs: List<LockedItem>, speeds: Map<String, BrainSpeed>, usual: LockedItem?): LockedItem? = when (level) {
        ThinkLevel.LOW -> fastest(rungs, speeds)
        ThinkLevel.MEDIUM -> normal(rungs, speeds, usual)
        ThinkLevel.HIGH -> top(rungs)
    }

    /** "çok hızlı" … "yavaş" from a measured speed. */
    fun speedWord(tps: Double): String = when {
        tps >= 45 -> "çok hızlı"
        tps >= 20 -> "hızlı"
        tps >= SPEECH_TPS -> "orta hız"
        else -> "yavaş"
    }

    /** Where a brain stands among the installed ones, in plain words. */
    fun strengthWord(item: LockedItem, rungs: List<LockedItem>): String {
        val i = rungs.indexOfFirst { it.id == item.id }
        if (i < 0 || rungs.size == 1) return "tek beyin"
        return when {
            i == rungs.lastIndex -> "en güçlü"
            i == 0 -> "en hafif"
            i * 2 >= rungs.size -> "güçlü"
            else -> "hafif"
        }
    }

    /** The name the user sees: "Gemma 4 26B-A4B", without the file details (brackets, "QAT", "Q4_K_M"). */
    fun shortName(item: LockedItem): String =
        item.title.substringBefore(" (").replace(Regex("\\s+(QAT|I?Q\\d\\w*)(?=\\s|$)"), "").trim() + if (item.kind == FileBundle.CHIP_BRAIN) " (çip)" else ""
}

/** What the user can tell Rick about its brain by voice (D136). */
sealed interface BrainCommand {
    data object Up : BrainCommand
    data object Top : BrainCommand
    data object Down : BrainCommand
    /** Back to the brain Rick chooses itself. */
    data object Auto : BrainCommand
    /** "kendini zorla": the last question again, a rung higher and thinking hard. */
    data object Retry : BrainCommand
    data class Think(val level: ThinkLevel) : BrainCommand
    /** A brain by name ("Gemma'ya geç"); [words] are the normalized name parts said, [pc] the PC's brain. */
    data class Pick(val words: List<String>, val pc: Boolean = false) : BrainCommand
}

object BrainCommands {
    private val UP = Regex("^(bir )?(ust|daha guclu|guclu|buyuk|daha buyuk) (beyne|beynine|modele|modeline|beyin)( gec\\w*| al\\w*)?$")
    private val TOP = Regex("^en (guclu|iyi|buyuk|akilli) (beyne|beynine|modele|beyin|beyni)( gec\\w*| al\\w*| kullan\\w*)?$")
    private val DOWN = Regex("^(bir )?(alt|daha hizli|hizli|kucuk|daha kucuk|hafif) (beyne|beynine|modele|modeline|beyin)( gec\\w*| al\\w*| don\\w*)?$")
    private val AUTO = Regex("^((normal|otomatik) (beyne|beynine|modele|moda|beyin)( don\\w*| gec\\w*)?|beyni otomatige al\\w*|beyin secimi otomatik( olsun)?|beyni sen sec)$")
    private val RETRY = Regex(
        "^(hadi )?(kendini zorla|daha iyi (cevap ver|cevapla|dusun|yap)|daha iyisini (yap|ver|soyle)|bu yeterli degil|" +
            "yeterli degil|tekrar (dusun|dusunerek cevapla)|biraz daha dusun|daha cok dusun|bunu daha iyi (anlat|cevapla))( lutfen)?$",
    )
    private val THINK = Regex("^(dusunmeyi|dusunme seviyesini|dusunmeyi de) (dusuk|orta|yuksek) (yap|al|ayarla)\\w*$|^(dusuk|orta|yuksek) dusun(me)?( modu| moduna gec\\w*)?$")
    private val PICK = Regex("^(.{2,40}?) (gec|gecin|gecer misin|gecelim|kullan|kullanin|kullanir misin|kullanalim|sec|secin)( lutfen)?$")
    private val BRAIN_WORD = Regex("\\b(gemma|qwen|e2b|e4b|\\d{1,2}b|mtp|pc|bilgisayar)")

    fun parse(text: String): BrainCommand? {
        val n = Turkish.normalize(io.github.ahmetdurmus1218.jarvis.core.router.Addressed.command(text)).replace(Regex("[^a-z0-9' ]"), " ").replace(Regex("\\s+"), " ").trim()
        if (n.isEmpty() || n.split(' ').size > 7) return null
        if (RETRY.matches(n)) return BrainCommand.Retry
        if (TOP.matches(n)) return BrainCommand.Top
        if (UP.matches(n)) return BrainCommand.Up
        if (DOWN.matches(n)) return BrainCommand.Down
        if (AUTO.matches(n)) return BrainCommand.Auto
        THINK.matchEntire(n)?.let { m ->
            val word = m.groupValues[2].ifEmpty { m.groupValues[4] }
            return BrainCommand.Think(when (word) { "dusuk" -> ThinkLevel.LOW; "yuksek" -> ThinkLevel.HIGH; else -> ThinkLevel.MEDIUM })
        }
        PICK.matchEntire(n.replace("'", " ").replace(Regex("\\s+"), " "))?.let { m ->
            val name = m.groupValues[1]
            val words = BRAIN_WORD.findAll(name).map { it.value }.toList()
            if (words.isEmpty()) return null
            val pc = words.any { it == "pc" || it == "bilgisayar" }
            return BrainCommand.Pick(words.filter { it != "pc" && it != "bilgisayar" }, pc)
        }
        return null
    }

    /** The installed brain whose name holds every word said ("gemma 26b" → Gemma 4 26B-A4B). */
    fun find(words: List<String>, brains: List<LockedItem>): LockedItem? {
        if (words.isEmpty()) return null
        val hits = brains.filter { b -> val t = Turkish.normalize(b.title); words.all { w -> Regex("\\b$w").containsMatchIn(t) } }
        // The strongest brain named; of two ways to run the same brain, the plain one unless "mtp" was said.
        val top = hits.maxOfOrNull(BrainLadder::tier) ?: return null
        return hits.filter { BrainLadder.tier(it) == top }.minByOrNull(BrainLadder::rank)
    }
}

/**
 * What a thinking level does to one question (D136). The level only changes how much the brain thinks
 * and writes; which brain answers is the picker's choice (or Rick's, in "Otomatik").
 */
object ThinkPlan {
    /** "Orta" lets the brain think this much at most, then it must answer (see [GenerationConfig.thinkBudget]). */
    const val MEDIUM_CAP = 1024

    /** "Yüksek" and "kendini zorla" give the answer this much room at least. */
    const val HIGH_MIN_TOKENS = 3072

    /** [boost]: "kendini zorla" / "daha iyi cevap ver": thinks like "Yüksek" whatever the level. */
    fun budget(b: io.github.ahmetdurmus1218.jarvis.core.router.Budget, level: ThinkLevel, boost: Boolean = false) = when {
        boost -> b.copy(maxTokens = maxOf(b.maxTokens * 2, HIGH_MIN_TOKENS), thinking = true, selfCheck = true)
        // A greeting is answered at once on every level (D137); "kendini zorla" above still thinks hard.
        b.smallTalk -> b.copy(thinking = false, selfCheck = false)
        level == ThinkLevel.HIGH -> b.copy(maxTokens = maxOf(b.maxTokens * 2, HIGH_MIN_TOKENS), thinking = true, selfCheck = true)
        level == ThinkLevel.LOW -> b.copy(maxTokens = minOf(b.maxTokens, 1024), thinking = false, selfCheck = false)
        else -> b
    }

    /** The thinking limit for the request: none on "Yüksek", [MEDIUM_CAP] on "Orta", nothing on "Düşük". */
    fun cap(level: ThinkLevel, boost: Boolean = false): Int = when {
        boost || level == ThinkLevel.HIGH -> -1
        level == ThinkLevel.LOW -> 0
        else -> MEDIUM_CAP
    }

    fun config(b: io.github.ahmetdurmus1218.jarvis.core.router.Budget, level: ThinkLevel, boost: Boolean = false): GenerationConfig {
        val planned = budget(b, level, boost)
        return GenerationConfig(maxTokens = planned.maxTokens, thinking = planned.thinking, thinkBudget = if (planned.thinking) cap(level, boost) else -1)
    }
}

/**
 * The PC's speed-ups (n-gram reuse, the brain's MTP heads, a drafter file; D136) change no answer, but whether
 * they make writing faster depends on the card and the brain: measured here on a processor with small brains,
 * they were 0.6x to 1.2x. So every brain is measured both ways on the user's own computer and the faster way
 * stays: first [MIN_SAMPLES] answers with the speed-up, then (at the next load) as many without, then the winner.
 */
object DraftChoice {
    const val VARIANT = "yardimci"
    const val MIN_SAMPLES = 5

    fun use(plain: BrainSpeed?, sped: BrainSpeed?): Boolean = when {
        sped == null || sped.samples < MIN_SAMPLES -> true
        plain == null || plain.samples < MIN_SAMPLES -> false
        else -> sped.tokensPerSec >= plain.tokensPerSec
    }
}

/**
 * One size of llama.cpp's expert cache (D170): the brain's most used experts stay on the card ([mib]), and the
 * processor works out [cpuShare] percent of the ones that are not there instead of sending them to the card.
 */
data class ExpertCache(val mib: Int, val cpuShare: Int) {
    val variant: String get() = "uzman-$mib-$cpuShare"
}

/**
 * The PC's brains made of experts (Gemma 4 26B, Qwen4 35B) do not fit on an 8 GB card, so part of them is worked
 * out by the processor. The expert cache can make that faster or slower, depending on the card, the memory and
 * the brain, so it is measured on the user's own computer like [DraftChoice]: first today's way, then each of
 * [TRIES] for [MIN_SAMPLES] answers (one per load), then the fastest stays. It must be clearly faster to be kept.
 */
object ExpertCacheChoice {
    val TRIES = listOf(ExpertCache(2048, 50), ExpertCache(3072, 95))
    const val MIN_SAMPLES = 3

    /** Kept only when it writes at least this much faster than today's way. */
    const val WORTH_IT = 1.1

    /** After one answer, a setting slower than this share of today's speed is not tried further. */
    const val HOPELESS = 0.6

    /** The setting to start [id] with; null is today's way. [base]: the measured speed of today's way. */
    fun next(id: String, speeds: BrainSpeeds?, base: BrainSpeed?): ExpertCache? {
        if (speeds == null || base == null || base.samples < DraftChoice.MIN_SAMPLES) return null
        fun of(c: ExpertCache) = speeds["$id#${c.variant}"]
        val open = TRIES.firstOrNull { c ->
            val m = of(c)
            m == null || m.samples == 0 || (m.samples < MIN_SAMPLES && m.tokensPerSec >= base.tokensPerSec * HOPELESS)
        }
        if (open != null) return open
        val best = TRIES.maxByOrNull { of(it)?.tokensPerSec ?: 0.0 } ?: return null
        return best.takeIf { (of(it)?.tokensPerSec ?: 0.0) >= base.tokensPerSec * WORTH_IT }
    }
}

/** The measured speeds of every brain on this device (D136), kept between starts by the app. */
@Serializable
data class BrainSpeeds(val brains: Map<String, BrainSpeed> = emptyMap()) {
    operator fun get(id: String): BrainSpeed? = brains[id]

    /** Speeds per brain as the ladder reads them (how the brain runs now, drafter or not). */
    val forLadder: Map<String, BrainSpeed> get() = brains.filterKeys { '#' !in it }

    fun plain(id: String): BrainSpeed? = brains["$id#plain"]
    fun drafted(id: String): BrainSpeed? = brains["$id#${DraftChoice.VARIANT}"]

    fun with(s: SpeedSample, now: Long): BrainSpeeds {
        val keys = listOf(s.brainId, "${s.brainId}#${s.variant ?: "plain"}")
        val next = brains.toMutableMap()
        for (k in keys) {
            val old = next[k] ?: BrainSpeed()
            next[k] = if (s.coldMs != null) old.withLoad(s.coldMs, now).let { if (it.samples == 0) it else it.copy(tokensPerSec = (it.tokensPerSec * 2 + s.tokensPerSec) / 3) }
            else old.with(s.firstMs, s.tokensPerSec, now)
        }
        return BrainSpeeds(next)
    }
}
