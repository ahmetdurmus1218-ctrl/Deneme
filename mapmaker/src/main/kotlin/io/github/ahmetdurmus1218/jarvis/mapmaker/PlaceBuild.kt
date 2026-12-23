package io.github.ahmetdurmus1218.jarvis.mapmaker

import io.github.ahmetdurmus1218.jarvis.core.map.Attr
import io.github.ahmetdurmus1218.jarvis.core.map.MapSink
import io.github.ahmetdurmus1218.jarvis.core.map.PlaceKind
import io.github.ahmetdurmus1218.jarvis.core.map.PlaceWords
import io.github.ahmetdurmus1218.jarvis.core.map.RoadClass
import io.github.ahmetdurmus1218.jarvis.core.map.RoadLabel
import java.util.TreeMap
import kotlin.math.ln
import kotlin.math.roundToInt

/** Which tags make which kind of place. */
object PlaceRules {
    fun kind(t: Tags): PlaceKind? {
        t["place"]?.let { p ->
            return when (p) {
                "city" -> PlaceKind.CITY
                "town" -> PlaceKind.TOWN
                "suburb", "borough", "city_district" -> PlaceKind.SUBURB
                "quarter", "neighbourhood", "neighborhood" -> PlaceKind.QUARTER
                "village" -> PlaceKind.VILLAGE
                "hamlet", "isolated_dwelling", "farm", "locality" -> if (p == "locality") null else PlaceKind.HAMLET
                "island", "islet" -> PlaceKind.ISLAND
                "square" -> PlaceKind.ATTRACTION
                else -> null
            }
        }
        if (t.has("disused", "yes") || t.has("abandoned", "yes")) return null
        t["emergency"]?.let { if (it == "assembly_point") return PlaceKind.ASSEMBLY }
        t["amenity"]?.let { a -> AMENITY[a]?.let { return it } }
        t["healthcare"]?.let { h -> return when (h) { "hospital" -> PlaceKind.HOSPITAL; "pharmacy" -> PlaceKind.PHARMACY; "dentist" -> PlaceKind.DENTIST; else -> PlaceKind.CLINIC } }
        if (t.has("shop")) return when (t["shop"]) {
            "supermarket", "convenience", "greengrocer", "butcher", "grocery" -> PlaceKind.SUPERMARKET
            "bakery", "pastry", "confectionery" -> PlaceKind.BAKERY
            "mall", "department_store" -> PlaceKind.MALL
            "hairdresser", "beauty" -> PlaceKind.HAIRDRESSER
            "car_repair", "tyres", "car_parts" -> PlaceKind.CAR_REPAIR
            "vacant", "no" -> null
            else -> PlaceKind.SHOP
        }
        t["tourism"]?.let { x -> when (x) {
            "hotel", "hostel", "guest_house", "motel", "apartment", "chalet" -> return PlaceKind.HOTEL
            "camp_site", "caravan_site" -> return PlaceKind.CAMP
            "museum", "gallery" -> return PlaceKind.MUSEUM
            "attraction", "artwork", "theme_park", "zoo", "aquarium" -> return if (x == "artwork") PlaceKind.TOWER else PlaceKind.ATTRACTION
            "viewpoint" -> return PlaceKind.VIEWPOINT
            "picnic_site" -> return PlaceKind.PICNIC
        } }
        t["aeroway"]?.let { if (it == "aerodrome") return if (t.has("iata")) PlaceKind.AIRPORT else null }
        t["railway"]?.let { r -> when (r) {
            "station", "halt" -> return if (t.has("station", "subway") || t.has("subway", "yes")) PlaceKind.METRO else PlaceKind.TRAIN
            "tram_stop" -> return PlaceKind.TRAM
        } }
        if (t.has("highway", "bus_stop")) return PlaceKind.BUS_STOP
        if (t.has("highway", "rest_area", "services")) return PlaceKind.REST_AREA
        if (t.has("public_transport", "station") && t.has("bus", "yes")) return PlaceKind.BUS_TERMINAL
        t["aerialway"]?.let { if (it == "station") return PlaceKind.CABLE_CAR }
        t["historic"]?.let { h -> return when (h) {
            "castle", "ruins", "archaeological_site", "fort", "monastery", "city_gate", "aqueduct", "caravanserai", "bridge", "tomb", "building", "manor", "church", "mosque" -> PlaceKind.HISTORIC
            "monument", "memorial" -> PlaceKind.TOWER
            else -> null
        } }
        t["leisure"]?.let { l -> when (l) {
            "park", "garden", "nature_reserve" -> return PlaceKind.PARK
            "playground" -> return PlaceKind.PLAYGROUND
            "beach_resort" -> return PlaceKind.BEACH
            "stadium" -> return PlaceKind.STADIUM
            "sports_centre", "fitness_centre", "swimming_pool", "sports_hall", "ice_rink", "water_park" -> return if (l == "swimming_pool" && !t.has("name")) null else PlaceKind.SPORT
            "marina" -> return PlaceKind.HARBOUR
        } }
        t["natural"]?.let { n -> when (n) {
            "peak", "volcano" -> return PlaceKind.PEAK
            "beach" -> return PlaceKind.BEACH
            "spring" -> return PlaceKind.SPRING
            "cave_entrance" -> return PlaceKind.CAVE
            "water" -> return if (t.has("name")) PlaceKind.WATER else null
            "bay", "cape", "strait" -> return PlaceKind.WATER
        } }
        if (t.has("waterway", "waterfall")) return PlaceKind.CAVE
        t["man_made"]?.let { m -> if (m == "tower" || m == "lighthouse" || m == "obelisk") return if (t.has("name")) PlaceKind.TOWER else null }
        if (t.has("landuse", "cemetery")) return PlaceKind.CEMETERY
        if (t.has("landuse", "industrial", "port") && t.has("name")) return PlaceKind.INDUSTRY
        t["office"]?.let { o -> return if (o == "government") PlaceKind.GOVERNMENT else if (o == "diplomatic") PlaceKind.EMBASSY else if (t.has("name")) PlaceKind.OFFICE else null }
        if (t.has("craft") && t.has("name")) return PlaceKind.SHOP
        if (t.has("name") && t.has("building") && !t.has("building", "yes", "house", "apartments", "residential")) return PlaceKind.OTHER
        return null
    }

