package io.github.ahmetdurmus1218.jarvis.core.map

import io.github.ahmetdurmus1218.jarvis.core.map.RickMap.Section
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln

/** A place that can be found, shown and driven to. [area]: "Kadıköy, İstanbul". */
data class Place(val name: String, val kind: PlaceKind, val at: LatLon, val area: String = "", val phone: String = "", val hours: String = "", val street: String = "", val id: Int = -1) {
    val title: String get() = name.ifEmpty { kind.label }
    val line: String get() = listOf(if (name.isEmpty() || kind.settlement || kind == PlaceKind.STREET) "" else kind.label, street, area).filter { it.isNotEmpty() }.joinToString(" · ")
}

/** The words of names, the same way when the map is made and when it is searched. */
object PlaceWords {
    private val SAME = mapOf(
        "cd" to "cadde", "cad" to "cadde", "caddesi" to "cadde", "sk" to "sokak", "sok" to "sokak", "sokagi" to "sokak",
        "blv" to "bulvar", "bulv" to "bulvar", "bulvari" to "bulvar", "mah" to "mahalle", "mh" to "mahalle", "mahallesi" to "mahalle",
        "mey" to "meydan", "meydani" to "meydan", "hst" to "hastane", "hastanesi" to "hastane", "eczanesi" to "eczane", "unv" to "universite", "uni" to "universite",
        "universitesi" to "universite", "havaalani" to "havalimani", "camii" to "cami", "camisi" to "cami", "yolu" to "yol", "koyu" to "koy", "parki" to "park",
        "istasyonu" to "istasyon", "duragi" to "durak", "iskelesi" to "iskele", "muzesi" to "muze", "kalesi" to "kale", "koprusu" to "kopru",
        "otogari" to "otogar", "lisesi" to "lise", "okulu" to "okul", "belediyesi" to "belediye", "carsisi" to "carsi", "plaji" to "plaj", "golu" to "gol",
        "istanbul" to "istanbul",
    )

    fun tokens(text: String): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        fun end() { if (sb.isNotEmpty()) { val w = sb.toString(); out += SAME[w] ?: w; sb.clear() } }
        for (c in Turkish.normalize(text)) if (c in 'a'..'z' || c in '0'..'9') sb.append(c) else if (c.isLetterOrDigit()) sb.append(c) else end()
        end()
        return out
    }
}

/** Finds places by name, by kind near a spot, and says where a spot is. All of it reads only the map file. */
class Places(private val map: RickMap) {
    private val entriesFrom = map.start(Section.ENTRIES)
    val count: Int = (map.size(Section.ENTRIES) / ENTRY_BYTES).toInt()
    private val tokenCount = map.ints(Section.TOKEN_INDEX) / 3

    private fun field(id: Int, f: Int) = map.bytes.i32(entriesFrom + id.toLong() * ENTRY_BYTES + f * 4)
    private fun kindOf(id: Int) = PlaceKind.entries.getOrElse(field(id, 5) and 0xff) { PlaceKind.OTHER }
    /** 0..100: how likely people mean this one (city size, fame). */
    private fun rankOf(id: Int) = (field(id, 5) ushr 8) and 0xff
    private fun at(id: Int) = LatLon.e6(field(id, 0), field(id, 1))

    operator fun get(id: Int): Place {
        val extra = map.text(field(id, 4)).split('\u0001')
        return Place(map.text(field(id, 2)), kindOf(id), at(id), map.text(field(id, 3)), extra.getOrElse(0) { "" }, extra.getOrElse(1) { "" }, extra.getOrElse(2) { "" }, id)
    }

    private fun token(i: Int): String = map.varint(Section.TOKENS, map.int(Section.TOKEN_INDEX, i * 3).toLong() and 0xffffffffL) { n, at -> map.part(Section.TOKENS, at.toInt(), n).decodeToString() }

    private fun lowerBound(w: String): Int {
        var lo = 0; var hi = tokenCount
        while (lo < hi) { val m = (lo + hi) ushr 1; if (token(m) < w) lo = m + 1 else hi = m }
        return lo
    }

    private fun postings(i: Int, into: MutableCollection<Int>, most: Int) {
        val n = map.sane(minOf(map.int(Section.TOKEN_INDEX, i * 3 + 2), most), MOST)
        val c = MapCursor(map.part(Section.POSTINGS, map.int(Section.TOKEN_INDEX, i * 3 + 1), n * 5))
        var id = 0
        repeat(n) { id += c.uint(); into += id }
    }

    /** The numbers of entries with a word [w] (or starting with it), the likeliest first. */
    private fun withWord(w: String, prefix: Boolean): IntArray {
        val i0 = lowerBound(w)
        val exact = i0 < tokenCount && token(i0) == w
        val out = HashSet<Int>()
        if (exact) postings(i0, out, MOST)
        if (prefix || !exact) {
            var i = if (exact) i0 + 1 else i0
            var seen = 0
            while (i < tokenCount && token(i).startsWith(w) && seen++ < 3_000 && out.size < MOST) { postings(i, out, if (w.length < 3) 60 else MOST); i++ }
        }
        if (out.isEmpty() && w.length >= 4) for (near in misspelt(w)) postings(near, out, MOST)
        return out.toIntArray().also { it.sort() }
    }

