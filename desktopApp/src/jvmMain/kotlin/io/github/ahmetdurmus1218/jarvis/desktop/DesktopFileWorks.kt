package io.github.ahmetdurmus1218.jarvis.desktop

import io.github.ahmetdurmus1218.jarvis.core.media.AudioChunks
import io.github.ahmetdurmus1218.jarvis.core.media.FileTasks
import io.github.ahmetdurmus1218.jarvis.core.media.FileTasks.Job
import io.github.ahmetdurmus1218.jarvis.core.media.FileTasks.Kind
import io.github.ahmetdurmus1218.jarvis.core.media.MediaClip
import io.github.ahmetdurmus1218.jarvis.core.media.Subtitles
import io.github.ahmetdurmus1218.jarvis.ui.DocumentPick
import io.github.ahmetdurmus1218.jarvis.ui.FileWorks
import io.github.ahmetdurmus1218.jarvis.ui.GivenFile
import io.github.ahmetdurmus1218.jarvis.ui.MadeFile
import io.github.ahmetdurmus1218.jarvis.ui.Recorded
import io.github.ahmetdurmus1218.jarvis.ui.SlideCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.awt.AlphaComposite
import java.awt.Color
import java.awt.Font
import java.awt.GradientPaint
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.File
import javax.imageio.ImageIO
import kotlin.coroutines.resume

/**
 * File jobs on the PC (D100) with the pinned FFmpeg. Made files go to Belgeler\Rick (the same folder as
 * the Studio's exports); the user's own file is only read.
 */
