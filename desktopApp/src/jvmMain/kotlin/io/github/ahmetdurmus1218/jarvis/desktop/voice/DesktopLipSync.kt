package io.github.ahmetdurmus1218.jarvis.desktop.voice

import io.github.ahmetdurmus1218.jarvis.core.media.AudioChunks
import io.github.ahmetdurmus1218.jarvis.desktop.DesktopMedia
import io.github.ahmetdurmus1218.jarvis.desktop.DesktopMediaWorks
import io.github.ahmetdurmus1218.jarvis.ui.Recorded
import io.github.ahmetdurmus1218.jarvis.voiceclone.LipMel
import io.github.ahmetdurmus1218.jarvis.voiceclone.LipSync
import io.github.ahmetdurmus1218.jarvis.voiceclone.Wav
import java.io.File
import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Lip sync on the PC (D110). A video is read twice through the pinned FFmpeg as raw BGR frames at 25 per
 * second: first to find the face in every frame, then to redraw its mouth and write the frames to a new
 * H.264 video; a photo is one frame held for as long as the speech. The sound is put back at the end.
 * FFmpeg only gets local files and pipes; the user's file is only read.
 */
class DesktopLipSync(private val modelDir: File, private val log: (String) -> Unit = {}) {
    fun ready(): Boolean = LipSync.MODEL_FILES.all { File(modelDir, it).isFile }

    /**
     * [src] with its face's mouth following [speech], written to [out]. [photo]: [src] is a picture.
     * [keepOriginal]: the video's own sound stays under the speech, turned down (a dub).
     */
    fun make(
        t: DesktopMedia.Tools, src: File, photo: Boolean, speech: Recorded, keepOriginal: Boolean, out: File,
        progress: (String) -> Unit, stopped: () -> Boolean = { false },
    ) {
        val work = kotlin.io.path.createTempDirectory("rick-lips").toFile()
        try {
            val voice16 = if (speech.rate == LipMel.RATE) speech.samples else Wav.resample(speech.samples, speech.rate, LipMel.RATE)
            val wav = File(work, "v.wav").apply { writeBytes(AudioChunks.wav(speech.samples, speech.rate)) }
            val silent = File(work, "lips.mp4")
            val encoder = DesktopMediaWorks.workingH264(t.ffmpeg)
            LipSync(modelDir, log = log).use { lips ->
                if (photo) photoFrames(t, lips, src, voice16, silent, encoder, progress, stopped)
                else videoFrames(t, lips, src, voice16, silent, encoder, progress, stopped)
            }
            progress("Ses ekleniyor…")
            val (_, hasAudio) = if (photo) false to false else DesktopMediaWorks.streams(t.ffprobe, src)
            DesktopMediaWorks.run(muxArgs(t.ffmpeg, silent, if (keepOriginal && hasAudio) src else null, wav, out))
        } finally {
            work.deleteRecursively()
        }
    }

    private fun photoFrames(
        t: DesktopMedia.Tools, lips: LipSync, src: File, voice16: FloatArray, silent: File, encoder: String,
        progress: (String) -> Unit, stopped: () -> Boolean,
    ) {
        // FFmpeg reads the photo: it turns it as the camera meant (EXIF) and reads HEIC / WebP too.
        val probe = runCatching { probe(t.ffprobe, src) }.getOrNull() ?: error("Bu resmi okuyamadım.")
        val (w, h) = fit(probe.width, probe.height, MAX_PHOTO_SIDE)
        val base = ByteArray(w * h * 3)
        var got = false
        decode(t.ffmpeg, src, w, h) { input -> got = read(input, base); input.readAllBytes() }
        if (!got) error("Bu resmi okuyamadım.")
        progress("Yüz aranıyor…")
        val box = lips.find(base, w, h) ?: error("Bu resimde yüz bulamadım.")
        val frames = ceil(voice16.size.toDouble() / LipMel.RATE * LipSync.FPS).toInt() + TAIL_FRAMES
        val mel = LipMel.of(padded(voice16, frames))
        encode(t.ffmpeg, encoder, w, h, silent) { sink ->
            var done = 0
            while (done < frames) {
                if (stopped()) error("Durduruldu.")
                val n = min(BATCH, frames - done)
                val batch = List(n) { base.copyOf() }
                lips.mouths(batch, w, h, List(n) { box }, List(n) { LipMel.window(mel, done + it, LipSync.FPS) })
                batch.forEach(sink)
                done += n
                progress("Dudaklar oynatılıyor… %${done * 100 / frames}")
            }
        }
    }

