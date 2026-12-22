package io.github.ahmetdurmus1218.jarvis.mapmaker

import io.github.ahmetdurmus1218.jarvis.core.map.Attr
import io.github.ahmetdurmus1218.jarvis.core.map.CostHeap
import io.github.ahmetdurmus1218.jarvis.core.map.FileMapBytes
import io.github.ahmetdurmus1218.jarvis.core.map.Fix
import io.github.ahmetdurmus1218.jarvis.core.map.Geo
import io.github.ahmetdurmus1218.jarvis.core.map.LatLon
import io.github.ahmetdurmus1218.jarvis.core.map.Maneuver
import io.github.ahmetdurmus1218.jarvis.core.map.Navigator
import io.github.ahmetdurmus1218.jarvis.core.map.PlaceKind
import io.github.ahmetdurmus1218.jarvis.core.map.RickMap
import io.github.ahmetdurmus1218.jarvis.core.map.RoadClass
import io.github.ahmetdurmus1218.jarvis.core.map.RoadCost
import io.github.ahmetdurmus1218.jarvis.core.map.Route
import io.github.ahmetdurmus1218.jarvis.core.map.RouteAnswer
import io.github.ahmetdurmus1218.jarvis.core.map.RoutePlanner
import io.github.ahmetdurmus1218.jarvis.core.map.RouteWish
import io.github.ahmetdurmus1218.jarvis.core.map.Travel
import java.io.File
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.cos
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The whole chain on real OpenStreetMap data: Çanakkale and the strait (D146). */
class CanakkaleMapTest {
    companion object {
        private fun resource(n: String) = File(CanakkaleMapTest::class.java.getResource("/map/$n")!!.toURI())
        fun build(out: File) = MapMaker.make(resource("canakkale.osm.pbf"), resource("canakkale-water.shp"), out, "2026-12-21")
        private val file = File.createTempFile("canakkale", ".rickmap").apply { deleteOnExit(); build(this) }
        val map = RickMap(FileMapBytes(file))
        private val planner = RoutePlanner(map)
        /** The clock tower square and the two shores. */
        val center = LatLon(40.14627, 26.40289)
        val eceabat = LatLon(40.18521, 26.35910)
        fun way(a: LatLon, b: LatLon, w: RouteWish = RouteWish(others = 0)): Route = assertIs<RouteAnswer.Found>(planner.plan(listOf(a, b), w)).routes.first()
    }

    @Test
    fun theFileSaysWhatItIs() {
        assertEquals("2026-12-21", map.date)
        assertTrue(map.covers(center))
        assertFalse(map.covers(LatLon(41.0, 29.0)))
    }

