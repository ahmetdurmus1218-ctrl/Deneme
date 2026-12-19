package io.github.ahmetdurmus1218.jarvis.ui

import io.github.ahmetdurmus1218.jarvis.core.media.FileTasks
import io.github.ahmetdurmus1218.jarvis.core.media.MediaClip
import io.github.ahmetdurmus1218.jarvis.core.media.Subtitles

/** A file the user gave Rick: [ref] is its path (PC) or content address (phone); it is only ever read. */
class GivenFile(val name: String, val mime: String?, val ref: String, val size: Long = -1) {
    val kind: FileTasks.Kind = FileTasks.kindOf(name, mime)
}

/**
 * A folder of notes the user picked, read once and read-only: each note's text (.md, .markdown, .txt) by its
 * path inside the folder ("is/plan.md"), and every file's path, so links to pictures can be checked too.
 * [skipped]: notes left unread because they or the folder were too large.
 */
class NoteFolder(val name: String, val notes: Map<String, String>, val all: Set<String>, val skipped: Int = 0)

/** A file Rick made, and where the user finds it ("İndirilenler/Rick/ses.mp3"). */
class MadeFile(val name: String, val where: String)

/** A card of a slide or intro video: a picture (JPEG/PNG) or a plain dark card, with the words on it. */
class SlideCard(val title: String, val text: String, val picture: ByteArray?, val seconds: Double)

/** Speech made into samples instead of played (narration, dubbing). */
class Recorded(val samples: FloatArray, val rate: Int, val voice: String)

/**
 * Making things from a file the user gives (D100). One place for every job; each job runs only when the
 * user asks for it, and the result is a new file: the user's own file is never changed. Platforms do the
 * media work (FFmpeg on the PC, MediaCodec on the phone); the planning is shared (:core).
 */
interface FileWorks {
    /** Lock-file group the work needs (the PC's FFmpeg); null when the device has what it needs. */
    val group: String? get() = null
    fun ready(): Boolean = true

    /** The system file picker, any file. */
    suspend fun pick(): GivenFile?

    /** The system folder picker, for a folder of notes; read-only. Null: cancelled or not on this device. */
    suspend fun pickNotes(): NoteFolder? = null

    /** What the device can make now. A job it cannot make is explained, never silently dropped. */
    fun can(job: FileTasks.Job): Boolean

    /** Reads a video / sound file for listening and looking ([maxSeconds] of sound). */
    suspend fun read(file: GivenFile, maxSeconds: Int): MediaClip?

    /** The bytes of a small file (a picture, a document, a subtitle file); null if too big or unreadable. */
    suspend fun bytes(file: GivenFile, max: Long = 64L shl 20): ByteArray?

    /** The text of a document (PDF / TXT / MD / SRT), read on the device; null if it has none. */
    suspend fun text(file: GivenFile): String?

    suspend fun extractAudio(file: GivenFile, format: FileTasks.AudioFormat, progress: (String) -> Unit): MadeFile
    /** A local, single-page PDF copy of an image. The original is never changed. */
    suspend fun imageToPdf(file: GivenFile): MadeFile = throw UnsupportedOperationException("imageToPdf")

    suspend fun toMp4(file: GivenFile, progress: (String) -> Unit): MadeFile
    suspend fun burn(file: GivenFile, cues: List<Subtitles.Cue>, progress: (String) -> Unit): MadeFile

    /** A video of [cards] one after the other with [voice] under them; named after [name]. */
    suspend fun slides(name: String, cards: List<SlideCard>, voice: Recorded?, progress: (String) -> Unit): MadeFile

    /** The video with its sound turned down and [voice] laid over it (a dub). */
    suspend fun dub(file: GivenFile, voice: Recorded, progress: (String) -> Unit): MadeFile

    /** Lock-file group of the lip-sync models (D110); null where the device cannot move lips. */
    val lipGroup: String? get() = null
    fun lipsReady(): Boolean = false

    /**
     * The face in [file] (a video, or a photo held still for as long as the speech) with its mouth
     * following [speech] (D110). [keepOriginal]: the video's own sound stays, turned down, under the
     * speech (a dub); else only the speech is heard. The made video is marked as made by Rick.
     */
    suspend fun lipSync(file: GivenFile, speech: Recorded, keepOriginal: Boolean, progress: (String) -> Unit): MadeFile =
        throw UnsupportedOperationException("lipSync")

    /** Lock-file group of the photo-editing model (D125); null where the device cannot edit photos. */
    val editGroup: String? get() = null
    fun editReady(): Boolean = false

    /**
     * [file] (a photo) changed as [instruction] (short English) says (D125): a new picture next to the other made
     * files; the user's photo is only read.
     */
    suspend fun editPhoto(file: GivenFile, instruction: String, progress: (String) -> Unit): MadeFile =
        throw UnsupportedOperationException("editPhoto")

    /** A text file (an .srt) next to the other made files. */
    suspend fun saveText(name: String, text: String): MadeFile

    /** Any made file (a WAV in a learned voice) next to the other made files. */
    suspend fun saveBytes(name: String, bytes: ByteArray, mime: String): MadeFile =
        throw UnsupportedOperationException("saveBytes")

    /** Opens the folder that holds [made] (PC) or the file itself (phone); false if it cannot. */
    fun show(made: MadeFile): Boolean = false

    companion object {
        /** "tatil.mp4" + "mp3" → "tatil-ses.mp3": the made file is named after the user's file. */
        fun outName(source: String, suffix: String, ext: String): String {
            val base = source.substringBeforeLast('.').ifBlank { "rick" }
                .replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1f]"), "_").take(80)
            return if (suffix.isEmpty()) "$base.$ext" else "$base-$suffix.$ext"
        }
    }
}

/** Limits for reading a folder of notes, the same on every device. */
object NoteFolderLimits {
    const val MAX_ENTRIES = 5_000
    const val MAX_DEPTH = 8
    const val MAX_NOTE_BYTES = 1L shl 20
    const val MAX_TOTAL_CHARS = 30_000_000L
}
