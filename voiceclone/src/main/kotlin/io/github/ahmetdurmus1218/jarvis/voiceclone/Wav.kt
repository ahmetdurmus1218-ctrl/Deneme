package io.github.ahmetdurmus1218.jarvis.voiceclone

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** WAV in and out for cloned speech: 16-bit or float input, any channel count; 16-bit mono output. */
object Wav {
    class Sound(val samples: FloatArray, val rate: Int)

    /** Reads a PCM 16-bit or 32-bit float WAV, mixed down to mono; null when it is not one. */
    fun read(bytes: ByteArray): Sound? {
        if (bytes.size < 44 || String(bytes, 0, 4, Charsets.US_ASCII) != "RIFF" || String(bytes, 8, 4, Charsets.US_ASCII) != "WAVE") return null
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var at = 12
        var format = 0
        var channels = 0
        var rate = 0
        var bits = 0
        while (at + 8 <= bytes.size) {
            val id = String(bytes, at, 4, Charsets.US_ASCII)
            val size = b.getInt(at + 4).toLong().coerceAtLeast(0)
            val body = at + 8
            val end = minOf(bytes.size.toLong(), body + size).toInt()
            if (id == "fmt " && size >= 16) {
                format = b.getShort(body).toInt() and 0xffff
                channels = b.getShort(body + 2).toInt()
                rate = b.getInt(body + 4)
                bits = b.getShort(body + 14).toInt()
                if (format == 0xFFFE && size >= 26) format = b.getShort(body + 24).toInt() and 0xffff
            } else if (id == "data") {
                if (channels <= 0 || rate <= 0) return null
                val frame = channels * bits / 8
                if (frame <= 0) return null
                val frames = (end - body) / frame
                val out = FloatArray(frames)
                for (i in 0 until frames) {
                    var sum = 0f
                    for (c in 0 until channels) {
                        val p = body + i * frame + c * bits / 8
                        sum += when {
                            format == 1 && bits == 16 -> b.getShort(p) / 32768f
                            format == 3 && bits == 32 -> b.getFloat(p)
                            else -> return null
                        }
                    }
                    out[i] = sum / channels
                }
                return Sound(out, rate)
            }
            at = body + ((size + 1) and 1L.inv()).toInt()
        }
        return null
    }

    /** 16-bit mono WAV with a LIST/INFO note saying what it is (cloned speech is labelled as made by Rick). */
    fun write(samples: FloatArray, rate: Int, comment: String = MADE_BY): ByteArray {
        val note = comment.toByteArray(Charsets.UTF_8).let { if (it.size % 2 == 0) it + 0 + 0 else it + 0 }
        val info = 4 + 8 + note.size
        val data = samples.size * 2
        val out = ByteBuffer.allocate(12 + 24 + 8 + info + 8 + data).order(ByteOrder.LITTLE_ENDIAN)
        out.put("RIFF".toByteArray()).putInt(out.capacity() - 8).put("WAVE".toByteArray())
        out.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
        out.put("LIST".toByteArray()).putInt(info).put("INFO".toByteArray()).put("ICMT".toByteArray()).putInt(note.size).put(note)
        out.put("data".toByteArray()).putInt(data)
        for (s in samples) out.putShort((s.coerceIn(-1f, 1f) * 32767f).toInt().toShort())
        return out.array()
    }

    /** Linear resampling to [to] Hz (good enough for a voice sample going into the encoder). */
    fun resample(samples: FloatArray, from: Int, to: Int): FloatArray {
        if (from == to || samples.isEmpty()) return samples
        val n = (samples.size.toLong() * to / from).toInt()
        return FloatArray(n) { i ->
            val x = i.toDouble() * from / to
            val a = x.toInt().coerceAtMost(samples.size - 1)
            val c = (a + 1).coerceAtMost(samples.size - 1)
            val t = (x - a).toFloat()
            samples[a] * (1 - t) + samples[c] * t
        }
    }

    const val MADE_BY = "Yapay ses: Rick ile, sesin sahibinin izniyle klonlandi."
}
