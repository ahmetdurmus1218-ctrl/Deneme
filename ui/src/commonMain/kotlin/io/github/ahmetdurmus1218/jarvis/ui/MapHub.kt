package io.github.ahmetdurmus1218.jarvis.ui

import io.github.ahmetdurmus1218.jarvis.core.map.Fix
import io.github.ahmetdurmus1218.jarvis.core.map.MapAsk
import io.github.ahmetdurmus1218.jarvis.core.map.MapDesk
import io.github.ahmetdurmus1218.jarvis.core.map.RoadWords
import io.github.ahmetdurmus1218.jarvis.core.map.SavedPlaces
import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The device's own position (GPS); read on the device only, never sent anywhere. */
interface LocationSource {
    val permitted: Boolean

    /** Asks for the location permission once; true if it is given. */
    suspend fun request(): Boolean

    /** Starts giving positions on the main thread, about one a second. Returns why it cannot, or null. */
    fun start(onFix: (Fix) -> Unit): String?
    fun stop()

    /** Opens the phone's location switch. */
    fun openSettings() {}

    /** While driving: goes on with the screen off or another app in front ([text] in the notification bar); null ends it. */
    fun keepDriving(text: String?) {}
}

/** The offline map for the whole app (D146): its file, the position, the spoken guidance. One for the chat and the screen. */
class MapHub(
    private val bridge: PlatformBridge,
    /** The lock file's map packages for this device. */
    val items: List<LockedItem>,
    files: TextFiles,
    private val scope: CoroutineScope,
    private val rate: () -> Float = { 1f },
) {
    /** The flight open over the map (D162); the back button closes it first. */
    val flight = androidx.compose.runtime.mutableStateOf<io.github.ahmetdurmus1218.jarvis.ui.map.MapFlight?>(null)

    /** "Yolu üç boyutlu göster" was asked in words: the map flies as soon as it is on the screen. */
    val flyNow = androidx.compose.runtime.mutableStateOf(false)

    /** Where the user's own places are kept (sealed like the rest). */
    class TextFiles(val read: (String) -> String?, val write: (String, String) -> Unit)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val desk = MapDesk(
        scope,
        open = { items.firstOrNull { bridge.models.isInstalled(it) }?.let { bridge.openMapFile(bridge.models.pathOf(it)) } ?: bridge.trialMap() },
        places = SavedPlaces({ files.read(PLACES) }, { files.write(PLACES, it) }),
        worker = Dispatchers.Default.limitedParallelism(1),
    ) { text -> speak(text) }

    val location: LocationSource? get() = bridge.location
    /** The night or day look chosen on the map; null: like the app's theme. */
    var night: Boolean? = null
    private var opened = false
    private var watchers = 0
    private var talking: Job? = null

    /** The map file is looked for when it is first needed, not at the app's start. */
    fun ready(): Boolean {
        if (!opened || !desk.state.value.ready && items.any { bridge.models.isInstalled(it) }) { opened = true; desk.reopen() }
        return desk.state.value.ready
    }

    /** After the file was installed, deleted or found damaged. */
    fun refresh() { opened = true; desk.reopen() }

    /** [item] is about to be deleted: the open file is let go first (Windows does not delete an open file). */
    fun leave(item: LockedItem) { if (items.any { it.id == item.id }) { endDrive(); desk.shut(); opened = false } }

    private fun speak(text: String) {
        val out = bridge.speechOutput ?: return
        // The newest instruction matters; an older one still being said is cut.
        talking?.cancel()
        talking = scope.launch { runCatching { out.stop(); out.speak(text, rate()) } }
    }

    // ---- position ----

    private fun begin(): String? {
        val l = location ?: return NO_LOCATION
        if (watchers++ > 0) return null
        if (!known(OLD_MS)) desk.forgetFix()
        val why = l.start start@{ fix ->
            // Phones hand over their last position first, however old: that is not where the user is.
            if (nowMs() - fix.timeMs > OLD_MS) return@start
            desk.onFix(fix)
            val s = desk.state.value
            if (s.driving) {
                val g = s.guidance
                if (g != null && g.arrived) endDrive() else if (g?.next != null) l.keepDriving("${RoadWords.distance(g.metersToNext)} sonra: ${g.next!!.text}")
            }
        }
        if (why != null) watchers--
        return why
    }

    private fun end() { if (watchers > 0 && --watchers == 0) location?.stop() }

    /** The map is on the screen: positions are read. Returns why not, or null. */
    suspend fun watch(): String? {
        val l = location ?: return null
        if (!l.permitted && !l.request()) return "Konum izni verilmedi. Kendi yerinizi görmek ve yol tarifi almak için izin gerekir; konumunuz cihazdan çıkmaz."
        return begin()
    }

    fun unwatch() = end()

    /** The position now, for a question in the chat: waits a little for a fresh one. */
    suspend fun here(): String? {
        if (location == null) return NO_LOCATION
        if (known(FRESH_MS)) return null
        val why = watch()
        if (why != null) return why
        try { withTimeoutOrNull(WAIT_MS) { desk.state.first { known(FRESH_MS) } } } finally { end() }
        // Nothing new came (indoors, a tunnel): a position from a while ago is never given as "here".
        if (known(OLD_MS)) return null
        desk.forgetFix()
        return NO_SIGNAL
    }

    /** Whether the position is at most [ms] old. */
    private fun known(ms: Long) = desk.state.value.fix?.let { nowMs() - it.timeMs < ms } == true

    private fun nowMs() = io.github.ahmetdurmus1218.jarvis.core.time.NowProvider.System.now().epochMillis

    // ---- driving ----

    private var driving = false

    fun beginDrive(): Boolean {
        if (!desk.beginDrive()) return false
        if (!driving) { driving = true; begin() }
        location?.keepDriving("Yol tarifi sürüyor")
        return true
    }

    fun endDrive() {
        // The arrival stays on the screen until it is closed; the positions and the notification end.
        if (desk.state.value.guidance?.arrived != true) desk.endDrive()
        if (driving) { driving = false; end() }
        location?.keepDriving(null)
    }

    /** Brings Rick's window to the front and waits for it: Android gives the position only to the app on the screen (D151). */
    var forward: suspend () -> Unit = {}

    /** The answer to a map question from the chat; null: not one for the map after all. */
    suspend fun answer(ask: MapAsk): MapDesk.Reply? {
        // What may not be a place at all is looked up before the position is waited for.
        if (ask is MapAsk.Go && !desk.knows(ask)) return null
        val needs = desk.needsPlace(ask) && location != null
        if (needs && !known(FRESH_MS)) forward()
        val why = if (desk.needsPlace(ask)) here() else null
        val r = desk.answer(ask) ?: return null
        if (ask == MapAsk.EndDrive) endDrive()
        if (r.drive) { forward(); beginDrive() }
        if (why != null && MapDesk.NO_FIX in r.text) return MapDesk.Reply(r.text.replace(MapDesk.NO_FIX, why), r.screen)
        // The way is drawn; what to say to set off.
        val s = desk.state.value
        val drawn = (ask is MapAsk.Go || ask is MapAsk.Nearest && ask.go || ask is MapAsk.BackTo) && s.route != null && !s.driving && location != null
        return if (drawn) MapDesk.Reply("${r.text} ${if (s.ends.first().here) START_NOW else START_LATER}", r.screen) else r
    }

    companion object {
        const val KIND = "map"
        const val PLACES = "map-places.txt"
        private const val WAIT_MS = 12_000L
        /** A position this young is where the user is. */
        private const val FRESH_MS = 15_000L
        /** An older one than this is forgotten: a car is already a kilometre or two away. */
        private const val OLD_MS = 60_000L
        const val START_NOW = "Başlatayım mı?"
        const val START_LATER = "Yol haritada. Yola çıkarken \"başlat\" deyin."
        const val NO_SIGNAL = "Telefon şu an konumunuzu bulamadı. Açık havada ya da pencere kenarında yeniden sorun; başlangıcı haritadan da seçebilirsiniz."
        const val NO_LOCATION = "Bu cihazda konum yok; başlangıcı haritadan seçin."
        const val NOT_INSTALLED = "Çevrimdışı harita henüz kurulu değil. Açılan ekrandan bir kez indirin; sonra tüm Türkiye internetsiz çalışır."
    }
}
