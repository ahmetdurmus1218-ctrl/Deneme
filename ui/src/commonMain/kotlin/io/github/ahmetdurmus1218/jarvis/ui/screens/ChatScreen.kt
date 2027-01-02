package io.github.ahmetdurmus1218.jarvis.ui.screens

import io.github.ahmetdurmus1218.jarvis.core.workshop.Stage
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.formatBytes
import io.github.ahmetdurmus1218.jarvis.ui.CoreMode
import io.github.ahmetdurmus1218.jarvis.ui.ItemStatus
import io.github.ahmetdurmus1218.jarvis.ui.ModelInstaller
import io.github.ahmetdurmus1218.jarvis.ui.JarvisController
import io.github.ahmetdurmus1218.jarvis.ui.Turn
import io.github.ahmetdurmus1218.jarvis.ui.components.HudCore
import io.github.ahmetdurmus1218.jarvis.ui.components.SceneCard
import io.github.ahmetdurmus1218.jarvis.ui.components.SourceChips
import io.github.ahmetdurmus1218.jarvis.ui.fx.AnswerStage
import io.github.ahmetdurmus1218.jarvis.ui.fx.BornCard
import io.github.ahmetdurmus1218.jarvis.ui.fx.moving
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisColors
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import io.github.ahmetdurmus1218.jarvis.core.studio.StudioScene
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import io.github.ahmetdurmus1218.jarvis.ui.components.RickIcon
import io.github.ahmetdurmus1218.jarvis.ui.components.RickIconView
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalDensity
import io.github.ahmetdurmus1218.jarvis.core.AssistantName
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import io.github.ahmetdurmus1218.jarvis.core.time.NowProvider
import io.github.ahmetdurmus1218.jarvis.ui.components.accent
import io.github.ahmetdurmus1218.jarvis.ui.components.hudBackground
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu

/** Rick's own speech model, offered in the chat when the phone's recognizer cannot do Turkish. */
class SpeechModelOffer(
    val items: List<LockedItem>,
    val installer: ModelInstaller,
    /** What the download is ("Whisper", "Ses"), shown while it runs. */
    val what: String = "Whisper",
    val reason: String = "Mikrofon: ${AssistantName.SHORT}'in kendi Türkçe ses tanıması (Whisper small). Kurulduktan sonra ses tanıma tamamen internetsiz çalışır.",
    val button: String = "${AssistantName.SHORT}'in ses tanımasını indir",
)

/** Ways to show Rick something: the live camera (phone) or a screenshot / image file (PC). */
class VisionActions(
    val openCamera: (() -> Unit)?,
    val screenshot: suspend () -> ByteArray?,
    val pickImage: suspend () -> ByteArray?,
    val desktop: Boolean,
    /** "Ekrana bak" works here (the PC's screenshot, the phone's per-use screen share, D115). */
    val seesScreen: Boolean = desktop,
    /** A video or sound file to ask about (D81); null where the device cannot read one. */
    val pickMedia: (suspend () -> io.github.ahmetdurmus1218.jarvis.core.media.MediaClip?)? = null,
)

