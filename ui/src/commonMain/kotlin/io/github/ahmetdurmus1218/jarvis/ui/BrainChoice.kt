package io.github.ahmetdurmus1218.jarvis.ui

import io.github.ahmetdurmus1218.jarvis.core.llm.BrainLadder
import io.github.ahmetdurmus1218.jarvis.core.llm.BrainSpeeds
import io.github.ahmetdurmus1218.jarvis.core.llm.SpeedSample
import io.github.ahmetdurmus1218.jarvis.core.llm.ThinkLevel
import io.github.ahmetdurmus1218.jarvis.core.models.FileBundle
import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.models.Platform
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

/**
 * Which brain answers (D136). The user picks one by name under the message box (it stays until they change it),
 * or leaves it on "Otomatik": then Rick uses the "normal" brain it measured on this device, steps up a rung for a
 * hard question and comes back down after [RAISED_IDLE_MS] without questions. On the phone "PC'nin beyni" sends
 * the questions to the PC while the hotspot link is up. Only one brain is ever loaded: the platform closes the
 * old one before the new one loads.
 */
class BrainChoice(
    private val registry: ModelRegistry,
    val platform: Platform,
    private val installed: (LockedItem) -> Boolean,
    private val ramGb: () -> Double,
    private val settings: SettingsStore,
    private val files: AppFiles,
    /** This phone can run this hand-picked brain (D169, D176); elsewhere it is not shown at all. */
    private val byHand: (LockedItem) -> Boolean = { false },
    private val clock: () -> Long,
) {
    private val _speeds = MutableStateFlow(loadSpeeds())
    /** The measured speeds of every brain on this device (kept between starts; speeds only, nothing personal). */
    val speeds: StateFlow<BrainSpeeds> = _speeds.asStateFlow()

    private data class Raised(val id: String, val lastUse: Long)
    @Volatile private var raised: Raised? = null

    private val _raisedId = MutableStateFlow<String?>(null)
    /** The brain Rick stepped up to by itself (Otomatik, a hard question); null: the normal one. */
    val raisedId: StateFlow<String?> = _raisedId.asStateFlow()

    private var cachedRungs: List<LockedItem> = emptyList()
    private var rungsAt: Long? = null

    /** The installed brains that fit this device, weakest first (checked again every few seconds). */
    fun rungs(): List<LockedItem> {
        val now = clock()
        rungsAt?.let { at -> if (now >= at && now - at < RUNGS_FRESH_MS) return cachedRungs }
        cachedRungs = BrainLadder.rungs(usableBrains(), installed, ramGb())
        rungsAt = now
        return cachedRungs
    }

    /** Brains that could run here once installed (a brain split into files, Qwen4 D72, only with every part). */
    private fun usableBrains(): List<LockedItem> {
        val items = registry.forPlatform(platform)
        return items.filter { m ->
            m.kind == "llm" && (platform != Platform.DESKTOP || m.fileName.endsWith(".gguf")) &&
                items.filter { it.kind == PART_KIND && it.group == m.group }.all(installed)
        }
    }

    /**
     * True when [item] is installed and can be picked by name. A brain the user picks runs even when Rick would
     * not choose it by itself for this device's memory: the user's choice wins (D136).
     */
    fun isInstalled(item: LockedItem): Boolean = installed(item) && (isByHand(item) || usableBrains().any { it.id == item.id })

    /**
     * The 35B on the phone's AI chip (D169) and the 26B from its storage (D176). One takes most of the memory, the other is slow, so neither is a rung: "Otomatik" does not choose it
     * and a hard question does not step up to it. It answers only while the user has picked it.
     */
    private fun isByHand(item: LockedItem) = item.kind in FileBundle.HAND_PICKED && byHand(item)

    /** Every brain this device could run, installed or not (the picker shows the others grey). */
    fun allBrains(): List<LockedItem> = registry.forPlatform(platform)
        .filter { isByHand(it) || it.kind == "llm" && (platform != Platform.DESKTOP || it.fileName.endsWith(".gguf")) }
        .sortedBy(BrainLadder::rank)

    /** The platform's usual brain when nothing is measured yet: what Rick always used before (D136). */
    fun usual(rungs: List<LockedItem> = rungs()): LockedItem? = when (platform) {
        Platform.DESKTOP -> rungs.firstOrNull { it.id == PC_PREFERRED }
        Platform.ANDROID -> rungs.firstOrNull { it.group == "llm-android-e4b" && ramGb() >= 11.5 } ?: rungs.firstOrNull { it.group == "llm-android-e2b" }
    } ?: rungs.lastOrNull { BrainLadder.rank(it) <= NORMAL_RANK_LIMIT } ?: rungs.firstOrNull()

    val level: ThinkLevel get() = ThinkLevel.of(settings.state.value.thinkLevel)

    /** The brain the user picked by name; null on "Otomatik" (and on "PC'nin beyni", for the phone's own work). */
    fun userChoice(): String? = settings.state.value.llmId?.takeIf { it != PC_BRAIN }

    /** True when Rick chooses the brain itself ("Otomatik", or "PC'nin beyni" for what the phone does alone). */
    val auto: Boolean get() = userChoice() == null

    private fun daily(rungs: List<LockedItem>): LockedItem? {
        if (platform != Platform.ANDROID || !settings.state.value.dailyPair || ramGb() < 11.5 ||
            level == ThinkLevel.LOW || rungs.none { it.group == "llm-android-e4b" }) return null
        if (allBrains().none { it.kind == FileBundle.STORAGE_BRAIN && isInstalled(it) }) return null
        return rungs.first { it.group == "llm-android-e4b" }
    }

    // A fast 12B benchmark should not permanently displace the compact phone model.
    private fun baseline(rungs: List<LockedItem>): LockedItem? =
        daily(rungs) ?: if (platform == Platform.ANDROID && level == ThinkLevel.MEDIUM) usual(rungs)
        else BrainLadder.forLevel(level, rungs, _speeds.value.forLadder, usual(rungs))

    /** Rick's own choice in "Otomatik": a raised brain still in use, else the brain for the thinking level. */
    fun autoId(now: Long = clock()): String? {
        val rungs = rungs()
        raised?.let { r ->
            if (now - r.lastUse <= idleLimit) {
                // Keep the small model as the fallback, never as a second simultaneous resident.
                if (expertRaised() && engineChoice() == r.id) return usual(rungs)?.id
                if (rungs.any { it.id == r.id }) return r.id
            }
            drop()
        }
        return baseline(rungs)?.id
    }

    /** The brain answering now (the night's strongest, the picked one, else Rick's choice). */
    fun activeId(): String? = forced ?: userChoice()?.takeIf { id -> allBrains().any { it.id == id && isInstalled(it) } } ?: engineChoice()?.takeIf { expertRaised() } ?: autoId()

    /**
     * Set while the PC prepares answers at night (D136): the strongest brain then works whatever is picked, and the
     * picked one comes back afterwards. Null otherwise.
     */
    @Volatile var forced: String? = null

    /** What the platform's brain picker gets as the user's choice (the night's strongest comes first). */
    var idleLimit: Long = RAISED_IDLE_MS
    fun expertRaised() = raised?.id?.let(registry::byId)?.kind == FileBundle.STORAGE_BRAIN
    fun engineChoice(): String? = forced ?: userChoice() ?: raised?.id?.takeIf {
        expertRaised() && settings.state.value.autoExpert && level != ThinkLevel.LOW && !raisedExpired()
    }
    fun raiseExpert(): LockedItem? {
        if (platform != Platform.ANDROID || !auto || !settings.state.value.autoExpert || level == ThinkLevel.LOW || forced != null) return null
        return allBrains().firstOrNull { it.kind == FileBundle.STORAGE_BRAIN && isInstalled(it) }?.also { raiseTo(it) }
    }

    /**
     * A hard question in "Otomatik" (D136): one rung above the brain in use, if there is one that is not measured
     * as too slow to talk with. Returns the brain stepped up to, or null.
     */
    fun raiseForHardQuestion(): LockedItem? {
        if (!auto || level == ThinkLevel.LOW) return null
        val rungs = rungs()
        if (daily(rungs) != null || forced != null) return null
        // One rung above the normal brain, not above a brain already stepped up to.
        val normal = baseline(rungs) ?: return null
        val up = BrainLadder.up(rungs, normal) ?: return null
        if (raised?.id == up.id) { touch(); return up }
        val s = _speeds.value[up.id]
        if (s != null && s.measured && s.tokensPerSec < BrainLadder.SPEECH_TPS) return null
        raiseTo(up)
        return up
    }

    /** "kendini zorla" in "Otomatik": one rung up from the brain in use; null when it is already the top one. */
    fun raiseOneRung(): LockedItem? {
        if (!auto) return null
        val rungs = rungs()
        val from = rungs.firstOrNull { it.id == autoId() }
        val up = BrainLadder.up(rungs, from) ?: return null
        raiseTo(up)
        return up
    }

    /** Rick's own step up (Otomatik): kept while questions come, dropped after [RAISED_IDLE_MS] without any. */
    fun raiseTo(item: LockedItem) {
        raised = Raised(item.id, clock())
        _raisedId.value = item.id
    }

    /** A question was answered with the raised brain: it stays a while longer. */
    fun touch() {
        raised = raised?.copy(lastUse = clock())
    }

    /** Back to the normal brain (D136: after 3 minutes without questions the strong brain is let go). */
    fun drop() {
        raised = null
        _raisedId.value = null
    }

    /** True when the raised brain was not used for [RAISED_IDLE_MS]: the caller lets it go. */
    fun raisedExpired(now: Long = clock()): Boolean = raised?.let { now - it.lastUse > idleLimit } ?: false

    // ---- what the user picks ----

    /** Lets the device try brains again that it gave up on (D151). */
    var onPicked: (() -> Unit)? = null

    private val _standIn = MutableStateFlow<LockedItem?>(null)
    /** The brain that answers instead of the picked one, which this device could not open; null: the picked one answers (D151). */
    val standIn: StateFlow<LockedItem?> = _standIn.asStateFlow()
    private var told: String? = null

    /** An answer came from brain [id]. What to tell the user when it is not the one they picked, once; else null. */
    fun answered(id: String?): String? {
        if (id == null || forced != null) return null
        val wanted = userChoice()?.let { w -> allBrains().firstOrNull { it.id == w && isInstalled(it) } }
        val used = allBrains().firstOrNull { it.id == id }
        if (wanted == null || used == null || wanted.id == used.id) { _standIn.value = null; return null }
        _standIn.value = used
        if (told == used.id) return null
        told = used.id
        return "Seçtiğiniz ${BrainLadder.shortName(wanted)} bu cihazda açılamadı; cevabı ${BrainLadder.shortName(used)} verdi. Yeniden denemek için 🧠 menüsünden bir daha seçin."
    }

    /** Picks a brain by name (null: "Otomatik"); stays until the user changes it. */
    fun pick(id: String?) {
        drop()
        // Picked by hand, also the same one again: a brain that could not be opened before is tried anew.
        _standIn.value = null
        told = null
        onPicked?.invoke()
        settings.update { it.copy(llmId = id) }
    }

    fun setLevel(level: ThinkLevel) = settings.update { it.copy(thinkLevel = level.name) }

    /** True when the phone's questions go to the PC's brain (D136): only while the hotspot link is up. */
    fun usesPcBrain(linkUp: Boolean): Boolean {
        if (platform != Platform.ANDROID || !linkUp) return false
        val s = settings.state.value
        return s.llmId == PC_BRAIN || (s.llmId == null && s.usePcBrain)
    }

    // ---- measured speeds ----

    fun record(sample: SpeedSample) {
        val next = _speeds.value.with(sample, clock())
        _speeds.value = next
        runCatching { files.write(SPEEDS_FILE, json.encodeToString(BrainSpeeds.serializer(), next)) }
    }

    private fun loadSpeeds(): BrainSpeeds =
        files.read(SPEEDS_FILE)?.let { runCatching { json.decodeFromString(BrainSpeeds.serializer(), it) }.getOrNull() } ?: BrainSpeeds()

    /** "hızlı · en güçlü" for the picker; "ölçülmedi" until the brain answered once. */
    fun describe(item: LockedItem): String {
        val rungs = rungs()
        if (isByHand(item) && isInstalled(item)) {
            if (item.kind == FileBundle.STORAGE_BRAIN) return if (settings.state.value.autoExpert) "zor sorularda otomatik · yavaş" else "en doğru cevap · yavaş · yalnız siz seçince"
            val measured = _speeds.value[item.id]?.takeIf { it.measured }
            return "${measured?.let { BrainLadder.speedWord(it.tokensPerSec) } ?: "hızı ölçülmedi"} · telefonun yapay zekâ çipinde · yalnız siz seçince"
        }
        if (rungs.none { it.id == item.id }) {
            return if (isInstalled(item)) "belleğe ağır gelebilir · yine de seçilebilir" else "kurulu değil · indir"
        }
        val s = _speeds.value[item.id]
        val speed = if (s != null && s.measured) BrainLadder.speedWord(s.tokensPerSec) else "hızı ölçülmedi"
        return "$speed · ${BrainLadder.strengthWord(item, rungs)}"
    }

    companion object {
        const val PC_BRAIN = "pc"
        const val PC_PREFERRED = "llm-qwen35-9b-q4km"
        const val PART_KIND = "llm-part"
        /** The strong brain is let go 3 minutes after the last question (the user's wish, D136). */
        const val RAISED_IDLE_MS = 3 * 60_000L
        const val RUNGS_FRESH_MS = 5_000L
        /** Without a known usual brain, the strongest up to this rank is the normal one (Qwen 3.5 9B's). */
        const val NORMAL_RANK_LIMIT = 31
        const val SPEEDS_FILE = "brain-speeds.json"
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    }
}