    @Test
    fun theSameDataGivesTheSameFile() {
        fun sha(f: File) = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).toList()
        val again = File.createTempFile("canakkale", "2.rickmap").apply { deleteOnExit(); build(this) }
        assertEquals(sha(file), sha(again))
    }

    /** The shortcuts must give exactly what a plain search over every road gives. */
    @Test
    fun theFastSearchFindsTheTrueBestWay() {
        val r = map.roads
        val random = Random(4)
        var compared = 0
        // The middle of a road piece: at a junction it is open which of the roads is meant.
        fun spot(): io.github.ahmetdurmus1218.jarvis.core.map.Roads.Spot? {
            val e = random.nextInt(r.edgeCount); val s = r.shape(e); val i = s.size / 4 * 2
            val p = if (s.size == 4) LatLon((s[0] + s[2]) / 2e6, (s[1] + s[3]) / 2e6) else LatLon.e6(s[i], s[i + 1])
            return r.near(p, Travel.CAR, 2).let { n -> n.firstOrNull()?.takeIf { it.edge == e && it.part in 0.05..0.95 && (n.size < 2 || n[1].meters > 2) } }
        }
        repeat(1_500) {
            if (compared == 150) return@repeat
            val s = spot(); val g = spot()
            if (s == null || g == null || s.edge == g.edge) return@repeat
            val slow = plain(s.edge, s.part, g.edge, g.part)
            val answer = planner.plan(listOf(s.at, g.at), RouteWish(others = 0))
            if (slow == null) return@repeat
            val fast = assertIs<RouteAnswer.Found>(answer).routes.first()
            assertTrue(abs(fast.seconds * 10 - slow) <= 3 + fast.codes.size, "${s.at} → ${g.at}: ${fast.seconds * 10} and $slow")
            compared++
        }
        assertTrue(compared > 90, "$compared compared")
    }

    private fun randomSpot(r: Random): LatLon { val n = r.nextInt(map.roads.nodeCount); return map.roads.node(n) }

    /** Dijkstra over pieces of road (not junctions), so every turn restriction is looked up directly. */
    private fun plain(e0: Int, p0: Double, e1: Int, p1: Double): Int? {
        val r = map.roads
        val bans = r.bans.associateBy { it.arrive }
        val cost = HashMap<Int, Int>(); val heap = CostHeap()
        fun full(c: Int) = RoadCost.car(r.attr(c ushr 1), r.length(c ushr 1), c and 1 == 0)
        fun open(c: Int) = Attr.open(r.attr(c ushr 1), c and 1 == 0, Travel.CAR)
        for (c in listOf(e0 * 2, e0 * 2 + 1)) if (open(c)) { val x = (full(c) * (if (c and 1 == 0) 1 - p0 else p0)).toInt(); cost[c] = x; heap.add(x, c) }
        var best: Int? = null
        while (heap.size > 0) {
            val x = heap.topCost; val c = heap.take()
            if (x > cost.getValue(c)) continue
            if (best != null && x >= best) return best
            val n = if (c and 1 == 0) r.b(c ushr 1) else r.a(c ushr 1)
            r.around(n) { e ->
                for (o in listOf(e * 2, e * 2 + 1)) {
                    if ((if (o and 1 == 0) r.a(e) else r.b(e)) != n || !open(o) || bans[c]?.banned?.contains(o) == true) continue
                    if (e == e1) { val t = x + (full(o) * (if (o and 1 == 0) p1 else 1 - p1)).toInt(); if (best == null || t < best!!) best = t }
                    val y = x + full(o)
                    if (y < (cost[o] ?: Int.MAX_VALUE)) { cost[o] = y; heap.add(y, o) }
                }
            }
        }
        return best
    }

    @Test
    fun noWayDrivesAgainstTheTrafficOrIgnoresAForbiddenTurn() {
        val random = Random(9)
        val r = map.roads
        val bans = r.bans.associateBy { it.arrive }
        assertTrue(bans.size > 20)
        var turns = 0
        repeat(150) {
            val way = (planner.plan(listOf(randomSpot(random), randomSpot(random)), RouteWish(others = 2)) as? RouteAnswer.Found)?.routes.orEmpty()
            for (x in way) for (i in x.codes.indices) {
                val c = x.codes[i]
                assertTrue(Attr.open(r.attr(c ushr 1), c and 1 == 0, Travel.CAR), "piece $c is closed that way")
                if (i > 0) {
                    val p = x.codes[i - 1]
                    assertEquals(if (p and 1 == 0) r.b(p ushr 1) else r.a(p ushr 1), if (c and 1 == 0) r.a(c ushr 1) else r.b(c ushr 1), "the pieces follow each other")
                    assertFalse(bans[p]?.banned?.contains(c) == true, "forbidden turn")
                    turns++
                }
            }
        }
        assertTrue(turns > 3_000)
    }

    @Test
    fun acrossTheStraitTheFerryIsTakenAndSaidSo() {
        val w = way(eceabat, center)
        assertTrue(w.ferry)
        assertTrue(w.steps.any { it.turn == Maneuver.FERRY && it.text.startsWith("Feribota binin") })
        assertTrue(w.meters in 5_000.0..9_000.0, "${w.meters}")
        assertEquals(Maneuver.START, w.steps.first().turn); assertEquals(Maneuver.ARRIVE, w.steps.last().turn)
        assertTrue(w.steps.zipWithNext().all { (a, b) -> a.atMeters <= b.atMeters })
        assertTrue(Geo.meters(w.point(w.points - 1), center) < 60)
    }

    @Test
    fun tollRoadsAreLeftOutWhenAsked() {
        // From the motorway bridge's north side to the south: the bridge is a toll road, the ferry is not.
        val north = LatLon(40.4065, 26.6700); val south = LatLon(40.3760, 26.7100)
        val any = way(north, south); val free = way(north, south, RouteWish(avoidTolls = true, others = 0))
        assertFalse(free.toll)
        assertTrue(any.seconds <= free.seconds + 1)
        for (c in free.codes) assertEquals(0, map.roads.attr(c ushr 1) and Attr.TOLL)
    }

    @Test
    fun onFootTheWayIsShortAndUsesNoMotorway() {
        val castle = LatLon(40.1400, 26.4150)
        val w = way(center, castle, RouteWish(Travel.FOOT))
        assertTrue(w.meters < Geo.meters(center, castle) * 1.6)
        assertTrue(w.seconds / 60 in 12.0..30.0, "${w.seconds / 60} min")
        assertTrue(w.codes.none { Attr.roadClass(map.roads.attr(it ushr 1)) == RoadClass.MOTORWAY })
        assertIs<RouteAnswer.None>(planner.plan(listOf(LatLon(40.05, 26.40), LatLon(39.0, 26.7)), RouteWish(Travel.FOOT)))
    }

    @Test
    fun otherWaysAreReallyDifferentAndNotMuchLonger() {
        val all = assertIs<RouteAnswer.Found>(planner.plan(listOf(LatLon(40.1005, 26.4170), LatLon(40.1560, 26.4120)), RouteWish(others = 2))).routes
        assertTrue(all.size >= 2, "${all.size}")
        for (x in all.drop(1)) {
            assertTrue(x.seconds <= all[0].seconds * 1.31 && x.seconds >= all[0].seconds * 0.999)
            assertTrue(x.codes.toSet() != all[0].codes.toSet())
        }
    }

    @Test
    fun aStopOnTheWayIsVisited() {
        val stop = LatLon(40.1201, 26.4103)
        val w = assertIs<RouteAnswer.Found>(planner.plan(listOf(center, stop, LatLon(40.1005, 26.4170)))).routes.single()
        assertTrue(w.steps.any { it.text == "1. durağa vardınız" })
        assertTrue((0 until w.points).any { Geo.meters(w.point(it), stop) < 60 })
        assertEquals(1, w.steps.count { it.turn == Maneuver.START })
    }

    // ---- places ----

    @Test
    fun placesAreFoundTheWayPeopleTypeThem() {
        fun first(s: String, near: LatLon? = center) = map.places.find(s, near).firstOrNull() ?: error("nothing for $s")
        assertEquals("Çanakkale", first("çanakkale").name)
        assertEquals("Çanakkale", first("CANAKKALE").name)
        assertEquals("Eceabat", first("eceabat").name)
        assertEquals("Atatürk Caddesi", first("ataturk cad").name)
        assertEquals("Demircioğlu Caddesi", first("demircioglu cd.").name)
        assertEquals("Demircioğlu Caddesi", first("demircoğlu caddesi").name, "one slip of the finger")
        assertTrue("Devlet Hastanesi" in first("çanakkale devlet hastanesi").name)
        assertEquals("1915 Çanakkale Köprüsü", first("1915 çanakkale köprüsü").name)
        assertEquals("Eceabat", first("atatürk caddesi eceabat").area.substringBefore(","), "the district decides")
        assertTrue(first("demir").name.startsWith("Demir"), "while typing")
        assertTrue(map.places.find("qqqqzz", center).isEmpty())
        assertTrue(map.places.find("", center).isEmpty())
    }

    @Test
    fun theNearestAreReallyTheNearest() {
        for (k in listOf(PlaceKind.PHARMACY, PlaceKind.HOSPITAL, PlaceKind.FUEL, PlaceKind.MOSQUE)) {
            val got = map.places.nearest(k, center, 5)
            assertTrue(got.isNotEmpty(), "$k")
            val all = (0 until map.places.count).map { map.places[it] }.filter { it.kind == k }.map { Geo.meters(center, it.at) }.sorted()
            got.forEachIndexed { i, (p, d) -> assertEquals(all[i], d, all[i] * 0.01 + 1, "$k $i ${p.name}") }
        }
        assertEquals(PlaceKind.PHARMACY, map.places.find("en yakın eczaneler".substringAfter("yakın "), center).first().kind)
    }

    @Test
    fun aSpotIsNamed() {
        val s = map.places.whereIs(LatLon(40.1467, 26.4086))
        assertTrue(s.street in listOf("Demircioğlu Caddesi", "Atatürk Caddesi"), s.text)
        assertTrue(s.text.isNotEmpty())
    }

    // ---- driving ----

    /** Drives along [w] at [kmh], with [noise] metres of error, and collects what is said. */
    private fun drive(w: Route, kmh: Double, noise: Double, seed: Int = 1, to: Double = w.meters): Triple<List<Pair<Double, String>>, Navigator, Boolean> {
        val nav = Navigator(w); val r = Random(seed)
        val said = ArrayList<Pair<Double, String>>()
        var m = 0.0; var t = 0L; var off = false; var arrived = false
        while (m < to) {
            val p = w.at(m)
            fun err() = (r.nextDouble() + r.nextDouble() - 1) * noise
            val q = LatLon(p.lat + err() / Geo.DEGREE_M, p.lon + err() / (Geo.DEGREE_M * cos(p.lat * Math.PI / 180)))
            val g = nav.update(Fix(q, t, noise.coerceAtLeast(4.0), kmh / 3.6, Geo.bearing(w.at(m - 5), w.at(m + 5))))
            g.say?.let { said += m to it }
            assertTrue(abs(g.done - m) < 60 + noise, "at $m the guide thinks ${g.done}")
            off = off || g.offRoute; arrived = arrived || g.arrived
            if (arrived) break
            m += kmh / 3.6; t += 1_000
        }
        assertEquals(to == w.meters, arrived)
        return Triple(said, nav, off)
    }

    @Test
    fun aDriveIsGuidedFromTheFirstWordToTheArrival() {
        val w = way(LatLon(40.1005, 26.4170), LatLon(40.1560, 26.4120))
        for (noise in listOf(0.0, 12.0, 20.0)) {
            val (said, _, off) = drive(w, 45.0, noise)
            assertFalse(off, "never off the way at noise $noise")
            assertTrue("ilerleyin" in said.first().second)
            assertTrue(said.last().second.startsWith("Hedefinize vardınız"), said.last().second)
            // Every turn is announced before it and again right at it, and nothing is said twice.
            for (s in w.steps.filter { it.turn !in listOf(Maneuver.START, Maneuver.ARRIVE) }) {
                assertTrue(said.any { (m, x) -> s.text.drop(1) in x && m <= s.atMeters && s.atMeters - m < 1_200 }, "not announced: ${s.text}")
            }
            for ((x, y) in said.zipWithNext()) assertTrue(x.second != y.second, "said twice: ${x.second}")
        }
    }

    @Test
    fun leavingTheWayIsNoticedQuicklyAndANewOneStartsThere() {
        val w = way(LatLon(40.1005, 26.4170), LatLon(40.1560, 26.4120))
        val (_, nav, _) = drive(w, 40.0, 5.0, to = w.meters * 0.4)
        // Then straight away from the road, at a right angle.
        var p = w.at(w.meters * 0.4); val dir = (Geo.bearing(p, w.at(w.meters * 0.4 + 20)) + 90) * Math.PI / 180
        var noticed = -1
        for (i in 1..20) {
            p = LatLon(p.lat + 11 * cos(dir) / Geo.DEGREE_M, p.lon + 11 * kotlin.math.sin(dir) / (Geo.DEGREE_M * cos(p.lat * Math.PI / 180)))
            if (nav.update(Fix(p, 1_000_000L + i * 1_000, 5.0, 11.0, dir * 180 / Math.PI)).offRoute) { noticed = i; break }
        }
        assertTrue(noticed in 1..10, "noticed after $noticed s")
        assertIs<RouteAnswer.Found>(planner.plan(listOf(p, w.to), RouteWish(others = 0), heading = 90.0))
    }

    @Test
    fun theLimitAndTheTimeLeftAreShown() {
        val w = way(LatLon(40.1005, 26.4170), LatLon(40.1560, 26.4120))
        val nav = Navigator(w)
        val g0 = nav.update(Fix(w.at(0.0), 0, 5.0, 10.0, null))
        assertEquals(w.seconds, g0.secondsLeft, w.seconds * 0.05)
        assertNotNull(g0.next)
        var m = 0.0; var t = 0L; var last = g0
        while (m < w.meters / 2) { m += 12; t += 1_000; last = nav.update(Fix(w.at(m), t, 5.0, 12.0, null)) }
        assertTrue(last.secondsLeft < g0.secondsLeft * 0.7)
        assertTrue(last.metersLeft in w.meters * 0.45..w.meters * 0.55)
        assertTrue(last.kmh in 40..46)
    }
}
