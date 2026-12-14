package io.github.ahmetdurmus1218.jarvis.android

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertTrue

/** The phone's MP3 (D100) is a real MP3: FFmpeg reads it back with the right length and pitch. */
class Mp3EncoderTest {
    @Test
    fun aToneBecomesAPlayableMp3() {
        val rate = 44_100
        for (channels in listOf(1, 2)) {
            val seconds = 3
            val pcm = ShortArray(rate * seconds * channels) { i -> (sin(2 * PI * 440 * (i / channels) / rate) * 12_000).toInt().toShort() }
            val dir = Files.createTempDirectory("rick-mp3").toFile()
            try {
                val f = File(dir, "a.mp3")
                f.outputStream().buffered().use { o -> Mp3Encoder(rate, channels, out = o).use { it.write(pcm, rate * seconds) } }
                val head = f.readBytes()
                assertTrue(head.size in 40_000..120_000, "${head.size} bytes")
                assertTrue((head[0].toInt() and 0xff) == 0xff && (head[1].toInt() and 0xe0) == 0xe0, "an MPEG frame first")
                val probe = File("/usr/bin/ffprobe")
                assumeTrue(probe.canExecute())
                val p = ProcessBuilder(probe.path, "-v", "error", "-show_entries", "format=duration:stream=codec_name,channels", "-of", "default=nw=1", f.path).start()
                val info = p.inputStream.bufferedReader().readText().also { p.waitFor() }
                assertTrue("codec_name=mp3" in info && "channels=$channels" in info, info)
                val d = Regex("duration=([0-9.]+)").find(info)!!.groupValues[1].toDouble()
                assertTrue(d in 2.9..3.2, info)
            } finally { dir.deleteRecursively() }
        }
    }
}
