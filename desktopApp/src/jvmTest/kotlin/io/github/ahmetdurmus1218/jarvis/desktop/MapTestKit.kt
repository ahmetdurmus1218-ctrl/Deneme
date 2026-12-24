package io.github.ahmetdurmus1218.jarvis.desktop

import io.github.ahmetdurmus1218.jarvis.core.map.FileMapBytes
import io.github.ahmetdurmus1218.jarvis.core.map.Fix
import io.github.ahmetdurmus1218.jarvis.core.map.Geo
import io.github.ahmetdurmus1218.jarvis.core.map.LatLon
import io.github.ahmetdurmus1218.jarvis.core.map.Route
import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.Platform
import io.github.ahmetdurmus1218.jarvis.core.router.QuickCommand
import io.github.ahmetdurmus1218.jarvis.mapmaker.MapMaker
import io.github.ahmetdurmus1218.jarvis.ui.AppFiles
import io.github.ahmetdurmus1218.jarvis.ui.ApprovalResult
import io.github.ahmetdurmus1218.jarvis.ui.Approver
import io.github.ahmetdurmus1218.jarvis.ui.DeviceInfo
import io.github.ahmetdurmus1218.jarvis.ui.DownloadOutcome
import io.github.ahmetdurmus1218.jarvis.ui.DownloadProgress
import io.github.ahmetdurmus1218.jarvis.ui.DownloadState
import io.github.ahmetdurmus1218.jarvis.ui.Downloader
import io.github.ahmetdurmus1218.jarvis.ui.ImportOutcome
import io.github.ahmetdurmus1218.jarvis.ui.LocationSource
import io.github.ahmetdurmus1218.jarvis.ui.ModelStorage
import io.github.ahmetdurmus1218.jarvis.ui.PlatformBridge
import io.github.ahmetdurmus1218.jarvis.ui.SpeechInput
import io.github.ahmetdurmus1218.jarvis.ui.SpeechOutput
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/** A real small map (Çanakkale and the strait, OpenStreetMap) and a phone whose position the test sets (D146). */
object MapTestKit {
    private fun resource(n: String) = File(MapTestKit::class.java.getResource("/map/$n")!!.toURI())
    val file: File by lazy { File.createTempFile("canakkale-app", ".rickmap").apply { deleteOnExit(); MapMaker.make(resource("canakkale.osm.pbf"), resource("canakkale-water.shp"), this, "2026-12-21") } }
    val clockTower = LatLon(40.14627, 26.40289)
    val item = LockedItem("map-tr", "map", listOf("android", "desktop"), "Türkiye haritası", "map-tr", "https://example.invalid/turkiye.rickmap", "example.invalid", "turkiye.rickmap", 1_168_000_000, "0".repeat(64), "test", "test")

    class Files : AppFiles {
        val m = mutableMapOf<String, String>()
        override fun read(name: String) = m[name]
        override fun write(name: String, text: String) { m[name] = text }
        override fun append(name: String, line: String) { m[name] = m[name].orEmpty() + line + "\n" }
    }

