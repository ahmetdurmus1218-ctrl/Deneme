package io.github.ahmetdurmus1218.jarvis.mapmaker

import io.github.ahmetdurmus1218.jarvis.core.map.Attr
import io.github.ahmetdurmus1218.jarvis.core.map.Geo
import io.github.ahmetdurmus1218.jarvis.core.map.MapSink
import io.github.ahmetdurmus1218.jarvis.core.map.RoadClass
import io.github.ahmetdurmus1218.jarvis.core.map.RoadCost
import io.github.ahmetdurmus1218.jarvis.core.map.RoadLabel
import io.github.ahmetdurmus1218.jarvis.core.map.Roads
import kotlin.math.roundToInt

/** What a way is for travellers. Null: not a road. */
object RoadRules {
    private val CLASSES = mapOf(
        "motorway" to RoadClass.MOTORWAY, "trunk" to RoadClass.TRUNK, "primary" to RoadClass.PRIMARY, "secondary" to RoadClass.SECONDARY, "tertiary" to RoadClass.TERTIARY,
        "unclassified" to RoadClass.UNCLASSIFIED, "road" to RoadClass.UNCLASSIFIED, "residential" to RoadClass.RESIDENTIAL, "living_street" to RoadClass.LIVING_STREET,
        "service" to RoadClass.SERVICE, "track" to RoadClass.TRACK, "pedestrian" to RoadClass.PEDESTRIAN, "footway" to RoadClass.FOOTWAY, "corridor" to RoadClass.FOOTWAY,
        "platform" to RoadClass.FOOTWAY, "cycleway" to RoadClass.CYCLEWAY, "path" to RoadClass.PATH, "bridleway" to RoadClass.PATH, "steps" to RoadClass.STEPS,
        "busway" to RoadClass.SERVICE,
    )
    private val NO = setOf("no", "private", "military", "forestry", "agricultural", "emergency")
    private val SOFT = setOf("unpaved", "gravel", "dirt", "earth", "ground", "grass", "sand", "mud", "fine_gravel", "compacted", "pebblestone", "rock", "stepping_stones", "woodchips")

    fun attr(t: Tags): Int? {
        val h = t["highway"]
        val ferry = h == null && (t.has("route", "ferry") || t.has("ferry", "yes"))
        if (t.has("area", "yes") && h != "pedestrian") return null
        val c = if (ferry) RoadClass.FERRY else CLASSES[(h ?: return null).removeSuffix("_link")] ?: return null
        var a = c.ordinal
        val round = t.has("junction", "roundabout", "circular")
        // ---- by car ----
        val drivable = c <= RoadClass.TRACK && h != "busway" || (ferry && !t.has("motor_vehicle", "no") && !t.has("motorcar", "no") && !t.has("vehicle", "no") && ferryTakesCars(t))
        val said = t["motorcar"] ?: t["motor_vehicle"] ?: t["vehicle"] ?: t["access"]
        val carNo = said == "no" || said == "military" || said == "forestry" || said == "agricultural" || said == "emergency"
        val hidden = said in setOf("private", "customers", "permit", "residents", "delivery") && !ferry
        if (drivable && !carNo) {
            when (if (ferry) "no" else t["oneway"]) {
                "yes", "true", "1" -> a = a or Attr.CAR_F
                "-1", "reverse" -> a = a or Attr.CAR_B
                "no" -> a = a or Attr.CAR_F or Attr.CAR_B
                else -> a = a or Attr.CAR_F or (if (round || h == "motorway") 0 else Attr.CAR_B)
            }
        }
        if (hidden && said == "private") a = a or Attr.PRIVATE
        // ---- on foot and by bicycle ----
        val foot = t["foot"] ?: t["access"]
        if (foot !in NO && c != RoadClass.MOTORWAY && !t.has("motorroad", "yes") || t.has("foot", "yes", "designated", "permissive")) a = a or Attr.FOOT
        else if (foot == "private" && c != RoadClass.MOTORWAY) a = a or Attr.FOOT or Attr.PRIVATE
        val bike = t["bicycle"] ?: t["access"]
        if ((bike !in NO && c != RoadClass.MOTORWAY && c != RoadClass.PEDESTRIAN && c != RoadClass.FOOTWAY && !t.has("motorroad", "yes")) || t.has("bicycle", "yes", "designated", "permissive")) {
            val one = (t["oneway"] in setOf("yes", "true", "1") || round) && !t.has("oneway:bicycle", "no")
            a = a or Attr.BIKE_F or (if (one) 0 else Attr.BIKE_B)
        }
        // ---- the rest ----
        if (h?.endsWith("_link") == true) a = a or Attr.LINK
        if (round) a = a or Attr.ROUNDABOUT
        if (t.has("toll", "yes") && !ferry) a = a or Attr.TOLL
        if (t["tunnel"].let { it != null && it != "no" }) a = a or Attr.TUNNEL
        if (t["bridge"].let { it != null && it != "no" }) a = a or Attr.BRIDGE
        val surface = t["surface"]
        if (surface in SOFT || surface == null && (c == RoadClass.TRACK && t["tracktype"] != "grade1" || c == RoadClass.PATH)) a = a or Attr.UNPAVED
        t["maxspeed"]?.let { v -> v.substringBefore(';').trim().removeSuffix("km/h").trim().toIntOrNull()?.let { if (it in 5..160) a = a or Attr.speed(it) } }
        return if (a and (Attr.CAR_F or Attr.CAR_B or Attr.FOOT or Attr.BIKE_F or Attr.BIKE_B) == 0) null else a
    }

