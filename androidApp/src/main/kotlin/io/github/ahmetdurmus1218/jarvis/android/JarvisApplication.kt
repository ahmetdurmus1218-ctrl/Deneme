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
        // Rick out of sight for a while: the language model's memory goes back to the phone (D104). Back in
        // front: the model is loaded again at once, so the next question does not wait for it (D126).
        kotlinx.coroutines.MainScope().launch {
            BubbleService.appInFront.collectLatest { front ->
                if (front) {
                    hiddenSince = 0L
                    if (graphLazy.isInitialized()) kotlin.concurrent.thread(name = "rick-warm") {
                        runCatching { graph.sharedController?.getReady(force = true) ?: graph.engine.warmUp() }
                    }
                } else {
                    hiddenSince = android.os.SystemClock.uptimeMillis()
                    kotlinx.coroutines.delay(BACKGROUND_RELEASE_MS)
                    if (!BubbleService.running.value) freeMemory("background")
                }
            }
        }
    }

    /** When Rick's window left the screen (uptime ms); 0 while it is in front. */
    @Volatile private var hiddenSince = 0L

    /**
     * The phone is short of memory (D104, narrowed in D126). A phone that keeps most of its RAM full (other apps,
     * "extended RAM") sends these warnings all the time; releasing the model on each of them made every question
     * load 2–4 GB again, which is slow and makes the phone stutter. So: while Rick is on the screen the model is
     * kept (Android closes background apps before the one in front). Out of sight, it is given back when Android
     * asks for background memory and Rick has been away for a minute; the floating Rick keeps it unless memory
     * is critically low.
     */
    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Memory is getting short: the big model's speed-up is not started again for a while (D140). Nothing running
        // is stopped; the next question is answered the normal way.
        if (llmLazy.isInitialized() && level >= TRIM_MEMORY_RUNNING_LOW) llm.memoryShort()
        if (BubbleService.appInFront.value) {
            // On screen but the phone is about to close apps, Rick included (D128): give the model back if no question
            // needed it for a while. Never in the middle of a conversation.
            if (level >= TRIM_MEMORY_RUNNING_CRITICAL) freeMemory("trim $level (front, idle)", FRONT_IDLE_MS)
            return
        }
        val away = hiddenSince != 0L && android.os.SystemClock.uptimeMillis() - hiddenSince >= HIDDEN_BEFORE_TRIM_MS
        val critical = level >= TRIM_MEMORY_COMPLETE
        if (BubbleService.running.value) {
            if (critical) freeMemory("trim $level (floating)")
        } else if ((level >= TRIM_MEMORY_BACKGROUND && away) || critical) {
            freeMemory("trim $level")
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        if (!BubbleService.appInFront.value) freeMemory("low")
    }

    /**
     * Rick was closed (swiped away from recent apps, or its window finished): the language model leaves memory now,
     * not five minutes later, unless the floating Rick or Rick in the notification bar still talks. A job that was
     * just stopped may hold the model for a moment, so it is asked again a few times.
     */
    fun releaseOnClose(why: String) {
        if (!llmLazy.isInitialized() || BubbleService.running.value || PocketService.active) return
        kotlin.concurrent.thread(name = "rick-close-release") {
            repeat(CLOSE_RELEASE_TRIES) { n ->
                if (BubbleService.appInFront.value) return@thread
                if (llm.release(0)) { android.util.Log.i("RickMemory", "$why: language model released"); return@thread }
                if (n < CLOSE_RELEASE_TRIES - 1) Thread.sleep(500)
            }
            android.util.Log.i("RickMemory", "$why: language model kept (in use or not loaded)")
        }
    }

    private fun freeMemory(why: String, idleMs: Long = 30_000) {
        if (!llmLazy.isInitialized()) return
        // Freeing native memory can take a moment: not on the main thread.
        kotlin.concurrent.thread(name = "rick-free-memory") {
            val freed = llm.release(idleMs)
            android.util.Log.i("RickMemory", "$why: language model ${if (freed) "released" else "kept (in use or not loaded)"}")
        }
    }

    val bridge: AndroidBridge by lazy { AndroidBridge(this) }
    private val llmLazy = lazy { AndroidLlm(this, bridge.models) }
    internal val llm: AndroidLlm by llmLazy
    private val graphLazy = lazy {
        AppGraph(bridge, realEngine = { g -> llm.pick(g.registry, g.brains.engineChoice(), g.settings.state.value.wideContext, g.brains.autoId()) }, appScope = kotlinx.coroutines.MainScope()).also { g ->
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
    val graph: AppGraph by graphLazy
}

/** Tries (half a second apart) to release the model after Rick was closed. */
private const val CLOSE_RELEASE_TRIES = 10

/** How long Rick stays out of sight before its language model is released (D104). */
private const val BACKGROUND_RELEASE_MS = 5 * 60_000L

/** Out of sight at least this long before a memory warning releases the model (D126): a quick look elsewhere keeps it. */
private const val HIDDEN_BEFORE_TRIM_MS = 60_000L

/** On screen, critical memory frees the model only after this long without a question (D128). */
private const val FRONT_IDLE_MS = 120_000L

private data class Keep(val downloading: Boolean, val coding: Boolean, val drawing: Boolean)