@Composable
fun ChatScreen(
    controller: JarvisController,
    engineLabel: String,
    micAvailable: Boolean,
    speechModel: SpeechModelOffer? = null,
    vision: VisionActions? = null,
    /** The assistant's own voice (Piper), offered when an answer could not be heard. */
    voiceModel: SpeechModelOffer? = null,
    /** The language model, offered while none is installed. */
    brainModel: SpeechModelOffer? = null,
    /** The ☰ menu: Ev, Kitaplık, Yapılacaklar, Brifing… */
    menu: List<Pair<String, () -> Unit>> = emptyList(),
    /** The always-visible 🆘 button (emergency numbers and first steps). */
    onEmergency: (() -> Unit)? = null,
    /** The ＋ button next to the text box (D87): every tool in one sheet. Replaces 🆘, 📷 and ☰. */
    onTools: (() -> Unit)? = null,
    /** ☰ at the top left (D103): the chats, the Studio and Ayarlar; null where the menu is always shown (PC). */
    onMenu: (() -> Unit)? = null,
    /** Where ☰ is, for the guide's "Yerini göster". */
    onMenuBounds: (androidx.compose.ui.geometry.Rect) -> Unit = {},
    /** A model a request asked for (the voice model, D109). */
    wantedModel: SpeechModelOffer? = null,
) {
    val turns by controller.turns.collectAsState()
    val mode by controller.mode.collectAsState()
    val preparing by controller.preparing.collectAsState()
    val level by controller.level.collectAsState()
    val subtitle by controller.subtitle.collectAsState()
    val partial by controller.partialTranscript.collectAsState()
    val settings by controller.settings.state.collectAsState()
    val voiceMissing by controller.voiceMissing.collectAsState()
    var input by remember { mutableStateOf("") }
    val typing by controller.typing.collectAsState()
    // D94: spoken, the big core; typed or drawn (or while typing), a message list with the core small at the bottom.
    // D95: the core pulled up stays big while typing (settings.coreBig) until it is pulled down again.
    // D102: a picture or a clip that is ready brings the list up even when the core was pulled up to stay big.
    val reveal by controller.reveal.collectAsState()
    val compact = typing && (!settings.coreBig || reveal) && mode != CoreMode.LISTENING
    val accent by animateColorAsState(mode.accent(), tween(600))
    val focus = LocalFocusManager.current

    val standbyOn by controller.standby.collectAsState()
    androidx.compose.runtime.CompositionLocalProvider(
        LocalFileActions provides FileActions(choose = { controller.setTyping(true); controller.send(it) }, show = controller::showMade),
    ) {
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().hudBackground(accent)) {
        StatusBar(
            // The sidebar already shows the menu on a wide window.
            onMenu = onMenu.takeUnless { io.github.ahmetdurmus1218.jarvis.ui.components.LocalSidebar.current },
            onMenuBounds = onMenuBounds,
            mode = mode,
            preparing = preparing,
            compact = compact,
            onView = if (turns.isEmpty() && !compact) null else ({ controller.setCoreBig(compact) }),
            // Continuous listening has its own on/off button, always in sight (null: no microphone here).
            handsFree = if (micAvailable) settings.handsFree else null,
            listening = standbyOn && mode == CoreMode.IDLE,
            onHandsFree = { controller.setHandsFree(!settings.handsFree) },
        )
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val last = turns.lastOrNull()
            // The core fills the screen while talking (v1.20.1); typed, it shrinks into its place under the
            // messages and stays there, alive and tappable: a tap listens, and the big core comes back.
            val room = minOf(maxWidth, maxHeight)
            val big = if (last == null) (room * 1.3f).coerceAtLeast(260.dp) else (room * 1.1f).coerceAtLeast(240.dp)
            val coreSize by animateDpAsState(if (compact) DOCK_CORE else big, tween(550))
            val drop by animateDpAsState(if (compact) (maxHeight - DOCK) / 2 else 0.dp, tween(550))
            val dim by animateFloatAsState(if (!compact && last != null && mode == CoreMode.IDLE) 0.45f else 1f, tween(600))
            // D95: the core follows the finger. Big: down makes it small, up puts Rick in the notification
            // bar (or the tray). Small: up makes it big. Let go before the line and it springs back.
            val density = LocalDensity.current
            val line = with(density) { PULL_LINE.toPx() }
            var pull by remember { mutableStateOf(0f) }
            var held by remember { mutableStateOf(false) }
            val shown by animateFloatAsState(pull, if (held) androidx.compose.animation.core.snap() else androidx.compose.animation.core.spring())
            val pocket = if (controller.canPocket) controller else null
            val onPull: (Float) -> Unit = { dy ->
                held = true
                pull = when {
                    compact -> dy.coerceIn(-line * 2.5f, 0f)
                    pocket == null -> dy.coerceIn(0f, line * 2.5f)
                    else -> dy.coerceIn(-line * 2.5f, line * 2.5f)
                }
            }
            val onRelease: (Float) -> Unit = { dy ->
                held = false
                pull = 0f
                when {
                    compact && dy < -line -> controller.setCoreBig(true)
                    !compact && dy > line -> controller.setCoreBig(false)
                    !compact && dy < -line && pocket != null -> pocket.toPocket()
                }
            }
            Box(
                Modifier.fillMaxSize().clipToBounds().graphicsLayer { alpha = dim }.wrapContentSize(unbounded = true),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.offset(y = drop).graphicsLayer {
                        translationY = if (compact) shown else shown * 0.6f
                        val k = if (compact) 1f + (-shown / line) * 0.25f else 1f - kotlin.math.abs(shown) / (line * 6f)
                        scaleX = k; scaleY = k
                    },
                ) {
                    if (io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisUi.face) {
                        io.github.ahmetdurmus1218.jarvis.ui.components.RickFace(mode, level, Modifier, size = coreSize)
                    } else {
                        HudCore(mode, level, Modifier, size = coreSize)
                    }
                }
            }
            androidx.compose.animation.Crossfade(compact, Modifier.fillMaxSize(), animationSpec = tween(350)) { small ->
                if (small) {
                    Conversation(
                        turns = turns,
                        mode = mode,
                        onCoreTap = if (micAvailable) controller::toggleListening else ({ controller.setCoreBig(true) }),
                        listens = micAvailable,
                        onPull = onPull,
                        onRelease = onRelease,
                        onFeedback = controller::feedback,
                        onOffer = controller::answerOffer,
                        onGuide = controller::guide,
                        decode = controller::bitmap,
                        onOpenDrawing = controller::openDrawing,
                        workshop = controller.workshop,
                        onSuggestion = { input = it },
                        tools = remember(controller) { TurnTools(controller) },
                        preparing = preparing,
                    )
                } else {
                    Stage(
                        mode = mode,
                        level = level,
                        last = last,
                        subtitle = subtitle,
                        coreSize = coreSize,
                        onCoreTap = if (micAvailable) controller::toggleListening else null,
                        onFeedback = controller::feedback,
                        onOffer = controller::answerOffer,
                        standby = standbyOn,
                        onMore = { controller.setTyping(true) },
                        onKeepBill = controller::keepBill,
                        onPull = onPull,
                        onRelease = onRelease,
                    )
                }
            }
            // What letting go now would do.
            val hint = when {
                kotlin.math.abs(shown) < line * 0.3f -> null
                compact -> "Bırakın: küre büyük kalsın"
                shown > 0 -> "Bırakın: küre küçülsün"
                else -> "Bırakın: ${AssistantName.SHORT} ${controller.pocketLabel} sürsün"
            }
            if (hint != null) {
                val ready = kotlin.math.abs(shown) >= line
                Text(
                    hint,
                    color = if (ready) JarvisColors.Text else JarvisColors.TextDim,
                    fontSize = 13.sp,
                    modifier = Modifier.align(if (shown > 0) Alignment.BottomCenter else Alignment.TopCenter)
                        .padding(10.dp)
                        .background(JarvisColors.Surface.copy(alpha = 0.9f), RoundedCornerShape(50))
                        .border(1.dp, if (ready) mode.accent() else JarvisColors.GlassBorder, RoundedCornerShape(50))
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
        }
        // The big core shows no subtitles (D130); what is heard while listening and notices still show.
        val caption = partial.ifBlank { if (mode == CoreMode.SPEAKING || !compact) "" else subtitle }
        if (caption.isNotBlank()) {
            Text(
                caption,
                textAlign = TextAlign.Center,
                color = JarvisColors.Text,
                fontSize = 15.sp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp),
            )
        } else if (micAvailable && settings.handsFree && mode == CoreMode.IDLE) {
            // One quiet line while Rick waits: what to say, or what is still missing.
            val hint = when {
                controller.standbyNeedsMicrophone -> "Sürekli dinleme için mikrofona bir kez dokunup izin verin"
                !standbyOn -> ""
                controller.standbyHearsName -> "“${AssistantName.SHORT}, …” deyin ya da iki kez alkışlayın"
                else -> "İki kez alkışlayın (adıyla seslenmek için ses tanımayı kurun)"
            }
            if (hint.isNotBlank()) {
                Text(
                    hint, textAlign = TextAlign.Center, color = JarvisColors.TextDim, fontSize = 11.sp, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 2.dp),
                )
            }
        }
        // While the keyboard is open the download offers wait, so the messages keep their room (they come back when it closes).
        val keyboard = io.github.ahmetdurmus1218.jarvis.ui.keyboardOpen()
        if (keyboard) {
            // nothing: the message list and the text box share the space above the keyboard
        } else if (wantedModel != null && mode != CoreMode.LISTENING) {
            SpeechModelBar(wantedModel) { ok -> controller.modelOfferDone(ok) }
        } else if (voiceModel != null && voiceMissing != null && mode != CoreMode.LISTENING) {
            SpeechModelBar(voiceModel) { ok ->
                if (ok) {
                    controller.voiceInstalled()
                    controller.showNotice("Ses hazır. Bundan sonra cevaplar sesli okunur.")
                }
            }
        } else if (speechModel != null && partial.isNotBlank() && mode != CoreMode.LISTENING) {
            SpeechModelBar(speechModel) { ok ->
                if (ok) controller.showNotice("Ses tanıma hazır. Mikrofona dokunun ve konuşun; susunca ${AssistantName.SHORT} kendisi durur.")
            }
        } else if (brainModel != null && mode == CoreMode.IDLE) {
            SpeechModelBar(brainModel) { ok ->
                if (ok) controller.showNotice("Dil modeli hazır. Artık her soruya cevap verebilirim.")
            }
        }
        InputBar(
            input = input,
            onInput = { if (input.isEmpty() && it.isNotEmpty()) controller.getReady(); controller.typing(it); input = it },
            accent = accent,
            mode = mode,
            level = level,
            micAvailable = micAvailable,
            vision = vision,
            menu = menu,
            onEmergency = onEmergency,
            onTools = onTools,
            controller = controller,
            onFocus = { controller.setTyping(true) },
            onSend = {
                controller.sendTyped(input)
                input = ""
                focus.clearFocus() // closes the phone keyboard so the answer is visible
            },
        )
        // Which brain answers and how much it thinks (D136).
        BrainBar(controller, accent)
    }
    // "Şunu sil" / "buraya … ekle": the photo over the chat, to paint the part with a finger.
    val paintJob by controller.paint.collectAsState()
    paintJob?.let { job ->
        val pic = remember(job) { controller.bitmap(job.jpeg) }
        if (pic != null) PhotoPainter(pic, job.hint, job.button, onDone = controller::paintDone, onCancel = controller::paintCancelled)
    }
    }
    }
}

/**
 * The text box and its buttons. On a narrow screen, or with the phone's large-text setting, the
 * buttons go on their own line under the text box: side by side they would squeeze the text box
 * to nothing (seen on a real phone: the placeholder wrapped letter by letter and the box filled the
 * screen, hiding the core).
 */