    /** City boats (vapur) carry people only; a line that takes cars says so or is known by its operator. */
    private fun ferryTakesCars(t: Tags): Boolean {
        if (t.has("motor_vehicle", "yes", "designated", "permissive") || t.has("motorcar", "yes", "designated")) return true
        val n = ((t["name"] ?: "") + " " + (t["operator"] ?: "")).lowercase()
        return listOf("arabalı", "araba vapuru", "feribot", "gestaş", "gdu", "ido feribot").any { it in n }
    }

    private val BLOCKS = setOf("bollard", "block", "jersey_barrier", "log", "turnstile", "stile", "kissing_gate", "cycle_barrier", "debris", "full-height_turnstile", "motorcycle_barrier", "chain")
    /** A post or a stone that stops cars, not people. */
    fun blocksCars(t: Tags): Boolean {
        val b = t["barrier"] ?: return false
        if (t.has("motor_vehicle", "yes") || t.has("motorcar", "yes") || t.has("access", "yes")) return false
        return b in BLOCKS || t.has("motor_vehicle", "no") || t.has("motorcar", "no") || t.has("access", "no")
    }

    fun label(t: Tags): RoadLabel = RoadLabel(
        (t["name:tr"] ?: t["name"] ?: "").replace('\u0001', ' ').trim(), (t["ref"] ?: "").replace('\u0001', ' ').trim(),
        (t["destination"] ?: "").replace('\u0001', ' ').trim(),
    )
}

/** The road network as the map file stores it, built from the ways. */
class RoadBuild(private val osm: Osm, private val texts: TextPool, private val log: (String) -> Unit = {}) {
    var nodes = 0; private set
    lateinit var nodeLat: IntArray; private set
    lateinit var nodeLon: IntArray; private set
    val a = Ints(); val b = Ints(); val shapeAt = Ints(); val length = Ints(); val label = Ints(); val attr = Ints()
    val shapes = MapSink(1 shl 16)
    /** The way each edge came from. */
    val way = Ints()
    val edges: Int get() = a.size
    /** Junctions made for turn restrictions, numbered after the real ones. */
    class Ban(val at: Int, val arrive: Int, val node: Int, val banned: IntArray)
    val bans = ArrayList<Ban>()

