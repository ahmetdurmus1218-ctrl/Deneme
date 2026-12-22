package io.github.ahmetdurmus1218.jarvis.core.map

import kotlin.math.abs
import kotlin.math.max

/** One reading of the phone's own positioning (GPS). */
data class Fix(val at: LatLon, val timeMs: Long, val accuracy: Double = 10.0, val speed: Double? = null, val bearing: Double? = null)

/** What the driving screen shows. */
data class Guidance(
    /** The position on the way (or the raw one when off it). */
    val at: LatLon, val bearing: Double,
    val done: Double, val metersLeft: Double, val secondsLeft: Double,
    val next: RouteStep?, val metersToNext: Double, val after: RouteStep?,
    val limit: Int, val kmh: Int,
    val offRoute: Boolean, val arrived: Boolean,
    /** To be said now, or null. */
    val say: String? = null,
)

/**
 * Follows one [route] from the positions of the phone: where on it the user is, when to speak, when they left it
 * and when they arrived. It holds no clock and asks nothing of the platform, so whole drives are tested on paper.
 */
class Navigator(val route: Route) {
    private companion object { val LOW = setOf("Sağa", "Sola", "Hafif", "Keskin", "Sağdan", "Soldan", "Dönel", "Feribota", "Feribottan", "Merdivenlerden", "Merdivene", "Düz", "Otoyola", "Yola", "Çıkıştan") }

    private var done = 0.0
    private var segment = 0
    private var offCount = 0
    private val said = HashSet<Pair<Int, Int>>()
    private var arrived = false
    private var last: Fix? = null
    private var bearing = if (route.points > 1) Geo.bearing(route.point(0), route.at(20.0)) else 0.0
    private var kmh = 0.0

    fun update(fix: Fix): Guidance {
        val before = last
        val moved = if (before != null) Geo.meters(before.at, fix.at) else 0.0
        val dt = if (before != null) (fix.timeMs - before.timeMs) / 1000.0 else 0.0
        val v = fix.speed ?: if (dt > 0.2) moved / dt else 0.0
        kmh = if (before == null) v * 3.6 else kmh * 0.4 + v * 3.6 * 0.6
        last = fix

        val hit = locate(fix, v, dt)
        val tolerance = max(35.0, minOf(fix.accuracy, 60.0) * 1.3) + if (route.by == Travel.CAR) 8 else 0
        val wrongWay = v > 4 && fix.bearing != null && hit != null && hit.off < tolerance && abs(Geo.turn(headingAt(hit.done), fix.bearing)) > 130
        // Very inaccurate readings say nothing about having left the way.
        val off = hit == null || hit.off > tolerance || wrongWay
        if (off && fix.accuracy < 80) offCount++ else if (!off) offCount = 0
        if (!off && hit != null) { done = max(hit.done, done - 60); segment = hit.segment }
        bearing = when {
            !off -> headingAt(done)
            fix.bearing != null && v > 1 -> fix.bearing
            else -> bearing
        }
        val left = (route.meters - done).coerceAtLeast(0.0)
        if (!off && left < (if (route.by == Travel.CAR) 30.0 else 18.0)) arrived = true
        // The last road may stop short of the door: near the pin counts too, once most of the way is done.
        if (Geo.meters(fix.at, route.to) < 20 && done > route.meters * 0.8) arrived = true
        val nextAt = route.steps.indexOfFirst { it.turn != Maneuver.START && it.atMeters > done + 3 }
        val next = route.steps.getOrNull(nextAt)
        val toNext = next?.let { it.atMeters - done } ?: 0.0
        val offRoute = offCount >= if (route.by == Travel.CAR) 3 else 4
        return Guidance(
            at = if (off) fix.at else route.at(done), bearing = bearing, done = done, metersLeft = left,
            secondsLeft = (route.seconds - route.secondsAt(done)).coerceAtLeast(0.0),
            next = next, metersToNext = toNext, after = route.steps.getOrNull(nextAt + 1)?.takeIf { nextAt >= 0 },
            limit = route.limits.getOrElse(segment) { 0 }, kmh = kmh.toInt(), offRoute = offRoute && !arrived, arrived = arrived,
            say = if (offRoute && !arrived) null else speak(nextAt, next, toNext),
        )
    }

