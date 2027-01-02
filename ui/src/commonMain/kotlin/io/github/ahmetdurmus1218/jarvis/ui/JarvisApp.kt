package io.github.ahmetdurmus1218.jarvis.ui

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.AssistantName
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import io.github.ahmetdurmus1218.jarvis.core.assistant.Assistant
import io.github.ahmetdurmus1218.jarvis.core.assistant.DefaultTools
import io.github.ahmetdurmus1218.jarvis.core.knowledge.DocumentIndex
import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore
import io.github.ahmetdurmus1218.jarvis.core.knowledge.Wikipedia
import io.github.ahmetdurmus1218.jarvis.core.llm.EngineSelector
import io.github.ahmetdurmus1218.jarvis.core.llm.LlmEngine
import io.github.ahmetdurmus1218.jarvis.core.llm.MockLlmEngine
import io.github.ahmetdurmus1218.jarvis.core.memory.PersistentMemoryStore
import io.github.ahmetdurmus1218.jarvis.core.memory.MemoryStore
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.time.NowProvider
import kotlinx.coroutines.launch
import io.github.ahmetdurmus1218.jarvis.ui.screens.ApprovalScreen
import io.github.ahmetdurmus1218.jarvis.ui.screens.CameraScreen
import io.github.ahmetdurmus1218.jarvis.ui.screens.HomePanel
import io.github.ahmetdurmus1218.jarvis.ui.screens.LibraryPanel
import io.github.ahmetdurmus1218.jarvis.ui.screens.SleepScreen
import io.github.ahmetdurmus1218.jarvis.ui.screens.WakeSequence
import io.github.ahmetdurmus1218.jarvis.ui.screens.SleepPolicy
import io.github.ahmetdurmus1218.jarvis.core.stt.WakePhrase
import io.github.ahmetdurmus1218.jarvis.ui.screens.notice
import io.github.ahmetdurmus1218.jarvis.ui.screens.VisionActions
import io.github.ahmetdurmus1218.jarvis.ui.screens.SpeechModelOffer
import io.github.ahmetdurmus1218.jarvis.ui.screens.ChatScreen
import io.github.ahmetdurmus1218.jarvis.ui.screens.MemoryScreen
import io.github.ahmetdurmus1218.jarvis.ui.screens.ModelsScreen
import io.github.ahmetdurmus1218.jarvis.ui.screens.NetworkLogScreen
import io.github.ahmetdurmus1218.jarvis.ui.screens.SettingsScreen
import io.github.ahmetdurmus1218.jarvis.ui.screens.WizardScreen
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisColors
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisTheme
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisUi

/** The three tabs (D87; the guide's "2. sekme" counts them in this order). */
private typealias Tab = io.github.ahmetdurmus1218.jarvis.core.router.Guide.Tab
private typealias Place = io.github.ahmetdurmus1218.jarvis.core.router.Guide.Place

private val Tab.icon: io.github.ahmetdurmus1218.jarvis.ui.components.RickIcon
    get() = when (this) {
        Tab.RICK -> io.github.ahmetdurmus1218.jarvis.ui.components.RickIcon.CORE
        Tab.STUDIO -> io.github.ahmetdurmus1218.jarvis.ui.components.RickIcon.PEN
        Tab.SETTINGS -> io.github.ahmetdurmus1218.jarvis.ui.components.RickIcon.GEAR
    }

private typealias SettingsPage = io.github.ahmetdurmus1218.jarvis.ui.screens.SettingsPage

/** The photo a drawing is made from is decoded this small (the tracer works at 200 pixels). */
private const val IMAGE_SIDE = 480

/** Long-lived objects for one app process. */
/**
 * Long-lived objects for one app process.
 * [realEngine] returns the platform's real model when one is installed (LiteRT-LM on Android,
 * llama-server on Windows); until then the mock answers.
 */