    fun build() {
        // Which nodes are junctions: used twice, or the end of a way.
        val use = ByteArray(osm.nodeCount)
        val roadWays = Ints(); val roadAttr = Ints()
        for (w in 0 until osm.wayCount) {
            val x = RoadRules.attr(osm.wayTags[w]) ?: continue
            val r = osm.wayNodes(w)
            if (r.last - r.first < 1) continue
            roadWays.add(w); roadAttr.add(x)
            for (i in r) { val n = osm.refs[i]; use[n] = minOf(3, use[n] + if (i == r.first || i == r.last) 2 else 1).toByte() }
        }
        val signal = HashSet<Int>(); val blocked = HashSet<Int>()
        for ((n, t) in osm.nodeTags) if (use[n] > 0) { if (t.has("highway", "traffic_signals")) signal += n; if (RoadRules.blocksCars(t)) blocked += n }
        // Raw pieces with OSM node numbers; a blocked junction gives every piece its own end.
        val number = HashMap<Long, Int>(1 shl 16)
        val numbered = IntArray(osm.nodeCount) { -1 }
        val rawLat = Ints(); val rawLon = Ints()
        fun fresh(n: Int): Int { rawLat.add((osm.lat[n] / 10.0).roundToInt()); rawLon.add((osm.lon[n] / 10.0).roundToInt()); return rawLat.size - 1 }
        val copies = HashMap<Int, ArrayList<Int>>()
        fun junction(n: Int): Int {
            if (n in blocked) return fresh(n).also { copies.getOrPut(n) { ArrayList() } += it }
            if (numbered[n] < 0) numbered[n] = fresh(n)
            return numbered[n]
        }
        number.clear()
        val origin = HashMap<Int, Int>() // copy → osm node, for restrictions
        for (k in 0 until roadWays.size) {
            val w = roadWays[k]; val t = osm.wayTags[w]; val r = osm.wayNodes(w)
            val lab = texts.add(RoadRules.label(t).pack())
            var i0 = r.first
            var start = junction(osm.refs[i0])
            for (i in r.first + 1..r.last) {
                val n = osm.refs[i]
                if (i != r.last && use[n] < 2 && n !in blocked) continue
                val end = junction(n)
                piece(i0, i, start, end, roadAttr[k] or (if (n in signal) Attr.SIGNAL_B else 0) or (if (osm.refs[i0] in signal) Attr.SIGNAL_A else 0), lab, w)
                i0 = i
                start = if (n in blocked && i != r.last) junction(n) else end
            }
        }
        // People still pass a blocked junction.
        for ((n, c) in copies) for (i in 1 until c.size) {
            val at = texts.add("")
            a.add(c[0]); b.add(c[i]); shapeAt.add(shapes.size); shapes.uint(0); length.add(1); label.add(at)
            attr.add(RoadClass.FOOTWAY.ordinal or Attr.FOOT or Attr.BIKE_F or Attr.BIKE_B); way.add(-1); origin[c[i]] = n
        }
        sortNodes(rawLat, rawLon)
        towns()
        dropIslands()
        restrictions(numbered)
        log("roads: $nodes junctions, $edges pieces, ${bans.size} turn restrictions, ${shapes.size / 1000} kB of shapes")
    }

    private fun piece(i0: Int, i1: Int, from: Int, to: Int, at: Int, lab: Int, w: Int) {
        var m = 0.0
        val la = IntArray(i1 - i0 + 1) { (osm.lat[osm.refs[i0 + it]] / 10.0).roundToInt() }
        val lo = IntArray(i1 - i0 + 1) { (osm.lon[osm.refs[i0 + it]] / 10.0).roundToInt() }
        for (i in 1 until la.size) m += Geo.shortMeters(la[i - 1], lo[i - 1], la[i], lo[i])
        // Points that hardly move the line are left out (30 cm).
        val pts = DoubleArray(la.size * 2) { if (it and 1 == 0) la[it / 2].toDouble() else lo[it / 2].toDouble() }
        val keep = Shapes.simplify(pts, 3.0)
        a.add(from); b.add(to); shapeAt.add(shapes.size); length.add((m * 10).roundToInt().coerceAtLeast(1)); label.add(lab); attr.add(at); way.add(w)
        val n = keep.size / 2 - 2
        shapes.uint(maxOf(n, 0))
        var y = la[0]; var x = lo[0]
        for (i in 1..n) { val ny = keep[i * 2].toInt(); val nx = keep[i * 2 + 1].toInt(); shapes.sint(ny - y); shapes.sint(nx - x); y = ny; x = nx }
    }