class DesktopFileWorks(
    private val media: DesktopMedia,
    private val tools: () -> DesktopMedia.Tools?,
    private val outDir: () -> File = ::defaultOutDir,
    /** Lip sync (D110); null where its models have no place (tests). */
    private val lips: io.github.ahmetdurmus1218.jarvis.desktop.voice.DesktopLipSync? = null,
    /** Photo editing (D125); null where its models have no place (tests). */
    private val photoEdit: io.github.ahmetdurmus1218.jarvis.desktop.picture.DesktopPhotoEdit? = null,
) : FileWorks {
    override val group: String = DesktopMedia.GROUP
    override fun ready(): Boolean = media.ready()

    override suspend fun pick(): GivenFile? {
        val file = suspendCancellableCoroutine<File?> { cont ->
            javax.swing.SwingUtilities.invokeLater {
                val dialog = java.awt.FileDialog(null as java.awt.Frame?, "Rick'e bir dosya verin", java.awt.FileDialog.LOAD)
                dialog.isVisible = true
                cont.resume(dialog.files.firstOrNull())
            }
        } ?: return null
        return given(file)
    }

    override suspend fun pickNotes(): io.github.ahmetdurmus1218.jarvis.ui.NoteFolder? {
        val dir = suspendCancellableCoroutine<File?> { cont ->
            javax.swing.SwingUtilities.invokeLater {
                val chooser = javax.swing.JFileChooser().apply {
                    dialogTitle = "Rick'e bir not klasörü verin"
                    fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY
                }
                cont.resume(if (chooser.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) chooser.selectedFile else null)
            }
        } ?: return null
        return withContext(Dispatchers.IO) { DesktopNotes.read(dir) }
    }

    override fun can(job: Job): Boolean = when (job) {
        Job.ToPdf -> false
        Job.ReadImageText -> true
        Job.CloneVoice, Job.ReadInLearnedVoice, is Job.LipSync -> false
        is Job.EditPhoto -> photoEdit != null
        Job.Summarize, Job.Describe, is Job.Translate, Job.LabResults -> true
        else -> ready()
    }

    private fun need(): DesktopMedia.Tools = tools() ?: error("FFmpeg kurulu değil")

    override suspend fun read(file: GivenFile, maxSeconds: Int): MediaClip? = withContext(Dispatchers.IO) {
        val t = tools() ?: return@withContext null
        runCatching { DesktopMedia.read(t, File(file.ref), maxSeconds) }.onFailure { System.err.println("RickFiles: $it") }.getOrNull()
    }

    override suspend fun bytes(file: GivenFile, max: Long): ByteArray? = withContext(Dispatchers.IO) {
        File(file.ref).takeIf { it.isFile && it.length() <= max }?.readBytes()
    }

    override suspend fun text(file: GivenFile): String? = (DesktopDocuments.read(File(file.ref)) as? DocumentPick.Picked)?.text

    override suspend fun extractAudio(file: GivenFile, format: FileTasks.AudioFormat, progress: (String) -> Unit): MadeFile = withContext(Dispatchers.IO) {
        val out = fresh(FileWorks.outName(file.name, if (file.kind == Kind.AUDIO) "" else "ses", format.ext), File(file.ref))
        DesktopMediaWorks.run(DesktopMediaWorks.audioArgs(need().ffmpeg, File(file.ref), format, out))
        made(out)
    }

    override suspend fun toMp4(file: GivenFile, progress: (String) -> Unit): MadeFile = withContext(Dispatchers.IO) {
        val t = need()
        val src = File(file.ref)
        val (video, _) = DesktopMediaWorks.streams(t.ffprobe, src)
        val out = fresh(FileWorks.outName(file.name, "", "mp4"), src)
        DesktopMediaWorks.run(DesktopMediaWorks.mp4Args(t.ffmpeg, src, out, hasVideo = video && file.kind == Kind.VIDEO))
        made(out)
    }

    override suspend fun burn(file: GivenFile, cues: List<Subtitles.Cue>, progress: (String) -> Unit): MadeFile = withContext(Dispatchers.IO) {
        val t = need()
        val work = kotlin.io.path.createTempDirectory("rick-burn").toFile()
        try {
            // A plain name in a folder of Rick's own keeps the filter's quoting simple.
            val srt = File(work, "a.srt").apply { writeText(Subtitles.srt(cues)) }
            val out = fresh(FileWorks.outName(file.name, "altyazili", "mp4"), File(file.ref))
            DesktopMediaWorks.run(DesktopMediaWorks.burnArgs(t.ffmpeg, File(file.ref), srt, out))
            made(out)
        } finally {
            work.deleteRecursively()
        }
    }

    override suspend fun slides(name: String, cards: List<SlideCard>, voice: Recorded?, progress: (String) -> Unit): MadeFile = withContext(Dispatchers.IO) {
        val t = need()
        val work = kotlin.io.path.createTempDirectory("rick-slides").toFile()
        try {
            val pictures = cards.mapIndexed { i, c ->
                File(work, "k$i.png").also { ImageIO.write(card(c), "png", it) } to c.seconds
            }
            val wav = voice?.let { File(work, "v.wav").apply { writeBytes(AudioChunks.wav(it.samples, it.rate)) } }
            val out = fresh(name, null)
            DesktopMediaWorks.run(DesktopMediaWorks.slidesArgs(t.ffmpeg, pictures, wav, out))
            made(out)
        } finally {
            work.deleteRecursively()
        }
    }

    override suspend fun dub(file: GivenFile, voice: Recorded, progress: (String) -> Unit): MadeFile = withContext(Dispatchers.IO) {
        val t = need()
        val src = File(file.ref)
        val work = kotlin.io.path.createTempDirectory("rick-dub").toFile()
        try {
            val wav = File(work, "v.wav").apply { writeBytes(AudioChunks.wav(voice.samples, voice.rate)) }
            val (hasVideo0, hasAudio) = DesktopMediaWorks.streams(t.ffprobe, src)
            val hasVideo = hasVideo0 && file.kind == Kind.VIDEO
            val ext = if (hasVideo) "mp4" else "m4a"
            val copy = src.extension.lowercase() in setOf("mp4", "m4v", "mov")
            val out = fresh(FileWorks.outName(file.name, "dublaj", ext), src)
            DesktopMediaWorks.run(DesktopMediaWorks.dubArgs(t.ffmpeg, src, wav, out, hasAudio, hasVideo, copy))
            made(out)
        } finally {
            work.deleteRecursively()
        }
    }

    override val lipGroup: String? get() = lips?.let { io.github.ahmetdurmus1218.jarvis.voiceclone.LipSync.GROUP }
    override fun lipsReady(): Boolean = lips?.ready() == true

    override suspend fun lipSync(file: GivenFile, speech: Recorded, keepOriginal: Boolean, progress: (String) -> Unit): MadeFile = withContext(Dispatchers.IO) {
        val engine = lips ?: error("Dudak senkronu yok")
        val src = File(file.ref)
        val out = fresh(FileWorks.outName(file.name, if (keepOriginal) "dublaj-dudak" else "konusan", "mp4"), src)
        val job = coroutineContext[kotlinx.coroutines.Job]
        engine.make(need(), src, photo = file.kind == Kind.IMAGE, speech, keepOriginal, out, progress) { job?.isActive == false }
        made(out)
    }

    override val editGroup: String? get() = photoEdit?.let { io.github.ahmetdurmus1218.jarvis.desktop.picture.DesktopPhotoEdit.GROUP }
    override fun editReady(): Boolean = photoEdit?.ready() == true

    override suspend fun editPhoto(file: GivenFile, instruction: String, progress: (String) -> Unit): MadeFile = withContext(Dispatchers.IO) {
        val engine = photoEdit ?: error("Fotoğraf düzenleme yok")
        val src = File(file.ref)
        val out = fresh(FileWorks.outName(file.name, "duzenlendi", "png"), src)
        progress("Fotoğraf düzenleniyor (ekran kartında, yaklaşık yarım dakika)…")
        if (!engine.edit(src, instruction, out)) {
            out.delete()
            throw kotlinx.coroutines.CancellationException("durduruldu")
        }
        made(out)
    }

    override suspend fun saveText(name: String, text: String): MadeFile = withContext(Dispatchers.IO) {
        val out = fresh(name, null)
        out.writeText(text)
        made(out)
    }

    override suspend fun saveBytes(name: String, bytes: ByteArray, mime: String): MadeFile = withContext(Dispatchers.IO) {
        val out = fresh(name, null)
        out.writeBytes(bytes)
        made(out)
    }

    override fun show(made: MadeFile): Boolean = runCatching {
        val f = File(made.where)
        if (System.getProperty("os.name").lowercase().startsWith("windows")) {
            ProcessBuilder("explorer.exe", "/select,", f.absolutePath).start()
        } else {
            java.awt.Desktop.getDesktop().open(f.parentFile)
        }
        true
    }.getOrDefault(false)

    /** A free name in the output folder; never the user's own file. */
    private fun fresh(name: String, source: File?): File {
        val dir = outDir().apply { mkdirs() }
        val base = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.', "")
        var f = File(dir, name)
        var n = 2
        while (f.exists() || (source != null && f.canonicalPath == source.canonicalPath)) {
            f = File(dir, "$base ($n)${if (ext.isEmpty()) "" else ".$ext"}")
            n++
        }
        return f
    }

    private fun made(f: File) = MadeFile(f.name, f.absolutePath)

    companion object {
        const val W = 1280
        const val H = 720

        fun defaultOutDir(): File {
            val home = File(System.getProperty("user.home"))
            return File(home, "Documents").takeIf { it.isDirectory }?.let { File(it, "Rick") } ?: File(home, "Rick")
        }

        fun given(f: File): GivenFile = GivenFile(f.name, null, f.absolutePath, f.length())

        /** A card: the picture filling the frame and darkened under the words, or Rick's dark gradient. */
        fun card(c: SlideCard): BufferedImage {
            val img = BufferedImage(W, H, BufferedImage.TYPE_INT_RGB)
            val g = img.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            val pic = c.picture?.let { runCatching { ImageIO.read(ByteArrayInputStream(it)) }.getOrNull() }
            if (pic != null) {
                val k = maxOf(W.toDouble() / pic.width, H.toDouble() / pic.height)
                val w = (pic.width * k).toInt(); val h = (pic.height * k).toInt()
                g.drawImage(pic, (W - w) / 2, (H - h) / 2, w, h, null)
                g.paint = GradientPaint(0f, H * 0.35f, Color(0, 0, 0, 0), 0f, H.toFloat(), Color(0, 0, 0, 215))
                g.fillRect(0, 0, W, H)
            } else {
                g.paint = GradientPaint(0f, 0f, Color(0x10, 0x14, 0x18), W.toFloat(), H.toFloat(), Color(0x0B, 0x2A, 0x3A))
                g.fillRect(0, 0, W, H)
                g.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.18f)
                g.color = Color(0x4F, 0xD1, 0xE8)
                g.fillOval(W - 380, -160, 560, 560)
                g.composite = AlphaComposite.SrcOver
            }
            val margin = 80
            val maxW = W - 2 * margin
            val titleFont = Font(Font.SANS_SERIF, Font.BOLD, 58)
            val bodyFont = Font(Font.SANS_SERIF, Font.PLAIN, 34)
            val title = wrap(g.getFontMetrics(titleFont), c.title, maxW).take(2)
            val body = c.text.lines().flatMap { wrap(g.getFontMetrics(bodyFont), it, maxW) }.take(6)
            val titleH = title.size * 70
            val bodyH = body.size * 46
            var y = if (pic != null) H - margin - bodyH - titleH - 10 else (H - titleH - bodyH - 20) / 2 + 50
            g.color = Color(0x4F, 0xD1, 0xE8)
            g.fillRect(margin, y - 82, 90, 6)
            g.color = Color.WHITE
            g.font = titleFont
            title.forEach { g.drawString(it, margin, y); y += 70 }
            y += 10
            g.color = Color(0xD8, 0xE6, 0xEC)
            g.font = bodyFont
            body.forEach { g.drawString(it, margin, y); y += 46 }
            g.dispose()
            return img
        }

        private fun wrap(fm: java.awt.FontMetrics, text: String, maxW: Int): List<String> {
            val out = mutableListOf<String>()
            var line = ""
            for (w in text.split(' ').filter { it.isNotEmpty() }) {
                val next = if (line.isEmpty()) w else "$line $w"
                if (fm.stringWidth(next) <= maxW || line.isEmpty()) line = next else { out += line; line = w }
            }
            if (line.isNotEmpty()) out += line
            return out
        }
    }
}

