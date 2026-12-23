package io.github.ahmetdurmus1218.jarvis.core.map

import io.github.ahmetdurmus1218.jarvis.core.map.RickMap.Section

/** How the user travels. */
enum class Travel(val label: String) { CAR("Araç"), FOOT("Yürüyüş"), BIKE("Bisiklet") }

enum class RoadClass(val label: String) {
    MOTORWAY("otoyol"), TRUNK("ana yol"), PRIMARY("ana yol"), SECONDARY("yol"), TERTIARY("yol"), UNCLASSIFIED("yol"),
    RESIDENTIAL("sokak"), LIVING_STREET("sokak"), SERVICE("servis yolu"), TRACK("toprak yol"), PEDESTRIAN("yaya yolu"),
    FOOTWAY("yaya yolu"), CYCLEWAY("bisiklet yolu"), PATH("patika"), STEPS("merdiven"), FERRY("feribot"),
}

/** The bits of an edge's attribute word. */
object Attr {
    const val CAR_F = 1 shl 5
    const val CAR_B = 1 shl 6
    const val FOOT = 1 shl 7
    const val BIKE_F = 1 shl 8
    const val BIKE_B = 1 shl 9
    const val TOLL = 1 shl 10
    const val ROUNDABOUT = 1 shl 11
    const val TUNNEL = 1 shl 12
    const val BRIDGE = 1 shl 13
    const val LINK = 1 shl 14
    const val PRIVATE = 1 shl 15
    const val UNPAVED = 1 shl 16
    /** Traffic lights at the end b / at the start a. */
    const val SIGNAL_B = 1 shl 17
    const val SIGNAL_A = 1 shl 18
    /** In a town (50 km/h where no sign says otherwise). */
    const val URBAN = 1 shl 19
    private const val SPEED_SHIFT = 24

    fun roadClass(a: Int): RoadClass = RoadClass.entries[a and 31]
    fun speed(kmh: Int): Int = (kmh / 5).coerceIn(0, 63) shl SPEED_SHIFT
    /** The signposted limit, 0 when unknown. */
    fun limit(a: Int): Int = ((a ushr SPEED_SHIFT) and 63) * 5

    fun open(a: Int, forward: Boolean, by: Travel): Boolean = when (by) {
        Travel.CAR -> a and (if (forward) CAR_F else CAR_B) != 0
        Travel.FOOT -> a and FOOT != 0
        Travel.BIKE -> a and (if (forward) BIKE_F else BIKE_B) != 0
    }
}

/** Travel times: the map maker's shortcuts and the phone must agree, so both ask here. */
object RoadCost {
    /** Km/h a car really makes on this road, traffic aside. */
    fun carSpeed(a: Int): Double {
        val town = a and Attr.URBAN != 0
        val link = a and Attr.LINK != 0
        val usual = when (Attr.roadClass(a)) {
            RoadClass.MOTORWAY -> if (link) 50.0 else 112.0
            RoadClass.TRUNK -> if (link) 42.0 else if (town) 62.0 else 88.0
            RoadClass.PRIMARY -> if (link) 38.0 else if (town) 44.0 else 72.0
            RoadClass.SECONDARY -> if (town) 36.0 else 62.0
            RoadClass.TERTIARY -> if (town) 31.0 else 52.0
            RoadClass.UNCLASSIFIED -> if (town) 26.0 else 40.0
            RoadClass.RESIDENTIAL -> 23.0
            RoadClass.LIVING_STREET -> 11.0
            RoadClass.SERVICE -> 14.0
            RoadClass.TRACK -> 13.0
            RoadClass.FERRY -> 16.0
            else -> 6.0
        }
        val rough = if (a and Attr.UNPAVED != 0) minOf(usual, 28.0) else usual
        val limit = Attr.limit(a)
        if (limit == 0 || Attr.roadClass(a) == RoadClass.FERRY) return rough
        // A sign lowers the speed; a high limit raises it only a little above the usual one.
        return minOf(rough * 1.15, limit * 0.93).coerceAtLeast(5.0)
    }

    /** Tenths of a second to drive the whole edge ([lengthDm]: decimetres). */
    fun car(a: Int, lengthDm: Int, forward: Boolean): Int {
        var t = lengthDm / 10.0 / (carSpeed(a) / 3.6) * 10
        if (Attr.roadClass(a) == RoadClass.FERRY) t += 9_000 // a quarter of an hour of waiting and loading
        if (a and (if (forward) Attr.SIGNAL_B else Attr.SIGNAL_A) != 0) t += 90
        if (a and Attr.PRIVATE != 0) t = t * 3 + 1_200
        if (a and Attr.TUNNEL == 0 && Attr.roadClass(a) == RoadClass.TRACK) t *= 1.3
        return t.toInt().coerceIn(1, MAX)
    }

