package io.github.ahmetdurmus1218.jarvis.core.map

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** What the map is drawn with: the app gives a Compose canvas, the tests a Java one. Colours are 0xAARRGGBB, sizes pixels. */
interface MapPainter {
    fun moveTo(x: Float, y: Float)
    fun lineTo(x: Float, y: Float)
    fun close()

    /** Paints the outline collected so far (even–odd) and forgets it. */
    fun fill(color: Int)

    /** Draws the lines collected so far and forgets them. [dash]: length of dash and gap. */
    fun stroke(width: Float, color: Int, dash: Float = 0f, gap: Float = 0f)
    fun textWidth(text: String, size: Float, bold: Boolean): Float

    /** [text] with its middle at [x], [y], turned by [angle] degrees; [halo] 0: none. */
    fun text(text: String, x: Float, y: Float, size: Float, bold: Boolean, color: Int, halo: Int, angle: Float = 0f)
}

/** What lies on top of the map. */
class MapOverlay(val routes: List<RouteLine> = emptyList(), val pins: List<Pin> = emptyList()) {
    /** [line]: lat, lon … in millionths. [walked]: points of the line already behind. [parts]: where a ferry or steps are (dotted). */
    class RouteLine(val line: IntArray, val chosen: Boolean, val walked: Int = 0, val foot: Boolean = false)
    enum class PinLook { START, STOP, END, FOUND, HOME, WORK, CAR, MARK }
    class Pin(val at: LatLon, val look: PinLook, val text: String = "")
}

/** A sign that can be touched. */
class MapSpot(val x: Float, val y: Float, val reach: Float, val kind: PlaceKind, val name: String, val at: LatLon)

/** Draws the map file: areas, roads, names and signs, chosen so that nothing covers anything. */
class MapScene(private val map: RickMap) {
    /** A tile with what is needed again and again: the boxes of its things and its roads joined for their names. */
    private class Ready(val tile: Tile) {
        val box = IntArray(tile.things.size * 4)
        val named: List<Drawn>

        init {
            tile.things.forEachIndexed { i, t ->
                var x0 = Int.MAX_VALUE; var y0 = Int.MAX_VALUE; var x1 = Int.MIN_VALUE; var y1 = Int.MIN_VALUE
                for (r in t.rings) for (k in r.indices step 2) { x0 = min(x0, r[k]); x1 = max(x1, r[k]); y0 = min(y0, r[k + 1]); y1 = max(y1, r[k + 1]) }
                box[i * 4] = x0; box[i * 4 + 1] = y0; box[i * 4 + 2] = x1; box[i * 4 + 3] = y1
            }
            named = tile.things.filter { it.name != 0 && it.kind.type == DrawType.LINE }.groupBy { Triple(it.kind, it.detail, it.name) }.values.flatMap(::chains)
        }

        /** The pieces of one street put end to end. */
        private fun chains(g: List<Drawn>): List<Drawn> {
            if (g.size == 1) return g
            val open = g.map { it.rings[0] }.toMutableList()
            val out = ArrayList<Drawn>()
            while (open.isNotEmpty()) {
                var line = open.removeAt(open.size - 1)
                var again = true
                while (again) {
                    again = false
                    for (i in open.indices) {
                        val o = open[i]; val n = line.size; val m = o.size
                        fun same(a: IntArray, i1: Int, b: IntArray, i2: Int) = abs(a[i1] - b[i2]) <= 2 && abs(a[i1 + 1] - b[i2 + 1]) <= 2
                        val next = when {
                            same(line, n - 2, o, 0) -> line + o.copyOfRange(2, m)
                            same(line, n - 2, o, m - 2) -> line + turned(o).copyOfRange(2, m)
                            same(line, 0, o, m - 2) -> o + line.copyOfRange(2, n)
                            same(line, 0, o, 0) -> turned(o) + line.copyOfRange(2, n)
                            else -> continue
                        }
                        line = next; open.removeAt(i); again = true
                        break
                    }
                }
                out += Drawn(g[0].kind, g[0].detail, g[0].flags, g[0].name, listOf(line))
            }
            return out
        }

        private fun turned(r: IntArray) = IntArray(r.size) { val p = r.size / 2 - 1 - it / 2; r[p * 2 + (it and 1)] }
    }

    private val cache = LinkedHashMap<Long, Ready?>()
    private val names = HashMap<Int, String>()

    private fun ready(z: Int, x: Int, y: Int): Ready? {
        val k = (z.toLong() shl 40) or (x.toLong() shl 20) or y.toLong()
        if (k in cache) { val r = cache.remove(k); cache[k] = r; return r }
        val r = map.tiles.tile(z, x, y)?.let(::Ready)
        cache[k] = r
        if (cache.size > KEPT) cache.remove(cache.keys.first())
        return r
    }

    private fun name(ref: Int): String = names.getOrPut(ref) { if (names.size > 20_000) names.clear(); map.tiles.text(ref) }