    /** Neighbours on the ground become neighbours in the file, so a route touches few pages. */
    private fun sortNodes(lat: Ints, lon: Ints) {
        nodes = lat.size
        fun spread(v: Int): Long { var x = v.toLong() and 0xffffffffL; x = (x or (x shl 16)) and 0x0000ffff0000ffffL; x = (x or (x shl 8)) and 0x00ff00ff00ff00ffL; x = (x or (x shl 4)) and 0x0f0f0f0f0f0f0f0fL; x = (x or (x shl 2)) and 0x3333333333333333L; return (x or (x shl 1)) and 0x5555555555555555L }
        val keys = LongArray(nodes) { ((spread((lat[it] + 90_000_000) ushr 12) shl 1 or spread((lon[it] + 180_000_000) ushr 12)) shl 28) or it.toLong() }
        // 17 bits each after the shift: 34 bits of place, 28 bits of number (268 million junctions).
        keys.sort()
        order = IntArray(nodes)
        nodeLat = IntArray(nodes); nodeLon = IntArray(nodes)
        for (i in 0 until nodes) { val old = (keys[i] and 0xfffffff).toInt(); order[old] = i; nodeLat[i] = lat[old]; nodeLon[i] = lon[old] }
        for (e in 0 until edges) { a[e] = order[a[e]]; b[e] = order[b[e]] }
    }
    private var order = IntArray(0)

    /** Where many streets lie close together the town's speeds count. */
    private fun towns() {
        fun cell(e: Int): Long { val y = (nodeLat[a[e]] + nodeLat[b[e]]) / 2; val x = nodeLon[a[e]] / 2 + nodeLon[b[e]] / 2; return Roads.cellRow(y).toLong() shl 32 or Roads.cellCol(x).toLong() }
        val streets = HashMap<Long, Int>()
        for (e in 0 until edges) if (Attr.roadClass(attr[e]).let { it == RoadClass.RESIDENTIAL || it == RoadClass.LIVING_STREET || it == RoadClass.PEDESTRIAN }) streets.merge(cell(e), length[e] / 10, Int::plus)
        for (e in 0 until edges) {
            val c = cell(e); var m = 0
            for (dy in -1L..1L) for (dx in -1L..1L) m += streets[c + (dy shl 32) + dx] ?: 0
            if (m > 5_000) attr[e] = attr[e] or Attr.URBAN
        }
    }

    /** A handful of roads with no way to the rest (a closed yard) must not catch a start or a destination. */
    private fun dropIslands() {
        for (mask in listOf(Attr.CAR_F or Attr.CAR_B, Attr.FOOT, Attr.BIKE_F or Attr.BIKE_B)) {
            val up = IntArray(nodes) { it }
            fun root(x: Int): Int { var r = x; while (up[r] != r) { up[r] = up[up[r]]; r = up[r] }; return r }
            for (e in 0 until edges) if (attr[e] and mask != 0) { val x = root(a[e]); val y = root(b[e]); if (x != y) up[x] = y }
            val meters = LongArray(nodes)
            for (e in 0 until edges) if (attr[e] and mask != 0) meters[root(a[e])] += length[e].toLong() / 10
            val biggest = meters.max()
            for (e in 0 until edges) if (attr[e] and mask != 0) { val m = meters[root(a[e])]; if (m < 15_000 && m < biggest) attr[e] = attr[e] and mask.inv() }
        }
    }