@Composable
private fun InputBar(
    input: String,
    onInput: (String) -> Unit,
    accent: Color,
    mode: CoreMode,
    level: Float,
    micAvailable: Boolean,
    vision: VisionActions?,
    menu: List<Pair<String, () -> Unit>>,
    onEmergency: (() -> Unit)? = null,
    onTools: (() -> Unit)? = null,
    controller: JarvisController,
    onFocus: () -> Unit = {},
    onSend: () -> Unit,
) {
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .background(JarvisColors.Surface, RoundedCornerShape(30.dp))
            .border(1.dp, JarvisColors.GlassBorder, RoundedCornerShape(30.dp))
            .padding(horizontal = 6.dp, vertical = 4.dp),
    ) {
        // Buttons need about 300 dp of text-sized room; the text box at least 160 dp more.
        // With ＋ (D87) there are at most three small buttons, so only very large text stacks them.
        val stacked = maxWidth < ((if (onTools != null) 240 else 460) * fontScale.coerceAtLeast(1f)).dp
        val field: @Composable (Modifier) -> Unit = { m ->
            OutlinedTextField(
                value = input,
                onValueChange = onInput,
                // Only the moment the box is entered: a voice turn later brings the big core back even if it kept the focus.
                modifier = m.onFocusChanged { if (it.isFocused) onFocus() }.semantics { contentDescription = MESSAGE_BOX },
                placeholder = { Text("${AssistantName.SHORT}'e yazın…", color = JarvisColors.TextDim, maxLines = 1) },
                singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Send),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSend = { if (input.isNotBlank()) onSend() }),
                shape = RoundedCornerShape(22.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accent.copy(alpha = 0.7f),
                    unfocusedBorderColor = if (stacked && onTools == null) JarvisColors.GlassBorder else Color.Transparent,
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                ),
            )
        }
        val plus: @Composable () -> Unit = {
            if (onTools != null) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).background(JarvisColors.SurfaceHigh, CircleShape)
                        .clickable(onClick = onTools).semantics { contentDescription = "Araçlar" },
                    contentAlignment = Alignment.Center,
                ) { Text("＋", color = JarvisColors.Text, fontSize = 22.sp) }
            }
        }
        val buttons: @Composable RowScope.() -> Unit = if (onTools != null) ({
            if (mode == CoreMode.SPEAKING) TextButton(onClick = controller::stopSpeaking) { Text("Sus", color = JarvisColors.Amber, maxLines = 1) }
            if (stacked) Spacer(Modifier.weight(1f))
            // One round button: send while something is typed, otherwise the microphone.
            if (input.isNotBlank() || !micAvailable) {
                Button(onClick = onSend, enabled = input.isNotBlank(), shape = RoundedCornerShape(22.dp)) { Text("Gönder", maxLines = 1) }
            } else {
                MicButton(mode == CoreMode.LISTENING, level, onTap = controller::toggleListening, onHoldStart = controller::startListening, onHoldEnd = controller::stopListening)
            }
        }) else ({
            if (onEmergency != null) {
                TextButton(onClick = onEmergency, modifier = Modifier.semantics { contentDescription = "Acil durum" }) {
                    Text("🆘", fontSize = 18.sp, maxLines = 1)
                }
            }
            if (vision != null) VisionButton(vision, input, controller) { onInput("") }
            if (menu.isNotEmpty()) {
                Box {
                    var open by remember { mutableStateOf(false) }
                    TextButton(onClick = { open = true }, modifier = Modifier.semantics { contentDescription = "Menü" }) {
                        RickIconView(RickIcon.MENU, JarvisColors.Cyan, size = 22.dp)
                    }
                    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                        menu.forEach { (label, action) -> DropdownMenuItem(text = { Text(label) }, onClick = { open = false; action() }) }
                    }
                }
            }
            if (mode == CoreMode.SPEAKING) TextButton(onClick = controller::stopSpeaking) { Text("Sus", color = JarvisColors.Amber, maxLines = 1) }
            if (stacked) Spacer(Modifier.weight(1f))
            Button(onClick = onSend, enabled = input.isNotBlank(), shape = RoundedCornerShape(22.dp)) { Text("Gönder", maxLines = 1) }
            if (micAvailable) MicButton(mode == CoreMode.LISTENING, level, onTap = controller::toggleListening, onHoldStart = controller::startListening, onHoldEnd = controller::stopListening)
        })
        if (stacked) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                field(Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) { plus(); buttons() }
            }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                plus()
                field(Modifier.weight(1f))
                buttons()
            }
        }
    }
}

/**
 * 📷: camera / hand control, a photo (what is this, coffee-cup reading) and, on the PC, the screen.
 * A question typed in the input box is used, otherwise "what is this".
 */
@Composable
private fun VisionButton(vision: VisionActions, typed: String, controller: JarvisController, onUsed: () -> Unit) {
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    fun ask(defaultQuestion: String, source: suspend () -> ByteArray?) {
        scope.launch {
            val jpeg = source()
            if (jpeg == null) return@launch
            controller.askAboutImage(typed.ifBlank { defaultQuestion }, jpeg)
            onUsed()
        }
    }
    Box {
        TextButton(onClick = { menu = true }, modifier = Modifier.semantics { contentDescription = "Kamera" }) {
            RickIconView(RickIcon.CAMERA, JarvisColors.Cyan, size = 22.dp)
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (vision.seesScreen) {
                DropdownMenuItem(
                    text = { Text(if (vision.desktop) "Ekranı göster" else "👀 Ekrana bak (arkadaki uygulama)") },
                    onClick = { menu = false; ask(io.github.ahmetdurmus1218.jarvis.core.vision.ScreenAsk.DEFAULT_QUESTION, vision.screenshot) },
                )
            }
            DropdownMenuItem(text = { Text("Resim seç") }, onClick = { menu = false; ask(QUESTION_WHAT, vision.pickImage) })
            DropdownMenuItem(text = { Text("🌍 Yazı çevir (tabela, menü fotoğrafı)") }, onClick = {
                menu = false
                scope.launch { vision.pickImage()?.let { controller.askAboutImage(QUESTION_TRANSLATE, it) } }
            })
            DropdownMenuItem(text = { Text("☕ Kahve falı (fincan fotoğrafı)") }, onClick = { menu = false; ask(QUESTION_FORTUNE, vision.pickImage) })
            vision.pickMedia?.let { pick ->
                DropdownMenuItem(text = { Text("🎬 Video ya da ses seç") }, onClick = {
                    menu = false
                    scope.launch {
                        val clip = pick() ?: return@launch
                        controller.askAboutMedia(typed.ifBlank { if (clip.isVideo) QUESTION_VIDEO else QUESTION_SOUND }, clip)
                        onUsed()
                    }
                })
            }
            vision.openCamera?.let { open -> DropdownMenuItem(text = { Text(if (vision.desktop) "✋ El kontrolü (demo)" else "Kamera · el kontrolü") }, onClick = { menu = false; open() }) }
        }
    }
}

/**
 * Top line of the chat (D87, plain): the name, what Rick is doing and that it is offline; on the
 * right the continuous-listening switch and the history. The clock and the conversation-mode chip
 * moved out (the phone shows the time; the mode is in Ayarlar → Ses ve dinleme).
 */
