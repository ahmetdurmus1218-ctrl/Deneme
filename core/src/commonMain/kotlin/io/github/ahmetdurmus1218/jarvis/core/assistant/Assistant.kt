package io.github.ahmetdurmus1218.jarvis.core.assistant

import io.github.ahmetdurmus1218.jarvis.core.todo.TodoAction

import io.github.ahmetdurmus1218.jarvis.core.router.ComplexityScorer

import io.github.ahmetdurmus1218.jarvis.core.llm.AnswerClock
import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.GenerationConfig
import io.github.ahmetdurmus1218.jarvis.core.llm.LlmEngine
import io.github.ahmetdurmus1218.jarvis.core.llm.LongPaste
import io.github.ahmetdurmus1218.jarvis.core.llm.Role
import io.github.ahmetdurmus1218.jarvis.core.llm.ThinkStripper
import io.github.ahmetdurmus1218.jarvis.core.memory.MemoryStore
import io.github.ahmetdurmus1218.jarvis.core.prompt.SourcelessMode
import io.github.ahmetdurmus1218.jarvis.core.prompt.SystemPrompt
import io.github.ahmetdurmus1218.jarvis.core.router.Budget
import io.github.ahmetdurmus1218.jarvis.core.router.QuickCommand
import io.github.ahmetdurmus1218.jarvis.core.router.Route
import io.github.ahmetdurmus1218.jarvis.core.router.Router
import io.github.ahmetdurmus1218.jarvis.core.router.Questions
import io.github.ahmetdurmus1218.jarvis.core.router.SmallTalk
import io.github.ahmetdurmus1218.jarvis.core.router.WorldQuestion
import io.github.ahmetdurmus1218.jarvis.core.safety.InjectionScanner
import io.github.ahmetdurmus1218.jarvis.core.scene.Gorsel
import io.github.ahmetdurmus1218.jarvis.core.scene.GorselTip
import io.github.ahmetdurmus1218.jarvis.core.scene.Kaynak
import io.github.ahmetdurmus1218.jarvis.core.scene.Reply
import io.github.ahmetdurmus1218.jarvis.core.scene.Sahne
import io.github.ahmetdurmus1218.jarvis.core.scene.SceneJson
import io.github.ahmetdurmus1218.jarvis.core.scene.SceneStreamParser
import io.github.ahmetdurmus1218.jarvis.core.scene.VerifiedReply
import io.github.ahmetdurmus1218.jarvis.core.scene.VerifiedScene
import io.github.ahmetdurmus1218.jarvis.core.time.NowProvider
import io.github.ahmetdurmus1218.jarvis.core.tools.ToolOutput
import io.github.ahmetdurmus1218.jarvis.core.tools.ToolRegistry
import io.github.ahmetdurmus1218.jarvis.core.tools.Trust
import io.github.ahmetdurmus1218.jarvis.core.verify.Verifier
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.takeWhile
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

sealed interface AssistantEvent {
    /** A ready-made command. The platform executes it (alarm, timer, app...) and shows [scene]. */
    data class Quick(val command: QuickCommand, val scene: VerifiedScene) : AssistantEvent
    data class ToolCall(val name: String, val input: String, val output: String, val ok: Boolean) : AssistantEvent
    /** A scene is complete: show it and start speaking it right away. */
    data class SceneReady(val index: Int, val scene: VerifiedScene) : AssistantEvent
    /**
     * The first sentence of the first scene, before that scene is complete: only to be spoken. The [SceneReady] that
     * follows holds it again.
     */
    data class Opening(val sentence: String) : AssistantEvent
    data class Completed(val reply: VerifiedReply, val assistantText: String) : AssistantEvent
    data class Failed(val message: String) : AssistantEvent
    /** Rick proposes something ([scene] asks); it is done only if the user says yes. */
    data class Offered(val offer: Offer, val scene: VerifiedScene) : AssistantEvent
    /** "Günün haberleri": the headlines feed is read after the approval (gate + fingerprint / PIN). */
    data class NewsRequested(val scene: VerifiedScene) : AssistantEvent
    /** The user asked for an online lookup in so many words: go straight to the approval. */
    data class WebRequested(val lookup: Offer.WebLookup, val scene: VerifiedScene) : AssistantEvent
    /** A hard question is talked over first (the inner council, D57): [step] is shown while it runs. */
    data class Deliberating(val step: String) : AssistantEvent
    /** What Rick is doing right now (D155), for the lines under the question. */
    data class Working(val steps: List<WorkStep>) : AssistantEvent
}

/**
 * The assistant brain shared by Android and desktop:
 * router → (knowledge tools) → LLM with function calling (max 5 rounds, parallel tools) →
 * streaming scene parser → verification (section 5.4).
 */
