package io.github.ahmetdurmus1218.jarvis.ui.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ahmetdurmus1218.jarvis.core.studio.Studio
import io.github.ahmetdurmus1218.jarvis.core.studio.StudioScene
import io.github.ahmetdurmus1218.jarvis.ui.CoreMode
import io.github.ahmetdurmus1218.jarvis.ui.JarvisController
import io.github.ahmetdurmus1218.jarvis.ui.PlatformBridge
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisColors
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisUi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The kinds of drawing (D61). Since D87 the Studio has no section bar: one box draws any of them
 * (the core routes), and these only give the example ideas; [IMAGE] means "start from a photo".
 */
enum class StudioSection(val label: String, val placeholder: String, val examples: List<String>) {
    PICTURE("Resim", "Ne çizeyim? Ne derseniz çizerim…", listOf("Gün batımında sahilde koşan beyaz bir at", "Karlı dağlarda ahşap bir kulübe", "Uzayda süzülen bir astronot", "Yağmurlu gecede İstanbul sokakları", "Kedinin yağlı boya portresi", "Fütüristik bir şehir")),
    THREE_D("3D", "Ne çizeyim? (ör. güneş sistemi, DNA, ev…)", listOf("Güneş sistemini çiz", "DNA'yı 3D çiz", "Oksijen atomu çiz", "Su molekülünü göster", "Bir ev çiz", "3 kırmızı küp çiz")),
    DIAGRAM("Şema", "Adımları yazın: fikir -> taslak -> test", listOf("Fotosentezi şemayla anlat", "Su döngüsünü şemayla çiz", "fikir -> taslak -> test -> yayın")),
    CHART("Grafik", "Sayıları yazın: elma 3, armut 5 grafiği", listOf("elma 3, armut 5, muz 2,5 grafiği", "Pazartesi 12, Salı 18, Çarşamba 9 grafiği")),
    IMAGE("Görselden", "Ne olduğunu yazın (isteğe bağlı)", emptyList()),
    ;

    companion object {
        fun of(mode: String?): StudioSection = when (mode) {
            StudioScene.MODE_DIAGRAM -> DIAGRAM
            StudioScene.MODE_CHART -> CHART
            StudioScene.MODE_PICTURE, StudioScene.MODE_VIDEO -> PICTURE
            else -> THREE_D
        }
    }
}

/** The ideas on an empty Studio: pictures first where a picture model can be had, then one of every other kind. */
internal fun firstIdeas(pictures: Boolean): List<String> =
    (if (pictures) StudioSection.PICTURE.examples.take(3) else emptyList()) +
        listOf("Güneş sistemini çiz", "Su döngüsünü şemayla çiz", "elma 3, armut 5, muz 2,5 grafiği", "DNA'yı 3D çiz")

/** What to tweak once something is drawn. */
private fun editsFor(scene: StudioScene?): List<String> = when {
    scene == null -> emptyList()
    scene.mode == StudioScene.MODE_PICTURE -> listOf("Başka bir tane", "Gece olsun", "Yağlı boya yap", "Karakalem yap", "3D yap")
    scene.mode == StudioScene.MODE_VIDEO -> listOf("Başka bir tane")
    scene.mode != StudioScene.MODE_3D -> listOf("Arka planı beyaz yap")
    scene.objects.any { it.label == "Mars" } -> listOf("Mars'ı kırmızı yap", "Dünya'yı büyüt", "Ölçekli yap", "Etiketleri gizle", "Durdur")
    scene.objects.any { it.id == "cati" } -> listOf("Bahçeye havuz ekle", "Çatıyı mavi yap", "Gece yap", "Ağaç ekle")
    else -> listOf("Döndür", "Durdur", "Etiketleri gizle", "Gece yap", "Arka planı beyaz yap")
}

private fun Color.hex(): String {
    fun c(v: Float) = (v * 255).toInt().coerceIn(0, 255).toString(16).padStart(2, '0')
    return "#" + c(red) + c(green) + c(blue)
}

/**
 * The Studio tab (D61): say or type what to draw, or give a photo; the drawing is a 3D scene, a
 * diagram or a chart, drawn by the Three.js page (or the plain sketch where there is no WebView).
 */