    /** Where a tile lies on the screen: x = ax + x·c − y·s and so on. */
    private class Place(val ready: Ready, view: MapView, val x: Int, val y: Int, size: Int) {
        val k = view.scale / size / ready.tile.extent
        private val a = view.turn * PI / 180
        val c = (kotlin.math.cos(a) * k).toFloat(); val s = (kotlin.math.sin(a) * k).toFloat()
        val ox = view.screenX(x.toDouble() / size, y.toDouble() / size); val oy = view.screenY(x.toDouble() / size, y.toDouble() / size)
        fun sx(px: Int, py: Int) = ox + px * c + py * s
        fun sy(px: Int, py: Int) = oy - px * s + py * c
        /** What of the tile is on the screen, in its own units, with [edge] pixels more. */
        val see = IntArray(4)

        init {
            val edge = 40f
            var x0 = Double.MAX_VALUE; var y0 = Double.MAX_VALUE; var x1 = -Double.MAX_VALUE; var y1 = -Double.MAX_VALUE
            for (p in listOf(-edge to -edge, view.width + edge to -edge, -edge to view.height + edge, view.width + edge to view.height + edge)) {
                val wx = (view.worldX(p.first, p.second) * size - x) * ready.tile.extent; val wy = (view.worldY(p.first, p.second) * size - y) * ready.tile.extent
                x0 = min(x0, wx); x1 = max(x1, wx); y0 = min(y0, wy); y1 = max(y1, wy)
            }
            see[0] = x0.coerceIn(-1e9, 1e9).toInt(); see[1] = y0.coerceIn(-1e9, 1e9).toInt(); see[2] = x1.coerceIn(-1e9, 1e9).toInt(); see[3] = y1.coerceIn(-1e9, 1e9).toInt()
        }

        fun sees(i: Int): Boolean = ready.box.let { b -> b[i * 4] <= see[2] && b[i * 4 + 2] >= see[0] && b[i * 4 + 1] <= see[3] && b[i * 4 + 3] >= see[1] }
    }

    private class Box(val x0: Float, val y0: Float, val x1: Float, val y1: Float)

    /** The occupied parts of the screen, in a coarse grid. */
    private class Room(val w: Float, val h: Float, val cell: Float) {
        private val nx = (w / cell).toInt() + 3; private val ny = (h / cell).toInt() + 3
        private val cells = arrayOfNulls<ArrayList<Box>>(nx * ny)
        private inline fun each(b: Box, f: (Int) -> Unit) {
            for (cy in (b.y0 / cell).toInt().coerceIn(0, ny - 1)..(b.y1 / cell).toInt().coerceIn(0, ny - 1)) for (cx in (b.x0 / cell).toInt().coerceIn(0, nx - 1)..(b.x1 / cell).toInt().coerceIn(0, nx - 1)) f(cy * nx + cx)
        }
        fun free(b: Box): Boolean { each(b) { i -> cells[i]?.forEach { o -> if (b.x0 < o.x1 && b.x1 > o.x0 && b.y0 < o.y1 && b.y1 > o.y0) return false } }; return true }
        fun take(b: Box) = each(b) { i -> (cells[i] ?: ArrayList<Box>().also { cells[i] = it }) += b }
    }

    /**
     * Draws [view]. [calm]: while driving, only what helps the driver (fewer signs). Returns the signs that can be touched.
     */
    fun draw(view: MapView, style: MapStyle, p: MapPainter, over: MapOverlay = MapOverlay(), calm: Boolean = false): List<MapSpot> {
        val d = view.density; val z = view.zoom
        p.moveTo(0f, 0f); p.lineTo(view.width, 0f); p.lineTo(view.width, view.height); p.lineTo(0f, view.height); p.close(); p.fill(style.land)
        val level = map.tiles.levelFor(z); val size = 1 shl level
        val places = ArrayList<Place>()
        var x0 = 1.0; var x1 = 0.0; var y0 = 1.0; var y1 = 0.0
        for ((sx, sy) in listOf(0f to 0f, view.width to 0f, 0f to view.height, view.width to view.height)) { val wx = view.worldX(sx, sy); val wy = view.worldY(sx, sy); x0 = min(x0, wx); x1 = max(x1, wx); y0 = min(y0, wy); y1 = max(y1, wy) }
        val margin = 0.05
        for (ty in floor(y0 * size - margin).toInt().coerceAtLeast(0)..floor(y1 * size + margin).toInt().coerceAtMost(size - 1)) for (tx in floor(x0 * size - margin).toInt().coerceAtLeast(0)..floor(x1 * size + margin).toInt().coerceAtMost(size - 1)) {
            ready(level, tx, ty)?.let { places += Place(it, view, tx, ty, size) }
        }
        areas(places, style, p, z, d)
        lines(places, style, p, z, d)
        routes(view, style, p, over.routes, d)
        return labels(places, view, style, p, z, d, over, calm)
    }