class AppGraph(
    val bridge: PlatformBridge,
    fallback: LlmEngine = MockLlmEngine(),
    realEngine: ((AppGraph) -> LlmEngine?)? = null,
    /**
     * A scope that lives as long as the app process (Android): the conversation is then shared by
     * the window and the floating Rick. Null: the window owns it (desktop, tests).
     */
    private val appScope: kotlinx.coroutines.CoroutineScope? = null,
) {
    val measurement = kotlinx.coroutines.sync.Mutex()
    fun newController(scope: kotlinx.coroutines.CoroutineScope) = JarvisController(
        scope, bridge, assistant, memory, settings,
        factModel = { engine.current.takeIf { it.id != "mock" && !it.slow } },
        learning = learning,
        research = { recent -> researchOnce(recent) },
        netLog = netLog,
        studio = studio,
        chats = chats,
        ownerVoices = ownerVoices,
        nightStudy = if (bridge.platform == io.github.ahmetdurmus1218.jarvis.core.models.Platform.DESKTOP) ({ nightStudyOnce() }) else null,
        brains = brains,
        engine = engine,
        workshop = workshop,
        installer = installer,
        maps = maps(scope),
        pc = pcDesk,
    ).also { it.lanLink = { linkHub } }

    /** Rick's hands in other programs (D150) and in the phone's apps (D151); null where there are none. One for the app. */
    val pcDesk: io.github.ahmetdurmus1218.jarvis.core.pc.PcDesk? by lazy {
        bridge.pcHands?.let { hands ->
            io.github.ahmetdurmus1218.jarvis.core.pc.PcDesk(
                hands, io.github.ahmetdurmus1218.jarvis.core.pc.PcMemory(textStore),
                brain = { system, user, tokens -> if (engine.current.id == "mock") null else assistant.plainText(system, user, tokens) },
                quick = { cmd -> bridge.execute(cmd).also { if (it == null) handedOver(netLog, cmd) } },
                now = { NowProvider.System.now().epochMillis },
                clock = { at -> clockOf(at) },
                allowed = { settings.state.value.pcControl },
                allow = { on -> settings.update { it.copy(pcControl = on) } },
            )
        }
    }

    var mapHub: MapHub? = null
        private set

    /** The offline map (D146), one for the app: the chat and the screen show the same way. */
    fun maps(scope: kotlinx.coroutines.CoroutineScope): MapHub = mapHub ?: MapHub(
        bridge, registry.forPlatform(bridge.platform).filter { it.kind == MapHub.KIND },
        MapHub.TextFiles({ files.read(it) }, { name, text -> files.write(name, text) }), appScope ?: scope, rate = { settings.state.value.speechRate },
    ).also { mapHub = it }

    /** Starts the hotspot / Wi-Fi link (D135) for the app's life (once). */
    fun startLinkHub(fallback: kotlinx.coroutines.CoroutineScope) = linkHub.start(appScope ?: fallback)

    /**
     * One night study (D112): an exam on the user's corrections with the real model, and the saved chats'
     * unanswered questions put on the reading list. Null when there is no real model.
     */
    suspend fun nightStudyOnce(): io.github.ahmetdurmus1218.jarvis.core.learning.NightStudy.Result? {
        val saved = chats.entries.value.take(30).mapNotNull { chats.load(it.id) }
        val exam = io.github.ahmetdurmus1218.jarvis.core.learning.NightStudy.run(learning, saved, NowProvider.System.now().epochMillis) { system, user ->
            assistant.plainText(system, user, io.github.ahmetdurmus1218.jarvis.core.learning.NightStudy.ANSWER_TOKENS)
        } ?: return null
        val recent = saved.flatMap { c -> c.turns.map { it.user } }.filter { !it.startsWith("💻") }
        val (count, by) = prepareAnswers(recent)
        return exam.copy(prepared = count, by = by)
    }

    /**
     * The night answer bank (D136): the strongest installed brain answers, with Rick's tools and sources and thinking
     * hard, the questions the user asked lately and the ones Rick could not answer. The answers are kept (sealed)
     * as prepared answers the fast brain sees in the day; they reach the phone with the next sync. Returns how many
     * were written and by which brain.
     */
    suspend fun prepareAnswers(recent: List<String>, limit: Int = PREPARE_PER_NIGHT): Pair<Int, String?> {
        if (!settings.state.value.selfLearning) return 0 to null
        val top = io.github.ahmetdurmus1218.jarvis.core.llm.BrainLadder.top(brains.rungs()) ?: return 0 to null
        val questions = learning.toPrepare(recent, limit)
        if (questions.isEmpty()) return 0 to null
        val name = io.github.ahmetdurmus1218.jarvis.core.llm.BrainLadder.shortName(top)
        var count = 0
        brains.forced = top.id
        try {
            if (engine.current.id == "mock") return 0 to null
            for (q in questions) {
                var answer: String? = null
                runCatching {
                    assistant.ask(q, level = io.github.ahmetdurmus1218.jarvis.core.llm.ThinkLevel.HIGH).collect { ev ->
                        if (ev is io.github.ahmetdurmus1218.jarvis.core.assistant.AssistantEvent.Completed) {
                            answer = (ev.reply.scenes.joinToString(" ") { it.sahne.ses } + (ev.reply.detay?.let { "\n$it" } ?: "")).trim()
                        }
                    }
                }
                val a = answer?.takeIf { it.isNotBlank() && Assistant.NO_SOURCE_TEXT !in it } ?: continue
                if (learning.prepare(q, a, name) != null) count++
            }
        } finally {
            brains.forced = null
            // The picked brain comes back and the strongest one leaves the memory now.
            engine.current.release()
        }
        return count to name
    }

    /** The saved chats (D103), encrypted with the rest of the app's files. */
    val chats: ChatStore by lazy { ChatStore(files) }
    val ownerVoices: OwnerVoiceStore by lazy { OwnerVoiceStore(files) }

    /** The Studio (D61): ready drawings without a model; anything else with the real model, never the mock. */
    val studio: io.github.ahmetdurmus1218.jarvis.ui.studio.StudioModel by lazy {
        io.github.ahmetdurmus1218.jarvis.ui.studio.StudioModel(
            io.github.ahmetdurmus1218.jarvis.core.studio.Studio(
                model = { engine.current.takeIf { it.id != "mock" } },
                eyes = { engine.vision },
                decode = { bridge.decodeImage(it, IMAGE_SIDE) },
                depth = { jpeg -> bridge.depth?.takeIf { it.ready() }?.estimate(jpeg) },
                pictures = { bridge.pictures?.takeIf { it.ready() }?.maker },
                videos = { bridge.videos?.takeIf { it.ready() }?.maker },
                maxVideoSeconds = bridge.videos?.maxSeconds ?: 2,
            ),
            store = textStore,
        )
    }

    /** The one conversation of the app, when [appScope] is given. */
    val sharedController: JarvisController? by lazy { appScope?.let { newController(it) } }

    /** The conversation on screen (the shared one, or the screen's own when there is no [appScope], as in tests). */
    var shownController: JarvisController? = null
        internal set

    val registry: ModelRegistry = ModelRegistry.bundled
    /** Everything the app writes, sealed with the platform's key (plain only where no cipher exists, e.g. tests). */
    val files: AppFiles = bridge.cipher?.let { EncryptedFiles(bridge.files, it) } ?: bridge.files
    val settings = SettingsStore(files)
    val netLog = NetworkLogStore(files)
    /** The phone–PC link's key and sync bookkeeping (D58), with the other encrypted files. */
    val linkState = io.github.ahmetdurmus1218.jarvis.core.link.LinkStateStore(
        object : TextStore {
            override fun read(name: String) = files.read(name)
            override fun write(name: String, text: String) = files.write(name, text)
        },
    )
    // Deletions are noted so a sync with the other device does not bring them back.
    val memory: MemoryStore = io.github.ahmetdurmus1218.jarvis.core.link.SyncedMemoryStore(
        PersistentMemoryStore(
            object : TextStore {
                override fun read(name: String) = files.read(name)
                override fun write(name: String, text: String) = files.write(name, text)
            },
        ) { NowProvider.System.now().epochMillis },
        linkState,
    ) { NowProvider.System.now().epochMillis }
    /** Which brain answers: picked by name, or Rick's measured choice (D136). */
    val brains: BrainChoice by lazy {
        BrainChoice(registry, bridge.platform, { bridge.models.isInstalled(it) }, { bridge.deviceInfo().totalRamGb }, settings, files, { bridge.runsByHand(it) }) {
            NowProvider.System.now().epochMillis
        }.also { it.onPicked = { bridge.retryModels() } }
    }
    val engine = EngineSelector(fallback, onSpeed = { brains.record(it) }) { realEngine?.invoke(this) }
    private val textStore = object : TextStore {
        override fun read(name: String) = files.read(name)
        override fun write(name: String, text: String) = files.write(name, text)
    }
    private val boxRunner by lazy { bridge.workshopBox?.let { io.github.ahmetdurmus1218.jarvis.core.workshop.BoxRunner(it.host) } }

    /**
     * The code workshop (D90). Its jobs run in the app's scope (the PC keeps it in the tray, Android with a
     * foreground notification); creating it resumes jobs that Rick's closing cut off.
     */
    val workshop: io.github.ahmetdurmus1218.jarvis.ui.workshop.WorkshopModel by lazy {
        io.github.ahmetdurmus1218.jarvis.ui.workshop.WorkshopModel(
            appScope ?: kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default),
            io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopStore(textStore),
            // The selector itself, not the brain loaded now: when a stuck job is handed to a stronger brain (D138), the
            // job's next answers come from that brain.
            engine = { engine.takeIf { it.current.id != "mock" } },
            runner = { boxRunner },
            now = { NowProvider.System.now().epochMillis },
            stronger = { workshopHelper() },
            afterJob = {
                if (brains.forced != null) {
                    brains.forced = null
                    engine.current.release()
                }
            },
        )
    }

    /**
     * The strongest installed brain that fits this device, if it is stronger than the one in use: the one in use lets
     * its memory go (only one brain is ever loaded) and the job continues with the strong one (D138).
     */
    private fun workshopHelper(): String? {
        val rungs = brains.rungs()
        val top = io.github.ahmetdurmus1218.jarvis.core.llm.BrainLadder.top(rungs) ?: return null
        val now = rungs.firstOrNull { it.id == engine.current.brainId }
        if (now != null && io.github.ahmetdurmus1218.jarvis.core.llm.BrainLadder.tier(top) <= io.github.ahmetdurmus1218.jarvis.core.llm.BrainLadder.tier(now)) return null
        engine.current.release()
        brains.forced = top.id
        return io.github.ahmetdurmus1218.jarvis.core.llm.BrainLadder.shortName(top)
    }

    /** The user's books (kitaplık), sealed like the rest of the app's data. */
    val library = io.github.ahmetdurmus1218.jarvis.core.library.Library(textStore) { NowProvider.System.now().epochMillis }
    /** The user's to-do list ("not al: …", "yapılacaklarım neler"). */
    val todos = io.github.ahmetdurmus1218.jarvis.core.todo.TodoList(textStore) { NowProvider.System.now().epochMillis }

    /** The user's bills (D165), sealed like the rest: written down and reminded of, never paid. */
    val bills = io.github.ahmetdurmus1218.jarvis.core.bills.BillBook(textStore) { NowProvider.System.now().epochMillis }

    /** Sudoku and the other puzzles (D153): the games in progress. */
    val puzzles = io.github.ahmetdurmus1218.jarvis.core.puzzles.PuzzleShelf(textStore)

    /** Phone ↔ PC without a network (D58): both play tones and listen with the microphone. */
    val linkSync = io.github.ahmetdurmus1218.jarvis.core.link.LinkSync(
        memory, todos, linkState,
        // What one device learns, the other learns too (D59), unless self-improvement is off.
        learning = { learning.takeIf { settings.state.value.selfLearning } },
    ) { NowProvider.System.now().epochMillis }
    /** This device's end of the phone ↔ PC link (D58): sound both ways. */
    val link = io.github.ahmetdurmus1218.jarvis.core.link.LinkEndpoint(
        if (bridge.platform == io.github.ahmetdurmus1218.jarvis.core.models.Platform.ANDROID) io.github.ahmetdurmus1218.jarvis.core.link.LinkRole.PHONE
        else io.github.ahmetdurmus1218.jarvis.core.link.LinkRole.PC,
        linkState, linkSync,
        myMood = { kompi.mood.name },
        myLevel = { learning.level() },
    ) { bridge.deviceName }
    private companion object {
        /** Exploring general knowledge on its own: at most one article this often (the user's own topics come first). */
        const val EXPLORE_EVERY_MS = 10 * 60_000L
        /** Prepared answers written in one night (D136): enough for the day, not the whole night on the card. */
        const val PREPARE_PER_NIGHT = 8
    }
    /**
     * The link over a hotspot or Wi-Fi (D135): runs for the app's whole life (started by [JarvisApp]), so
     * "PC'ye sor" works without the link screen and the PC answers while it is closed.
     */
    val linkHub: LinkHub by lazy {
        LinkHub(
            link,
            enabled = { settings.state.value.linkLan },
            dialer = bridge.lanDialer,
            listener = bridge.lanListener,
            answerer = { q -> LinkHub.assistantAnswer(this, q) },
            answererAsk = { ev -> LinkHub.assistantAnswer(this, ev.question, ev.level, ev.opening) },
            onAnswer = { q, text, detail, from -> (sharedController ?: shownController)?.addLinkAnswer(q, text, detail, from, speak = true) },
            log = { netLog.record(it) },
        )
    }

    /** What the two say aloud to each other, in their moods (D58). */
    val linkTalk = io.github.ahmetdurmus1218.jarvis.core.link.LinkTalk()
    /** Self-improvement: lessons from corrections / likes and the idle research notebook (sealed). */
    val learning = io.github.ahmetdurmus1218.jarvis.core.learning.Learning(textStore) { NowProvider.System.now().epochMillis }
    /** The offline Wikipedia, when its package is installed. */
    val wiki: Wikipedia? = bridge.zim?.let { Wikipedia(it) }
    private val researcher = wiki?.let { io.github.ahmetdurmus1218.jarvis.core.learning.Researcher(it, learning) }

    /**
     * One idle research step: the first new topic among the user's interests (memory, books, recent
     * questions) is looked up in the offline Wikipedia and its opening kept with the title.
     */
    suspend fun researchOnce(recentQuestions: List<String>): io.github.ahmetdurmus1218.jarvis.core.learning.ResearchNote? {
        val r = researcher ?: return null
        if (!settings.state.value.selfLearning || wiki?.isReady() != true) return null
        val facts = if (memory.enabled()) memory.list().map { it.text } else emptyList()
        val now = NowProvider.System.now().epochMillis
        // Nothing the user cares about is left: explore general knowledge, now and then (D60).
        val topic = r.topics(facts, library.books().map { it.title }, recentQuestions).firstOrNull()
            ?: r.explore()?.takeIf { now - lastExplore >= EXPLORE_EVERY_MS }?.also { lastExplore = now }
            ?: return null
        return r.research(topic)
    }
    private var lastExplore = 0L

    /** The simulated home (lights, coffee machines) behind the home voice commands and the Ev panel. */
    val home = io.github.ahmetdurmus1218.jarvis.core.home.SmartHome()
    /** The user's own documents (PDF, Office, TXT, MD), searched with BM25 by belge_ara. */
    val documents = DocumentIndex(
        object : TextStore {
            override fun read(name: String) = files.read(name)
            override fun write(name: String, text: String) = files.write(name, text)
        },
    ) { NowProvider.System.now().epochMillis }
    /** Kompi inside Rick (D57): its fixed-size state is kept with the other encrypted files. */
    val kompi = io.github.ahmetdurmus1218.jarvis.core.kompi.RickKompi(
        object : TextStore {
            override fun read(name: String) = files.read(name)
            override fun write(name: String, text: String) = files.write(name, text)
        },
    )
    val assistant = Assistant(
        engine,
        DefaultTools.create(
            memory,
            wiki = wiki,
            documents = documents,
            library = library,
            // Device actions for the model (alarm, timer, opening apps) on both platforms.
            extra = io.github.ahmetdurmus1218.jarvis.core.tools.ActionTools { bridge.execute(it) }.all() +
                // Whole long documents, read in windows the model's memory allows (D75).
                io.github.ahmetdurmus1218.jarvis.core.knowledge.BelgeOkuTool(documents, engine),
        ),
        memory,
        home = home,
        library = library,
        todos = todos,
        bills = bills,
        briefing = {
            val now = NowProvider.System.now()
            io.github.ahmetdurmus1218.jarvis.core.briefing.Briefing.Input(
                now = now,
                place = io.github.ahmetdurmus1218.jarvis.core.time.Places.byName(settings.state.value.city),
                todos = todos.items(),
                bills = bills.open(),
                reading = library.books().filter { it.status == io.github.ahmetdurmus1218.jarvis.core.library.BookStatus.READING },
                home = home.state(now.epochMillis),
                facts = memory.list().size,
                userName = settings.state.value.userName,
                readTitles = learning.notesSince(now.epochMillis - 24 * 3_600_000L).map { it.title },
            )
        },
        learning = { learning.takeIf { settings.state.value.selfLearning } },
        // Offer a Wikipedia web search only when a gate exists here and the user has not turned it off.
        webOffer = { webReady() },
        canOffer = { cmd -> bridge.platform == io.github.ahmetdurmus1218.jarvis.core.models.Platform.ANDROID || !phoneOnly(cmd) },
        // Opening a search in the browser is the browser going online, not Rick; still not in full offline mode.
        browserOffer = { !settings.state.value.fullOffline },
        generalKnowledge = { settings.state.value.generalKnowledge },
        kompi = kompi,
        council = { councilOn() },
        thinkLevel = { brains.level },
    )

    /**
     * The inner council: on by default on the PC (fast graphics card). Off by default on the phone again (D128):
     * three model calls a hard question, each re-reading the chat, kept a phone thinking for minutes. The user can switch it on.
     */
    fun councilOn(): Boolean = councilDefault(settings.state.value.council, bridge.platform)

    /** A gate is there and the user allows Rick to offer online lookups (Wikipedia, the news). */
    fun webReady(): Boolean {
        val s = settings.state.value
        return s.webOffer && !s.fullOffline && bridge.web != null && bridge.downloader.state.value is DownloadState.Ready
    }

    /** Things only a phone can do (the PC would only answer that it cannot). */
    private fun phoneOnly(cmd: io.github.ahmetdurmus1218.jarvis.core.router.QuickCommand): Boolean {
        val a = (cmd as? io.github.ahmetdurmus1218.jarvis.core.router.QuickCommand.Device)?.action ?: return false
        return a is io.github.ahmetdurmus1218.jarvis.core.device.DeviceAction.Torch ||
            a is io.github.ahmetdurmus1218.jarvis.core.device.DeviceAction.Call ||
            a is io.github.ahmetdurmus1218.jarvis.core.device.DeviceAction.Message ||
            a is io.github.ahmetdurmus1218.jarvis.core.device.DeviceAction.Navigate ||
            a == io.github.ahmetdurmus1218.jarvis.core.device.DeviceAction.Volume(io.github.ahmetdurmus1218.jarvis.core.device.VolumeChange.SILENT_PHONE)
    }
    val installer = ModelInstaller(bridge, registry, settings, netLog).also { it.beforeDelete = { item -> mapHub?.leave(item) } }
    val engineLabel: String get() = engine.id.let { if (it == "mock") "temel komutlar · dil modeli kurulu değil" else it }

    /** The recommended language model (and on the PC its llama.cpp) while none is installed; null once one is. */
    fun brainItems(): List<LockedItem>? {
        if (engine.current.id != "mock") return null
        val p = bridge.platform
        val llm = registry.recommendedBundle(p, bridge.deviceInfo().totalRamGb).filter { it.kind == "llm" }
        return registry.withRuntime(llm, p).filterNot { bridge.models.isInstalled(it) }.takeIf { it.isNotEmpty() }
    }
}

