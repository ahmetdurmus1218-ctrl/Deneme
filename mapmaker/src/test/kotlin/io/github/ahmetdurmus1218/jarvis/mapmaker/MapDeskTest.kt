package io.github.ahmetdurmus1218.jarvis.mapmaker

import io.github.ahmetdurmus1218.jarvis.core.map.Fix
import io.github.ahmetdurmus1218.jarvis.core.map.Geo
import io.github.ahmetdurmus1218.jarvis.core.map.LatLon
import io.github.ahmetdurmus1218.jarvis.core.map.MapAsk
import io.github.ahmetdurmus1218.jarvis.core.map.MapDesk
import io.github.ahmetdurmus1218.jarvis.core.map.MapEnd
import io.github.ahmetdurmus1218.jarvis.core.map.PlaceKind
import io.github.ahmetdurmus1218.jarvis.core.map.RouteWish
import io.github.ahmetdurmus1218.jarvis.core.map.Saved
import io.github.ahmetdurmus1218.jarvis.core.map.SavedPlaces
import io.github.ahmetdurmus1218.jarvis.core.map.Travel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.yield
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The map as the user meets it: asked in the chat, searched, driven with. */
class MapDeskTest {
    private val said = ArrayList<String>()
    private var file: String? = null
    private fun CoroutineScope.desk(installed: Boolean = true) = MapDesk(this, { if (installed) CanakkaleMapTest.map.bytes else null }, SavedPlaces({ file }, { file = it }), Dispatchers.Unconfined) { said += it }.apply { reopen() }
    private val square = LatLon(40.1467, 26.4086)
    private suspend fun MapDesk.ask(s: String) = answer(MapAsk.parse(s) ?: error("not a map question: $s"))

    @Test
    fun withoutTheFileNothingBreaks() = runBlocking<Unit> {
        val d = desk(false)
        assertFalse(d.state.value.ready)
        assertNull(d.ask("haritayı aç")); assertTrue(d.search("çanakkale", null)!!.isEmpty())
        d.onFix(Fix(square, 0)); assertEquals("İşaretlenen yer", d.spotAt(square).name); assertFalse(d.beginDrive())
    }

    @Test
    fun aDamagedFileIsSaidAndNotOpened() = runBlocking<Unit> {
        val d = MapDesk(this, { io.github.ahmetdurmus1218.jarvis.core.map.FileMapBytes(java.io.File.createTempFile("bad", ".rickmap").apply { writeBytes(ByteArray(5_000) { 7 }); deleteOnExit() }) }, SavedPlaces({ null }, {}), Dispatchers.Unconfined)
        d.reopen()
        assertFalse(d.state.value.ready); assertNotNull(d.state.value.problem)
    }

    @Test
    fun questionsAreAnsweredInTurkish() = runBlocking<Unit> {
        val d = desk()
        assertTrue("Konumunuzu henüz bilmiyorum" in d.ask("neredeyim")!!.text)
        d.onFix(Fix(square, 0))
        d.ask("neredeyim")!!.text.let { println(it); assertTrue("Çanakkale" in it && ("desiniz" in it || "dasınız" in it), it) }
        d.ask("en yakın eczane nerede")!!.text.let { println(it); assertTrue(it.startsWith("En yakın eczane: ") && "metre" in it && "Nöbetçi" in it, it) }
        assertTrue(d.state.value.found.size >= 5)
        d.ask("en yakın hastaneye götür")!!.let { println(it.text); assertTrue("112" in it.text && it.drive); assertNotNull(d.state.value.route) }
        d.ask("Eceabat'a nasıl giderim")!!.text.let { println(it); assertTrue(it.startsWith("Eceabat: Araçla ") && "feribot" in it, it) }
        d.ask("yürüyerek Kepez'e nasıl giderim")!!.text.let { println(it); assertTrue("Yürüyerek" in it, it) }
        assertEquals(Travel.FOOT, d.state.value.wish.by)
        d.ask("Eceabat'tan Çanakkale'ye rota çiz")!!.let { println(it.text); assertTrue(it.text.startsWith("Eceabat – Çanakkale")); assertFalse(it.drive) }
        assertTrue("bulamadım" in d.ask("Zxqwvland'a nasıl giderim")!!.text)
        assertNull(d.ask("Güneş'ten Dünya'ya kaç km"), "that one is for the chat")
        assertNull(d.ask("ne kadar kaldı"), "nobody is driving")
        d.ask("haritada Eceabat'ı göster")!!.let { assertEquals("Eceabat", d.state.value.picked!!.name) }
    }

