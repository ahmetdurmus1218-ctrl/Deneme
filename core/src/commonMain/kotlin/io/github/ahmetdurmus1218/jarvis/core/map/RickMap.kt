package io.github.ahmetdurmus1218.jarvis.core.map

/**
 * One offline map file (D146): drawing tiles, the road network with its shortcuts, the search index, the place
 * categories and the borders of provinces, districts and quarters, all in one file that is only read where needed.
 * Built by :mapmaker from OpenStreetMap; nothing in it is executed.
 */
class RickMap(val bytes: MapBytes) {
    class Broken(message: String) : Exception(message)

    enum class Section {
        META, TEXT, TILE_INDEX, TILES, NODES, NODE_EDGES_AT, NODE_EDGES, EDGES, SHAPES, SNAP_INDEX, SNAP, BANS,
        FAST_AT, FAST, FREE_AT, FREE, TOKENS, TOKEN_INDEX, POSTINGS, ENTRIES, KIND_INDEX, KINDS, AREA_INDEX, AREAS,
    }

    private val from = LongArray(Section.entries.size)
    private val length = LongArray(Section.entries.size)

    init {
        if (bytes.size < HEADER) throw Broken("Harita dosyası eksik")
        for (i in MAGIC.indices) if (bytes.u8(i.toLong()) != MAGIC[i].code) throw Broken("Bu bir Rick haritası değil")
        if (bytes.i32(8) != VERSION) throw Broken("Harita dosyası bu sürümle uyumlu değil")
        for (s in Section.entries) {
            val at = 16L + s.ordinal * 16
            from[s.ordinal] = long(at)
            length[s.ordinal] = long(at + 8)
            if (from[s.ordinal] < 0 || length[s.ordinal] < 0 || length[s.ordinal] > bytes.size || from[s.ordinal] > bytes.size - length[s.ordinal]) throw Broken("Harita dosyası bozuk")
        }
    }

    private fun long(at: Long) = (bytes.i32(at).toLong() shl 32) or (bytes.i32(at + 4).toLong() and 0xffffffffL)

    fun start(s: Section): Long = from[s.ordinal]
    fun size(s: Section): Long = length[s.ordinal]
    fun ints(s: Section): Int = (length[s.ordinal] / 4).toInt()
    fun int(s: Section, index: Int): Int = bytes.i32(from[s.ordinal] + index.toLong() * 4)
    fun all(s: Section): ByteArray = bytes.read(from[s.ordinal], length[s.ordinal].toInt())
    fun part(s: Section, at: Int, count: Int): ByteArray {
        val p = at.toLong() and 0xffffffffL
        val n = minOf(count.toLong(), length[s.ordinal] - p)
        if (n < 0 || n > MOST) throw Broken("Harita dosyası bozuk")
        return bytes.read(from[s.ordinal] + p, n.toInt())
    }

    /** A number read from the file that says how much follows: a damaged one is refused instead of filling the memory. */
    fun sane(n: Int, most: Int): Int = if (n in 0..most) n else throw Broken("Harita dosyası bozuk")

    /** A variable-length number inside [s], with the place after it. */
    inline fun <T> varint(s: Section, at: Long, use: (Int, Long) -> T): T {
        var p = start(s) + at
        var r = 0
        var shift = 0
        while (true) {
            val x = bytes.u8(p++)
            r = r or ((x and 0x7f) shl shift)
            if (x < 0x80) return use(r, p - start(s))
            shift += 7
            if (shift > 28) throw Broken("Harita dosyası bozuk")
        }
    }

    /** The text [ref] points at; 0 is no text. */
    fun text(ref: Int): String {
        if (ref == 0) return ""
        return varint(Section.TEXT, ref.toLong() and 0xffffffffL) { n, at -> part(Section.TEXT, at.toInt(), sane(n, 4_000)).decodeToString() }
    }

    val date: String
    /** west, south, east, north */
    val box: List<Double>

    init {
        val m = MapCursor(all(Section.META))
        date = m.text()
        box = List(4) { m.sint() / 1e6 }
    }

    fun covers(p: LatLon, margin: Double = 0.0): Boolean = p.lon in box[0] - margin..box[2] + margin && p.lat in box[1] - margin..box[3] + margin

    val tiles: MapTiles by lazy { MapTiles(this) }
    val roads: Roads by lazy { Roads(this) }
    val places: Places by lazy { Places(this) }

    companion object {
        const val MAGIC = "RICKMAP1"
        const val VERSION = 1
        const val HEADER = 1024L
        /** No single piece read at once is larger (bytes). */
        const val MOST = 64 shl 20
        const val CREDIT = "© OpenStreetMap katkıcıları (ODbL)"
    }
}
