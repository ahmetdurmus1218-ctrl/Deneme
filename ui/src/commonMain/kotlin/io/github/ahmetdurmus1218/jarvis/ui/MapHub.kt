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
    /** Where the user's own places are kept (sealed like the rest). */
    class TextFiles(val read: (String) -> String?, val write: (String, String) -> Unit)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val desk = MapDesk(
        scope,
        open = { items.firstOrNull { bridge.models.isInstalled(it) }?.let { bridge.openMapFile(bridge.models.pathOf(it)) } },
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
        val why = l.start { fix ->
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

    /** The position now, for a question in the chat: waits a little for the first one. */
    suspend fun here(): String? {
        if (location == null) return NO_LOCATION
        desk.state.value.fix?.let { if (nowMs() - it.timeMs < 30_000) return null }
        val before = desk.state.value.fix
        val why = watch()
        if (why != null) return why
        try { withTimeoutOrNull(WAIT_MS) { desk.state.first { it.fix != null && it.fix != before } } } finally { end() }
        return null
    }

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

    /** The answer to a map question from the chat; null: not one for the map after all. */
    suspend fun answer(ask: MapAsk): MapDesk.Reply? {
        val why = if (desk.needsPlace(ask)) here() else null
        val r = desk.answer(ask) ?: return null
        if (ask == MapAsk.EndDrive) endDrive()
        if (r.drive) beginDrive()
        return if (why != null && MapDesk.NO_FIX in r.text) MapDesk.Reply(r.text.replace(MapDesk.NO_FIX, why), r.screen) else r
    }

    companion object {
        const val KIND = "map"
        const val PLACES = "map-places.txt"
        private const val WAIT_MS = 12_000L
        const val NO_LOCATION = "Bu cihazda konum yok; başlangıcı haritadan seçin."
        const val NOT_INSTALLED = "Çevrimdışı harita henüz kurulu değil. Açılan ekrandan bir kez indirin; sonra tüm Türkiye internetsiz çalışır."
    }
}
