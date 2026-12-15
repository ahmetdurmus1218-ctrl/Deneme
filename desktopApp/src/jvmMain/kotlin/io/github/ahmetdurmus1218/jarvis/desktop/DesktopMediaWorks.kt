package io.github.ahmetdurmus1218.jarvis.desktop

import io.github.ahmetdurmus1218.jarvis.core.media.FileTasks.AudioFormat
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Making files on the PC with the pinned FFmpeg (D100): a video's sound as MP3 / M4A / WAV, any video or
 * sound as an MP4, subtitles written into a video, and a slide / intro video from pictures and a voice.
 * Like reading (D81), FFmpeg only ever gets local paths (`-protocol_whitelist file`, no stdin) and is
 * blocked by the firewall; the result is written next to Rick's own files, never over the user's file.
 */
object DesktopMediaWorks {
    private val SAFE = listOf("-nostdin", "-hide_banner", "-loglevel", "error", "-protocol_whitelist", "file")
    private const val TIMEOUT_MINUTES = 60L

    fun audioArgs(ffmpeg: File, src: File, format: AudioFormat, out: File): List<String> = listOf(ffmpeg.path) + SAFE + listOf("-i", src.path, "-vn") +
        when (format) {
            AudioFormat.MP3 -> listOf("-c:a", "libmp3lame", "-q:a", "2")
            AudioFormat.M4A -> listOf("-c:a", "aac", "-b:a", "192k")
            AudioFormat.WAV -> listOf("-c:a", "pcm_s16le")
        } + listOf("-y", out.path)

    /**
     * Any video as a widely playable MP4 (H.264 + AAC). A sound file becomes a video with a still dark
     * picture, so it can be shared where only videos go. [encoder]: "libopenh264" (always there) or
     * "h264_amf" (the AMD card), tried in that order of preference by [run].
     */
    fun mp4Args(ffmpeg: File, src: File, out: File, hasVideo: Boolean, encoder: String = "libopenh264"): List<String> {
        val video = if (hasVideo) listOf("-i", src.path) else listOf("-f", "lavfi", "-i", "color=c=0x101418:s=1280x720:r=25", "-i", src.path, "-shortest")
        return listOf(ffmpeg.path) + SAFE + video + listOf(
            "-c:v", encoder, "-b:v", "4M", "-pix_fmt", "yuv420p", "-vf", "scale=trunc(iw/2)*2:trunc(ih/2)*2",
            "-c:a", "aac", "-b:a", "192k", "-movflags", "+faststart", "-y", out.path,
        )
    }

    /** The subtitles drawn into the picture (they show in every player), the sound copied as it is. */
    fun burnArgs(ffmpeg: File, src: File, srt: File, out: File, encoder: String = "libopenh264"): List<String> = listOf(ffmpeg.path) + SAFE + listOf(
        "-i", src.path,
        "-vf", "subtitles=filename='${filterPath(srt)}':force_style='FontName=Arial,FontSize=20,Outline=2,Shadow=0,MarginV=24'," +
            "scale=trunc(iw/2)*2:trunc(ih/2)*2",
        "-c:v", encoder, "-b:v", "5M", "-pix_fmt", "yuv420p", "-c:a", "copy", "-movflags", "+faststart", "-y", out.path,
    )

    /**
     * A slide / intro video: [slides] (picture file, seconds on screen) one after the other, each fading
     * in and out, with [voice] (a WAV) under it when given. All pictures are scaled into [w]×[h].
     */
    fun slidesArgs(ffmpeg: File, slides: List<Pair<File, Double>>, voice: File?, out: File, w: Int = 1280, h: Int = 720, encoder: String = "libopenh264"): List<String> {
        require(slides.isNotEmpty())
        val inputs = slides.flatMap { (f, sec) -> listOf("-loop", "1", "-t", fmt(sec), "-i", f.path) } + (voice?.let { listOf("-i", it.path) } ?: emptyList())
        val fade = 0.4
        val chains = slides.mapIndexed { i, (_, sec) ->
            "[$i:v]scale=$w:$h:force_original_aspect_ratio=decrease,pad=$w:$h:(ow-iw)/2:(oh-ih)/2:color=0x101418,setsar=1,fps=25," +
                "format=yuv420p,fade=t=in:st=0:d=$fade,fade=t=out:st=${fmt(sec - fade)}:d=$fade[v$i]"
        }
        val concat = slides.indices.joinToString("") { "[v$it]" } + "concat=n=${slides.size}:v=1:a=0[v]"
        val graph = (chains + concat).joinToString(";")
        val audio = if (voice != null) listOf("-map", "${slides.size}:a", "-c:a", "aac", "-b:a", "192k") else emptyList()
        return listOf(ffmpeg.path) + SAFE + inputs + listOf("-filter_complex", graph, "-map", "[v]") + audio +
            listOf("-c:v", encoder, "-b:v", "4M", "-pix_fmt", "yuv420p", "-movflags", "+faststart", "-shortest", "-y", out.path)
    }