/** Mark 2 around the chat: real numbers refreshed every few seconds. */
@Composable
private fun Mark2(graph: AppGraph, city: String, content: @Composable () -> Unit) {
    var now by remember { mutableStateOf(NowProvider.System.now()) }
    var stats by remember { mutableStateOf<io.github.ahmetdurmus1218.jarvis.ui.screens.HudStats?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            now = NowProvider.System.now()
            val home = graph.home.state(now.epochMillis)
            stats = io.github.ahmetdurmus1218.jarvis.ui.screens.HudStats(
                brain = graph.engineLabel,
                voice = graph.bridge.speechOutput?.engineName ?: "yok",
                wiki = graph.bridge.zim?.isReady() == true,
                facts = graph.memory.list().size,
                documents = graph.documents.list().size,
                books = graph.library.books().size,
                lightsOn = home.lights.count { it.on },
                coffee = when {
                    home.turkish.state == io.github.ahmetdurmus1218.jarvis.core.home.Brew.BREWING -> "Türk kahvesi pişiyor"
                    home.turkish.state == io.github.ahmetdurmus1218.jarvis.core.home.Brew.READY -> "Türk kahvesi hazır"
                    home.filter.state == io.github.ahmetdurmus1218.jarvis.core.home.Brew.BREWING -> "filtre demleniyor"
                    home.filter.state == io.github.ahmetdurmus1218.jarvis.core.home.Brew.READY -> "filtre hazır"
                    else -> "boşta"
                },
                battery = graph.bridge.batteryPercent(),
                memoryMb = graph.bridge.memoryUsedMb(),
            )
            kotlinx.coroutines.delay(2_000)
        }
    }
    val s = stats
    if (s == null) content() else io.github.ahmetdurmus1218.jarvis.ui.screens.Mark2Frame(now, city, s, content)
}

@Composable
fun JarvisApp(graph: AppGraph, formatTime: (Long) -> String) = JarvisApp(graph, null, formatTime)

