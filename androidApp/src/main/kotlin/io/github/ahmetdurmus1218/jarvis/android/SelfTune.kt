package io.github.ahmetdurmus1218.jarvis.android

import io.github.ahmetdurmus1218.jarvis.core.assistant.SpeedSample
import io.github.ahmetdurmus1218.jarvis.core.llm.DeviceProfile
import io.github.ahmetdurmus1218.jarvis.core.llm.ExpertTuning
import io.github.ahmetdurmus1218.jarvis.ui.AppGraph
import io.github.ahmetdurmus1218.jarvis.ui.CoreMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext

/**
 * Rick tunes how its 26B runs on this phone (1.34): only with the user's permission, while charging and cool and left
 * alone for a while, and only settings that change no answer ([ExpertTuning]). A setting that turns out slow or fails
 * is taken back. With the permission off the program runs its own way.
 */
internal class SelfTune(private val app: JarvisApplication) {
    private var quiet = 0
    private var wired = false
    private var before: List<SpeedSample> = emptyList()

    suspend fun watch() {
        while (true) {
            delay(TICK_MS)
            val graph = app.graphIfMade() ?: continue
            runCatching { tick(graph) }.onFailure { android.util.Log.w("RickTune", "not tuned: ${it.message}") }
        }
    }

    private fun profile(graph: AppGraph) = DeviceProfile.decode(graph.files.read(DeviceProfile.FILE))

    private fun idle(graph: AppGraph) = graph.sharedController?.mode?.value.let { it == null || it == CoreMode.IDLE } &&
        graph.sharedController?.studio?.busy?.value != true && graph.sharedController?.workshop?.busy?.value != true

    private fun allowed(graph: AppGraph) = graph.settings.state.value.tuneOnCharge && graph.brains.forced == null && idle(graph) && app.bridge.deviceLoad().safeToTest

    private fun revert(graph: AppGraph) {
        val p = profile(graph) ?: return
        graph.files.write(DeviceProfile.FILE, p.copy(setting = null, reverted = true).encode())
    }

    private suspend fun tick(graph: AppGraph) {
        if (!wired) {
            wired = true
            app.llm.expertSetting = { profile(graph)?.setting.takeIf { graph.settings.state.value.tuneOnCharge } }
            app.llm.onBadExpertSetting = { revert(graph) }
            before = graph.assistant.speed.recent()
        }
        val item = app.llm.storageBrain(graph.registry) ?: return
        val now = profile(graph)
        if (now?.setting != null) {
            val since = graph.assistant.speed.recent().filter { s -> s.engine == item.id && before.none { it === s } }
            if (ExpertTuning.shouldRevert(now, since.mapNotNull { it.stats?.tokensPerSec }.reversed())) revert(graph)
        }
        // A few quiet minutes first, so that a trial does not start between two questions.
        quiet = if (allowed(graph)) quiet + 1 else 0
        if (quiet < QUIET_TICKS || now?.appVersion == app.bridge.appVersion) return
        quiet = 0
        if (!graph.measurement.tryLock()) return
        val runs = try {
            withContext(Dispatchers.Default) {
                if (!allowed(graph)) return@withContext null
                kotlinx.coroutines.coroutineScope {
                    val trial = async { app.llm.trialExpert(graph.registry) { allowed(graph) } }
                    while (!trial.isCompleted) {
                        delay(1000)
                        if (!allowed(graph)) { trial.cancel(); return@coroutineScope null }
                    }
                    trial.await()
                }
            }
        } finally { graph.measurement.unlock() } ?: return
        if (!allowed(graph)) return
        val made = ExpertTuning.choose(Runtime.getRuntime().availableProcessors(), runs, System.currentTimeMillis(), app.bridge.appVersion) ?: return
        before = graph.assistant.speed.recent()
        graph.files.write(DeviceProfile.FILE, made.encode())
    }

    private companion object {
        const val TICK_MS = 60_000L
        const val QUIET_TICKS = 5
    }
}