    private val AMENITY = mapOf(
        "hospital" to PlaceKind.HOSPITAL, "clinic" to PlaceKind.CLINIC, "doctors" to PlaceKind.CLINIC, "pharmacy" to PlaceKind.PHARMACY, "dentist" to PlaceKind.DENTIST,
        "veterinary" to PlaceKind.VET, "police" to PlaceKind.POLICE, "fire_station" to PlaceKind.FIRE_STATION, "fuel" to PlaceKind.FUEL, "charging_station" to PlaceKind.CHARGING,
        "parking" to PlaceKind.PARKING, "car_wash" to PlaceKind.CAR_WASH, "car_rental" to PlaceKind.CAR_RENTAL, "atm" to PlaceKind.ATM, "bank" to PlaceKind.BANK,
        "bureau_de_change" to PlaceKind.EXCHANGE, "post_office" to PlaceKind.POST, "marketplace" to PlaceKind.MARKET, "restaurant" to PlaceKind.RESTAURANT, "food_court" to PlaceKind.RESTAURANT,
        "cafe" to PlaceKind.CAFE, "ice_cream" to PlaceKind.CAFE, "fast_food" to PlaceKind.FAST_FOOD, "bar" to PlaceKind.BAR, "pub" to PlaceKind.BAR, "nightclub" to PlaceKind.BAR,
        "school" to PlaceKind.SCHOOL, "kindergarten" to PlaceKind.KINDERGARTEN, "childcare" to PlaceKind.KINDERGARTEN, "university" to PlaceKind.UNIVERSITY, "college" to PlaceKind.UNIVERSITY,
        "driving_school" to PlaceKind.COURSE, "language_school" to PlaceKind.COURSE, "prep_school" to PlaceKind.COURSE, "library" to PlaceKind.LIBRARY, "cinema" to PlaceKind.CINEMA,
        "theatre" to PlaceKind.THEATRE, "arts_centre" to PlaceKind.CULTURE, "community_centre" to PlaceKind.CULTURE, "conference_centre" to PlaceKind.CULTURE, "events_venue" to PlaceKind.CULTURE,
        "townhall" to PlaceKind.TOWN_HALL, "courthouse" to PlaceKind.COURT, "embassy" to PlaceKind.EMBASSY, "bus_station" to PlaceKind.BUS_TERMINAL, "ferry_terminal" to PlaceKind.FERRY,
        "taxi" to PlaceKind.TAXI, "toilets" to PlaceKind.TOILETS, "drinking_water" to PlaceKind.SPRING, "fountain" to PlaceKind.SPRING, "recycling" to PlaceKind.RECYCLING, "grave_yard" to PlaceKind.CEMETERY,
        "monastery" to PlaceKind.CHURCH,
    )