@Composable
fun JarvisApp(graph: AppGraph, onBenchmark: (() -> Unit)?, formatTime: (Long) -> String) {
    val themeSettings by graph.settings.state.collectAsState()
    JarvisTheme(themeSettings.theme, themeSettings.fontScale, themeSettings.reduceMotion, themeSettings.bigButtons) {
        val scope = rememberCoroutineScope()
        val controller = graph.sharedController ?: remember { graph.newController(scope) }
        graph.shownController = controller
        val settings by graph.settings.state.collectAsState()
        val approval by graph.installer.approval.collectAsState()
        val netEvents by graph.netLog.events.collectAsState()
        var tab by remember { mutableStateOf(Tab.RICK) }
        // The section inside a tab, set by the user or by the guide ("Aç ve başlat").
        var studioSection by remember { mutableStateOf<io.github.ahmetdurmus1218.jarvis.ui.studio.StudioSection?>(null) }
        // The open page of the Ayarlar tab (null: its list) and the ＋ sheet of the Rick tab (D87).
        var settingsPage by remember { mutableStateOf<SettingsPage?>(null) }
        var toolsOpen by remember { mutableStateOf(false) }
        // The phone's ☰ menu: the chats, the Studio and Ayarlar (D103).
        var menuOpen by remember { mutableStateOf(false) }
        var toolsHighlight by remember { mutableStateOf<String?>(null) }
        // "Yerini göster": the tab to press is lit, the rest of the screen dimmed (D62).
        var spotlight by remember { mutableStateOf<Place?>(null) }
        var wizard by remember { mutableStateOf(!settings.wizardDone && !graph.bridge.trial) }
        var cameraOpen by remember { mutableStateOf(false) }
        // "Rick, el kontrolünü aç" (closing is handled by the camera screen itself).
        var homeOpen by remember { mutableStateOf(false) }
        var libraryOpen by remember { mutableStateOf(false) }
        var workshopOpen by remember { mutableStateOf(false) }
        var todoOpen by remember { mutableStateOf(false) }
        var billsOpen by remember { mutableStateOf(false) }
        // What is new, shown with samples: only in the trial app.
        var trialOpen by remember { mutableStateOf(graph.bridge.trial) }
        var trialInner by remember { mutableStateOf<(() -> Unit)?>(null) }
        var puzzlesOpen by remember { mutableStateOf(false) }
        // The Ayarlar list stays where it was after a page of it was open (D158).
        val settingsScroll = androidx.compose.foundation.rememberScrollState()
        var puzzleAsk by remember { mutableStateOf<io.github.ahmetdurmus1218.jarvis.core.puzzles.PuzzleKind.Ask?>(null) }
        // The offline map (D146).
        var mapOpen by remember { mutableStateOf(false) }
        // Phone ↔ PC link (D58), with what the chat asked for ("PC'ye sor …", "eşitle").
        var linkOpen by remember { mutableStateOf(false) }
        var linkRequest by remember { mutableStateOf<io.github.ahmetdurmus1218.jarvis.core.link.LinkCommand?>(null) }
        var emergencyOpen by remember { mutableStateOf(false) }
        var emergencyTopic by remember { mutableStateOf<String?>(null) }
        var notice by remember { mutableStateOf<String?>(null) }
        var sleeping by remember { mutableStateOf(false) }
        var waking by remember { mutableStateOf(false) }
        // Never stuck: one step back (voice "geri", ✌️ held, the phone's back button) …
        fun goBack(): Boolean = when {
            approval != null -> { graph.installer.answerApproval(false); true }
            spotlight != null -> { spotlight = null; true }
            menuOpen -> { menuOpen = false; true }
            toolsOpen -> { toolsOpen = false; true }
            emergencyOpen -> { emergencyOpen = false; true }
            cameraOpen -> { cameraOpen = false; true }
            homeOpen -> { homeOpen = false; true }
            libraryOpen -> { libraryOpen = false; true }
            workshopOpen -> { if (graph.workshop.open.value != null) graph.workshop.hide() else workshopOpen = false; true }
            todoOpen -> { todoOpen = false; true }
            billsOpen -> { billsOpen = false; true }
            mapOpen && trialOpen -> { val f = graph.maps(scope).flight; if (f.value != null) f.value = null else mapOpen = false; true }
            trialOpen -> { val inner = trialInner; if (inner != null) inner() else trialOpen = false; true }
            linkOpen -> { linkOpen = false; true }
            puzzlesOpen -> { puzzlesOpen = false; true }
            mapOpen -> { val f = graph.maps(scope).flight; if (f.value != null) f.value = null else mapOpen = false; true }
            sleeping -> { sleeping = false; true }
            controller.mode.value == CoreMode.LISTENING || controller.mode.value == CoreMode.SPEAKING -> { controller.stopEverything(); true }
            tab == Tab.SETTINGS && settingsPage != null -> { settingsPage = null; true }
            tab != Tab.RICK -> { tab = Tab.RICK; true }
            else -> false
        }
        // … or out of everything at once ("ana ekran", 👋 a wave, ✋✋).
        fun closeAll() {
            if (approval != null) graph.installer.answerApproval(false)
            cameraOpen = false
            homeOpen = false
            libraryOpen = false
            workshopOpen = false
            todoOpen = false
            billsOpen = false
            trialOpen = false
            puzzlesOpen = false
            linkOpen = false
            mapOpen = false
            emergencyOpen = false
            toolsOpen = false
            menuOpen = false
            settingsPage = null
            sleeping = false
            spotlight = null
            tab = Tab.RICK
        }
        androidx.compose.runtime.DisposableEffect(Unit) {
            io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisUi.backHandler = { goBack() }
            onDispose { io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisUi.backHandler = null }
        }
        val turnsNow by controller.turns.collectAsState()
        val modeNow by controller.mode.collectAsState()
        val downloading by graph.installer.busy.collectAsState()
        // A picture or video being drawn: minutes on a phone, with a model of several GB in memory.
        val drawingNow by (controller.studio?.busy ?: kotlinx.coroutines.flow.MutableStateFlow(false)).collectAsState()
        // The workshop writing a program (the model is busy for minutes), or open with a program in use.
        val coding by graph.workshop.busy.collectAsState()
        val drawing = drawingNow || coding || workshopOpen
        // Sleep after a while without use (any question, answer, tab or panel restarts the wait). Never
        // while a download runs or a picture is drawn: the progress stays in view, and the microphone and
        // speech models the sleep screen loads would only compete with them for memory (D86: on a phone
        // that made Android close Rick when it woke, losing the picture).
        LaunchedEffect(turnsNow.size, modeNow, tab, toolsOpen, settingsPage, cameraOpen, homeOpen, linkOpen, mapOpen, sleeping, waking, wizard, settings.sleepAfterMin, downloading, drawing) {
            if (mapOpen) return@LaunchedEffect
            if (!SleepPolicy.mayStartTimer(sleeping, waking, wizard, downloading, drawing, settings.sleepAfterMin)) return@LaunchedEffect
            kotlinx.coroutines.delay(settings.sleepAfterMin * 60_000L)
            if (controller.mode.value == CoreMode.IDLE && !cameraOpen && !linkOpen && approval == null &&
                !graph.installer.busy.value && controller.studio?.busy?.value != true && !graph.workshop.busy.value
            ) sleeping = true
        }
        LaunchedEffect(sleeping) { graph.bridge.keepScreenOn(sleeping) }
        // Hands-free standby only in normal use: not asleep (the sleep screen listens itself), waking or in the wizard.
        val awake = !sleeping && !waking && !wizard
        androidx.compose.runtime.DisposableEffect(awake) {
            controller.setAppAwake(awake)
            onDispose {}
        }
        LaunchedEffect(controller) {
            controller.linkRequests.collect { r -> linkRequest = r; linkOpen = true }
        }
        LaunchedEffect(Unit) { graph.startLinkHub(scope) }
        val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
        LaunchedEffect(controller) { controller.copies.collect { clipboard.setText(androidx.compose.ui.text.AnnotatedString(it)) } }
        LaunchedEffect(controller) {
            kotlinx.coroutines.flow.merge(controller.appCommands, kotlinx.coroutines.flow.flow { controller.takeWaitingScreen()?.let { emit(it) } }).collect { c ->
                when (c) {
                    is io.github.ahmetdurmus1218.jarvis.core.router.QuickCommand.HandControl -> if (c.on) cameraOpen = true
                    is io.github.ahmetdurmus1218.jarvis.core.router.QuickCommand.Home -> c.action.notice()?.let { notice = it }
                    io.github.ahmetdurmus1218.jarvis.core.router.QuickCommand.Back -> goBack()
                    io.github.ahmetdurmus1218.jarvis.core.router.QuickCommand.MainScreen -> closeAll()
                    is io.github.ahmetdurmus1218.jarvis.core.router.QuickCommand.Bills -> { sleeping = false; toolsOpen = false; menuOpen = false; billsOpen = true }
                    io.github.ahmetdurmus1218.jarvis.core.router.QuickCommand.Map -> { sleeping = false; toolsOpen = false; menuOpen = false; mapOpen = true }
                    is io.github.ahmetdurmus1218.jarvis.core.router.QuickCommand.Own -> {
                        // Whatever stands open makes room: what was asked for must not come up behind it.
                        closeAll()
                        when (val a = c.ask) {
                            io.github.ahmetdurmus1218.jarvis.core.router.AppAsk.Tools -> toolsOpen = true
                            io.github.ahmetdurmus1218.jarvis.core.router.AppAsk.TranslatePhoto ->
                                if (graph.bridge.platform == io.github.ahmetdurmus1218.jarvis.core.models.Platform.ANDROID) cameraOpen = true
                                else scope.launch { graph.bridge.pickImageJpeg()?.let { controller.askAboutImage(io.github.ahmetdurmus1218.jarvis.ui.screens.QUESTION_TRANSLATE, it) } }
                            is io.github.ahmetdurmus1218.jarvis.core.router.AppAsk.Open -> controller.guide(GuideNav.Open(a.place))
                            else -> {}
                        }
                    }
                    is io.github.ahmetdurmus1218.jarvis.core.router.QuickCommand.Puzzle -> { sleeping = false; toolsOpen = false; menuOpen = false; puzzleAsk = c.ask; puzzlesOpen = true }
                    io.github.ahmetdurmus1218.jarvis.core.router.QuickCommand.Emergency -> { sleeping = false; emergencyOpen = true; emergencyTopic = io.github.ahmetdurmus1218.jarvis.core.emergency.Emergency.sectionFor(controller.turns.value.lastOrNull()?.user.orEmpty()) }
                    is io.github.ahmetdurmus1218.jarvis.core.router.QuickCommand.Page -> io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisUi.pageScroll?.let { sc ->
                        val height = when (sc) {
                            is androidx.compose.foundation.ScrollState -> sc.viewportSize
                            is androidx.compose.foundation.lazy.LazyListState -> sc.layoutInfo.viewportSize.height
                            else -> 0
                        }
                        scope.launch { sc.animateScrollBy(c.dir * height * 0.7f) }
                    }
                    io.github.ahmetdurmus1218.jarvis.core.router.QuickCommand.Sleep -> scope.launch {
                        kotlinx.coroutines.delay(3_500) // let it finish saying so
                        sleeping = true
                    }
                    else -> {}
                }
            }
        }
        val learned by controller.learned.collectAsState()
        // Bills (D165): once a day when Rick is opened, and by the phone itself at ten in the morning.
        val billsNow by controller.billsChanged.collectAsState()
        LaunchedEffect(billsNow) { graph.bridge.remindBills(io.github.ahmetdurmus1218.jarvis.core.bills.BillReminder.next(graph.bills.open(), NowProvider.System.now())) }
        LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(1_200)
            graph.bills.reminderToday(io.github.ahmetdurmus1218.jarvis.core.bills.Days.of(NowProvider.System.now()))?.let { notice = "🧾 $it" }
        }
        LaunchedEffect(learned) { if (learned.isNotEmpty()) notice = "🧠 HAFIZAYA EKLENDİ · " + learned.joinToString(" · ") }
        LaunchedEffect(notice) {
            if (notice != null) { kotlinx.coroutines.delay(if (notice!!.startsWith("🧾")) 9_000 else 3_500); notice = null }
        }

        LaunchedEffect(settings.memoryEnabled) { graph.memory.setEnabled(settings.memoryEnabled) }
        // The floating Rick comes back with the app when the user left it on.
        LaunchedEffect(settings.bubble) {
            val f = graph.bridge.floating ?: return@LaunchedEffect
            if (settings.bubble && f.allowed() && !f.running.value) f.start(settings.bubbleHands)
        }
        LaunchedEffect(settings.face) { io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisUi.face = settings.face }
        LaunchedEffect(settings.look) { JarvisUi.look = settings.look }
        // Rick's real eyes: decoded once, off the main thread, and only the ones the chosen look shows
        // (the photographed eye's layers alone take tens of megabytes).
        LaunchedEffect(settings.look) {
            if (settings.look == "eye" && JarvisUi.videoEyes == null) {
                JarvisUi.videoEyes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    io.github.ahmetdurmus1218.jarvis.ui.components.VideoEyesAssets.load(graph.bridge::bundledImage, graph.bridge::bundledText)
                }
            }
            if (settings.look == "eye1" && JarvisUi.eye == null) {
                JarvisUi.eye = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    io.github.ahmetdurmus1218.jarvis.ui.components.EyeAssets.load(graph.bridge::bundledImage, graph.bridge::bundledText)
                }
            }
        }
        // The pupils follow the room's light (the phone's light sensor).
        LaunchedEffect(Unit) { graph.bridge.ambientLux.collect { JarvisUi.ambientLux = it } }
        // A smile, joy, sadness or surprise in Rick's eyes for a moment after a turn.
        LaunchedEffect(controller) { controller.emotion.collect { JarvisUi.emotion = it } }
        // The voice chosen in Settings (man / woman, Rick's own or the phone's).
        LaunchedEffect(settings.voiceId) { graph.bridge.speechOutput?.choose(settings.voiceId) }
        LaunchedEffect(Unit) { graph.bridge.downloader.refresh() }
        // A nearly full phone: say so when Rick opens and after every download (once per change).
        val installedNow by graph.installer.installedVersion.collectAsState()
        LaunchedEffect(installedNow, wizard) {
            if (wizard) return@LaunchedEffect
            val free = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { graph.bridge.freeStorageBytes() }.getOrDefault(0L) }
            io.github.ahmetdurmus1218.jarvis.core.models.StorageCheck.lowWarning(free)?.let { controller.showNotice("⚠ $it") }
        }
        // Load the language model and the speech recognizer as soon as the app is open (and again
        // after the wizard installed them), so the first question is answered without a long wait.
        LaunchedEffect(wizard) {
            if (wizard) return@LaunchedEffect
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                // Loaded and Rick's instructions already read (D129): the first "merhaba" reads only its own words.
                runCatching { controller.getReady(force = true) }
                runCatching { graph.bridge.speechInput?.warmUp() }
            }
            graph.bridge.modelNotice()?.let { controller.showNotice(it) }
        }

        // Edge-to-edge on Android: keep everything clear of the status bar, navigation bar and keyboard.
        // ☰ → El ile yönet: the hands drive the app (not over the effects screen, the wizard or sleep).
        val handCam = graph.bridge.camera
        val handNavOn = settings.handNav && handCam != null && !cameraOpen && !wizard && !sleeping && !waking
        val handFull = handNavOn && settings.handNavFull
        val handState = remember { io.github.ahmetdurmus1218.jarvis.ui.screens.HandNavState() }
        SideEffect { JarvisUi.seeThrough = handFull }
        val tabBounds = remember { androidx.compose.runtime.mutableStateMapOf<Tab, androidx.compose.ui.geometry.Rect>() }
        val phone = graph.bridge.platform == io.github.ahmetdurmus1218.jarvis.core.models.Platform.ANDROID
        fun handNavToggle() {
            val cam = graph.bridge.camera
            when {
                settings.handNav -> graph.settings.update { it.copy(handNav = false) }
                cam == null -> controller.showNotice("Bu cihazda kamera yok.")
                !cam.trackingReady() -> {
                    controller.showNotice("Önce el takibini indirin (8 MB); sonra ＋ → El ile yönet.")
                    cameraOpen = true
                }
                else -> graph.settings.update { it.copy(handNav = true) }
            }
        }
        // D81: a video or sound file to ask about. The PC first needs FFmpeg, offered here once.
        val pickMedia: (suspend () -> io.github.ahmetdurmus1218.jarvis.core.media.MediaClip?)? = graph.bridge.media?.let { reader ->
            suspend {
                if (reader.ready()) reader.pick()
                else {
                    val group = reader.group
                    val items = graph.registry.forPlatform(graph.bridge.platform).filter { it.group == group }
                    if (items.isNotEmpty()) {
                        graph.installer.installInBackground(items, "Video ve ses dosyalarını okumak için FFmpeg (yalnızca bu bilgisayarda çalışır, dosyalarınız dışarı çıkmaz).")
                        controller.showNotice("Video okuyucu (FFmpeg) indiriliyor. Bitince dosyayı yeniden seçin.")
                    }
                    null
                }
            }
        }
        // D100: any file → "ne yapayım?". Video and sound work on the PC needs FFmpeg, offered here once.
        val giveFile: (() -> Unit)? = graph.bridge.fileWorks?.let { works ->
            {
                scope.launch {
                    val f = works.pick() ?: return@launch
                    controller.giveFile(f)
                }
            }
        }
        // A file given from anywhere (the card, or dropped on the PC's window): Rick's tab, and on the PC
        // FFmpeg offered once for a video or a sound.
        LaunchedEffect(controller) {
            controller.filesGiven.collect { f ->
                tab = Tab.RICK
                val works = graph.bridge.fileWorks ?: return@collect
                val media = f.kind == io.github.ahmetdurmus1218.jarvis.core.media.FileTasks.Kind.VIDEO || f.kind == io.github.ahmetdurmus1218.jarvis.core.media.FileTasks.Kind.AUDIO
                val group = works.group
                if (media && group != null && !works.ready()) {
                    val items = graph.registry.forPlatform(graph.bridge.platform).filter { it.group == group }
                    if (items.isNotEmpty()) graph.installer.installInBackground(items, "Video ve ses dosyalarıyla çalışmak için FFmpeg (yalnızca bu bilgisayarda çalışır, dosyalarınız dışarı çıkmaz).")
                }
            }
        }
        // The ＋ sheet (D87): titles are the guide's section names (Guide.Place.section); the five the
        // user asked for first are the big tiles.
        val ask: (String, suspend () -> ByteArray?) -> Unit = { question, source ->
            scope.launch { source()?.let { tab = Tab.RICK; controller.askAboutImage(question, it) } }
        }
        val toolCards = listOfNotNull(
            if (graph.bridge.trial) io.github.ahmetdurmus1218.jarvis.ui.screens.ToolCard("✨", "Yenilikleri dene", "Bu deneme sürümünde yeni olan her şey, örneklerle", favourite = true) { trialOpen = true } else null,
            io.github.ahmetdurmus1218.jarvis.ui.screens.ToolCard("📷", "Kamera", if (phone) "Rick'e bir şey gösterin" else "Bir resim seçin, Rick anlatsın", favourite = true) {
                if (phone) cameraOpen = true else ask(io.github.ahmetdurmus1218.jarvis.ui.screens.QUESTION_WHAT, graph.bridge::pickImageJpeg)
            },
            io.github.ahmetdurmus1218.jarvis.ui.screens.ToolCard("🎬", "Video ve ses", "Bir video ya da kayıt seçin, Rick anlatsın", favourite = true) {
                pickMedia?.let { pick ->
                    scope.launch {
                        pick()?.let { tab = Tab.RICK; controller.askAboutMedia(if (it.isVideo) io.github.ahmetdurmus1218.jarvis.ui.screens.QUESTION_VIDEO else io.github.ahmetdurmus1218.jarvis.ui.screens.QUESTION_SOUND, it) }
                    }
                } ?: controller.showNotice("Bu cihaz video okuyamıyor.")
            },
            giveFile?.let { io.github.ahmetdurmus1218.jarvis.ui.screens.ToolCard("📎", "Dosya ver", "Özet, MP3, MP4, altyazı, dublaj, slayt", favourite = true) { it() } },
            io.github.ahmetdurmus1218.jarvis.ui.screens.ToolCard("🛠", "Atölye", "Program yazdırın: Rick yazar, dener, düzeltir", favourite = true) { workshopOpen = true },
            io.github.ahmetdurmus1218.jarvis.ui.screens.ToolCard("📚", "Kitaplık", "Kitaplarınız ve notlarınız", favourite = true) { libraryOpen = true },
            io.github.ahmetdurmus1218.jarvis.ui.screens.ToolCard("✋", "El kontrolü", "Kamera ile efektler", favourite = true) { cameraOpen = true },
            io.github.ahmetdurmus1218.jarvis.ui.screens.ToolCard("🌙", "Uyku modu", "İki alkışla uyanır", favourite = true) { sleeping = true },
            io.github.ahmetdurmus1218.jarvis.ui.screens.ToolCard("📄", "Belge ekle", "PDF, Word, Excel, PowerPoint: Rick onlara dayanarak cevaplar", favourite = true) { tab = Tab.SETTINGS; settingsPage = SettingsPage.DOCS },
            io.github.ahmetdurmus1218.jarvis.ui.screens.ToolCard("🆘", "Acil durum", "112 ve ilk yardım, internetsiz", urgent = true) { emergencyOpen = true },
            io.github.ahmetdurmus1218.jarvis.ui.screens.ToolCard("🗺", "Harita", "Yerinizi görün, yer arayın, yol tarifi alın: internetsiz", favourite = true) { mapOpen = true },
            io.github.ahmetdurmus1218.jarvis.ui.screens.ToolCard("🖼", "Resim seç", "Bir fotoğrafı Rick'e sorun") { ask(io.github.ahmetdurmus1218.jarvis.ui.screens.QUESTION_WHAT, graph.bridge::pickImageJpeg) },
            if (phone && !graph.bridge.seesScreen) null
            else if (phone) io.github.ahmetdurmus1218.jarvis.ui.screens.ToolCard("👀", "Ekrana bak", "Arkadaki uygulamanın ekranı: Android her seferinde izin sorar") { ask(io.github.ahmetdurmus1218.jarvis.core.vision.ScreenAsk.DEFAULT_QUESTION, graph.bridge::screenshotJpeg) }
            else io.github.ahmetdurmus1218.jarvis.ui.screens.ToolCard("🖥", "Ekranı göster", "Ekranda ne var, Rick anlatsın") { ask(io.github.ahmetdurmus1218.jarvis.core.vision.ScreenAsk.DEFAULT_QUESTION, graph.bridge::screenshotJpeg) },
            io.github.ahmetdurmus1218.jarvis.ui.screens.ToolCard("🌍", "Yazı çevir", "Yabancı tabela, menü ya da etiketin fotoğrafı: Türkçesi üstüne yazılır") { ask(io.github.ahmetdurmus1218.jarvis.ui.screens.QUESTION_TRANSLATE, graph.bridge::pickImageJpeg) },
            io.github.ahmetdurmus1218.jarvis.ui.screens.ToolCard("🧩", "Bulmacalar", "Sudoku, mayın tarlası, kare karalamaca: internetsiz") { puzzleAsk = null; puzzlesOpen = true },
            io.github.ahmetdurmus1218.jarvis.ui.screens.ToolCard("☕", "Kahve falı", "Fincan fotoğrafını seçin") { ask(io.github.ahmetdurmus1218.jarvis.ui.screens.QUESTION_FORTUNE, graph.bridge::pickImageJpeg) },
            io.github.ahmetdurmus1218.jarvis.ui.screens.ToolCard("☀", "Günlük brifing", "Günün özeti, yapılacaklar") { tab = Tab.RICK; controller.send("Rick, brifing ver") },
            io.github.ahmetdurmus1218.jarvis.ui.screens.ToolCard("✅", "Yapılacaklar", "Listeniz; \"not al\" demeniz yeter") { todoOpen = true },
            io.github.ahmetdurmus1218.jarvis.ui.screens.ToolCard("🧾", "Faturalarım", "Tutar ve son gün; zamanı gelince hatırlatırım", favourite = true) { billsOpen = true },
            io.github.ahmetdurmus1218.jarvis.ui.screens.ToolCard(if (phone) "💻" else "📱", "Bağlantı", if (phone) "PC ile ses üzerinden" else "Telefon ile ses üzerinden") { linkRequest = null; linkOpen = true },
            io.github.ahmetdurmus1218.jarvis.ui.screens.ToolCard("🏠", "Ev", "Işıklar ve kahve (simülasyon)") { homeOpen = true },
            io.github.ahmetdurmus1218.jarvis.ui.screens.ToolCard("🖐", if (settings.handNav) "El ile yönetimi kapat" else "El ile yönet", "Uygulamayı elinizle gezin") { handNavToggle() },
        )
        // Go to a place and start there ("Aç ve başlat", a chip of the tour, a drawing from the chat).
        fun open(place: Place) {
            spotlight = null
            toolsHighlight = null
            tab = place.tab
            when (place.tab) {
                Tab.RICK -> {
                    settingsPage = null
                    val card = toolCards.firstOrNull { it.title == place.section || (place == Place.HAND && it.title == "El kontrolü") }
                    card?.onClick?.invoke()
                }
                Tab.STUDIO -> studioSection = if (place == Place.STUDIO_IMAGE) io.github.ahmetdurmus1218.jarvis.ui.studio.StudioSection.IMAGE else null
                Tab.SETTINGS -> settingsPage = SettingsPage.byTitle(place.section)
            }
        }
        LaunchedEffect(controller) {
            controller.guideNav.collect { nav ->
                when (nav) {
                    // A drawing from the chat: the Studio shows it in its own section (a chart in "Grafik").
                    is GuideNav.Open -> open(nav.place)
                    is GuideNav.Show -> spotlight = nav.place
                    is GuideNav.Workshop -> {
                        tab = Tab.RICK
                        toolsOpen = false
                        if (nav.id == null) graph.workshop.hide() else graph.workshop.show(nav.id)
                        workshopOpen = true
                    }
                }
            }
        }
        androidx.compose.runtime.CompositionLocalProvider(LocalUndos provides controller.undos, io.github.ahmetdurmus1218.jarvis.ui.fx.LocalFxArt provides remember { { path: String -> graph.bridge.bundledImage(path) } }) {
        Box(Modifier.fillMaxSize().background(JarvisColors.Background).windowInsetsPadding(WindowInsets.safeDrawing)) {
            if (handFull && handCam != null) io.github.ahmetdurmus1218.jarvis.ui.screens.HandNavBackdrop(handCam, handState)
            val camera = graph.bridge.camera
            if (cameraOpen) {
                CameraScreen(
                    camera, controller, graph.installer,
                    trackingItems = camera?.let { c -> graph.registry.forPlatform(graph.bridge.platform).filter { it.group == c.trackingGroup } }.orEmpty(),
                    settingsStore = graph.settings,
                    onClose = { cameraOpen = false },
                )
            } else if (wizard) {
                WizardScreen(graph.bridge, graph.registry, graph.installer, controller) {
                    graph.settings.update { it.copy(wizardDone = true) }
                    wizard = false
                }
            } else {
                // D103: one chat screen; the menu (☰ on a phone, the list on the left on a PC) has the chats,
                // the Studio and Ayarlar. The Studio opens next to the chat on a wide window, over it on a phone.
                val pages: @Composable (Tab) -> Unit = { shown ->
                    when (shown) {
                        Tab.RICK -> {
                            // Re-read after every install, so the offer disappears once Whisper is in place.
                            val installed by graph.installer.installedVersion.collectAsState()
                            val stt = graph.bridge.speechInput
                            val offer = remember(installed, stt) {
                                stt?.ownModelGroup?.let { g ->
                                    graph.registry.forPlatform(graph.bridge.platform).filter { it.group == g }
                                        .takeIf { it.isNotEmpty() }?.let {
                                            if (g == io.github.ahmetdurmus1218.jarvis.core.stt.Balbal.GROUP) SpeechModelOffer(
                                                it, graph.installer, what = "Ses tanıma",
                                                reason = "Mikrofon: ${AssistantName.SHORT}'in kendi Türkçe ses tanıması (balbal-v2). Kurulduktan sonra ses tanıma tamamen internetsiz çalışır.",
                                            ) else SpeechModelOffer(it, graph.installer)
                                        }
                                }
                            }
                            val tts = graph.bridge.speechOutput
                            val voiceOffer = remember(installed, tts) {
                                tts?.ownModelGroup?.let { g ->
                                    graph.registry.forPlatform(graph.bridge.platform).filter { it.group == g }
                                        .takeIf { it.isNotEmpty() }?.let {
                                            SpeechModelOffer(
                                                it, graph.installer, what = "Ses",
                                                reason = "Ses: ${AssistantName.SHORT}'in kendi Türkçe sesi (Piper). Kurulduktan sonra cevaplar internetsiz, sesli okunur.",
                                                button = "🔊 ${AssistantName.SHORT}'in sesini indir",
                                            )
                                        }
                                }
                            }
                            val brainOffer = remember(installed) {
                                graph.brainItems()?.let {
                                    SpeechModelOffer(
                                        it, graph.installer, what = "Dil modeli",
                                        reason = "Dil modeli: ${AssistantName.SHORT}'in düşünen beyni (${it.first().title}). Kurulduktan sonra her soruya internetsiz cevap verir.",
                                        button = "🧠 ${AssistantName.SHORT}'in beynini kur",
                                    )
                                }
                            }
                            // A model a request asked for (the voice model, D109), offered until installed.
                            val wantedGroup by controller.modelWanted.collectAsState()
                            val wantedOffer = remember(installed, wantedGroup) {
                                wantedGroup?.let { g ->
                                    graph.registry.forPlatform(graph.bridge.platform).filter { it.group == g }
                                        .takeIf { items -> items.isNotEmpty() && items.any { !graph.bridge.models.isInstalled(it) } }
                                        ?.let {
                                            if (g == "music-ace") SpeechModelOffer(
                                                it, graph.installer, what = "Müzik modeli",
                                                reason = "ACE-Step 1.5 (MIT): sözlerden şarkı besteler ve söyler. Şarkılar cihazdan çıkmaz.",
                                                button = "🎵 Müzik modelini indir",
                                            ) else if (g == "picture-klein") SpeechModelOffer(
                                                it, graph.installer, what = "Fotoğraf düzenleme modeli",
                                                reason = "FLUX.2 klein 4B (Apache-2.0): fotoğrafı tarif ettiğiniz gibi değiştirir. Fotoğraflar bilgisayardan çıkmaz.",
                                                button = "🎨 Fotoğraf düzenleme modelini indir",
                                            ) else if (g == io.github.ahmetdurmus1218.jarvis.ui.studio.PhotoFixer.ERASE_GROUP) SpeechModelOffer(
                                                it, graph.installer, what = "Resimden silme modeli",
                                                reason = "MI-GAN (MIT, yaklaşık 30 MB): boyadığınız şeyi fotoğraftan siler. Fotoğraflar cihazdan çıkmaz.",
                                                button = "🧽 Silme modelini indir",
                                            ) else if (g == io.github.ahmetdurmus1218.jarvis.ui.studio.PhotoFixer.REDRAW_GROUP || g == "picture-sd-turbo") SpeechModelOffer(
                                                it, graph.installer, what = "Resme ekleme modeli",
                                                reason = "SD-Turbo ile boyadığınız yere çizim (deneme: yavaş, her zaman gerçekçi olmaz). Fotoğraflar cihazdan çıkmaz.",
                                                button = "🖌 Ekleme modelini indir",
                                            ) else if (g == "lip-sync") SpeechModelOffer(
                                                it, graph.installer, what = "Dudak senkronu modeli",
                                                reason = "Wav2Lip + YuNet (yalnız kişisel, ticari olmayan kullanım). Videolar cihazdan çıkmaz.",
                                                button = "👄 Dudak senkronu modelini indir",
                                            ) else SpeechModelOffer(
                                                it, graph.installer, what = "Ses öğrenme modeli",
                                                reason = "Ses klonlama: Chatterbox çok dilli (MIT). Kayıtlar ve öğrenilen sesler cihazdan çıkmaz.",
                                                button = "🎙 Ses öğrenme modelini indir",
                                            )
                                        }
                                }
                            }
                            val vision = VisionActions(
                                // The phone opens its camera; the PC opens hand control as a demo.
                                openCamera = { cameraOpen = true },
                                screenshot = { graph.bridge.screenshotJpeg() },
                                pickImage = { graph.bridge.pickImageJpeg() },
                                // The PC has no live camera: it shows the screen or an image instead.
                                desktop = graph.bridge.platform == io.github.ahmetdurmus1218.jarvis.core.models.Platform.DESKTOP,
                                seesScreen = graph.bridge.seesScreen || graph.bridge.platform == io.github.ahmetdurmus1218.jarvis.core.models.Platform.DESKTOP,
                                pickMedia = pickMedia,
                            )
                            val chat: @Composable () -> Unit = {
                                // The ☰ menu became the Araçlar tab (v1.9).
                                ChatScreen(
                                    controller, graph.engineLabel, stt != null, offer, vision, voiceOffer, brainOffer, onTools = { toolsOpen = true },
                                    wantedModel = wantedOffer,
                                    onMenu = { menuOpen = true },
                                    onMenuBounds = { r -> tabBounds[Tab.STUDIO] = r; tabBounds[Tab.SETTINGS] = r },
                                )
                            }
                            if (settings.hudMark == 2) Mark2(graph, settings.city, chat) else chat()
                        }
                        Tab.STUDIO -> io.github.ahmetdurmus1218.jarvis.ui.studio.StudioScreen(
                            controller, graph.bridge, graph.bridge.speechInput != null, studioSection,
                            installer = graph.installer,
                            depthItems = graph.bridge.depth?.let { d -> graph.registry.forPlatform(graph.bridge.platform).filter { it.group == d.group } }.orEmpty(),
                            pictureItems = { p ->
                                val also = p.offer?.alsoIds.orEmpty()
                                graph.registry.forPlatform(graph.bridge.platform).filter { it.group == p.group || (it.id in also && !graph.bridge.models.isInstalled(it)) }
                            },
                            videoItems = graph.bridge.videos?.let { v ->
                                graph.registry.forPlatform(graph.bridge.platform).filter { it.group == v.group || it.id == io.github.ahmetdurmus1218.jarvis.ui.studio.GgufVideoModel.ENGINE_ID }
                            }.orEmpty(),
                        )
                        Tab.SETTINGS -> io.github.ahmetdurmus1218.jarvis.ui.screens.SettingsHome(
                            settingsPage, onPage = { settingsPage = it },
                            fullOffline = settings.fullOffline, onFullOffline = { v -> graph.settings.update { it.copy(fullOffline = v) } },
                            version = graph.bridge.appVersion,
                            scroll = settingsScroll,
                        ) { page ->
                            when (page) {
                                SettingsPage.MODELS -> ModelsScreen(graph.bridge, graph.registry, graph.installer, titled = false)
                                SettingsPage.NETLOG -> NetworkLogScreen(netEvents, formatTime, titled = false)
                                SettingsPage.FACTS, SettingsPage.LEARNED, SettingsPage.DOCS -> Column(Modifier.fillMaxSize().background(JarvisUi.page)) {
                                    if (page == SettingsPage.LEARNED) MemoryHeader(graph)
                                    Box(Modifier.weight(1f)) {
                                        val section = when (page) {
                                            SettingsPage.FACTS -> io.github.ahmetdurmus1218.jarvis.ui.screens.MEMORY_FACTS
                                            SettingsPage.LEARNED -> io.github.ahmetdurmus1218.jarvis.ui.screens.MEMORY_LEARNED
                                            else -> io.github.ahmetdurmus1218.jarvis.ui.screens.MEMORY_DOCS
                                        }
                                        MemoryScreen(graph.memory, graph.settings, graph.documents, graph.bridge, graph.learning, section = section, study = if (controller.canStudy) ({ controller.studyNow() }) else null)
                                    }
                                }
                                else -> SettingsScreen(graph.bridge, graph.settings, graph.registry, graph.installer, graph.assistant.speed, titled = false, page = page, ownerVoices = graph.ownerVoices, onBenchmark = onBenchmark, checkGraph = graph, checkController = controller) { wizard = true }
                            }
                        }
                    }
                }
                fun go(t: Tab) { settingsPage = null; tab = t; spotlight = null; toolsHighlight = null; menuOpen = false }
                RickShell(
                    tab = tab,
                    menuOpen = menuOpen,
                    onMenuClose = { menuOpen = false },
                    onBack = { go(Tab.RICK) },
                    menu = { mod, inSidebar ->
                        io.github.ahmetdurmus1218.jarvis.ui.screens.ChatListPanel(
                            controller,
                            open = when (tab) {
                                Tab.STUDIO -> io.github.ahmetdurmus1218.jarvis.ui.screens.MenuSpot.STUDIO
                                Tab.SETTINGS -> io.github.ahmetdurmus1218.jarvis.ui.screens.MenuSpot.SETTINGS
                                Tab.RICK -> null
                            },
                            onNewChat = { controller.newChat(); go(Tab.RICK) },
                            onOpenChat = { id -> controller.openChat(id); go(Tab.RICK) },
                            onStudio = { go(Tab.STUDIO) },
                            onSettings = { go(Tab.SETTINGS) },
                            modifier = mod,
                            onSpot = { spot, r ->
                                if (inSidebar) tabBounds[if (spot == io.github.ahmetdurmus1218.jarvis.ui.screens.MenuSpot.STUDIO) Tab.STUDIO else Tab.SETTINGS] = r
                            },
                        )
                    },
                    // Mark 2 has panels of its own.
                    side = if (settings.hudMark != 2) ({ SidePanel(graph) { go(Tab.STUDIO) } }) else null,
                    pages = pages,
                )
            }
            if (trialOpen && !cameraOpen) io.github.ahmetdurmus1218.jarvis.ui.screens.TrialScreen(
                decode = graph.bridge::bundledImage, onTools = { toolsOpen = true },
                onMap = {
                    val hub = graph.maps(scope)
                    hub.refresh()
                    hub.desk.wayTo(io.github.ahmetdurmus1218.jarvis.core.map.MapEnd("Kordon (örnek)", io.github.ahmetdurmus1218.jarvis.core.map.LatLon(40.1553, 26.4142)), io.github.ahmetdurmus1218.jarvis.core.map.MapEnd("Örnek başlangıç", io.github.ahmetdurmus1218.jarvis.core.map.LatLon(40.1420, 26.4060)))
                    mapOpen = true
                },
                onInner = { trialInner = it },
            ) { trialOpen = false }
            // Over the trial list as well: the wheel opens from there. What is chosen on it must not stay behind the list.
            if (toolsOpen) io.github.ahmetdurmus1218.jarvis.ui.screens.ToolsSheet(
                if (trialOpen) toolCards.drop(1).map { c -> c.copy(onClick = { trialOpen = false; c.onClick() }) } else toolCards, toolsHighlight,
            ) { toolsOpen = false; toolsHighlight = null }
            if (mapOpen) {
                val hub = remember { graph.maps(scope) }
                val statuses by graph.installer.status.collectAsState()
                val version by graph.installer.installedVersion.collectAsState()
                val first = remember { version }
                // Looked at again only when a file came or went: a way being worked out is not thrown away.
                LaunchedEffect(version) { if (!hub.ready() || version != first) hub.refresh() }
                val items = hub.items
                io.github.ahmetdurmus1218.jarvis.ui.map.MapScreen(
                    hub, phone = graph.bridge.platform == io.github.ahmetdurmus1218.jarvis.core.models.Platform.ANDROID, formatTime = formatTime, now = { NowProvider.System.now().epochMillis },
                    install = { graph.installer.installInBackground(items, "Çevrimdışı harita: tüm Türkiye, yol tarifi ve yer arama") },
                    installing = items.firstNotNullOfOrNull { statuses[it.id] as? ItemStatus.Downloading }?.let { d -> if (d.total > 0) (d.bytes.toFloat() / d.total).coerceIn(0f, 1f) else 0f },
                    onCall = if (graph.bridge.platform == io.github.ahmetdurmus1218.jarvis.core.models.Platform.ANDROID) ({ number: String -> scope.launch { graph.bridge.execute(io.github.ahmetdurmus1218.jarvis.core.router.QuickCommand.Device(io.github.ahmetdurmus1218.jarvis.core.device.DeviceAction.Call(number))) }; Unit }) else null,
                    keepScreenOn = graph.bridge::keepScreenOn,
                ) { mapOpen = false }
            }
            if (homeOpen) HomePanel(graph.home) { homeOpen = false }
            if (todoOpen) io.github.ahmetdurmus1218.jarvis.ui.screens.TodoPanel(graph.todos) { todoOpen = false }
            if (billsOpen) {
                val changed by controller.billsChanged.collectAsState()
                io.github.ahmetdurmus1218.jarvis.ui.screens.BillsPanel(graph.bills, changed, onChange = controller::billsTouched) { billsOpen = false }
            }
            if (puzzlesOpen) io.github.ahmetdurmus1218.jarvis.ui.screens.PuzzlePanel(graph.puzzles, puzzleAsk) { puzzlesOpen = false }
            if (linkOpen) io.github.ahmetdurmus1218.jarvis.ui.screens.LinkPanel(graph, controller, linkRequest) { linkOpen = false; linkRequest = null }
            if (workshopOpen) io.github.ahmetdurmus1218.jarvis.ui.workshop.WorkshopPanel(
                graph.workshop, graph.bridge.workshopBox,
                phone = graph.bridge.platform == io.github.ahmetdurmus1218.jarvis.core.models.Platform.ANDROID, formatTime = formatTime,
            ) { graph.workshop.hide(); workshopOpen = false }
            if (libraryOpen) LibraryPanel(graph.library, graph.assistant, pickPhoto = { graph.bridge.pickImageJpeg() }) { libraryOpen = false }
            if (emergencyOpen) {
                // The phone opens its dialer with the number (the user presses call); the PC cannot call.
                val dial: (suspend (String) -> String?)? = if (graph.bridge.platform == io.github.ahmetdurmus1218.jarvis.core.models.Platform.ANDROID) {
                    { number ->
                        graph.bridge.execute(
                            io.github.ahmetdurmus1218.jarvis.core.router.QuickCommand.Device(io.github.ahmetdurmus1218.jarvis.core.device.DeviceAction.Call(number)),
                        )
                    }
                } else null
                io.github.ahmetdurmus1218.jarvis.ui.screens.EmergencyPanel(dial, emergencyTopic) { emergencyOpen = false; emergencyTopic = null }
            }
            if (sleeping) {
                // Asked to sleep while drawing ("uyu"): no speech models are loaded next to the picture model.
                SleepScreen(graph.bridge, settings, light = drawing || downloading) { sleeping = false; waking = true }
            } else if (waking) {
                val checks = remember {
                    listOf(
                        "Beyin" to graph.engineLabel,
                        "Ses tanıma" to (graph.bridge.speechInput?.engineName ?: "yok"),
                        "Ses" to (graph.bridge.speechOutput?.engineName ?: "yok"),
                        "Kütüphane" to (graph.wiki?.installedBooks()?.takeIf { it.isNotEmpty() }?.joinToString(", ") ?: "kurulu değil"),
                        "Belgeler" to "${graph.documents.list().size} belge",
                        "Ev" to "simülasyon · 2 ışık, 2 kahve makinesi",
                        "Ağ" to "kapalı · her şey bu cihazda",
                    )
                }
                val hour = remember { NowProvider.System.now().hour }
                WakeSequence(checks, WakePhrase.greeting(hour), onGreet = { g ->
                    // While a picture is drawn the greeting is only shown: the voice model would need memory too.
                    if (SleepPolicy.mayGreetAloud(controller.studio?.busy?.value == true)) {
                        if (graph.webReady()) controller.offerNews(g) else controller.speakTest(g)
                    }
                }) { waking = false }
            }
            UndoBar(controller.undos, Modifier.align(Alignment.BottomCenter))
            notice?.let { n ->
                Text(
                    if (n.startsWith("🧠") || n.startsWith("🧾")) n else "🏠 $n", color = JarvisColors.Amber, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, fontSize = 12.sp,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 56.dp)
                        .background(JarvisColors.Surface.copy(alpha = 0.92f), androidx.compose.foundation.shape.RoundedCornerShape(50))
                        .border(1.dp, JarvisColors.Amber.copy(alpha = 0.6f), androidx.compose.foundation.shape.RoundedCornerShape(50))
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
            spotlight?.let { place ->
                Spotlight(place, tabBounds[place.tab], onGo = { open(place) }, onClose = { spotlight = null })
            }
            approval?.let { req ->
                val authLabel = when (graph.bridge.platform) {
                    io.github.ahmetdurmus1218.jarvis.core.models.Platform.ANDROID -> "parmak izi / yüz ya da ekran kilidi PIN'i"
                    io.github.ahmetdurmus1218.jarvis.core.models.Platform.DESKTOP -> "ikinci bir onay"
                }
                ApprovalScreen(req, authLabel) { graph.installer.answerApproval(it) }
            }
        
            if (handNavOn && handCam != null) {
                io.github.ahmetdurmus1218.jarvis.ui.screens.HandNavOverlay(
                    handCam, controller, graph.bridge, handState, full = handFull,
                    onFull = { on -> graph.settings.update { it.copy(handNavFull = on) } },
                ) {
                    graph.settings.update { it.copy(handNav = false) }
                }
            }
        }
        }
    }
}