@Composable
private fun StatusBar(
    onMenu: (() -> Unit)?,
    onMenuBounds: (androidx.compose.ui.geometry.Rect) -> Unit,
    mode: CoreMode,
    preparing: String?,
    compact: Boolean,
    onView: (() -> Unit)?,
    handsFree: Boolean?,
    listening: Boolean,
    onHandsFree: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(start = if (onMenu != null) 6.dp else 18.dp, end = 12.dp, top = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onMenu != null) {
            Text(
                "☰", color = JarvisColors.Text, fontSize = 22.sp,
                modifier = Modifier.onGloballyPositioned { onMenuBounds(it.boundsInRoot()) }
                    .clip(CircleShape).clickable(onClick = onMenu)
                    .semantics { contentDescription = "Menü" }.padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
        Column(Modifier.weight(1f)) {
            // With the sidebar (a wide window) the name is already at its top.
            if (!io.github.ahmetdurmus1218.jarvis.ui.components.LocalSidebar.current) {
                Text(AssistantName.SHORT, color = JarvisColors.Text, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, maxLines = 1, softWrap = false)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                val c = mode.accent()
                androidx.compose.foundation.Canvas(Modifier.size(8.dp)) { drawCircle(if (mode == CoreMode.IDLE) JarvisColors.Green else c) }
                Spacer(Modifier.width(6.dp))
                Text(
                    when (mode) {
                        CoreMode.IDLE -> "Hazır · internetsiz"
                        CoreMode.LISTENING -> "Dinliyorum"
                        CoreMode.THINKING -> preparing ?: "Düşünüyorum"
                        CoreMode.SPEAKING -> "Konuşuyor"
                    },
                    color = JarvisColors.TextDim, fontSize = 13.sp, maxLines = 1,
                )
            }
        }
        if (handsFree != null) {
            // Continuous listening's own switch: green while the microphone really is open; a tap turns it off or on.
            ListenSwitch(handsFree, listening, compact = true, onHandsFree)
            Spacer(Modifier.width(8.dp))
        }
        // One button between the two views (D94): the whole conversation as messages, or the big core.
        if (onView != null) {
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(JarvisColors.Surface, CircleShape)
                    .clickable(onClick = onView)
                    .semantics { contentDescription = if (compact) "Büyük küre" else "Sohbet" }
                    .padding(9.dp),
            ) { RickIconView(if (compact) RickIcon.CORE else RickIcon.HISTORY, JarvisColors.TextDim, size = 18.dp) }
        }
    }
}

/** The on/off switch of continuous listening: a light, a word and a knob in one pill. */
@Composable
private fun ListenSwitch(on: Boolean, listening: Boolean, compact: Boolean, onToggle: () -> Unit) {
    val c = when {
        listening -> JarvisColors.Green
        on -> JarvisColors.Cyan
        else -> JarvisColors.TextDim
    }
    val label = when {
        !on -> if (compact) "KAPALI" else "DİNLEME KAPALI"
        listening -> "DİNLİYOR"
        else -> if (compact) "AÇIK" else "DİNLEME AÇIK"
    }
    val knob by animateFloatAsState(if (on) 1f else 0f, tween(180))
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (on) c.copy(alpha = 0.10f) else Color.Transparent, RoundedCornerShape(50))
            .border(1.dp, c.copy(alpha = 0.7f), RoundedCornerShape(50))
            .clickable(onClick = onToggle)
            .padding(start = 9.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        androidx.compose.foundation.Canvas(Modifier.size(8.dp)) {
            if (listening) drawCircle(c.copy(alpha = 0.3f), radius = size.minDimension * 0.9f)
            drawCircle(c, radius = size.minDimension * 0.42f)
        }
        Text(label, color = if (on) JarvisColors.Text else JarvisColors.TextDim, fontFamily = FontFamily.Monospace, fontSize = 10.sp, letterSpacing = 1.sp, maxLines = 1, softWrap = false)
        androidx.compose.foundation.Canvas(Modifier.size(26.dp, 16.dp)) {
            drawRoundRect(c.copy(alpha = 0.35f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2f))
            val x = size.height / 2f + knob * (size.width - size.height)
            drawCircle(if (on) Color.White else JarvisColors.TextDim, size.height * 0.38f, androidx.compose.ui.geometry.Offset(x, size.height / 2f))
        }
    }
}

/**
 * The voice as a row of light bars under the core: Rick's syllables while it speaks, the microphone
 * while it listens, a quiet shimmer while it waits for its name.
 */
@Composable
private fun VoiceBars(mode: CoreMode, level: Float, standby: Boolean, accent: Color) {
    val moving = !io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisUi.reduceMotion && (mode != CoreMode.IDLE || standby)
    val t = if (moving) {
        rememberInfiniteTransition().animateFloat(0f, 600f, infiniteRepeatable(tween(600_000, easing = LinearEasing))).value
    } else {
        0f
    }
    val second = JarvisColors.Violet
    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth(0.72f).height(30.dp)) {
        val n = 33
        val bw = size.width / (n * 2f - 1f)
        for (i in 0 until n) {
            val k = (i - (n - 1) / 2f) / ((n - 1) / 2f)
            val env = kotlin.math.exp(-(k * k) * 3.2f)
            val act = when (mode) {
                CoreMode.LISTENING -> 0.25f + 0.75f * level.coerceIn(0f, 1f)
                CoreMode.SPEAKING -> io.github.ahmetdurmus1218.jarvis.ui.components.mouthWave(t + i * 0.07f)
                CoreMode.THINKING -> 0.25f + 0.15f * kotlin.math.sin(t * 4f + i * 0.5f)
                CoreMode.IDLE -> if (standby) 0.14f + 0.05f * kotlin.math.sin(t * 2f + i * 0.6f) else 0.08f
            }
            val wig = if (moving) 0.6f + 0.4f * kotlin.math.abs(kotlin.math.sin(i * 12.9898f + t * 7f)) else 0.8f
            val h = (size.height * (0.12f + 0.88f * env * act * wig)).coerceIn(bw, size.height)
            val top = (size.height - h) / 2f
            drawRoundRect(
                Brush.verticalGradient(listOf(second, accent), top, top + h),
                androidx.compose.ui.geometry.Offset(i * 2f * bw, top),
                androidx.compose.ui.geometry.Size(bw, h),
                androidx.compose.ui.geometry.CornerRadius(bw / 2f),
            )
        }
    }
}

/**
 * The stage: the living core in the middle, its state below, then the latest exchange — what you
 * said, Rick's words as they are spoken (typewriter), and the answer's scene cards.
 */