    /** Words one slip away ("kadikoi" → "kadikoy"), starting with the same letter. */
    private fun misspelt(w: String): List<Int> {
        val out = ArrayList<Int>()
        // The first two letters are nearly always right; otherwise only the first.
        for (head in listOf(w.take(2), w.take(1))) {
            var i = lowerBound(head)
            while (i < tokenCount) {
                val t = token(i)
                if (!t.startsWith(head)) break
                if (abs(t.length - w.length) <= 1 && oneSlip(t, w)) out += i
                i++
            }
            if (out.isNotEmpty()) break
        }
        return out.take(20)
    }

    private fun oneSlip(a: String, b: String): Boolean {
        var i = 0
        while (i < a.length && i < b.length && a[i] == b[i]) i++
        var x = a.length; var y = b.length
        while (x > i && y > i && a[x - 1] == b[y - 1]) { x--; y-- }
        if (x - i <= 1 && y - i <= 1) return true
        return x - i == 2 && y - i == 2 && a[i] == b[i + 1] && a[i + 1] == b[i]
    }

    /** Places for what was typed so far, best first. [near]: what is on screen or where the user is. */
    fun find(text: String, near: LatLon? = null, limit: Int = 20): List<Place> {
        val words = PlaceWords.tokens(text).ifEmpty { return emptyList() }
        PlaceKind.ofWords(Turkish.normalize(text))?.let { kind -> if (near != null) { val close = nearest(kind, near, limit, 40_000.0); if (close.isNotEmpty()) return close.map { it.first } } }
        val typing = !text.endsWith(' ')
        // A single misheard or extra word must not hide everything: it is dropped when nothing has all of them.
        val lists = words.mapIndexed { i, w -> withWord(w, prefix = i == words.size - 1 && typing || w.length >= 4) }
        var ids = meet(lists)
        if (ids.isEmpty() && lists.size > 1) {
            val fallback = lists.indices.map { skip -> meet(lists.filterIndexed { i, _ -> i != skip }) }.filter { it.isNotEmpty() }
            ids = fallback.minByOrNull { it.size } ?: return emptyList()
        }
        val asked = words.joinToString(" ")
        val scored = ids.take(4_000).map { it to score(it, asked, words, near) }.sortedByDescending { it.second }
        val out = ArrayList<Place>()
        for ((id, _) in scored) {
            val p = get(id)
            // One long street is one answer, not five pieces of it.
            if (out.any { it.name == p.name && it.kind == p.kind && it.area == p.area && Geo.meters(it.at, p.at) < 3_000 }) continue
            out += p
            if (out.size == limit) break
        }
        return out
    }

    private fun meet(lists: List<IntArray>): IntArray {
        var cur = (lists.minByOrNull { it.size } ?: return IntArray(0))
        for (l in lists) if (l !== cur) cur = cur.filter { l.asList().binarySearch(it) >= 0 }.toIntArray()
        return cur
    }

    private fun score(id: Int, asked: String, words: List<String>, near: LatLon?): Double {
        val own = PlaceWords.tokens(map.text(field(id, 2)))
        val name = own.joinToString(" ")
        val kind = kindOf(id)
        var s = rankOf(id).toDouble()
        s += when {
            name == asked -> 70.0
            own.size == words.size + 1 && own.last() in OF_NAME && own.dropLast(1) == words -> 66.0 // "erciyes": Erciyes Dağı, "taksim": Taksim Meydanı
            own.isNotEmpty() && words.containsAll(own) -> 55.0 // "moda caddesi kadıköy": the rest names the area
            name.startsWith(asked) -> 40.0
            words.first() == own.firstOrNull() -> 25.0
            own.any { o -> words.any { o.startsWith(it) } } -> 10.0
            else -> -40.0 // only its district matched
        }
        if (own.size > words.size) s -= (own.size - words.size) * 2.0
        if (kind == PlaceKind.BUS_STOP) s -= 12
        if (near != null) s -= ln(1 + Geo.meters(near, at(id)) / 1_500) * (when (kind) { PlaceKind.CITY, PlaceKind.PROVINCE -> 3; PlaceKind.DISTRICT, PlaceKind.PEAK -> 6; else -> 9 })
        return s
    }