internal object DesktopNotes {
    /** Walks [dir] read-only: notes' text and every file's path ("is/plan.md"); hidden folders are skipped. */
    fun read(dir: File): io.github.ahmetdurmus1218.jarvis.ui.NoteFolder {
        val limits = io.github.ahmetdurmus1218.jarvis.ui.NoteFolderLimits
        val notes = LinkedHashMap<String, String>()
        val all = HashSet<String>()
        var skipped = 0
        var total = 0L
        dir.walkTopDown().maxDepth(limits.MAX_DEPTH + 1)
            .onEnter { it == dir || !it.name.startsWith(".") }
            .filter { it.isFile }
            .take(limits.MAX_ENTRIES)
            .forEach { f ->
                val rel = f.relativeTo(dir).invariantSeparatorsPath
                all += rel
                if (!io.github.ahmetdurmus1218.jarvis.core.notes.NoteScan.isNote(rel)) return@forEach
                if (f.length() > limits.MAX_NOTE_BYTES || total > limits.MAX_TOTAL_CHARS) { skipped++; return@forEach }
                val text = runCatching { f.readText() }.getOrNull() ?: run { skipped++; return@forEach }
                total += text.length
                notes[rel] = text
            }
        return io.github.ahmetdurmus1218.jarvis.ui.NoteFolder(dir.name, notes, all, skipped)
    }
}
