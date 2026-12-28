package io.github.ahmetdurmus1218.jarvis.core.vision

/** Which way up a photo is: phones store it lying down with a note (EXIF orientation) that says how to turn it. */
object Exif {
    /** Quarter turns clockwise that put the JPEG upright (0..3); 0 when it says nothing or is not a JPEG. */
    fun quarterTurns(jpeg: ByteArray): Int = when (orientation(jpeg)) { 3, 4 -> 2; 5, 6 -> 1; 7, 8 -> 3; else -> 0 }

    /** The EXIF orientation (1..8), 1 when there is none. */
    fun orientation(b: ByteArray): Int {
        fun u(i: Int) = b[i].toInt() and 0xff
        if (b.size < 12 || u(0) != 0xff || u(1) != 0xd8) return 1
        var p = 2
        while (p + 4 <= b.size && u(p) == 0xff) {
            val marker = u(p + 1)
            if (marker == 0xda || marker == 0xd9) return 1
            val len = (u(p + 2) shl 8) or u(p + 3)
            if (len < 2) return 1
            val start = p + 4
            val end = minOf(p + 2 + len, b.size)
            if (marker == 0xe1 && end - start >= 14 && b.decodeToString(start, start + 4) == "Exif") return tiff(b, start + 6, end)
            p += 2 + len
        }
        return 1
    }

    private fun tiff(b: ByteArray, base: Int, end: Int): Int {
        fun u(i: Int) = b[i].toInt() and 0xff
        val little = u(base) == 'I'.code
        fun u16(i: Int) = if (little) u(i) or (u(i + 1) shl 8) else (u(i) shl 8) or u(i + 1)
        fun u32(i: Int) = if (little) u16(i).toLong() or (u16(i + 2).toLong() shl 16) else (u16(i).toLong() shl 16) or u16(i + 2).toLong()
        if (base + 8 > end) return 1
        val dir = base + u32(base + 4)
        if (dir < base || dir + 2 > end) return 1
        val at = dir.toInt()
        for (i in 0 until u16(at)) {
            val e = at + 2 + i * 12
            if (e + 12 > end) return 1
            if (u16(e) == 0x0112) return u16(e + 8).takeIf { it in 1..8 } ?: 1
        }
        return 1
    }
}