    /**
     * A dub: the original sound turned down to [keep] under [voice]. A video's picture is copied as it is
     * when the container takes it ([copyVideo]); a sound file gives a sound file.
     */
    fun dubArgs(ffmpeg: File, src: File, voice: File, out: File, hasAudio: Boolean, hasVideo: Boolean, copyVideo: Boolean, keep: Double = 0.18, encoder: String = "libopenh264"): List<String> {
        val mix = if (hasAudio) listOf("-filter_complex", "[0:a]volume=${fmt(keep)}[a0];[a0][1:a]amix=inputs=2:duration=longest:normalize=0[a]", "-map", "[a]")
        else listOf("-map", "1:a")
        val video = when {
            !hasVideo -> listOf("-vn")
            copyVideo -> listOf("-map", "0:v:0", "-c:v", "copy")
            else -> listOf("-map", "0:v:0", "-c:v", encoder, "-b:v", "5M", "-pix_fmt", "yuv420p")
        }
        return listOf(ffmpeg.path) + SAFE + listOf("-i", src.path, "-i", voice.path) + mix + video +
            listOf("-c:a", "aac", "-b:a", "192k") + (if (hasVideo) listOf("-movflags", "+faststart") else emptyList()) + listOf("-y", out.path)
    }

    /** Which streams [file] has: (video, audio). */
    fun streams(ffprobe: File, file: File): Pair<Boolean, Boolean> {
        val p = ProcessBuilder(ffprobe.path, "-v", "error", "-protocol_whitelist", "file", "-show_entries", "stream=codec_type", "-of", "csv=p=0", file.path)
            .redirectErrorStream(true).start()
        val text = p.inputStream.bufferedReader().readText()
        p.waitFor(2, TimeUnit.MINUTES)
        val kinds = text.lines().map { it.trim() }
        return ("video" in kinds) to ("audio" in kinds)
    }

    private fun fmt(sec: Double) = "%.3f".format(Locale.ROOT, sec)

    /** A path inside FFmpeg's filter syntax: forward slashes, the drive colon and quotes escaped (Windows; checked on a folder named `x:y's z`). */
    fun filterPath(f: File): String = f.absolutePath.replace('\\', '/').replace(":", "\\:").replace("'", "'\\\\\\''")

    /**
     * Runs FFmpeg; with an encoder in the arguments, the AMD card's encoder is tried first and the
     * always-present software one if the card's fails.
     */
    /** H.264 encoders in the order tried: the AMD card's, then the software one inside the pinned build. */
    @Volatile var h264: List<String> = listOf("h264_amf", "libopenh264")

    private val working = java.util.concurrent.ConcurrentHashMap<String, String>()

    /**
     * The first encoder in [h264] that works on this PC, tried once on a tiny picture, for work that
     * streams frames into FFmpeg and so cannot simply try again with the next one (lip sync, D110).
     */
    fun workingH264(ffmpeg: File): String = working.getOrPut(ffmpeg.path + "|" + h264.joinToString(",")) {
        h264.firstOrNull { enc ->
            runCatching {
                exec(listOf(ffmpeg.path) + SAFE + listOf("-f", "lavfi", "-i", "color=c=black:s=256x256:r=25:d=0.2", "-c:v", enc, "-pix_fmt", "yuv420p", "-f", "null", "-"))
            }.isSuccess
        } ?: h264.last()
    }

    fun run(args: List<String>) {
        val tries = if ("libopenh264" in args) h264.map { enc -> args.map { if (it == "libopenh264") enc else it } } else listOf(args)
        var last: Throwable? = null
        for (a in tries) {
            try { exec(a); return } catch (e: Throwable) { last = e }
        }
        throw last!!
    }

    private fun exec(args: List<String>) {
        val p = ProcessBuilder(args).redirectErrorStream(true).start()
        val text = p.inputStream.bufferedReader().readText()
        if (!p.waitFor(TIMEOUT_MINUTES, TimeUnit.MINUTES)) { p.destroyForcibly(); error("ffmpeg timed out") }
        if (p.exitValue() != 0) error("ffmpeg failed (${p.exitValue()}): ${text.takeLast(400)}")
    }
}