@Composable
fun StudioScreen(
    controller: JarvisController, bridge: PlatformBridge, micAvailable: Boolean, initial: StudioSection? = null,
    /** Downloads the depth model (D65) when the phone has none yet. */
    installer: io.github.ahmetdurmus1218.jarvis.ui.ModelInstaller? = null,
    depthItems: List<io.github.ahmetdurmus1218.jarvis.core.models.LockedItem> = emptyList(),
    /** Downloads the picture model (D69) when the device has none yet. */
    /** The lock items to download for a picture model's group (and its offer's extra ids) on this device. */
    pictureItems: (io.github.ahmetdurmus1218.jarvis.ui.PictureModel) -> List<io.github.ahmetdurmus1218.jarvis.core.models.LockedItem> = { emptyList() },
    videoItems: List<io.github.ahmetdurmus1218.jarvis.core.models.LockedItem> = emptyList(),
) {
    val model = controller.studio ?: return
    val scene by model.scene.collectAsState()
    val busy by model.busy.collectAsState()
    val stage by model.stage.collectAsState()
    val stopping by model.stopping.collectAsState()
    val history by model.history.collectAsState()
    val mode by controller.mode.collectAsState()
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    // "Fotoğraftan" was asked for (the guide, D87): the photo button is lit until it is used.
    var photoAsked by remember(initial) { mutableStateOf(initial == StudioSection.IMAGE) }
    var input by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var proof by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var playhead by remember { mutableStateOf(StudioEvent.Playhead(0, false)) }
    var fps by remember { mutableStateOf<Int?>(null) }

    // What is said while the Studio is open goes to the drawing ("Mars'ı mavi yap").
    DisposableEffect(Unit) {
        controller.studioFocus = true
        onDispose { controller.studioFocus = false }
    }

    val surface = remember { bridge.studioSurface() }
    var noPage by remember { mutableStateOf(surface == null) }
    // The page is slow to come (a busy or old phone): the plain sketch meanwhile, and the 3D view as soon as it is ready.
    var late by remember { mutableStateOf(false) }
    val sketch = noPage || late
    DisposableEffect(surface) { onDispose { surface?.dispose() } }
    val accent = JarvisColors.Cyan
    val theme = """{"accent":"${accent.hex()}","bg":"${JarvisColors.Background.hex()}","text":"${JarvisColors.Text.hex()}","dim":"${JarvisColors.TextDim.hex()}","surface":"${JarvisColors.SurfaceHigh.hex()}"}"""
    LaunchedEffect(surface, theme) { surface?.theme(theme) }
    // A picture is shown by Compose itself (D69); the 3D page gets an empty canvas meanwhile.
    val flat = scene?.mode == StudioScene.MODE_PICTURE || scene?.mode == StudioScene.MODE_VIDEO
    LaunchedEffect(surface, scene) { surface?.load((scene?.takeIf { !flat } ?: StudioScene()).toJson()) }
    val pictureJpeg = remember(scene?.image) { scene?.image?.let { runCatching { decode64(it) }.getOrNull() } }
    val picture = remember(pictureJpeg) { pictureJpeg?.let { bridge.decodeBitmap(it) } }
    // D82: the picture as it forms (a rough look from the engine), while a long drawing runs.
    val previewJpeg by model.preview.collectAsState()
    val preview = remember(previewJpeg) { previewJpeg?.let { bridge.decodeBitmap(it) } }
    LaunchedEffect(surface) {
        val s = surface ?: return@LaunchedEffect
        var ready = false
        launch {
            s.events.collect { e ->
                when (e) {
                    is StudioEvent.Ready -> { ready = true; late = false }
                    is StudioEvent.Proof -> {
                        proof = bridge.decodeBitmap(e.bytes)
                        if (proof == null) message = "Afiş önizlemesi açılamadı."
                    }
                    is StudioEvent.Playhead -> playhead = e
                    is StudioEvent.Stats -> fps = e.fps
                    is StudioEvent.Png -> message = bridge.saveExport("rick-cizim-${stamp()}.png", "image/png", e.bytes)?.let { "Kaydedildi: $it" } ?: "Kaydedilemedi."
                    is StudioEvent.Glb -> message = bridge.saveExport("rick-model-${stamp()}.glb", "model/gltf-binary", e.bytes)?.let { "3D model kaydedildi: $it" } ?: "Kaydedilemedi."
                    is StudioEvent.Error -> when (e.message) {
                        "no-webview" -> noPage = true
                        // The phone's WebView draws nothing, or lost its GPU: the plain sketch instead of an empty box.
                        "webgl-blank", "webgl-lost" -> { noPage = true; message = "Bu telefonda 3D görünüm boş kaldı; basit görünüme geçtim." }
                        "glb-2d" -> message = "GLB yalnızca 3D çizimler için; şema ve grafik PNG olarak kaydedilir."
                        else -> message = "Çizimde hata: ${e.message.take(120)}"
                    }
                    is StudioEvent.Clip, is StudioEvent.Loaded -> {}
                }
            }
        }
        // The page has not answered yet: draw with the plain sketch instead of an empty box.
        delay(10_000)
        if (!ready) late = true
    }
    LaunchedEffect(message) { if (message != null) { delay(6_000); message = null } }

    // A command typed here (1.26.11): done as from the chat; its answer is shown here once it is ready.
    var asked by remember { mutableStateOf<Long?>(null) }
    val turns by controller.turns.collectAsState()
    LaunchedEffect(asked, turns) {
        val id = asked ?: return@LaunchedEffect
        controller.answerOf(id)?.let { message = it; asked = null }
    }

    fun send(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        // While a drawing is made only commands go through ("saat kaç"), as they would by voice.
        if (busy && !controller.studioCommand(t)) return
        asked = controller.studioTyped(t)
        if (asked != null) message = "Komut: sohbette yapıyorum…"
        input = ""
        focus.clearFocus()
    }

    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
    val room = maxHeight
    Column(Modifier.fillMaxSize().background(JarvisUi.page)) {
        // The canvas.
        Box(
            Modifier.weight(1f).fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 12.dp)
                .background(JarvisColors.Surface, RoundedCornerShape(20.dp)),
        ) {
            if (scene?.mode == StudioScene.MODE_VIDEO) {
                StudioVideo(scene!!, bridge, Modifier.fillMaxSize().padding(4.dp))
            } else if (scene?.mode == StudioScene.MODE_PICTURE) {
                if (picture != null) {
                    androidx.compose.foundation.Image(picture, scene?.prompt, Modifier.fillMaxSize().padding(4.dp), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
                } else {
                    Text("Bu resim bu cihazda açılamadı.", color = JarvisColors.TextDim, modifier = Modifier.align(Alignment.Center))
                }
            } else if (noPage || surface == null) {
                StudioSketch(scene, accent, JarvisColors.Text, JarvisColors.TextDim, JarvisColors.Background, Modifier.fillMaxSize())
            } else {
                // While it is late the page stays alive, tiny, under the sketch: taken away it could never get ready.
                surface.Content(if (late) Modifier.size(1.dp) else Modifier.fillMaxSize())
                if (late) StudioSketch(scene, accent, JarvisColors.Text, JarvisColors.TextDim, JarvisColors.Background, Modifier.fillMaxSize())
            }
            if (scene == null && !busy) {
                Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Ne çizelim?", color = JarvisColors.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (photoAsked) "Kâğıda çizdiğiniz bir şeyin ya da bir nesnenin fotoğrafını verin: aşağıdaki \"Fotoğraftan\" düğmesi." else "Bir resim, 3D model, şema ya da grafik: söyleyin ya da yazın. Fotoğraftan da çizebilirim.",
                        color = JarvisColors.TextDim, fontSize = 14.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
            }
            // Title, source and the tools over the canvas.
            scene?.let { sc ->
                Column(Modifier.align(Alignment.TopStart).padding(10.dp)) {
                    if (sc.title.isNotBlank()) Text(sc.title, color = JarvisColors.Text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    sc.source?.let { Text(it, color = if (it.contains("doğrulanmadı")) JarvisColors.Amber else JarvisColors.TextDim, fontSize = 11.sp) }
                    if (sketch && !flat) Text("basit görünüm", color = JarvisColors.TextDim, fontSize = 10.sp)
                }
            }
            Row(Modifier.align(Alignment.TopEnd).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ToolChip("↶", "Geri al", enabled = model.canUndo()) { model.undo() }
                if (scene?.mode == StudioScene.MODE_PICTURE) {
                    ToolChip("JPG", "Resmi kaydet", enabled = pictureJpeg != null) {
                        val bytes = pictureJpeg ?: return@ToolChip
                        scope.launch { message = bridge.saveExport("rick-resim-${stamp()}.jpg", "image/jpeg", bytes)?.let { "Kaydedildi: $it" } ?: "Kaydedilemedi." }
                    }
                } else if (scene?.mode == StudioScene.MODE_VIDEO) {
                    ToolChip("▼", "Videoyu kaydet") {
                        val sc = scene ?: return@ToolChip
                        scope.launch {
                            val frames = sc.frames.orEmpty().mapNotNull { runCatching { decode64(it) }.getOrNull() }
                            val size = frames.firstOrNull()?.let { bridge.decodeBitmap(it) }
                            val file = if (size == null) null else bridge.encodeVideo(frames, size.width, size.height, sc.fps.coerceAtLeast(1))
                            message = file?.let { (ext, mime, bytes) -> bridge.saveExport("rick-video-${stamp()}.$ext", mime, bytes) }?.let { "Kaydedildi: $it" } ?: "Kaydedilemedi."
                        }
                    }
                } else if (!sketch && surface != null) {
                    ToolChip("⟲", "Görünümü sıfırla") { surface.resetView() }
                    ToolChip("PNG", "Resim olarak kaydet", enabled = scene != null) { surface.exportPng() }
                    ToolChip("GLB", "3D model olarak kaydet", enabled = scene?.mode == StudioScene.MODE_3D) { surface.exportGlb() }
                }
                ToolChip("✕", "Temizle", enabled = scene != null) { model.clear() }
            }
            if (busy && preview != null) {
                androidx.compose.foundation.Image(
                    preview, "Çizilen resmin ilk hali", Modifier.fillMaxSize().padding(4.dp),
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit, alpha = 0.85f,
                )
            }
            if (busy) {
                Row(Modifier.align(Alignment.BottomCenter).padding(10.dp).background(JarvisColors.Surface.copy(alpha = 0.9f), RoundedCornerShape(50)).padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = accent)
                    Spacer(Modifier.width(8.dp))
                    Text(if (stopping) "Durduruyorum…" else stage ?: "Çiziyorum…", color = JarvisColors.Text, fontSize = 12.sp)
                    // A picture or a video can take minutes on a phone: it can always be stopped (D82).
                    if (stage != null && !stopping) {
                        Spacer(Modifier.width(4.dp))
                        TextButton(onClick = { model.stop() }) { Text("Durdur", color = JarvisColors.Amber, fontSize = 12.sp) }
                    }
                }
            }
            fps?.takeIf { !sketch && !flat }?.let { Text("$it fps", color = JarvisColors.TextDim, fontSize = 10.sp, modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)) }
        }
        // Everything between the canvas and the text box scrolls in at most a third of the screen: with the
        // phone's keyboard open the offers used to push "Çiz" and "Fotoğraftan" off the screen.
        Column(Modifier.fillMaxWidth().heightIn(max = room * 0.36f).verticalScroll(rememberScrollState())) {
        // Rick's last word on the drawing, or a message.
        val last = history.lastOrNull()
        (message ?: last?.let { e -> e.said + when (e.how) { Studio.How.TEMPLATE -> " · hazır çizim"; Studio.How.EDIT -> " · hızlı düzenleme"; Studio.How.MODEL -> " · dil modeli"; Studio.How.TRACE -> " · modelsiz"; Studio.How.DEPTH -> " · derinlik modeli"; Studio.How.PICTURE -> " · resim modeli"; Studio.How.NONE -> "" } + (if (e.ms > 0) " · ${e.ms} ms" else "") })?.let {
            Text(it, color = if (message != null) JarvisColors.Amber else JarvisColors.TextDim, fontSize = 12.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        }
        // A drawing cut off last time (Rick was closed while it ran, D92): offered, never redone by itself.
        val interrupted by model.interrupted.collectAsState()
        interrupted?.takeIf { !busy }?.let { req ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
                    .background(JarvisColors.Surface, RoundedCornerShape(10.dp)).padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Yarım kalan çizim: \"$req\"", color = JarvisColors.Amber, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                TextButton(onClick = { model.dismissInterrupted(); controller.studioDraw(req, openStudio = false) }) { Text("Yeniden çiz", fontSize = 12.sp) }
                TextButton(onClick = { model.dismissInterrupted() }) { Text("Kapat", color = JarvisColors.TextDim, fontSize = 12.sp) }
            }
        }
        // Ideas: what to draw (a few of every kind), or what to change in this drawing.
        val ideas = if (scene != null) editsFor(scene) else firstIdeas(bridge.pictures != null)
        val product = scene?.takeIf { it.mode == StudioScene.MODE_3D && it.packagePrint != null && it.spin > 0 }
        if (product != null && surface != null && !sketch && !busy) {
            ProductControls(product, playhead, surface, bridge, { message = it }, model::select)
            proof?.let { image ->
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = { proof = null },
                    title = { Text("Afiş seç") },
                    text = {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            androidx.compose.foundation.Image(image, "Dört renk seçeneği", Modifier.fillMaxWidth().heightIn(max = 320.dp))
                            for (pair in productColors.chunked(2)) {
                                Row(Modifier.fillMaxWidth()) {
                                    for ((name, color) in pair) {
                                        TextButton(modifier = Modifier.weight(1f), onClick = {
                                            proof = null
                                            surface.poster(listOf(color))
                                        }) { Text(name) }
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = { TextButton(onClick = { proof = null }) { Text("Kapat") } },
                    dismissButton = { Text("Seçilen renk PNG olarak kaydedilir.", fontSize = 12.sp) },
                )
            }
        } else if (ideas.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (scene == null) ToolChip("Ürün vitrini", "Dönen ürün kutusu hazırla", enabled = !busy) {
                    model.select(io.github.ahmetdurmus1218.jarvis.core.studio.StudioTemplates.product())
                }
                ideas.forEach { idea ->
                    Text(
                        idea, color = JarvisColors.Text, fontSize = 13.sp,
                        modifier = Modifier.background(JarvisColors.SurfaceHigh, RoundedCornerShape(50))
                            .clickable(enabled = !busy) { send(idea) }.padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }
        }
        // A picture's quality and the models to download, only where a picture is (or can be) drawn.
        val pictureTime = scene == null || flat
        if (pictureTime) bridge.pictures?.takeIf { it.quickChoice }?.let { p -> QuickChoice(p, enabled = !busy) }
        if (pictureTime) bridge.pictures?.let { p -> if (installer != null) PictureOffer(p, installer, pictureItems) }
        if (pictureTime) bridge.videos?.let { v -> if (installer != null) VideoOffer(v, installer, videoItems) }
        // From a photo: the photo button (and the screen on the PC); the depth model once photos are used.
        val fromPhoto = photoAsked || history.lastOrNull()?.how.let { it == Studio.How.TRACE || it == Studio.How.DEPTH }
        if (fromPhoto) bridge.depth?.let { depth -> if (installer != null) DepthOffer(depth, installer, depthItems) }
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val pick: () -> Unit = {
                scope.launch { bridge.pickImageJpeg()?.let { photoAsked = false; controller.studioFromImage(it, input.trim()); input = "" } }
            }
            if (photoAsked) Button(enabled = !busy, onClick = pick) { Text("🖼 Fotoğraftan") }
            else OutlinedButton(enabled = !busy, onClick = pick) { Text("🖼 Fotoğraftan") }
            if (bridge.platform == io.github.ahmetdurmus1218.jarvis.core.models.Platform.DESKTOP) {
                OutlinedButton(enabled = !busy, onClick = {
                    scope.launch { bridge.screenshotJpeg()?.let { photoAsked = false; controller.studioFromImage(it, input.trim()); input = "" } }
                }) { Text("🖥 Ekrandan") }
            }
        }
        }
        // The box: type, or press the microphone and say it. Always on screen.
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = input, onValueChange = { input = it }, singleLine = true,
                placeholder = { Text(if (photoAsked) "Ne olduğunu yazın (isteğe bağlı)" else "Ne çizeyim?", fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send(input) }),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.weight(1f).semantics { contentDescription = "Stüdyo isteği" },
            )
            if (micAvailable) {
                val listening = mode == CoreMode.LISTENING
                // Rick's core, small at the bottom while drawing (D94): a tap and you talk to it.
                val coreLevel by controller.level.collectAsState()
                Box(
                    // Not clipped: the particles may reach a little past the button, as the core's glow does.
                    Modifier.size(60.dp)
                        .background(if (listening) accent.copy(alpha = 0.18f) else Color.Transparent, RoundedCornerShape(50))
                        .clickable { controller.toggleListening() }.semantics { contentDescription = "Stüdyo mikrofonu" },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.wrapContentSize(unbounded = true), contentAlignment = Alignment.Center) {
                        // The same core as in the chat: the particles, or the ring HUD where that is chosen.
                        if (io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisUi.face) {
                            io.github.ahmetdurmus1218.jarvis.ui.components.RickFace(mode, coreLevel, Modifier, size = 100.dp)
                        } else {
                            io.github.ahmetdurmus1218.jarvis.ui.components.HudCore(mode, coreLevel, Modifier, size = 76.dp)
                        }
                    }
                }
            }
            Button(enabled = !busy && input.isNotBlank(), onClick = { send(input) }) { Text("Çiz") }
        }
    }
    }
}

