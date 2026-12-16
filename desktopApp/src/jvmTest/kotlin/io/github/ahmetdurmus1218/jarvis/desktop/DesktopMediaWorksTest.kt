package io.github.ahmetdurmus1218.jarvis.desktop

import io.github.ahmetdurmus1218.jarvis.core.media.FileTasks.AudioFormat
import io.github.ahmetdurmus1218.jarvis.core.media.Subtitles
import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The FFmpeg command lines Rick builds (D100). The argument checks run everywhere; with an `ffmpeg` on the
 * PATH (Linux CI, or JARVIS_FFMPEG) every job is really run on a made-up clip and the result is probed.
 */
class DesktopMediaWorksTest {
    private val fake = File("ffmpeg.exe")

    @Test
    fun timeoutAppliesEvenWhenTheOutputPipeStaysOpen() {
        val java = File(System.getProperty("java.home"), "bin/java").path
        val dir = Files.createTempDirectory("rick-timeout").toFile()
        try {
            val source = File(dir, "Stall.java")
            source.writeText("class Stall { public static void main(String[] a) throws Exception { Thread.sleep(15000); } }")
            val failure = kotlin.test.assertFailsWith<IllegalStateException> {
                runMediaProcess(listOf(java, source.path), 500, TimeUnit.MILLISECONDS)
            }
            assertEquals("ffmpeg timed out", failure.message)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun everyCommandStaysOnLocalFiles() {
        val src = File("in.mp4"); val out = File("out.mp3")
        val all = listOf(
            DesktopMediaWorks.audioArgs(fake, src, AudioFormat.MP3, out),
            DesktopMediaWorks.mp4Args(fake, File("a.wav"), File("o.mp4"), hasVideo = false),
            DesktopMediaWorks.burnArgs(fake, src, File("s.srt"), File("o.mp4")),
            DesktopMediaWorks.slidesArgs(fake, listOf(File("1.png") to 3.0, File("2.png") to 2.5), File("v.wav"), File("o.mp4")),
        )
        for (a in all) {
            val i = a.indexOf("-protocol_whitelist")
            assertTrue(i > 0 && a[i + 1] == "file", a.toString())
            assertTrue("-nostdin" in a)
            assertTrue(a.none { it.startsWith("http") || it.contains("://") }, a.toString())
            assertEquals("-y", a[a.size - 2])
        }
        assertTrue("libmp3lame" in all[0])
    }

    @Test
    fun windowsPathsAreEscapedForTheSubtitleFilter() {
        val p = DesktopMediaWorks.filterPath(File("C:\\Users\\a'b\\x.srt"))
        assertTrue(p.endsWith("/a'\\\\\\''b/x.srt"), p)
    }

    @Test
    fun theJobsReallyRunWithFfmpeg() {
        val ff = (System.getenv("JARVIS_FFMPEG") ?: "/usr/bin/ffmpeg").let(::File)
        assumeTrue(ff.canExecute())
        val enc = System.getenv("JARVIS_H264") ?: "libx264"
        val d = Files.createTempDirectory("rick-media").toFile()
        try {
            fun sh(vararg a: String) { val p = ProcessBuilder(*a).redirectErrorStream(true).start(); p.inputStream.readAllBytes(); p.waitFor(2, TimeUnit.MINUTES); check(p.exitValue() == 0) { a.toList() } }
            val clip = File(d, "klip.mp4")
            sh(ff.path, "-loglevel", "error", "-f", "lavfi", "-i", "testsrc=s=640x360:r=25:d=4", "-f", "lavfi", "-i", "sine=f=440:d=4",
                "-c:v", "libx264", "-c:a", "aac", "-shortest", "-y", clip.path)
            val p1 = File(d, "kare 1.png"); val p2 = File(d, "kare2.png")
            sh(ff.path, "-loglevel", "error", "-f", "lavfi", "-i", "color=c=red:s=800x600", "-frames:v", "1", "-y", p1.path)
            sh(ff.path, "-loglevel", "error", "-f", "lavfi", "-i", "color=c=blue:s=600x900", "-frames:v", "1", "-y", p2.path)

            for (f in AudioFormat.entries) {
                val out = File(d, "ses.${f.name.lowercase()}")
                DesktopMediaWorks.run(DesktopMediaWorks.audioArgs(ff, clip, f, out))
                assertTrue(duration(ff, out) in 3.5..4.5, "$f ${duration(ff, out)}")
            }
            val wav = File(d, "ses.wav")
            val fromSound = File(d, "sesten.mp4")
            DesktopMediaWorks.run(DesktopMediaWorks.mp4Args(ff, wav, fromSound, hasVideo = false, encoder = enc))
            assertTrue(duration(ff, fromSound) in 3.5..4.6)
            assertTrue(streams(ff, fromSound).containsAll(listOf("video", "audio")))

            val srt = File(File(d, "x:y's z").apply { mkdirs() }, "alt yazı.srt")
            srt.writeText(Subtitles.srt(listOf(Subtitles.Cue(0, 1800, "Merhaba efendim."), Subtitles.Cue(2000, 3900, "Çğıöşü ÇĞİÖŞÜ"))))
            val burned = File(d, "yazili.mp4")
            DesktopMediaWorks.run(DesktopMediaWorks.burnArgs(ff, clip, srt, burned, encoder = enc))
            assertTrue(duration(ff, burned) in 3.5..4.5)

            val slides = File(d, "slayt.mp4")
            DesktopMediaWorks.run(DesktopMediaWorks.slidesArgs(ff, listOf(p1 to 2.0, p2 to 1.5), wav, slides, encoder = enc))
            assertTrue(duration(ff, slides) in 3.2..3.8, "${duration(ff, slides)}")
            assertTrue(streams(ff, slides).containsAll(listOf("video", "audio")))
        } finally { d.deleteRecursively() }
    }

    private fun probe(ff: File, f: File, vararg q: String): String {
        val probe = File(ff.parentFile, if (ff.name.endsWith(".exe")) "ffprobe.exe" else "ffprobe")
        val p = ProcessBuilder(listOf(probe.path, "-v", "error") + q + f.path).start()
        return p.inputStream.bufferedReader().readText().also { p.waitFor() }
    }

    private fun duration(ff: File, f: File) = probe(ff, f, "-show_entries", "format=duration", "-of", "csv=p=0").trim().toDouble()
    private fun streams(ff: File, f: File) = probe(ff, f, "-show_entries", "stream=codec_type", "-of", "csv=p=0").lines().map { it.trim() }.filter { it.isNotEmpty() }
}