    private fun path(p: MapPainter, at: Place, r: IntArray, close: Boolean) {
        var lx = 0f; var ly = 0f
        for (i in 0 until r.size / 2) {
            val x = at.sx(r[i * 2], r[i * 2 + 1]); val y = at.sy(r[i * 2], r[i * 2 + 1])
            if (i == 0) p.moveTo(x, y) else if (abs(x - lx) + abs(y - ly) < 0.7f && i < r.size / 2 - 1) continue else p.lineTo(x, y)
            lx = x; ly = y
        }
        if (close) p.close()
    }

    private fun areas(places: List<Place>, style: MapStyle, p: MapPainter, z: Double, d: Float) {
        for (k in DrawKind.entries) {
            if (k.type == DrawType.POINT || k.ordinal > DrawKind.RUNWAY.ordinal) continue
            if (k == DrawKind.BUILDING && z < 14.6) continue
            for (at in places) at.ready.tile.things.forEachIndexed { i, t ->
                if (t.kind != k || !at.sees(i)) return@forEachIndexed
                if (k.type == DrawType.AREA) {
                    if (k == DrawKind.BUILDING) { val b = at.ready.box; if ((b[i * 4 + 2] - b[i * 4] + b[i * 4 + 3] - b[i * 4 + 1]) * at.k < 3 * d) return@forEachIndexed }
                    for (r in t.rings) path(p, at, r, true)
                    p.fill(style.area(k, t.detail))
                    if (k == DrawKind.BUILDING && z >= 16.2) { for (r in t.rings) path(p, at, r, true); p.stroke(0.7f * d, style.buildingEdge) }
                } else path(p, at, t.rings[0], false)
            }
            if (k.type == DrawType.LINE) p.stroke(
                d * when (k) { DrawKind.RIVER -> lerp(z, 8.0, 0.8, 16.0, 5.0); DrawKind.STREAM -> lerp(z, 14.0, 0.6, 18.0, 2.5); DrawKind.PIER -> lerp(z, 14.0, 1.0, 18.0, 5.0); else -> lerp(z, 11.0, 1.0, 17.0, 26.0) },
                if (k == DrawKind.PIER) style.square else if (k == DrawKind.RUNWAY) style.runway else style.water,
            )
        }
    }

    private fun lerp(z: Double, z0: Double, a: Double, z1: Double, b: Double): Float = (a + (b - a) * ((z - z0) / (z1 - z0)).coerceIn(0.0, 1.0)).toFloat()

    private fun lines(places: List<Place>, style: MapStyle, p: MapPainter, z: Double, d: Float) {
        fun simple(k: DrawKind, width: Float, color: Int, dash: Float = 0f, gap: Float = 0f, from: Double) {
            if (z < from) return
            for (at in places) at.ready.tile.things.forEachIndexed { i, t -> if (t.kind == k && at.sees(i)) path(p, at, t.rings[0], false) }
            p.stroke(width * d, color, dash * d, gap * d)
        }
        simple(DrawKind.DISTRICT_BORDER, 0.8f, style.border, 3f, 3f, 10.5)
        simple(DrawKind.PROVINCE_BORDER, lerp(z, 5.0, 0.6, 10.0, 1.2), style.border, 5f, 3f, 5.0)
        simple(DrawKind.COUNTRY_BORDER, lerp(z, 5.0, 1.2, 10.0, 2.0), style.border, 0f, 0f, 0.0)
        simple(DrawKind.FERRY_LINE, 1.2f, style.ferry, 5f, 4f, 8.0)

        // The roads by class once, then painted in layers: tunnels, all edges, all surfaces, bridges.
        class Way(val at: Place, val t: Drawn)
        val groups = HashMap<Int, ArrayList<Way>>()
        for (at in places) at.ready.tile.things.forEachIndexed { i, t ->
            if (t.kind == DrawKind.ROAD && at.sees(i)) {
                val layer = if (t.flags and Flag.TUNNEL != 0) 0 else if (t.flags and Flag.BRIDGE != 0 && z >= 13) 2 else 1
                groups.getOrPut(layer * 1_000 + t.detail * 10 + (if (t.flags and Flag.LINK != 0) 1 else 0) + (if (t.flags and Flag.PRIVATE != 0) 2 else 0)) { ArrayList() } += Way(at, t)
            }
        }
        val order = RoadClass.entries.indices.reversed().filter { it != RoadClass.FERRY.ordinal }
        for (layer in 0..2) for (pass in 0..1) {
            for (c in order) for (extra in 3 downTo 0) {
                val g = groups[layer * 1_000 + c * 10 + extra] ?: continue
                val road = RoadClass.entries[c]
                val w = MapStyle.width(road, extra and 1 != 0, z).toFloat() * d
                if (w <= 0f) continue
                val narrow = c >= RoadClass.TRACK.ordinal && road != RoadClass.PEDESTRIAN
                if (pass == 0) {
                    // Thin lines have no edge; it would only make them muddy.
                    if (narrow || w < 2.2f * d) continue
                    g.forEach { path(p, it.at, it.t.rings[0], false) }
                    p.stroke(w + (if (layer == 2) 2.6f else 1.6f) * d, style.casing)
                } else {
                    g.forEach { path(p, it.at, it.t.rings[0], false) }
                    val color = style.road(road).let { if (layer == 0) mix(it, style.land, 0.55f) else if (extra >= 2) mix(it, style.land, 0.35f) else it }
                    when (road) {
                        RoadClass.STEPS -> p.stroke(w * 1.6f, color, 1.2f * d, 1.2f * d)
                        RoadClass.FOOTWAY, RoadClass.PATH, RoadClass.CYCLEWAY -> p.stroke(w, color, 3f * d, 2.4f * d)
                        RoadClass.TRACK -> p.stroke(w, color, 6f * d, 2.4f * d)
                        else -> p.stroke(w, color)
                    }
                }
            }
        }
        if (z >= 9) {
            simple(DrawKind.RAIL, lerp(z, 9.0, 0.8, 17.0, 3.0), style.rail, 0f, 0f, 9.0)
            if (z >= 13.5) simple(DrawKind.RAIL, lerp(z, 13.5, 0.6, 17.0, 1.6), style.casing, 5f, 5f, 13.5)
        }
        simple(DrawKind.TRAM_LINE, 1.2f, style.metro, 0f, 0f, 13.5)
        simple(DrawKind.METRO_LINE, lerp(z, 11.0, 1.0, 16.0, 2.4), style.metro, 6f, 3f, 11.0)
        simple(DrawKind.CABLE_CAR, 1f, style.rail, 7f, 3f, 13.0)
        if (z >= 16.3) for ((_, g) in groups) for (w in g) if (w.t.flags and Flag.ONEWAY != 0) arrows(p, w.at, w.t, style, d, MapStyle.width(RoadClass.entries[w.t.detail], w.t.flags and Flag.LINK != 0, z).toFloat() * d)
    }

