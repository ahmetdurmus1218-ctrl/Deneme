package io.github.ahmetdurmus1218.jarvis.desktop

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import io.github.ahmetdurmus1218.jarvis.desktop.llm.DesktopLlm
import io.github.ahmetdurmus1218.jarvis.ui.AppGraph
import io.github.ahmetdurmus1218.jarvis.ui.JarvisApp
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.input.pointer.pointerInput
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun main() {
    // D134: one Rick at a time, then end the helpers (brain, Wikipedia, picture, music) an earlier Rick left
    // running; the user found two llama-server copies holding the memory.
    if (!io.github.ahmetdurmus1218.jarvis.desktop.proc.ChildProcesses.holdSingleInstance(dataDir())) {
        runCatching {
            javax.swing.JOptionPane.showMessageDialog(
                null, "Rick zaten açık. Görev çubuğundan ya da saatin yanındaki Rick simgesinden açabilirsiniz.",
                "Rick", javax.swing.JOptionPane.INFORMATION_MESSAGE,
            )
        }
        return
    }
    runCatching {
        val dirs = io.github.ahmetdurmus1218.jarvis.desktop.proc.ChildProcesses.helperDirs(
            dataDir(), System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }?.let(::File),
            io.github.ahmetdurmus1218.jarvis.desktop.music.DesktopMusic.engineDir(),
        )
        val ended = io.github.ahmetdurmus1218.jarvis.desktop.proc.ChildProcesses.sweepOrphans(dirs)
        if (ended > 0) System.err.println("Rick: $ended leftover helper program(s) ended")
    }
    // ONNX Runtime's own onnxruntime.dll (1.32) is loaded before sherpa-onnx loads its older copy (1.28.2):
    // Windows then binds ONNX Runtime's Java bridge to the right one, and the newer one also serves sherpa (D109).
    runCatching { quietOnnx() }.onFailure { System.err.println("ONNX Runtime: ${it.message}") }
    val version = DesktopBridge::class.java.`package`?.implementationVersion ?: System.getProperty("jarvis.version") ?: "dev"
    val bridge = DesktopBridge(version)
    val llm = DesktopLlm(bridge.models, File(dataDir(), "bin"))
    // One conversation shared by the main window and the floating Rick.
    val graph = AppGraph(
        bridge, realEngine = { g ->
            llm.pick(g.registry, g.brains.engineChoice(), g.settings.state.value.wideContext, { g.brains.speeds.value.takeIf { g.settings.state.value.pcTrials } }, g.brains.autoId())
        },
        appScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main),
    )
    // The window is always "on screen" on a PC: hands-free standby may run whenever Rick is idle.
    graph.sharedController?.setAppVisible(true)
    // A game in front (D150): the brain leaves the graphics card to it.
    val games = io.github.ahmetdurmus1218.jarvis.desktop.hands.GameWatch { on -> javax.swing.SwingUtilities.invokeLater { graph.sharedController?.gameInFront(on) } }.start()
    // First start of the installed app: block Rick's programs in the Windows firewall (one UAC prompt).
    kotlin.concurrent.thread(isDaemon = true, name = "jarvis-firewall") { kotlinx.coroutines.runBlocking { runCatching { bridge.firstRunFirewall() } } }
    val fmt = SimpleDateFormat("d MMM yyyy HH:mm:ss", Locale.forLanguageTag("tr-TR"))
    application {
        val mainState = rememberWindowState(width = 480.dp, height = 860.dp)
        var mainWindow by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<java.awt.Window?>(null) }
        val floatingOn by DesktopFloating.running.collectAsState()
        if (floatingOn) {
            val controller = graph.sharedController
            if (controller != null) {
                Window(
                    onCloseRequest = { DesktopFloating.stop(); graph.settings.update { it.copy(bubble = false) } },
                    title = "Rick (ekranda)",
                    undecorated = true,
                    transparent = true,
                    alwaysOnTop = true,
                    resizable = false,
                    state = rememberWindowState(
                        width = 150.dp, height = 190.dp,
                        position = androidx.compose.ui.window.WindowPosition(androidx.compose.ui.Alignment.BottomEnd),
                    ),
                ) {
                    FloatingFace(controller) {
                        mainState.isMinimized = false
                        mainWindow?.toFront()
                    }
                }
            }
        }
        fun quit() {
            StayAwake.set(false)
            graph.bridge.speechOutput?.stop()
            llm.close()
            games.stop()
            bridge.closeHands()
            bridge.zim.close()
            exitApplication()
        }
        // Closing the window while the workshop writes a program (D90) or a picture is drawn (D92): Rick
        // goes to the tray and goes on; it says when the work is ready. Quitting from the tray stops it
        // (a program resumes next start; a picture is offered again in the Studio).
        var inTray by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
        // The big core flicked up (D95): the window goes to the tray and Rick goes on (it keeps listening there).
        if (java.awt.SystemTray.isSupported()) androidx.compose.runtime.SideEffect { bridge.toTray = { inTray = true } }
        val talkMode by (graph.sharedController?.mode ?: kotlinx.coroutines.flow.MutableStateFlow(io.github.ahmetdurmus1218.jarvis.ui.CoreMode.IDLE)).collectAsState()
        val coding by graph.workshop.busy.collectAsState()
        val drawing by graph.studio.busy.collectAsState()
        // Windows must not go to sleep in the middle (D92): only the system stays awake, the screen may go off.
        androidx.compose.runtime.LaunchedEffect(coding, drawing) { StayAwake.set(coding || drawing) }
        if (inTray) {
            val tray = androidx.compose.ui.window.rememberTrayState()
            var wasCoding by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(coding) }
            var wasDrawing by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(drawing) }
            androidx.compose.runtime.LaunchedEffect(coding, drawing) {
                val note = when {
                    wasCoding && !coding -> "Program hazır. Atölye'de açabilirsiniz."
                    wasDrawing && !drawing -> "Resim hazır. Stüdyo'da görebilirsiniz."
                    else -> null
                }
                wasCoding = coding
                wasDrawing = drawing
                note?.let { tray.sendNotification(androidx.compose.ui.window.Notification("Rick", it, androidx.compose.ui.window.Notification.Type.Info)) }
            }
            Tray(
                icon = TrayIcon,
                state = tray,
                tooltip = when {
                    coding -> "Rick program yazıyor"
                    drawing -> "Rick resim çiziyor"
                    talkMode == io.github.ahmetdurmus1218.jarvis.ui.CoreMode.LISTENING -> "Rick dinliyor"
                    talkMode == io.github.ahmetdurmus1218.jarvis.ui.CoreMode.THINKING -> "Rick düşünüyor"
                    talkMode == io.github.ahmetdurmus1218.jarvis.ui.CoreMode.SPEAKING -> "Rick konuşuyor"
                    else -> "Rick · “Rick, …” deyin ya da Konuş'a basın"
                },
                onAction = { inTray = false },
                menu = {
                    Item("Rick'i aç", onClick = { inTray = false })
                    graph.sharedController?.let { c ->
                        Item(if (talkMode == io.github.ahmetdurmus1218.jarvis.ui.CoreMode.LISTENING) "Dinlemeyi bitir" else "Konuş", onClick = { c.toggleListening() })
                        if (talkMode == io.github.ahmetdurmus1218.jarvis.ui.CoreMode.SPEAKING) Item("Sus", onClick = { c.stopSpeaking() })
                    }
                    Item("Çık", onClick = { quit() })
                },
            )
        }
        Window(
            onCloseRequest = { if (graph.workshop.busy.value || graph.studio.busy.value) inTray = true else quit() },
            visible = !inTray,
            title = "Rick",
            state = mainState,
        ) {
            androidx.compose.runtime.SideEffect { mainWindow = window }
            // D100: a file dropped on the window is given to Rick ("ne yapayım?").
            androidx.compose.runtime.DisposableEffect(window) {
                window.contentPane.dropTarget = object : java.awt.dnd.DropTarget() {
                    @Synchronized override fun drop(e: java.awt.dnd.DropTargetDropEvent) {
                        runCatching {
                            e.acceptDrop(java.awt.dnd.DnDConstants.ACTION_COPY)
                            val files = e.transferable.getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor) as? List<*>
                            (files?.firstOrNull() as? java.io.File)?.takeIf { it.isFile }?.let { f ->
                                graph.sharedController?.giveFile(DesktopFileWorks.given(f))
                            }
                            e.dropComplete(true)
                        }.onFailure { e.dropComplete(false) }
                    }
                }
                onDispose { window.contentPane.dropTarget = null }
            }
            JarvisApp(graph) { fmt.format(Date(it)) }
        }
    }
}