    @Test
    fun homeTheCarAndTheMarkAreFoundAgain() = runBlocking<Unit> {
        val d = desk()
        assertTrue("kayıtlı değil" in d.apply { onFix(Fix(square, 0)) }.ask("eve götür")!!.text)
        d.onFix(Fix(LatLon(40.1201, 26.4103), 0)); d.ask("burası evim")
        d.onFix(Fix(LatLon(40.1420, 26.4070), 1_000)); d.ask("arabayı buraya park ettim")
        d.onFix(Fix(square, 2_000))
        d.ask("beni eve götür")!!.let { println(it.text); assertTrue(it.drive && it.text.startsWith("Ev: Araçla ")) }
        assertTrue(Geo.meters(d.state.value.route!!.to, LatLon(40.1201, 26.4103)) < 100)
        d.ask("arabam nerede")!!.text.let { println(it); assertTrue("Yürüyerek" in it, it) }
        assertEquals("Ev", d.search("ev", null)!!.first().name)
        assertEquals(2, desk().state.value.saved.size, "still there after a restart")
    }

    @Test
    fun coordinatesCanBeTyped() = runBlocking<Unit> {
        val p = desk().search("40.1467, 26.4086", null)!!.single()
        assertTrue(Geo.meters(p.at, square) < 2)
    }

    /** A whole drive with a wrong turn: guided, a new way, and the arrival. */
    @Test
    fun aDriveWithAWrongTurnStillArrives() = runBlocking<Unit> {
        val d = desk()
        var t = 0L
        d.onFix(Fix(square, t))
        d.wayTo(MapEnd("Hedef", LatLon(40.1005, 26.4170))); d.planNow()
        assertTrue(d.beginDrive())
        fun step(p: LatLon, dir: Double) { t += 1_000; d.onFix(Fix(p, t, 6.0, 12.0, dir)) }
        var r = d.state.value.route!!
        var m = 0.0
        while (m < 1_200) { m += 12; step(r.at(m), Geo.bearing(r.at(m - 5), r.at(m + 5))) }
        assertTrue(d.ask("ne kadar kaldı")!!.text.endsWith("kaldı."))
        // The wrong turn: straight on into a side street.
        var p = r.at(m); val side = (Geo.bearing(r.at(m - 5), r.at(m + 5)) + 90) % 360
        repeat(14) { p = LatLon(p.lat + 12 * cos(side * PI / 180) / Geo.DEGREE_M, p.lon + 12 * sin(side * PI / 180) / (Geo.DEGREE_M * cos(p.lat * PI / 180))); step(p, side); yield() }
        assertTrue("Yeni rota hesaplandı." in said, said.toString())
        assertTrue(Geo.meters(d.state.value.route!!.from, p) < 200)
        r = d.state.value.route!!; m = 0.0
        var guard = 0
        while (d.state.value.guidance?.arrived != true && guard++ < 2_000) { if (d.state.value.route !== r) { r = d.state.value.route!!; m = 0.0 }; m += 12; step(r.at(m), Geo.bearing(r.at(m - 5), r.at(m + 5))); yield() }
        println(said.joinToString("\n"))
        assertTrue(said.last().startsWith("Hedefinize vardınız"))
        assertEquals(1, said.count { it.startsWith("Hedefinize vardınız") })
        d.mute(true); d.endDrive(); assertFalse(d.state.value.driving)
    }

    @Test
    fun changingTheWishPlansAgain() = runBlocking<Unit> {
        val d = desk()
        d.onFix(Fix(square, 0)); d.wayTo(MapEnd("Hedef", LatLon(40.1005, 26.4170))); d.planNow()
        val car = d.state.value.route!!.seconds
        d.setWish(RouteWish(Travel.FOOT)); d.planNow()
        assertTrue(d.state.value.route!!.seconds > car * 3)
        d.setEnds(listOf(MapEnd("A", LatLon(40.1005, 26.4170)), MapEnd("Seçin", null))); assertNotNull(d.planNow()); assertTrue(d.state.value.missing)
        d.closeWay(); assertNull(d.state.value.route)
        assertEquals(PlaceKind.PHARMACY, d.nearest(PlaceKind.PHARMACY, square).first().first.kind)
    }
}