private val productColors = listOf("Ladin" to "#16534B", "Tarçın" to "#8C3726", "Mor" to "#42365F", "Lacivert" to "#163657")

@Composable
private fun ProductControls(
    scene: StudioScene, head: StudioEvent.Playhead, surface: StudioSurface, bridge: PlatformBridge, notify: (String) -> Unit, select: (StudioScene) -> Unit,
) {
    val label = scene.packagePrint ?: return
    var editing by remember(scene) { mutableStateOf(false) }
    var dragged by remember(scene) { mutableStateOf<Float?>(null) }
    val position = dragged ?: head.permille.toFloat()
    val seconds = kotlin.math.round(60.0 / scene.spin).toInt()
    val scope = rememberCoroutineScope()
    var export by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var progress by remember { mutableStateOf(0) }
    DisposableEffect(scene) { onDispose { export?.cancel() } }
    if (export != null) {
        ToolChip("Video %$progress · Durdur", "Video oluşturmayı durdur") { export?.cancel() }
        return
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        ToolChip(if (head.playing) "Duraklat" else "Oynat", "Ürün dönüşünü oynat veya duraklat") {
            surface.seek(if (!head.playing && head.permille == 1000) 0 else head.permille, !head.playing)
        }
        androidx.compose.material3.Slider(
            value = position, valueRange = 0f..1000f, modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
            onValueChange = { dragged = it; surface.seek(it.toInt(), false) },
            onValueChangeFinished = { dragged = null },
        )
        Text("${(position * seconds / 1000).toInt()} / $seconds sn", color = JarvisColors.Text, fontSize = 12.sp)
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        ToolChip("MP4", "Bir tam tur video kaydet", enabled = seconds in 6..15) {
            export = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
                val frames = ArrayList<ByteArray>()
                progress = 0
                surface.seek(head.permille, false)
                try {
                    val fps = 24
                    val count = seconds * fps
                    var bytes = 0
                    for (i in 0 until count) {
                        val f = surface.clipFrame(i.toDouble() / (count - 1))
                            ?: error("Kare alınamadı")
                        bytes += f.size
                        check(bytes < 48 * 1024 * 1024)
                        frames.add(f)
                        progress = (i+1) * 95 / count
                    }
                    val file = bridge.encodeVideo(frames, 640, 640, fps)
                    if (file == null || file.first != "mp4") notify("MP4 kodlayıcısı açılamadı. PC’de Modeller’den FFmpeg’i kontrol edin.")
                    else notify(bridge.saveExport("Rick-vitrin.mp4", "video/mp4", file.third)?.let { "Video kaydedildi · $it" } ?: "Kaydedilemedi.")
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { notify("Video tamamlanamadı. Daha kısa bir süre deneyin.") }
                finally {
                    surface.seek(head.permille, head.playing)
                    export = null
                }
            }
            export?.start()
        }
        for ((kind, title) in listOf("logo" to "Logo", "photo" to "Ürün fotoğrafı", "bg" to "Arka plan")) {
            ToolChip(title, "Bu oturumda $title seç") {
                scope.launch { bridge.pickImageJpeg()?.let { surface.art(kind, it) } }
            }
        }
        ToolChip("Görselleri kaldır", "Vitrin görsellerini sıfırla") { surface.art("clear", byteArrayOf()) }
        ToolChip("4 afiş", "Dört afiş rengini karşılaştır") { surface.poster(productColors.map { it.second }) }
        ToolChip("Etiket", "Ürün adı ve fiyatı düzenle") { editing = true }
        for ((name, color) in productColors) {
            ToolChip(name, "Kutuyu $name rengine boya") {
                select(scene.copy(objects = scene.objects.map { if (it.id == "product-box") it.copy(color = color) else it }))
            }
        }
        for (length in listOf(6, 10, 15)) {
            ToolChip("$length sn", "Bir tur $length saniye") { select(scene.copy(spin = 60.0 / length, animate = true)) }
        }
    }
    if (editing) {
        var name by remember { mutableStateOf(label.name) }
        var line by remember { mutableStateOf(label.line) }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { editing = false }, title = { Text("Kutu etiketi") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { if (it.length <= 24) name = it },
                        singleLine = true, label = { Text("Ürün adı") })
                    OutlinedTextField(value = line, onValueChange = { if (it.length <= 32) line = it },
                        singleLine = true, label = { Text("Açıklama veya fiyat") })
                }
            },
            confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = {
                editing = false
                select(scene.copy(packagePrint = StudioScene.PackagePrint(name.trim(), line.trim())))
            }) { Text("Uygula") } },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("İptal") } },
        )
    }
}

