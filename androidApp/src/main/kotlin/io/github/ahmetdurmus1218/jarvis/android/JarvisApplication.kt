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
            // While a download runs or the workshop writes a program (D90), a foreground notification keeps
            // Rick from being killed or frozen. Creating the workshop also resumes jobs cut off last time.
            kotlinx.coroutines.MainScope().launch {
                var was = false to false
                kotlinx.coroutines.flow.combine(g.installer.busy, g.workshop.busy) { d, c -> d to c }.collect { now ->
                    if (now != was) {
                        val finished = was.second && !now.second
                        was = now
                        DownloadKeeper.keep(this@JarvisApplication, now.first, now.second)
                        if (finished) g.workshop.projects.value.firstOrNull()?.let { p ->
                            DownloadKeeper.workshopDone(this@JarvisApplication, "${p.title}: ${p.stage.label()}" + (if (p.summary.isNotBlank()) " · ${p.summary}" else ""))
                        }
                    }
                }
            }
        }
    }
}