@Composable
private fun Stage(
    mode: CoreMode,
    level: Float,
    last: Turn?,
    subtitle: String,
    /** The core is drawn under the stage by the chat screen; its size is needed to know where a tap lands. */
    coreSize: androidx.compose.ui.unit.Dp,
    onCoreTap: (() -> Unit)?,
    onFeedback: ((Long, Boolean) -> Unit)? = null,
    onOffer: ((Long, Boolean) -> Unit)? = null,
    standby: Boolean = false,
    /** "Ayrıntılar aşağıda": the message list, where the cards, the details and the sources are (D102). */
    onMore: () -> Unit = {},
    onKeepBill: ((Long, io.github.ahmetdurmus1218.jarvis.core.bills.BillDraft) -> Unit)? = null,
    onPull: (Float) -> Unit = {},
    onRelease: (Float) -> Unit = {},
) {
    val scroll = rememberScrollState()
    // The watcher lives as long as the screen; it always calls the newest callbacks.
    val pullNow by androidx.compose.runtime.rememberUpdatedState(onPull)
    val releaseNow by androidx.compose.runtime.rememberUpdatedState(onRelease)
    PageScrollOf(scroll)
    // Keep the newest answer in view (the keyboard or a small screen can push it below the fold).
    // Cards grow in (Appear, the guide card): follow the growth for a moment, then leave the scroll to the user.
    LaunchedEffect(last?.id, last?.scenes?.size, last?.done) {
        if (last != null) kotlinx.coroutines.withTimeoutOrNull(1_500) {
            androidx.compose.runtime.snapshotFlow { scroll.maxValue }.collect { scroll.animateScrollTo(it) }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
    // Text keeps a readable width in the middle of a wide window and sits low, over the lower part of the core.
    val viewport = maxHeight
    val density = LocalDensity.current
    Column(
        Modifier.fillMaxSize()
            .testTag("rick-stage")
            // Pulled down at the top of the text, or up at its end: the core moves, the text does not scroll.
            .pullWatch({ scroll.value == 0 }, { scroll.value >= scroll.maxValue }, { pullNow(it) }, { releaseNow(it) })
            .verticalScroll(scroll).padding(horizontal = 16.dp)
            // A tap on the core (not on a card or a button over it) listens.
            .then(
                if (onCoreTap == null) Modifier else Modifier.pointerInput(onCoreTap, coreSize) {
                    detectTapGestures { p ->
                        val c = androidx.compose.ui.geometry.Offset(size.width / 2f, with(density) { viewport.toPx() } / 2f + scroll.value)
                        if ((p - c).getDistance() < with(density) { coreSize.toPx() } / 3f) onCoreTap()
                    }
                },
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Column(
        Modifier.widthIn(max = 760.dp).fillMaxWidth().heightIn(min = viewport),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom),
      ) {
        // What Rick is doing is in the top line (D87); the model's name is in Ayarlar → Beyin.
        // The voice in light; once there is an answer to read it only shows while something is said or heard.
        if (last == null || mode != CoreMode.IDLE) VoiceBars(mode, level, standby, mode.accent())
        if (last == null) {
            Greeting()
        } else {
            // D130: with the big core no words are written out (neither yours nor Rick's): the core itself moves as
            // Rick speaks. Everything said is in the message list (pull the core down, or tap the line below).
            // A long job's progress ("Çiziyorum…") stays, so a drawing does not look frozen.
            if (!last.done) last.working?.let {
                Text(it, color = JarvisColors.TextDim, fontSize = 12.sp, textAlign = TextAlign.Center)
            }
            last.error?.let { Text(if (io.github.ahmetdurmus1218.jarvis.core.assistant.Cannot.isCannot(it)) it else "Hata: $it", color = JarvisColors.Red, fontWeight = FontWeight.SemiBold, maxLines = 2, textAlign = TextAlign.Center) }
            // "Hangisini açayım?" is answered with a name, not with yes / no buttons.
            val bill = last.offer as? io.github.ahmetdurmus1218.jarvis.core.assistant.Offer.KeepBill
            if (bill != null && onOffer != null) {
                BillOfferCard(bill.draft, last.offerAnswer, onKeep = { d -> onKeepBill?.invoke(last.id, d) ?: onOffer(last.id, true) }) { onOffer(last.id, false) }
            } else if (last.offer != null && last.offer !is io.github.ahmetdurmus1218.jarvis.core.assistant.Offer.AskWhat && onOffer != null) {
                OfferRow(last.offerAnswer) { yes -> onOffer(last.id, yes) }
            }
            if (last.done && hasMore(last)) {
                Text(
                    MORE_BELOW,
                    color = JarvisColors.TextDim, fontSize = 12.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onMore)
                        .border(1.dp, JarvisColors.GlassBorder, RoundedCornerShape(50))
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
      }
    }
    }
}

/** What the chat's text box is called for screen readers (and tests). */
const val MESSAGE_BOX = "Mesaj kutusu"

/** The one line under the big core when an answer has more than its words (D102). */
internal const val MORE_BELOW = "Ayrıntılar aşağıda · küreyi aşağı çekin"

private val PLAIN_VISUALS = setOf(io.github.ahmetdurmus1218.jarvis.core.scene.GorselTip.YOK, io.github.ahmetdurmus1218.jarvis.core.scene.GorselTip.BASLIK)

/** Whether an answer has more than its spoken words: cards, details, sources, files, a drawing (D102). */
internal fun hasMore(t: Turn): Boolean =
    // A title card only repeats what was said; numbers, lists, steps, quotes and charts are more.
    t.scenes.any { (it.sahne.gorsel?.tip ?: io.github.ahmetdurmus1218.jarvis.core.scene.GorselTip.YOK) !in PLAIN_VISUALS } || !t.detay.isNullOrBlank() ||
        t.kaynaklar.isNotEmpty() || t.made.isNotEmpty() || t.fileJobs.isNotEmpty() || t.drawing != null ||
        t.guide != null || t.guideMore.isNotEmpty()

@Composable
private fun Greeting() {
    val hello = rememberHello()
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Typewriter(hello, Modifier.fillMaxWidth())
        Text(
            "Mikrofona dokunup konuşun ya da yazın.",
            color = JarvisColors.TextDim, fontSize = 13.sp, textAlign = TextAlign.Center,
        )
    }
}

/** "Günaydın efendim." and the like, by the hour the screen opened. */
@Composable
private fun rememberHello(): String {
    val hour = remember { NowProvider.System.now().hour }
    return when (hour) {
        in 5..10 -> "Günaydın efendim."
        in 11..16 -> "İyi günler efendim."
        in 17..21 -> "İyi akşamlar efendim."
        else -> "İyi geceler efendim."
    }
}

/** Rick's words appearing as they are spoken. */
@Composable
private fun Typewriter(text: String, modifier: Modifier = Modifier) {
    var shown by remember(text) { mutableStateOf(0) }
    LaunchedEffect(text) {
        while (shown < text.length) {
            delay(22)
            shown++
        }
    }
    Text(
        text.take(shown),
        modifier = modifier,
        color = JarvisColors.Text,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.Light,
        textAlign = TextAlign.Center,
    )
}

/** Fades and slides a card in when it first appears. */
@Composable
private fun Appear(content: @Composable () -> Unit) {
    val p = remember { Animatable(0f) }
    LaunchedEffect(Unit) { p.animateTo(1f, tween(450)) }
    Box(Modifier.graphicsLayer { alpha = p.value; translationY = (1f - p.value) * 40f }) { content() }
}

/** How far the core is pulled before letting go changes it (D95). */
private val PULL_LINE = 96.dp

/**
 * Watches a finger (or the mouse) pulled down ([down] allowed now) or up ([up] allowed now) without taking
 * the touch away from what is under it: taps, buttons and scrolling work as before. [onPull] gets the
 * distance while it moves, [onRelease] the distance when it is let go.
 */
private fun Modifier.pullWatch(
    down: () -> Boolean,
    up: () -> Boolean,
    onPull: (Float) -> Unit,
    onRelease: (Float) -> Unit,
): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val first = awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
        val canDown = down()
        val canUp = up()
        var dy = 0f
        var active = false
        while (true) {
            val ev = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
            val ch = ev.changes.firstOrNull { it.id == first.id } ?: break
            if (!ch.pressed) break
            dy = ch.position.y - first.position.y
            val dx = ch.position.x - first.position.x
            val allowed = (dy > 0 && canDown && down()) || (dy < 0 && canUp && up())
            if (!active && allowed && kotlin.math.abs(dy) > viewConfiguration.touchSlop && kotlin.math.abs(dy) > kotlin.math.abs(dx)) active = true
            if (active) onPull(if (allowed) dy else 0f)
        }
        if (active) onRelease(dy)
    }
}

/** The small core's place under the messages, and the core's own box in it (its particles fill about two thirds). */
private val DOCK = 92.dp
private val DOCK_CORE = 120.dp