    private class Hit(val done: Double, val off: Double, val segment: Int)

    /** The place on the way nearest the reading, looking a little back and as far ahead as the time allows. */
    private fun locate(fix: Fix, v: Double, dt: Double): Hit? {
        val ahead = if (last == null || dt <= 0) 300.0 else max(200.0, max(v, 14.0) * dt * 2.5 + 120)
        val near = scan(fix, done - 80, done + ahead)
        if (near != null && near.off < 45) return near
        // Lost for a while (a tunnel): anywhere further on, if it fits clearly.
        val any = scan(fix, done, route.meters)
        return if (any != null && any.off < 30) any else near
    }

    private fun scan(fix: Fix, from: Double, to: Double): Hit? {
        var i = segment
        while (i > 0 && route.along[i] > from) i--
        var best: Hit? = null
        var bestScore = Double.MAX_VALUE
        while (i < route.points - 1 && route.along[i] <= to) {
            val h = SegmentHit.of(fix.at, route.line[i * 2], route.line[i * 2 + 1], route.line[i * 2 + 2], route.line[i * 2 + 3])
            val at = route.along[i] + (route.along[i + 1] - route.along[i]) * h.part
            // Where the way crosses or doubles itself, the piece that continues the drive wins.
            var score = h.meters + abs(at - done) * 0.02
            if (fix.bearing != null && (fix.speed ?: 0.0) > 3) score += abs(Geo.turn(headingOf(i), fix.bearing)) * 0.15
            if (score < bestScore) { bestScore = score; best = Hit(at, h.meters, i) }
            i++
        }
        return best
    }

    private fun headingOf(i: Int) = Geo.bearing(route.point(i), route.point(i + 1))
    private fun headingAt(m: Double) = Geo.bearing(route.at(m - 6), route.at(m + 12))

    private fun speak(index: Int, next: RouteStep?, meters: Double): String? {
        if (said.add(-1 to 0)) {
            val first = route.steps.first()
            return first.text + "." + (if (next != null && meters > 60 && next.turn != Maneuver.ARRIVE) " ${RoadWords.spokenDistance(meters)} sonra ${soft(next.text)}." else "")
        }
        if (arrived) return if (said.add(-2 to 0)) route.steps.last().text + "." else null
        if (next == null) return null
        val v = max(kmh / 3.6, if (route.by == Travel.CAR) 6.0 else 1.2)
        val levels = if (route.by == Travel.CAR) listOf(v * 5 + 12 to 0, max(v * 16, 180.0) to 1, max(v * 50, 700.0) to 2) else listOf(14.0 to 0, 70.0 to 1)
        for ((within, level) in levels) {
            if (meters > within) continue
            if (level to index in said.map { it.second to it.first }) return null
            // The early word shortly before the main one would only say the same again.
            if (level == 2 && meters < levels[1].first * 1.7) return null
            // A nearer word makes the farther ones pointless.
            for (l in level..2) said += index to l
            val then = route.steps.getOrNull(index + 1)?.takeIf { it.turn != Maneuver.ARRIVE && it.atMeters - next.atMeters < (if (route.by == Travel.CAR) 90 else 30) }
            val more = if (then != null && level <= 1) ", ardından ${soft(then.text)}" else ""
            if (next.turn == Maneuver.ARRIVE) return if (level == 1) "Hedefinize ${RoadWords.spokenDistance(meters)} kaldı." else null
            return if (level == 0) "Şimdi ${soft(next.text)}$more." else "${RoadWords.spokenDistance(meters)} sonra ${soft(next.text)}$more."
        }
        return null
    }

    /** Small first letter after "200 metre sonra", but never of a name ("İzmir yönü"). */
    private fun soft(s: String) = if (s.substringBefore(' ') in LOW) io.github.ahmetdurmus1218.jarvis.core.text.Turkish.lowercase(s.take(1)) + s.drop(1) else s
}