/** Photo → real 3D needs the depth model (D65): offered once, downloaded in the background through the Kapı. */
@Composable
private fun DepthOffer(depth: io.github.ahmetdurmus1218.jarvis.ui.DepthEstimator, installer: io.github.ahmetdurmus1218.jarvis.ui.ModelInstaller, items: List<io.github.ahmetdurmus1218.jarvis.core.models.LockedItem>) {
    if (items.isEmpty()) return
    val queued by installer.queued.collectAsState()
    val busy = items.any { it.id in queued }
    // Checked again whenever a download starts or ends.
    val ready = remember(queued) { depth.ready() }
    if (ready) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)) {
        Text(
            "Fotoğraflar için en iyisi: derinlik modeli (Depth Anything 3). Fotoğraftaki her noktanın uzaklığını bulur; fotoğraf gerçek 3D olur, öndeki şey arka plandan ayrılır. Telefonda çalışır, fotoğraf dışarı çıkmaz.",
            color = JarvisColors.TextDim, fontSize = 12.sp,
        )
        OutlinedButton(enabled = !busy, onClick = {
            installer.installInBackground(items, "Stüdyo: fotoğraftan 3D için derinlik modeli (Depth Anything 3 Small). Fotoğraflar telefondan çıkmaz.")
        }) { Text(if (busy) "İndiriliyor…" else "Derinlik modelini indir (${io.github.ahmetdurmus1218.jarvis.core.models.formatBytes(items.sumOf { it.size })})", color = JarvisColors.Cyan) }
    }
}