    /** The nearest places of [kind], with their distance in a straight line. */
    fun nearest(kind: PlaceKind, p: LatLon, limit: Int = 10, within: Double = 200_000.0): List<Pair<Place, Double>> {
        val from = map.int(Section.KIND_INDEX, kind.ordinal * 2); val n = map.int(Section.KIND_INDEX, kind.ordinal * 2 + 1)
        val base = map.start(Section.KINDS) + from.toLong() * 12
        fun lat(i: Int) = map.bytes.i32(base + i * 12L)
        var lo = 0; var hi = n
        while (lo < hi) { val m = (lo + hi) ushr 1; if (lat(m) < p.latE6) lo = m + 1 else hi = m }
        // Outward from the same latitude; stops when the latitude alone is already too far.
        val best = ArrayList<Pair<Int, Double>>()
        var up = lo; var down = lo - 1
        val perLat = Geo.DEGREE_M / 1e6
        val perLon = perLat * cos(p.lat * kotlin.math.PI / 180)
        var worst = within
        while (up < n || down >= 0) {
            val du = if (up < n) (lat(up) - p.latE6) * perLat else Double.MAX_VALUE
            val dd = if (down >= 0) (p.latE6 - lat(down)) * perLat else Double.MAX_VALUE
            if (minOf(du, dd) > worst) break
            val i = if (du <= dd) up++ else down--
            val dx = (map.bytes.i32(base + i * 12L + 4) - p.lonE6) * perLon
            if (abs(dx) > worst) continue
            val d = kotlin.math.hypot(dx, minOf(du, dd))
            if (d > worst) continue
            val spot = best.binarySearchBy(d) { it.second }.let { if (it < 0) -it - 1 else it }
            best.add(spot, map.bytes.i32(base + i * 12L + 8) to d)
            if (best.size > limit) best.removeAt(best.size - 1)
            if (best.size == limit) worst = best.last().second
        }
        return best.map { get(it.first) to it.second }
    }

    // ---- where a spot is ----

    class Area(val level: Int, val name: String)

    /** Province, district and quarter around [p], the largest first. */
    fun areas(p: LatLon): List<Area> {
        val n = (map.size(Section.AREA_INDEX) / AREA_BYTES).toInt()
        val base = map.start(Section.AREA_INDEX)
        val lat = p.latE6; val lon = p.lonE6
        val out = ArrayList<Area>()
        for (i in 0 until n) {
            val r = base + i.toLong() * AREA_BYTES
            if (map.bytes.i32(r + 8) > lon || map.bytes.i32(r + 12) > lat || map.bytes.i32(r + 16) < lon || map.bytes.i32(r + 20) < lat) continue
            if (inside(map.bytes.i32(r + 24), map.bytes.i32(r + 28), lat, lon)) out += Area(map.bytes.i32(r), map.text(map.bytes.i32(r + 4)))
        }
        return out.sortedBy { it.level }
    }

    private fun inside(at: Int, length: Int, lat: Int, lon: Int): Boolean {
        val c = MapCursor(map.part(Section.AREAS, at, length))
        var odd = false
        repeat(c.uint()) {
            val n = c.uint()
            var y = c.sint(); var x = c.sint()
            val y0 = y; val x0 = x
            for (k in 1..n) {
                val ny: Int; val nx: Int
                if (k < n) { ny = y + c.sint(); nx = x + c.sint() } else { ny = y0; nx = x0 }
                if ((y > lat) != (ny > lat) && lon < x + (nx - x).toDouble() * (lat - y) / (ny - y)) odd = !odd
                y = ny; x = nx
            }
        }
        return odd
    }

    /** "Moda Caddesi, Caferağa, Kadıköy, İstanbul": the street, the quarter, the district and the province. */
    data class Spot(val street: String, val quarter: String, val district: String, val province: String, val landmark: Pair<Place, Double>?) {
        val text: String get() = listOf(street, quarter, district, province).filter { it.isNotEmpty() }.distinct().joinToString(", ")
    }

    fun whereIs(p: LatLon): Spot {
        val a = areas(p)
        val street = map.roads.near(p, null, 12, 250.0).firstNotNullOfOrNull { s -> map.roads.label(s.edge).let { l -> l.name.ifEmpty { l.ref.substringBefore(';') } }.takeIf { it.isNotEmpty() } } ?: ""
        val quarter = a.lastOrNull { it.level in 8..10 }?.name
            ?: listOf(PlaceKind.QUARTER, PlaceKind.SUBURB, PlaceKind.VILLAGE).mapNotNull { nearest(it, p, 1, 2_500.0).firstOrNull() }.minByOrNull { it.second }?.first?.name ?: ""
        val mark = LANDMARKS.mapNotNull { nearest(it, p, 1, 400.0).firstOrNull() }.filter { it.first.name.isNotEmpty() }.minByOrNull { it.second }
        return Spot(street, quarter, a.firstOrNull { it.level == 6 }?.name ?: "", a.firstOrNull { it.level == 4 }?.name ?: "", mark)
    }

    companion object {
        /** What a mountain, a square … is called after its own name; people leave it out. */
        val OF_NAME = setOf("dagi", "meydani", "golu", "havalimani")
        const val ENTRY_BYTES = 24L
        const val AREA_BYTES = 32L
        private const val MOST = 400_000
        private val LANDMARKS = listOf(
            PlaceKind.HOSPITAL, PlaceKind.MOSQUE, PlaceKind.SCHOOL, PlaceKind.METRO, PlaceKind.TRAIN, PlaceKind.FERRY, PlaceKind.MALL, PlaceKind.UNIVERSITY,
            PlaceKind.MUSEUM, PlaceKind.HISTORIC, PlaceKind.TOWN_HALL, PlaceKind.FUEL, PlaceKind.PARK, PlaceKind.POLICE, PlaceKind.STADIUM, PlaceKind.BUS_TERMINAL,
        )
    }
}
