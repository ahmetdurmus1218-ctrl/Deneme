package io.github.ahmetdurmus1218.jarvis.core.map

import kotlin.math.abs
import kotlin.math.roundToInt

enum class Maneuver(val arrow: String) {
    START("⬆"), STRAIGHT("⬆"), KEEP_RIGHT("↗"), KEEP_LEFT("↖"), SLIGHT_RIGHT("↗"), SLIGHT_LEFT("↖"), RIGHT("➡"), LEFT("⬅"),
    SHARP_RIGHT("↘"), SHARP_LEFT("↙"), U_TURN("↩"), ROUNDABOUT("⟳"), EXIT("↗"), MERGE("⬆"), FERRY("⛴"), STEPS("🪜"), ARRIVE("🏁"),
}

/** One instruction: what to do [atMeters] from the start of the way. [exit]: which exit of a roundabout. */
data class RouteStep(val turn: Maneuver, val atMeters: Double, val road: RoadLabel, val text: String, val at: LatLon, val exit: Int = 0)

/** A way that can be drawn and followed. */
class Route(
    val by: Travel,
    /** lat, lon, lat, lon … in millionths of a degree. */
    val line: IntArray,
    /** Metres from the start at each point of [line]. */
    val along: DoubleArray,
    /** Seconds from the start at each point of [line]. */
    val clock: DoubleArray,
    /** The signposted speed limit on the piece that starts at each point; 0 unknown. */
    val limits: IntArray,
    val steps: List<RouteStep>,
    val toll: Boolean,
    val ferry: Boolean,
    /** The road names that make up most of the way ("O-4, D100"). */
    val via: String,
    val from: LatLon,
    val to: LatLon,
    /** The road pieces, as [FoundWay.codes]. */
    val codes: IntArray = IntArray(0),
) {
    val meters: Double get() = along.last()
    val seconds: Double get() = clock.last()
    val points: Int get() = line.size / 2
    fun point(i: Int) = LatLon.e6(line[i * 2], line[i * 2 + 1])

    /** The position [m] metres from the start. */
    fun at(m: Double): LatLon {
        if (m <= 0) return point(0)
        if (m >= meters) return point(points - 1)
        var lo = 0; var hi = points - 1
        while (hi - lo > 1) { val k = (lo + hi) / 2; if (along[k] <= m) lo = k else hi = k }
        val t = if (along[hi] == along[lo]) 0.0 else (m - along[lo]) / (along[hi] - along[lo])
        return LatLon((line[lo * 2] + (line[hi * 2] - line[lo * 2]) * t) / 1e6, (line[lo * 2 + 1] + (line[hi * 2 + 1] - line[lo * 2 + 1]) * t) / 1e6)
    }

    fun secondsAt(m: Double): Double {
        var lo = 0; var hi = points - 1
        if (m <= 0) return 0.0
        if (m >= meters) return seconds
        while (hi - lo > 1) { val k = (lo + hi) / 2; if (along[k] <= m) lo = k else hi = k }
        val t = if (along[hi] == along[lo]) 0.0 else (m - along[lo]) / (along[hi] - along[lo])
        return clock[lo] + (clock[hi] - clock[lo]) * t
    }
}

/** Turns the found road pieces into a line and Turkish instructions. */
internal class RouteMaker(private val roads: Roads) {

    private class Piece(val code: Int, val attr: Int, val label: RoadLabel, val line: IntArray, val meters: Double, val seconds: Double)

