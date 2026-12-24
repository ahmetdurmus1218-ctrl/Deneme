package io.github.ahmetdurmus1218.jarvis.desktop

import io.github.ahmetdurmus1218.jarvis.core.assistant.Assistant
import io.github.ahmetdurmus1218.jarvis.core.assistant.DefaultTools
import io.github.ahmetdurmus1218.jarvis.core.device.DeviceAction
import io.github.ahmetdurmus1218.jarvis.core.llm.MockLlmEngine
import io.github.ahmetdurmus1218.jarvis.core.map.Fix
import io.github.ahmetdurmus1218.jarvis.core.map.Geo
import io.github.ahmetdurmus1218.jarvis.core.map.LatLon
import io.github.ahmetdurmus1218.jarvis.core.memory.InMemoryMemoryStore
import io.github.ahmetdurmus1218.jarvis.core.router.QuickCommand
import io.github.ahmetdurmus1218.jarvis.core.time.Now
import io.github.ahmetdurmus1218.jarvis.core.time.NowProvider
import io.github.ahmetdurmus1218.jarvis.ui.JarvisController
import io.github.ahmetdurmus1218.jarvis.ui.MapHub
import io.github.ahmetdurmus1218.jarvis.ui.SettingsStore
import io.github.ahmetdurmus1218.jarvis.ui.Turn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The offline map from the chat, end to end: words → place → way → spoken guidance (D146). */
class MapChatTest {
    private val now = NowProvider { Now(2026, 12, 22, 14, 5, 2, "Europe/Istanbul", 0L) }

    private class World(val phone: MapTestKit.Phone, val c: JarvisController, val hub: MapHub) {
        val commands = mutableListOf<QuickCommand>()
        suspend fun ask(text: String): Turn {
            val before = c.turns.value.size
            c.send(text)
            withTimeout(20_000) { while (c.turns.value.size <= before || !c.turns.value.last().done) delay(10) }
            delay(30) // the screen's command comes right after the answer
            return c.turns.value.last()
        }
        suspend fun answer(text: String) = ask(text).let { t -> t.error ?: t.scenes.joinToString(" ") { it.sahne.ses } }
    }

    private fun world(phone: MapTestKit.Phone, block: suspend World.() -> Unit) = runBlocking {
        val main = Executors.newSingleThreadExecutor { Thread(it, "ui").apply { isDaemon = true } }.asCoroutineDispatcher()
        val scope = CoroutineScope(SupervisorJob() + main)
        try {
            withContext(main) {
                val memory = InMemoryMemoryStore()
                val hub = MapHub(phone, listOf(MapTestKit.item), MapHub.TextFiles(phone.files::read, phone.files::write), scope)
                val settings = SettingsStore(phone.files).also { s -> s.update { it.copy(handsFree = false, listenOnOpen = false, speakTyped = true) } }
                val c = JarvisController(scope, phone, Assistant(MockLlmEngine(tokenDelayMs = 0), DefaultTools.create(memory, now), memory, now), memory, settings, maps = hub)
                val w = World(phone, c, hub)
                scope.launch(start = CoroutineStart.UNDISPATCHED) { c.appCommands.collect { w.commands += it } }
                c.setAppVisible(true) // Rick is on the screen, as when somebody writes to it
                w.block()
            }
        } finally { scope.cancel(); main.close() }
    }

    @Test
    fun whereAmIAndTheNearestPharmacy() = world(MapTestKit.Phone(MapTestKit.Gps())) {
        val here = answer("Neredeyim?")
        assertTrue("Çanakkale" in here || "Kemalpaşa" in here || "Caddesi" in here || "Sokak" in here || "Saat Kulesi" in here, here)
        assertTrue(QuickCommand.Map in commands, "the map opens")
        assertFalse(phone.gps!!.on, "the position is read only as long as it is needed")
        val pharmacy = answer("en yakın eczane nerede")
        assertTrue("Eczane" in pharmacy && Regex("\\d+ (metre|kilometre)").containsMatchIn(pharmacy), pharmacy)
        assertTrue("Nöbetçi" in pharmacy, pharmacy)
        assertTrue(hub.desk.state.value.found.size >= 5)
    }