    /** Tenths of a second on foot or by bicycle. */
    fun slow(a: Int, lengthDm: Int, by: Travel): Int {
        val c = Attr.roadClass(a)
        val kmh = when {
            c == RoadClass.FERRY -> 16.0
            by == Travel.BIKE -> if (c == RoadClass.STEPS) 2.0 else if (a and Attr.UNPAVED != 0 || c == RoadClass.TRACK || c == RoadClass.PATH) 10.0 else 16.0
            c == RoadClass.STEPS -> 2.6
            else -> 4.8
        }
        var t = lengthDm / 10.0 / (kmh / 3.6) * 10
        if (c == RoadClass.FERRY) t += 6_000
        return t.toInt().coerceIn(1, MAX)
    }

    /** How much longer a way feels: busy roads and private ways are left for quieter ones. */
    fun dislike(a: Int, by: Travel): Double {
        val busy = when (Attr.roadClass(a)) {
            RoadClass.TRUNK -> if (by == Travel.BIKE) 2.2 else 1.6
            RoadClass.PRIMARY -> if (by == Travel.BIKE) 1.6 else 1.25
            RoadClass.SECONDARY -> 1.1
            else -> 1.0
        }
        return if (a and Attr.PRIVATE != 0) busy * 4 else busy
    }

    const val MAX = 0x1fffffff
}

/** The road network: junctions, the pieces of road between them, and the spots near a position. */
class Roads(private val map: RickMap) {
    val nodeCount: Int = map.ints(Section.NODES) / 2
    val edgeCount: Int = (map.size(Section.EDGES) / EDGE_BYTES).toInt()

    private val edgesFrom = map.start(Section.EDGES)
    fun nodeLat(n: Int): Int = map.int(Section.NODES, n * 2)
    fun nodeLon(n: Int): Int = map.int(Section.NODES, n * 2 + 1)
    fun node(n: Int): LatLon = LatLon.e6(nodeLat(n), nodeLon(n))

    private fun field(e: Int, f: Int): Int = map.bytes.i32(edgesFrom + e.toLong() * EDGE_BYTES + f * 4)
    fun a(e: Int): Int = field(e, 0)
    fun b(e: Int): Int = field(e, 1)
    /** Decimetres. */
    fun length(e: Int): Int = field(e, 3)
    fun attr(e: Int): Int = field(e, 5)
    /** Name, road number and signposted direction of the edge. */
    fun label(e: Int): RoadLabel = RoadLabel.of(map.text(field(e, 4)))
    fun labelRef(e: Int): Int = field(e, 4)

    inline fun around(node: Int, use: (Int) -> Unit) {
        val i = edgesAt(node)
        val end = edgesAt(node + 1)
        if (end - i !in 0..MOST_AT_ONE) throw RickMap.Broken("Harita dosyası bozuk")
        for (k in i until end) use(edgeAt(k))
    }
    fun edgesAt(node: Int): Int = map.int(Section.NODE_EDGES_AT, node)
    fun edgeAt(k: Int): Int = map.int(Section.NODE_EDGES, k)

    /** The line of the edge from a to b: lat, lon, lat, lon … in millionths of a degree. */
    fun shape(e: Int): IntArray {
        val at = field(e, 2).toLong() and 0xffffffffL
        val na = a(e); val nb = b(e)
        return map.varint(Section.SHAPES, at) { n0, next ->
            val n = map.sane(n0, 2_000_000)
            val out = IntArray((n + 2) * 2)
            var lat = nodeLat(na); var lon = nodeLon(na)
            out[0] = lat; out[1] = lon
            if (n > 0) {
                val c = MapCursor(map.part(Section.SHAPES, next.toInt(), n * 10))
                for (i in 1..n) { lat += c.sint(); lon += c.sint(); out[i * 2] = lat; out[i * 2 + 1] = lon }
            }
            out[(n + 1) * 2] = nodeLat(nb); out[(n + 1) * 2 + 1] = nodeLon(nb)
            out
        }
    }

    /** A spot on a road: [part] 0..1 along edge [edge] from a to b. */
    data class Spot(val edge: Int, val part: Double, val at: LatLon, val meters: Double)

    private val snapKeys: IntArray by lazy { IntArray(map.ints(Section.SNAP_INDEX) / 2) { map.int(Section.SNAP_INDEX, it * 2) } }

    private fun edgesInCell(key: Int): IntArray {
        var lo = 0; var hi = snapKeys.size - 1
        while (lo <= hi) {
            val m = (lo + hi) ushr 1
            when { snapKeys[m] < key -> lo = m + 1; snapKeys[m] > key -> hi = m - 1; else -> {
                val at = map.int(Section.SNAP_INDEX, m * 2 + 1)
                return map.varint(Section.SNAP, at.toLong() and 0xffffffffL) { n0, next ->
                    val n = map.sane(n0, 2_000_000)
                    val c = MapCursor(map.part(Section.SNAP, next.toInt(), n * 5))
                    var e = 0
                    IntArray(n) { e += c.uint(); e }
                }
            } }
        }
        return NONE
    }