    private fun mix(a: Int, b: Int, part: Float): Int {
        fun m(s: Int) = ((a ushr s and 255) * (1 - part) + (b ushr s and 255) * part).toInt() shl s
        return (0xFF shl 24) or m(16) or m(8) or m(0)
    }

    /** Small arrows on a one-way street, every hundred dp or so. */
    private fun arrows(p: MapPainter, at: Place, t: Drawn, style: MapStyle, d: Float, width: Float) {
        if (width < 5 * d) return
        val r = t.rings[0]; val step = 110 * d
        var due = step / 2; val l = min(width * 0.32f, 4.5f * d)
        for (i in 1 until r.size / 2) {
            val ax = at.sx(r[i * 2 - 2], r[i * 2 - 1]); val ay = at.sy(r[i * 2 - 2], r[i * 2 - 1]); val bx = at.sx(r[i * 2], r[i * 2 + 1]); val by = at.sy(r[i * 2], r[i * 2 + 1])
            val len = hypot(bx - ax, by - ay)
            if (len < 0.01f) continue
            val back = if (t.flags and Flag.REVERSE != 0) -1 else 1
            val ux = (bx - ax) / len * back; val uy = (by - ay) / len * back
            while (due < len) {
                val x = ax + (bx - ax) * due / len; val y = ay + (by - ay) * due / len
                p.moveTo(x - ux * l - uy * l, y - uy * l + ux * l); p.lineTo(x + ux * l * 0.7f, y + uy * l * 0.7f); p.lineTo(x - ux * l + uy * l, y - uy * l - ux * l)
                due += step
            }
            due -= len
        }
        p.stroke(1.3f * d, mix(style.road(RoadClass.entries[t.detail]), style.text, 0.55f))
    }

    private fun routes(view: MapView, style: MapStyle, p: MapPainter, routes: List<MapOverlay.RouteLine>, d: Float) {
        for (r in routes.sortedBy { it.chosen }) {
            val w = lerp(view.zoom, 6.0, 4.0, 17.0, 8.5) * d
            fun trace(from: Int, to: Int) {
                var lx = 0f; var ly = 0f; var out = true; var first = true
                for (i in from..to) {
                    val wx = Geo.x(r.line[i * 2 + 1] / 1e6); val wy = Geo.y(r.line[i * 2] / 1e6)
                    val x = view.screenX(wx, wy); val y = view.screenY(wx, wy)
                    // A long way leaves the screen; the far parts need not be drawn.
                    val far = x < -400 || y < -400 || x > view.width + 400 || y > view.height + 400
                    if (first) { p.moveTo(x, y); first = false; lx = x; ly = y; out = far; continue }
                    if (abs(x - lx) + abs(y - ly) < 1.2f && i < to) continue
                    if (far && out) p.moveTo(x, y) else p.lineTo(x, y)
                    lx = x; ly = y; out = far
                }
            }
            val last = r.line.size / 2 - 1
            val walked = r.walked.coerceIn(0, last)
            if (r.chosen) {
                if (walked > 0) { trace(0, walked); p.stroke(w, if (style.night) 0xFF4A5262.toInt() else 0xFFA9B2C0.toInt()) }
                if (r.foot) { trace(walked, last); p.stroke(w * 0.8f, ROUTE, 0.5f * d, w * 1.35f) }
                else { trace(walked, last); p.stroke(w + 3 * d, if (style.night) 0xFF0B2E73.toInt() else 0xFF1B4FB8.toInt()); trace(walked, last); p.stroke(w, ROUTE) }
            } else { trace(0, last); p.stroke(w + 2 * d, style.casing); trace(0, last); p.stroke(w * 0.9f, if (style.night) 0xFF6C7A92.toInt() else 0xFF9DB2D6.toInt()) }
        }
    }