/**
 * The frame (D103): one chat screen with a menu, like ChatGPT or Claude. On a wide window (the PC) the menu
 * stays on the left and the Studio opens next to the chat when there is room; on a phone the menu slides in
 * from ☰ and the Studio and Ayarlar open over the chat with "‹ Sohbet" to come back.
 */
@Composable
private fun RickShell(
    tab: Tab,
    menuOpen: Boolean,
    onMenuClose: () -> Unit,
    onBack: () -> Unit,
    /** The menu; the flag says whether it sits in the sidebar (true) or the phone's drawer. */
    menu: @Composable (Modifier, Boolean) -> Unit,
    side: (@Composable () -> Unit)?,
    pages: @Composable (Tab) -> Unit,
) {
    // Text without its own colour takes the theme's text colour (the Scaffold this replaced did that;
    // without it such text is black on the dark page).
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides androidx.compose.material3.MaterialTheme.colorScheme.onBackground) {
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().background(JarvisUi.page)) {
        val wide = maxWidth >= 840.dp
        val roomForSide = maxWidth >= 1180.dp
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                menu(Modifier.width(264.dp), true)
                androidx.compose.runtime.CompositionLocalProvider(io.github.ahmetdurmus1218.jarvis.ui.components.LocalSidebar provides true) {
                    when {
                        tab == Tab.RICK -> {
                            Box(Modifier.weight(1f).fillMaxHeight()) { pages(Tab.RICK) }
                            if (side != null && roomForSide) Box(Modifier.width(300.dp).fillMaxHeight().background(JarvisColors.Surface)) { side() }
                        }
                        // The Studio beside the chat, like a canvas next to the conversation.
                        tab == Tab.STUDIO && roomForSide -> {
                            Box(Modifier.weight(1f).fillMaxHeight()) { pages(Tab.RICK) }
                            Box(Modifier.width(1.dp).fillMaxHeight().background(JarvisColors.GlassBorder))
                            PageFrame("Stüdyo", "✕ Kapat", "Stüdyoyu kapat", onBack, Modifier.weight(1.15f)) { pages(Tab.STUDIO) }
                        }
                        else -> PageFrame(tab.label, "‹ Sohbet", "Sohbete dön", onBack, Modifier.weight(1f)) { pages(tab) }
                    }
                }
            }
        } else {
            Box(Modifier.fillMaxSize()) {
                if (tab == Tab.RICK) pages(Tab.RICK)
                else PageFrame(tab.label, "‹ Sohbet", "Sohbete dön", onBack, Modifier.fillMaxSize()) { pages(tab) }
                if (menuOpen) io.github.ahmetdurmus1218.jarvis.ui.screens.ChatDrawer(onMenuClose) { m -> menu(m, false) }
            }
        }
    }
    }
}