    /**
     * The nearest spots on roads open for [by], best first, one per road piece. A private way or a track a few
     * metres nearer than a street does not win.
     */
    fun near(p: LatLon, by: Travel?, limit: Int = 1, within: Double = 5_000.0): List<Spot> {
        val row = cellRow(p.latE6); val col = cellCol(p.lonE6)
        val found = HashMap<Int, Spot>()
        val score = HashMap<Int, Double>()
        val seen = HashSet<Int>()
        val cellM = CELL_LAT * Geo.DEGREE_M / 1e6 * 0.8
        for (ring in 0..(within / cellM).toInt() + 1) {
            for (r in row - ring..row + ring) for (c in col - ring..col + ring) {
                if (r != row - ring && r != row + ring && c != col - ring && c != col + ring) continue
                for (e in edgesInCell(cellKey(r, c))) {
                    if (!seen.add(e)) continue
                    val at = attr(e)
                    if (Attr.roadClass(at) == RoadClass.FERRY) continue
                    if (by != null && !Attr.open(at, true, by) && !Attr.open(at, false, by)) continue
                    val s = spot(e, p) ?: continue
                    if (s.meters > within) continue
                    found[e] = s
                    score[e] = s.meters + (if (at and Attr.PRIVATE != 0) 40 else 0) + (if (at and Attr.TUNNEL != 0) 25 else 0) +
                        (if (by == Travel.CAR && Attr.roadClass(at) == RoadClass.TRACK) 30 else 0)
                }
            }
            // The ring just read was complete up to this distance.
            if (score.values.count { it <= ring * cellM } >= limit) break
        }
        return found.values.sortedBy { score.getValue(it.edge) }.take(limit)
    }

    fun spot(e: Int, p: LatLon): Spot? {
        val s = shape(e)
        var best: SegmentHit? = null
        var bestAt = 0.0
        var i0 = 0
        var run = 0.0
        for (i in 0 until s.size / 2 - 1) {
            val h = SegmentHit.of(p, s[i * 2], s[i * 2 + 1], s[i * 2 + 2], s[i * 2 + 3])
            val len = Geo.shortMeters(s[i * 2], s[i * 2 + 1], s[i * 2 + 2], s[i * 2 + 3])
            if (best == null || h.meters < best.meters) { best = h; bestAt = run + len * h.part; i0 = i }
            run += len
        }
        val h = best ?: return null
        val lat = s[i0 * 2] + (s[i0 * 2 + 2] - s[i0 * 2]) * h.part
        val lon = s[i0 * 2 + 1] + (s[i0 * 2 + 3] - s[i0 * 2 + 1]) * h.part
        return Spot(e, if (run == 0.0) 0.0 else bestAt / run, LatLon(lat / 1e6, lon / 1e6), h.meters)
    }

    /** One turn restriction: arriving by [arrive] (edge*2 + direction) the car stands at [node], not at the junction [at]. */
    class Ban(val at: Int, val arrive: Int, val node: Int, val banned: IntArray)

    val bans: List<Ban> by lazy {
        val c = MapCursor(map.all(Section.BANS))
        val out = ArrayList<Ban>()
        while (c.left) out += Ban(c.uint(), c.uint(), c.uint(), IntArray(c.count()) { c.uint() })
        out
    }
    val bansByArrival: Map<Int, Ban> by lazy { bans.associateBy { it.arrive } }
    val bansByNode: Map<Int, List<Ban>> by lazy { bans.groupBy { it.at } }

    companion object {
        const val EDGE_BYTES = 24L
        /** No junction has more roads or shortcuts than this. */
        const val MOST_AT_ONE = 100_000
        /** Cells of the "what is near" index: about 550 × 430 m. */
        const val CELL_LAT = 5_000
        const val CELL_LON = 5_000
        fun cellRow(latE6: Int): Int = (latE6 + 90_000_000) / CELL_LAT
        fun cellCol(lonE6: Int): Int = (lonE6 + 180_000_000) / CELL_LON
        fun cellKey(row: Int, col: Int): Int = (row shl 16) or col
        private val NONE = IntArray(0)
    }
}

/** "Atatürk Bulvarı", its number ("D100") and what its signs point to ("İzmir;Bursa"). */
data class RoadLabel(val name: String, val ref: String = "", val towards: String = "") {
    fun pack(): String = if (towards.isNotEmpty()) "$name\u0001$ref\u0001$towards" else if (ref.isNotEmpty()) "$name\u0001$ref" else name

    companion object {
        fun of(s: String): RoadLabel = s.split('\u0001').let { RoadLabel(it[0], it.getOrElse(1) { "" }, it.getOrElse(2) { "" }) }
    }
}