/**
 * Words → a real picture needs a picture model (D69): offered on the "Resim" section, downloaded through the Kapı.
 * Every model better than the best one installed is offered (D80): Z-Image-Turbo first, SD-Turbo as the quick one.
 */
@Composable
private fun PictureOffer(
    pictures: io.github.ahmetdurmus1218.jarvis.ui.PictureModel,
    installer: io.github.ahmetdurmus1218.jarvis.ui.ModelInstaller,
    itemsOf: (io.github.ahmetdurmus1218.jarvis.ui.PictureModel) -> List<io.github.ahmetdurmus1218.jarvis.core.models.LockedItem>,
) {
    val queued by installer.queued.collectAsState()
    // Checked again whenever a download starts or ends.
    val offers = remember(queued) { picturesToOffer(pictures.choices) }
    for (choice in offers) {
        val offer = choice.offer ?: continue
        val items = itemsOf(choice)
        if (items.isEmpty()) continue
        val busy = items.any { it.id in queued }
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)) {
            Text(offer.text, color = JarvisColors.TextDim, fontSize = 12.sp)
            OutlinedButton(enabled = !busy, onClick = { installer.installInBackground(items, offer.reason) }) {
                Text(if (busy) "İndiriliyor…" else "${offer.button} (${io.github.ahmetdurmus1218.jarvis.core.models.formatBytes(items.sumOf { it.size })})", color = JarvisColors.Cyan)
            }
        }
    }
}