/** The Studio or Ayarlar with the way back to the chat on top. */
@Composable
private fun PageFrame(title: String, back: String, backLabel: String, onBack: () -> Unit, modifier: Modifier, content: @Composable () -> Unit) {
    // On a phone the keyboard takes half the screen: the "‹ Sohbet" row steps aside while it is open, so the
    // page keeps its room instead of narrowing to a strip, and comes back with the keyboard down.
    val typing = keyboardOpen() && !io.github.ahmetdurmus1218.jarvis.ui.components.LocalSidebar.current
    Column(modifier.fillMaxHeight()) {
        if (!typing) Row(
            Modifier.fillMaxWidth().background(JarvisColors.Surface).padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.compose.material3.TextButton(onClick = onBack, modifier = Modifier.semantics { contentDescription = backLabel }) {
                Text(back, color = JarvisColors.Cyan, fontSize = 14.sp)
            }
            Text(title, color = JarvisColors.TextDim, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp))
        }
        Box(Modifier.weight(1f).fillMaxWidth()) { content() }
    }
}


/** "Yerini göster" (D62): everything dimmed but the tab to press, with the steps in words. */
@Composable
private fun Spotlight(place: Place, target: androidx.compose.ui.geometry.Rect?, onGo: () -> Unit, onClose: () -> Unit) {
    var origin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    Box(
        Modifier.fillMaxSize().onGloballyPositioned { origin = it.boundsInRoot().topLeft }
            .clickable(interactionSource = null, indication = null) { onClose() },
    ) {
        val hole = target?.translate(-origin)
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val dim = androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.62f)
            if (hole == null) { drawRect(dim); return@Canvas }
            val path = androidx.compose.ui.graphics.Path().apply {
                fillType = androidx.compose.ui.graphics.PathFillType.EvenOdd
                addRect(androidx.compose.ui.geometry.Rect(androidx.compose.ui.geometry.Offset.Zero, size))
                addRoundRect(androidx.compose.ui.geometry.RoundRect(hole.inflate(6f), androidx.compose.ui.geometry.CornerRadius(18f)))
            }
            drawPath(path, dim)
            drawRoundRect(JarvisColors.Amber, hole.inflate(6f).topLeft, hole.inflate(6f).size, androidx.compose.ui.geometry.CornerRadius(18f), style = androidx.compose.ui.graphics.drawscope.Stroke(4f))
        }
        // Pressing the lit tab goes there.
        if (hole != null) {
            val d = androidx.compose.ui.platform.LocalDensity.current
            Box(
                Modifier.offset { androidx.compose.ui.unit.IntOffset(hole.left.toInt(), hole.top.toInt()) }
                    .size(with(d) { hole.width.toDp() }, with(d) { hole.height.toDp() })
                    .clickable(onClick = onGo),
            )
        }
        Column(
            Modifier.align(if (hole != null && hole.center.y < 400f) Alignment.BottomCenter else Alignment.Center).padding(24.dp)
                .background(JarvisColors.Surface, androidx.compose.foundation.shape.RoundedCornerShape(18.dp))
                .border(1.dp, JarvisColors.Amber.copy(alpha = 0.7f), androidx.compose.foundation.shape.RoundedCornerShape(18.dp))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("🧭 ${place.path}", color = JarvisColors.Amber, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, fontSize = 16.sp)
            place.steps().forEachIndexed { i, step -> Text("${i + 1}. $step", color = JarvisColors.Text, fontSize = 14.sp) }
            Text(place.tip, color = JarvisColors.TextDim, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.Button(onClick = onGo) { Text("Oraya git") }
                androidx.compose.material3.OutlinedButton(onClick = onClose) { Text("Tamam") }
            }
        }
    }
}