    /** A mosque and a church are both "place_of_worship". */
    fun worship(t: Tags): PlaceKind? = if (!t.has("amenity", "place_of_worship")) null else when (t["religion"]) { "muslim" -> PlaceKind.MOSQUE; "christian" -> PlaceKind.CHURCH; "jewish" -> PlaceKind.SYNAGOGUE; else -> PlaceKind.WORSHIP }

    fun of(t: Tags): PlaceKind? = worship(t) ?: kind(t)
}

/** The places people look for: settlements, streets and points of interest, with their search words. */
class PlaceBuild(private val osm: Osm, private val roads: RoadBuild, private val areas: AreaBuild, private val texts: TextPool, private val log: (String) -> Unit = {}) {
    class Entry(val name: String, val kind: PlaceKind, val lat: Int, val lon: Int, val rank: Int, val area: String, val extra: String, val words: Set<String>)
    val entries = ArrayList<Entry>()

    /** A point of interest to draw: also those without a name (a pharmacy sign). */
    class Dot(val kind: PlaceKind, val name: String, val lat: Int, val lon: Int, val rank: Int)
    val dots = ArrayList<Dot>()

    fun build() {
        settlements()
        streets()
        points()
        crowded()
        // Important first: the number of an entry is also its order, so a list of numbers is a ranking.
        entries.sortWith(compareByDescending<Entry> { it.rank }.thenBy { it.kind }.thenBy { it.lat }.thenBy { it.lon })
        log("mountains: " + entries.filter { it.kind == PlaceKind.PEAK }.take(20).joinToString { "${it.name} ${it.rank}" } +
            "; " + entries.filter { it.name in setOf("Uludağ", "Erciyes", "Erciyes Dağı") }.joinToString { "${it.name} ${it.kind} ${it.area} ${it.rank}" })
        log("places: ${entries.size}; " + entries.groupingBy { it.kind }.eachCount().entries.sortedByDescending { it.value }.take(14).joinToString { "${it.key} ${it.value}" })
    }

    /**
     * Of two things with the same name, people mean the one where people are: Taksim is in İstanbul, not in a quarter of
     * another city. How built up a spot is comes from how many places are drawn around it (squares of about 4 km, with
     * their neighbours). Whole towns, villages and mountains keep their own rank.
     */
    private fun crowded() {
        fun cell(v: Int) = Math.floorDiv(v, 40_000)
        fun key(y: Int, x: Int) = y.toLong() shl 32 or (x.toLong() and 0xffffffffL)
        val count = HashMap<Long, Int>()
        for (e in entries) if (e.kind != PlaceKind.STREET) count.merge(key(cell(e.lat), cell(e.lon)), 1, Int::plus)
        for (i in entries.indices) {
            val e = entries[i]
            if (e.kind in OWN_RANK) continue
            var n = 0
            for (y in -1..1) for (x in -1..1) n += count[key(cell(e.lat) + y, cell(e.lon) + x)] ?: 0
            val more = (ln(n / 100.0) * 1.8).coerceIn(0.0, 9.0).roundToInt()
            if (more > 0) entries[i] = Entry(e.name, e.kind, e.lat, e.lon, (e.rank + more).coerceAtMost(100), e.area, e.extra, e.words)
        }
    }

    companion object {
        /** How far outside the roads a place may lie (millionths of a degree; about 50 km: capes, islands, bays). */
        const val BEYOND = 500_000
        private val OWN_RANK = setOf(PlaceKind.CITY, PlaceKind.PROVINCE, PlaceKind.DISTRICT, PlaceKind.TOWN, PlaceKind.VILLAGE, PlaceKind.ISLAND, PlaceKind.PEAK, PlaceKind.WATER, PlaceKind.AIRPORT)
    }