    @Test
    fun aWayAskedInTheChatIsDrivenToTheEnd() = world(MapTestKit.Phone(MapTestKit.Gps())) {
        val gps = phone.gps!!
        val text = answer("Kepez'e nasıl giderim")
        val r = hub.desk.state.value.route!!
        assertTrue(r.meters in 5_000.0..14_000.0, "${r.meters}")
        assertTrue("dakika" in text, text)
        if (!hub.desk.state.value.driving) assertTrue(hub.beginDrive())
        assertTrue(gps.on)
        assertTrue(gps.notes.first() != null, "the drive goes on in the background")
        phone.voice.spoken.clear()
        var last = Double.MAX_VALUE
        gps.drive(r, 50.0) { hub.desk.state.value.guidance?.let { g -> assertTrue(g.metersLeft <= last + 60, "${g.metersLeft} after $last"); last = g.metersLeft }; assertFalse(hub.desk.state.value.guidance?.offRoute == true) }
        delay(300)
        assertTrue(hub.desk.state.value.guidance!!.arrived)
        assertFalse(gps.on, "nothing listens to the position after the arrival")
        assertNull(gps.notes.last(), "the notification is gone")
        val said = phone.voice.spoken.toList()
        assertTrue(said.any { "metre sonra" in it }, "$said")
        assertTrue("vard" in said.last(), "$said")
    }

    /** The user's own sentence: Rick said "tamam" and nothing happened. Now the way is drawn, and "evet" sets off. */
    @Test
    fun aWayBetweenTwoPlacesIsDrawnAndStarted() = world(MapTestKit.Phone(MapTestKit.Gps())) {
        for (s in listOf("Haritada Kepez'den Eceabat'a gitmek istiyorum", "kepezden eceabata yol göster", "Kepez'den Eceabat'a")) {
            commands.clear(); hub.desk.closeWay()
            val t = answer(s)
            assertTrue("Kepez" in t && "Eceabat" in t && MapHub.START_LATER in t, "$s: $t")
            assertTrue(hub.desk.state.value.route!!.meters > 5_000 && QuickCommand.Map in commands, s)
        }
        val here = answer("bulunduğum konumdan Kepez'e gitmek istiyorum")
        assertTrue(here.endsWith(MapHub.START_NOW), here)
        assertFalse(hub.desk.state.value.driving)
        val go = answer("evet")
        assertTrue(hub.desk.state.value.driving && phone.gps!!.on, go)
        answer("navigasyonu bitir")
        assertFalse(hub.desk.state.value.driving)
    }

    /** Asked through the floating face, over another app: the way was drawn and "yol haritada" said, but nobody saw it. */
    @Test
    fun aWayAskedOverAnotherAppBringsTheMapForward() = world(MapTestKit.Phone(MapTestKit.Gps())) {
        c.setAppVisible(true)
        answer("Kepez'den Eceabat'a gitmek istiyorum")
        assertEquals(0, phone.fronts, "Rick is in front already")
        c.setAppVisible(false)
        commands.clear()
        answer("Kepez'den Eceabat'a gitmek istiyorum")
        assertEquals(1, phone.fronts)
        assertTrue(QuickCommand.Map in commands)
        assertNull(c.takeWaitingScreen(), "the window heard it itself")
    }