    fun make(way: FoundWay, start: Roads.Spot, goal: Roads.Spot, from: LatLon, to: LatLon, by: Travel): Route {
        val codes = way.codes
        val pieces = ArrayList<Piece>()
        for ((i, code) in codes.withIndex()) {
            val e = code ushr 1
            val fwd = code and 1 == 0
            var s = roads.shape(e)
            if (!fwd) s = turned(s)
            val whole = roads.length(e) / 10.0
            var a = 0.0; var b = 1.0
            if (i == 0) a = if (fwd) start.part else 1 - start.part
            if (i == codes.size - 1) b = if (fwd) goal.part else 1 - goal.part
            if (b < a) b = a
            val cut = if (a > 0 || b < 1) cut(s, a, b) else s
            val at = roads.attr(e)
            val full = (if (by == Travel.CAR) RoadCost.car(at, roads.length(e), fwd) else RoadCost.slow(at, roads.length(e), by)) / 10.0
            pieces += Piece(code, at, roads.label(e), cut, whole * (b - a), full * (b - a))
        }
        val line = ArrayList<Int>(); val along = ArrayList<Double>(); val clock = ArrayList<Double>(); val limits = ArrayList<Int>()
        val startsAt = DoubleArray(pieces.size + 1)
        var m = 0.0; var sec = 0.0
        for ((i, p) in pieces.withIndex()) {
            startsAt[i] = m
            val n = p.line.size / 2
            val parts = DoubleArray(n)
            for (k in 1 until n) parts[k] = parts[k - 1] + Geo.shortMeters(p.line[k * 2 - 2], p.line[k * 2 - 1], p.line[k * 2], p.line[k * 2 + 1])
            val len = parts[n - 1]
            for (k in 0 until n) {
                if (k == 0 && line.isNotEmpty()) { limits[limits.size - 1] = Attr.limit(p.attr); continue }
                line += p.line[k * 2]; line += p.line[k * 2 + 1]
                val t = if (len == 0.0) (if (k == 0) 0.0 else 1.0) else parts[k] / len
                along += m + p.meters * t; clock += sec + p.seconds * t; limits += Attr.limit(p.attr)
            }
            m += p.meters; sec += p.seconds
        }
        startsAt[pieces.size] = m
        val dest = LatLon.e6(line[line.size - 2], line[line.size - 1])
        val lengths = HashMap<String, Double>()
        for (p in pieces) if (Attr.roadClass(p.attr) != RoadClass.FERRY) (p.label.ref.substringBefore(';').ifEmpty { p.label.name }).takeIf { it.isNotEmpty() }?.let { lengths[it] = (lengths[it] ?: 0.0) + p.meters }
        val via = lengths.entries.filter { it.value > m * 0.12 }.sortedByDescending { it.value }.take(3).joinToString(", ") { it.key }
        return Route(
            by, line.toIntArray(), along.toDoubleArray(), clock.toDoubleArray(), limits.toIntArray(),
            steps(pieces, startsAt, to, dest, by),
            toll = by == Travel.CAR && pieces.any { it.attr and Attr.TOLL != 0 }, ferry = pieces.any { Attr.roadClass(it.attr) == RoadClass.FERRY },
            via = via, from = from, to = to, codes = codes,
        )
    }

    private fun turned(s: IntArray): IntArray { val n = s.size / 2; return IntArray(s.size) { s[(n - 1 - it / 2) * 2 + (it and 1)] } }

    private fun cut(s: IntArray, a: Double, b: Double): IntArray {
        val n = s.size / 2
        val run = DoubleArray(n)
        for (k in 1 until n) run[k] = run[k - 1] + Geo.shortMeters(s[k * 2 - 2], s[k * 2 - 1], s[k * 2], s[k * 2 + 1])
        val from = run[n - 1] * a; val to = run[n - 1] * b
        val out = ArrayList<Int>()
        fun put(at: Double) {
            var k = 1
            while (k < n - 1 && run[k] < at) k++
            val d = run[k] - run[k - 1]
            val t = if (d == 0.0) 0.0 else ((at - run[k - 1]) / d).coerceIn(0.0, 1.0)
            out += (s[k * 2 - 2] + (s[k * 2] - s[k * 2 - 2]) * t).roundToInt(); out += (s[k * 2 - 1] + (s[k * 2 + 1] - s[k * 2 - 1]) * t).roundToInt()
        }
        put(from)
        for (k in 1 until n - 1) if (run[k] > from && run[k] < to) { out += s[k * 2]; out += s[k * 2 + 1] }
        put(to)
        return out.toIntArray()
    }