    // ---- names and signs ----

    private fun labels(places: List<Place>, view: MapView, style: MapStyle, p: MapPainter, z: Double, d: Float, over: MapOverlay, calm: Boolean): List<MapSpot> {
        val room = Room(view.width, view.height, 64 * d)
        val spots = ArrayList<MapSpot>()
        // Pins come last (on top) but their place is kept free first.
        for (pin in over.pins) { val (x, y) = view.screen(pin.at); room.take(Box(x - 16 * d, y - 38 * d, x + 16 * d, y + 4 * d)) }

        class Dot(val at: Place, val t: Drawn, val x: Float, val y: Float, val kind: PlaceKind)
        val dots = ArrayList<Dot>()
        for (at in places) for (t in at.ready.tile.things) if (t.kind.type == DrawType.POINT) {
            val x = at.sx(t.rings[0][0], t.rings[0][1]); val y = at.sy(t.rings[0][0], t.rings[0][1])
            if (x < 0 || y < 0 || x > view.width || y > view.height) continue
            dots += Dot(at, t, x, y, PlaceKind.entries[t.detail])
        }
        // Settlements first, the big ones before the small ones.
        for (o in dots.filter { it.t.kind == DrawKind.PLACE }.sortedWith(compareBy<Dot> { townOrder(it.kind) }.thenByDescending { it.t.flags }.thenBy { it.t.name })) {
            if (z < o.kind.zoom || calm && o.kind == PlaceKind.QUARTER) continue
            val size = townSize(o.kind, z) * d
            if (size <= 0) continue
            val city = o.kind == PlaceKind.CITY || o.kind == PlaceKind.PROVINCE || o.kind == PlaceKind.DISTRICT
            val text = name(o.t.name); val lines = split(text)
            val bold = city
            val w = lines.maxOf { p.textWidth(it, size, bold) }; val h = size * 1.2f * lines.size
            val b = Box(o.x - w / 2 - 4 * d, o.y - h / 2 - 2 * d, o.x + w / 2 + 4 * d, o.y + h / 2 + 2 * d)
            if (!inside(b, view) || !room.free(b)) continue
            room.take(b)
            lines.forEachIndexed { i, l -> p.text(l, o.x, o.y + (i - (lines.size - 1) / 2f) * size * 1.2f, size, bold, if (city) style.text else style.dimText, style.halo) }
            spots += MapSpot(o.x, o.y, max(w / 2, 14 * d), o.kind, text, view.at(o.x, o.y))
        }
        shields(places, view, style, p, z, d, room)
        val important = { o: Dot -> o.t.flags >= 60 || o.kind.zoom < 14 }
        val pois = if (z < 9) emptyList() else dots.filter { it.t.kind == DrawKind.POI }.sortedWith(compareByDescending<Dot> { it.t.flags + (if (it.kind.group == PlaceGroup.HEALTH) 6 else 0) }.thenBy { it.t.name }.thenBy { it.x })
        for (o in pois) if (important(o)) poi(o.t, o.kind, o.x, o.y, view, style, p, z, d, room, spots, calm)
        if (z >= 11) roadNames(places, view, style, p, z, d, room)
        for (o in pois) if (!important(o)) poi(o.t, o.kind, o.x, o.y, view, style, p, z, d, room, spots, calm)
        for (pin in over.pins) pin(view, p, pin, d, style)
        return spots
    }

    private fun inside(b: Box, v: MapView) = b.x0 > 0 && b.y0 > 0 && b.x1 < v.width && b.y1 < v.height

    private fun townOrder(k: PlaceKind) = when (k) { PlaceKind.CITY, PlaceKind.PROVINCE -> 0; PlaceKind.DISTRICT -> 1; PlaceKind.TOWN -> 2; PlaceKind.ISLAND -> 3; PlaceKind.SUBURB -> 4; PlaceKind.VILLAGE -> 5; PlaceKind.QUARTER -> 6; else -> 7 }