    /** Android tells the position only to the app on the screen: from the floating face Rick comes forward first, then looks. */
    @Test
    fun aWayFromHereAskedOverAnotherAppFindsThePosition() = world(MapTestKit.Phone(MapTestKit.Gps(at = null))) {
        c.setAppVisible(false)
        phone.onFront = { c.setAppVisible(true); phone.gps!!.at = MapTestKit.clockTower }
        val from = System.currentTimeMillis()
        val t = answer("Kepez'e nasıl giderim")
        assertTrue(t.endsWith(MapHub.START_NOW), t)
        assertTrue(phone.fronts == 1 && System.currentTimeMillis() - from < 8_000, "${phone.fronts}")
        assertTrue(hub.desk.state.value.ends.first().here)
    }

    /** "başlat" after a way between two other places drives from where the user is. */
    @Test
    fun startingAWayFromElsewhereBeginsHere() = world(MapTestKit.Phone(MapTestKit.Gps())) {
        answer("Eceabat'tan Kepez'e gitmek istiyorum")
        val t = answer("başlat")
        assertTrue(hub.desk.state.value.driving && hub.desk.state.value.ends.first().here, t)
        assertTrue(hub.desk.state.value.route!!.meters < 14_000, t)
        answer("navigasyonu bitir")
    }

    @Test
    fun aCommandThatIsNoPlaceDoesNotWaitForThePosition() = world(MapTestKit.Phone(MapTestKit.Gps().apply { age = 3_600_000L })) {
        val from = System.currentTimeMillis()
        ask("konuya gidelim")
        assertTrue(System.currentTimeMillis() - from < 6_000, "${System.currentTimeMillis() - from} ms")
        assertNull(hub.desk.state.value.route)
        assertTrue("Nereden nereye" in answer("şu konumdan şu konuma gitmek istiyorum"))
    }

    @Test
    fun withoutTheFileAWayIsNotPretended() = world(MapTestKit.Phone(MapTestKit.Gps(), installed = false)) {
        assertEquals(MapHub.NOT_INSTALLED, answer("Kepez'den Eceabat'a gitmek istiyorum"))
        assertTrue(QuickCommand.Map in commands)
    }

    @Test
    fun aWrongTurnGivesANewWay() = world(MapTestKit.Phone(MapTestKit.Gps())) {
        answer("Kepez'e nasıl giderim")
        val first = hub.desk.state.value.route!!
        if (!hub.desk.state.value.driving) hub.beginDrive()
        phone.gps!!.drive(first, 40.0, until = 600.0)
        // Two streets away, driving on for a while.
        val (p, b) = MapTestKit.onRoute(first, 600.0)
        var t = System.currentTimeMillis() + 60_000; var at = LatLon(p.lat + 0.0035, p.lon + 0.0035)
        repeat(14) { t += 1_000; at = LatLon(at.lat + 0.00006, at.lon); phone.gps.go(at, t, 7.0, 0.0); delay(20) }
        withTimeout(10_000) { while (hub.desk.state.value.route === first || hub.desk.state.value.busy) { t += 1_000; phone.gps.go(at, t, 0.5, b); delay(50) } }
        val second = hub.desk.state.value.route!!
        assertTrue(Geo.meters(LatLon.e6(second.line[0], second.line[1]), at) < 250, "the new way starts where the car is")
        assertTrue(hub.desk.state.value.driving)
        answer("yol tarifini bitir")
        assertFalse(hub.desk.state.value.driving)
        assertFalse(phone.gps.on)
    }

    @Test
    fun whatIsNotAPlaceIsStillAnsweredInTheChat() = world(MapTestKit.Phone(MapTestKit.Gps())) {
        val t = ask("başarıya ne kadar sürer")
        assertEquals(1, c.turns.value.size, "one question, one turn")
        assertEquals("başarıya ne kadar sürer", t.user)
        assertTrue(t.scenes.isNotEmpty() || t.error != null)
        assertNull(hub.desk.state.value.route)
        // Without a drive "ne kadar kaldı" may be about anything.
        ask("ne kadar kaldı")
        assertFalse(QuickCommand.Map in commands, "${c.turns.value.map { x -> x.user to x.scenes.map { it.sahne.ses } }}")
    }