    private fun videoFrames(
        t: DesktopMedia.Tools, lips: LipSync, src: File, voice16: FloatArray, silent: File, encoder: String,
        progress: (String) -> Unit, stopped: () -> Boolean,
    ) {
        val probe = probe(t.ffprobe, src)
        val (w, h) = fit(probe.width, probe.height, MAX_VIDEO_SIDE)
        val expected = max(1, (min(probe.seconds, MAX_SECONDS.toDouble()) * LipSync.FPS).toInt())
        val size = w * h * 3
        // First pass: where the face is in every frame.
        val found = ArrayList<LipSync.Box?>()
        decode(t.ffmpeg, src, w, h) { input ->
            val frame = ByteArray(size)
            while (read(input, frame)) {
                if (stopped()) error("Durduruldu.")
                found += lips.find(frame, w, h)
                if (found.size % 25 == 0) progress("Yüz aranıyor… %${min(99, found.size * 100 / expected)}")
            }
        }
        if (found.isEmpty()) error("Videodan kare okuyamadım.")
        if (found.none { it != null }) error("Videoda yüz bulamadım.")
        val boxes = LipSync.smooth(found)
        val mel = LipMel.of(padded(voice16, boxes.size))
        // Second pass: the same frames, mouths redrawn, into the new video.
        encode(t.ffmpeg, encoder, w, h, silent) { sink ->
            decode(t.ffmpeg, src, w, h) { input ->
                var index = 0
                var batch = ArrayList<ByteArray>(BATCH)
                fun flush() {
                    val from = index - batch.size
                    lips.mouths(batch, w, h, boxes.subList(from, index), List(batch.size) { LipMel.window(mel, from + it, LipSync.FPS) })
                    batch.forEach(sink)
                    batch = ArrayList(BATCH)
                    progress("Dudaklar oynatılıyor… %${min(99, index * 100 / boxes.size)}")
                }
                while (index < boxes.size) {
                    val frame = ByteArray(size)
                    if (!read(input, frame)) break
                    if (stopped()) error("Durduruldu.")
                    batch += frame
                    index++
                    if (batch.size == BATCH) flush()
                }
                if (batch.isNotEmpty()) flush()
            }
        }
    }

    /** Runs a decoder giving raw frames on its output; [use] reads them. */
    private fun decode(ffmpeg: File, src: File, w: Int, h: Int, use: (InputStream) -> Unit) {
        val err = File.createTempFile("rick-dec", ".log")
        val p = ProcessBuilder(decodeArgs(ffmpeg, src, w, h)).redirectError(err).start().let(io.github.ahmetdurmus1218.jarvis.desktop.proc.ChildProcesses::adopt)
        try {
            p.inputStream.buffered(1 shl 20).use(use)
            if (!p.waitFor(10, TimeUnit.MINUTES)) error("ffmpeg timed out")
            if (p.exitValue() != 0) error("ffmpeg failed (${p.exitValue()}): ${err.readText().takeLast(400)}")
        } finally {
            p.destroyForcibly()
            err.delete()
        }
    }

    /** Runs an encoder fed raw frames; [use] gets the function that writes one frame. */
    private fun encode(ffmpeg: File, encoder: String, w: Int, h: Int, out: File, use: ((ByteArray) -> Unit) -> Unit) {
        val log = File.createTempFile("rick-enc", ".log")
        val p = ProcessBuilder(encodeArgs(ffmpeg, encoder, w, h, out)).redirectOutput(log).redirectError(log).start().let(io.github.ahmetdurmus1218.jarvis.desktop.proc.ChildProcesses::adopt)
        try {
            try {
                p.outputStream.buffered(1 shl 20).use { stdin -> use { stdin.write(it) } }
            } catch (e: java.io.IOException) {
                // The encoder stopped reading: its own words say why.
                p.waitFor(10, TimeUnit.SECONDS)
                error("ffmpeg failed: ${log.readText().takeLast(400).ifBlank { e.message.orEmpty() }}")
            }
            if (!p.waitFor(30, TimeUnit.MINUTES)) error("ffmpeg timed out")
            if (p.exitValue() != 0) error("ffmpeg failed (${p.exitValue()}): ${log.readText().takeLast(400)}")
        } finally {
            p.destroyForcibly()
            log.delete()
        }
    }

    class Probe(val width: Int, val height: Int, val seconds: Double)