    /** Text size in dp; a big town's name goes away again where only its streets are of use. */
    private fun townSize(k: PlaceKind, z: Double): Float = when (k) {
        PlaceKind.CITY -> if (z > 14.5) 0f else lerp(z, 5.0, 11.0, 11.0, 19.0)
        PlaceKind.PROVINCE -> 0f // the city of the same name stands for it
        PlaceKind.DISTRICT -> if (z > 15) 0f else lerp(z, 8.0, 10.5, 13.0, 16.0)
        PlaceKind.TOWN -> if (z > 15.5) 0f else lerp(z, 9.0, 10.0, 13.0, 14.0)
        PlaceKind.VILLAGE -> if (z > 17) 0f else lerp(z, 11.0, 10.0, 15.0, 13.0)
        PlaceKind.SUBURB -> if (z > 17) 0f else lerp(z, 12.0, 11.0, 15.0, 13.5)
        PlaceKind.QUARTER -> if (z > 17.5) 0f else lerp(z, 13.5, 10.0, 16.0, 12.5)
        else -> lerp(z, 11.0, 10.0, 15.0, 12.0)
    }

    /** A long name in two lines of about the same length. */
    private fun split(s: String): List<String> {
        if (s.length < 16 || ' ' !in s) return listOf(s)
        val mid = s.length / 2
        val i = s.indices.filter { s[it] == ' ' }.minBy { abs(it - mid) }
        return listOf(s.substring(0, i), s.substring(i + 1))
    }

    private fun poi(t: Drawn, kind: PlaceKind, x: Float, y: Float, view: MapView, style: MapStyle, p: MapPainter, z: Double, d: Float, room: Room, spots: MutableList<MapSpot>, calm: Boolean) {
        val from = kind.zoom - ((t.flags - 45) / 25.0).coerceIn(-0.5, 1.2)
        if (z < from) return
        if (calm && kind != PlaceKind.FUEL && kind != PlaceKind.HOSPITAL && kind != PlaceKind.CHARGING && kind != PlaceKind.PARKING && kind != PlaceKind.REST_AREA && kind != PlaceKind.POLICE) return
        val text = name(t.name)
        val size = (if (z >= 17) 11.5f else 11f) * d
        val icon = MapIcons.of(kind)
        val color = style.group(kind.group)
        if (icon == null) {
            // Water, bridges: only the name.
            val w = p.textWidth(text, size, false)
            val b = Box(x - w / 2 - 3 * d, y - size * 0.7f, x + w / 2 + 3 * d, y + size * 0.7f)
            if (text.isEmpty() || !inside(b, view) || !room.free(b)) return
            room.take(b); p.text(text, x, y, size, false, if (kind == PlaceKind.WATER) style.waterText else style.dimText, style.halo)
            spots += MapSpot(x, y, max(w / 2, 14 * d), kind, text, view.at(x, y))
            return
        }
        val small = kind == PlaceKind.BUS_STOP
        val r = (if (small) 7f else if (z >= 16) 10.5f else 9.5f) * d
        val b = Box(x - r - 2 * d, y - r - 2 * d, x + r + 2 * d, y + r + 2 * d)
        if (!inside(b, view) || !room.free(b)) return
        room.take(b)
        disc(p, x, y, r + 1.2f * d); p.fill(style.halo)
        disc(p, x, y, r); p.fill(color)
        icon(p, icon, x, y, r * 1.35f, 0xFFFFFFFF.toInt())
        spots += MapSpot(x, y, max(r, 16 * d), kind, text, view.at(x, y))
        if (text.isEmpty() || small && z < 17.6) return
        // The name goes to the right, below, to the left or above, wherever there is room; else the sign stands alone.
        val lines = split(text)
        val w = lines.maxOf { p.textWidth(it, size, false) }; val h = size * 1.15f * lines.size
        val textColor = if (kind.group == PlaceGroup.NATURE) style.greenText else if (style.night) mix(color, 0xFFFFFFFF.toInt(), 0.45f) else mix(color, 0xFF000000.toInt(), 0.3f)
        for ((cx, cy) in listOf(x + r + 4 * d + w / 2 to y, x to y + r + 3 * d + h / 2, x - r - 4 * d - w / 2 to y, x to y - r - 3 * d - h / 2)) {
            val tb = Box(cx - w / 2 - 1.5f * d, cy - h / 2, cx + w / 2 + 1.5f * d, cy + h / 2)
            if (!inside(tb, view) || !room.free(tb)) continue
            room.take(tb)
            lines.forEachIndexed { i, l -> p.text(l, cx, cy + (i - (lines.size - 1) / 2f) * size * 1.15f, size, false, textColor, style.halo) }
            break
        }
    }

    private fun disc(p: MapPainter, x: Float, y: Float, r: Float) {
        for (i in 0 until 24) { val a = i * PI / 12; val px = x + r * kotlin.math.cos(a).toFloat(); val py = y + r * kotlin.math.sin(a).toFloat(); if (i == 0) p.moveTo(px, py) else p.lineTo(px, py) }
        p.close()
    }

    private val icons = HashMap<String, List<FloatArray>>()
    private fun icon(p: MapPainter, name: String, x: Float, y: Float, size: Float, color: Int) {
        for (r in icons.getOrPut(name) { MapIcons.rings(name) }) {
            for (i in 0 until r.size / 2) { val px = x + (r[i * 2] / 24 - 0.5f) * size; val py = y + (r[i * 2 + 1] / 24 - 0.5f) * size; if (i == 0) p.moveTo(px, py) else p.lineTo(px, py) }
            p.close()
        }
        p.fill(color)
    }