    /** The direction at the start ([atEnd] false) or the end of a line, taken over [over] metres so a tiny bend does not decide. */
    private fun heading(s: IntArray, atEnd: Boolean, over: Double = 18.0): Double {
        val n = s.size / 2
        val i0 = if (atEnd) n - 1 else 0
        val step = if (atEnd) -1 else 1
        var k = i0; var run = 0.0
        while (k + step in 0 until n && run < over) { run += Geo.shortMeters(s[k * 2], s[k * 2 + 1], s[(k + step) * 2], s[(k + step) * 2 + 1]); k += step }
        val a = LatLon.e6(s[i0 * 2], s[i0 * 2 + 1]); val b = LatLon.e6(s[k * 2], s[k * 2 + 1])
        return if (atEnd) Geo.bearing(b, a) else Geo.bearing(a, b)
    }

    private fun endNode(code: Int) = if (code and 1 == 0) roads.b(code ushr 1) else roads.a(code ushr 1)

    /** Other ways out of the junction: their direction and attributes. */
    private fun exits(node: Int, except1: Int, except2: Int, by: Travel): List<Pair<Double, Int>> {
        val out = ArrayList<Pair<Double, Int>>()
        roads.around(node) { e ->
            if (e != except1 ushr 1 && e != except2 ushr 1) {
                val at = roads.attr(e)
                val s = roads.shape(e)
                if (roads.a(e) == node && Attr.open(at, true, by)) out += heading(s, false) to at
                if (roads.b(e) == node && Attr.open(at, false, by)) out += heading(turned(s), false) to at
            }
        }
        return out
    }

    /** [first]: the piece where the instruction applies; [piece]: the one it leads onto (they differ in a roundabout). */
    private class Raw(val turn: Maneuver, val piece: Int, val angle: Double, val exit: Int = 0, val first: Int = piece)

    private fun steps(p: List<Piece>, startsAt: DoubleArray, to: LatLon, dest: LatLon, by: Travel): List<RouteStep> {
        val raw = ArrayList<Raw>()
        var i = 1
        while (i < p.size) {
            val prev = p[i - 1]; val next = p[i]
            val node = endNode(prev.code)
            val c1 = Attr.roadClass(prev.attr); val c2 = Attr.roadClass(next.attr)
            if (next.attr and Attr.ROUNDABOUT != 0 && prev.attr and Attr.ROUNDABOUT == 0 && by != Travel.FOOT) {
                // Every way out that is passed counts; the one taken is the last.
                var exit = 0
                var k = i
                while (k < p.size && p[k].attr and Attr.ROUNDABOUT != 0) {
                    if (k + 1 < p.size && p[k + 1].attr and Attr.ROUNDABOUT == 0) { exit++; k++; break }
                    exit += exits(endNode(p[k].code), p[k].code, if (k + 1 < p.size) p[k + 1].code else p[k].code, by)
                        .count { it.second and Attr.ROUNDABOUT == 0 && Attr.roadClass(it.second) != RoadClass.SERVICE }.coerceAtMost(1)
                    k++
                }
                val angle = if (k < p.size) Geo.turn(heading(prev.line, true), heading(p[k].line, false)) else 0.0
                raw += Raw(Maneuver.ROUNDABOUT, minOf(k, p.size - 1), angle, exit, first = i)
                i = maxOf(k, i) + 1
                continue
            }
            if (c2 == RoadClass.FERRY && c1 != RoadClass.FERRY) { raw += Raw(Maneuver.FERRY, i, 0.0); i++; continue }
            if (c2 == RoadClass.STEPS && c1 != RoadClass.STEPS) { raw += Raw(Maneuver.STEPS, i, 0.0); i++; continue }
            val inward = heading(prev.line, true)
            val angle = Geo.turn(inward, heading(next.line, false))
            val others = if (prev.code == next.code xor 1) emptyList() else exits(node, prev.code, next.code, by)
            // A courtyard or a car park beside the road is not a choice worth a word.
            val real = others.filter { rank(Attr.roadClass(it.second)) <= rank(c2) + 2 || abs(Geo.turn(inward, it.first)) < abs(angle) }
            val turn = kind(prev, next, c1, c2, angle, inward, real)
            if (turn != null) raw += Raw(turn, i, angle)
            i++
        }
        // Two halves of one move (a road with a middle strip): one instruction.
        val merged = ArrayList<Raw>()
        for (r in raw) {
            val last = merged.lastOrNull()
            if (last != null && last.turn in TURNS && r.turn in TURNS) {
                val gap = startsAt[r.piece] - startsAt[last.piece]
                val sum = last.angle + r.angle
                if (gap < 32 && last.angle * r.angle > 0) {
                    merged[merged.size - 1] = Raw(if (abs(sum) > 155 && gap > 4 && abs(last.angle) > 60) Maneuver.U_TURN else byAngle(sum), r.piece, sum)
                    continue
                }
                if (gap < 14 && abs(sum) < 25) { merged.removeAt(merged.size - 1); continue }
            }
            // The lane splits around an island in the road and comes together again: nothing to decide.
            if (last != null && last.turn in KEEPS && r.turn in KEEPS && startsAt[r.piece] - startsAt[last.piece] < 40) {
                merged.removeAt(merged.size - 1)
                if (last.turn == r.turn) merged += r
                continue
            }
            merged += r
        }
        val out = ArrayList<RouteStep>()
        val first = p[0]
        val way = Geo.word(heading(first.line, false, 60.0))
        out += RouteStep(Maneuver.START, 0.0, first.label, title(first).let { if (it.isEmpty()) "Yola çıkın, $way yönünde ilerleyin" else "${RoadWords.on(it)} $way yönünde ilerleyin" }, LatLon.e6(first.line[0], first.line[1]))
        for (r in merged) {
            out += RouteStep(r.turn, startsAt[r.first], p[r.piece].label, words(r, p[r.piece]), LatLon.e6(p[r.first].line[0], p[r.first].line[1]), r.exit)
        }
        val side = if (Geo.meters(to, dest) < 8) "" else {
            val t = Geo.turn(heading(p.last().line, true), Geo.bearing(dest, to))
            if (t in 20.0..160.0) ", sağınızda" else if (t in -160.0..-20.0) ", solunuzda" else ""
        }
        out += RouteStep(Maneuver.ARRIVE, startsAt[p.size], p.last().label, "Hedefinize vardınız$side", dest)
        return out
    }