    // The source also holds the far ends of things that only touch the country (a whole sea, say).
    private val lats by lazy { (roads.nodeLat.min() - BEYOND)..(roads.nodeLat.max() + BEYOND) }
    private val lons by lazy { (roads.nodeLon.min() - BEYOND)..(roads.nodeLon.max() + BEYOND) }

    private fun add(t: Tags, kind: PlaceKind, lat: Int, lon: Int, rank: Int) {
        val name = (t["name:tr"] ?: t["name"] ?: t["brand"] ?: "").trim()
        if (lat !in lats || lon !in lons) { log("left out, far outside the map: $kind \"$name\" at ${lat / 1e6}, ${lon / 1e6}"); return }
        val w = areas.where(lon.toDouble(), lat.toDouble())
        val area = if (kind == PlaceKind.CITY || kind == PlaceKind.PROVINCE) "" else if (kind.settlement) w.above.split(", ").filter { it != name }.joinToString(", ") else w.text
        val words = HashSet(PlaceWords.tokens(name))
        for (k in listOf("alt_name", "short_name", "old_name", "brand", "name", "iata")) t[k]?.let { words += PlaceWords.tokens(it) }
        words += PlaceWords.tokens(area)
        kind.words.firstOrNull()?.let { words += PlaceWords.tokens(it) }
        val phone = SafeText.phone(t["phone"] ?: t["contact:phone"] ?: "")
        val street = listOfNotNull(t["addr:street"], t["addr:housenumber"]?.let { "No: $it" }.takeIf { t.has("addr:street") }).joinToString(" ")
        val extra = listOf(phone, t["opening_hours"] ?: "", street).joinToString("\u0001") { it.replace('\u0001', ' ') }.trimEnd('\u0001')
        if (kind != PlaceKind.PROVINCE) dots += Dot(kind, name, lat, lon, rank)
        // A nameless pharmacy is still the nearest pharmacy; a nameless park bench of a place is not searched for.
        if (name.isEmpty() && kind.words.isEmpty()) return
        entries += Entry(name, kind, lat, lon, rank.coerceIn(0, 100), area, extra, words)
    }

    private fun settlements() {
        // The seats of provinces and districts are written on their nodes; the borders give the rest.
        val provinces = areas.areas.filter { it.level == 4 }.map { it.name }.toSet()
        val districts = areas.areas.filter { it.level == 6 }.map { it.name }.toSet()
        val seen = HashSet<Pair<String, String>>()
        for ((n, t) in osm.nodeTags) {
            if (!t.has("place") || !t.has("name")) continue
            var kind = PlaceRules.kind(t) ?: continue
            val name = t["name:tr"] ?: t["name"]!!
            val lat = (osm.lat[n] / 10.0).roundToInt(); val lon = (osm.lon[n] / 10.0).roundToInt()
            val w = areas.where(lon.toDouble(), lat.toDouble())
            if (kind == PlaceKind.CITY && name !in provinces || kind == PlaceKind.TOWN || kind == PlaceKind.SUBURB) if (name in districts && w.district == name) kind = PlaceKind.DISTRICT
            if (kind == PlaceKind.TOWN && name in provinces && w.province == name) kind = PlaceKind.CITY
            val people = t["population"]?.filter { it.isDigit() }?.toDoubleOrNull() ?: 0.0
            val base = when (kind) {
                PlaceKind.CITY -> 92; PlaceKind.DISTRICT -> 76; PlaceKind.TOWN -> 66; PlaceKind.SUBURB -> 48; PlaceKind.QUARTER -> 42; PlaceKind.VILLAGE -> 46; PlaceKind.ISLAND -> 45; else -> 34
            }
            val more = if (people > 0) (ln(people / 5_000) * 1.6).coerceIn(-4.0, 8.0) else 0.0
            if (kind == PlaceKind.DISTRICT) seen += name to w.province
            // Dozens of quarters share a name; one that is written about counts a little more (robots linked very many of them).
            val known = if (kind != PlaceKind.VILLAGE && kind != PlaceKind.DISTRICT && kind != PlaceKind.CITY) (if (t.has("wikidata")) 2 else 0) + (if (t.has("wikipedia")) 3 else 0) else 0
            add(t, kind, lat, lon, (base + more).toInt() + known)
        }
        // A district whose centre has no node of its own ("Merkez" districts carry the city's name).
        for (a in areas.areas.filter { it.level == 6 }) {
            val ring = a.rings.maxBy { kotlin.math.abs(Shapes.area(it)) }
            val (x, y) = Shapes.middle(ring)
            val p = areas.where(x, y).province
            if ((a.name to p) in seen || a.name == p) continue
            add(Tags(arrayOf("name", a.name)), PlaceKind.DISTRICT, y.toInt(), x.toInt(), 68)
        }
    }

