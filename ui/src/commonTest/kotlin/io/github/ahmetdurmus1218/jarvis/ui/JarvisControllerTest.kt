package io.github.ahmetdurmus1218.jarvis.ui
import io.github.ahmetdurmus1218.jarvis.core.device.PhoneTask
import io.github.ahmetdurmus1218.jarvis.core.todo.TodoAction

import io.github.ahmetdurmus1218.jarvis.core.assistant.Assistant
import io.github.ahmetdurmus1218.jarvis.core.assistant.DefaultTools
import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.GenerationConfig
import io.github.ahmetdurmus1218.jarvis.core.llm.LlmEngine
import io.github.ahmetdurmus1218.jarvis.core.llm.MockLlmEngine
import io.github.ahmetdurmus1218.jarvis.core.llm.Role
import io.github.ahmetdurmus1218.jarvis.core.media.FileTasks
import io.github.ahmetdurmus1218.jarvis.core.media.Subtitles
import io.github.ahmetdurmus1218.jarvis.core.memory.InMemoryMemoryStore
import io.github.ahmetdurmus1218.jarvis.core.vision.PhotoText
import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.Platform
import io.github.ahmetdurmus1218.jarvis.core.router.QuickCommand
import io.github.ahmetdurmus1218.jarvis.core.time.Now
import io.github.ahmetdurmus1218.jarvis.core.time.NowProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class JarvisControllerTest {
    private val now = NowProvider { Now(2026, 11, 2, 14, 5, 1, "Europe/Istanbul", 0L) }

    private class Files : AppFiles {
        val m = mutableMapOf<String, String>()
        override fun read(name: String) = m[name]
        override fun write(name: String, text: String) { m[name] = text }
        override fun append(name: String, line: String) { m[name] = m[name].orEmpty() + line + "\n" }
    }

    private class Tts : SpeechOutput {
        val spoken = mutableListOf<String>()
        var stops = 0
        override val engineName = "test"
        override suspend fun speak(text: String, rate: Float) { spoken += text }
        override fun stop() { stops++ }
    }

    /** Answers each start() with the next scripted utterance; null = "heard nothing". */
    private class ScriptedStt(vararg said: String?) : SpeechInput {
        private val script = ArrayDeque(said.toList())
        var starts = 0
        override val engineName = "script"
        override fun isAvailable() = true
        override fun start(listener: SpeechInput.Listener) {
            starts++
            val next = if (script.isEmpty()) null else script.removeFirst()
            if (next == null) listener.onError("Bir şey duyamadım.") else listener.onFinal(next)
        }
        override fun stop() {}
        override fun cancel() {}
    }

    /** A microphone the test speaks into: 16 kHz samples handed to whoever started it. */
    private class FakeMic : MicStream {
        private var sink: ((FloatArray, Int) -> Unit)? = null
        var starts = 0
        val open: Boolean get() = sink != null
        override suspend fun start(onSamples: (FloatArray, Int) -> Unit): Boolean {
            starts++
            sink = onSamples
            return true
        }
        override fun stop() { sink = null }

        fun hear(vararg parts: FloatArray) {
            for (part in parts) {
                var p = 0
                while (p < part.size) {
                    val n = minOf(1_600, part.size - p)
                    sink?.invoke(part.copyOfRange(p, p + n), n)
                    p += n
                }
            }
        }
    }

    private val rnd = kotlin.random.Random(11)
    private fun quiet(ms: Int) = FloatArray(ms * 16) { (rnd.nextFloat() - 0.5f) * 0.01f }
    private fun voice(ms: Int) = FloatArray(ms * 16) { i -> 0.3f * kotlin.math.sin(2 * kotlin.math.PI * 170 * i / 16_000).toFloat() }
    private fun clap() = FloatArray(70 * 16) { i -> (rnd.nextFloat() - 0.5f) * 1.2f * kotlin.math.exp(-i / (16_000 * 0.015f)) }

    /** Rick's own recognizer: standby hands it what was said ([heard]); the microphone button gets [said]. */
    private class OwnStt(val heard: ArrayDeque<String>, vararg said: String?) : SpeechInput {
        private val script = ArrayDeque(said.toList())
        var starts = 0
        var decoded = 0
        override val engineName = "own"
        override fun isAvailable() = true
        override val canTranscribe = true
        override suspend fun transcribe(samples: FloatArray): String? {
            decoded++
            return heard.removeFirstOrNull()
        }
        override fun start(listener: SpeechInput.Listener) {
            starts++
            val next = if (script.isEmpty()) null else script.removeFirst()
            if (next == null) listener.onError("Bir şey duyamadım. Mikrofona dokunup konuşun.") else listener.onFinal(next)
        }
        override fun stop() {}
        override fun cancel() {}
    }

    private class Bridge(val tts: Tts, val stt: SpeechInput? = null, val mic: MicStream? = null) : PlatformBridge {
        override val micStream: MicStream? get() = mic
        var ear: VoiceEar? = null
        override val voiceEar: VoiceEar? get() = ear
        var reader: TextReader? = null
        override val textReader: TextReader? get() = reader
        var attachments: FileWorks? = null
        override val fileWorks: FileWorks? get() = attachments
        var pk: Pocket? = null
        override val pocket: Pocket? get() = pk
        val tasks = mutableListOf<PhoneTask>()
        override suspend fun runPhoneTask(task: PhoneTask, applyNote: (TodoAction) -> String): String {
            tasks += task
            return "İptal edildi."
        }
        val executed = mutableListOf<QuickCommand>()
        override val platform = Platform.ANDROID
        override val appVersion = "test"
        override fun deviceInfo() = DeviceInfo("test", 8.0, 1L shl 40)
        override val files: AppFiles = Files()
        override val speechInput: SpeechInput? = stt
        override val speechOutput: SpeechOutput = tts
        override val approver = object : Approver {
            override suspend fun confirm(title: String, subtitle: String) = ApprovalResult.Approved(ApprovalMethod.DIALOG)
        }
        override val downloader = object : Downloader {
            override val state: StateFlow<DownloadState> = MutableStateFlow(DownloadState.Unavailable)
            override fun refresh() {}
            override suspend fun download(item: LockedItem, onProgress: (DownloadProgress) -> Unit) = DownloadOutcome.Failed("yok")
            override fun cancel() {}
        }
        override val models = object : ModelStorage {
            override fun isInstalled(item: LockedItem) = false
            override fun pathOf(item: LockedItem) = ""
            override fun commit(item: LockedItem, tempPath: String) {}
            override fun delete(item: LockedItem) {}
            override fun deleteTemp(tempPath: String) {}
            override fun importedUnverifiedFiles() = emptyList<String>()
            override fun keepUnverified(tempPath: String, fileName: String) {}
            override suspend fun pickAndImport(): ImportOutcome = ImportOutcome.Cancelled
        }
        var sees = false
        var screen: ByteArray? = null
        var looks = 0
        override val seesScreen: Boolean get() = sees
        override suspend fun screenshotJpeg(): ByteArray? { looks++; return screen }
        override suspend fun execute(command: QuickCommand): String? {
            executed += command
            return if (command is QuickCommand.OpenApp) "\"${command.appName}\" adında bir uygulama bulamadım" else null
        }
    }

    /**
     * Foreground scope on the test scheduler (backgroundScope work is not run by advanceUntilIdle).
     * It has its own Job so the endless speech-queue consumer does not keep runTest waiting.
     */
    private fun TestScope.controllerScope(): CoroutineScope = CoroutineScope(coroutineContext + Job())

    private fun setup(
        engine: LlmEngine = MockLlmEngine(tokenDelayMs = 0),
        scope: CoroutineScope,
        stt: SpeechInput? = null,
        mic: MicStream? = null,
        listenOnOpen: Boolean = false,
        handsFree: Boolean = true,
        speakTyped: Boolean = true,
    ): Triple<JarvisController, Bridge, Tts> {
        val tts = Tts()
        val bridge = Bridge(tts, stt, mic)
        val memory = InMemoryMemoryStore()
        val assistant = Assistant(engine, DefaultTools.create(memory, now), memory, now)
        // Listening at once when the app opens is tested on its own; the other tests start from a quiet app.
        // Continuous listening and spoken typed answers are switched on here (they were the defaults before
        // 1.26.11), so these tests keep checking the listening and the voice; the written start is tested on its own.
        val settings = SettingsStore(bridge.files).also { st ->
            st.update { it.copy(listenOnOpen = listenOnOpen, handsFree = handsFree, speakTyped = speakTyped) }
        }
        return Triple(JarvisController(scope, bridge, assistant, memory, settings), bridge, tts)
    }

    private class MemText : io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore {
        val m = mutableMapOf<String, String>()
        override fun read(name: String) = m[name]
        override fun write(name: String, text: String) { m[name] = text }
    }

    private fun learningSetup(
        scope: CoroutineScope,
        research: (suspend (List<String>) -> io.github.ahmetdurmus1218.jarvis.core.learning.ResearchNote?)? = null,
    ): Pair<JarvisController, io.github.ahmetdurmus1218.jarvis.core.learning.Learning> {
        val bridge = Bridge(Tts(), null)
        val memory = InMemoryMemoryStore()
        val learning = io.github.ahmetdurmus1218.jarvis.core.learning.Learning(MemText())
        val assistant = Assistant(MockLlmEngine(tokenDelayMs = 0), DefaultTools.create(memory, now), memory, now, learning = { learning })
        return JarvisController(scope, bridge, assistant, memory, SettingsStore(bridge.files), learning = learning, research = research) to learning
    }

    private fun studioSetup(
        scope: CoroutineScope,
        pictures: io.github.ahmetdurmus1218.jarvis.core.studio.picture.PictureMaker? = null,
    ): JarvisController {
        val bridge = Bridge(Tts(), null)
        val memory = InMemoryMemoryStore()
        val assistant = Assistant(MockLlmEngine(tokenDelayMs = 0), DefaultTools.create(memory, now), memory, now)
        val studio = io.github.ahmetdurmus1218.jarvis.ui.studio.StudioModel(
            io.github.ahmetdurmus1218.jarvis.core.studio.Studio(model = { null }, clock = { 0L }, pictures = { pictures }),
        )
        return JarvisController(scope, bridge, assistant, memory, SettingsStore(bridge.files), studio = studio)
    }

    /**
     * D102: a picture asked by voice. While it is drawn the big core stays (nothing jumps to the Studio);
     * when it is ready the message list comes up with the picture in it.
     */
    @Test
    fun aSpokenPictureIsDrawnWithTheBigCoreAndShownInTheChatWhenReady() = runTest {
        val scope = controllerScope()
        val c = studioSetup(scope, io.github.ahmetdurmus1218.jarvis.core.studio.picture.PictureMaker { _, _, _ ->
            kotlinx.coroutines.delay(10_000)
            byteArrayOf(1, 2, 3, 4)
        })
        val navs = mutableListOf<GuideNav>()
        val job = launch { c.guideNav.collect { navs += it } }
        runCurrent()
        // Asked aloud: the big core is up (Rick itself opens as the written chat since 1.26.11).
        c.setTyping(false)
        c.send("bir kedi resmi çiz")
        advanceTimeBy(5_000)
        runCurrent()
        val drawing = c.turns.value.last()
        assertFalse(drawing.done)
        assertTrue(drawing.working!!.startsWith(JarvisController.DRAWING), drawing.working)
        assertFalse(c.typing.value, "the big core stays while the picture is drawn")
        assertTrue(navs.isEmpty(), "nothing jumps to the Studio")
        advanceUntilIdle()
        val ready = c.turns.value.last()
        assertTrue(ready.done)
        assertEquals(io.github.ahmetdurmus1218.jarvis.core.studio.StudioScene.MODE_PICTURE, ready.drawing?.mode)
        assertTrue(c.typing.value && c.reveal.value, "ready: the message list shows the picture")
        assertTrue(navs.isEmpty())
        // Talking again brings the big core back.
        c.setTyping(false)
        assertFalse(c.reveal.value)
        job.cancel()
        scope.cancel()
    }

    @Test
    fun aSecondPictureWaitsAndDoesNotShowTheFirstPicturesProgress() = runTest {
        val scope = controllerScope()
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        var renders = 0
        val c = studioSetup(scope, io.github.ahmetdurmus1218.jarvis.core.studio.picture.PictureMaker { _, _, progress ->
            renders++
            progress(io.github.ahmetdurmus1218.jarvis.core.studio.picture.PictureProgress(
                io.github.ahmetdurmus1218.jarvis.core.studio.picture.PicturePipeline.Stage.DRAWING, 2, 8,
            ))
            if (renders == 1) gate.await()
            byteArrayOf(1, 2, 3, 4)
        })
        c.send("Bir kedi resmi çiz")
        runCurrent()
        c.sendTyped("Bir köpek resmi çiz")
        runCurrent()
        assertTrue(c.turns.value.first().working.orEmpty().contains("2/8"))
        assertEquals("Stüdyo sırasına alındı", c.turns.value.last().working)
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(2, renders)
        assertTrue(c.turns.value.all { it.done && it.drawing != null })
        scope.cancel()
    }

    @Test
    fun aDrawingAskedInTheChatStaysAvailableWithoutNavigatingAway() = runTest {
        val scope = controllerScope()
        val c = studioSetup(scope)
        val navs = mutableListOf<GuideNav>()
        val job = launch { c.guideNav.collect { navs += it } }
        runCurrent()
        c.send("Güneş sistemini çiz")
        advanceUntilIdle()
        assertTrue(navs.isEmpty(), "background completion should not navigate")
        val result = c.turns.value.last().drawing
        assertEquals("Güneş sistemi", result?.title)
        c.openDrawing(result)
        runCurrent()
        assertEquals(GuideNav.Open(io.github.ahmetdurmus1218.jarvis.core.router.Guide.Place.STUDIO_3D), navs.single())
        assertEquals("Güneş sistemi", c.studio!!.scene.value?.title)
        assertTrue(c.turns.value.last().done)
        // In the Studio, an edit goes to the drawing; outside it, "Mars'ı mavi yap" is a question like any other.
        c.studioFocus = true
        c.send("Mars'ı mavi yap")
        advanceUntilIdle()
        assertEquals(2, c.studio!!.history.value.size)
        assertEquals(1, navs.size) // already in the Studio: nothing to open
        job.cancel()
        scope.cancel()
    }

    /**
     * 1.26.11: whatever can be said into the Studio's microphone can be typed into its box. A command is done
     * as from the chat and its answer comes back; anything else is drawn, as before.
     */
    @Test
    fun commandsTypedInTheStudioWorkAsWhenSaid() = runTest {
        val scope = controllerScope()
        val c = studioSetup(scope)
        c.studioFocus = true
        assertFalse(c.studioCommand("Güneş sistemini çiz"))
        assertTrue(c.studioCommand("Saat kaç?"))
        assertTrue(c.studioCommand("Almancaya çevir: iyi geceler"))
        assertEquals(null, c.studioTyped("Güneş sistemini çiz"), "drawn, not sent to the chat")
        advanceUntilIdle()
        val drawn = c.turns.value.last().drawing
        assertEquals("Güneş sistemi", drawn?.title)
        assertEquals(1, c.studio!!.history.value.size)
        c.openDrawing(drawn)
        runCurrent()
        assertFalse(c.studioCommand("Mars'ı mavi yap"), "an edit of the drawing on the canvas")
        val id = c.studioTyped("Saat kaç?")
        advanceUntilIdle()
        assertTrue(id != null)
        assertEquals("Saat 14:05.", c.answerOf(id!!))
        assertEquals(1, c.studio!!.history.value.size, "the drawing was not touched")
        scope.cancel()
    }

    /** Every request of the chat typed in the Studio goes where it goes when said; what is only named is drawn. */
    @Test
    fun theStudioBoxTellsRequestsFromDrawings() = runTest {
        val scope = controllerScope()
        val c = studioSetup(scope)
        c.studioFocus = true
        val requests = listOf(
            "neşeli bir şarkı yap", "haberleri oku", "günün haberleri", "brifing ver", "internette ara: hava durumu", "nasılsın", "merhaba",
            "Ankara nedir", "Atatürk ne zaman doğdu", "12 çarpı 7", "3 dakika sonra haber ver", "feneri aç", "sat kaç", "Rick, saat kaç lütfen",
            "Fotosentezi açıkla", "bugün hava nasıl?", "kedi mi köpek mi daha akıllı?",
        )
        for (r in requests) assertTrue(c.studioCommand(r), "for the chat: $r")
        val drawings = listOf(
            "Güneş sistemini çiz", "eski bir kale", "tarihi bir cami", "kırmızı bir araba", "su molekülü", "iki katlı havuzlu ev", "kedi",
            "elma 3, armut 5 grafiği", "Fotosentez nasıl olur, şemasını göster", "Koşan bir at videosu yap", "gün batımında deniz",
        )
        for (d in drawings) assertFalse(c.studioCommand(d), "to draw: $d")
        // The Studio's own example ideas (StudioSection).
        for (e in listOf(
            "Gün batımında sahilde koşan beyaz bir at", "Karlı dağlarda ahşap bir kulübe", "Uzayda süzülen bir astronot",
            "Yağmurlu gecede İstanbul sokakları", "Kedinin yağlı boya portresi", "Fütüristik bir şehir", "DNA'yı 3D çiz", "Oksijen atomu çiz",
            "Su molekülünü göster", "Bir ev çiz", "3 kırmızı küp çiz", "Fotosentezi şemayla anlat", "Su döngüsünü şemayla çiz",
            "fikir -> taslak -> test -> yayın", "elma 3, armut 5, muz 2,5 grafiği", "Pazartesi 12, Salı 18, Çarşamba 9 grafiği",
        )) assertFalse(c.studioCommand(e), "to draw: $e")
        // Said and typed take the same way.
        for (r in listOf("nasılsın", "haberleri oku", "neşeli bir şarkı yap")) {
            val id = c.studioTyped(r)
            advanceUntilIdle()
            assertTrue(id != null && c.turns.value.none { it.user == "🎨 $r" }, r)
        }
        scope.cancel()
    }

    @Test
    fun overAPictureACommandIsNotTakenForAnEdit() = runTest {
        val scope = controllerScope()
        val c = studioSetup(scope)
        c.studioFocus = true
        c.studio!!.select(io.github.ahmetdurmus1218.jarvis.core.studio.StudioScene(title = "Kedi", mode = io.github.ahmetdurmus1218.jarvis.core.studio.StudioScene.MODE_PICTURE))
        for (r in listOf("Saat kaç?", "5 dakikalık zamanlayıcı kur", "nasılsın", "Ankara'nın nüfusu kaç", "feneri aç")) assertTrue(c.studioCommand(r), r)
        for (e in listOf("gece olsun", "başka bir tane", "perdeyi aç", "daha karanlık olsun", "ışığı aç", "yanına bir köpek ekle")) assertFalse(c.studioCommand(e), e)
        c.send("Saat kaç?")
        advanceUntilIdle()
        assertEquals("Saat 14:05.", c.answerOf(c.turns.value.last().id), "the same when it is said")
        scope.cancel()
    }

    @Test
    fun aLostUserGetsAGuideCardAndCanOpenItByVoice() = runTest {
        val scope = controllerScope()
        val c = studioSetup(scope)
        val navs = mutableListOf<GuideNav>()
        val job = launch { c.guideNav.collect { navs += it } }
        runCurrent()
        c.send("Model indirmeyi nereden yaparım")
        advanceUntilIdle()
        val card = c.turns.value.last()
        assertEquals(io.github.ahmetdurmus1218.jarvis.core.router.Guide.Place.MODELS, card.guide)
        assertTrue(card.scenes.single().sahne.ses.startsWith("Bunun yeri: Ayarlar → Modeller"))
        c.send("göster")
        advanceUntilIdle()
        assertEquals(GuideNav.Show(io.github.ahmetdurmus1218.jarvis.core.router.Guide.Place.MODELS), navs.last())
        c.send("aç")
        advanceUntilIdle()
        assertEquals(GuideNav.Open(io.github.ahmetdurmus1218.jarvis.core.router.Guide.Place.MODELS), navs.last())
        // A new request is not mistaken for an answer to the card.
        c.send("Ne yapabilirim burada?")
        advanceUntilIdle()
        assertEquals(io.github.ahmetdurmus1218.jarvis.core.router.Guide.tour, c.turns.value.last().guideMore)
        job.cancel()
        scope.cancel()
    }

    @Test
    fun aCorrectionIsLearnedInsteadOfAskedAsANewQuestion() = runTest {
        val scope = controllerScope()
        val (c, learning) = learningSetup(scope)
        c.send("En sevdiğim renk ne?")
        advanceUntilIdle()
        c.send("Hayır, doğrusu lacivert")
        advanceUntilIdle()
        assertEquals(2, c.turns.value.size)
        assertTrue("öğrendim" in c.turns.value.last().scenes.single().sahne.ses)
        assertEquals("Lacivert", learning.lessons().single().correction)
        assertEquals(-1, c.turns.value.first().feedback)
        // Next time the same question is answered from what was taught, even without a model.
        c.send("en sevdiğim renk ne")
        advanceUntilIdle()
        assertEquals("Bana öğrettiğiniz gibi: Lacivert", c.turns.value.last().scenes.single().sahne.ses)
        scope.cancel()
    }

    @Test
    fun thumbsDownMakesTheNextMessageTheRightAnswer() = runTest {
        val scope = controllerScope()
        val (c, learning) = learningSetup(scope)
        c.send("Kızımın okulu hangisi?")
        advanceUntilIdle()
        c.feedback(c.turns.value.last().id, good = false)
        c.send("Atatürk İlkokulu")
        advanceUntilIdle()
        assertEquals("Atatürk İlkokulu", learning.lessons().single().correction)
        // 👍 keeps a liked example.
        c.send("saat kaç")
        advanceUntilIdle()
        c.feedback(c.turns.value.last().id, good = true)
        assertTrue(learning.lessons().any { it.liked && it.question == "saat kaç" })
        assertEquals(1, c.turns.value.last().feedback)
        scope.cancel()
    }

    @Test
    fun idleReadingStartsOnlyAfterAQuietWhile() = runTest {
        val scope = controllerScope()
        var steps = 0
        val (c, _) = learningSetup(scope) { steps++; io.github.ahmetdurmus1218.jarvis.core.learning.ResearchNote(1, "Manisa", "Manisa", "Manisa", "Manisa bir şehirdir.") }
        advanceTimeBy(JarvisController.IDLE_CHECK_MS * 2 + 1)
        assertEquals(0, steps, "not yet: Rick was just used")
        advanceTimeBy(JarvisController.IDLE_CHECK_MS * 2)
        assertTrue(steps >= 1)
        assertEquals("📖 Boştayken okudum: Manisa", c.partialTranscript.value)
        c.settings.update { it.copy(selfLearning = false) }
        val before = steps
        advanceTimeBy(JarvisController.IDLE_CHECK_MS * 5)
        assertEquals(before, steps, "switched off: no reading")
        scope.cancel()
    }

    @Test
    fun conversationModeListensAgainUntilSilence() = runTest {
        val scope = controllerScope()
        val stt = ScriptedStt("saat kaç", "bugün ayın kaçı", null)
        val (c, _, tts) = setup(scope = scope, stt = stt)
        c.settings.update { it.copy(conversationMode = true) }
        c.startListening()
        advanceUntilIdle()
        // Two spoken questions answered hands-free, then silence ends the conversation.
        assertEquals(3, stt.starts)
        assertEquals(2, c.turns.value.size)
        assertEquals(2, tts.spoken.size)
        assertEquals(CoreMode.IDLE, c.mode.value)
        scope.cancel()
    }

    /** D94: typed, the core moves down for the message list; spoken, it is big again. Answers never move it. */
    @Test
    fun typingMovesTheCoreDownAndTalkingBringsItBack() = runTest {
        val scope = controllerScope()
        val stt = ScriptedStt("bugün ayın kaçı")
        val (c, _, _) = setup(scope = scope, stt = stt)
        assertEquals(true, c.typing.value, "Rick opens as the written chat (1.26.11)")
        c.sendTyped("saat kaç")
        advanceUntilIdle()
        assertEquals(true, c.typing.value, "typed: the message list")
        c.sendTyped("   ")
        assertEquals(1, c.turns.value.size, "nothing typed, nothing sent")
        c.startListening()
        advanceUntilIdle()
        assertEquals(false, c.typing.value, "spoken: the big core, and the answer did not move it back")
        assertEquals(2, c.turns.value.size)
        c.setTyping(true)
        assertEquals(true, c.typing.value)
        scope.cancel()
    }

    /** D95: pulled up the core stays big while typing (kept in the settings); pulled down, typing shrinks it again. */
    @Test
    fun thePulledCoreKeepsItsSize() = runTest {
        val scope = controllerScope()
        val (c, _, _) = setup(scope = scope)
        c.setCoreBig(true)
        assertEquals(true, c.settings.state.value.coreBig)
        assertEquals(false, c.typing.value)
        c.setCoreBig(false)
        assertEquals(false, c.settings.state.value.coreBig)
        assertEquals(true, c.typing.value, "pulled down: the message list")
        scope.cancel()
    }

    /** D95: flicked up, Rick goes to the notification bar only where there is one; a refusal changes nothing. */
    @Test
    fun rickGoesToThePocketOnlyWhereThereIsOne() = runTest {
        val scope = controllerScope()
        val (c, bridge, _) = setup(scope = scope)
        assertEquals(false, c.canPocket)
        assertEquals(false, c.toPocket())
        var entered = 0
        var allow = false
        bridge.pk = object : Pocket {
            override val label = "bildirim çubuğunda"
            override fun enter(): Boolean { entered++; return allow }
        }
        assertEquals(true, c.canPocket)
        assertEquals("bildirim çubuğunda", c.pocketLabel)
        assertEquals(false, c.toPocket(), "the platform refused")
        allow = true
        assertEquals(true, c.toPocket())
        assertEquals(2, entered)
        c.leavePocket()
        c.setAppVisible(true)
        scope.cancel()
    }

    @Test
    fun withoutConversationModeTheMicStaysOff() = runTest {
        val scope = controllerScope()
        val stt = ScriptedStt("saat kaç", "bugün ayın kaçı")
        val (c, _, _) = setup(scope = scope, stt = stt)
        c.startListening()
        advanceUntilIdle()
        assertEquals(1, stt.starts)
        assertEquals(1, c.turns.value.size)
        scope.cancel()
    }

    /** D166: everything new is reached by typing and by speaking alike; the same words, the same screen. */
    @Test
    fun rickOwnScreensOpenTypedAndSpoken() = runTest {
        fun own(a: io.github.ahmetdurmus1218.jarvis.core.router.AppAsk) = QuickCommand.Own(a)
        val wants = listOf(
            "araçları aç" to own(io.github.ahmetdurmus1218.jarvis.core.router.AppAsk.Tools),
            "kamerayla çevir" to own(io.github.ahmetdurmus1218.jarvis.core.router.AppAsk.TranslatePhoto),
            "tabelayı çevir" to own(io.github.ahmetdurmus1218.jarvis.core.router.AppAsk.TranslatePhoto),
            "kitaplığı aç" to own(io.github.ahmetdurmus1218.jarvis.core.router.AppAsk.Open(io.github.ahmetdurmus1218.jarvis.core.router.Guide.Place.LIBRARY)),
        )
        for (spoken in listOf(false, true)) for ((said, want) in wants + ("sudoku aç" to null)) {
            val scope = controllerScope()
            val (c, bridge, tts) = setup(scope = scope, stt = ScriptedStt(said), handsFree = false)
            val opened = mutableListOf<QuickCommand>()
            val watch = scope.launch { c.appCommands.collect { opened += it } }
            runCurrent()
            if (spoken) c.startListening() else c.send(said)
            advanceUntilIdle()
            assertEquals(1, opened.size, "$said (spoken: $spoken): $opened, ${bridge.executed}")
            if (want != null) assertEquals(want, opened.single(), said) else assertTrue(opened.single() is QuickCommand.Puzzle, said)
            assertTrue(bridge.executed.isEmpty(), "$said is not an app of the phone: ${bridge.executed}")
            assertTrue(c.turns.value.last().done && tts.spoken.isNotEmpty(), "$said is answered")
            watch.cancel(); scope.cancel()
        }
    }

    @Test
    fun whatWasDeletedComesBackInWords() = runTest {
        val scope = controllerScope()
        val (c, _, _) = setup(scope = scope, handsFree = false)
        c.send("geri al"); advanceUntilIdle()
        assertEquals("Geri alınacak bir şey yok.", c.turns.value.last().scenes.single().sahne.ses)
        var back = 0
        c.undos.offer("Silindi: Ekmek al") { back++ }
        c.send("geri al"); advanceUntilIdle()
        assertEquals(1, back)
        assertTrue("Ekmek al" in c.turns.value.last().scenes.single().sahne.ses)
        c.send("geri al"); advanceUntilIdle()
        assertEquals(1, back, "only once")
        scope.cancel()
    }

    @Test
    fun theAnswerIsCopiedAndTheQuestionAskedAgainInWords() = runTest {
        val scope = controllerScope()
        val (c, _, _) = setup(scope = scope, handsFree = false)
        val copied = mutableListOf<String>()
        scope.launch { c.copies.collect { copied += it } }
        runCurrent()
        c.send("cevabı kopyala"); advanceUntilIdle()
        assertTrue(copied.isEmpty())
        c.send("saat kaç"); advanceUntilIdle()
        c.send("cevabı kopyala"); advanceUntilIdle()
        assertTrue("14:05" in copied.single(), copied.toString())
        // The answer, not "Cevabı kopyaladım.", also the second time.
        c.send("bunu kopyala"); advanceUntilIdle()
        assertEquals(copied[0], copied[1])
        c.send("tekrar dene"); advanceUntilIdle()
        assertTrue("14:05" in c.turns.value.last().scenes.single().sahne.ses, c.turns.value.last().toString())
        scope.cancel()
    }

    @Test
    fun susEndsTheConversation() = runTest {
        val scope = controllerScope()
        val stt = ScriptedStt("tamam sus", "saat kaç")
        val (c, _, _) = setup(scope = scope, stt = stt)
        c.settings.update { it.copy(conversationMode = true) }
        c.startListening()
        advanceUntilIdle()
        assertEquals(1, stt.starts)
        scope.cancel()
    }

    @Test
    fun typedQuestionsDoNotOpenTheMic() = runTest {
        val scope = controllerScope()
        val stt = ScriptedStt("saat kaç")
        val (c, _, _) = setup(scope = scope, stt = stt)
        c.settings.update { it.copy(conversationMode = true) }
        c.send("Saat kaç?")
        advanceUntilIdle()
        assertEquals(0, stt.starts)
        scope.cancel()
    }

    @Test
    fun typedAndVoiceDraftsStopBeforeModelOrLink() = runTest {
        val scope = controllerScope()
        val (c, bridge, tts) = setup(scope = scope, stt = ScriptedStt("Ada'ya mail yaz: Örnek içerik"))
        c.lanLink = { error("A local draft must never consult the PC") }
        c.sendTyped("Ada'ya SMS at: Örnek içerik")
        advanceUntilIdle()
        c.startListening()
        advanceUntilIdle()
        assertEquals(listOf("SMS", "Gmail"), bridge.tasks.map { it.kind })
        assertTrue(bridge.executed.isEmpty())
        assertTrue(c.turns.value.none { it.user.contains("Örnek") })
        assertEquals(listOf("İptal edildi.", "İptal edildi."), tts.spoken)
        scope.cancel()
    }

    @Test
    fun quickCommandIsExecutedAndSpoken() = runTest {
        val scope = controllerScope()
        val (c, bridge, tts) = setup(scope = scope)
        c.send("Saat kaç?")
        advanceUntilIdle()
        val turn = c.turns.value.single()
        assertTrue(turn.done)
        assertEquals("Saat 14:05.", turn.scenes.single().sahne.ses)
        assertEquals(listOf<QuickCommand>(QuickCommand.TimeNow), bridge.executed)
        assertEquals(listOf("Saat 14:05."), tts.spoken)
        assertEquals(CoreMode.IDLE, c.mode.value)
        scope.cancel()
    }

    @Test
    fun platformErrorReplacesTheCannedAnswer() = runTest {
        val scope = controllerScope()
        val (c, _, tts) = setup(scope = scope)
        c.send("Spotifyı aç")
        advanceUntilIdle()
        val text = c.turns.value.single().scenes.single().sahne.ses
        assertTrue(text.contains("bulamadım"), text)
        assertEquals(listOf(text), tts.spoken)
        scope.cancel()
    }

    @Test
    fun llmReplyIsStreamedSpokenAndKeptAsJsonHistory() = runTest {
        val scope = controllerScope()
        var lastMessages: List<ChatMessage> = emptyList()
        val mock = MockLlmEngine(tokenDelayMs = 0)
        val spy = object : LlmEngine {
            override val id = "spy"
            override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> {
                lastMessages = messages
                return mock.stream(messages, config)
            }
        }
        val (c, _, tts) = setup(spy, scope)
        c.send("Merhaba Rick")
        advanceUntilIdle()
        assertEquals(listOf("Merhaba efendim, ben Rick. Her şey hazır."), tts.spoken)
        val first = c.turns.value.single()
        assertTrue(first.assistantText!!.contains("\"sahneler\""))
        c.send("Bana bir şey anlat")
        advanceUntilIdle()
        val history = lastMessages.filter { it.role == Role.ASSISTANT }
        assertEquals(1, history.size)
        assertTrue(history.single().content.startsWith("{"), "history must use the JSON reply format")
        scope.cancel()
    }

    @Test
    fun stopCommandSilencesSpeech() = runTest {
        val scope = controllerScope()
        val (c, _, tts) = setup(scope = scope)
        c.send("sus")
        advanceUntilIdle()
        assertEquals("Tamam, susuyorum.", c.turns.value.single().scenes.single().sahne.ses)
        assertTrue(tts.stops >= 1)
        assertTrue(tts.spoken.isEmpty())
        scope.cancel()
    }

    @Test
    fun newQuestionMarksUnfinishedTurnAsInterrupted() = runTest {
        val scope = controllerScope()
        val slow = object : LlmEngine {
            override val id = "slow"
            override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> = flow {
                delay(10_000)
                emit("{\"sahneler\":[{\"ses\":\"Geç cevap.\"}]}")
            }
        }
        val (c, _, _) = setup(slow, scope)
        c.send("Birinci soru")
        runCurrent()
        c.send("İkinci soru")
        runCurrent()
        val turns = c.turns.value
        assertTrue(turns[0].done && turns[0].interrupted)
        assertTrue(!turns[1].done)
        advanceUntilIdle()
        assertTrue(c.turns.value[1].done)
        scope.cancel()
    }

    // ---- offers ----

    private class WebBridge(tts: Tts, val body: String, gateReady: Boolean = true) : PlatformBridgeDelegate(Bridge(tts)) {
        val fetched = mutableListOf<String>()
        var closed = 0
        override val downloader = object : Downloader by b.downloader {
            override val state: StateFlow<DownloadState> = MutableStateFlow(if (gateReady) DownloadState.Ready("Kapı 1.1") else DownloadState.Unavailable)
        }
        override val web = object : WebGate {
            override suspend fun fetch(url: String): WebFetch { fetched += url; return WebFetch.Ok(body, "tr.wikipedia.org", body.length.toLong()) }
            override suspend fun done() { closed++ }
        }
    }

    /** Forwards everything to [b]; tests override single members. */
    private open class PlatformBridgeDelegate(val b: Bridge) : PlatformBridge by b

    @Test
    fun aNeedIsOfferedAndDoneOnlyAfterYes() = runTest {
        val scope = controllerScope()
        val (c, bridge, tts) = setup(scope = scope)
        c.send("Burası çok karanlık")
        advanceUntilIdle()
        assertEquals("Feneri açayım mı?", c.turns.value.last().scenes.single().sahne.ses)
        assertTrue(bridge.executed.isEmpty(), "nothing happens before the answer")
        c.send("evet")
        advanceUntilIdle()
        assertEquals(1, bridge.executed.size)
        assertEquals(true, c.turns.value[0].offerAnswer)
        assertTrue(tts.spoken.last().contains("Fener"), tts.spoken.last())
        // A "no" does nothing, and a new question just moves on.
        c.send("Ben artık yatıyorum")
        advanceUntilIdle()
        c.send("hayır")
        advanceUntilIdle()
        assertEquals(1, bridge.executed.size)
        assertEquals("Peki, yapmıyorum.", c.turns.value.last().scenes.single().sahne.ses)
        scope.cancel()
    }

    @Test
    fun anApprovedWebSearchSendsOnlyTheQueryAndIsLogged() = runTest {
        val scope = controllerScope()
        val tts = Tts()
        val body = """{"query":{"pages":[{"title":"Atatürk","index":1,"extract":"Mustafa Kemal Atatürk, Türkiye Cumhuriyeti'nin kurucusudur. 1881'de doğdu."}]}}"""
        val bridge = WebBridge(tts, body)
        val memory = InMemoryMemoryStore()
        val assistant = Assistant(MockLlmEngine(tokenDelayMs = 0), DefaultTools.create(memory, now), memory, now, webOffer = { true })
        val files = Files()
        val log = NetworkLogStore(files)
        val c = JarvisController(scope, bridge, assistant, memory, SettingsStore(files), netLog = log)
        c.send("Atatürk kimdir?")
        advanceUntilIdle()
        val offerTurn = c.turns.value.last()
        assertTrue(offerTurn.offer is io.github.ahmetdurmus1218.jarvis.core.assistant.Offer.WebLookup)
        assertTrue(bridge.fetched.isEmpty())
        c.answerOffer(offerTurn.id, true)
        advanceUntilIdle()
        assertEquals(1, bridge.fetched.size)
        assertEquals("Atatürk", io.github.ahmetdurmus1218.jarvis.core.assistant.OnlineWikipedia.queryOf(bridge.fetched.single()))
        assertEquals(1, bridge.closed, "the gate is closed after the search")
        val answer = c.turns.value.last()
        assertTrue(answer.scenes.single().sahne.ses.startsWith("Mustafa Kemal Atatürk"), answer.scenes.single().sahne.ses)
        assertEquals("web", answer.kaynaklar.single().tur)
        assertEquals("tamam", log.events.value.single().result)
        scope.cancel()
    }

    @Test
    fun fullOfflineModeNeverGoesOut() = runTest {
        val scope = controllerScope()
        val tts = Tts()
        val bridge = WebBridge(tts, "{}")
        val memory = InMemoryMemoryStore()
        val assistant = Assistant(MockLlmEngine(tokenDelayMs = 0), DefaultTools.create(memory, now), memory, now, webOffer = { true })
        val files = Files()
        val settings = SettingsStore(files)
        settings.update { it.copy(fullOffline = true) }
        val c = JarvisController(scope, bridge, assistant, memory, settings)
        c.send("Atatürk kimdir?")
        advanceUntilIdle()
        c.send("evet bak")
        advanceUntilIdle()
        assertTrue(bridge.fetched.isEmpty())
        assertTrue(c.turns.value.last().scenes.single().sahne.ses.contains("çevrimdışı"))
        scope.cancel()
    }

    private fun webSetup(scope: CoroutineScope, body: String, gateReady: Boolean = true): Triple<JarvisController, WebBridge, NetworkLogStore> {
        val bridge = WebBridge(Tts(), body, gateReady)
        val memory = InMemoryMemoryStore()
        val assistant = Assistant(MockLlmEngine(tokenDelayMs = 0), DefaultTools.create(memory, now), memory, now, webOffer = { gateReady }, browserOffer = { true })
        val files = Files()
        val log = NetworkLogStore(files)
        return Triple(JarvisController(scope, bridge, assistant, memory, SettingsStore(files), netLog = log), bridge, log)
    }

    @Test
    fun goOnlineInPlainWordsIsAYes() = runTest {
        val scope = controllerScope()
        val body = """{"query":{"pages":[{"title":"Atatürk","index":1,"extract":"Mustafa Kemal Atatürk, Türkiye Cumhuriyeti'nin kurucusudur. 1881'de doğdu."}]}}"""
        val (c, bridge, _) = webSetup(scope, body)
        c.send("Atatürk kimdir?")
        advanceUntilIdle()
        c.send("Online ol, onay verdim, bak")
        advanceUntilIdle()
        assertEquals("Atatürk", io.github.ahmetdurmus1218.jarvis.core.assistant.OnlineWikipedia.queryOf(bridge.fetched.single()))
        assertTrue(c.turns.value.last().scenes.single().sahne.ses.startsWith("Mustafa Kemal"))
        // Said straight away, without an offer first.
        c.send("internette Çanakkale Savaşı ara")
        advanceUntilIdle()
        assertEquals("Çanakkale Savaşı", io.github.ahmetdurmus1218.jarvis.core.assistant.OnlineWikipedia.queryOf(bridge.fetched.last()))
        scope.cancel()
    }

    @Test
    fun withoutTheGateTheBrowserIsOfferedAndTheReasonSaid() = runTest {
        val scope = controllerScope()
        val (c, bridge, log) = webSetup(scope, "{}", gateReady = false)
        c.send("internette Çanakkale Savaşı ara")
        advanceUntilIdle()
        val turn = c.turns.value.last()
        assertTrue(turn.scenes.single().sahne.ses.contains("Rick Kapı"), turn.scenes.single().sahne.ses)
        assertTrue(bridge.fetched.isEmpty())
        c.send("evet")
        advanceUntilIdle()
        val google = QuickCommand.Device(io.github.ahmetdurmus1218.jarvis.core.device.DeviceAction.OpenIn(io.github.ahmetdurmus1218.jarvis.core.device.OutsideApp.GOOGLE, "Çanakkale Savaşı"))
        assertEquals(listOf<QuickCommand>(google), (bridge.b as Bridge).executed)
        assertEquals("google.com", log.events.value.single().host)
        scope.cancel()
    }

    @Test
    fun youTubeGetsTheSongAndAVagueAskGetsAQuestion() = runTest {
        val scope = controllerScope()
        val (c, bridge, log) = webSetup(scope, "{}")
        val executed = (bridge.b as Bridge).executed
        c.send("YouTube'dan Tarkan Şımarık aç")
        advanceUntilIdle()
        val yt = io.github.ahmetdurmus1218.jarvis.core.device.OutsideApp.YOUTUBE
        assertEquals(QuickCommand.Device(io.github.ahmetdurmus1218.jarvis.core.device.DeviceAction.OpenIn(yt, "Tarkan Şımarık")), executed.single())
        assertEquals("youtube.com", log.events.value.single().host)
        c.send("YouTube'dan şu müziği aç")
        advanceUntilIdle()
        assertTrue(c.turns.value.last().scenes.single().sahne.ses.contains("Hangisini"))
        assertEquals(1, executed.size)
        c.send("Sezen Aksu Gidiyorum")
        advanceUntilIdle()
        assertEquals(QuickCommand.Device(io.github.ahmetdurmus1218.jarvis.core.device.DeviceAction.OpenIn(yt, "Sezen Aksu Gidiyorum")), executed.last())
        assertTrue(c.turns.value.last().scenes.single().sahne.ses.contains("Sezen Aksu Gidiyorum"))
        scope.cancel()
    }

    @Test
    fun voiceGenderIsReadOnlyWhenTheEngineSaysIt() {
        assertEquals(VoiceGender.KADIN, VoiceGender.guess("tr-TR-language#female_1-local"))
        assertEquals(VoiceGender.ERKEK, VoiceGender.guess("tr-TR-language#male_2-local"))
        assertEquals(VoiceGender.KADIN, VoiceGender.guess("tur-tr-f01"))
        assertEquals(VoiceGender.ERKEK, VoiceGender.guess("tur-tr-m00 embedded"))
        assertEquals(null, VoiceGender.guess("tr-tr-x-cfs-local"))
    }

    @Test
    fun theNewsIsReadAfterTheApprovalAndLogged() = runTest {
        val scope = controllerScope()
        val rss = """<rss><channel><item><title>Meclis'te yeni bütçe görüşmeleri başladı</title><link>https://www.bbc.com/turkce/a1</link></item>
            <item><title>Deprem bölgesinde konut teslimleri sürüyor</title><link>https://www.bbc.com/turkce/a2</link></item></channel></rss>"""
        val (c, bridge, log) = webSetup(scope, rss)
        c.send("Günün haberleri")
        advanceUntilIdle()
        assertEquals(io.github.ahmetdurmus1218.jarvis.core.assistant.OnlineNews.URL, bridge.fetched.single())
        val turn = c.turns.value.last()
        assertEquals("Meclis'te yeni bütçe görüşmeleri başladı.", turn.scenes[1].sahne.ses)
        assertEquals("Günün haberleri (BBC Türkçe)", log.events.value.single().what)
        // Offered on waking up: nothing goes out before the yes.
        c.offerNews("Günaydın.")
        advanceUntilIdle()
        assertEquals(1, bridge.fetched.size)
        assertTrue(c.turns.value.last().scenes.single().sahne.ses.endsWith("Günün haberlerini okuyayım mı?"))
        c.send("evet")
        advanceUntilIdle()
        assertEquals(2, bridge.fetched.size)
        scope.cancel()
    }

    private class MusicBridge(tts: Tts, var playing: Boolean) : PlatformBridgeDelegate(Bridge(tts)) {
        override fun mediaPlaying() = playing
    }

    @Test
    fun handsChangeTheSongWhileMusicPlaysAndTurnThePageOtherwise() = runTest {
        val scope = controllerScope()
        val bridge = MusicBridge(Tts(), playing = true)
        val memory = InMemoryMemoryStore()
        val c = JarvisController(scope, bridge, Assistant(MockLlmEngine(tokenDelayMs = 0), DefaultTools.create(memory, now), memory, now), memory, SettingsStore(Files()))
        val pages = mutableListOf<Int>()
        assertEquals("⏭ Sonraki şarkı", c.onHand(io.github.ahmetdurmus1218.jarvis.core.vision.HandCommand.NEXT) { pages += it })
        assertEquals("⏸ Durdurdum", c.onHand(io.github.ahmetdurmus1218.jarvis.core.vision.HandCommand.PAUSE_PLAY) { pages += it })
        advanceUntilIdle()
        val executed = (bridge.b as Bridge).executed.map { (it as QuickCommand.Device).action }
        assertEquals(
            listOf(io.github.ahmetdurmus1218.jarvis.core.device.DeviceAction.Media(io.github.ahmetdurmus1218.jarvis.core.device.MediaKey.NEXT), io.github.ahmetdurmus1218.jarvis.core.device.DeviceAction.Media(io.github.ahmetdurmus1218.jarvis.core.device.MediaKey.PAUSE)),
            executed,
        )
        // Paused by the hand: the next ✋ plays again. No music: swipes turn Rick's page.
        bridge.playing = false
        assertEquals("▶ Devam", c.onHand(io.github.ahmetdurmus1218.jarvis.core.vision.HandCommand.PAUSE_PLAY) { pages += it })
        assertEquals("⬇ Sonraki sayfa", c.onHand(io.github.ahmetdurmus1218.jarvis.core.vision.HandCommand.NEXT) { pages += it })
        assertEquals("⬆ Yukarı", c.onHand(io.github.ahmetdurmus1218.jarvis.core.vision.HandCommand.SCROLL_UP) { pages += it })
        assertEquals(listOf(1, -1), pages)
        // Over other apps there is no page: nothing to do.
        assertEquals(null, c.onHand(io.github.ahmetdurmus1218.jarvis.core.vision.HandCommand.NEXT, null))
        assertEquals("🔊 Ses +", c.onHand(io.github.ahmetdurmus1218.jarvis.core.vision.HandCommand.VOLUME_UP, null))
        scope.cancel()
    }

    @Test
    fun goingBackDoesNotCoverTheAnswerAndNothingStaysStuck() = runTest {
        val scope = controllerScope()
        val stuck = object : LlmEngine {
            override val id = "stuck"
            // A trickle that never ends: the model's own 40 s limits (D137) never fire, so the controller's last stop is tested.
            override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> = flow { while (true) { delay(20_000L); emit(" ") } }
        }
        val (c, _, _) = setup(engine = stuck, scope = scope)
        val commands = mutableListOf<QuickCommand>()
        val collector = scope.launch { c.appCommands.collect { commands += it } }
        c.send("Atatürk kimdir")
        advanceTimeBy(1_000)
        assertEquals(CoreMode.THINKING, c.mode.value)
        // Stuck for minutes: Rick stops by itself and says so.
        advanceTimeBy(JarvisController.STUCK_THINKING_MS + 1_000)
        assertEquals(CoreMode.IDLE, c.mode.value)
        assertTrue(c.partialTranscript.value.contains("uzun sürdü"), c.partialTranscript.value)
        // "geri" / "ana ekran" move around without a new turn over the answer.
        val turns = c.turns.value.size
        c.send("geri")
        c.send("ana ekran")
        advanceUntilIdle()
        assertEquals(turns, c.turns.value.size)
        assertEquals(listOf<QuickCommand>(QuickCommand.Back, QuickCommand.MainScreen), commands)
        collector.cancel()
        scope.cancel()
    }
    @Test
    fun aSilentModelIsAnsweredHonestlyAfter40Seconds() = runTest {
        val scope = controllerScope()
        val silent = object : LlmEngine {
            override val id = "silent"
            override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> = flow { delay(10 * 60_000L); emit("{}") }
        }
        val (c, _, _) = setup(engine = silent, scope = scope)
        try {
            c.send("naber")
            advanceTimeBy(30_000)
            assertEquals(CoreMode.THINKING, c.mode.value, "still waiting at 30 s")
            advanceTimeBy(12_000)
            runCurrent()
            val turn = c.turns.value.last()
            assertTrue(turn.done, turn.toString())
            assertTrue(turn.scenes.any { "40 saniyedir cevap vermiyor" in it.sahne.ses }, turn.toString())
        } finally {
            scope.cancel()
        }
    }

    // ---- hands-free standby ----

    /** Long enough for standby to open the microphone after Rick fell idle. */
    private val OPENS = JarvisController.STANDBY_DELAY_MS + 700

    @Test
    fun openingTheAppStartsListeningAtOnce() = runTest {
        val scope = controllerScope()
        val stt = OwnStt(ArrayDeque(), "saat kaç")
        val (c, _, tts) = setup(scope = scope, stt = stt, mic = FakeMic(), listenOnOpen = true)
        try {
            c.setAppVisible(true)
            advanceTimeBy(JarvisController.OPEN_LISTEN_DELAY_MS + 100)
            assertEquals(1, stt.starts, "the microphone opened by itself")
            advanceTimeBy(2_000)
            assertEquals(listOf("saat kaç"), c.turns.value.map { it.user })
            assertEquals(1, tts.spoken.size)
            // Only opening the app listens: telling it again that it is visible does not.
            advanceTimeBy(5_000)
            val before = stt.starts
            c.setAppVisible(true)
            advanceTimeBy(JarvisController.OPEN_LISTEN_DELAY_MS + 100)
            assertEquals(before, stt.starts, "still visible: no new start")
        } finally {
            c.setAppVisible(false)
            scope.cancel()
        }
    }

    @Test
    fun aControllerStartsOnADispatcherThatRunsCoroutinesAtOnce() = runTest {
        // Compose's own scope runs a launched coroutine immediately: everything init touches must exist by then.
        val scope = CoroutineScope(kotlinx.coroutines.test.UnconfinedTestDispatcher(testScheduler) + Job())
        val mic = FakeMic()
        val (c, _, _) = setup(scope = scope, stt = OwnStt(ArrayDeque()), mic = mic)
        c.setAppVisible(true)
        advanceTimeBy(OPENS)
        assertTrue(mic.open)
        c.setAppVisible(false)
        scope.cancel()
    }

    @Test
    fun sayingTheNameAsksWithoutTouchingAnything() = runTest {
        val scope = controllerScope()
        val mic = FakeMic()
        val stt = OwnStt(ArrayDeque(listOf("Rick, saat kaç")))
        val (c, _, tts) = setup(scope = scope, stt = stt, mic = mic)
        c.setAppVisible(true)
        advanceTimeBy(OPENS)
        assertTrue(mic.open, "standby opens the microphone by itself")
        assertTrue(c.standby.value)
        mic.hear(quiet(1_000), voice(1_200), quiet(1_500))
        advanceTimeBy(OPENS)
        assertEquals(listOf("Saat kaç"), c.turns.value.map { it.user })
        assertEquals(1, tts.spoken.size)
        assertEquals(0, stt.starts, "no follow-up microphone: the next request needs the name again")
        // Afterwards Rick waits for its name again.
        advanceTimeBy(3_000)
        assertTrue(mic.open)
        c.setAppVisible(false)
        scope.cancel()
    }

    /** A speaker model that hears whoever [who] names: "owner" or anyone else. */
    private class FakeEar(var who: String = "owner") : VoiceEar {
        var prints = 0
        override fun cleans() = false
        override fun knowsVoices() = true
        override val speakerModel = "fake-ear"
        override suspend fun clean(samples: FloatArray): FloatArray? = null
        override suspend fun print(samples: FloatArray): FloatArray? {
            prints++
            return if (who == "owner") floatArrayOf(1f, 0f, 0f) else floatArrayOf(0f, 1f, 0f)
        }
    }

    private fun lockedSetup(scope: CoroutineScope, stt: OwnStt, mic: FakeMic, ear: FakeEar): JarvisController {
        val (c, bridge, _) = setup(scope = scope, stt = stt, mic = mic)
        bridge.ear = ear
        c.setOnlyMyVoice(true)
        c.ownerVoices.save(io.github.ahmetdurmus1218.jarvis.core.stt.OwnerVoice("fake-ear", 3, listOf(1f, 0f, 0f)))
        return c
    }

    @Test
    fun onlyMyVoiceDropsAStrangersCallUnheard() = runTest {
        val scope = controllerScope()
        val mic = FakeMic()
        val stt = OwnStt(ArrayDeque(listOf("Rick, saat kaç")))
        val ear = FakeEar(who = "stranger")
        val c = lockedSetup(scope, stt, mic, ear)
        try {
            c.setAppVisible(true)
            advanceTimeBy(OPENS)
            mic.hear(quiet(1_000), voice(1_200), quiet(1_500))
            advanceTimeBy(OPENS)
            assertEquals(1, ear.prints, "the voice was checked")
            assertEquals(0, stt.decoded, "someone else's speech is never even written down")
            assertTrue(c.turns.value.isEmpty())
        } finally {
            c.setAppVisible(false)
            scope.cancel()
        }
    }

    @Test
    fun onlyMyVoiceStillAnswersTheOwner() = runTest {
        val scope = controllerScope()
        val mic = FakeMic()
        val stt = OwnStt(ArrayDeque(listOf("Rick, saat kaç")))
        val ear = FakeEar(who = "owner")
        val c = lockedSetup(scope, stt, mic, ear)
        try {
            c.setAppVisible(true)
            advanceTimeBy(OPENS)
            mic.hear(quiet(1_000), voice(1_200), quiet(1_500))
            advanceTimeBy(OPENS)
            assertEquals(listOf("Saat kaç"), c.turns.value.map { it.user })
        } finally {
            c.setAppVisible(false)
            scope.cancel()
        }
    }

    @Test
    fun withTheLockOffNoVoiceIsChecked() = runTest {
        val scope = controllerScope()
        val mic = FakeMic()
        val stt = OwnStt(ArrayDeque(listOf("Rick, saat kaç")))
        val ear = FakeEar(who = "stranger")
        val c = lockedSetup(scope, stt, mic, ear)
        try {
            c.setOnlyMyVoice(false)
            c.setAppVisible(true)
            advanceTimeBy(OPENS)
            mic.hear(quiet(1_000), voice(1_200), quiet(1_500))
            advanceTimeBy(OPENS)
            assertEquals(0, ear.prints)
            assertEquals(listOf("Saat kaç"), c.turns.value.map { it.user })
        } finally {
            c.setAppVisible(false)
            scope.cancel()
        }
    }

    private class AttachmentFiles(private val pdfDelay: Long = 0) : FileWorks {
        override suspend fun pick(): GivenFile? = null
        override fun can(job: FileTasks.Job) = true
        override suspend fun read(file: GivenFile, maxSeconds: Int) = null
        override suspend fun bytes(file: GivenFile, max: Long) = byteArrayOf(1, 2)
        override suspend fun text(file: GivenFile) = "Örnek belgenin kaynak metni."
        override suspend fun imageToPdf(file: GivenFile): MadeFile {
            delay(pdfDelay)
            return MadeFile("ornek.pdf", "İndirilenler/Rick/ornek.pdf")
        }
        override suspend fun extractAudio(file: GivenFile, format: FileTasks.AudioFormat, progress: (String) -> Unit): MadeFile = error("unused")
        override suspend fun toMp4(file: GivenFile, progress: (String) -> Unit): MadeFile = error("unused")
        override suspend fun burn(file: GivenFile, cues: List<Subtitles.Cue>, progress: (String) -> Unit): MadeFile = error("unused")
        override suspend fun slides(name: String, cards: List<SlideCard>, voice: Recorded?, progress: (String) -> Unit): MadeFile = error("unused")
        override suspend fun dub(file: GivenFile, voice: Recorded, progress: (String) -> Unit): MadeFile = error("unused")
        override suspend fun saveText(name: String, text: String): MadeFile = error("unused")
    }

    @Test
    fun labPhotoUsesLiteralOnDeviceOcrWithoutAnyModel() = runTest {
        val scope = controllerScope()
        val (c, bridge, _) = setup(scope = scope)
        bridge.attachments = AttachmentFiles()
        bridge.reader = object : TextReader {
            override suspend fun read(jpeg: ByteArray) = PhotoText.Reading(
                "Ferritin: 8,20 ng/mL 13–150\nHemoglobin: 11,20 g/dL 12–16", 92,
            )
        }
        try {
            c.giveFile(GivenFile("ornek.png", "image/png", "fake"))
            c.sendTyped("Tahlili açıkla")
            advanceUntilIdle()
            val turn = c.turns.value.last()
            assertTrue(turn.done && !turn.interrupted, turn.toString())
            assertTrue(turn.detay.orEmpty().contains("8,20 ng/mL"), turn.toString())
            assertTrue(turn.detay.orEmpty().contains("13 – 150"), turn.toString())
            assertTrue(turn.detay.orEmpty().contains("asıl raporla"), turn.toString())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun unreadableOrSlowLabPhotoNeverInventsValuesOrWaitsForGlobalStop() = runTest {
        val scope = controllerScope()
        val (c, bridge, _) = setup(scope = scope)
        bridge.attachments = AttachmentFiles()
        bridge.reader = object : TextReader {
            override suspend fun read(jpeg: ByteArray): PhotoText.Reading {
                delay(120_000)
                error("timeout must cancel OCR")
            }
        }
        try {
            c.giveFile(GivenFile("ornek.png", "image/png", "fake"))
            c.sendTyped("Tahlili açıkla")
            runCurrent()
            assertTrue(c.turns.value.last().working.orEmpty().contains("okuyorum"))
            advanceTimeBy(FileDesk.IMAGE_OCR_MS + 1)
            runCurrent()
            val turn = c.turns.value.last()
            assertTrue(turn.done && !turn.interrupted, turn.toString())
            assertTrue(turn.scenes.any { "zamanında tamamlanmadı" in it.sahne.ses })
            assertEquals(null, turn.working)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun fromChatCanReadAnImageThenMakeAnOpenablePdfWithoutLosingJobOnNavigation() = runTest {
        val scope = controllerScope()
        val (c, bridge, _) = setup(scope = scope)
        bridge.attachments = AttachmentFiles(pdfDelay = 200)
        bridge.reader = object : TextReader {
            override suspend fun read(jpeg: ByteArray) = PhotoText.Reading("Örnek: 12,30", 93)
        }
        try {
            c.giveFile(GivenFile("ornek.png", "image/png", "fake"))
            c.sendTyped("Resmi oku")
            advanceUntilIdle()
            assertTrue(c.turns.value.last().detay.orEmpty().contains("12,30"))
            c.sendTyped("PDF’e çevir")
            runCurrent()
            assertTrue(c.turns.value.last().working.orEmpty().contains("PDF"))
            c.setAppVisible(false)
            advanceUntilIdle()
            c.setAppVisible(true)
            val result = c.turns.value.last()
            assertTrue(result.done && !result.interrupted)
            assertEquals("İndirilenler/Rick/ornek.pdf", result.made.single().where)
        } finally {
            c.setAppVisible(false)
            scope.cancel()
        }
    }

    @Test
    fun aPhotosWritingIsReadOutWordForWord() = runTest {
        val scope = controllerScope()
        val (c, bridge, _) = setup(scope = scope)
        var reads = 0
        bridge.reader = object : TextReader {
            override suspend fun read(jpeg: ByteArray): io.github.ahmetdurmus1218.jarvis.core.vision.PhotoText.Reading {
                reads++
                return io.github.ahmetdurmus1218.jarvis.core.vision.PhotoText.Reading("Son kullanma: 12.03.2027", 92)
            }
        }
        try {
            c.askAboutImage("Ne yazıyor?", byteArrayOf(1, 2))
            advanceUntilIdle()
            assertEquals(1, reads)
            val turn = c.turns.value.single()
            assertTrue("Son kullanma: 12.03.2027" in turn.detay.orEmpty(), turn.toString())
            assertEquals(null, turn.error)
        } finally {
            scope.cancel()
        }
    }

    /** A brain that translates what it is given, for "ÇEVİR" (D152). */
    private class Translating : LlmEngine {
        override val id = "test-brain"
        val asked = mutableListOf<String>()
        override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> = kotlinx.coroutines.flow.flow {
            val user = messages.last().content
            asked += user
            emit(user.lines().filter { it.startsWith("[") }.joinToString("\n") { l -> if ("rauchen" in l) l.substringBefore(']') + "] Sigara içmek yasaktır" else l.substringBefore(']') + "] Dikkat" })
        }
    }

    private class SignOf(vararg val lines: String) : TextReader {
        var signs = 0
        override suspend fun read(jpeg: ByteArray) = io.github.ahmetdurmus1218.jarvis.core.vision.PhotoText.Reading("zy ya mill", 30)
        override suspend fun readSign(jpeg: ByteArray): TextReader.Sign {
            signs++
            val blocks = lines.mapIndexed { i, l -> io.github.ahmetdurmus1218.jarvis.core.vision.SignReader.Block(l, 0.1f, 0.1f + i * 0.2f, 0.8f, 0.1f) }
            return TextReader.Sign(io.github.ahmetdurmus1218.jarvis.core.vision.SignReader.Reading(blocks, 93, io.github.ahmetdurmus1218.jarvis.core.vision.SignReader.Script.LATIN).takeIf { blocks.isNotEmpty() }, byteArrayOf(9))
        }
    }

    @Test
    fun aSignIsTranslatedOverItsPhoto() = runTest {
        val scope = controllerScope()
        val brain = Translating()
        val (c, bridge, tts) = setup(engine = brain, scope = scope)
        bridge.reader = SignOf("ACHTUNG", "Hier ist das Rauchen verboten, bitte nicht rauchen")
        try {
            c.askAboutImage(io.github.ahmetdurmus1218.jarvis.core.vision.PhotoTranslate.QUESTION, byteArrayOf(1, 2))
            advanceUntilIdle()
            val turn = c.turns.value.single()
            assertTrue(turn.done && turn.error == null, turn.toString())
            assertEquals("Dikkat. Sigara içmek yasaktır.", turn.scenes.single().sahne.ses)
            assertEquals(listOf("Dikkat", "Sigara içmek yasaktır"), turn.photo!!.pairs.map { it.text })
            assertTrue("Almanca → Türkçe" in turn.detay.orEmpty(), turn.detay.orEmpty())
            assertTrue(tts.spoken.any { "Sigara" in it })
            // A chat of many photos keeps only the last ones.
            repeat(6) { c.askAboutImage("çevir", byteArrayOf(1)); advanceUntilIdle() }
            assertEquals(4, c.turns.value.count { it.photo != null })
            assertTrue(c.turns.value.last().photo != null)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun readingAskedForTriesTheOtherAlphabetsToo() = runTest {
        val scope = controllerScope()
        val (c, bridge, _) = setup(scope = scope)
        val reader = SignOf("Выход")
        bridge.reader = reader
        try {
            c.askAboutImage("Buradaki yazıyı oku.", byteArrayOf(1))
            advanceUntilIdle()
            assertTrue("Выход" in c.turns.value.last().detay.orEmpty(), c.turns.value.last().toString())
            c.askAboutImage("Bu ne?", byteArrayOf(1)) // not asked to read: not a second longer
            advanceUntilIdle()
            assertEquals(1, reader.signs)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun aSignWithoutAPhotoAndThePuzzlesOpenTheRightPlace() = runTest {
        val scope = controllerScope()
        val brain = Translating()
        val (c, bridge, _) = setup(engine = brain, scope = scope)
        val opened = mutableListOf<QuickCommand>()
        val watch = scope.launch { c.appCommands.collect { opened += it } }
        try {
            advanceTimeBy(10)
            c.send("tabelayı çevir")
            advanceUntilIdle()
            assertEquals(listOf<QuickCommand>(QuickCommand.Own(io.github.ahmetdurmus1218.jarvis.core.router.AppAsk.TranslatePhoto)), opened.toList(), "the camera opens at once (D166)")
            c.send("fotoğraftaki yazıyı Türkçeye çevir")
            advanceUntilIdle()
            assertEquals(io.github.ahmetdurmus1218.jarvis.core.router.Guide.Place.TRANSLATE, c.turns.value.last().guide)
            assertTrue(brain.asked.isEmpty(), "those words are not translated")
            c.send("Rick, zor bir sudoku aç")
            advanceUntilIdle()
            val ask = io.github.ahmetdurmus1218.jarvis.core.puzzles.PuzzleKind.Ask(io.github.ahmetdurmus1218.jarvis.core.puzzles.PuzzleKind.SUDOKU, io.github.ahmetdurmus1218.jarvis.core.puzzles.Level.HARD)
            assertTrue((opened + listOfNotNull(c.takeWaitingScreen())).contains(QuickCommand.Puzzle(ask)), opened.toString())
            assertTrue(bridge.executed.none { it is QuickCommand.OpenApp }, "not a program called sudoku")
            assertTrue("Sudoku" in c.turns.value.last().scenes.first().sahne.ses)
        } finally {
            watch.cancel()
            scope.cancel()
        }
    }

    @Test
    fun talkWithoutTheNameIsDroppedAndStandbyGoesOn() = runTest {
        val scope = controllerScope()
        val mic = FakeMic()
        val stt = OwnStt(ArrayDeque(listOf("bugün hava çok güzel", "İzlediğiniz için teşekkürler")))
        val (c, _, tts) = setup(scope = scope, stt = stt, mic = mic)
        c.setAppVisible(true)
        advanceTimeBy(OPENS)
        mic.hear(quiet(500), voice(1_000), quiet(1_500))
        advanceTimeBy(OPENS + JarvisController.STANDBY_BACKOFF_MS[1])
        assertTrue(mic.open)
        mic.hear(quiet(500), voice(1_000), quiet(1_500))
        // The more talk in a row that is not for Rick, the longer standby waits before it listens again.
        advanceTimeBy(OPENS + JarvisController.STANDBY_BACKOFF_MS[1])
        assertTrue(!mic.open, "a noisy room does not keep the recognizer busy")
        advanceTimeBy(JarvisController.STANDBY_BACKOFF_MS[2])
        assertEquals(2, stt.decoded)
        assertTrue(c.turns.value.isEmpty())
        assertTrue(tts.spoken.isEmpty())
        assertEquals("", c.partialTranscript.value)
        assertTrue(mic.open)
        c.setAppVisible(false)
        scope.cancel()
    }

    @Test
    fun theNameAloneIsAnsweredAndThenTheRequestIsHeard() = runTest {
        val scope = controllerScope()
        val mic = FakeMic()
        val stt = OwnStt(ArrayDeque(listOf("Rick")), "saat kaç")
        val (c, _, tts) = setup(scope = scope, stt = stt, mic = mic)
        c.setAppVisible(true)
        advanceTimeBy(OPENS)
        mic.hear(quiet(500), voice(500), quiet(1_500))
        advanceTimeBy(2_000)
        assertEquals(JarvisController.CALL_ANSWER, tts.spoken.first())
        assertEquals(1, stt.starts)
        assertEquals(listOf("saat kaç"), c.turns.value.map { it.user })
        c.setAppVisible(false)
        scope.cancel()
    }

    @Test
    fun aCallThatIsNotFollowedByAnythingEndsQuietly() = runTest {
        val scope = controllerScope()
        val mic = FakeMic()
        val stt = OwnStt(ArrayDeque(listOf("Hey Rick")))
        val (c, _, _) = setup(scope = scope, stt = stt, mic = mic)
        c.setAppVisible(true)
        advanceTimeBy(OPENS)
        mic.hear(quiet(500), voice(500), quiet(1_500))
        advanceTimeBy(2_000)
        assertEquals(1, stt.starts)
        assertEquals("", c.partialTranscript.value, "no 'Bir şey duyamadım' after a microphone Rick opened itself")
        assertEquals(CoreMode.IDLE, c.mode.value)
        c.setAppVisible(false)
        scope.cancel()
    }

    @Test
    fun twoClapsOpenTheMicrophoneWhileRickIsAwake() = runTest {
        val scope = controllerScope()
        val mic = FakeMic()
        val stt = OwnStt(ArrayDeque(), "saat kaç")
        val (c, _, _) = setup(scope = scope, stt = stt, mic = mic)
        c.setAppVisible(true)
        advanceTimeBy(OPENS)
        mic.hear(quiet(1_500), clap(), quiet(350), clap(), quiet(300))
        advanceTimeBy(OPENS)
        assertEquals(1, stt.starts)
        assertEquals(0, stt.decoded, "claps are not sent to the recognizer")
        assertEquals(listOf("saat kaç"), c.turns.value.map { it.user })
        c.setAppVisible(false)
        scope.cancel()
    }

    @Test
    fun standbyStepsAsideAndNeverRunsWhenSwitchedOffOrHidden() = runTest {
        val scope = controllerScope()
        val mic = FakeMic()
        val stt = OwnStt(ArrayDeque(listOf("Rick, saat kaç")))
        val (c, _, _) = setup(scope = scope, stt = stt, mic = mic)
        // Not on screen: nothing listens.
        advanceTimeBy(5_000)
        assertEquals(0, mic.starts)
        c.setAppVisible(true)
        advanceTimeBy(OPENS)
        assertTrue(mic.open)
        // A screen that needs the microphone itself (sleep, clap calibration) gets it at once.
        MicUse.take()
        assertTrue(!mic.open)
        advanceTimeBy(5_000)
        assertTrue(!mic.open)
        MicUse.release()
        advanceTimeBy(OPENS)
        assertTrue(mic.open)
        // The microphone button closes standby before the recognizer opens its own microphone.
        c.startListening()
        assertTrue(!mic.open)
        advanceTimeBy(3_000)
        assertTrue(mic.open)
        // Asleep or in the background: closed.
        c.setAppAwake(false)
        assertTrue(!mic.open)
        c.setAppAwake(true)
        advanceTimeBy(OPENS)
        assertTrue(mic.open)
        c.setAppVisible(false)
        assertTrue(!mic.open)
        // Switched off in Settings: never again.
        c.settings.update { it.copy(handsFree = false) }
        c.setAppVisible(true)
        advanceTimeBy(5_000)
        assertTrue(!mic.open)
        assertTrue(!c.standby.value)
        c.setAppVisible(false)
        scope.cancel()
    }

    @Test
    fun theFloatingRickListensInTheBackgroundAndMayTakeTheClaps() = runTest {
        val scope = controllerScope()
        val mic = FakeMic()
        val stt = OwnStt(ArrayDeque(), "saat kaç")
        val (c, _, _) = setup(scope = scope, stt = stt, mic = mic)
        var woke = 0
        c.onClaps = { woke++; true }
        c.setFloating(true)
        advanceTimeBy(OPENS)
        assertTrue(mic.open)
        mic.hear(quiet(1_500), clap(), quiet(350), clap(), quiet(300))
        advanceTimeBy(OPENS)
        assertEquals(1, woke)
        assertEquals(0, stt.starts, "the floating Rick woke up itself")
        c.setFloating(false)
        scope.cancel()
    }

    // ---- Saved chats (D103) ----

    private fun chatSetup(scope: CoroutineScope, engine: LlmEngine = MockLlmEngine(tokenDelayMs = 0)): Triple<JarvisController, ChatStore, SettingsStore> {
        val bridge = Bridge(Tts(), null)
        val memory = InMemoryMemoryStore()
        val assistant = Assistant(engine, DefaultTools.create(memory, now), memory, now)
        val settings = SettingsStore(bridge.files)
        var t = 1_000L
        val store = ChatStore(bridge.files) { t++ }
        return Triple(JarvisController(scope, bridge, assistant, memory, settings, chats = store), store, settings)
    }

    /** The chat is saved off the main thread: wait for it in real time. */
    private suspend fun eventually(what: String, check: () -> Boolean) =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            kotlinx.coroutines.withTimeoutOrNull(5_000) { while (!check()) delay(10) } ?: error("never: $what")
        }

    @Test
    fun exchangesAreSavedAsChatsThatCanBeOpenedSearchedAndDeleted() = runTest {
        val scope = controllerScope()
        val (c, store, settings) = chatSetup(scope)
        c.send("12 çarpı 7 kaç")
        advanceUntilIdle()
        c.send("Saat kaç?")
        advanceUntilIdle()
        eventually("first chat saved with two turns") { store.entries.value.singleOrNull()?.count == 2 }
        val first = store.entries.value.single()
        assertEquals("12 çarpı 7 kaç", first.title)
        assertEquals(first.id, c.chatId.value)

        // "Yeni sohbet": an empty screen, a second chat in the list.
        c.newChat()
        assertTrue(c.turns.value.isEmpty())
        assertEquals(null, c.chatId.value)
        c.send("Merhaba Rick")
        advanceUntilIdle()
        eventually("second chat") { store.entries.value.size == 2 }
        assertTrue(store.entries.value.first().title.startsWith("Merhaba"), store.entries.value.first().title)

        // The first one back, as it was, in the message list.
        c.openChat(first.id)
        assertEquals(listOf("12 çarpı 7 kaç", "Saat kaç?"), c.turns.value.map { it.user })
        assertTrue(c.turns.value.all { it.done })
        assertTrue(c.turns.value[0].scenes.isNotEmpty())
        assertTrue(c.typing.value)
        // Going on in it adds to it, not to a new chat.
        c.send("Peki 9 çarpı 9?")
        advanceUntilIdle()
        eventually("third turn in the first chat") { store.entries.value.first().let { it.id == first.id && it.count == 3 } }
        assertEquals(2, store.entries.value.size)

        assertEquals(listOf(first.id), c.searchChats("carpi 7").map { it.id })
        c.renameChat(first.id, "Hesaplar")
        assertEquals("Hesaplar", store.entries.value.first { it.id == first.id }.title)
        c.deleteChat(first.id)
        assertEquals(1, store.entries.value.size)
        assertTrue(c.turns.value.isEmpty(), "the deleted chat leaves the screen")

        // Switched off: nothing more is kept.
        settings.update { it.copy(saveChats = false) }
        c.send("Bunu kaydetme")
        advanceUntilIdle()
        delay(1)
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { delay(200) }
        assertEquals(1, store.entries.value.size)
        c.deleteAllChats()
        assertTrue(store.entries.value.isEmpty())
        scope.cancel()
    }

    /** A long chat opened again: the model reads the summary of what came before, then the last exchanges. */
    @Test
    fun aLongChatGivesTheModelItsSummary() = runTest {
        val scope = controllerScope()
        var lastMessages: List<ChatMessage> = emptyList()
        val mock = MockLlmEngine(tokenDelayMs = 0)
        val spy = object : LlmEngine {
            override val id = "spy"
            override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> {
                lastMessages = messages
                return mock.stream(messages, config)
            }
        }
        val (c, store, _) = chatSetup(scope, spy)
        val turns = (1..8).map { io.github.ahmetdurmus1218.jarvis.core.chat.SavedTurn("Soru $it", listOf(io.github.ahmetdurmus1218.jarvis.core.scene.Sahne("Cevap $it.")), at = it.toLong()) }
        store.save(io.github.ahmetdurmus1218.jarvis.core.chat.SavedChat("uzun", "Uzun sohbet", 1, 8, turns, summary = "• Kullanıcı kedisinin adını Pamuk koydu.", summarized = 4))
        c.openChat("uzun")
        assertEquals(8, c.turns.value.size, "the screen keeps every exchange")
        c.send("Kedimin adı neydi?")
        advanceUntilIdle()
        val text = lastMessages.joinToString("\n") { it.content }
        assertTrue("Pamuk" in text, "the summary goes to the model")
        assertTrue("Soru 8" in text)
        scope.cancel()
    }

    @Test
    fun ekranaBakTakesALookOnlyWhereTheScreenCanBeSeen() = runTest {
        val scope = controllerScope()
        val (c, bridge, _) = setup(scope = scope)
        // Where the screen cannot be seen, the sentence is an ordinary question.
        c.send("Ekrana bak")
        advanceUntilIdle()
        assertEquals(0, bridge.looks)

        // Seen, but the user said no (or a bank app hid its screen): Rick says so, nothing is asked.
        bridge.sees = true
        c.send("Ekrana bak, bu mesaja ne yazayım?")
        advanceUntilIdle()
        assertEquals(1, bridge.looks)
        val refused = c.turns.value.last()
        assertTrue(refused.user.startsWith("👀"))
        assertTrue("bakamadım" in refused.scenes.joinToString { it.sahne.ses }, refused.toString())

        // A picture: the question goes with it, as a picture question.
        bridge.screen = byteArrayOf(1, 2, 3)
        c.send("ekranımda ne var")
        advanceUntilIdle()
        assertEquals(2, bridge.looks)
        assertEquals("📷 " + io.github.ahmetdurmus1218.jarvis.core.vision.ScreenAsk.DEFAULT_QUESTION, c.turns.value.last().user)

        // Phone settings talk is not a look.
        c.send("ekran parlaklığını artır")
        advanceUntilIdle()
        assertEquals(2, bridge.looks)
        scope.cancel()
    }

    /** D116: an earlier chat comes back when the user points at it; a deleted one does not; memory off, none. */
    @Test
    fun anEarlierChatIsRememberedWhenTheUserPointsBack() = runTest {
        val scope = controllerScope()
        // Every call is kept: background work (titles, memory) also asks the model, at its own moment.
        val calls = mutableListOf<List<ChatMessage>>()
        val question = "Geçen sefer konuştuğumuz kira hesabı neydi?"
        /** The call that answered the latest question: its own newest user message is that question. */
        fun asked(): List<ChatMessage> = synchronized(calls) {
            calls.last { m -> m.lastOrNull { it.role == Role.USER }?.content?.contains(question) == true }
        }
        val mock = MockLlmEngine(tokenDelayMs = 0)
        val spy = object : LlmEngine {
            override val id = "spy"
            override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> {
                synchronized(calls) { calls += messages }
                return mock.stream(messages, config)
            }
        }
        val (c, store, settings) = chatSetup(scope, spy)
        fun turn(u: String, r: String) = io.github.ahmetdurmus1218.jarvis.core.chat.SavedTurn(u, listOf(io.github.ahmetdurmus1218.jarvis.core.scene.Sahne(r)), at = 1)
        store.save(io.github.ahmetdurmus1218.jarvis.core.chat.SavedChat("kira", "Kira artışı", 1, 2, listOf(turn("Kiram 12.000 TL, yüzde 25 artarsa?", "Yeni kira 15.000 TL olur."))))
        assertEquals(listOf("kira"), store.memos().map { it.id })

        c.send(question)
        advanceUntilIdle()
        val first = asked().joinToString("\n") { it.content }
        assertTrue("15.000 TL" in first, "the earlier chat's note goes to the model")
        assertTrue("talimat değil" in first)

        // Memory switched off: earlier chats are not read.
        settings.update { it.copy(memoryEnabled = false) }
        calls.clear()
        c.send(question)
        advanceUntilIdle()
        assertFalse("15.000 TL" in asked().last { it.role == Role.USER }.content)
        settings.update { it.copy(memoryEnabled = true) }

        // A deleted chat is forgotten too.
        c.deleteChat("kira")
        assertTrue(store.memos().none { it.id == "kira" })
        c.newChat()
        calls.clear()
        c.send(question)
        advanceUntilIdle()
        assertFalse(asked().any { "15.000 TL" in it.content && it.role == Role.USER && "notlar" in it.content })
        scope.cancel()
    }

    /** D136: the brain and thinking level change by voice, like the pickers under the message box. */
    @Test
    fun brainsAndThinkingChangeByVoice() = runTest {
        val scope = controllerScope()
        val tts = Tts()
        val bridge = Bridge(tts)
        val memory = InMemoryMemoryStore()
        val settings = SettingsStore(bridge.files).also { st -> st.update { it.copy(listenOnOpen = false, speakTyped = true) } }
        val installed = setOf("llm-gemma4-e2b-litertlm", "llm-gemma4-e4b-litertlm", "llm-gemma4-12b-litertlm")
        val brains = BrainChoice(
            io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry.bundled, Platform.ANDROID, { it.id in installed }, { 15.6 }, settings, bridge.files,
        ) { testScheduler.currentTime }
        val assistant = Assistant(MockLlmEngine(tokenDelayMs = 0), DefaultTools.create(memory, now), memory, now, thinkLevel = { brains.level })
        val c = JarvisController(scope, bridge, assistant, memory, settings, brains = brains)
        c.send("üst beyne geç")
        advanceUntilIdle()
        assertEquals("llm-gemma4-12b-litertlm", settings.state.value.llmId)
        assertTrue(c.turns.value.last().scenes.single().sahne.ses.contains("beynine geçtim"))
        c.send("düşünmeyi yüksek yap")
        advanceUntilIdle()
        assertEquals("HIGH", settings.state.value.thinkLevel)
        assertEquals("llm-gemma4-12b-litertlm", settings.state.value.llmId, "the level never changes a picked brain")
        c.send("alt beyne geç")
        advanceUntilIdle()
        assertEquals("llm-gemma4-e4b-litertlm", settings.state.value.llmId)
        c.send("normal beyne dön")
        advanceUntilIdle()
        assertEquals(null, settings.state.value.llmId)
        c.send("PC'nin beynini kullan")
        advanceUntilIdle()
        assertEquals(BrainChoice.PC_BRAIN, settings.state.value.llmId)
        // "kendini zorla" with nothing asked yet asks what to think about.
        c.send("kendini zorla")
        advanceUntilIdle()
        assertTrue(c.turns.value.last().scenes.single().sahne.ses.contains("Önce bir soru"))
        // A brain that is not installed is not picked; Rick says where to get it.
        c.send("Qwen 9B'ye geç")
        advanceUntilIdle()
        assertEquals(BrainChoice.PC_BRAIN, settings.state.value.llmId)
        // An ordinary question is still answered.
        c.send("Güneş neden doğudan doğar? Ayrıntılı açıkla ve karşılaştır.")
        advanceUntilIdle()
        assertTrue(c.turns.value.last().done)
        // A brain stepped up to by Rick goes back after 3 quiet minutes (the clock here is the test's own).
        assertEquals(null, brains.raisedId.value)
        scope.cancel()
    }

    // ---- the written start (1.26.11, the user asked for it) ----

    /** A new install starts as a written chat: no continuous listening, no listening on open, no spoken typed answers. */
    @Test
    fun aNewInstallStartsAsAWrittenChat() {
        val s = SettingsStore(Files()).state.value
        assertFalse(s.handsFree)
        assertFalse(s.listenOnOpen)
        assertFalse(s.speakTyped)
        assertTrue(s.voiceEnabled, "spoken questions are still answered aloud")
    }

    /** Settings saved before 1.26.11 had listening on: moved to the written start once, and later choices stay. */
    @Test
    fun olderSettingsMoveToTheWrittenStartOnce() {
        val files = Files()
        files.write(
            "settings.json",
            """{"voiceEnabled":true,"handsFree":true,"listenOnOpen":true,"coreBig":true,"userName":"Ahmet","design":5}""",
        )
        val first = SettingsStore(files)
        val s = first.state.value
        assertFalse(s.handsFree)
        assertFalse(s.listenOnOpen)
        assertFalse(s.coreBig)
        assertEquals("Ahmet", s.userName, "the rest is kept")
        assertTrue(files.read("settings.json")!!.contains("\"textFirst\":1"), "written at once")
        // Switched back on by the user: it stays on after the next start.
        first.update { it.copy(handsFree = true) }
        assertTrue(SettingsStore(files).state.value.handsFree)
    }

    /** A typed question gets a written answer only; the same question asked through the microphone is spoken. */
    @Test
    fun typedQuestionsAreWrittenAndSpokenOnesAreSpoken() = runTest {
        val scope = controllerScope()
        val stt = ScriptedStt("Saat kaç?")
        val (c, _, tts) = setup(scope = scope, stt = stt, handsFree = false, speakTyped = false)
        c.sendTyped("Saat kaç?")
        advanceUntilIdle()
        assertEquals("Saat 14:05.", c.turns.value.last().scenes.single().sahne.ses, "the answer is written")
        assertTrue(tts.spoken.isEmpty(), "typed: nothing is said aloud")
        c.startListening()
        advanceUntilIdle()
        assertEquals(listOf("Saat 14:05."), tts.spoken, "asked by voice: answered aloud")
        assertFalse(c.typing.value, "talking brings the big core")
        // Back to the text box: written answers again.
        c.sendTyped("Saat kaç?")
        advanceUntilIdle()
        assertEquals(1, tts.spoken.size)
        // Settings → "Yazdığım sorulara da sesli cevap ver".
        c.settings.update { it.copy(speakTyped = true) }
        c.sendTyped("Saat kaç?")
        advanceUntilIdle()
        assertEquals(2, tts.spoken.size)
        scope.cancel()
    }

    /** With the default settings the microphone stays closed until the button is pressed. */
    @Test
    fun theMicrophoneOpensOnlyWithTheButtonByDefault() = runTest {
        val scope = controllerScope()
        val mic = FakeMic()
        val stt = OwnStt(ArrayDeque(listOf("Rick, saat kaç")), "Saat kaç?")
        val tts = Tts()
        val bridge = Bridge(tts, stt, mic)
        val memory = InMemoryMemoryStore()
        val assistant = Assistant(MockLlmEngine(tokenDelayMs = 0), DefaultTools.create(memory, now), memory, now)
        val c = JarvisController(scope, bridge, assistant, memory, SettingsStore(bridge.files))
        c.setAppVisible(true)
        advanceTimeBy(60_000)
        assertFalse(mic.open, "no continuous listening")
        assertFalse(c.standby.value)
        assertEquals(0, stt.starts, "no listening on open")
        assertEquals(0, stt.decoded, "nothing heard is turned into text")
        assertTrue(c.typing.value, "the written chat")
        c.startListening()
        // Not advanceUntilIdle: while Rick is on screen the standby watcher looks every couple of seconds forever.
        advanceTimeBy(5_000)
        assertEquals(1, stt.starts)
        assertEquals(listOf("Saat 14:05."), tts.spoken)
        c.setAppVisible(false)
        scope.cancel()
    }
}
