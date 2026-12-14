package io.github.ahmetdurmus1218.jarvis.android

import android.app.Application
import io.github.ahmetdurmus1218.jarvis.ui.AppGraph
import io.github.ahmetdurmus1218.jarvis.ui.workshop.label
import kotlinx.coroutines.launch

class JarvisApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        ExitLog.install(this)
    }

    val bridge: AndroidBridge by lazy { AndroidBridge(this) }
    private val llm: AndroidLlm by lazy { AndroidLlm(this, bridge.models) }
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

private data class Keep(val downloading: Boolean, val coding: Boolean, val drawing: Boolean)