    class Voice : SpeechOutput {
        val spoken: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf<String>())
        override val engineName = "test"
        override suspend fun speak(text: String, rate: Float) { spoken += text }
        override fun stop() {}
    }

    /** The phone's position: [at] comes at once when it is asked for; [go] moves it. */
    class Gps(var allowed: Boolean = true, var at: LatLon? = clockTower) : LocationSource {
        override var permitted = allowed
        var asked = 0
        /** How old the position is that the phone hands over first (its last known one). */
        var age = 0L
        private var sink: ((Fix) -> Unit)? = null
        val on get() = sink != null
        val notes = mutableListOf<String?>()
        override suspend fun request(): Boolean { asked++; permitted = allowed; return allowed }
        override fun start(onFix: (Fix) -> Unit): String? { sink = onFix; at?.let { onFix(Fix(it, System.currentTimeMillis() - age, 6.0)) }; return null }
        override fun stop() { sink = null }
        override fun keepDriving(text: String?) { notes += text }
        /** The same for a screen: every position is given through [on] (the screen's own thread). */
        fun driveIn(r: Route, kmh: Double, from: Double, to: Double, on: (() -> Unit) -> Unit) {
            var d = from; clock = maxOf(clock, System.currentTimeMillis())
            while (d < to) { d += kmh / 3.6 * 2; clock += 2_000; val (p, b) = onRoute(r, minOf(d, r.meters)); on { go(p, clock, kmh / 3.6, b) } }
        }
        private var clock = 0L
        fun go(p: LatLon, timeMs: Long, speed: Double, bearing: Double) { at = p; sink?.invoke(Fix(p, timeMs, 5.0, speed, bearing)) }

        /** Drives along [r] at [kmh], one position a second; [each] after every one. */
        suspend fun drive(r: Route, kmh: Double, until: Double = r.meters, from: Double = 0.0, each: (Double) -> Unit = {}) {
            var t = System.currentTimeMillis(); var d = from
            while (d < until) { d += kmh / 3.6; t += 1_000; val (p, b) = onRoute(r, minOf(d, r.meters)); go(p, t, kmh / 3.6, b); each(d); kotlinx.coroutines.delay(3) }
        }
    }

    fun onRoute(r: Route, meters: Double): Pair<LatLon, Double> {
        var i = 0
        while (i < r.points - 2 && r.along[i + 1] < meters) i++
        val a = LatLon.e6(r.line[i * 2], r.line[i * 2 + 1]); val b = LatLon.e6(r.line[i * 2 + 2], r.line[i * 2 + 3])
        val k = ((meters - r.along[i]) / (r.along[i + 1] - r.along[i]).coerceAtLeast(0.01)).coerceIn(0.0, 1.0)
        return LatLon(a.lat + (b.lat - a.lat) * k, a.lon + (b.lon - a.lon) * k) to Geo.bearing(a, b)
    }

    class Phone(val gps: Gps?, val installed: Boolean = true, override val platform: Platform = Platform.ANDROID, private val opens: File? = null) : PlatformBridge {
        var fronts = 0
        var onFront: () -> Unit = {}
        override fun bringToFront() { fronts++; onFront() }
        val voice = Voice()
        val executed = mutableListOf<QuickCommand>()
        override val appVersion = "map-test"
        override fun deviceInfo() = DeviceInfo("test", 8.0, 1L shl 40)
        override val files: AppFiles = Files()
        override val location: LocationSource? get() = gps
        override fun openMapFile(path: String) = FileMapBytes(File(path))
        override val speechInput: SpeechInput? = null
        override val speechOutput: SpeechOutput = voice
        override val approver = object : Approver { override suspend fun confirm(title: String, subtitle: String) = ApprovalResult.Rejected("test") }
        override val downloader = object : Downloader {
            override val state: StateFlow<DownloadState> = MutableStateFlow(DownloadState.Unavailable)
            override fun refresh() {}
            override suspend fun download(item: LockedItem, onProgress: (DownloadProgress) -> Unit) = DownloadOutcome.Failed("yok")
            override fun cancel() {}
        }
        override val models = object : ModelStorage {
            override fun isInstalled(item: LockedItem) = installed && item.kind == "map"
            override fun pathOf(item: LockedItem) = (opens ?: file).path
            override fun commit(item: LockedItem, tempPath: String) {}
            override fun delete(item: LockedItem) {}
            override fun deleteTemp(tempPath: String) {}
            override fun importedUnverifiedFiles() = emptyList<String>()
            override fun keepUnverified(tempPath: String, fileName: String) {}
            override suspend fun pickAndImport(): ImportOutcome = ImportOutcome.Cancelled
        }
        override suspend fun execute(command: QuickCommand): String? { executed += command; return null }
    }
}