class Assistant(
    private val engine: LlmEngine,
    private val tools: ToolRegistry,
    private val memory: MemoryStore,
    private val now: NowProvider = NowProvider.System,
    /** The simulated home answered by home quick commands (null: not available). */
    private val home: io.github.ahmetdurmus1218.jarvis.core.home.SmartHome? = null,
    /** The user's books, for the library commands (null: not available). */
    private val library: io.github.ahmetdurmus1218.jarvis.core.library.Library? = null,
    private val todos: io.github.ahmetdurmus1218.jarvis.core.todo.TodoList? = null,
    /** The user's bills (D165; null: not available). */
    val bills: io.github.ahmetdurmus1218.jarvis.core.bills.BillBook? = null,
    /** The offline daily briefing's facts (null: no briefing). */
    private val briefing: (suspend () -> io.github.ahmetdurmus1218.jarvis.core.briefing.Briefing.Input)? = null,
    /** Lessons from the user's corrections / likes and the idle research notebook (null: off). */
    private val learning: (() -> io.github.ahmetdurmus1218.jarvis.core.learning.Learning?)? = null,
    /** True when a Wikipedia web search may be offered (a gate exists and full offline mode is off). */
    private val webOffer: () -> Boolean = { false },
    /** Device actions this platform can really do (the PC has no torch and cannot call). */
    private val canOffer: (QuickCommand) -> Boolean = { true },
    /** True when Rick may offer to open a search in the browser (not in full offline mode). */
    private val browserOffer: () -> Boolean = { false },
    /**
     * True when a knowledge question with nothing in the offline library may be answered from the
     * model's own knowledge, labelled "kaynaksız" (the user's choice, D56). False: say it is not there.
     */
    private val generalKnowledge: () -> Boolean = { false },
    /** Kompi inside Rick: instant memory answers, people facts without the model, mood, chat without a model (D57). */
    private val kompi: io.github.ahmetdurmus1218.jarvis.core.kompi.RickKompi? = null,
    /** True when hard questions are first talked over by the inner council (proposer, sceptic) (D57). */
    private val council: () -> Boolean = { false },
    /** "Düşünme" under the message box (D136): how much the brain thinks; the brain itself is chosen elsewhere. */
    private val thinkLevel: () -> io.github.ahmetdurmus1218.jarvis.core.llm.ThinkLevel = { io.github.ahmetdurmus1218.jarvis.core.llm.ThinkLevel.MEDIUM },
) {
    companion object {
        const val MAX_TOOL_ROUNDS = 5
        /** Of each earlier answer's written part, this much goes back to the brain. */
        private const val DETAIL_IN_HISTORY = 600

        const val BRAIN_STOPPED = "Beynim cevabın ortasında kapandı ve yeniden başlıyor. Kalanı için soruyu bir kez daha sor."

        private val LOOK_UP = listOf("wiki_ara", "belge_ara")
        private const val TOOLS_SPENT = "Araç sınırına ulaştım, bu soruyu şimdilik cevaplayamıyorum."
        const val NO_SOURCE_TEXT = "Bu bilgi kütüphanemde yok."
        fun webOfferText(query: String) =
            "Bunu kütüphanemde bulamadım. İsterseniz internette, Wikipedia'da bakayım; yalnızca \"$query\" araması gider."
        fun browserOfferText(query: String) =
            "Bunu kütüphanemde bulamadım. İsterseniz tarayıcıda Google'da \"$query\" aramasını açayım."
        const val ASK_WHAT_TEXT = "Tabii. Hangisini açayım? Şarkının ya da sanatçının adını söyleyin."

        /** The user's last real question in [history] (not a yes / no or a "go online"). */
        fun lastQuestion(history: List<ChatMessage>): String? = history.lastOrNull {
            it.role == Role.USER && WebCommand.parse(it.content) == null && OfferReply.parse(it.content) == null && it.content.isNotBlank()
        }?.content
        const val COUNCIL_PROPOSE =
            "(İÇ MECLİS — Öneren: Bu soruya en iyi çözümü ya da cevabı 3-5 kısa cümleyle, düz metin olarak öner. JSON yazma, araç çağırma.)"
        const val COUNCIL_DOUBT =
            "(İÇ MECLİS — Şüpheci: Yukarıdaki öneride hata, eksik ya da risk var mı? En çok 3 kısa maddeyle yaz. Sorun yoksa yalnızca \"Sorun yok\" yaz. JSON yazma, araç çağırma.)"
        const val COUNCIL_MAX_TOKENS = 220
        const val RELAY_SYSTEM = "Sen Rick'sin. Kullanıcının sorusuna verilecek Türkçe cevabın yalnızca İLK cümlesini yaz: kısa, " +
            "doğru, genel bir giriş cümlesi. Sayı, tarih, isim ya da emin olmadığın bir bilgi yazma. Başka hiçbir şey yazma."
        const val RELAY_TOKENS = 48
        private val RELAY_END = Regex("[.!?…](\\s|$)")

        /** The relay's opening as said, or null when it is unusable (empty, too long, a number, JSON). */
        fun relayOpening(raw: String): String? {
            val m = RELAY_END.find(raw) ?: return null
            val s = raw.substring(0, m.range.first + 1).trim().trim('"', '\'', '*')
            if (s.length < 8 || s.length > 160 || s.any { it.isDigit() } || '{' in s || '[' in s) return null
            return s
        }
        const val NO_VISION_TEXT = "Görmek için gerçek bir model gerekiyor. Telefonda Gemma 4'ü, bilgisayarda modelin görme eklentisini Modeller ekranından indirin."
        private const val REPAIR_PROMPT =
            "Önceki cevabın geçerli JSON değildi. Aynı cevabı yalnızca belirtilen JSON biçiminde, başka hiçbir metin olmadan yeniden yaz. Özür dileme, hatadan ya da biçimden söz etme."
    }

    /** Timings of the last answers (Settings → "Rick ne kadar hızlı?"). */
    val speed = SpeedLog()

    fun isLibraryCommand(text: String) = library?.let {
        io.github.ahmetdurmus1218.jarvis.core.library.LibraryCommands.parse(text, it)
    } != null

    /**
     * [ask] would answer this itself, or it is said to Rick (a greeting, a question): news, "internette ara", the
     * morning briefing, the to-do list, the library, lab values, live information. Changes nothing (the Studio asks
     * it to tell a request from something to draw).
     */
    fun isForChat(text: String): Boolean =
        OnlineNews.matches(text) || WebCommand.parse(text) != null ||
            io.github.ahmetdurmus1218.jarvis.core.briefing.Briefing.matches(text) || noteCommand(text) != null || isLibraryCommand(text) ||
            io.github.ahmetdurmus1218.jarvis.core.health.Health.spokenResults(text) != null || LiveInfo.matches(text) ||
            io.github.ahmetdurmus1218.jarvis.core.router.SmallTalk.matches(text) || io.github.ahmetdurmus1218.jarvis.core.router.Questions.asks(text)

    fun noteCommand(text: String) = todos?.let { io.github.ahmetdurmus1218.jarvis.core.todo.TodoCommands.parse(text, it) }

    fun applyNote(action: TodoAction) = todos?.let { io.github.ahmetdurmus1218.jarvis.core.todo.TodoCommands.apply(it, action) }
        ?: "Yapılacaklar listesine erişemedim."


    /**
     * [recall]: notes from earlier chats this question points back to (D116). It goes into the changing part
     * of the prompt, after the conversation, so the phone's kept conversation stays valid (D128).
     */
    /**
     * Gets the model ready for the next question of a chat with [history] (D129): loaded, and Rick's fixed
     * instructions plus [history] already read, exactly as [ask] will send them, so "merhaba" is answered at once.
     */
    fun prime(history: List<ChatMessage> = emptyList()) {
        val fixed = io.github.ahmetdurmus1218.jarvis.core.llm.PromptLayout.split(
            listOf(ChatMessage(Role.SYSTEM, SystemPrompt.build(tools, now.now(), emptyList(), io.github.ahmetdurmus1218.jarvis.core.router.ComplexityScorer.budget(""))))
        ).system ?: return
        engine.prime(fixed, history.filter { it.role != Role.SYSTEM }, GenerationConfig())
    }

    /** [text] of an earlier turn as the brain reads it again: a long paste only by its start. */
    fun inHistory(text: String): String = LongPaste.inHistory(text, engine.contextTokens())

    /**
     * The earlier [turns] as the brain reads them with the next question: what was asked, what was said and the start of the
     * written part. Without that part "birincisini biraz aç" had nothing to open (D143: the plan stood in "detay").
     */
    fun historyOf(turns: List<PastTurn>): List<ChatMessage> {
        val read = turns.map { t -> t.copy(asked = inHistory(t.asked), detail = t.detail?.let { if (it.length <= DETAIL_IN_HISTORY) it else it.take(DETAIL_IN_HISTORY) + " […]" }) }
        val from = io.github.ahmetdurmus1218.jarvis.core.chat.ChatCompactor.windowStart(read.map { t -> t.asked.length + t.said.sumOf { it.length } + (t.detail?.length ?: 0) })
        return read.drop(from).flatMap { t ->
            listOf(
                ChatMessage(Role.USER, t.asked),
                ChatMessage(Role.ASSISTANT, SceneJson.encodeToString(Reply.serializer(), Reply(t.said.map { Sahne(it) }, t.detail))),
            )
        }
    }

    /** One finished exchange: the question, the spoken sentences and the written part. */
    data class PastTurn(val asked: String, val said: List<String>, val detail: String?)

    /** What the model does before it can answer ("Beyin belleğe yükleniyor…"); null when it is ready. */
    fun preparing(): String? = engine.preparing()

    /** [boost]: "kendini zorla" (D136): the question again, thinking as on "Yüksek" and with the inner council. */
    fun ask(
        userText: String, history: List<ChatMessage> = emptyList(), recall: String? = null, boost: Boolean = false,
        /** The asking device's level (the phone's, for a question the PC answers, D136); null: this device's own. */
        level: io.github.ahmetdurmus1218.jarvis.core.llm.ThinkLevel? = null,
        timing: RequestTiming = RequestTiming(),
    ): Flow<AssistantEvent> = flow {
        // A whole book pasted into the chat (D143): what fits is read, and the answer says what was not.
        val fitted = LongPaste.fit(userText, engine.contextTokens())
        if (fitted.cut) {
            ask(fitted.text, history, recall, boost, level, timing).collect { e ->
                emit(if (e is AssistantEvent.Completed) e.copy(reply = e.reply.copy(detay = listOfNotNull(e.reply.detay, fitted.note).joinToString("\n\n"))) else e)
            }
            return@flow
        }
        // "Günün haberleri", "gündemde ne var": the headlines, after the approval.
        if (OnlineNews.matches(userText)) {
            emit(AssistantEvent.NewsRequested(VerifiedScene(Sahne("Günün haberlerine bakıyorum."))))
            return@flow
        }
        // "internette … ara", "online ol, bak": the user asked to go online; only the approval is left.
        WebCommand.parse(userText)?.let { said ->
            val question = said.ifEmpty { lastQuestion(history).orEmpty() }
            if (question.isEmpty()) {
                val scene = VerifiedScene(Sahne("Neye bakayım? Örneğin: internette Çanakkale Savaşı ara."))
                emit(AssistantEvent.SceneReady(0, scene))
                emit(AssistantEvent.Completed(VerifiedReply(listOf(scene), null, emptyList()), ""))
                return@flow
            }
            // Today's weather or rates are not in an encyclopedia: the browser's search is the way.
            if (LiveInfo.matches(question) && canOffer(googleSearch(question))) {
                val cmd = googleSearch(question.trim().trimEnd('?', '.', '!').take(OnlineWikipedia.MAX_QUERY))
                emit(AssistantEvent.Quick(cmd, VerifiedScene(QuickResponder.respond(cmd, now.now()))))
                return@flow
            }
            val query = io.github.ahmetdurmus1218.jarvis.core.knowledge.WikiQuery.clean(question).take(OnlineWikipedia.MAX_QUERY)
            emit(AssistantEvent.WebRequested(Offer.WebLookup(query, question), VerifiedScene(Sahne("Tamam, internette \"$query\" için bakıyorum."))))
            return@flow
        }
        briefing?.let { input ->
            if (io.github.ahmetdurmus1218.jarvis.core.briefing.Briefing.matches(userText)) {
                val scenes = io.github.ahmetdurmus1218.jarvis.core.briefing.Briefing.scenes(input()).map { VerifiedScene(it) }
                scenes.forEachIndexed { i, s -> emit(AssistantEvent.SceneReady(i, s)) }
                val text = SceneJson.encodeToString(Reply.serializer(), Reply(scenes.map { it.sahne }))
                emit(AssistantEvent.Completed(VerifiedReply(scenes, null, emptyList()), text))
                return@flow
            }
        }
        todos?.let { list ->
            io.github.ahmetdurmus1218.jarvis.core.todo.TodoCommands.parse(userText, list)?.let { action ->
                val said = io.github.ahmetdurmus1218.jarvis.core.todo.TodoCommands.apply(list, action)
                emit(AssistantEvent.Quick(QuickCommand.Todo(action), VerifiedScene(Sahne(said))))
                return@flow
            }
        }
        bills?.let { book ->
            val at = now.now()
            io.github.ahmetdurmus1218.jarvis.core.bills.BillCommands.parse(userText, book, at)?.let { action ->
                val said = io.github.ahmetdurmus1218.jarvis.core.bills.BillCommands.say(action, book, io.github.ahmetdurmus1218.jarvis.core.bills.Days.of(at))
                if (action is io.github.ahmetdurmus1218.jarvis.core.bills.BillAction.Add) {
                    // Written down only after "Kaydet": a misheard amount must not end up in the list.
                    emit(AssistantEvent.Offered(Offer.KeepBill(action.draft), VerifiedScene(Sahne(said))))
                } else {
                    val paid = (action as? io.github.ahmetdurmus1218.jarvis.core.bills.BillAction.Paid)?.bill
                    paid?.let { book.setPaid(it.id, true) }
                    val after = if (paid == null) said else io.github.ahmetdurmus1218.jarvis.core.bills.BillCommands.say(action, book, io.github.ahmetdurmus1218.jarvis.core.bills.Days.of(at))
                    emit(AssistantEvent.Quick(QuickCommand.Bills(action), VerifiedScene(Sahne(after))))
                }
                return@flow
            }
        }
        library?.let { lib ->
            io.github.ahmetdurmus1218.jarvis.core.library.LibraryCommands.parse(userText, lib)?.let { action ->
                val said = io.github.ahmetdurmus1218.jarvis.core.library.LibraryCommands.apply(lib, action)
                emit(AssistantEvent.Quick(QuickCommand.Library(action), VerifiedScene(Sahne(said))))
                return@flow
            }
        }
        // Test results typed in ("hemoglobinim 11,2, ferritin 8"): read and explained without the model (D101).
        io.github.ahmetdurmus1218.jarvis.core.health.Health.spokenResults(userText)?.let { values ->
            emitAll(labReply(values, "Yazdığınız değerler", userText))
            return@flow
        }
        val route = Router.route(userText)
        if (route is Route.Quick) {
            val cmd = route.command
            // "YouTube'dan bir şarkı aç": which one? The next sentence answers.
            val openIn = (cmd as? QuickCommand.Device)?.action as? io.github.ahmetdurmus1218.jarvis.core.device.DeviceAction.OpenIn
            if (openIn != null && openIn.query.isEmpty()) {
                emit(AssistantEvent.Offered(Offer.AskWhat(openIn.app), VerifiedScene(Sahne(ASK_WHAT_TEXT))))
                return@flow
            }
            val scene = if (cmd is QuickCommand.Home) {
                Sahne(home?.apply(cmd.action, now.now().epochMillis) ?: "Ev cihazları bu cihazda yok.")
            } else {
                QuickResponder.respond(cmd, now.now())
            }
            emit(AssistantEvent.Quick(cmd, VerifiedScene(scene)))
            return@flow
        }
        // A need said in passing ("yarın 7'de kalkmam lazım"): offer to help, at once, without the model.
        NeedDetector.detect(userText, brain = engine.id != "mock")?.takeIf { canOffer(it.offer.command) }?.let { need ->
            emit(AssistantEvent.Offered(need.offer, VerifiedScene(Sahne(need.say))))
            return@flow
        }
        // Weather, rates, news, scores: no offline source knows them; offer the browser instead of guessing.
        if (LiveInfo.matches(userText)) {
            val q = userText.trim().trimEnd('?', '.', '!').take(OnlineWikipedia.MAX_QUERY)
            val google = googleSearch(q)
            if (browserOffer() && canOffer(google)) {
                emit(AssistantEvent.Offered(Offer.Action(google), VerifiedScene(Sahne(LiveInfo.say(q), Gorsel(GorselTip.BASLIK, baslik = "Anlık bilgi")))))
                return@flow
            }
        }
        // Kompi hears every message first (well under a millisecond): it learns people facts, keeps the
        // mood and may already know the answer.
        val memoryOn = memory.enabled()
        val heard = kompi?.let { k ->
            if (memoryOn && memory.list().isEmpty()) k.forgetAll()
            k.hear(userText, now.now().epochMillis, learn = memoryOn)
        }
        if (heard != null && memoryOn) {
            heard.learned?.takeIf { !it.aboutUser }?.let { f ->
                f.replaced?.let { memory.removeMatching(it) }
                memory.add(f.text)
            }
            io.github.ahmetdurmus1218.jarvis.core.kompi.RickKompi.instantAnswer(heard, memory.list())?.let { said ->
                val scene = VerifiedScene(Sahne(said, Gorsel(GorselTip.BASLIK, baslik = "Hafızamdan")))
                emit(AssistantEvent.SceneReady(0, scene))
                val kaynak = listOf(Kaynak("Hafızam", "arac", "hafıza"))
                emit(AssistantEvent.Completed(VerifiedReply(listOf(scene), null, kaynak), SceneJson.encodeToString(Reply.serializer(), Reply(listOf(scene.sahne)))))
                return@flow
            }
        }
        // No language model: Kompi chats (its own memory, mood and improvisation) instead of canned lines.
        // The demo engine's own answers (calculation, memory tools, Wikipedia) are kept.
        if (heard != null && engine.id == "mock" && route is Route.Chat && heard.text.isNotBlank() &&
            io.github.ahmetdurmus1218.jarvis.core.llm.MockLlmEngine.hasNothingFor(userText)
        ) {
            val scene = VerifiedScene(Sahne(heard.text))
            val note = io.github.ahmetdurmus1218.jarvis.core.llm.MockLlmEngine.NO_MODEL_NOTE
            emit(AssistantEvent.SceneReady(0, scene))
            emit(AssistantEvent.Completed(VerifiedReply(listOf(scene), note, emptyList()), SceneJson.encodeToString(Reply.serializer(), Reply(listOf(scene.sahne), note))))
            return@flow
        }
        val moodLine = heard?.let { io.github.ahmetdurmus1218.jarvis.core.kompi.RickKompi.moodLine(it.mood) }
        val hint = io.github.ahmetdurmus1218.jarvis.core.prompt.TalkHints.of(userText, history.lastOrNull { it.role == Role.USER }?.content)
        val manner = listOfNotNull(moodLine, hint).joinToString("\n").ifEmpty { null }
        val routed: Budget
        val knowledge: Boolean
        // The user's own documents answer it: they are read at once, instead of waiting for the brain to think of it (D143).
        val inDocuments = !SmallTalk.matches(userText) && Questions.asks(userText) &&
            (tools["belge_ara"] as? io.github.ahmetdurmus1218.jarvis.core.knowledge.BelgeAraTool)?.isAbout(userText) == true
        when (route) {
            is Route.Knowledge -> {
                routed = route.budget
                // "Peki kaç yaşında öldü?" leans on the talk before it: a search for those words alone would mislead.
                knowledge = inDocuments || !route.byShape || history.none { it.role == Role.USER } || WorldQuestion.standsAlone(userText)
            }
            is Route.Chat -> { knowledge = inDocuments; routed = if (inDocuments) ComplexityScorer.forKnowledge(route.budget) else route.budget }
            is Route.Quick -> error("unreachable")
        }
        val thinkAt = level ?: thinkLevel()
        val budget = io.github.ahmetdurmus1218.jarvis.core.llm.ThinkPlan.budget(routed, thinkAt, boost)
        val facts = if (memoryOn) {
            io.github.ahmetdurmus1218.jarvis.core.memory.MemoryPick.select(memory.list(), userText, SystemPrompt.MEMORY_IN_PROMPT)
        } else {
            emptyList()
        }
        val health = io.github.ahmetdurmus1218.jarvis.core.health.Health.isQuestion(userText)
        val learned = learning?.invoke()
        // Without a language model, a question the user already corrected is answered from that correction;
        // with one too when the night exam showed the model gets it wrong even with the correction (D112).
        learned?.exactCorrection(userText)?.takeIf { engine.id == "mock" || it.pinned }?.let { l ->
            val scene = VerifiedScene(Sahne("Bana öğrettiğiniz gibi: ${l.correction}", Gorsel(GorselTip.BASLIK, baslik = "Sizden öğrendim")))
            emit(AssistantEvent.SceneReady(0, scene))
            val kaynak = listOf(Kaynak("Sizin düzeltmeniz", "arac", "öğrendiklerim"))
            emit(AssistantEvent.Completed(VerifiedReply(listOf(scene), null, kaynak), SceneJson.encodeToString(Reply.serializer(), Reply(listOf(scene.sahne)))))
            return@flow
        }
        val lessons = learned?.relevantLessons(userText).orEmpty()
        val notes = learned?.relevantNotes(userText).orEmpty()
        val messages = mutableListOf(ChatMessage(Role.SYSTEM, SystemPrompt.build(tools, now.now(), facts, budget, lessons, notes, knowledge, mood = manner, health = health, recall = recall)))
        messages += history.filter { it.role != Role.SYSTEM }
        messages += ChatMessage(Role.USER, io.github.ahmetdurmus1218.jarvis.core.chat.PickedItem.asked(userText, history))
        // The user's own corrections and the verbatim research notes may be quoted (section 5.4).
        val evidence = (lessons.mapNotNull { it.correction } + notes.map { "${it.title} ${it.text}" }).toMutableList()
        val turn = TurnState(messages, evidence)
        val config = io.github.ahmetdurmus1218.jarvis.core.llm.ThinkPlan.config(routed, thinkAt, boost)
        // A prepared answer from the night (D136) helped: the answer says which brain prepared it.
        val preparedBy = lessons.firstOrNull { it.prepared }?.by?.let { listOf(Kaynak("Önceden hazırladı: $it", "arac", "gece cevap bankası")) }.orEmpty()

        // Without a source: the model's own knowledge, and a warning about names that stand nowhere in the library.
        suspend fun sourceless(): ChatMessage {
            val unknown = (tools["wiki_ara"] as? io.github.ahmetdurmus1218.jarvis.core.knowledge.WikiAraTool)?.unknownIn(userText).orEmpty()
            val mode = if (webOffer()) SourcelessMode.WITH_WEB else SourcelessMode.ON
            return ChatMessage(Role.SYSTEM, SystemPrompt.build(tools, now.now(), facts, budget, lessons, notes, knowledge, mode, manner, health, recall, unknown))
        }

        // Knowledge questions: search local sources first (section 5.1.3).
        if (knowledge) {
            // A question about the user's papers does not need an encyclopedia's article on "kira" to read through.
            // And papers that have nothing to do with it are not a source either.
            val near = inDocuments || (tools["belge_ara"] as? io.github.ahmetdurmus1218.jarvis.core.knowledge.BelgeAraTool)?.isNear(userText) != false
            val calls = (if (inDocuments) listOf("belge_ara") else if (near) listOf("wiki_ara", "belge_ara") else listOf("wiki_ara")).mapNotNull { name -> tools[name]?.let { name to JsonObject(mapOf("sorgu" to kotlinx.serialization.json.JsonPrimitive(userText))) } }
            emit(AssistantEvent.Working(Steps.searching(calls.map { it.first })))
            val results = runTools(calls, turn)
            results.forEach { emit(it) }
            val nothing = results.none { it is AssistantEvent.ToolCall && it.ok } && lessons.none { !it.liked } && notes.isEmpty()
            // Learning from its own gaps: what the library could not answer is read about first when idle.
            if (nothing) learned?.noteGap(userText)
            // Nothing in the library, a real model, and the user allows it: answer from the model's own
            // knowledge. Every scene carries the "kaynaksız" badge (no evidence), numbers and quotes are not shown as facts.
            if (nothing && engine.id != "mock" && generalKnowledge()) {
                messages[0] = sourceless()
                // "Wikipedia paketi kurulu değil" read back to the user instead of the answer it knew (D143).
                messages.removeAll { it.role == Role.TOOL }
                generate(turn, config, knowledge, preparedBy, timing)
                return@flow
            }
            // Nothing in the offline library: rather than only saying so, offer to look it up online.
            if (nothing && webOffer()) {
                val query = io.github.ahmetdurmus1218.jarvis.core.knowledge.WikiQuery.clean(userText).take(OnlineWikipedia.MAX_QUERY)
                val scene = VerifiedScene(Sahne(webOfferText(query), Gorsel(GorselTip.BASLIK, baslik = "İnternette bakayım mı?")))
                emit(AssistantEvent.Offered(Offer.WebLookup(query, userText), scene))
                return@flow
            }
            // No gate to read the web with: the browser can still look it up, if the user wants.
            if (nothing && browserOffer() && canOffer(googleSearch(""))) {
                val query = io.github.ahmetdurmus1218.jarvis.core.knowledge.WikiQuery.clean(userText).take(OnlineWikipedia.MAX_QUERY)
                val scene = VerifiedScene(Sahne(browserOfferText(query), Gorsel(GorselTip.BASLIK, baslik = "Tarayıcıda bakayım mı?")))
                emit(AssistantEvent.Offered(Offer.Action(googleSearch(query)), scene))
                return@flow
            }
        }
        // The search brought pages, but not the answer: like above, it is answered from the model's own knowledge with the
        // "kaynaksız" badge, instead of "elimdeki kaynaklarda yok" to "İstanbul'u kim fethetti?" (D143). What only the user's
        // own papers can say is never guessed.
        val mayGuess = knowledge && !inDocuments && engine.id != "mock" && generalKnowledge() &&
            (tools["belge_ara"] as? io.github.ahmetdurmus1218.jarvis.core.knowledge.BelgeAraTool)?.isOwn(userText) != true
        // A hard question: the inner council talks it over first, and the answer weighs both.
        if (budget.selfCheck && engine.id != "mock" && !engine.slow && (council() || boost)) {
            try {
                deliberate(turn, userText)
            } catch (e: io.github.ahmetdurmus1218.jarvis.core.llm.AnswerStalled) {
                // The model did not even load in time: the answer would wait for the same load (D137).
                emit(stalledReply(e, emptyList()))
                return@flow
            }
        }
        if (generate(turn, config, knowledge, preparedBy, timing, giveUp = mayGuess)) {
            learned?.noteGap(userText)
            val own = mutableListOf(sourceless())
            own += history.filter { it.role != Role.SYSTEM }
            own += ChatMessage(Role.USER, io.github.ahmetdurmus1218.jarvis.core.chat.PickedItem.asked(userText, history))
            generate(TurnState(own, mutableListOf()), config, knowledge, preparedBy, timing)
        }
    }

    /**
     * The inner council (D57, the user asked for agents that talk a problem over together): the same
     * model speaks twice in short turns, first as the proposer, then as the sceptic who looks for the
     * holes, and the real answer is written with both notes in front of it. Notes are short (a few
     * hundred tokens), no extra model or memory is needed, and a failing step is simply skipped.
     */
    private suspend fun kotlinx.coroutines.flow.FlowCollector<AssistantEvent>.deliberate(turn: TurnState, question: String) {
        val base = turn.messages.dropLast(1)
        suspend fun speak(text: String): String? = runCatching {
            val out = StringBuilder()
            val stripper = ThinkStripper()
            AnswerClock.watch(engine.stream(base + ChatMessage(Role.USER, text), GenerationConfig(maxTokens = COUNCIL_MAX_TOKENS, thinking = false)), engine::loadingModel)
                .collect { out.append(stripper.feed(it)) }
            out.toString().trim().take(1_200).ifBlank { null }
        }.getOrElse {
            // A council step that stalls is skipped like any failing step; a model that did not load stops the answer.
            if (it is kotlinx.coroutines.CancellationException) throw it
            if (it is io.github.ahmetdurmus1218.jarvis.core.llm.AnswerStalled && it.stage == io.github.ahmetdurmus1218.jarvis.core.llm.AnswerStalled.Stage.LOAD) throw it
            null
        }

        emit(AssistantEvent.Deliberating("iç meclis: öneri"))
        emit(AssistantEvent.Working(listOf(WorkStep(Steps.THINK, "Önce kendi içimde tartışıyorum…", WorkStep.State.RUNNING))))
        val proposal = speak("$question\n\n$COUNCIL_PROPOSE") ?: return
        emit(AssistantEvent.Deliberating("iç meclis: eleştiri"))
        val doubt = speak("$question\n\nÖnerilen cevap:\n$proposal\n\n$COUNCIL_DOUBT")
        val notes = buildString {
            append(question)
            append("\n\n[İç meclis notları: kendi taslağın, kaynak değildir]\nÖneri: ").append(proposal)
            doubt?.let { append("\nEleştiri: ").append(it) }
            append("\nBu notları tartıp en iyi cevabı ver; eleştiri haklıysa düzelt.")
        }
        val last = turn.messages.removeAt(turn.messages.lastIndex)
        turn.messages += last.copy(content = notes)
    }

    /**
     * The headlines, read as they are (no model, nothing to make up): a short opening, then one
     * scene per headline with its source card.
     */
    fun newsReply(items: List<NewsItem>): Flow<AssistantEvent> = flow {
        if (items.isEmpty()) {
            val scene = VerifiedScene(Sahne("Haber listesini okuyamadım; biraz sonra tekrar deneyelim.", Gorsel(GorselTip.BASLIK, baslik = "Haber yok")))
            emit(AssistantEvent.SceneReady(0, scene))
            emit(AssistantEvent.Completed(VerifiedReply(listOf(scene), null, emptyList()), ""))
            return@flow
        }
        val top = items.take(OnlineNews.READ)
        val scenes = listOf(
            VerifiedScene(Sahne("${OnlineNews.SOURCE}'den günün başlıkları.", Gorsel(GorselTip.LISTE, baslik = "Günün haberleri", ogeler = top.map { it.title }))),
        ) + top.map { n ->
            VerifiedScene(Sahne(n.title.trim().let { t -> if (t.last() in ".?!…") t else "$t." }, Gorsel(GorselTip.KAYNAK_KARTI, baslik = n.title, kaynak = OnlineNews.SOURCE, konum = n.url, metin = n.summary.take(220).ifBlank { null })))
        }
        scenes.forEachIndexed { i, s -> emit(AssistantEvent.SceneReady(i, s)) }
        // The cards carry the headlines and their summaries; no long text under them.
        emit(AssistantEvent.Completed(VerifiedReply(scenes, null, top.map { Kaynak(it.title, "web", it.url) }), ""))
    }

    private fun googleSearch(q: String) = QuickCommand.Device(
        io.github.ahmetdurmus1218.jarvis.core.device.DeviceAction.OpenIn(io.github.ahmetdurmus1218.jarvis.core.device.OutsideApp.GOOGLE, q),
    )

    /**
     * Answers [question] from pages read on the Wikipedia website after the user's approval. The
     * pages are untrusted data like any article; numbers and quotes must appear in them verbatim.
     */
    fun answerFromWeb(question: String, pages: List<WebPage>, history: List<ChatMessage> = emptyList()): Flow<AssistantEvent> = flow {
        val kaynaklar = pages.map { Kaynak(it.title, "web", it.url) }
        if (pages.isEmpty()) {
            val scene = VerifiedScene(Sahne("İnternette de bununla ilgili bir sayfa bulamadım.", Gorsel(GorselTip.BASLIK, baslik = "Sonuç yok")))
            emit(AssistantEvent.SceneReady(0, scene))
            emit(AssistantEvent.Completed(VerifiedReply(listOf(scene), null, emptyList()), ""))
            return@flow
        }
        val real = (engine as? io.github.ahmetdurmus1218.jarvis.core.llm.EngineSelector)?.current ?: engine
        if (real.id == "mock") {
            // No language model: read the opening of the best page, word for word, with its source.
            val top = pages.first()
            val lead = io.github.ahmetdurmus1218.jarvis.core.learning.Researcher.leadSentences(top.text, 260)
            val scene = Verifier.verifyScene(Sahne(lead, Gorsel(GorselTip.KAYNAK_KARTI, baslik = top.title, kaynak = "Wikipedia (internet)", konum = top.url)), listOf(top.text), true)
            emit(AssistantEvent.SceneReady(0, scene))
            emit(AssistantEvent.Completed(VerifiedReply(listOf(scene), top.text.takeIf { it.length > lead.length }, kaynaklar), ""))
            return@flow
        }
        val budget = ComplexityScorer.forKnowledge(ComplexityScorer.budget(question))
        val facts = if (memory.enabled()) memory.list() else emptyList()
        val messages = mutableListOf(ChatMessage(Role.SYSTEM, SystemPrompt.build(tools, now.now(), facts, ComplexityScorer.forKnowledge(budget), knowledge = true)))
        messages += history.filter { it.role != Role.SYSTEM }
        messages += ChatMessage(Role.USER, question)
        val turn = TurnState(messages, mutableListOf())
        turn.tainted = true // web text: no side-effect tools after this
        val body = kotlinx.serialization.json.buildJsonObject {
            put("kaynak", kotlinx.serialization.json.JsonPrimitive("tr.wikipedia.org (kullanıcının onayıyla internetten)"))
            put("sonuclar", kotlinx.serialization.json.buildJsonArray {
                pages.forEach { p ->
                    add(kotlinx.serialization.json.buildJsonObject {
                        put("baslik", kotlinx.serialization.json.JsonPrimitive(p.title))
                        put("adres", kotlinx.serialization.json.JsonPrimitive(p.url))
                        put("metin", kotlinx.serialization.json.JsonPrimitive(p.text))
                    })
                }
            })
        }.toString()
        messages += ChatMessage(Role.TOOL, InjectionScanner.wrap("web_wikipedia", body, untrusted = true), toolName = "web_wikipedia")
        turn.evidence += pages.map { "${it.title} ${it.text}" }
        emit(AssistantEvent.ToolCall("web_wikipedia", pages.first().title, body, true))
        generate(turn, io.github.ahmetdurmus1218.jarvis.core.llm.ThinkPlan.config(budget, thinkLevel()), knowledge = true, extraSources = kaynaklar)
    }

    /** The model's answer for [turn]: tool rounds, streaming scenes, one JSON repair (section 5.3). */
    private suspend fun kotlinx.coroutines.flow.FlowCollector<AssistantEvent>.generate(
        turn: TurnState,
        config: GenerationConfig,
        knowledge: Boolean,
        extraSources: List<Kaynak> = emptyList(),
        timing: RequestTiming = RequestTiming(),
        /** Stop, with nothing said, as soon as the answer begins with "kaynaklarda yok"; the return value says that it did. */
        giveUp: Boolean = false,
    ): Boolean {
        val messages = turn.messages
        val evidence = turn.evidence
        val asked = messages.lastOrNull { it.role == Role.USER }?.content.orEmpty()
        var repaired = false
        var nudged = false
        var restarted = false
        var round = 0
        var firstToken: Long? = null
        var firstScene: Long? = null
        var firstFiltered: Long? = null
        var status = SpeedOutcome.FAILED
        var chars = 0
        var calls = 0
        var gaveUp = false
        val emittedScenes = mutableListOf<VerifiedScene>()
        var openingSaid = false
        // Numbers and quotes are compared with a source only when there is one (section 5.4).
        emit(AssistantEvent.Working(listOfNotNull(Steps.writing(), Steps.willCheck().takeIf { evidence.isNotEmpty() })))
        fun notThere(scene: Sahne) = giveUp && emittedScenes.isEmpty() && ToolTalk.saysNotThere(scene)
        try {
        while (true) {
            val pending = mutableListOf<Sahne>()
            emittedScenes.clear()
            var opening: String? = null
            val parser = SceneStreamParser(onOpening = { opening = it }) { pending += it }
            val stripper = ThinkStripper()
            calls++
            try {
            AnswerClock.watch(engine.stream(messages, config), engine::loadingModel, firstMs = if (engine.slow) AnswerClock.SLOW_FIRST_MS else AnswerClock.firstLimit(config, messages.drop(1).sumOf { it.content.length })).takeWhile { !gaveUp }.collect { token ->
                if (firstToken == null && token.isNotEmpty()) firstToken = timing.ms()
                chars += token.length
                val filtered = stripper.feed(token)
                if (firstFiltered == null && filtered.isNotBlank()) firstFiltered = timing.ms()
                parser.feed(filtered)
                // The first sentence is heard while the rest of its scene is still being written.
                opening?.let { sentence ->
                    opening = null
                    if (!openingSaid && emittedScenes.isEmpty() && pending.isEmpty() && !notThere(Sahne(sentence))) {
                        openingSaid = true
                        emit(AssistantEvent.Opening(sentence))
                    }
                }
                while (pending.isNotEmpty() && !gaveUp) {
                    if (notThere(pending.first())) { gaveUp = true; break }
                    val verified = Verifier.verifyScene(pending.removeAt(0), evidence, knowledge)
                    emittedScenes += verified
                    if (firstScene == null) firstScene = timing.ms()
                    emit(AssistantEvent.SceneReady(emittedScenes.size - 1, verified))
                }
            }
            } catch (e: io.github.ahmetdurmus1218.jarvis.core.llm.BrainStopped) {
                // Nothing was said yet: asked again, unseen. Else what was said stays, and Rick says why it stopped (D143).
                if (emittedScenes.isEmpty() && !restarted) { restarted = true; continue }
                emit(AssistantEvent.Completed(VerifiedReply(emittedScenes + VerifiedScene(Sahne(BRAIN_STOPPED)), null, emptyList()), ""))
                return false
            }
            if (gaveUp) { status = SpeedOutcome.COMPLETE; return true }
            val raw = parser.text
            // "Alarmı kuruyorum" with the call beside it, or the call written into the text: it is made, not lost (D143).
            // Each call only once a turn, so an answer that repeats it ends the turn instead of ringing twice.
            val toolCalls = (parseToolCalls(raw) ?: ToolTalk.embedded(raw)?.filter { (name, _) -> tools[name]?.sideEffects == false })
                ?.filter { it !in turn.called }?.takeIf { it.isNotEmpty() }
            if (toolCalls != null) {
                round++
                messages += ChatMessage(Role.ASSISTANT, raw)
                if (round > MAX_TOOL_ROUNDS) {
                    emit(finish(listOf(Sahne(TOOLS_SPENT)), null, emptyList(), evidence, knowledge, raw))
                    return false
                }
                emit(AssistantEvent.Working(Steps.searching(toolCalls.map { it.first })))
                runTools(toolCalls, turn).forEach { emit(it) }
                emit(AssistantEvent.Working(listOfNotNull(Steps.writing(), Steps.willCheck().takeIf { evidence.isNotEmpty() })))
                continue
            }
            if (emittedScenes.isEmpty() && parseToolCalls(raw) != null) {
                // The same search again and no answer: it has all it will get, so it is asked for the answer once.
                if (nudged) {
                    emit(finish(listOf(Sahne(TOOLS_SPENT)), null, emptyList(), evidence, knowledge, raw))
                    return false
                }
                nudged = true
                messages += ChatMessage(Role.ASSISTANT, raw)
                messages += ChatMessage(Role.USER, ToolTalk.ANSWER_NOW)
                continue
            }
            val outcome = parser.finish()
            val said = (outcome as? SceneStreamParser.Outcome.Parsed)?.reply?.sahneler ?: emittedScenes.map { it.sahne }
            if (!nudged && ToolTalk.onlyPromises(said, (outcome as? SceneStreamParser.Outcome.Parsed)?.reply?.detay)) {
                // "Hemen bakıyorum." and nothing after it: Rick looks now, or answers from what it already looked up.
                nudged = true
                messages += ChatMessage(Role.ASSISTANT, raw)
                if (!ToolTalk.promisesToLook(said)) {
                    messages += ChatMessage(Role.USER, ToolTalk.MAKE_NOW)
                    continue
                }
                val near = (tools["belge_ara"] as? io.github.ahmetdurmus1218.jarvis.core.knowledge.BelgeAraTool)?.isNear(asked) != false
                val look = LOOK_UP.filter { (near || it != "belge_ara") && tools[it] != null && turn.called.none { c -> c.first == it } }
                    .map { it to JsonObject(mapOf("sorgu" to kotlinx.serialization.json.JsonPrimitive(asked))) }
                if (look.isNotEmpty()) {
                    emit(AssistantEvent.Working(Steps.searching(look.map { it.first })))
                    runTools(look, turn).forEach { emit(it) }
                    emit(AssistantEvent.Working(listOf(Steps.writing())))
                }
                messages += ChatMessage(Role.USER, ToolTalk.ANSWER_NOW)
                continue
            }
            when (outcome) {
                is SceneStreamParser.Outcome.Parsed -> {
                    val reply = outcome.reply
                    // Scenes not emitted during streaming (e.g. whole reply in one chunk) are emitted now.
                    val remaining = reply.sahneler.drop(emittedScenes.size)
                    if (remaining.firstOrNull()?.let(::notThere) == true) { gaveUp = true; status = SpeedOutcome.COMPLETE; return true }
                    remaining.forEach { s ->
                        val v = Verifier.verifyScene(s, evidence, knowledge)
                        emittedScenes += v
                        if (firstScene == null) firstScene = timing.ms()
                        emit(AssistantEvent.SceneReady(emittedScenes.size - 1, v))
                    }
                    emit(AssistantEvent.Completed(VerifiedReply(emittedScenes.toList(), ToolTalk.withoutCalls(reply.detay), (reply.kaynaklar + extraSources).distinctBy { it.baslik }), raw))
                    status = SpeedOutcome.COMPLETE
                    return false
                }
                is SceneStreamParser.Outcome.Broken -> {
                    if (emittedScenes.isNotEmpty()) {
                        emit(AssistantEvent.Completed(VerifiedReply(emittedScenes.toList(), null, emptyList()), raw))
                        status = SpeedOutcome.COMPLETE
                        return false
                    }
                    if (!repaired) {
                        repaired = true
                        messages += ChatMessage(Role.ASSISTANT, raw)
                        messages += ChatMessage(Role.USER, REPAIR_PROMPT)
                        continue
                    }
                    val fallback = SceneStreamParser.plainTextScene(raw)
                    // The plain-text fallback is not a verified structured model reply.
                    emit(finish(listOf(fallback), null, emptyList(), evidence, knowledge, raw))
                    return false
                }
            }
        }
        } catch (e: kotlinx.coroutines.CancellationException) {
            status = SpeedOutcome.INTERRUPTED
            throw e
        } catch (e: io.github.ahmetdurmus1218.jarvis.core.llm.AnswerStalled) {
            // No answer in time (D137): say so honestly, keeping what was already said.
            status = SpeedOutcome.TIMED_OUT
            emit(stalledReply(e, emittedScenes.toList()))
        } finally {
            if (calls == 1 && status == SpeedOutcome.COMPLETE) timing.stats = engine.stats
            if (calls > 0 && !gaveUp) speed.record(timing.sample(
                "Sohbet", engine.brainId ?: if (engine.id == "mock") "mock" else "Yerel model",
                firstScene, firstToken ?: 0, chars, calls, firstFiltered = firstFiltered, outcome = status,
                backend = engine.backend, fallback = engine.fallbackReason,
            ))
        }
        return false
    }

    /**
     * "Bu ne?" / "Bunu oku": a question about a camera picture or screenshot. No tools; the answer
     * is a scene reply like any other. Numbers read from a picture cannot be checked against a
     * source, so number cards are turned into titles by the verifier (section 5.4).
     */
    /** Plain text from the vision model for [prompt] about [jpeg] (shelf reading); null without a seeing model. */
    suspend fun visionText(prompt: String, jpeg: ByteArray, maxTokens: Int = 1_200): String? {
        val vision = (engine as? io.github.ahmetdurmus1218.jarvis.core.llm.EngineSelector)?.vision
            ?: (engine as? io.github.ahmetdurmus1218.jarvis.core.llm.VisionLlm)?.takeIf { it.canSee() }
            ?: return null
        val sb = StringBuilder()
        val stripper = ThinkStripper()
        vision.streamWithImage(listOf(ChatMessage(Role.USER, prompt)), jpeg, GenerationConfig(maxTokens = maxTokens, temperature = 0.1f)).collect { sb.append(stripper.feed(it)) }
        return sb.toString()
    }

    /** Plain text from the local model (book notebook); null when only the mock is installed. */
    /**
     * The relay's first sentence (D136, "bayrak cevabı"): the phone's own loaded brain opens the answer at once while
     * the PC's stronger brain writes the rest. A general opening only: one with a number is not used, since nothing
     * could check it.
     */
    suspend fun firstSentence(question: String): String? {
        val real = (engine as? io.github.ahmetdurmus1218.jarvis.core.llm.EngineSelector)?.current ?: engine
        if (real.id == "mock") return null
        val sb = StringBuilder()
        val stripper = ThinkStripper()
        real.stream(listOf(ChatMessage(Role.SYSTEM, RELAY_SYSTEM), ChatMessage(Role.USER, question)), GenerationConfig(maxTokens = RELAY_TOKENS, temperature = 0.3f))
            .takeWhile { piece -> sb.append(stripper.feed(piece)); !RELAY_END.containsMatchIn(sb) }
            .collect {}
        return relayOpening(sb.toString())
    }

    suspend fun plainText(system: String, user: String, maxTokens: Int = 700): String? {
        val real = (engine as? io.github.ahmetdurmus1218.jarvis.core.llm.EngineSelector)?.current ?: engine
        if (real.id == "mock") return null
        val sb = StringBuilder()
        val stripper = ThinkStripper()
        real.stream(listOf(ChatMessage(Role.SYSTEM, system), ChatMessage(Role.USER, user)), GenerationConfig(maxTokens = maxTokens, temperature = 0.3f)).collect { sb.append(stripper.feed(it)) }
        return sb.toString()
    }

    /**
     * A question about a photo. [reading] is the photo's text read letter by letter (D119): "yazıyı oku" is answered
     * with it as is, and any other question gets it as data, which also lets a number card from the photo stand.
     */
    fun askAboutImage(question: String, jpeg: ByteArray, reading: io.github.ahmetdurmus1218.jarvis.core.vision.PhotoText.Reading? = null): Flow<AssistantEvent> = flow {
        val text = reading?.takeIf { io.github.ahmetdurmus1218.jarvis.core.vision.PhotoText.useful(it) }
        if (text != null && io.github.ahmetdurmus1218.jarvis.core.vision.PhotoText.wantsText(question)) {
            emit(photoTextReply(text.text, null))
            return@flow
        }
        val vision = (engine as? io.github.ahmetdurmus1218.jarvis.core.llm.EngineSelector)?.vision
            ?: (engine as? io.github.ahmetdurmus1218.jarvis.core.llm.VisionLlm)?.takeIf { it.canSee() }
        if (vision == null) {
            if (text != null) {
                emit(photoTextReply(text.text, "Görme modeli kurulu olmadığı için resmi yorumlayamıyorum, ama üzerindeki yazıyı okudum."))
                return@flow
            }
            emit(finish(listOf(Sahne(NO_VISION_TEXT, Gorsel(GorselTip.BASLIK, baslik = "Görme kurulu değil"))), null, emptyList(), emptyList(), false, ""))
            return@flow
        }
        val messages = listOf(
            ChatMessage(Role.SYSTEM, SystemPrompt.vision(now.now())),
            ChatMessage(Role.USER, if (text != null) io.github.ahmetdurmus1218.jarvis.core.vision.PhotoText.withReading(question, text) else question),
        )
        emitScenes(vision.streamWithImage(messages, jpeg, GenerationConfig(maxTokens = 600)), listOfNotNull(text?.text))
    }

    /** Lets go of the language model's memory before another big model (the picture model) runs. */
    fun releaseModel() = engine.release()

    /** True when a model that sees pictures is installed (Gemma on the phone). */
    fun canSee(): Boolean = visionEngine() != null

    private fun visionEngine() = (engine as? io.github.ahmetdurmus1218.jarvis.core.llm.EngineSelector)?.vision
        ?: (engine as? io.github.ahmetdurmus1218.jarvis.core.llm.VisionLlm)?.takeIf { it.canSee() }

    /** One short look at a photo with a fixed [prompt] (no history, no scenes): the model's raw words, or null. */
    suspend fun lookOnce(prompt: String, jpeg: ByteArray, maxTokens: Int = 80): String? {
        val vision = visionEngine() ?: return null
        val out = StringBuilder()
        vision.streamWithImage(listOf(ChatMessage(Role.USER, prompt)), jpeg, GenerationConfig(maxTokens = maxTokens)).collect { out.append(it) }
        return out.toString().trim().ifEmpty { null }
    }

    /** "ÇEVİR": the writing of a photo in another language, by the brains on this device (D152). */
    val photoTranslator = io.github.ahmetdurmus1218.jarvis.core.vision.PhotoTranslator(
        { system, user, max -> plainText(system, user, max) }, { prompt, jpeg, max -> lookOnce(prompt, jpeg, max) },
    )

    /** The photo's text itself, shown whole and its start spoken; no model, nothing guessed. */
    private fun photoTextReply(text: String, note: String?): AssistantEvent.Completed {
        val spoken = io.github.ahmetdurmus1218.jarvis.core.vision.PhotoText.spokenPart(text)
        val scenes = listOfNotNull(
            note?.let { Sahne(it, Gorsel(GorselTip.BASLIK, baslik = "Resimdeki yazı")) },
            Sahne("Resimde şöyle yazıyor: $spoken", Gorsel(GorselTip.BASLIK, baslik = "Resimdeki yazı")),
        )
        val detay = "**Resimdeki yazı** (harfi harfine okundu):\n\n```\n$text\n```"
        return finish(scenes, detay, emptyList(), listOf(text), false, text)
    }

    /**
     * Lab results explained (D101): an overview chart, a card for each value out of range and the voice,
     * all from the built-in notes; every number is checked against [evidence], the report's own text.
     */
    fun labReply(
        values: List<io.github.ahmetdurmus1218.jarvis.core.health.LabValue>,
        source: String,
        evidence: String,
        fromImage: Boolean = false,
    ): Flow<AssistantEvent> = flow {
        val report = io.github.ahmetdurmus1218.jarvis.core.health.Health.explain(values, source)
        val reply = if (!fromImage) report else {
            val note = "Yalnızca görselde okuyabildiğim satırları gösteriyorum. Sayıları, birimleri ve aralıkları asıl raporla karşılaştırın."
            report.copy(sahneler = listOf(Sahne(note)) + report.sahneler, detay = note + "\n\n" + report.detay.orEmpty())
        }
        val verified = reply.sahneler.map { Verifier.verifyScene(it, listOf(evidence), false) }
        verified.forEachIndexed { i, v -> emit(AssistantEvent.SceneReady(i, v)) }
        emit(AssistantEvent.Completed(VerifiedReply(verified, reply.detay, reply.kaynaklar), SceneJson.encodeToString(Reply.serializer(), reply)))
    }

    /** True when the model in use hears sound by itself (D81). */
    fun canHear(): Boolean = runCatching {
        ((engine as? io.github.ahmetdurmus1218.jarvis.core.llm.EngineSelector)?.vision
            ?: (engine as? io.github.ahmetdurmus1218.jarvis.core.llm.VisionLlm))?.canHear() == true
    }.getOrDefault(false)

    /**
     * A question about a video or a sound file (D81). [prompt] already holds what the clip is (frame times,
     * the transcript); [sheet] is the frames as one picture, [wav] the busiest 30 s for a model that hears.
     * Without a vision model a sound file is still answered from its transcript by the ordinary model.
     */
    fun askAboutMedia(prompt: String, sheet: ByteArray?, wav: ByteArray?): Flow<AssistantEvent> = flow {
        val vision = (engine as? io.github.ahmetdurmus1218.jarvis.core.llm.EngineSelector)?.vision
            ?: (engine as? io.github.ahmetdurmus1218.jarvis.core.llm.VisionLlm)?.takeIf { it.canSee() }
        val real = (engine as? io.github.ahmetdurmus1218.jarvis.core.llm.EngineSelector)?.current ?: engine
        val audio = wav?.takeIf { vision?.canHear() == true }
        val question = if (wav != null && audio == null) {
            io.github.ahmetdurmus1218.jarvis.core.media.MediaPrompt.withoutDirectAudio(prompt)
        } else prompt
        val messages = listOf(ChatMessage(Role.SYSTEM, SystemPrompt.media(now.now())), ChatMessage(Role.USER, question))
        val config = GenerationConfig(maxTokens = 900)
        when {
            vision != null && (sheet != null || audio != null) ->
                emitScenes(vision.streamWithMedia(messages, sheet, audio, config))
            sheet == null && real.id != "mock" -> emitScenes(engine.stream(messages, config))
            else -> emit(finish(listOf(Sahne(NO_VISION_TEXT, Gorsel(GorselTip.BASLIK, baslik = "Görme kurulu değil"))), null, emptyList(), emptyList(), false, ""))
        }
    }

    /** Streams a model's JSON answer as verified scenes (shared by the picture and media questions). */
    private suspend fun kotlinx.coroutines.flow.FlowCollector<AssistantEvent>.emitScenes(tokens: Flow<String>, evidence: List<String> = emptyList()) {
        val pending = mutableListOf<Sahne>()
        val emitted = mutableListOf<VerifiedScene>()
        val parser = SceneStreamParser { pending += it }
        val stripper = ThinkStripper()
        tokens.collect { token ->
            parser.feed(stripper.feed(token))
            while (pending.isNotEmpty()) {
                val v = Verifier.verifyScene(pending.removeAt(0), evidence, false)
                emitted += v
                emit(AssistantEvent.SceneReady(emitted.size - 1, v))
            }
        }
        when (val outcome = parser.finish()) {
            is SceneStreamParser.Outcome.Parsed -> {
                outcome.reply.sahneler.drop(emitted.size).forEach { s ->
                    val v = Verifier.verifyScene(s, evidence, false)
                    emitted += v
                    emit(AssistantEvent.SceneReady(emitted.size - 1, v))
                }
                emit(AssistantEvent.Completed(VerifiedReply(emitted, outcome.reply.detay, emptyList()), parser.text))
            }
            is SceneStreamParser.Outcome.Broken ->
                if (emitted.isNotEmpty()) {
                    emit(AssistantEvent.Completed(VerifiedReply(emitted, null, emptyList()), parser.text))
                } else {
                    emit(finish(listOf(SceneStreamParser.plainTextScene(parser.text)), null, emptyList(), emptyList(), false, parser.text))
                }
        }
    }

    /** The honest ending when the model gave no answer in time (D137); [shown]: scenes already on screen. */
    private fun stalledReply(e: io.github.ahmetdurmus1218.jarvis.core.llm.AnswerStalled, shown: List<VerifiedScene>): AssistantEvent.Completed {
        val title = if (e.stage == io.github.ahmetdurmus1218.jarvis.core.llm.AnswerStalled.Stage.LOAD) "Model açılamadı" else "Model yanıt vermedi"
        val scene = VerifiedScene(Sahne(AnswerClock.say(e), Gorsel(GorselTip.BASLIK, baslik = title)))
        return AssistantEvent.Completed(VerifiedReply(shown + scene, null, emptyList()), "")
    }

    private fun finish(
        scenes: List<Sahne>,
        detay: String?,
        kaynaklar: List<Kaynak>,
        evidence: List<String>,
        knowledge: Boolean,
        raw: String,
    ): AssistantEvent.Completed {
        val verified = scenes.map { Verifier.verifyScene(it, evidence, knowledge) }
        return AssistantEvent.Completed(VerifiedReply(verified, detay, kaynaklar), raw)
    }

    /** Per-question state shared by the tool rounds. */
    private class TurnState(val messages: MutableList<ChatMessage>, val evidence: MutableList<String>) {
        /** Set once untrusted data (Wikipedia, documents, web) is in the conversation. */
        var tainted = false
        /** Every call made for this question, so the same one is not made twice. */
        val called = mutableListOf<Pair<String, JsonObject>>()
    }

    /**
     * Runs independent tool calls in parallel and appends their (wrapped) output to the conversation.
     * Tools with side effects are refused after untrusted data has been read in this question, so a
     * prompt injected into an article can never change memory or trigger device actions.
     */
    private suspend fun runTools(calls: List<Pair<String, JsonObject>>, turn: TurnState): List<AssistantEvent> = coroutineScope {
        val taintedBefore = turn.tainted
        turn.called += calls.filter { it !in turn.called }
        calls.map { (name, input) ->
            async {
                val tool = tools[name]
                val out = when {
                    tool == null -> errorOutput("bilinmeyen araç: $name")
                    tool.sideEffects && taintedBefore ->
                        errorOutput("güvenlik: güvenilmeyen içerik okunduktan sonra bu araç kullanılamaz")
                    else -> try {
                        tool.run(input)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        errorOutput("araç hatası: ${e.message ?: e::class.simpleName}")
                    }
                }
                Triple(name, input, out)
            }
        }.awaitAll().map { (name, input, out) ->
            val untrusted = tools[name]?.trust != Trust.COMPUTED
            if (untrusted && out.ok) turn.tainted = true
            turn.messages += ChatMessage(Role.TOOL, InjectionScanner.wrap(name, out.text, untrusted), toolName = name)
            if (out.ok) turn.evidence += out.text
            AssistantEvent.ToolCall(name, input.toString(), out.text, out.ok)
        }
    }

    private fun errorOutput(message: String) =
        ToolOutput(kotlinx.serialization.json.buildJsonObject { put("hata", kotlinx.serialization.json.JsonPrimitive(message)) }.toString(), ok = false)

    /** Returns the tool calls if [raw] is a tool-call message, otherwise null. */
    internal fun parseToolCalls(raw: String): List<Pair<String, JsonObject>>? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val obj = try {
            SceneJson.parseToJsonElement(raw.substring(start, end + 1)).jsonObject
        } catch (_: Exception) {
            return null
        }
        val arr = obj["arac_cagrilari"] as? JsonArray ?: return null
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val name = o["ad"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            name to ((o["girdi"] as? JsonObject) ?: JsonObject(emptyMap()))
        }.takeIf { it.isNotEmpty() }
    }
}