/** The PC's side panel next to the chat: the latest drawing and what is still to do. */
@Composable
private fun SidePanel(graph: AppGraph, openStudio: () -> Unit) {
    val scene by graph.studio.scene.collectAsState()
    val turns = remember { mutableStateOf(graph.todos.open().take(6)) }
    LaunchedEffect(Unit) { while (true) { turns.value = graph.todos.open().take(6); kotlinx.coroutines.delay(3_000) } }
    Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("SON ÇİZİM", color = JarvisColors.TextDim, fontSize = 11.sp, letterSpacing = 2.sp)
        Box(
            Modifier.fillMaxWidth().height(190.dp).background(JarvisColors.Background, androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                .border(1.dp, JarvisColors.GlassBorder, androidx.compose.foundation.shape.RoundedCornerShape(14.dp)).clickable(onClick = openStudio),
        ) {
            if (scene == null) Text("Henüz çizim yok.\n\"Güneş sistemini çiz\" deyin.", color = JarvisColors.TextDim, fontSize = 12.sp, modifier = Modifier.align(Alignment.Center).padding(12.dp))
            else io.github.ahmetdurmus1218.jarvis.ui.studio.StudioSketch(scene, JarvisColors.Cyan, JarvisColors.Text, JarvisColors.TextDim, JarvisColors.Background, Modifier.fillMaxSize())
            scene?.title?.takeIf { it.isNotBlank() }?.let { Text(it, color = JarvisColors.Text, fontSize = 12.sp, modifier = Modifier.align(Alignment.TopStart).padding(8.dp)) }
        }
        Text("YAPILACAKLAR", color = JarvisColors.TextDim, fontSize = 11.sp, letterSpacing = 2.sp, modifier = Modifier.padding(top = 6.dp))
        if (turns.value.isEmpty()) Text("Liste boş.", color = JarvisColors.TextDim, fontSize = 12.sp)
        turns.value.forEach { Text("○ ${it.text}", color = JarvisColors.Text, fontSize = 13.sp) }
    }
}