    companion object {
        private const val BATCH = 16
        /** Frames after the speech in a talking photo, so the mouth closes before the end. */
        private const val TAIL_FRAMES = 8
        private const val MAX_SECONDS = 600
        private const val MAX_VIDEO_SIDE = 1920
        private const val MAX_PHOTO_SIDE = 1280
        const val MADE_BY = "Yapay: Rick ile dudaklar sese uyduruldu (Wav2Lip)."

        private val PIPE_SAFE = listOf("-hide_banner", "-loglevel", "error", "-protocol_whitelist", "file,pipe")

        fun decodeArgs(ffmpeg: File, src: File, w: Int, h: Int): List<String> = listOf(ffmpeg.path, "-nostdin") + PIPE_SAFE + listOf(
            "-t", MAX_SECONDS.toString(), "-i", src.path, "-an", "-sn", "-dn",
            "-vf", "fps=${LipSync.FPS.toInt()},scale=$w:$h:flags=bicubic,setsar=1", "-f", "rawvideo", "-pix_fmt", "bgr24", "pipe:1",
        )

        fun encodeArgs(ffmpeg: File, encoder: String, w: Int, h: Int, out: File): List<String> = listOf(ffmpeg.path) + PIPE_SAFE + listOf(
            "-f", "rawvideo", "-pix_fmt", "bgr24", "-s", "${w}x$h", "-r", LipSync.FPS.toInt().toString(), "-i", "pipe:0",
            "-c:v", encoder, "-b:v", "6M", "-pix_fmt", "yuv420p", "-y", out.path,
        )

        /** The drawn video with its sound: [original]'s sound turned down under [voice], or [voice] alone. */
        fun muxArgs(ffmpeg: File, silent: File, original: File?, voice: File, out: File): List<String> {
            val audio = if (original != null) listOf(
                "-i", original.path, "-i", voice.path,
                "-filter_complex", "[1:a]volume=0.18[a0];[a0][2:a]amix=inputs=2:duration=longest:normalize=0[a]",
                "-map", "0:v", "-map", "[a]", "-shortest",
            ) else listOf("-i", voice.path, "-map", "0:v", "-map", "1:a")
            return listOf(ffmpeg.path, "-nostdin", "-hide_banner", "-loglevel", "error", "-protocol_whitelist", "file", "-i", silent.path) + audio +
                listOf("-c:v", "copy", "-c:a", "aac", "-b:a", "192k", "-metadata", "comment=$MADE_BY", "-movflags", "+faststart", "-y", out.path)
        }

        /** Width, height (as the video is shown, rotation applied) and length of [file]'s picture. */
        fun probe(ffprobe: File, file: File): Probe {
            val p = ProcessBuilder(
                ffprobe.path, "-v", "error", "-protocol_whitelist", "file", "-select_streams", "v:0",
                "-show_entries", "stream=width,height:stream_side_data=rotation:stream_tags=rotate:format=duration", "-of", "default=nw=1", file.path,
            ).redirectErrorStream(true).start().let(io.github.ahmetdurmus1218.jarvis.desktop.proc.ChildProcesses::adopt)
            val text = p.inputStream.bufferedReader().readText()
            p.waitFor(2, TimeUnit.MINUTES)
            fun value(key: String) = text.lineSequence().map { it.trim() }.firstOrNull { it.startsWith("$key=") }?.substringAfter('=')
            val w = value("width")?.toIntOrNull() ?: error("Videonun boyutunu okuyamadım.")
            val h = value("height")?.toIntOrNull() ?: error("Videonun boyutunu okuyamadım.")
            val turn = (value("rotation") ?: value("TAG:rotate"))?.toDoubleOrNull()?.toInt() ?: 0
            val sideways = Math.floorMod(turn, 180) == 90
            val seconds = value("duration")?.toDoubleOrNull() ?: MAX_SECONDS.toDouble()
            return if (sideways) Probe(h, w, seconds) else Probe(w, h, seconds)
        }

        /** [w]×[h] scaled down to at most [side] on the longer edge, both even (H.264 needs it). */
        fun fit(w: Int, h: Int, side: Int): Pair<Int, Int> {
            val k = min(1.0, side.toDouble() / max(w, h))
            return max(2, (w * k).toInt() and 1.inv()) to max(2, (h * k).toInt() and 1.inv())
        }

        /** The speech with silence after it, so it covers [frames] video frames (the mouth rests after it). */
        fun padded(voice16: FloatArray, frames: Int): FloatArray {
            val need = ((frames / LipSync.FPS + 0.25) * LipMel.RATE).toInt()
            return if (voice16.size >= need) voice16 else voice16.copyOf(need)
        }

        private fun read(input: InputStream, frame: ByteArray): Boolean {
            var at = 0
            while (at < frame.size) {
                val n = input.read(frame, at, frame.size - at)
                if (n < 0) return false
                at += n
            }
            return true
        }
    }
}
