package io.github.ahmetdurmus1218.jarvis.desktop

import io.github.ahmetdurmus1218.jarvis.core.media.AudioChunks
import io.github.ahmetdurmus1218.jarvis.core.media.ContactSheet
import io.github.ahmetdurmus1218.jarvis.core.media.MediaPrompt
import io.github.ahmetdurmus1218.jarvis.core.media.Segment
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.desktop.stt.JvmWhisperTranscriber
import io.github.ahmetdurmus1218.jarvis.desktop.stt.WhisperFiles
import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Video understanding on the PC (D81). The FFmpeg command lines are checked always; with an FFmpeg on this
 * machine (JARVIS_FFMPEG_DIR, or ffmpeg on the PATH) a real clip is made and read, and with
 * JARVIS_WHISPER_DIR and JARVIS_MEDIA_WAV (spoken Turkish) the speech in it must come back as text.
 */
class DesktopMediaTest {
    private val fake = DesktopMedia.Tools(File("C:/rick/bin/ffmpeg.exe"), File("C:/rick/bin/ffprobe.exe"))

    @Test
    fun ffmpegOnlyEverOpensLocalFiles() {
        val input = File("C:/Users/u/Videos/tatil.mp4")
        for (args in listOf(
            DesktopMedia.frameArgs(fake, input, 1_500, File("f.png")),
            DesktopMedia.audioArgs(fake, input, 600, File("a.f32")),
            DesktopMedia.probeArgs(fake, input),
        )) {
            assertEquals("file", args[args.indexOf("-protocol_whitelist") + 1], args.toString())
            assertTrue(input.path in args)
        }
        val frame = DesktopMedia.frameArgs(fake, input, 1_500, File("f.png"))
        assertEquals("1.500", frame[frame.indexOf("-ss") + 1])
        val audio = DesktopMedia.audioArgs(fake, input, 600, File("a.f32"))
        assertEquals("16000", audio[audio.indexOf("-ar") + 1])
        assertEquals("600", audio[audio.indexOf("-t") + 1])
        assertTrue("-nostdin" in audio)
    }

    @Test
    fun ffmpegIsPinnedInTheLock() {
        val item = ModelRegistry.bundled.byId(DesktopMedia.LOCK_ID)!!
        assertEquals(DesktopMedia.GROUP, item.group)
        assertEquals(listOf("desktop"), item.platforms)
        assertTrue(item.url.startsWith("https://github.com/BtbN/FFmpeg-Builds/releases/download/autobuild-"), item.url)
        assertTrue(item.fileName.endsWith("-win64-lgpl-9.1.zip"))
    }

    private fun localTools(): DesktopMedia.Tools? {
        val dir = System.getenv("JARVIS_FFMPEG_DIR")?.let(::File)
        val ffmpeg = dir?.let { File(it, "ffmpeg") } ?: File("/usr/bin/ffmpeg")
        val ffprobe = dir?.let { File(it, "ffprobe") } ?: File("/usr/bin/ffprobe")
        return if (ffmpeg.canExecute() && ffprobe.canExecute()) DesktopMedia.Tools(ffmpeg, ffprobe) else null
    }

