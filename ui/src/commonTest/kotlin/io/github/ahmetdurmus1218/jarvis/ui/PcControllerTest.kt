package io.github.ahmetdurmus1218.jarvis.ui

import io.github.ahmetdurmus1218.jarvis.core.assistant.Assistant
import io.github.ahmetdurmus1218.jarvis.core.assistant.DefaultTools
import io.github.ahmetdurmus1218.jarvis.core.assistant.Offer
import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore
import io.github.ahmetdurmus1218.jarvis.core.llm.MockLlmEngine
import io.github.ahmetdurmus1218.jarvis.core.memory.InMemoryMemoryStore
import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.Platform
import io.github.ahmetdurmus1218.jarvis.core.pc.PcDesk
import io.github.ahmetdurmus1218.jarvis.core.pc.PcElement
import io.github.ahmetdurmus1218.jarvis.core.pc.PcFile
import io.github.ahmetdurmus1218.jarvis.core.pc.PcHands
import io.github.ahmetdurmus1218.jarvis.core.pc.PcKey
import io.github.ahmetdurmus1218.jarvis.core.pc.PcMemory
import io.github.ahmetdurmus1218.jarvis.core.pc.PcMove
import io.github.ahmetdurmus1218.jarvis.core.pc.PcResult
import io.github.ahmetdurmus1218.jarvis.core.pc.PcRole
import io.github.ahmetdurmus1218.jarvis.core.pc.PcScreen
import io.github.ahmetdurmus1218.jarvis.core.pc.PcScroll
import io.github.ahmetdurmus1218.jarvis.core.pc.PcState
import io.github.ahmetdurmus1218.jarvis.core.pc.PcWindow
import io.github.ahmetdurmus1218.jarvis.core.router.QuickCommand
import io.github.ahmetdurmus1218.jarvis.core.time.Now
import io.github.ahmetdurmus1218.jarvis.core.time.NowProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The chat and Rick's hands on the PC (D150): typed or spoken, asked, answered, stopped. */
class PcControllerTest {
    private val now = NowProvider { Now(2026, 12, 24, 14, 5, 4, "Europe/Istanbul", 0L) }

    private class Files : AppFiles {
        val m = mutableMapOf<String, String>()
        override fun read(name: String) = m[name]
        override fun write(name: String, text: String) { m[name] = text }
        override fun append(name: String, line: String) { m[name] = m[name].orEmpty() + line + "\n" }
    }

    private class Hands : PcHands {
        val did = mutableListOf<String>()
        var hang = false
        var ended = 0
        private val win = PcWindow("1", "Sayfa", "chrome", w = 900, h = 700)
        private fun b(n: String) = PcElement(n, PcRole.BUTTON, n, 0, 0, 90, 30)
        override fun rickInFront() = true
        override suspend fun front() = win
        override suspend fun windows() = listOf(win)
        override suspend fun look(links: Boolean) = PcScreen("l", win, listOf(b("Kaydet"), b("Hesabı sil"), b("Gönder")))
        override suspend fun lookAtPicture(): PcScreen? = null
        override suspend fun pageText(max: Int): String? = null
        override suspend fun press(screen: PcScreen, element: PcElement): PcResult { if (hang) awaitCancellation(); did += element.name; return PcResult.Done() }
        override suspend fun type(window: PcWindow, screen: PcScreen?, field: PcElement?, text: String, replace: Boolean): PcResult = PcResult.Done(true)
        override suspend fun scroll(window: PcWindow, how: PcScroll): PcResult = PcResult.Done(true)
        override suspend fun key(window: PcWindow, key: PcKey): PcResult = PcResult.Done()
        override suspend fun move(window: PcWindow, how: PcMove): PcResult = PcResult.Done()
        override suspend fun showDesktop(): PcResult = PcResult.Done()
        override suspend fun point(screen: PcScreen, element: PcElement): PcResult = PcResult.Done()
        override suspend fun state() = PcState()
        override suspend fun files(folder: String?): List<PcFile> = emptyList()
        override suspend fun open(file: PcFile): String? = null
        override suspend fun begin(mouse: Boolean) {}
        override suspend fun end() { ended++ }
        override suspend fun watchStart() = true
        override suspend fun watchEnd() = emptyList<io.github.ahmetdurmus1218.jarvis.core.pc.PcSeen>()
    }

    private class Stt(vararg said: String) : SpeechInput {
        private val script = ArrayDeque(said.toList())
        override val engineName = "script"
        override fun isAvailable() = true
        override fun start(listener: SpeechInput.Listener) { script.removeFirstOrNull()?.let(listener::onFinal) ?: listener.onError("yok") }
        override fun stop() {}
        override fun cancel() {}
    }

    private class Tts : SpeechOutput {
        val spoken = mutableListOf<String>()
        override val engineName = "test"
        override suspend fun speak(text: String, rate: Float) { spoken += text }
        override fun stop() {}
    }

