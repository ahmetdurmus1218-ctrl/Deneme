package io.github.ahmetdurmus1218.jarvis.ui

import io.github.ahmetdurmus1218.jarvis.core.netlog.NetworkEvent
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class Settings(
    /**
     * The brain picked by name (under the message box or in Settings, D136); null = "Otomatik" (Rick chooses);
     * "pc" = "PC'nin beyni" (phone: the questions go to the PC while the hotspot link is up).
     */
    val llmId: String? = null,
    /** "Düşünme" under the message box (D136): LOW / MEDIUM / HIGH. */
    val thinkLevel: String = "MEDIUM",
    val autoExpert: Boolean = false,
    val dailyPair: Boolean = true,
    val adaptiveIdle: Boolean = true,
    val tuneOnCharge: Boolean = false,
    val testedIdleSeconds: Int = 180,
    /** PC: measure the expert brains' cache sizes and keep the fastest (D170); off: they run the usual way. */
    val pcTrials: Boolean = true,
    /** Phone, "Otomatik": at home, with the hotspot link up, the PC's brain answers (D136). */
    val usePcBrain: Boolean = true,
    /** Rick may speak at all. Typed questions still get written answers unless [speakTyped] is on. */
    val voiceEnabled: Boolean = true,
    /**
     * Typed questions are answered aloud too (off: a typed question gets a written answer only, and only a
     * question asked through the microphone is answered aloud, as in other chat apps; the user asked for this).
     */
    val speakTyped: Boolean = false,
    /** Hands-free: after answering a spoken question, Rick listens again by itself. */
    val conversationMode: Boolean = false,
    val speechRate: Float = 1.0f,
    /** The chosen voice (see SpeechOutput.voices); null = Rick's own voice. */
    val voiceId: String? = null,
    /** Old switch (before 1.1), no longer used; kept so saved settings still load. */
    val webSearch: Boolean = false,
    /**
     * When the offline library has no answer, offer to search the Turkish Wikipedia online. Rick only
     * asks; each search still needs the user's yes plus the platform approval (D38).
     */
    val webOffer: Boolean = true,
    /**
     * When the offline library has nothing, Rick answers from the model's own knowledge with a
     * "kaynaksız" badge instead of only saying it is not there (D56, the user turned this on).
     */
    val generalKnowledge: Boolean = true,
    /** Hard questions are first talked over by the inner council (D57). null: the platform's default (PC on, phone off). */
    val council: Boolean? = null,
    /** The phone–PC link says aloud what the two are telling each other, besides the tones (D58). */
    val linkVoice: Boolean = true,
    /** Phone ↔ PC over a hotspot or Wi-Fi (D135, through Kapı on the phone); beeps when off or not found. */
    val linkLan: Boolean = true,
    /**
     * A larger conversation window for long documents (PC: up to 128k tokens, ~64k Turkish words; phone:
     * 16k when the phone has the memory). Ordinary answers get somewhat slower. Longer texts are read in
     * windows by belge_oku either way.
     */
    val wideContext: Boolean = false,
    /** Blocks every network path (gate/kapi), including model downloads. */
    val fullOffline: Boolean = false,
    val memoryEnabled: Boolean = true,
    val wizardDone: Boolean = false,
    /** How Rick addresses the user and labels the face lock ("AHMET · TANINDI"); empty = "efendim". */
    val userName: String = "",
    val effects: io.github.ahmetdurmus1218.jarvis.core.vision.EffectSettings = io.github.ahmetdurmus1218.jarvis.core.vision.EffectSettings(),
    /** Minutes without use before sleep mode (0 = never). */
    val sleepAfterMin: Int = 5,
    /** "alkis+soz": two claps then "uyan Rick"; "alkis": claps alone. */
    val wakeMode: String = "alkis+soz",
    /** How far above the room's noise a clap must jump (calibrated in Settings). */
    val clapThreshold: Float = 6f,
    /** The user's secret clap rhythm (gaps in ms); null = a plain double clap. */
    val clapRhythm: List<Long>? = null,
    /** 1 = Mark 1 (the clean stage), 2 = Mark 2 (dense HUD). */
    val hudMark: Int = 1,
    /** City for the offline sunrise/sunset on Mark 2. */
    val city: String = "İstanbul",
    /** Theme id (see Themes). */
    val theme: String = "jarvis",
    /** Text size (0.85 … 1.4). */
    val fontScale: Float = 1f,
    /** Calmer animations. */
    val reduceMotion: Boolean = false,
    /** Simple view with big buttons: everything on screen a sixth larger, every button at least 56 dp. */
    val bigButtons: Boolean = false,
    /** Talking over Rick stops him and he listens (Android: with the phone's echo canceller). */
    val bargeIn: Boolean = true,
    /** Kinds of phone tasks (AskFirst.Kind names) Rick asks about before doing; the rest he does at once. */
    val askFirst: Set<String> = emptySet(),
    /** Rick shown as a living face (true) or as the HUD core. */
    val face: Boolean = true,
    /** Hand control of the whole app with the camera (☰ → El ile yönet): swipe pages, click in the air. */
    val handNav: Boolean = false,
    /** "El ile yönet" shows the camera over the whole screen behind Rick (false: a small corner window). */
    val handNavFull: Boolean = true,
    /** Apps the hands may drive while Rick is in the background (never banks, payment, messengers: see HandApps). */
    val handApps: Set<String> = io.github.ahmetdurmus1218.jarvis.core.device.HandApps.DEFAULT,
    /** Rick's look (Settings → Görünüm): core3d, eye, glass, hud, wave, robot, spark, eyes, orb, ring, particles. */
    val look: String = "particles",
    /** Which design generation these settings have seen; older ones are moved to the new default look once. */
    val design: Int = 0,
    /**
     * Whether these settings were already moved to the written-chat start once (1.26.11, the user asked for it):
     * older settings had continuous listening and listening on open switched on by default.
     */
    val textFirst: Int = 0,
    /** The floating Rick also watches the hands: swipe for the next song, ✋ to pause, 🤏 turn for volume. */
    val bubbleHands: Boolean = false,
    /** The floating Rick over other apps (Android), started from Settings. */
    val bubble: Boolean = false,
    /** While the floating Rick sleeps, two claps wake it (microphone stays on, on the device only). */
    val bubbleClapWake: Boolean = true,
    /**
     * The core stays big in the chat even while typing (D95): set by pulling the small core up, cleared by
     * pulling the big one down. Off, typing shrinks it to the bottom of the message list (D94).
     */
    val coreBig: Boolean = false,
    /**
     * Hands-free: while Rick is on screen (or floating) and idle, the microphone listens on the device
     * and Rick answers when its name is said ("Rick, saat kaç") or after two claps; after an answer it
     * listens once more by itself. Nothing is recorded or kept; talk without the name is dropped.
     * Off by default: Rick starts as a written chat and listens only when the microphone button is pressed.
     */
    val handsFree: Boolean = false,
    /**
     * Only my voice (D118): hands-free listening answers only the owner's voice (a TV or a guest saying
     * "Rick" is ignored). Learned from the owner's first requests through the microphone button.
     */
    val onlyMyVoice: Boolean = false,
    /** Rick starts listening by itself as soon as the app opens or the floating Rick appears (phone). Off by default. */
    val listenOnOpen: Boolean = false,
    /** Learning from corrections / likes and reading while idle (all on the device). */
    val selfLearning: Boolean = true,
    /** Night study (D112, PC): an exam on the user's corrections between 02:00 and 06:00; off until turned on. */
    val nightStudy: Boolean = false,
    /** When the last night study ran (epoch ms). */
    val lastNightStudy: Long = 0,
    /** PC (D150): Rick may press, type and scroll in other programs when told to. */
    val pcControl: Boolean = true,
    /** PC (D150): when a game is in front, the brain leaves the graphics card to it. */
    val gameMode: Boolean = true,
    /** Conversations are kept as a chat list (D103), encrypted on the device. Off: nothing is kept after closing. */
    val saveChats: Boolean = true,
)

