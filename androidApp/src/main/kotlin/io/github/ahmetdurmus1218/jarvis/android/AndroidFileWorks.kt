package io.github.ahmetdurmus1218.jarvis.android

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.media.ExifInterface
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaFormat
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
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
import io.github.ahmetdurmus1218.jarvis.ui.MediaReader
import io.github.ahmetdurmus1218.jarvis.ui.Recorded
import io.github.ahmetdurmus1218.jarvis.ui.SlideCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile

/**
 * File jobs on the phone (D100) with Android's own codecs ([MediaKit]) and a pure-Java MP3 encoder.
 * Made files go to İndirilenler/Rick through MediaStore (no storage permission); the user's file is
 * only read.
 */
class AndroidFileWorks(
    private val context: Context,
    private val media: MediaReader?,
    private val pickUri: suspend () -> Uri?,
    /** Where finished files go; tests give a folder of their own. Null: İndirilenler/Rick. */
    private val outDir: File? = null,
    /** The system folder picker (a folder of notes, read-only); null: not available. */
    private val pickTree: suspend () -> Uri? = { null },
) : FileWorks {
    private val made = HashMap<String, Uri>()

    override suspend fun pickNotes(): io.github.ahmetdurmus1218.jarvis.ui.NoteFolder? {
        val tree = pickTree() ?: return null
        return withContext(Dispatchers.IO) { runCatching { readNotes(tree) }.onFailure { Log.w(TAG, "notes folder", it) }.getOrNull() }
    }

    /** Walks the picked folder with the system's document API: lists names and opens notes for reading only. */
    private fun readNotes(tree: Uri): io.github.ahmetdurmus1218.jarvis.ui.NoteFolder {
        val limits = io.github.ahmetdurmus1218.jarvis.ui.NoteFolderLimits
        val cr = context.contentResolver
        val rootId = android.provider.DocumentsContract.getTreeDocumentId(tree)
        val rootName = cr.query(
            android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, rootId),
            arrayOf(android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null,
        )?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: "Klasör"
        val notes = LinkedHashMap<String, String>()
        val all = HashSet<String>()
        var skipped = 0
        var total = 0L
        var seen = 0
        val queue = ArrayDeque<Pair<String, String>>()
        queue.add(rootId to "")
        val columns = arrayOf(
            android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE,
            android.provider.DocumentsContract.Document.COLUMN_SIZE,
        )
        while (queue.isNotEmpty() && seen < limits.MAX_ENTRIES) {
            val (id, prefix) = queue.removeFirst()
            cr.query(android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree, id), columns, null, null, null)?.use { c ->
                while (c.moveToNext() && seen < limits.MAX_ENTRIES) {
                    seen++
                    val childId = c.getString(0) ?: continue
                    val name = c.getString(1) ?: continue
                    val mime = c.getString(2)
                    val size = if (c.isNull(3)) -1L else c.getLong(3)
                    val rel = prefix + name
                    if (mime == android.provider.DocumentsContract.Document.MIME_TYPE_DIR) {
                        // Hidden folders (.obsidian, .git) hold settings, not notes.
                        if (!name.startsWith(".") && prefix.count { it == '/' } < limits.MAX_DEPTH) queue.add(childId to "$rel/")
                        continue
                    }
                    all += rel
                    if (!io.github.ahmetdurmus1218.jarvis.core.notes.NoteScan.isNote(rel)) continue
                    if (size > limits.MAX_NOTE_BYTES || total > limits.MAX_TOTAL_CHARS) { skipped++; continue }
                    val text = cr.openInputStream(android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, childId))?.use { input ->
                        val bytes = input.readBytes()
                        if (bytes.size > limits.MAX_NOTE_BYTES) null else bytes.decodeToString()
                    }
                    if (text == null) { skipped++; continue }
                    total += text.length
                    notes[rel] = text
                }
            }
        }
        return io.github.ahmetdurmus1218.jarvis.ui.NoteFolder(rootName, notes, all, skipped)
    }

    override suspend fun pick(): GivenFile? {
        val uri = pickUri() ?: return null
        return given(context, uri)
    }

    override fun can(job: Job): Boolean = job != Job.CloneVoice && job !is Job.LipSync && job !is Job.EditPhoto

    override suspend fun read(file: GivenFile, maxSeconds: Int): MediaClip? = withContext(Dispatchers.IO) {
        (media as? AndroidMedia)?.let { m -> runCatching { m.readUri(Uri.parse(file.ref), maxSeconds) }.onFailure { Log.w(TAG, "read failed", it) }.getOrNull() }
    }

    override suspend fun bytes(file: GivenFile, max: Long): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openInputStream(src(file).uri!!)?.use { input ->
                val buf = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(1 shl 16)
                var total = 0L
                while (true) {
                    val n = input.read(chunk)
                    if (n < 0) break
                    total += n
                    if (total > max) return@runCatching null
                    buf.write(chunk, 0, n)
                }
                buf.toByteArray()
            }
        }.getOrNull()
    }

    override suspend fun text(file: GivenFile): String? = (AndroidDocuments.read(context, Uri.parse(file.ref)) as? DocumentPick.Picked)?.text

    private fun src(file: GivenFile) = MediaKit.Source(uri = Uri.parse(file.ref))
    private fun work(ext: String) = File.createTempFile("rick-work", ".$ext", context.cacheDir)

    override suspend fun imageToPdf(file: GivenFile): MadeFile = withContext(Dispatchers.IO) {
        require(file.kind == Kind.IMAGE)
        val bytes = bytes(file, 32L shl 20) ?: error("Resim açılamadı veya 32 MB sınırını aşıyor.")
        val bounds = BitmapFactory.Options().also { it.inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) error("Resim biçimi okunamadı.")
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 3_200) sample *= 2
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().also { it.inSampleSize = sample })
            ?: error("Resim açılamadı.")
        val orientation = runCatching {
            ExifInterface(bytes.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val matrix = Matrix().apply {
            when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> { setRotate(90f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> { setRotate(-90f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(-90f)
            }
        }
        val out = work("pdf")
        var bitmap = raw
        try {
            if (!matrix.isIdentity) bitmap = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
            val document = PdfDocument()
            try {
                val landscape = bitmap.width > bitmap.height
                val w = if (landscape) 842 else 595
                val h = if (landscape) 595 else 842
                val page = document.startPage(PdfDocument.PageInfo.Builder(w, h, 1).create())
                try {
                    val scale = minOf((w - 32f) / bitmap.width, (h - 32f) / bitmap.height)
                    val bw = bitmap.width * scale
                    val bh = bitmap.height * scale
                    page.canvas.drawColor(Color.WHITE)
                    page.canvas.drawBitmap(bitmap, null, RectF((w - bw) / 2f, (h - bh) / 2f, (w + bw) / 2f, (h + bh) / 2f), Paint(Paint.FILTER_BITMAP_FLAG))
                } finally {
                    document.finishPage(page)
                }
                out.outputStream().use(document::writeTo)
            } finally {
                document.close()
            }
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            publish(out, FileWorks.outName(file.name, "", "pdf"), "application/pdf")
        } finally {
            if (bitmap !== raw) bitmap.recycle()
            raw.recycle()
            out.delete()
        }
    }

    override suspend fun extractAudio(file: GivenFile, format: FileTasks.AudioFormat, progress: (String) -> Unit): MadeFile = withContext(Dispatchers.IO) {
        val name = FileWorks.outName(file.name, if (file.kind == Kind.AUDIO) "" else "ses", format.ext)
        val out = work(format.ext)
        try {
            when (format) {
                FileTasks.AudioFormat.MP3 -> out.outputStream().buffered().use { o ->
                    var enc: Mp3Encoder? = null
                    MediaKit.decodeAudio(context, src(file)) { pcm, frames, rate, ch ->
                        val e = enc ?: Mp3Encoder(rate, minOf(ch, 2), out = o).also { enc = it }
                        e.write(if (ch <= 2) pcm else downmix(pcm, frames, ch), frames)
                        true
                    } ?: error("Bu dosyada ses yok")
                    enc?.close()
                }
                FileTasks.AudioFormat.WAV -> writeWav(file, out)
                FileTasks.AudioFormat.M4A -> {
                    val tracks = MediaKit.tracks(context, src(file))
                    val a = MediaKit.audioTrack(tracks) ?: error("Bu dosyada ses yok")
                    // AAC already: copied as it is, no loss.
                    if (a.mime == MediaFormat.MIMETYPE_AUDIO_AAC) MediaKit.mux(context, out, listOf(src(file) to a.index))
                    else aacOf(src(file), out, gain = null)
                }
            }
            publish(out, name, format.mime)
        } finally {
            out.delete()
        }
    }

    private fun writeWav(file: GivenFile, out: File) {
        RandomAccessFile(out, "rw").use { raf ->
            raf.setLength(0)
            raf.write(ByteArray(44))
            var rate = 0; var channels = 0; var bytes = 0L
            MediaKit.decodeAudio(context, src(file)) { pcm, frames, r, ch ->
                rate = r; channels = minOf(ch, 2)
                val s = if (ch <= 2) pcm else downmix(pcm, frames, ch)
                val b = ByteArray(frames * channels * 2)
                for (i in 0 until frames * channels) { b[2 * i] = s[i].toByte(); b[2 * i + 1] = (s[i].toInt() shr 8).toByte() }
                raf.write(b)
                bytes += b.size
                true
            } ?: error("Bu dosyada ses yok")
            val header = AudioChunks.wav(FloatArray(0), rate).copyOf(44)
            fun i32(at: Int, v: Int) { for (k in 0 until 4) header[at + k] = (v ushr (8 * k)).toByte() }
            fun i16(at: Int, v: Int) { header[at] = v.toByte(); header[at + 1] = (v ushr 8).toByte() }
            i32(4, (36 + bytes).toInt()); i16(22, channels); i32(28, rate * channels * 2); i16(32, channels * 2); i32(40, bytes.toInt())
            raf.seek(0)
            raf.write(header)
        }
    }

    /** The first audio track as AAC; [gain] changes the samples first (a dub's quieter original + voice). */
    private fun aacOf(source: MediaKit.Source, out: File, gain: ((ShortArray, Int, Int, Int, Long) -> ShortArray)?): Boolean {
        var made = false
        val first = MediaKit.decodeAudio(context, source) { _, _, _, _ -> false } ?: return false
        val (rate, ch0) = first
        val ch = minOf(ch0, 2)
        MediaKit.encodeAac(out, rate, ch) { write ->
            var at = 0L
            MediaKit.decodeAudio(context, source) { pcm, frames, r, c ->
                var s = if (c <= 2) pcm else downmix(pcm, frames, c)
                if (gain != null) s = gain(s, frames, r, minOf(c, 2), at)
                write(s, frames)
                at += frames
                made = true
                true
            }
        }
        return made
    }

    private fun downmix(pcm: ShortArray, frames: Int, ch: Int) = ShortArray(frames * 2) { i ->
        val f = i / 2
        var sum = 0
        for (c in 0 until ch) sum += pcm[f * ch + c]
        (sum / ch).toShort()
    }

    override suspend fun toMp4(file: GivenFile, progress: (String) -> Unit): MadeFile = withContext(Dispatchers.IO) {
        val name = FileWorks.outName(file.name, "", "mp4")
        val tracks = MediaKit.tracks(context, src(file))
        val v = MediaKit.videoTrack(tracks)?.takeIf { file.kind == Kind.VIDEO }
        val a = MediaKit.audioTrack(tracks)
        val out = work("mp4")
        val temps = mutableListOf<File>()
        try {
            val video: Pair<MediaKit.Source, Int>? = when {
                v == null -> {
                    // A sound: one still card for its length (2 frames a second).
                    val seconds = durationSeconds(tracks).coerceAtLeast(1.0)
                    val t = work("mp4").also { temps += it }
                    val card = card(SlideCard(file.name.substringBeforeLast('.'), "", null, seconds))
                    val px = IntArray(W * H).also { card.getPixels(it, 0, W, 0, 0, W, H) }
                    card.recycle()
                    MediaKit.encodeVideo(t, W, H, 2, (seconds * 2).toInt().coerceAtLeast(1), { progress("Video yapılıyor… %$it") }) { _, argb -> px.copyInto(argb) }
                    MediaKit.Source(file = t) to 0
                }
                v.mime in MediaKit.MP4_VIDEO -> src(file) to v.index
                else -> {
                    val t = work("mp4").also { temps += it }
                    MediaKit.reencode(context, src(file), t, progress = { progress("Video çevriliyor… %$it") }) { _, _ -> }
                    MediaKit.Source(file = t) to 0
                }
            }
            val audio = a?.let {
                if (it.mime == MediaFormat.MIMETYPE_AUDIO_AAC) src(file) to it.index
                else { val t = work("m4a").also { f -> temps += f }; aacOf(src(file), t, null); MediaKit.Source(file = t) to 0 }
            }
            MediaKit.mux(context, out, listOfNotNull(video, audio), if (video?.first?.uri != null) MediaKit.rotationOf(v) else 0)
            publish(out, name, "video/mp4")
        } finally {
            out.delete(); temps.forEach { it.delete() }
        }
    }

    private fun durationSeconds(tracks: List<MediaKit.TrackInfo>): Double =
        tracks.mapNotNull { t -> t.format.takeIf { it.containsKey(MediaFormat.KEY_DURATION) }?.getLong(MediaFormat.KEY_DURATION) }.maxOrNull()?.let { it / 1e6 } ?: 0.0

    override suspend fun burn(file: GivenFile, cues: List<Subtitles.Cue>, progress: (String) -> Unit): MadeFile = withContext(Dispatchers.IO) {
        val name = FileWorks.outName(file.name, "altyazili", "mp4")
        val tracks = MediaKit.tracks(context, src(file))
        val a = MediaKit.audioTrack(tracks)
        val video = work("mp4"); val out = work("mp4"); val temps = mutableListOf(video, out)
        try {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.DEFAULT_BOLD }
            val outline = Paint(paint).apply { color = Color.BLACK; style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
            MediaKit.reencode(context, src(file), video, progress = { progress("Altyazı yazılıyor… %$it") }) { c, us ->
                val ms = us / 1000
                val cue = cues.firstOrNull { ms >= it.startMs && ms < it.endMs } ?: return@reencode
                val size = c.height * 0.052f
                paint.textSize = size; outline.textSize = size; outline.strokeWidth = size / 7
                val lines = cue.text.lines()
                var y = c.height - size * 0.9f - (lines.size - 1) * size * 1.2f
                for (l in lines) {
                    val x = (c.width - paint.measureText(l)) / 2
                    c.drawText(l, x, y, outline); c.drawText(l, x, y, paint)
                    y += size * 1.2f
                }
            }
            val audio = a?.let {
                if (it.mime == MediaFormat.MIMETYPE_AUDIO_AAC) src(file) to it.index
                else { val t = work("m4a").also { f -> temps += f }; aacOf(src(file), t, null); MediaKit.Source(file = t) to 0 }
            }
            MediaKit.mux(context, out, listOfNotNull(MediaKit.Source(file = video) to 0, audio))
            publish(out, name, "video/mp4")
        } finally {
            temps.forEach { it.delete() }
        }
    }

    override suspend fun slides(name: String, cards: List<SlideCard>, voice: Recorded?, progress: (String) -> Unit): MadeFile = withContext(Dispatchers.IO) {
        val fps = 10
        val video = work("mp4"); val sound = work("m4a"); val out = work("mp4")
        try {
            val pictures = cards.map { c -> card(c).let { b -> IntArray(W * H).also { b.getPixels(it, 0, W, 0, 0, W, H); b.recycle() } } }
            val starts = cards.runningFold(0) { at, c -> at + (c.seconds * fps).toInt() }
            val total = starts.last()
            MediaKit.encodeVideo(video, W, H, fps, total, { progress("Video yapılıyor… %$it") }) { i, argb ->
                val k = (starts.indexOfLast { it <= i }).coerceIn(0, cards.size - 1)
                val local = i - starts[k]; val len = starts[k + 1] - starts[k]
                // A short fade in and out of black at each card's edges.
                val fade = minOf(1f, minOf(local + 1, len - local) / 4f)
                val src = pictures[k]
                if (fade >= 1f) src.copyInto(argb)
                else for (p in argb.indices) {
                    val v = src[p]
                    argb[p] = (0xff shl 24) or (((v shr 16 and 0xff) * fade).toInt() shl 16) or (((v shr 8 and 0xff) * fade).toInt() shl 8) or ((v and 0xff) * fade).toInt()
                }
            }
            val tracks = mutableListOf(MediaKit.Source(file = video) to 0)
            if (voice != null) {
                val s = voice.samples
                val length = total.toLong() * voice.rate / fps
                MediaKit.encodeAac(sound, voice.rate, 1, 128_000) { write ->
                    var at = 0L
                    while (at < length) {
                        val n = minOf(8192L, length - at).toInt()
                        write(ShortArray(n) { i -> ((s.getOrElse((at + i).toInt()) { 0f }).coerceIn(-1f, 1f) * 32767f).toInt().toShort() }, n)
                        at += n
                    }
                }
                tracks += MediaKit.Source(file = sound) to 0
            }
            MediaKit.mux(context, out, tracks)
            publish(out, name, "video/mp4")
        } finally {
            video.delete(); sound.delete(); out.delete()
        }
    }

    override suspend fun dub(file: GivenFile, voice: Recorded, progress: (String) -> Unit): MadeFile = withContext(Dispatchers.IO) {
        val tracks = MediaKit.tracks(context, src(file))
        val v = MediaKit.videoTrack(tracks)?.takeIf { file.kind == Kind.VIDEO }
        val hasAudio = MediaKit.audioTrack(tracks) != null
        val name = FileWorks.outName(file.name, "dublaj", if (v != null) "mp4" else "m4a")
        val sound = work("m4a"); val out = work("mp4"); val temps = mutableListOf(sound, out)
        try {
            progress("Sesler karıştırılıyor…")
            val vs = voice.samples
            fun voiceAt(frame: Long, rate: Int): Float {
                val x = frame.toDouble() * voice.rate / rate
                val i = x.toInt()
                return if (i + 1 < vs.size) (vs[i] + (vs[i + 1] - vs[i]) * (x - i).toFloat()) else vs.getOrElse(i) { 0f }
            }
            if (hasAudio) {
                aacOf(src(file), sound) { s, frames, rate, ch, at ->
                    ShortArray(frames * ch) { i ->
                        val f = at + i / ch
                        ((s[i] / 32768f * KEEP + voiceAt(f, rate)).coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                    }
                }
            } else {
                MediaKit.encodeAac(sound, voice.rate, 1, 128_000) { write ->
                    write(ShortArray(vs.size) { (vs[it].coerceIn(-1f, 1f) * 32767f).toInt().toShort() }, vs.size)
                }
            }
            if (v == null) {
                publish(sound, name, "audio/mp4")
            } else {
                val video = if (v.mime in MediaKit.MP4_VIDEO) src(file) to v.index else {
                    val t = work("mp4").also { temps += it }
                    MediaKit.reencode(context, src(file), t, progress = { progress("Video çevriliyor… %$it") }) { _, _ -> }
                    MediaKit.Source(file = t) to 0
                }
                MediaKit.mux(context, out, listOf(video, MediaKit.Source(file = sound) to 0), if (video.first.uri != null) MediaKit.rotationOf(v) else 0)
                publish(out, name, "video/mp4")
            }
        } finally {
            temps.forEach { it.delete() }
        }
    }

    override suspend fun saveText(name: String, text: String): MadeFile = withContext(Dispatchers.IO) {
        val f = work("txt")
        try {
            f.writeText(text)
            publish(f, name, if (name.endsWith(".srt")) "application/x-subrip" else "text/plain")
        } finally {
            f.delete()
        }
    }

    override suspend fun saveBytes(name: String, bytes: ByteArray, mime: String): MadeFile = withContext(Dispatchers.IO) {
        val f = work(name.substringAfterLast('.', "bin"))
        try {
            f.writeBytes(bytes)
            publish(f, name, mime)
        } finally {
            f.delete()
        }
    }

    override fun show(made: MadeFile): Boolean {
        val uri = this.made[made.where] ?: return false
        return runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType(uri, context.contentResolver.getType(uri))
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            true
        }.getOrDefault(false)
    }

    /** Copies a finished work file to İndirilenler/Rick (or the test folder), in pieces. */
    private fun publish(file: File, name: String, mime: String): MadeFile {
        outDir?.let { dir ->
            dir.mkdirs()
            var f = File(dir, name); var n = 2
            while (f.exists()) { f = File(dir, "${name.substringBeforeLast('.')} ($n).${name.substringAfterLast('.')}"); n++ }
            file.copyTo(f)
            return MadeFile(f.name, f.absolutePath)
        }
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, "Download/Rick")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("İndirilenler'e yazılamadı")
        resolver.openOutputStream(uri)?.use { o -> file.inputStream().use { it.copyTo(o, 1 shl 16) } } ?: error("İndirilenler'e yazılamadı")
        resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        // The store may have renamed it ("ses (1).mp3").
        val shown = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: name
        val where = "İndirilenler/Rick/$shown"
        made[where] = uri
        return MadeFile(shown, where)
    }

    companion object {
        private const val TAG = "RickFiles"
        const val W = 1280
        const val H = 720
        private const val KEEP = 0.18f

        fun given(context: Context, uri: Uri): GivenFile {
            val (name, size) = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) (c.getString(0) ?: "dosya") to (if (c.isNull(1)) -1L else c.getLong(1)) else null
            } ?: ("dosya" to -1L)
            return GivenFile(name, context.contentResolver.getType(uri), uri.toString(), size)
        }

        /** A card: the picture filling the frame and darkened under the words, or Rick's dark gradient. */
        fun card(c: SlideCard): Bitmap {
            val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
            val g = Canvas(bmp)
            val pic = c.picture?.let { runCatching { BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull() }
            val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            if (pic != null) {
                val k = maxOf(W.toFloat() / pic.width, H.toFloat() / pic.height)
                val w = (pic.width * k).toInt(); val h = (pic.height * k).toInt()
                g.drawBitmap(pic, null, Rect((W - w) / 2, (H - h) / 2, (W + w) / 2, (H + h) / 2), p)
                pic.recycle()
                p.shader = LinearGradient(0f, H * 0.35f, 0f, H.toFloat(), Color.argb(0, 0, 0, 0), Color.argb(215, 0, 0, 0), Shader.TileMode.CLAMP)
                g.drawRect(0f, 0f, W.toFloat(), H.toFloat(), p)
            } else {
                p.shader = LinearGradient(0f, 0f, W.toFloat(), H.toFloat(), Color.rgb(0x10, 0x14, 0x18), Color.rgb(0x0B, 0x2A, 0x3A), Shader.TileMode.CLAMP)
                g.drawRect(0f, 0f, W.toFloat(), H.toFloat(), p)
                p.shader = null
                p.color = Color.argb(46, 0x4F, 0xD1, 0xE8)
                g.drawCircle(W - 100f, 120f, 280f, p)
            }
            p.shader = null
            val margin = 80f
            val maxW = W - 2 * margin
            val titleP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 58f; typeface = Typeface.DEFAULT_BOLD }
            val bodyP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(0xD8, 0xE6, 0xEC); textSize = 34f }
            val title = wrap(titleP, c.title, maxW).take(2)
            val body = c.text.lines().flatMap { wrap(bodyP, it, maxW) }.take(6)
            val titleH = title.size * 70; val bodyH = body.size * 46
            var y = (if (pic != null) H - margin - bodyH - titleH - 10 else (H - titleH - bodyH - 20) / 2f + 50).toFloat()
            g.drawRect(margin, y - 82, margin + 90, y - 76, Paint().apply { color = Color.rgb(0x4F, 0xD1, 0xE8) })
            title.forEach { g.drawText(it, margin, y, titleP); y += 70 }
            y += 10
            body.forEach { g.drawText(it, margin, y, bodyP); y += 46 }
            return bmp
        }

        private fun wrap(p: Paint, text: String, maxW: Float): List<String> {
            val out = mutableListOf<String>()
            var line = ""
            for (w in text.split(' ').filter { it.isNotEmpty() }) {
                val next = if (line.isEmpty()) w else "$line $w"
                if (p.measureText(next) <= maxW || line.isEmpty()) line = next else { out += line; line = w }
            }
            if (line.isNotEmpty()) out += line
            return out
        }
    }
}