    private fun streets() {
        class Piece(val lat: Int, val lon: Int, val length: Int, val attr: Int)
        val groups = HashMap<String, ArrayList<Piece>>()
        val where = HashMap<Long, AreaBuild.Where>()

        for (e in 0 until roads.edges) {
            val w = roads.way[e]
            if (w < 0) continue
            val l = RoadRules.label(osm.wayTags[w])
            if (l.name.isEmpty()) continue
            val lat = (roads.nodeLat[roads.a[e]] + roads.nodeLat[roads.b[e]]) / 2; val lon = roads.nodeLon[roads.a[e]] / 2 + roads.nodeLon[roads.b[e]] / 2
            // Asked once per 200 m square: a street lies in one quarter there.
            val at = where.getOrPut((lat / 2_000).toLong() shl 32 or (lon / 2_000).toLong()) { areas.where(lon.toDouble(), lat.toDouble()) }
            val big = Attr.roadClass(roads.attr[e]) <= RoadClass.SECONDARY
            // Where no quarter is drawn, streets of the same name a few kilometres apart are different ones.
            val key = l.name + "\u0002" + l.ref + "\u0002" + (if (big) at.above else at.text) + "\u0002" + (if (at.quarter.isEmpty() && !big) "${lat / 30_000}/${lon / 30_000}" else "")
            groups.getOrPut(key) { ArrayList() } += Piece(lat, lon, roads.length[e], roads.attr[e])

        }
        for ((key, pieces) in groups) {
            val (name, ref, area) = key.split('\u0002')
            val total = pieces.sumOf { it.length.toLong() }
            // The middle of the street, on the street.
            val cy = pieces.sumOf { it.lat.toDouble() * it.length } / total; val cx = pieces.sumOf { it.lon.toDouble() * it.length } / total
            val mid = pieces.minBy { val y = it.lat - cy; val x = it.lon - cx; y * y + x * x }
            val c = pieces.minOf { Attr.roadClass(it.attr) }
            val rank = when (c) { RoadClass.MOTORWAY -> 48; RoadClass.TRUNK -> 46; RoadClass.PRIMARY -> 44; RoadClass.SECONDARY -> 40; RoadClass.TERTIARY -> 36; RoadClass.FERRY -> 20; RoadClass.RESIDENTIAL, RoadClass.UNCLASSIFIED, RoadClass.PEDESTRIAN -> 28; else -> 18 } +
                (ln(total / 10.0 / 300) * 1.5).coerceIn(-4.0, 6.0).toInt()
            val words = HashSet(PlaceWords.tokens(name)); words += PlaceWords.tokens(area); words += PlaceWords.tokens(ref)
            entries += Entry(name, PlaceKind.STREET, mid.lat, mid.lon, rank, area, "", words)
        }
    }