private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

class SettingsStore(private val files: AppFiles) {
    private val _state = MutableStateFlow(load())
    val state: StateFlow<Settings> = _state.asStateFlow()

    private fun load(): Settings {
        val read = files.read(FILE)?.let { runCatching { json.decodeFromString(Settings.serializer(), it) }.getOrNull() }
        var saved = read ?: Settings()
        // 1.16: the particle core that shows feelings is the new look (the user asked for it). Everybody starts
        // on it once; the other looks stay selectable.
        if (saved.design < DESIGN) saved = saved.copy(look = "particles", design = DESIGN)
        // 1.26.11: Rick starts as a written chat (the user asked for it, like other chat apps). Settings saved
        // before had continuous listening, listening on open and the big core on by default: switched off once,
        // and the change is written at once so a later choice of the user's is never undone. Each stays a switch.
        if (saved.textFirst < TEXT_FIRST) {
            saved = saved.copy(handsFree = false, listenOnOpen = false, coreBig = false, textFirst = TEXT_FIRST)
            if (read != null) files.write(FILE, json.encodeToString(Settings.serializer(), saved))
        }
        return saved
    }

    fun update(transform: (Settings) -> Settings) {
        val next = transform(_state.value)
        _state.value = next
        files.write(FILE, json.encodeToString(Settings.serializer(), next))
    }

    private companion object {
        const val FILE = "settings.json"
        const val DESIGN = 5
        const val TEXT_FIRST = 1
    }
}

