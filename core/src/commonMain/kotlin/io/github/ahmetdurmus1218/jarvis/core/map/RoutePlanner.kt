package io.github.ahmetdurmus1218.jarvis.core.map

import io.github.ahmetdurmus1218.jarvis.core.map.RickMap.Section

/** What the user asked of the way. */
data class RouteWish(val by: Travel = Travel.CAR, val avoidTolls: Boolean = false, val others: Int = 2)

sealed interface RouteAnswer {
    /** Best first. */
    data class Found(val routes: List<Route>) : RouteAnswer
    data class None(val why: String) : RouteAnswer
}

internal object WayOrder {
    /** Nobody drives twenty kilometres more to save two minutes: a clearly shorter way that takes about as long comes first. */
    fun sensible(ways: List<Route>): List<Route> {
        val quick = ways.first()
        val short = ways.filter { it.seconds <= quick.seconds * 1.05 && it.seconds - quick.seconds <= 300 && it.meters <= quick.meters * 0.85 && (quick.toll || !it.toll) }
            .minByOrNull { it.meters } ?: return ways
        return listOf(short) + (ways - short)
    }
}

/** From here to there: finds the roads at both ends, searches, and writes the instructions. */
class RoutePlanner(private val map: RickMap) {
    private val roads = map.roads
    private val fast by lazy { CarRouter(map, Section.FAST_AT, Section.FAST) }
    private val free by lazy { CarRouter(map, Section.FREE_AT, Section.FREE) }
    private val slow by lazy { SlowRouter(roads) }
    private val maker = RouteMaker(roads)

    /** The way over all of [points] in order (start, stops, destination). [heading]: the way the car faces now, if known. */
    fun plan(points: List<LatLon>, wish: RouteWish = RouteWish(), heading: Double? = null, stop: () -> Boolean = { false }): RouteAnswer {
        require(points.size >= 2)
        for (p in points) if (!map.covers(p)) return RouteAnswer.None("Bu nokta haritanın dışında kalıyor.")
        if (points.size == 2) return leg(points[0], points[1], wish, heading, stop)
        val legs = ArrayList<Route>()
        for (i in 0 until points.size - 1) {
            when (val a = leg(points[i], points[i + 1], wish.copy(others = 0), if (i == 0) heading else null, stop)) {
                is RouteAnswer.None -> return a
                is RouteAnswer.Found -> legs += a.routes.first()
            }
        }
        return RouteAnswer.Found(listOf(joined(legs)))
    }

    private fun leg(from: LatLon, to: LatLon, wish: RouteWish, heading: Double?, stop: () -> Boolean): RouteAnswer {
        val straight = Geo.meters(from, to)
        if (wish.by == Travel.FOOT && straight > 60_000) return RouteAnswer.None("Yürüyüş için çok uzak (kuş uçuşu ${RoadWords.distance(straight)}). Araçla deneyin.")
        if (wish.by == Travel.BIKE && straight > 150_000) return RouteAnswer.None("Bisiklet için çok uzak (kuş uçuşu ${RoadWords.distance(straight)}). Araçla deneyin.")
        // Several spots at each end: the nearest road may be a dead island (a closed yard); the next one is tried.
        val a = roads.near(from, wish.by, 6, 8_000.0)
        val b = roads.near(to, wish.by, 6, 8_000.0)
        if (a.isEmpty()) return RouteAnswer.None("Başlangıç noktasının yakınında yol bulamadım.")
        if (b.isEmpty()) return RouteAnswer.None("Hedefin yakınında yol bulamadım.")
        for (sum in 0..a.size + b.size - 2) for (i in 0..sum) {
            val s = a.getOrNull(i) ?: continue
            val g = b.getOrNull(sum - i) ?: continue
            if (stop()) return RouteAnswer.None("Durduruldu.")
            if (sum > 4 && wish.by != Travel.CAR) return none(wish)
            val found = search(s, g, to, wish, heading, stop)
            if (found.isNotEmpty()) return RouteAnswer.Found(WayOrder.sensible(found.map { maker.make(it, s, g, from, to, wish.by) }))
        }
        return none(wish)
    }