/** The picture models worth offering: those with an offer that are better (earlier) than the best one ready. */
internal fun picturesToOffer(choices: List<io.github.ahmetdurmus1218.jarvis.ui.PictureModel>): List<io.github.ahmetdurmus1218.jarvis.ui.PictureModel> {
    val best = choices.indexOfFirst { runCatching { it.ready() }.getOrDefault(false) }
    return (if (best < 0) choices else choices.take(best)).filter { it.offer != null }
}

/** Words → a short clip needs the video model (D76), offered under the picture model. */
@Composable
private fun VideoOffer(videos: io.github.ahmetdurmus1218.jarvis.ui.VideoModel, installer: io.github.ahmetdurmus1218.jarvis.ui.ModelInstaller, items: List<io.github.ahmetdurmus1218.jarvis.core.models.LockedItem>) {
    if (items.isEmpty()) return
    val queued by installer.queued.collectAsState()
    val busy = items.any { it.id in queued }
    val ready = remember(queued) { videos.ready() }
    if (ready) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)) {
        Text(
            "Sözden kısa video için video modeli gerekiyor (Self-Forcing, Wan 2.1 tabanlı). Cihazda çalışır, istekleriniz dışarı çıkmaz. Telefonda bir saniyelik video birkaç dakika, PC'de ekran kartıyla daha kısa sürer.",
            color = JarvisColors.TextDim, fontSize = 12.sp,
        )
        OutlinedButton(enabled = !busy, onClick = {
            installer.installInBackground(items, "Stüdyo: sözden video için video modeli. İstekleriniz ve videolar cihazdan çıkmaz.")
        }) { Text(if (busy) "İndiriliyor…" else "Video modelini indir (${io.github.ahmetdurmus1218.jarvis.core.models.formatBytes(items.sumOf { it.size })})", color = JarvisColors.Cyan) }
    }
}

@OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
private fun decode64(s: String): ByteArray = kotlin.io.encoding.Base64.decode(s)

@Composable
private fun ToolChip(label: String, description: String, enabled: Boolean = true, onClick: () -> Unit) {
    Text(
        label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
        color = if (enabled) JarvisColors.Text else JarvisColors.TextDim.copy(alpha = 0.5f),
        modifier = Modifier.background(JarvisColors.Surface.copy(alpha = 0.85f), RoundedCornerShape(8.dp))
            .border(1.dp, JarvisColors.GlassBorder, RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick).semantics { contentDescription = description }
            .padding(horizontal = 9.dp, vertical = 6.dp),
    )
}

private fun stamp(): String {
    val n = io.github.ahmetdurmus1218.jarvis.core.time.NowProvider.System.now()
    return n.epochMillis.toString()
}


/** A clip the video model made (D76), played in a loop from its JPEG frames; tap to pause. */
@Composable
private fun StudioVideo(scene: StudioScene, bridge: PlatformBridge, modifier: Modifier) = ClipView(scene, bridge::decodeBitmap, modifier)

/** A clip from its JPEG frames, in a loop; tap to pause. Also in the chat (D102). */
@Composable
internal fun ClipView(
    scene: StudioScene,
    decode: (ByteArray) -> androidx.compose.ui.graphics.ImageBitmap?,
    modifier: Modifier,
    autoPlay: Boolean = true,
) {
    val frames = scene.frames.orEmpty()
    var index by remember(frames) { mutableStateOf(0) }
    var playing by remember(frames) { mutableStateOf(autoPlay && frames.size > 1) }
    var f by remember(frames) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var failed by remember(frames) { mutableStateOf(false) }
    LaunchedEffect(frames, playing) {
        val step = 1000L / scene.fps.coerceIn(1, 60)
        while (frames.isNotEmpty()) {
            val start = kotlin.time.TimeSource.Monotonic.markNow()
            val next = if (playing && f != null) (index + 1) % frames.size else index
            val bitmap = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                runCatching { decode(decode64(frames[next])) }.getOrNull()
            }
            failed = bitmap == null
            if (bitmap == null) break
            f = bitmap
            index = next
            if (!playing) break
            delay((step - start.elapsedNow().inWholeMilliseconds).coerceAtLeast(1))
        }
    }
    Box(modifier.clickable(enabled = frames.size > 1) { playing = !playing }) {
        val current = f
        if (current != null) {
            androidx.compose.foundation.Image(current, scene.prompt, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
        } else {
            Text(if (failed) "Bu video bu cihazda açılamadı." else "Önizleme hazırlanıyor…", color = JarvisColors.TextDim, modifier = Modifier.align(Alignment.Center))
        }
        Text(
            (if (playing) "Ⅱ Duraklat  " else "▶ Oynat  ") + "${index + 1}/${frames.size} · ${scene.fps} kare/sn",
            color = JarvisColors.Text, fontSize = 12.sp,
            modifier = Modifier.align(Alignment.BottomStart).padding(8.dp)
                .background(JarvisColors.Surface.copy(alpha = 0.9f), RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

/**
 * D82: the best model (Z-Image) takes minutes on a phone, the quick one (SD-Turbo) about half a minute.
 * With both installed the user picks; the choice holds until the app closes.
 */
@Composable
private fun QuickChoice(pictures: io.github.ahmetdurmus1218.jarvis.ui.PictureModel, enabled: Boolean) {
    var quick by remember { mutableStateOf(pictures.quick) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Resim:", color = JarvisColors.TextDim, fontSize = 12.sp)
        listOf(false to "✨ En iyi (birkaç dk)", true to "⚡ Hızlı (~30 sn)").forEach { (q, label) ->
            val on = quick == q
            Text(
                label, color = if (on) JarvisColors.Background else JarvisColors.Text, fontSize = 12.sp,
                modifier = Modifier.background(if (on) JarvisColors.Cyan else JarvisColors.SurfaceHigh, RoundedCornerShape(50))
                    .border(1.dp, JarvisColors.GlassBorder, RoundedCornerShape(50))
                    .clickable(enabled = enabled) { quick = q; pictures.quick = q }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            )
        }
    }
}