/**
 * The saved chats (D103): one encrypted file per chat and a list of them. Only this device; nothing is sent
 * anywhere. Written after every finished exchange.
 */
class ChatStore(private val files: AppFiles, private val clock: () -> Long = { io.github.ahmetdurmus1218.jarvis.core.time.NowProvider.System.now().epochMillis }) {
    private val _entries = MutableStateFlow(loadIndex())
    /** The chat list, newest first. */
    val entries: StateFlow<List<io.github.ahmetdurmus1218.jarvis.core.chat.ChatEntry>> = _entries.asStateFlow()

    private fun loadIndex(): List<io.github.ahmetdurmus1218.jarvis.core.chat.ChatEntry> =
        files.read(INDEX)?.let { runCatching { json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(io.github.ahmetdurmus1218.jarvis.core.chat.ChatEntry.serializer()), it) }.getOrNull() }
            .orEmpty().sortedByDescending { it.updated }

    fun now(): Long = clock()

    fun load(id: String): io.github.ahmetdurmus1218.jarvis.core.chat.SavedChat? =
        files.read(file(id))?.takeIf { it.isNotBlank() }?.let { runCatching { json.decodeFromString(io.github.ahmetdurmus1218.jarvis.core.chat.SavedChat.serializer(), it) }.getOrNull() }

    fun save(chat: io.github.ahmetdurmus1218.jarvis.core.chat.SavedChat) {
        files.write(file(chat.id), json.encodeToString(io.github.ahmetdurmus1218.jarvis.core.chat.SavedChat.serializer(), chat))
        val entry = io.github.ahmetdurmus1218.jarvis.core.chat.ChatEntry(chat.id, chat.title, chat.updated, chat.turns.size)
        var list = (listOf(entry) + _entries.value.filter { it.id != chat.id }).sortedByDescending { it.updated }
        // The oldest go once there are too many.
        val gone = list.drop(io.github.ahmetdurmus1218.jarvis.core.chat.Chats.MAX_CHATS)
        gone.forEach { files.write(file(it.id), "") }
        list = list.take(io.github.ahmetdurmus1218.jarvis.core.chat.Chats.MAX_CHATS)
        writeIndex(list)
        updateMemos { m -> (m - gone.map { it.id }.toSet()) + (chat.id to io.github.ahmetdurmus1218.jarvis.core.chat.PastChats.memo(chat)) }
    }

    // ---- Notes of each chat, for remembering it from another one (D116) ----

    /**
     * Changed only with compare-and-set ([MutableStateFlow.update]): a chat saved in the background and a chat
     * deleted at the same moment must not undo each other (a deleted chat came back in a release build's test).
     */
    private val memoState = MutableStateFlow<Map<String, io.github.ahmetdurmus1218.jarvis.core.chat.ChatMemo>?>(null)
    private val memoCache get() = memoState.value

    /**
     * The notes of every saved chat. Built once from the chats when the notes file is missing (the first run
     * after an update reads each chat once); kept up to date as chats are saved, renamed and deleted.
     */
    fun memos(): List<io.github.ahmetdurmus1218.jarvis.core.chat.ChatMemo> = memoMap().values.toList()

    /** The notes if they are already loaded, without reading any file (for the moment a question is sent). */
    fun memosIfReady(): List<io.github.ahmetdurmus1218.jarvis.core.chat.ChatMemo>? = memoCache?.values?.toList()

    private fun memoMap(): Map<String, io.github.ahmetdurmus1218.jarvis.core.chat.ChatMemo> {
        memoCache?.let { return it }
        val read = files.read(MEMOS)?.takeIf { it.isNotBlank() }?.let {
            runCatching { json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(io.github.ahmetdurmus1218.jarvis.core.chat.ChatMemo.serializer()), it) }.getOrNull()
        }
        val ids = _entries.value.map { it.id }.toSet()
        val map = if (read != null) {
            read.filter { it.id in ids }.associateBy { it.id }
        } else {
            _entries.value.mapNotNull { e -> load(e.id)?.let(io.github.ahmetdurmus1218.jarvis.core.chat.PastChats::memo) }.associateBy { it.id }
                .also(::writeMemos)
        }
        return if (memoState.compareAndSet(null, map)) map else memoState.value ?: map
    }

    private fun updateMemos(f: (Map<String, io.github.ahmetdurmus1218.jarvis.core.chat.ChatMemo>) -> Map<String, io.github.ahmetdurmus1218.jarvis.core.chat.ChatMemo>) {
        memoMap()
        memoState.update { current -> f(current ?: emptyMap()) }
        // The newest notes, whichever change finished last.
        memoState.value?.let(::writeMemos)
    }

    private fun writeMemos(map: Map<String, io.github.ahmetdurmus1218.jarvis.core.chat.ChatMemo>) {
        files.write(MEMOS, json.encodeToString(kotlinx.serialization.builtins.ListSerializer(io.github.ahmetdurmus1218.jarvis.core.chat.ChatMemo.serializer()), map.values.toList()))
    }

    fun rename(id: String, title: String) {
        val chat = load(id) ?: return
        val clean = title.trim().take(io.github.ahmetdurmus1218.jarvis.core.chat.Chats.TITLE_CHARS * 2).ifEmpty { return }
        save(chat.copy(title = clean))
    }

    fun delete(id: String) {
        files.write(file(id), "")
        writeIndex(_entries.value.filter { it.id != id })
        updateMemos { it - id }
    }

    /** A chat just deleted, back in its old place ("Geri al"): its date does not change. */
    fun restore(chat: io.github.ahmetdurmus1218.jarvis.core.chat.SavedChat) = save(chat)

    fun deleteAll() {
        _entries.value.forEach { files.write(file(it.id), "") }
        writeIndex(emptyList())
        memoState.value = emptyMap()
        writeMemos(emptyMap())
    }

    // Only normalized text stays in RAM. Never retain decoded images or write a plaintext index.
    private class SearchCache(val texts: Map<String, String> = emptyMap())
    private val searchCache = MutableStateFlow(SearchCache())

    /** Chats whose title or words match [query], newest first. */
    fun search(query: String, checkActive: () -> Unit = {}): List<io.github.ahmetdurmus1218.jarvis.core.chat.ChatEntry> {
        val q = Turkish.normalize(query)
        if (q.isBlank()) return _entries.value
        val cache = searchCache.value
        val next = mutableMapOf<String, String>()
        var room = 4_000_000
        val matches = _entries.value.filter { e ->
            checkActive()
            val titleMatch = Turkish.normalize(e.title).contains(q)
            val text = cache.texts[e.id] ?: if (titleMatch) null else load(e.id)?.turns?.joinToString("\n") {
                Turkish.normalize(it.user) + "\n" + Turkish.normalize(it.said)
            }
            if (text != null && text.length <= room) {
                next[e.id] = text
                room -= text.length
            }
            titleMatch || text?.contains(q) == true
        }
        // A save or deletion during the search invalidates the entire snapshot.
        searchCache.compareAndSet(cache, SearchCache(next))
        return matches
    }

    private fun writeIndex(list: List<io.github.ahmetdurmus1218.jarvis.core.chat.ChatEntry>) {
        searchCache.value = SearchCache()
        _entries.value = list
        files.write(INDEX, json.encodeToString(kotlinx.serialization.builtins.ListSerializer(io.github.ahmetdurmus1218.jarvis.core.chat.ChatEntry.serializer()), list))
    }

    private fun file(id: String) = "chat-$id.json"

    private companion object {
        const val INDEX = "chats.json"
        const val MEMOS = "chat-memos.json"
    }
}

