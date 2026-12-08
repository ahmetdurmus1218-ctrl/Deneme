package io.github.ahmetdurmus1218.jarvis.desktop

import io.github.ahmetdurmus1218.jarvis.ui.LinkSpeaker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem

/** Plays the link's tones (D58) through the PC's speakers (Java Sound; nothing recorded or sent). */
class DesktopLinkSpeaker : LinkSpeaker {
    override val rate: Int = 48_000

    override suspend fun play(pcm: ShortArray) {
        if (pcm.isEmpty()) return
        withContext(Dispatchers.IO) {
            runCatching {
                val format = AudioFormat(rate.toFloat(), 16, 1, true, false)
                val line = AudioSystem.getSourceDataLine(format)
                line.open(format)
                try {
                    line.start()
                    val bytes = ByteArray(pcm.size * 2)
                    for (i in pcm.indices) {
                        val v = pcm[i].toInt()
                        bytes[2 * i] = v.toByte()
                        bytes[2 * i + 1] = (v shr 8).toByte()
                    }
                    line.write(bytes, 0, bytes.size)
                    line.drain()
                    Thread.sleep(GAP_MS)
                } finally {
                    line.stop()
                    line.close()
                }
            }
        }
    }

    private companion object {
        const val GAP_MS = 120L
    }
}