/**
 * The typed conversation (D94), like a messenger: everything said so far, newest at the bottom, your
 * words on the right, Rick's answers on the left. The small core waits in its place below; a tap on it
 * listens (or, with no microphone, brings the big core back).
 */
@Composable
private fun Conversation(
    turns: List<Turn>,
    mode: CoreMode,
    onCoreTap: () -> Unit,
    listens: Boolean,
    onPull: (Float) -> Unit = {},
    onRelease: (Float) -> Unit = {},
    onFeedback: (Long, Boolean) -> Unit,
    onOffer: (Long, Boolean) -> Unit,
    onGuide: (io.github.ahmetdurmus1218.jarvis.ui.GuideNav) -> Unit,
    decode: (ByteArray) -> androidx.compose.ui.graphics.ImageBitmap? = { null },
    onOpenDrawing: (StudioScene?) -> Unit = {},
    workshop: io.github.ahmetdurmus1218.jarvis.ui.workshop.WorkshopModel? = null,
    onSuggestion: (String) -> Unit,
    tools: TurnTools? = null,
    preparing: String? = null,
) {
    // The list comes up already at the newest exchange, so nothing has to scroll while the screen is being laid out.
    val scroll = rememberLazyListState(initialFirstVisibleItemIndex = turns.lastIndex.coerceAtLeast(0))
    // The watcher lives as long as the screen; it always calls the newest callbacks.
    val pullNow by androidx.compose.runtime.rememberUpdatedState(onPull)
    val releaseNow by androidx.compose.runtime.rememberUpdatedState(onRelease)
    PageScrollOf(scroll)
    val last = turns.lastOrNull()
    // Anchor at the newest exchange without composing older cards and videos.
    var opened by remember { mutableStateOf(false) }
    LaunchedEffect(last?.id, last?.scenes?.size, last?.done, last?.offer, last?.error, last?.drawing, last?.made?.size) {
        if (last == null) return@LaunchedEffect
        // The chat can come back (from the Studio, the menu) inside a layout pass; scrolling there throws
        // "performMeasureAndLayout called during measure layout". Waiting for the next frame puts it after the pass.
        androidx.compose.runtime.withFrameNanos { }
        // The list just came up over a finished answer: its beginning is shown (D102), not the last lines of the details.
        if (!opened) {
            opened = true
            if (last.done) {
                scroll.scrollToItem(turns.lastIndex)
                return@LaunchedEffect
            }
        }
        // Follow the newest answer while it grows, so Rick's words never stay below the screen (v1.24.2 stopped at
        // its first line); then the scroll is the user's again.
        scroll.scrollToItem(turns.lastIndex)
        kotlinx.coroutines.withTimeoutOrNull(1_500) {
            androidx.compose.runtime.snapshotFlow { scroll.canScrollForward }.collect { more ->
                if (more) scroll.animateScrollBy(FOLLOW_STEP)
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                state = scroll,
                modifier = Modifier.widthIn(max = 788.dp).fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                if (turns.isEmpty()) item {
                    Column(
                        Modifier.fillMaxWidth().padding(top = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        // The written chat is where Rick opens (1.26.11): the greeting is here too.
                        Text(rememberHello(), color = JarvisColors.TextDim, fontSize = 15.sp, textAlign = TextAlign.Center)
                        Text("Size nasıl yardımcı olabilirim?", color = JarvisColors.Text,
                            fontSize = 22.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                        Text(
                            if (listens) "Yazın ya da konuşmak için mikrofon düğmesine basın. Bir örnek seçip düzenleyebilirsiniz."
                            else "Bir örnek seçip düzenleyebilirsiniz.",
                            color = JarvisColors.TextDim, fontSize = 13.sp, textAlign = TextAlign.Center,
                        )
                        listOf("Bugün hangi gün?", "5 kilometre kaç mil?", "Güneş sistemini çiz").forEach { suggestion ->
                            Row(
                                Modifier.widthIn(max = 420.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
                                    .background(JarvisColors.Surface).clickable { onSuggestion(suggestion) }
                                    .padding(horizontal = 18.dp, vertical = 15.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(suggestion, Modifier.weight(1f), color = JarvisColors.Text, fontSize = 15.sp)
                                RickIconView(RickIcon.PEN, JarvisColors.CyanBright, size = 18.dp)
                            }
                        }
                    }
                }
                items(turns, key = { it.id }) { turn ->
                    TurnView(turn, turn === last, onFeedback, onOffer, onGuide, decode, onOpenDrawing, workshop, tools, preparing)
                }
            }
        }
        // The small core's place: a tap on it talks.
        Box(
            Modifier.fillMaxWidth().height(DOCK),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(64.dp)
                    // Pulled up, the small core grows big again and stays big (D95).
                    .pullWatch({ false }, { true }, { pullNow(it) }, { releaseNow(it) })
                    .clip(CircleShape).clickable(onClick = onCoreTap)
                    .semantics { contentDescription = if (listens) "Konuşmak için dokunun" else "Küreyi büyüt" },
            )
            if (mode == CoreMode.IDLE && listens && turns.size <= 1) {
                Text(
                    "Konuşmak için küreye dokunun",
                    color = JarvisColors.TextDim, fontSize = 11.sp,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp),
                )
            }
        }
    }
}

/**
 * Tap: starts listening; the recognizer stops by itself when you stop talking (tap again to finish early).
 * Hold: listens while held (push-to-talk) and finishes on release.
 */
@Composable
private fun MicButton(active: Boolean, level: Float, onTap: () -> Unit, onHoldStart: () -> Unit, onHoldEnd: () -> Unit) {
    val holdMs = 600L
    val ring by animateFloatAsState(if (active) 1f + 0.35f * level else 1f, tween(120))
    val color = if (active) JarvisColors.Amber else JarvisColors.Cyan
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(58.dp)) {
        Box(
            Modifier
                .size(58.dp)
                .graphicsLayer { scaleX = ring; scaleY = ring }
                .background(io.github.ahmetdurmus1218.jarvis.ui.components.safeRadialGradient(listOf(color.copy(alpha = 0.45f), Color.Transparent)), CircleShape),
        )
        Box(
            Modifier
                .size(48.dp)
                .background(Brush.linearGradient(listOf(color, androidx.compose.ui.graphics.lerp(color, JarvisColors.Violet, 0.75f))), CircleShape)
                .border(1.dp, Color.White.copy(alpha = 0.5f), CircleShape)
                .semantics { contentDescription = if (active) "Dinlemeyi bitir" else "Mikrofon" }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown()
                        var endedEarly = false
                        var lifted = false
                        withTimeoutOrNull(holdMs) {
                            lifted = waitForUpOrCancellation() != null
                            endedEarly = true
                        }
                        if (endedEarly) {
                            if (lifted) onTap() // a finger that slid away is neither a tap nor a hold
                        } else {
                            onHoldStart()
                            waitForUpOrCancellation()
                            onHoldEnd()
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            RickIconView(if (active) RickIcon.STOP else RickIcon.MIC, JarvisColors.Background, size = 24.dp, stroke = 2f)
        }
    }
}

@Composable
private fun SpeechModelBar(offer: SpeechModelOffer, onDone: (Boolean) -> Unit) {
    val status by offer.installer.status.collectAsState()
    val queued by offer.installer.queued.collectAsState()
    // Only this offer's own files count: another download running elsewhere does not hide the button.
    val busy = offer.items.any { it.id in queued }
    val states = offer.items.map { status[it.id] }
    val done = states.count { it is ItemStatus.Done }
    val active = states.firstOrNull { it is ItemStatus.Downloading } as? ItemStatus.Downloading
    val failed = states.firstOrNull { it is ItemStatus.Failed } as? ItemStatus.Failed
    Column(
        Modifier.fillMaxWidth().background(JarvisColors.Surface).padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (active != null && active.total > 0) io.github.ahmetdurmus1218.jarvis.ui.fx.DownloadSphere(active.bytes.toFloat() / active.total, false, 84.dp)
        when {
            active != null -> Text(
                "${offer.what} indiriliyor (${done + 1}/${offer.items.size}): ${formatBytes(active.bytes)} / ${formatBytes(active.total)}" +
                    (if (active.bytesPerSecond > 0) " · ${formatBytes(active.bytesPerSecond)}/sn" else ""),
                color = JarvisColors.Cyan, fontSize = 13.sp,
            )
            busy -> Text("${offer.what} hazırlanıyor…", color = JarvisColors.Cyan, fontSize = 13.sp)
            else -> {
                failed?.let { Text(it.message, color = JarvisColors.Amber, fontSize = 12.sp) }
                Button(onClick = {
                    offer.installer.installInBackground(offer.items, offer.reason, onDone)
                }) { Text("${offer.button} (${formatBytes(offer.items.sumOf { it.size })})", textAlign = TextAlign.Center) }
            }
        }
    }
}

/** One exchange in the message list: your words in a bubble on the right, Rick's answer below on the left. */
@Composable
private fun TurnView(
    turn: Turn,
    latest: Boolean,
    onFeedback: (Long, Boolean) -> Unit,
    onOffer: (Long, Boolean) -> Unit,
    onGuide: (io.github.ahmetdurmus1218.jarvis.ui.GuideNav) -> Unit,
    decode: (ByteArray) -> androidx.compose.ui.graphics.ImageBitmap? = { null },
    onOpenDrawing: (StudioScene?) -> Unit = {},
    workshop: io.github.ahmetdurmus1218.jarvis.ui.workshop.WorkshopModel? = null,
    tools: TurnTools? = null,
    preparing: String? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val maxBubble = maxWidth * 0.82f
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Text(
                    turn.user,
                    color = JarvisColors.Text,
                    fontSize = 15.sp,
                    modifier = Modifier.widthIn(max = maxBubble)
                        .background(JarvisColors.SurfaceHigh, RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
        }
        val waiting = !turn.done && turn.scenes.isEmpty() && turn.working == null && turn.steps.isNotEmpty() && latest
        // The answer is born from the core (D159): the stage opens when the wait is more than a moment, and folds as the first words come.
        var staged by remember(turn.id) { mutableStateOf(false) }
        var skipped by remember(turn.id) { mutableStateOf(false) }
        if (waiting && !staged && !skipped && moving) LaunchedEffect(turn.id) { kotlinx.coroutines.delay(350); staged = true }
        val topic = remember(turn.user) { io.github.ahmetdurmus1218.jarvis.core.scene.SkyTopic.of(turn.user) }
        if (staged && !skipped && latest && moving && (waiting || turn.scenes.isNotEmpty())) AnswerStage(turn.user, topic, !waiting) { skipped = true }
        if (waiting) {
            Thinking(turn, preparing, tools)
        } else if (!turn.done && turn.scenes.isEmpty()) {
            Text(turn.working ?: if (turn.tools.isEmpty()) "…" else "Araçlar: ${turn.tools.joinToString(", ")}", color = JarvisColors.TextDim, fontSize = 13.sp)
        }
        val inlineDrawing = turn.drawing?.takeIf { drawing ->
            drawing.image != null && drawing.mode in setOf(StudioScene.MODE_PICTURE, StudioScene.MODE_VIDEO)
        }
        turn.photo?.let { TranslatedPhoto(it, fresh = latest && remember(turn.id) { !turn.done }, decode) }
        inlineDrawing?.let { drawing -> DrawingView(drawing, decode) { onOpenDrawing(drawing) } }
        if (turn.inStudio && inlineDrawing == null) {
            OutlinedButton(onClick = { onOpenDrawing(turn.drawing) }) {
                Text(if (turn.done) "🎨 Stüdyo'da aç" else "🎨 Stüdyo'da izle")
            }
        }
        turn.scenes.forEachIndexed { i, scene -> key(turn.id, i) { if (latest && i == 0 && staged && moving) BornCard { SceneCard(scene) } else if (latest) Appear { SceneCard(scene) } else SceneCard(scene) } }
        turn.detay?.takeIf { it.isNotBlank() && turn.done }?.let {
            Text(it.replace("**", ""), color = JarvisColors.TextDim, fontSize = 13.sp)
        }
        if (workshop != null && turn.workshopId != null) {
            val projects by workshop.projects.collectAsState()
            val project = projects.firstOrNull { it.id == turn.workshopId }
            if (project != null) {
                val status = when (project.stage) {
                    Stage.WRITING -> "Yazılıyor"
                    Stage.CHECKING -> "Test ediliyor"
                    Stage.FIXING -> "Hatalar düzeltiliyor"
                    Stage.READY -> "Hazır · testler geçti"
                    Stage.PAUSED -> "Durduruldu"
                    Stage.NEEDS_WORK, Stage.FAILED -> "Tamamlanamadı"
                }
                Text("${project.title} · $status", color = JarvisColors.TextDim, fontSize = 13.sp)
                OutlinedButton(onClick = { onGuide(io.github.ahmetdurmus1218.jarvis.ui.GuideNav.Workshop(project.id)) }) {
                    Text(if (project.stage == Stage.READY) "Aç" else "Atölye'de incele")
                }
            }
        }
        SourceChips(turn.kaynaklar)
        FileRow(turn, latest)
        if (turn.interrupted) Text("yarıda kesildi", color = JarvisColors.TextDim, fontSize = 11.sp)
        turn.error?.let { Text(if (io.github.ahmetdurmus1218.jarvis.core.assistant.Cannot.isCannot(it)) it else "Hata: $it", color = JarvisColors.Red, fontWeight = FontWeight.SemiBold) }
        if (latest && turn.error != null && tools != null) {
            if (turn.steps.isNotEmpty()) StepLines(turn.steps)
            FailedActions(onAgain = { tools.controller.askAgain(turn.id) }, onModels = { onGuide(io.github.ahmetdurmus1218.jarvis.ui.GuideNav.Open(io.github.ahmetdurmus1218.jarvis.core.router.Guide.Place.MODELS)) })
        }
        if (latest) {
            if (turn.done && (turn.guide != null || turn.guideMore.isNotEmpty())) GuideCard(turn.guide, turn.guideMore, onGuide)
            val bill = turn.offer as? io.github.ahmetdurmus1218.jarvis.core.assistant.Offer.KeepBill
            if (bill != null) {
                BillOfferCard(bill.draft, turn.offerAnswer, onKeep = { d -> tools?.controller?.keepBill(turn.id, d) ?: onOffer(turn.id, true) }) { onOffer(turn.id, false) }
            } else if (turn.offer != null && turn.offer !is io.github.ahmetdurmus1218.jarvis.core.assistant.Offer.AskWhat) {
                OfferRow(turn.offerAnswer) { yes -> onOffer(turn.id, yes) }
            }
        }
        if (turn.done && turn.error == null && turn.offer == null && turn.scenes.any { it.sahne.ses.isNotBlank() }) {
            Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                AnswerActions({ turn.plain() }, onShare = tools?.takeIf { it.shares }?.let { t -> { t.controller.share(turn.id) } })
                if (latest) FeedbackRow(turn.feedback) { good -> onFeedback(turn.id, good) }
            }
        }
    }
}

/** What an answer in the list can ask of the controller (D155–D157). */
class TurnTools(val controller: JarvisController) {
    /** The phone has a share sheet; the PC has only its clipboard, and "Kopyala" is that. */
    val shares: Boolean get() = controller.phone
}

/** The question is asked and no word has come yet: what Rick is doing, and the way to stop it. */
@Composable
private fun Thinking(turn: Turn, preparing: String?, tools: TurnTools?) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (preparing != null) Text(preparing, color = JarvisColors.TextDim, fontSize = 13.sp)
        StepLines(turn.steps)
        if (tools != null && tools.controller.fastOffer.collectAsState().value == turn.id) {
            OutlinedButton(onClick = { tools.controller.retryFast(turn.id) }) { Text("Hızlı modelle cevapla") }
        }
        if (tools != null) OutlinedButton(onClick = { tools.controller.stopEverything() }) { Text("■ Durdur") }
    }
}