    private fun none(w: RouteWish) = RouteAnswer.None(
        if (w.by == Travel.CAR) "Bu iki yer arasında araç yolu bulamadım." else "Bu iki yer arasında ${if (w.by == Travel.FOOT) "yürüyüş" else "bisiklet"} yolu bulamadım.",
    )

    private fun cost(e: Int, fwd: Boolean, by: Travel): Double {
        val at = roads.attr(e)
        return if (by == Travel.CAR) RoadCost.car(at, roads.length(e), fwd).toDouble() else RoadCost.slow(at, roads.length(e), by) * RoadCost.dislike(at, by)
    }

    private fun search(s: Roads.Spot, g: Roads.Spot, to: LatLon, wish: RouteWish, heading: Double?, stop: () -> Boolean): List<FoundWay> {
        val by = wish.by
        // Both ends on the same piece of road, and it may be driven that way.
        if (s.edge == g.edge) {
            val fwd = g.part >= s.part
            if (Attr.open(roads.attr(s.edge), fwd, by)) return listOf(FoundWay(intArrayOf(s.edge * 2 + (if (fwd) 0 else 1)), (cost(s.edge, fwd, by) * kotlin.math.abs(g.part - s.part)).toInt()))
        }
        val starts = ArrayList<Seed>(); val goals = ArrayList<Seed>()
        val sa = roads.attr(s.edge)
        for (fwd in listOf(true, false)) if (Attr.open(sa, fwd, by)) {
            val code = s.edge * 2 + (if (fwd) 0 else 1)
            val node = (if (by == Travel.CAR) roads.bansByArrival[code]?.node else null) ?: if (fwd) roads.b(s.edge) else roads.a(s.edge)
            var c = cost(s.edge, fwd, by) * (if (fwd) 1 - s.part else s.part)
            // Turning round on the spot costs time; the car goes on the way it faces when that is about as good.
            if (heading != null && by == Travel.CAR) {
                val sh = roads.shape(s.edge)
                val dir = Geo.bearing(LatLon.e6(sh[0], sh[1]), LatLon.e6(sh[sh.size - 2], sh[sh.size - 1])).let { if (fwd) it else (it + 180) % 360 }
                if (kotlin.math.abs(Geo.turn(heading, dir)) > 110) c += 900
            }
            starts += Seed(node, c.toInt(), code)
        }
        val ga = roads.attr(g.edge)
        for (fwd in listOf(true, false)) if (Attr.open(ga, fwd, by)) {
            val code = g.edge * 2 + (if (fwd) 0 else 1)
            val real = if (fwd) roads.a(g.edge) else roads.b(g.edge)
            val c = (cost(g.edge, fwd, by) * (if (fwd) g.part else 1 - g.part)).toInt()
            goals += Seed(real, c, code)
            if (by == Travel.CAR) roads.bansByNode[real]?.forEach { ban -> if (code !in ban.banned) goals += Seed(ban.node, c, code) }
        }
        if (by != Travel.CAR) return listOfNotNull(slow.way(starts, goals, to, by, stop))
        return (if (wish.avoidTolls) free else fast).ways(starts, goals, wish.others)
    }

    private fun joined(legs: List<Route>): Route {
        val line = ArrayList<Int>(); val along = ArrayList<Double>(); val clock = ArrayList<Double>(); val limits = ArrayList<Int>()
        val steps = ArrayList<RouteStep>()
        var m = 0.0; var s = 0.0
        for ((n, r) in legs.withIndex()) {
            line += r.line.toList(); along += r.along.map { it + m }; clock += r.clock.map { it + s }; limits += r.limits.toList()
            for (x in r.steps) {
                if (x.turn == Maneuver.START && n > 0) continue
                steps += x.copy(atMeters = x.atMeters + m, text = if (x.turn == Maneuver.ARRIVE && n < legs.size - 1) "${n + 1}. durağa vardınız" else x.text)
            }
            m += r.meters; s += r.seconds
        }
        return Route(
            legs[0].by, line.toIntArray(), along.toDoubleArray(), clock.toDoubleArray(), limits.toIntArray(), steps, legs.any { it.toll }, legs.any { it.ferry },
            legs.map { it.via }.filter { it.isNotEmpty() }.distinct().take(3).joinToString(", "), legs.first().from, legs.last().to,
        )
    }
}