    @Test
    fun homeIsRememberedAndFoundAgain() = world(MapTestKit.Phone(MapTestKit.Gps())) {
        answer("burayı ev olarak kaydet")
        assertTrue(hub.desk.state.value.saved.any { Geo.meters(it.at, MapTestKit.clockTower) < 5 }, "${c.turns.value.last().scenes}")
        phone.gps!!.at = LatLon(40.1130, 26.4180)
        val again = MapHub(phone, listOf(MapTestKit.item), MapHub.TextFiles(phone.files::read, phone.files::write), CoroutineScope(SupervisorJob()))
        assertTrue(again.desk.state.value.saved.isNotEmpty(), "kept in the files")
        val t = answer("beni eve götür")
        assertTrue("dakika" in t, t)
        assertTrue(Geo.meters(hub.desk.state.value.route!!.to, MapTestKit.clockTower) < 200)
    }

    /** The phone first hands over where it was a while ago; the answer waits for where it is. */
    @Test
    fun anOldPositionIsNotHere() = world(MapTestKit.Phone(MapTestKit.Gps())) {
        val gps = phone.gps!!
        answer("burayı ev olarak kaydet")
        hub.desk.forgetFix()
        for (old in listOf(40_000L, 110_000L)) {
            gps.at = MapTestKit.clockTower; gps.age = old
            val moved = CoroutineScope(kotlin.coroutines.coroutineContext).launch { delay(400); gps.go(LatLon(40.1130, 26.4180), System.currentTimeMillis(), 0.0, 0.0) }
            answer("beni eve götür")
            moved.join()
            assertTrue(hub.desk.state.value.route!!.meters > 1_000, "from $old ms ago: ${hub.desk.state.value.route!!.meters} m")
            hub.endDrive(); hub.desk.closeWay(); hub.desk.forgetFix()
        }
    }

    /** No new position at all (indoors): Rick says so and does not answer from where the user was. */
    @Test
    fun withoutANewPositionTheOldPlaceIsNotGiven() = world(MapTestKit.Phone(MapTestKit.Gps().apply { age = 3_600_000L })) {
        hub.desk.onFix(Fix(MapTestKit.clockTower, System.currentTimeMillis() - 3_600_000L, 6.0))
        val t = answer("neredeyim")
        assertTrue("bulamadı" in t, t)
        assertNull(hub.desk.state.value.fix)
        assertFalse(phone.gps!!.on)
    }

    @Test
    fun withoutThePermissionTheReasonIsSaid() = world(MapTestKit.Phone(MapTestKit.Gps(allowed = false, at = null))) {
        val t = answer("neredeyim")
        assertTrue("izin" in t || "izni" in t, t)
        assertEquals(1, phone.gps!!.asked)
        assertFalse(phone.gps.on)
    }

    @Test
    fun withoutTheFileThePhonesOwnMapIsStillUsed() = world(MapTestKit.Phone(MapTestKit.Gps(), installed = false)) {
        assertEquals(MapHub.NOT_INSTALLED, answer("neredeyim"))
        assertTrue(QuickCommand.Map in commands)
        c.send("Kızılay'a yol tarifi")
        withTimeout(5_000) { while (phone.executed.isEmpty()) delay(10) }
        assertTrue(phone.executed.any { it is QuickCommand.Device && it.action is DeviceAction.Navigate }, "${phone.executed}")
    }

    @Test
    fun aPcWithoutAPositionStillFindsPlaces() = world(MapTestKit.Phone(null, platform = io.github.ahmetdurmus1218.jarvis.core.models.Platform.DESKTOP)) {
        val t = answer("neredeyim")
        assertTrue("Bu cihazda konum yok" in t, t)
        val s = answer("haritada Eceabat'ı göster")
        assertTrue("Eceabat" in s, s)
        assertEquals("Eceabat", hub.desk.state.value.picked?.name)
    }
}