/** Append-only network log (JSON lines). Every network event is written here (section 3.3). */
class NetworkLogStore(private val files: AppFiles) {
    private val _events = MutableStateFlow(load())
    val events: StateFlow<List<NetworkEvent>> = _events.asStateFlow()

    private fun load(): List<NetworkEvent> = files.read(FILE).orEmpty().lineSequence()
        .filter { it.isNotBlank() }
        .mapNotNull { runCatching { json.decodeFromString(NetworkEvent.serializer(), it) }.getOrNull() }
        .toList()

    fun record(event: NetworkEvent) {
        files.append(FILE, json.encodeToString(NetworkEvent.serializer(), event))
        _events.value = _events.value + event
    }

    private companion object { const val FILE = "network-log.jsonl" }
}

/** The owner's learned voice print (D118), in the encrypted app files; shared by the controller and Ayarlar. */
class OwnerVoiceStore(private val files: AppFiles) {
    private val _state = MutableStateFlow(load())
    val state: StateFlow<io.github.ahmetdurmus1218.jarvis.core.stt.OwnerVoice?> = _state.asStateFlow()

    private fun load(): io.github.ahmetdurmus1218.jarvis.core.stt.OwnerVoice? = runCatching {
        files.read(FILE)?.takeIf { it.isNotBlank() }?.let { json.decodeFromString(io.github.ahmetdurmus1218.jarvis.core.stt.OwnerVoice.serializer(), it) }
    }.getOrNull()

    fun save(voice: io.github.ahmetdurmus1218.jarvis.core.stt.OwnerVoice) {
        _state.value = voice
        files.write(FILE, json.encodeToString(io.github.ahmetdurmus1218.jarvis.core.stt.OwnerVoice.serializer(), voice))
    }

    /** Forgets the print; it is learned again from the next requests. */
    fun forget() {
        _state.value = null
        files.write(FILE, "")
    }

    companion object {
        const val FILE = "owner-voice.json"
    }
}