/** A picture or a clip drawn from the chat (D102), in the message list; "Stüdyo'da aç" to change or save it. */
@Composable
private fun DrawingView(
    scene: io.github.ahmetdurmus1218.jarvis.core.studio.StudioScene,
    decode: (ByteArray) -> androidx.compose.ui.graphics.ImageBitmap?,
    onOpen: () -> Unit,
) {
    val video = scene.mode == io.github.ahmetdurmus1218.jarvis.core.studio.StudioScene.MODE_VIDEO && !scene.frames.isNullOrEmpty()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val box = Modifier.fillMaxWidth().heightIn(max = 420.dp)
            .clip(RoundedCornerShape(16.dp)).background(JarvisColors.Surface)
            .border(1.dp, JarvisColors.GlassBorder, RoundedCornerShape(16.dp))
            .semantics { contentDescription = if (video) "Yapılan video" else "Çizilen resim" }
        if (video) {
            io.github.ahmetdurmus1218.jarvis.ui.studio.ClipView(scene, decode, box.height(320.dp), autoPlay = false)
        } else {
            val picture = remember(scene.image) { scene.image?.let { runCatching { kotlin.io.encoding.Base64.decode(it) }.getOrNull() }?.let(decode) }
            if (picture != null) {
                val ratio = (picture.width.toFloat() / picture.height.coerceAtLeast(1)).coerceIn(0.5f, 2f)
                androidx.compose.foundation.Image(picture, scene.prompt, box.aspectRatio(ratio), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
            } else {
                Text("Resim bu cihazda gösterilemedi; Stüdyo'da açın.", color = JarvisColors.TextDim, fontSize = 12.sp)
            }
        }
        OutlinedButton(onClick = onOpen) { Text("Stüdyo'da aç") }
    }
}