    /** The number signs of big roads: green for motorways, blue for state roads, as beside the real road. */
    private fun shields(places: List<Place>, view: MapView, style: MapStyle, p: MapPainter, z: Double, d: Float, room: Room) {
        if (z < 6.5) return
        val seen = HashMap<String, ArrayList<Pair<Float, Float>>>()
        val lowest = if (z < 8) RoadClass.MOTORWAY else if (z < 9.5) RoadClass.TRUNK else if (z < 11.5) RoadClass.PRIMARY else RoadClass.SECONDARY
        val size = 9.5f * d
        for (c in 0..lowest.ordinal) for (at in places) for (t in at.ready.named) {
            if (t.detail != c || t.kind != DrawKind.ROAD || t.flags and Flag.LINK != 0) continue
            val ref = RoadLabel.of(name(t.name)).ref.substringBefore(';').trim()
            if (ref.isEmpty() || ref.length > 7) continue
            val r = t.rings[0]
            var i = r.size / 4
            // The middle of the line, or the point nearest to it that is on the screen.
            val onScreen = (0 until r.size / 2).filter { k -> val x = at.sx(r[k * 2], r[k * 2 + 1]); val y = at.sy(r[k * 2], r[k * 2 + 1]); x > 24 * d && y > 24 * d && x < view.width - 24 * d && y < view.height - 24 * d }
            if (onScreen.isEmpty()) continue
            i = onScreen.minBy { abs(it - i) }
            val x = at.sx(r[i * 2], r[i * 2 + 1]); val y = at.sy(r[i * 2], r[i * 2 + 1])
            val near = seen.getOrPut(ref) { ArrayList() }
            if (near.any { hypot(it.first - x, it.second - y) < 190 * d }) continue
            val w = p.textWidth(ref, size, true) / 2 + 4 * d; val h = size * 0.5f + 3 * d
            val b = Box(x - w, y - h, x + w, y + h)
            if (!room.free(b)) continue
            room.take(b); near += x to y
            fun plate(g: Float, color: Int) {
                val q = 2.5f * d
                p.moveTo(x - w - g + q, y - h - g); p.lineTo(x + w + g - q, y - h - g); p.lineTo(x + w + g, y - h - g + q); p.lineTo(x + w + g, y + h + g - q); p.lineTo(x + w + g - q, y + h + g)
                p.lineTo(x - w - g + q, y + h + g); p.lineTo(x - w - g, y + h + g - q); p.lineTo(x - w - g, y - h - g + q); p.close(); p.fill(color)
            }
            val motorway = ref.startsWith("O") || ref.startsWith("E")
            plate(1f * d, 0xFFFFFFFF.toInt()); plate(0f, if (ref.startsWith("O")) 0xFF1B7A3E.toInt() else if (motorway) 0xFF2F6B3A.toInt() else 0xFF1F55A5.toInt())
            p.text(ref, x, y, size, true, 0xFFFFFFFF.toInt(), 0)
        }
    }