    private class Bridge(private val stt: SpeechInput?, private val tts: Tts) : PlatformBridge {
        var stops = 0
        override fun stopHands() { stops++ }
        override val platform = Platform.DESKTOP
        override val appVersion = "test"
        override fun deviceInfo() = DeviceInfo("test", 16.0, 1L shl 40)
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
        override suspend fun execute(command: QuickCommand): String? = null
    }

    private class Kit(val c: JarvisController, val hands: Hands, val bridge: Bridge, val tts: Tts, val scope: CoroutineScope) {
        val last get() = c.turns.value.last()
        val said get() = last.scenes.joinToString(" ") { it.sahne.ses }
    }

    private fun TestScope.kit(vararg voice: String): Kit {
        val scope = CoroutineScope(coroutineContext + Job())
        val tts = Tts()
        val bridge = Bridge(if (voice.isEmpty()) null else Stt(*voice), tts)
        val hands = Hands()
        val store = object : TextStore {
            val m = mutableMapOf<String, String>()
            override fun read(name: String) = m[name]
            override fun write(name: String, text: String) { m[name] = text }
        }
        val settings = SettingsStore(bridge.files)
        val memory = InMemoryMemoryStore()
        val assistant = Assistant(MockLlmEngine(tokenDelayMs = 0), DefaultTools.create(memory, now), memory, now)
        val desk = PcDesk(hands, PcMemory(store), { _, _, _ -> null }, { null }, { testScheduler.currentTime }, allowed = { settings.state.value.pcControl }, allow = { on -> settings.update { it.copy(pcControl = on) } })
        return Kit(JarvisController(scope, bridge, assistant, memory, settings, pc = desk), hands, bridge, tts, scope)
    }

    private fun TestScope.settle() { advanceTimeBy(3_000); runCurrent() }

    @Test
    fun aTypedCommandPressesAndIsWrittenInTheChat() = runTest {
        val k = kit()
        k.c.send("Kaydet düğmesine bas"); settle()
        assertEquals(listOf("Kaydet"), k.hands.did)
        assertTrue("bastım" in k.said, k.said)
        assertEquals(CoreMode.IDLE, k.c.mode.value)
        assertTrue(k.tts.spoken.isEmpty())
        k.scope.cancel()
    }

    @Test
    fun sendingIsAskedAndYesOrNoDecides() = runTest {
        val k = kit()
        k.c.send("Gönder düğmesine bas"); settle()
        val asked = k.last
        assertFalse((asked.offer as Offer.Pc).byHand)
        assertTrue(k.hands.did.isEmpty())
        k.c.send("hayır"); settle()
        assertTrue(k.hands.did.isEmpty())
        k.c.send("Gönder düğmesine bas"); settle()
        k.c.send("evet"); settle()
        assertEquals(listOf("Gönder"), k.hands.did)
        // An old question's button does nothing any more.
        k.c.answerOffer(asked.id, true); settle()
        assertEquals(1, k.hands.did.size)
        k.scope.cancel()
    }

    @Test
    fun deletingNeedsTheButtonNotAVoice() = runTest {
        val k = kit("Hesabı sil düğmesine bas", "evet")
        k.c.startListening(); settle()
        val asked = k.last
        assertTrue((asked.offer as Offer.Pc).byHand)
        k.c.startListening(); settle()
        assertTrue(k.hands.did.isEmpty())
        assertNull(k.c.turns.value.first { it.id == asked.id }.offerAnswer)
        assertTrue(PcDesk.NOT_BY_VOICE in k.tts.spoken)
        k.c.answerOffer(asked.id, true); settle()
        assertEquals(listOf("Hesabı sil"), k.hands.did)
        k.scope.cancel()
    }

    @Test
    fun stopEndsWhatIsBeingDone() = runTest {
        val k = kit()
        k.hands.hang = true
        k.c.send("Kaydet düğmesine bas"); advanceTimeBy(200); runCurrent()
        assertEquals(CoreMode.THINKING, k.c.mode.value)
        k.c.stopEverything(); settle()
        assertEquals(1, k.bridge.stops)
        assertEquals(1, k.hands.ended)
        assertTrue(k.last.interrupted)
        assertEquals(CoreMode.IDLE, k.c.mode.value)
        k.scope.cancel()
    }

    @Test
    fun switchedOffRickTouchesNothingAndOrdinaryQuestionsGoOn() = runTest {
        val k = kit()
        k.c.send("ekran kontrolünü kapat"); settle()
        assertFalse(k.c.settings.state.value.pcControl)
        k.c.send("Kaydet düğmesine bas"); settle()
        assertTrue(k.hands.did.isEmpty())
        k.c.send("saat kaç"); settle()
        assertTrue("14:05" in k.said, k.said)
        k.scope.cancel()
    }

    @Test
    fun theListOfWhatWasDoneHasItsTime() {
        val n = Now(2026, 12, 24, 0, 30, 4, "Europe/Istanbul", 100_000_000_000L)
        assertEquals("00:20", clockOf(n.epochMillis - 10 * 60_000, n))
        assertEquals("dün 23:50", clockOf(n.epochMillis - 40 * 60_000, n))
        assertEquals("2 gün önce 23:50", clockOf(n.epochMillis - (40 + 1440) * 60_000, n))
    }
}