/** 👍 keeps the answer as a good example; 👎 asks for the right answer, which Rick then learns. */
/** "Evet" / "Hayır" under an offer ("Feneri açayım mı?"); saying it works the same. */
@Composable
private fun OfferRow(answer: Boolean?, onAnswer: (Boolean) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        when (answer) {
            true -> Text("✓ Evet dediniz", color = JarvisColors.TextDim, fontSize = 12.sp)
            false -> Text("✗ Hayır dediniz", color = JarvisColors.TextDim, fontSize = 12.sp)
            null -> {
                Button(onClick = { onAnswer(true) }) { Text("Evet") }
                OutlinedButton(onClick = { onAnswer(false) }) { Text("Hayır") }
            }
        }
    }
}

@Composable
private fun FeedbackRow(given: Int, onGive: (Boolean) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        when (given) {
            1 -> Text("👍 Beğenildi", color = JarvisColors.TextDim, fontSize = 12.sp)
            -1 -> Text("👎 Doğrusunu söyleyin, öğreneyim", color = JarvisColors.TextDim, fontSize = 12.sp)
            else -> {
                TextButton(onClick = { onGive(true) }) { Text("👍", fontSize = 16.sp) }
                TextButton(onClick = { onGive(false) }) { Text("👎", fontSize = 16.sp) }
            }
        }
    }
}

/** Where to do it (D62): the place, the way there, and "Aç ve başlat" / "Yerini göster". */
@Composable
private fun GuideCard(
    place: io.github.ahmetdurmus1218.jarvis.core.router.Guide.Place?,
    more: List<io.github.ahmetdurmus1218.jarvis.core.router.Guide.Place>,
    onGuide: (io.github.ahmetdurmus1218.jarvis.ui.GuideNav) -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().background(JarvisColors.Surface, RoundedCornerShape(16.dp))
            .border(1.dp, JarvisColors.Cyan.copy(alpha = 0.55f), RoundedCornerShape(16.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (place != null) {
            Text("🧭 ${place.path}", color = JarvisColors.Cyan, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Text(place.tip, color = JarvisColors.Text, fontSize = 13.sp)
            place.steps().forEachIndexed { i, step -> Text("${i + 1}. $step", color = JarvisColors.TextDim, fontSize = 12.sp) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onGuide(io.github.ahmetdurmus1218.jarvis.ui.GuideNav.Open(place)) }) { Text("Aç ve başlat") }
                OutlinedButton(onClick = { onGuide(io.github.ahmetdurmus1218.jarvis.ui.GuideNav.Show(place)) }) { Text("Yerini göster") }
            }
        }
        if (more.isNotEmpty()) {
            Text(if (place == null) "Nereden başlamak istersiniz?" else "Şunlar da olabilir:", color = JarvisColors.TextDim, fontSize = 12.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                more.forEach { p ->
                    Text(
                        p.path, color = JarvisColors.Text, fontSize = 12.sp,
                        modifier = Modifier.background(JarvisColors.SurfaceHigh, RoundedCornerShape(50))
                            .border(1.dp, JarvisColors.GlassBorder, RoundedCornerShape(50))
                            .clickable { onGuide(io.github.ahmetdurmus1218.jarvis.ui.GuideNav.Open(p)) }.padding(horizontal = 12.dp, vertical = 7.dp),
                    )
                }
            }
        }
    }
}

/** What the chat does with file chips (D100): say a job, show a made file. */
class FileActions(val choose: (String) -> Unit, val show: (io.github.ahmetdurmus1218.jarvis.ui.MadeFile) -> Unit)

val LocalFileActions = androidx.compose.runtime.staticCompositionLocalOf<FileActions?> { null }

/** Under a given file: what can be done with it; under a made file: its name and "Göster". */
@Composable
private fun FileRow(turn: io.github.ahmetdurmus1218.jarvis.ui.Turn, active: Boolean = true) {
    val actions = LocalFileActions.current ?: return
    if (turn.fileJobs.isNotEmpty() && turn.done && active) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            turn.fileJobs.forEach { title ->
                Text(
                    title, color = JarvisColors.Text, fontSize = 13.sp,
                    modifier = Modifier.background(JarvisColors.SurfaceHigh, RoundedCornerShape(50))
                        .border(1.dp, JarvisColors.Cyan.copy(alpha = 0.5f), RoundedCornerShape(50))
                        .clickable { actions.choose(title) }.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
    }
    turn.made.forEach { m ->
        Row(
            Modifier.fillMaxWidth().background(JarvisColors.Surface, RoundedCornerShape(14.dp))
                .border(1.dp, JarvisColors.GlassBorder, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("📄", fontSize = 18.sp)
            Text(m.name, color = JarvisColors.Text, fontSize = 14.sp, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = { actions.show(m) }) { Text("Göster") }
        }
    }
}

/** How far one follow step scrolls; the list stops at its end by itself. */
private const val FOLLOW_STEP = 4_000f