    private fun restrictions(numbered: IntArray) {
        // The pieces of a way follow each other.
        val firstEdge = HashMap<Int, Int>()
        for (e in 0 until edges) if (way[e] >= 0) firstEdge.putIfAbsent(way[e], e)
        val around = HashMap<Int, ArrayList<Int>>()
        val wanted = ArrayList<Triple<RawRelation, Int, Pair<List<Int>, List<Int>>>>()
        for (r in osm.relations) {
            val kind = r.tags["restriction"] ?: continue
            if (!r.tags.has("type", "restriction") || !(kind.startsWith("no_") || kind.startsWith("only_"))) continue
            if (r.tags["except"]?.contains("motorcar") == true) continue
            var via = -1; val from = ArrayList<Int>(); val to = ArrayList<Int>()
            for (i in r.refs.indices) when {
                r.roles[i] == "via" && r.types[i].toInt() == 0 -> via = osm.nodeIndex(r.refs[i])
                r.roles[i] == "from" && r.types[i].toInt() == 1 -> from += osm.wayIndex(r.refs[i])
                r.roles[i] == "to" && r.types[i].toInt() == 1 -> to += osm.wayIndex(r.refs[i])
            }
            if (via < 0 || numbered[via] < 0) continue
            val n = order[numbered[via]]
            wanted += Triple(r, n, from.filter { it >= 0 } to to.filter { it >= 0 }); around[n] = ArrayList()
        }
        for (e in 0 until edges) { around[a[e]]?.add(e); if (a[e] != b[e]) around[b[e]]?.add(e) }
        val rules = HashMap<Int, HashSet<Int>>() // arrival code → banned exits
        val place = HashMap<Int, Int>()
        for ((r, n, ways) in wanted) {
            val here = around.getValue(n)
            val inEdges = here.filter { way[it] in ways.first }; val outEdges = here.filter { way[it] in ways.second }
            if (inEdges.isEmpty() || outEdges.isEmpty() || inEdges.size > 1 && ways.first != ways.second) continue
            fun leave(e: Int): List<Int> = listOfNotNull((e * 2).takeIf { a[e] == n }, (e * 2 + 1).takeIf { b[e] == n })
            for (e in inEdges) for (code in listOfNotNull((e * 2).takeIf { b[e] == n && attr[e] and Attr.CAR_F != 0 }, (e * 2 + 1).takeIf { a[e] == n && attr[e] and Attr.CAR_B != 0 })) {
                val ban = rules.getOrPut(code) { HashSet() }
                place[code] = n
                ban += leave(e).filter { it == code xor 1 }
                if (r.tags["restriction"]!!.startsWith("no_")) outEdges.filter { it != e }.forEach { ban += leave(it) }
                else here.filter { it !in outEdges }.forEach { ban += leave(it) }
            }
        }
        for ((code, ban) in rules.entries.sortedBy { it.key }) if (ban.isNotEmpty()) bans += Ban(place.getValue(code), code, nodes + bans.size, ban.sorted().toIntArray())
    }

    /** Everything a car may drive as arcs between junctions, with the made ones of the restrictions. */
    class Arcs(val nodes: Int, val from: IntArray, val to: IntArray, val cost: IntArray, val code: IntArray)

    fun arcs(withTolls: Boolean): Arcs {
        val f = Ints(); val t = Ints(); val c = Ints(); val k = Ints()
        val arrive = bans.associate { it.arrive to it.node }
        fun open(code: Int): Boolean {
            val at = attr[code ushr 1]
            return at and (if (code and 1 == 0) Attr.CAR_F else Attr.CAR_B) != 0 && (withTolls || at and Attr.TOLL == 0)
        }
        fun arc(from: Int, code: Int) {
            val e = code ushr 1; val fwd = code and 1 == 0
            f.add(from); t.add(arrive[code] ?: if (fwd) b[e] else a[e]); c.add(RoadCost.car(attr[e], length[e], fwd)); k.add(code)
        }
        for (e in 0 until edges) { if (a[e] == b[e]) continue; if (open(e * 2)) arc(a[e], e * 2); if (open(e * 2 + 1)) arc(b[e], e * 2 + 1) }
        val at = HashMap<Int, ArrayList<Int>>()
        for (x in bans) at.getOrPut(x.at) { ArrayList() }
        for (e in 0 until edges) { at[a[e]]?.add(e * 2); at[b[e]]?.add(e * 2 + 1) }
        for (x in bans) for (code in at.getValue(x.at)) if (open(code) && code !in x.banned && a[code ushr 1] != b[code ushr 1]) arc(x.node, code)
        return Arcs(nodes + bans.size, f.a.copyOf(f.size), t.a.copyOf(t.size), c.a.copyOf(c.size), k.a.copyOf(k.size))
    }
}

/** Every text once; the number is its place in the file, 0 is no text. */
class TextPool {
    val sink = MapSink(1 shl 16).apply { u8(0) }
    private val known = HashMap<String, Int>().apply { put("", 0) }
    @Synchronized fun add(s: String): Int = known.getOrPut(s) { SafeText.packed(s).let { c -> if (c.isEmpty()) 0 else sink.size.also { sink.text(c) } } }
}