    private fun rank(c: RoadClass) = when (c) {
        RoadClass.MOTORWAY, RoadClass.TRUNK -> 0
        RoadClass.PRIMARY -> 1
        RoadClass.SECONDARY -> 2
        RoadClass.TERTIARY -> 3
        RoadClass.UNCLASSIFIED, RoadClass.RESIDENTIAL -> 4
        RoadClass.LIVING_STREET, RoadClass.PEDESTRIAN -> 5
        else -> 7
    }

    private fun kind(prev: Piece, next: Piece, c1: RoadClass, c2: RoadClass, angle: Double, inward: Double, others: List<Pair<Double, Int>>): Maneuver? {
        if (abs(angle) > 168) return Maneuver.U_TURN
        val link1 = prev.attr and Attr.LINK != 0; val link2 = next.attr and Attr.LINK != 0
        val big1 = c1 == RoadClass.MOTORWAY || c1 == RoadClass.TRUNK; val big2 = c2 == RoadClass.MOTORWAY || c2 == RoadClass.TRUNK
        if (link1 && !link2 && big2 && abs(angle) < 50) return Maneuver.MERGE
        if (others.isEmpty()) return null
        if (!link1 && link2 && big1 && abs(angle) < 60) return if (angle < -8 && others.any { Geo.turn(inward, it.first) > angle }) Maneuver.KEEP_LEFT else Maneuver.EXIT
        if (abs(angle) >= 32) {
            // A road that only bends while the side streets are smaller keeps its name and needs no word.
            val same = title(prev).isNotEmpty() && title(prev) == title(next)
            val straighter = others.any { abs(Geo.turn(inward, it.first)) < abs(angle) - 10 && rank(Attr.roadClass(it.second)) <= rank(c2) + 1 }
            if (same && !straighter && abs(angle) < 55) return null
            return byAngle(angle)
        }
        // Nearly straight on: a word only where another road leaves just as straight.
        val rival = others.filter { abs(Geo.turn(inward, it.first)) < 38 && rank(Attr.roadClass(it.second)) <= maxOf(rank(c2), 3) }.minByOrNull { abs(Geo.turn(inward, it.first)) } ?: return null
        val a = Geo.turn(inward, rival.first)
        val sameName = title(prev).isNotEmpty() && title(prev) == title(next)
        if (sameName && abs(angle) <= abs(a) + 6 && rank(Attr.roadClass(rival.second)) >= rank(c2)) return null
        if (rank(Attr.roadClass(rival.second)) > rank(c2) && abs(angle) < 15) return null
        return if (angle >= a) Maneuver.KEEP_RIGHT else Maneuver.KEEP_LEFT
    }

