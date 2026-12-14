package io.github.ahmetdurmus1218.jarvis.android

import android.app.Application
import io.github.ahmetdurmus1218.jarvis.ui.AppGraph
import io.github.ahmetdurmus1218.jarvis.ui.workshop.label
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class JarvisApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        ExitLog.install(this)
        // Rick out of sight for a while: the language model's memory goes back to the phone (D104).
        kotlinx.coroutines.MainScope().launch {
            BubbleService.appInFront.collectLatest { front ->
                if (!front) {
                    kotlinx.coroutines.delay(BACKGROUND_RELEASE_MS)
                    freeMemory("background")
                }
            }
        }
    }

    // The phone is short of memory: give back what Rick holds but does not use right now (D104), so that
    // Android need not close other things (a live wallpaper, the launcher) to make room.
    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level == TRIM_MEMORY_RUNNING_LOW || level == TRIM_MEMORY_RUNNING_CRITICAL || level >= TRIM_MEMORY_BACKGROUND) {
            freeMemory("trim $level")
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        freeMemory("low")
    }

    private fun freeMemory(why: String) {
        if (!llmLazy.isInitialized()) return
        // Freeing native memory can take a moment: not on the main thread.
        kotlin.concurrent.thread(name = "rick-free-memory") {
            val freed = llm.release()
            android.util.Log.i("RickMemory", "$why: language model ${if (freed) "released" else "kept (in use or not loaded)"}")
        }
    }

    val bridge: AndroidBridge by lazy { AndroidBridge(this) }
    private val llmLazy = lazy { AndroidLlm(this, bridge.models) }
    private val llm: AndroidLlm by llmLazy
    val graph: AppGraph by lazy {
        AppGraph(bridge, realEngine = { g -> llm.pick(g.registry, g.settings.state.value.llmId, g.settings.state.value.wideContext) }, appScope = kotlinx.coroutines.MainScope()).also { g ->
            // While a download runs, a picture is drawn (D92) or the workshop writes a program (D90), a
            // foreground notification (and, for drawing and programs, a CPU wake lock) keeps Rick from
            // being killed or frozen when the screen goes off. Creating the workshop also resumes jobs
            // cut off last time.
            kotlinx.coroutines.MainScope().launch {
                var was = Keep(false, false, false)
                kotlinx.coroutines.flow.combine(g.installer.busy, g.workshop.busy, g.studio.busy) { d, c, p -> Keep(d, c, p) }.collect { now ->
                    if (now != was) {
                        val codingDone = was.coding && !now.coding
                        val drawingDone = was.drawing && !now.drawing
                        was = now
                        DownloadKeeper.keep(this@JarvisApplication, now.downloading, now.coding, now.drawing)
                        if (codingDone) g.workshop.projects.value.firstOrNull()?.let { p ->
                            DownloadKeeper.workshopDone(this@JarvisApplication, "${p.title}: ${p.stage.label()}" + (if (p.summary.isNotBlank()) " · ${p.summary}" else ""))
                        }
                        // Only when Rick is out of sight: in front, the picture itself is the news.
                        if (drawingDone && !io.github.ahmetdurmus1218.jarvis.android.BubbleService.appInFront.value) {
                            DownloadKeeper.done(this@JarvisApplication, "Rick'in resmi bitti", "Açınca Stüdyo'da görürsünüz.")
                        }
                    }
                }
            }
        }
    }
}

/** How long Rick stays out of sight before its language model is released (D104). */
private const val BACKGROUND_RELEASE_MS = 5 * 60_000L

private data class Keep(val downloading: Boolean, val coding: Boolean, val drawing: Boolean)