    @Test
    fun aRealClipBecomesFramesSoundAndText() {
        val t = localTools()
        assumeTrue("no FFmpeg on this machine", t != null)
        val work = kotlin.io.path.createTempDirectory("media-test").toFile()
        val wav = System.getenv("JARVIS_MEDIA_WAV")?.let(::File)?.takeIf { it.isFile }
        val given = System.getenv("JARVIS_MEDIA_CLIP")?.let(::File)?.takeIf { it.isFile }
        val clip = given ?: File(work, "deneme klip.mp4")
        val sound = if (wav != null) listOf("-i", wav.path) else listOf("-f", "lavfi", "-i", "sine=frequency=440:duration=6")
        if (given == null) {
        val make = ProcessBuilder(
            listOf(t!!.ffmpeg.path, "-nostdin", "-loglevel", "error", "-f", "lavfi", "-i", "testsrc2=size=640x360:rate=25:duration=6") + sound +
                listOf("-shortest", "-c:v", "libx264", "-pix_fmt", "yuv420p", "-c:a", "aac", "-y", clip.path),
        ).redirectErrorStream(true).start()
        assertEquals(0, make.waitFor(), make.inputStream.bufferedReader().readText())
        }

        val read = DesktopMedia.read(t!!, clip)
        assertEquals(clip.name, read.name)
        if (given == null) assertTrue(read.durationMs in 5_000..7_500, "${read.durationMs}")
        assertEquals(io.github.ahmetdurmus1218.jarvis.core.media.MediaPlan.frameTimes(read.durationMs), read.frames.map { it.first }, "one a second, at most nine")
        assertTrue(read.frames.all { it.second.width <= 448 && it.second.height <= 448 })
        val audio = read.audio!!
        assertTrue(audio.size >= AudioChunks.RATE * (read.durationMs / 1000 - 1), "${audio.size}")
        val sheet = ContactSheet.compose(read.frames.map { it.second })
        assertTrue(sheet.width > 600 && DesktopMedia(DesktopNoStorage, work).jpeg(sheet).size > 10_000)

        val whisper = System.getenv("JARVIS_WHISPER_DIR")?.let(::File)
        if (wav != null && whisper != null && File(whisper, "small-encoder.int8.onnx").isFile) {
            val segments = JvmWhisperTranscriber(
                WhisperFiles(File(whisper, "small-encoder.int8.onnx").path, File(whisper, "small-decoder.int8.onnx").path, File(whisper, "small-tokens.txt").path),
            ).use { w -> AudioChunks.split(audio).map { (start, s) -> Segment(start, w.transcribe(s)) } }
            val prompt = MediaPrompt.build("Ne söyleniyor?", read, read.frames.map { it.first }, segments, heardDirectly = false, transcribed = true)
            println("MEDIA PROMPT:\n$prompt")
            // For a look with a real vision model: the sheet and the prompt exactly as the app sends them.
            System.getenv("JARVIS_MEDIA_OUT")?.let(::File)?.let { out ->
                out.mkdirs()
                File(out, "sheet.jpg").writeBytes(DesktopMedia(DesktopNoStorage, work).jpeg(sheet))
                File(out, "prompt.txt").writeText(prompt)
                File(out, "system.txt").writeText(io.github.ahmetdurmus1218.jarvis.core.prompt.SystemPrompt.media(io.github.ahmetdurmus1218.jarvis.core.time.NowProvider.System.now()))
            }
            assertTrue(segments.joinToString(" ") { it.text }.lowercase().contains("merhaba"), segments.toString())
        }
        work.deleteRecursively()
    }

    private object DesktopNoStorage : io.github.ahmetdurmus1218.jarvis.ui.ModelStorage {
        override fun isInstalled(item: io.github.ahmetdurmus1218.jarvis.core.models.LockedItem) = false
        override fun pathOf(item: io.github.ahmetdurmus1218.jarvis.core.models.LockedItem) = ""
        override fun commit(item: io.github.ahmetdurmus1218.jarvis.core.models.LockedItem, tempPath: String) {}
        override fun delete(item: io.github.ahmetdurmus1218.jarvis.core.models.LockedItem) {}
        override fun deleteTemp(tempPath: String) {}
        override fun importedUnverifiedFiles() = emptyList<String>()
        override fun keepUnverified(tempPath: String, fileName: String) {}
        override suspend fun pickAndImport(): io.github.ahmetdurmus1218.jarvis.ui.ImportOutcome = io.github.ahmetdurmus1218.jarvis.ui.ImportOutcome.Cancelled
        override suspend fun adoptExisting(items: List<io.github.ahmetdurmus1218.jarvis.core.models.LockedItem>, onCandidate: (io.github.ahmetdurmus1218.jarvis.core.models.LockedItem) -> Unit) = emptySet<String>()
    }
}