/** The top of the Hafıza tab: Rick's level ring and what it knows. */
@Composable
private fun MemoryHeader(graph: AppGraph) {
    var info by remember { mutableStateOf(Triple(1, 0f, "")) }
    LaunchedEffect(Unit) {
        val l = graph.learning
        info = Triple(l.level(), l.levelProgress(), "${graph.memory.list().size} bilgi · ${l.lessons().size} ders · ${graph.documents.list().size} belge")
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        io.github.ahmetdurmus1218.jarvis.ui.components.LevelRing(info.first, info.second, size = 58.dp)
        androidx.compose.foundation.layout.Spacer(Modifier.width(14.dp))
        Column {
            Text("Seviye ${info.first}", color = JarvisColors.Text, fontSize = 18.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            Text(info.third, color = JarvisColors.TextDim, fontSize = 12.sp)
            Text("Hepsi bu cihazda, şifreli.", color = JarvisColors.Green, fontSize = 11.sp)
        }
    }
}

/** The inner council's setting, or the platform's default when the user never chose (D128): on on the PC, off on the phone. */
fun councilDefault(chosen: Boolean?, platform: io.github.ahmetdurmus1218.jarvis.core.models.Platform): Boolean =
    chosen ?: (platform != io.github.ahmetdurmus1218.jarvis.core.models.Platform.ANDROID)

/** "14:05", or "dün 14:05" and "3 gün önce 14:05", for the list of what Rick did in other programs. */
internal fun clockOf(at: Long, now: io.github.ahmetdurmus1218.jarvis.core.time.Now = NowProvider.System.now()): String {
    val minute = now.hour * 60L + now.minute - (now.epochMillis - at) / 60_000
    val ago = -minute.floorDiv(1440L)
    val m = minute.mod(1440L)
    val clock = "${(m / 60).toString().padStart(2, '0')}:${(m % 60).toString().padStart(2, '0')}"
    return when { ago <= 0 -> clock; ago == 1L -> "dün $clock"; else -> "$ago gün önce $clock" }
}