    private fun byAngle(a: Double): Maneuver = when {
        abs(a) > 168 -> Maneuver.U_TURN
        abs(a) < 25 -> Maneuver.STRAIGHT
        abs(a) < 55 -> if (a > 0) Maneuver.SLIGHT_RIGHT else Maneuver.SLIGHT_LEFT
        abs(a) < 122 -> if (a > 0) Maneuver.RIGHT else Maneuver.LEFT
        else -> if (a > 0) Maneuver.SHARP_RIGHT else Maneuver.SHARP_LEFT
    }

    private fun title(p: Piece): String = p.label.name.ifEmpty { p.label.ref.substringBefore(';') }

    private fun words(r: Raw, next: Piece): String {
        val name = title(next)
        val signs = next.label.towards.split(';', ',').map { it.trim() }.filter { it.isNotEmpty() }.take(2).joinToString(", ")
        val onto = when {
            name.isNotEmpty() -> "${RoadWords.toward(name)} "
            else -> ""
        }
        val along = if (signs.isNotEmpty()) "$signs yönünde " else if (name.isNotEmpty()) "${RoadWords.on(name)} " else ""
        if (r.turn in TURNS && signs.isNotEmpty() && name.isEmpty()) return SAY.getValue(r.turn) + " dönün, $signs yönü"
        return when (r.turn) {
            in TURNS -> SAY.getValue(r.turn) + (if (onto.isEmpty()) " dönün" else ", ${onto}dönün")
            Maneuver.U_TURN -> "U dönüşü yapın"
            Maneuver.KEEP_RIGHT -> "Sağdan devam edin" + (if (signs.isNotEmpty()) ", $signs yönü" else if (name.isNotEmpty()) ", $name" else "")
            Maneuver.KEEP_LEFT -> "Soldan devam edin" + (if (signs.isNotEmpty()) ", $signs yönü" else if (name.isNotEmpty()) ", $name" else "")
            Maneuver.EXIT -> if (signs.isNotEmpty()) "$signs çıkışından çıkın" else "Sağdaki çıkıştan çıkın"
            Maneuver.MERGE -> if (name.isEmpty()) "Ana yola katılın" else "${RoadWords.toward(name)} katılın"
            Maneuver.ROUNDABOUT -> "Dönel kavşakta ${r.exit.coerceAtLeast(1)}. çıkıştan çıkın" + (if (name.isNotEmpty()) ", $name" else "")
            Maneuver.FERRY -> "Feribota binin" + (if (name.isNotEmpty()) ": $name" else "")
            Maneuver.STEPS -> "Merdivenlerden gidin"
            else -> if (along.isEmpty()) "Düz devam edin" else "${along}düz devam edin"
        }
    }

    private companion object {
        val SAY = mapOf(
            Maneuver.RIGHT to "Sağa", Maneuver.LEFT to "Sola", Maneuver.SLIGHT_RIGHT to "Hafif sağa", Maneuver.SLIGHT_LEFT to "Hafif sola",
            Maneuver.SHARP_RIGHT to "Keskin sağa", Maneuver.SHARP_LEFT to "Keskin sola",
        )
        val KEEPS = setOf(Maneuver.KEEP_LEFT, Maneuver.KEEP_RIGHT)
        val TURNS = setOf(Maneuver.RIGHT, Maneuver.LEFT, Maneuver.SLIGHT_LEFT, Maneuver.SLIGHT_RIGHT, Maneuver.SHARP_LEFT, Maneuver.SHARP_RIGHT)
    }
}