/** Fixed Turkish answers for quick commands. */
object QuickResponder {
    fun respond(cmd: QuickCommand, now: io.github.ahmetdurmus1218.jarvis.core.time.Now): Sahne = when (cmd) {
        QuickCommand.Map -> Sahne("Haritayı açıyorum.")
        is QuickCommand.Own -> Sahne("Açıyorum.")
        is QuickCommand.Puzzle -> Sahne(cmd.ask.kind?.let { "${it.title} açılıyor. Kolay gelsin." } ?: "Bulmacaları açıyorum.")
        QuickCommand.TimeNow -> Sahne("Saat ${now.hhmm()}.", Gorsel(GorselTip.SAYI, deger = now.hhmm(), etiket = "Saat"))
        QuickCommand.DateToday -> {
            val d = "${now.day} ${io.github.ahmetdurmus1218.jarvis.core.text.Turkish.monthName(now.month)} ${now.year}"
            val day = io.github.ahmetdurmus1218.jarvis.core.text.Turkish.dayName(now.isoDayOfWeek)
            Sahne("Bugün $d, $day.", Gorsel(GorselTip.BASLIK, baslik = "$d · $day"))
        }
        is QuickCommand.SetAlarm -> {
            val t = "${cmd.hour.toString().padStart(2, '0')}:${cmd.minute.toString().padStart(2, '0')}"
            Sahne("Alarmı $t için kuruyorum.", Gorsel(GorselTip.SAYI, deger = t, etiket = "Alarm"))
        }
        is QuickCommand.StartTimer -> {
            val text = durationText(cmd.seconds)
            Sahne(
                cmd.label?.let { "$text sonra hatırlatacağım: $it" } ?: "$text zamanlayıcı başlatıyorum.",
                Gorsel(GorselTip.SAYI, deger = text, etiket = cmd.label ?: "Zamanlayıcı"),
            )
        }
        is QuickCommand.OpenApp -> Sahne("${cmd.appName.replaceFirstChar { it.uppercase() }} açılıyor.", Gorsel(GorselTip.BASLIK, baslik = cmd.appName))
        QuickCommand.StopSpeaking -> Sahne("", Gorsel(GorselTip.YOK))
        is QuickCommand.ShowPlanet -> Sahne("${cmd.kind.label} geliyor efendim.", Gorsel(GorselTip.BASLIK, baslik = cmd.kind.label))
        is QuickCommand.Home -> Sahne("")
        is QuickCommand.Library -> Sahne("")
        is QuickCommand.Todo -> Sahne("")
        is QuickCommand.Bills -> Sahne("")
        QuickCommand.Sleep -> Sahne("Uyku moduna geçiyorum. İki alkışla uyandırabilirsiniz.")
        QuickCommand.Back -> Sahne("Geri döndüm.")
        QuickCommand.MainScreen -> Sahne("Ana ekrandayım.")
        QuickCommand.Emergency -> Sahne("Acil durum ekranını açıyorum. Hayati tehlike varsa hemen 112'yi arayın.")
        is QuickCommand.Page -> Sahne("")
        is QuickCommand.HandControl -> Sahne(if (cmd.on) "El kontrolü açılıyor." else "El kontrolü kapatıldı.")
        is QuickCommand.Device -> Sahne(io.github.ahmetdurmus1218.jarvis.core.device.DeviceCommands.describe(cmd.action))
        is QuickCommand.Calculate -> try {
            val r = io.github.ahmetdurmus1218.jarvis.core.tools.Calculator.format(
                io.github.ahmetdurmus1218.jarvis.core.tools.Calculator.evaluate(cmd.expression),
            )
            Sahne("Sonuç $r.", Gorsel(GorselTip.SAYI, deger = r, etiket = io.github.ahmetdurmus1218.jarvis.core.text.MathText.pretty(cmd.expression)))
        } catch (e: io.github.ahmetdurmus1218.jarvis.core.tools.Calculator.CalcException) {
            Sahne("Bunu hesaplayamadım: ${e.message}.")
        }
        is QuickCommand.ConvertUnit -> try {
            val r = io.github.ahmetdurmus1218.jarvis.core.tools.UnitConverter.convert(cmd.value, cmd.from, cmd.to)
            val f = io.github.ahmetdurmus1218.jarvis.core.tools.Calculator
            Sahne(
                "${f.format(r.value)} ${r.from.id}, ${f.format(r.converted)} ${r.to.id} eder.",
                Gorsel(GorselTip.SAYI, deger = f.format(r.converted), birim = r.to.id, etiket = "${f.format(r.value)} ${r.from.id}"),
            )
        } catch (e: io.github.ahmetdurmus1218.jarvis.core.tools.UnitConverter.ConversionException) {
            Sahne("Bu birimleri çeviremedim: ${e.message}.")
        }
    }

    fun durationText(seconds: Int): String {
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return listOfNotNull(
            if (h > 0) "$h saat" else null,
            if (m > 0) "$m dakika" else null,
            if (s > 0) "$s saniye" else null,
        ).joinToString(" ").ifEmpty { "0 saniye" }
    }
}
