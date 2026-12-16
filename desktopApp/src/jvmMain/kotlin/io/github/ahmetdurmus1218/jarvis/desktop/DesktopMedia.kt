package io.github.ahmetdurmus1218.jarvis.desktop

import io.github.ahmetdurmus1218.jarvis.core.media.AudioChunks
import io.github.ahmetdurmus1218.jarvis.core.media.MediaClip
import io.github.ahmetdurmus1218.jarvis.core.media.MediaPlan
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.studio.ImageTo3D
import io.github.ahmetdurmus1218.jarvis.desktop.llm.LlamaServerEngine
import io.github.ahmetdurmus1218.jarvis.ui.MediaReader
import io.github.ahmetdurmus1218.jarvis.ui.ModelStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import javax.swing.SwingUtilities
import kotlin.coroutines.resume

/**
 * Video and sound files on the PC (D81), read by FFmpeg (pinned build and hash, models.lock.json). It is
 * started for each file with the file's path only: no network protocol is allowed (`-protocol_whitelist
 * file`), and like every program Rick unpacks it is blocked by the firewall rules.
 */
class DesktopMedia(
    private val storage: ModelStorage,
    private val binDir: File,
    private val registry: ModelRegistry = ModelRegistry.bundled,
) : MediaReader {
    override val group: String = GROUP

    private fun zip(): File? =
        registry.lock.items.firstOrNull { it.id == LOCK_ID }?.takeIf { storage.isInstalled(it) }?.let { File(storage.pathOf(it)) }

    override fun ready(): Boolean = zip() != null

    /** ffmpeg / ffprobe, unpacked once; null until FFmpeg is installed. */
    fun tools(): Tools? = zip()?.let { runCatching { Tools.of(it, binDir) }.getOrNull() }

    override suspend fun pick(): MediaClip? {
        val file = suspendCancellableCoroutine<File?> { cont ->
            SwingUtilities.invokeLater {
                val dialog = FileDialog(null as Frame?, "Video ya da ses dosyası seçin", FileDialog.LOAD)
                dialog.setFilenameFilter { _, n -> n.substringAfterLast('.').lowercase() in EXTENSIONS }
                dialog.isVisible = true
                cont.resume(dialog.files.firstOrNull())
            }
        } ?: return null
        val zip = zip() ?: return null
        return withContext(Dispatchers.IO) { runCatching { read(Tools.of(zip, binDir), file) }.onFailure { System.err.println("RickMedia: $it") }.getOrNull() }
    }

    override fun jpeg(p: ImageTo3D.Pixels): ByteArray {
        val img = java.awt.image.BufferedImage(p.width, p.height, java.awt.image.BufferedImage.TYPE_INT_RGB)
        img.setRGB(0, 0, p.width, p.height, p.argb, 0, p.width)
        return DesktopVision.jpeg(img, max = 2048)
    }

    /** ffmpeg.exe and ffprobe.exe from the unpacked zip (or any folder holding both, for tests). */
    class Tools(val ffmpeg: File, val ffprobe: File) {
        companion object {
            fun of(zip: File, binDir: File): Tools {
                val dir = LlamaServerEngine.unpackOnce(zip, binDir)
                fun find(name: String) = dir.walkTopDown().firstOrNull { it.isFile && (it.name == "$name.exe" || it.name == name) }
                    ?.also { it.setExecutable(true) } ?: error("$name not in ${zip.name}")
                return Tools(find("ffmpeg"), find("ffprobe"))
            }
        }
    }

    companion object {
        const val GROUP = "bin-ffmpeg"
        const val LOCK_ID = "bin-ffmpeg"
        val EXTENSIONS = setOf("mp4", "mkv", "mov", "avi", "webm", "m4v", "3gp", "mp3", "m4a", "aac", "wav", "ogg", "opus", "flac", "wma", "wmv")
        private const val FRAME = 448
        private const val TIMEOUT_SECONDS = 600L

        /** Only local files: FFmpeg can open network addresses, Rick never lets it. */
        private val SAFE = listOf("-nostdin", "-hide_banner", "-loglevel", "error", "-protocol_whitelist", "file")

        fun probeArgs(t: Tools, file: File) = listOf(
            t.ffprobe.path, "-v", "error", "-protocol_whitelist", "file",
            "-show_entries", "format=duration:stream=codec_type", "-of", "default=noprint_wrappers=1", file.path,
        )

        fun frameArgs(t: Tools, file: File, atMs: Long, out: File) = listOf(t.ffmpeg.path) + SAFE + listOf(
            "-ss", "%.3f".format(java.util.Locale.ROOT, atMs / 1000.0), "-i", file.path,
            "-frames:v", "1", "-vf", "scale=$FRAME:$FRAME:force_original_aspect_ratio=decrease", "-y", out.path,
        )

        fun audioArgs(t: Tools, file: File, maxSeconds: Int, out: File) = listOf(t.ffmpeg.path) + SAFE + listOf(
            "-i", file.path, "-vn", "-ac", "1", "-ar", AudioChunks.RATE.toString(), "-t", maxSeconds.toString(), "-f", "f32le", "-y", out.path,
        )

        private fun run(args: List<String>): String = runMediaProcess(args, TIMEOUT_SECONDS, TimeUnit.SECONDS)

        /** Reads [file] the way the phone does: frames at [MediaPlan.frameTimes], mono 16 kHz sound. */
        fun read(t: Tools, file: File, maxSeconds: Int = AudioChunks.maxSeconds(phone = false)): MediaClip {
            val info = run(probeArgs(t, file))
            val duration = Regex("duration=([0-9.]+)").find(info)?.groupValues?.get(1)?.toDoubleOrNull()?.let { (it * 1000).toLong() } ?: 0L
            val hasVideo = "codec_type=video" in info
            val hasAudio = "codec_type=audio" in info
            val work = kotlin.io.path.createTempDirectory("rick-media").toFile()
            try {
                val frames = if (!hasVideo) emptyList() else MediaPlan.frameTimes(duration).mapNotNull { at ->
                    val out = File(work, "f$at.png")
                    runCatching { run(frameArgs(t, file, at, out)) }
                    val img = out.takeIf { it.isFile }?.let(ImageIO::read) ?: return@mapNotNull null
                    val argb = IntArray(img.width * img.height)
                    img.getRGB(0, 0, img.width, img.height, argb, 0, img.width)
                    at to ImageTo3D.Pixels(img.width, img.height, argb)
                }
                val audio = if (!hasAudio) null else {
                    val out = File(work, "a.f32")
                    run(audioArgs(t, file, maxSeconds, out))
                    // Decode in blocks instead of holding a second, recording-sized byte array.
                    val samples = FloatArray((out.length() / Float.SIZE_BYTES).toInt())
                    java.io.DataInputStream(out.inputStream().buffered()).use { input ->
                        val block = ByteBuffer.allocate(65536).order(ByteOrder.LITTLE_ENDIAN)
                        var at = 0
                        while (at < samples.size) {
                            val count = minOf(block.capacity() / Float.SIZE_BYTES, samples.size - at)
                            input.readFully(block.array(), 0, count * Float.SIZE_BYTES)
                            block.asFloatBuffer().get(samples, at, count)
                            at += count
                        }
                    }
                    samples.takeIf { it.isNotEmpty() }
                }
                require(frames.isNotEmpty() || audio != null) { "nothing readable in ${file.name}" }
                val cut = audio != null && duration > maxSeconds * 1000L + 500
                return MediaClip(file.name, if (duration > 0) duration else (audio?.size ?: 0) * 1000L / AudioChunks.RATE, frames, audio, cut)
            } finally {
                work.deleteRecursively()
            }
        }
    }
}