/** The face in the floating window: drag to move, click to talk, double-click for Rick's window. */
@androidx.compose.runtime.Composable
private fun androidx.compose.ui.window.FrameWindowScope.FloatingFace(controller: io.github.ahmetdurmus1218.jarvis.ui.JarvisController, openMain: () -> Unit) {
    val mode by controller.mode.collectAsState()
    val level by controller.level.collectAsState()
    val subtitle by controller.subtitle.collectAsState()
    WindowDraggableArea {
        androidx.compose.foundation.layout.Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
            io.github.ahmetdurmus1218.jarvis.ui.components.RickFace(
                mode, level,
                androidx.compose.ui.Modifier.pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { controller.toggleListening() },
                        onDoubleTap = { openMain() },
                    )
                },
                size = 130.dp,
            )
            if (mode == io.github.ahmetdurmus1218.jarvis.ui.CoreMode.SPEAKING && subtitle.isNotBlank()) {
                androidx.compose.material3.Text(
                    subtitle, maxLines = 2, fontSize = androidx.compose.ui.unit.TextUnit(11f, androidx.compose.ui.unit.TextUnitType.Sp),
                    color = io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisColors.Text,
                    modifier = androidx.compose.ui.Modifier
                        .background(io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisColors.Surface.copy(alpha = 0.9f), androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                        .padding(4.dp),
                )
            }
        }
    }
}

/** Rick in the tray: a red dot with a white light, like the core. */
private object TrayIcon : androidx.compose.ui.graphics.painter.Painter() {
    override val intrinsicSize = androidx.compose.ui.geometry.Size(256f, 256f)
    override fun androidx.compose.ui.graphics.drawscope.DrawScope.onDraw() {
        drawCircle(androidx.compose.ui.graphics.Color(0xFFEF2D38), radius = size.minDimension * 0.46f)
        drawCircle(androidx.compose.ui.graphics.Color.White, radius = size.minDimension * 0.16f)
    }
}