    private fun points() {
        fun rank(k: PlaceKind, t: Tags): Int {
            val base = when (k) {
                PlaceKind.AIRPORT -> 78; PlaceKind.HOSPITAL, PlaceKind.UNIVERSITY -> 52; PlaceKind.MALL, PlaceKind.STADIUM, PlaceKind.BUS_TERMINAL -> 50
                PlaceKind.MUSEUM, PlaceKind.TRAIN, PlaceKind.METRO, PlaceKind.FERRY -> 46; PlaceKind.HISTORIC, PlaceKind.ATTRACTION -> 40
                PlaceKind.PARK, PlaceKind.BEACH, PlaceKind.TOWN_HALL, PlaceKind.COURT, PlaceKind.PEAK, PlaceKind.WATER -> 36
                PlaceKind.MOSQUE, PlaceKind.SCHOOL, PlaceKind.HOTEL, PlaceKind.FUEL, PlaceKind.THEATRE, PlaceKind.CINEMA -> 30
                PlaceKind.BUS_STOP, PlaceKind.TOILETS, PlaceKind.RECYCLING, PlaceKind.SPRING, PlaceKind.PARKING -> 14
                else -> 24
            }
            // A great mountain is asked for by its name; the hundreds of hills called the same are not.
            val meters = if (k == PlaceKind.PEAK) t["ele"]?.replace(',', '.')?.filter { it.isDigit() || it == '.' }?.toDoubleOrNull() ?: 0.0 else 0.0
            val high = (meters / 300).coerceIn(0.0, 12.0).toInt() + (if (meters >= 2_400) 10 else 0)
            return base + high + (if (t.has("wikidata")) 9 else 0) + (if (t.has("wikipedia") && k == PlaceKind.PEAK) 16 else 0) - (if (!t.has("name")) 8 else 0)
        }
        for ((n, t) in osm.nodeTags) {
            if (t.has("place")) continue
            val k = PlaceRules.of(t) ?: continue
            add(t, k, (osm.lat[n] / 10.0).roundToInt(), (osm.lon[n] / 10.0).roundToInt(), rank(k, t))
        }
        fun ofShape(t: Tags, nodes: IntArray) {
            val k = PlaceRules.of(t) ?: return
            if (k == PlaceKind.PARKING && !t.has("name") && t.has("access", "private", "no")) return
            val l = DoubleArray(nodes.size * 2) { if (it and 1 == 0) osm.lon[nodes[it / 2]] / 10.0 else osm.lat[nodes[it / 2]] / 10.0 }
            val (x, y) = if (nodes.size >= 4 && nodes.first() == nodes.last()) Shapes.middle(l) else l[(nodes.size / 2) * 2] to l[(nodes.size / 2) * 2 + 1]
            add(t, k, y.roundToInt(), x.roundToInt(), rank(k, t))
        }
        for (w in 0 until osm.wayCount) { val t = osm.wayTags[w]; if (t !== Tags.NONE && !t.has("highway") && !t.has("place")) osm.line(w).let { if (it.size >= 2) ofShape(t, it) } }
        for (r in osm.relations) {
            if (!r.tags.has("type", "multipolygon", "site") || r.tags === Tags.NONE) continue
            val parts = r.refs.indices.filter { r.types[it].toInt() == 1 && r.roles[it] != "inner" }.mapNotNull { osm.wayIndex(r.refs[it]).takeIf { w -> w >= 0 }?.let(osm::line) }
            Shapes.rings(parts).maxByOrNull { it.size }?.let { ofShape(r.tags, it) }
        }
    }

    fun write(records: MapSink, tokens: MapSink, index: MapSink, postings: MapSink, kindIndex: MapSink, kinds: MapSink) {
        val byWord = TreeMap<String, Ints>()
        for ((id, e) in entries.withIndex()) {
            records.i32(e.lat); records.i32(e.lon); records.i32(texts.add(e.name)); records.i32(texts.add(e.area)); records.i32(texts.add(e.extra))
            records.i32(e.kind.ordinal or (e.rank shl 8))
            for (w in e.words) byWord.getOrPut(w) { Ints(4) }.add(id)
        }
        for ((w, ids) in byWord) {
            index.i32(tokens.size); index.i32(postings.size); index.i32(ids.size)
            tokens.text(w)
            var last = 0
            for (i in 0 until ids.size) { postings.uint(ids[i] - last); last = ids[i] }
        }
        val rows = entries.withIndex().groupBy { it.value.kind }
        for (k in PlaceKind.entries) {
            val l = rows[k].orEmpty().sortedBy { it.value.lat }
            kindIndex.i32(kinds.size / 12); kindIndex.i32(l.size)
            for ((id, e) in l) { kinds.i32(e.lat); kinds.i32(e.lon); kinds.i32(id) }
        }
    }
}
