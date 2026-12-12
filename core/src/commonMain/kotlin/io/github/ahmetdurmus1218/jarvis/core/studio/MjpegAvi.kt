package io.github.ahmetdurmus1218.jarvis.core.studio

/**
 * Writes JPEG frames as a Motion-JPEG AVI (RIFF), the simplest video file that Windows plays as is.
 * Only for the clips Rick made itself; it reads nothing. Layout: RIFF AVI ( hdrl ( avih, strl ( strh,
 * strf ) ), movi ( 00dc… ), idx1 ).
 */
object MjpegAvi {
    fun write(frames: List<ByteArray>, width: Int, height: Int, fps: Int): ByteArray {
        require(frames.isNotEmpty() && width > 0 && height > 0 && fps > 0)
        val out = Buf()
        val maxFrame = frames.maxOf { it.size }
        val padded = frames.map { it.size + (it.size and 1) }
        val moviSize = 4 + padded.sumOf { 8 + it }
        val strlSize = 4 + (8 + 56) + (8 + 40)
        val hdrlSize = 4 + (8 + 56) + (8 + strlSize)
        val idxSize = 16 * frames.size
        val riffSize = 4 + (8 + hdrlSize) + (8 + moviSize) + (8 + idxSize)

        out.fourcc("RIFF"); out.u32(riffSize); out.fourcc("AVI ")
        out.fourcc("LIST"); out.u32(hdrlSize); out.fourcc("hdrl")
        // Main header.
        out.fourcc("avih"); out.u32(56)
        out.u32(1_000_000 / fps) // microseconds per frame
        out.u32(maxFrame * fps) // max bytes per second
        out.u32(0) // padding granularity
        out.u32(0x10) // AVIF_HASINDEX
        out.u32(frames.size)
        out.u32(0) // initial frames
        out.u32(1) // streams
        out.u32(maxFrame) // suggested buffer
        out.u32(width); out.u32(height)
        repeat(4) { out.u32(0) }
        // Stream list.
        out.fourcc("LIST"); out.u32(strlSize); out.fourcc("strl")
        out.fourcc("strh"); out.u32(56)
        out.fourcc("vids"); out.fourcc("MJPG")
        out.u32(0); out.u16(0); out.u16(0); out.u32(0)
        out.u32(1); out.u32(fps) // scale, rate: fps frames a second
        out.u32(0); out.u32(frames.size)
        out.u32(maxFrame); out.u32(-1); out.u32(0)
        out.u16(0); out.u16(0); out.u16(width); out.u16(height)
        // BITMAPINFOHEADER.
        out.fourcc("strf"); out.u32(40)
        out.u32(40); out.u32(width); out.u32(height)
        out.u16(1); out.u16(24)
        out.fourcc("MJPG")
        out.u32(width * height * 3)
        repeat(4) { out.u32(0) }
        // Frames.
        out.fourcc("LIST"); out.u32(moviSize); out.fourcc("movi")
        val offsets = IntArray(frames.size)
        var offset = 4
        frames.forEachIndexed { i, f ->
            offsets[i] = offset
            out.fourcc("00dc"); out.u32(f.size); out.bytes(f)
            if (f.size and 1 == 1) out.byte(0)
            offset += 8 + padded[i]
        }
        // Index: offsets from the start of the movi list's data ("movi" fourcc).
        out.fourcc("idx1"); out.u32(idxSize)
        frames.forEachIndexed { i, f ->
            out.fourcc("00dc"); out.u32(0x10); out.u32(offsets[i]); out.u32(f.size)
        }
        return out.toByteArray()
    }

    private class Buf {
        private var a = ByteArray(1 shl 16)
        private var n = 0
        private fun room(k: Int) { if (n + k > a.size) a = a.copyOf(maxOf(a.size * 2, n + k)) }
        fun byte(v: Int) { room(1); a[n++] = v.toByte() }
        fun u16(v: Int) { byte(v); byte(v shr 8) }
        fun u32(v: Int) { byte(v); byte(v shr 8); byte(v shr 16); byte(v shr 24) }
        fun fourcc(s: String) { s.forEach { byte(it.code) } }
        fun bytes(b: ByteArray) { room(b.size); b.copyInto(a, n); n += b.size }
        fun toByteArray(): ByteArray = a.copyOf(n)
    }
}