    private fun roadNames(places: List<Place>, view: MapView, style: MapStyle, p: MapPainter, z: Double, d: Float, room: Room) {
        class Line(val at: Place, val t: Drawn, val text: String)
        val all = ArrayList<Line>()
        for (at in places) for (t in at.ready.named) {
            val river = t.kind == DrawKind.RIVER || t.kind == DrawKind.STREAM
            if (!river && t.kind != DrawKind.ROAD && t.kind != DrawKind.FERRY_LINE) continue
            if (!river) {
                val c = RoadClass.entries[t.detail]
                if (z < when (c) { RoadClass.MOTORWAY, RoadClass.TRUNK, RoadClass.PRIMARY -> 12.5; RoadClass.SECONDARY -> 13.3; RoadClass.TERTIARY -> 14.0; RoadClass.FERRY -> 11.0; else -> 15.0 }) continue
                if (t.flags and Flag.LINK != 0) continue
            } else if (z < 12) continue
            val text = if (river) name(t.name) else RoadLabel.of(name(t.name)).name
            if (text.isNotEmpty()) all += Line(at, t, text)
        }
        all.sortWith(compareBy<Line> { if (it.t.kind == DrawKind.ROAD) it.t.detail else 30 }.thenBy { it.text })
        val seen = HashMap<String, ArrayList<Pair<Float, Float>>>()
        for (l in all) {
            val river = l.t.kind != DrawKind.ROAD && l.t.kind != DrawKind.FERRY_LINE
            val big = l.t.kind == DrawKind.ROAD && l.t.detail <= RoadClass.TERTIARY.ordinal
            val size = (if (big) lerp(z, 13.0, 10.5, 17.0, 13.0) else lerp(z, 15.0, 10.0, 18.0, 12.5)) * d
            val w = p.textWidth(l.text, size, false)
            val near = seen.getOrPut(l.text) { ArrayList() }
            val r = l.t.rings[0]; val n = r.size / 2
            val xs = FloatArray(n) { l.at.sx(r[it * 2], r[it * 2 + 1]) }; val ys = FloatArray(n) { l.at.sy(r[it * 2], r[it * 2 + 1]) }
            // Stretches that are straight enough for the whole name.
            var a = 0
            while (a < n - 1) {
                var b = a + 1
                while (b < n - 1 && straight(xs, ys, a, b + 1, size * 0.45f)) b++
                val len = hypot(xs[b] - xs[a], ys[b] - ys[a])
                if (len >= w * 1.02f) {
                    // On a long stretch the name comes again.
                    val count = (len / (260 * d)).toInt().coerceIn(1, 6)
                    for (q in 0 until count) {
                        val f = (q + 0.5f) / count
                        val x = xs[a] + (xs[b] - xs[a]) * f; val y = ys[a] + (ys[b] - ys[a]) * f
                        if (x < 0 || y < 0 || x > view.width || y > view.height || near.any { hypot(it.first - x, it.second - y) < 220 * d }) continue
                        var angle = atan2(ys[b] - ys[a], xs[b] - xs[a]) * 180 / PI.toFloat()
                        if (angle > 90) angle -= 180 else if (angle < -90) angle += 180
                        // The name's boxes along the line, so a slanting name does not claim a big square.
                        val parts = max(1, (w / (size * 1.6f)).toInt()); val ux = (xs[b] - xs[a]) / len; val uy = (ys[b] - ys[a]) / len
                        val boxes = List(parts) { i -> val o = ((i + 0.5f) / parts - 0.5f) * w; Box(x + ux * o - size * 0.75f, y + uy * o - size * 0.75f, x + ux * o + size * 0.75f, y + uy * o + size * 0.75f) }
                        if (boxes.any { !room.free(it) }) continue
                        boxes.forEach(room::take); near += x to y
                        p.text(l.text, x, y, size, false, if (river) style.waterText else if (big) style.text else style.dimText, style.halo, angle)
                    }
                }
                a = b
            }
        }
    }

    private fun straight(xs: FloatArray, ys: FloatArray, a: Int, b: Int, off: Float): Boolean {
        val dx = xs[b] - xs[a]; val dy = ys[b] - ys[a]; val len = hypot(dx, dy)
        if (len < 1f) return false
        for (i in a + 1 until b) {
            if (abs((xs[i] - xs[a]) * dy - (ys[i] - ys[a]) * dx) / len > off) return false
            val along = ((xs[i] - xs[a]) * dx + (ys[i] - ys[a]) * dy) / len
            if (along < 0 || along > len) return false
        }
        return true
    }

    private fun pin(view: MapView, p: MapPainter, pin: MapOverlay.Pin, d: Float, style: MapStyle) {
        val (x, y) = view.screen(pin.at)
        if (x < -40 * d || y < -10 * d || x > view.width + 40 * d || y > view.height + 60 * d) return
        val color = when (pin.look) {
            MapOverlay.PinLook.START -> 0xFF2EA36A.toInt(); MapOverlay.PinLook.STOP -> 0xFFE8833A.toInt(); MapOverlay.PinLook.END -> 0xFFEF2D38.toInt()
            MapOverlay.PinLook.HOME, MapOverlay.PinLook.WORK -> 0xFF4D5BFF.toInt(); MapOverlay.PinLook.CAR, MapOverlay.PinLook.MARK -> 0xFF8A4DFF.toInt(); else -> 0xFFEF2D38.toInt()
        }
        // A drop: a disc that runs into a point at the place itself.
        fun drop(g: Float, c: Int) {
            val r = 13 * d + g; val cy = y - 24 * d
            for (i in 0..20) { val a = (150 + i * 12.0) * PI / 180; val px = x + r * kotlin.math.cos(a).toFloat(); val py = cy + r * kotlin.math.sin(a).toFloat(); if (i == 0) p.moveTo(px, py) else p.lineTo(px, py) }
            p.lineTo(x, y + g); p.close(); p.fill(c)
        }
        drop(1.6f * d, 0xFFFFFFFF.toInt()); drop(0f, color)
        val sign = when (pin.look) { MapOverlay.PinLook.HOME -> "home"; MapOverlay.PinLook.WORK -> "work"; MapOverlay.PinLook.CAR -> "local_parking"; MapOverlay.PinLook.MARK -> "star"; MapOverlay.PinLook.END -> "sports_score"; else -> null }
        if (sign != null) icon(p, sign, x, y - 24 * d, 17 * d, 0xFFFFFFFF.toInt())
        else if (pin.text.isNotEmpty()) p.text(pin.text, x, y - 24 * d, 12 * d, true, 0xFFFFFFFF.toInt(), 0)
        else { disc(p, x, y - 24 * d, 4.5f * d); p.fill(0xFFFFFFFF.toInt()) }
    }

    private companion object {
        const val KEPT = 80
        val ROUTE = 0xFF3B82F6.toInt()
    }
}
