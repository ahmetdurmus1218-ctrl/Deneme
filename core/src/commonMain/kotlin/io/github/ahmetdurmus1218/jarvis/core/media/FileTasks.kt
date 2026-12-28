package io.github.ahmetdurmus1218.jarvis.core.media

import io.github.ahmetdurmus1218.jarvis.core.text.Turkish

/**
 * What can be done with a file the user gives Rick, and what they asked for in their own words (D100).
 * One interface: the file comes into the chat, Rick offers what fits it, and a sentence like
 * "sesini çıkar mp3 yap" or "Türkçe dublaj yap" picks the job. Nothing runs until it is asked for.
 */
object FileTasks {
    enum class Kind(val label: String) { VIDEO("video"), AUDIO("ses"), IMAGE("resim"), DOCUMENT("belge"), SUBTITLE("altyazı"), OTHER("dosya") }

    enum class AudioFormat(val ext: String, val mime: String) {
        MP3("mp3", "audio/mpeg"), M4A("m4a", "audio/mp4"), WAV("wav", "audio/wav"),
    }

    sealed class Job(val title: String) {
        data object Summarize : Job("Özetle")
        data class ExtractAudio(val format: AudioFormat) : Job("Sesini çıkar (${format.ext.uppercase()})")
        data object ToMp4 : Job("MP4'e çevir")
        data object ToPdf : Job("PDF'e çevir")
        data object ReadImageText : Job("Resimdeki yazıyı oku")
        data object Subtitles : Job("Altyazı çıkar (.srt)")
        data object BurnSubtitles : Job("Altyazıyı videoya yaz")
        /** [toTurkish]: English → Turkish; false: Turkish → English. [lips]: the mouths follow the new voice (PC, D110). */
        data class Dub(val toTurkish: Boolean, val lips: Boolean = false) :
            Job((if (toTurkish) "Türkçe dublaj" else "İngilizce dublaj") + if (lips) " (dudaklarla)" else "")
        data class Translate(val toTurkish: Boolean) : Job(if (toTurkish) "Türkçeye çevir" else "İngilizceye çevir")
        data object Slides : Job("Slayt videosu yap")
        data object Intro : Job("İntro videosu yap")
        data object CloneVoice : Job("Bu sesi Rick'e öğret (klon)")
        /** A document read aloud in the voice Rick learned (D109), as a WAV file. */
        data object ReadInLearnedVoice : Job("Öğrenilen sesle oku")
        /**
         * A face (a photo, or a video's) made to say [words] (D110), in Rick's voice or, with [ownVoice], the
         * learned one. Asked only with the face owner's consent; the video is marked as made by Rick.
         */
        data class LipSync(val words: String = "", val ownVoice: Boolean = false) : Job("Bu yüzü konuştur")
        data object Describe : Job("Ne olduğunu anlat")
        /** The room noise taken out of a recording's speech (D118), as a WAV file. */
        data object CleanNoise : Job("Gürültüyü temizle")
        /** A lab report (PDF, text or a photo of it): results drawn against their ranges and explained (D101). */
        data object LabResults : Job("Tahlili açıkla")
        /** The photo changed as the user said ([instruction], their own words; D125). PC: FLUX.2 klein. */
        data class EditPhoto(val instruction: String = "") : Job("Fotoğrafı düzenle")
    }

    private val VIDEO = setOf("mp4", "m4v", "mov", "mkv", "webm", "avi", "3gp", "wmv", "flv", "mpg", "mpeg", "ts")
    private val AUDIO = setOf("mp3", "m4a", "aac", "wav", "ogg", "oga", "opus", "flac", "amr", "wma", "3ga")
    private val IMAGE = setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "bmp", "gif")
    private val DOCUMENT = setOf(
        "pdf", "txt", "md", "markdown", "csv", "json", "html", "htm", "rtf",
        "docx", "docm", "xlsx", "xlsm", "pptx", "pptm", "odt", "ods", "odp",
    )
    private val SUBTITLE = setOf("srt", "vtt")

    fun kindOf(name: String, mime: String? = null): Kind {
        val ext = name.substringAfterLast('.', "").lowercase()
        val m = mime?.lowercase().orEmpty()
        return when {
            ext in SUBTITLE -> Kind.SUBTITLE
            ext in VIDEO || m.startsWith("video/") -> Kind.VIDEO
            ext in AUDIO || m.startsWith("audio/") -> Kind.AUDIO
            ext in IMAGE || m.startsWith("image/") -> Kind.IMAGE
            ext in DOCUMENT || m.startsWith("text/") || m == "application/pdf" -> Kind.DOCUMENT
            else -> Kind.OTHER
        }
    }

    /** The jobs Rick offers for a file of this kind, most likely first. */
    fun offers(kind: Kind): List<Job> = when (kind) {
        Kind.VIDEO -> listOf(
            Job.Summarize, Job.ExtractAudio(AudioFormat.MP3), Job.Subtitles, Job.BurnSubtitles, Job.Dub(true), Job.Dub(false),
            Job.Dub(true, lips = true), Job.ToMp4, Job.LipSync(), Job.CleanNoise, Job.Describe,
        )
        Kind.AUDIO -> listOf(Job.Summarize, Job.Subtitles, Job.ExtractAudio(AudioFormat.MP3), Job.Dub(true), Job.Dub(false), Job.CloneVoice, Job.CleanNoise, Job.ToMp4)
        Kind.IMAGE -> listOf(Job.Describe, Job.ReadImageText, Job.Translate(true), Job.ToPdf, Job.LabResults, Job.EditPhoto(), Job.Intro, Job.Slides, Job.LipSync())
        Kind.DOCUMENT -> listOf(Job.Summarize, Job.LabResults, Job.Slides, Job.Intro, Job.Translate(true), Job.Translate(false), Job.ReadInLearnedVoice)
        Kind.SUBTITLE -> listOf(Job.Translate(true), Job.Translate(false), Job.Summarize, Job.ReadInLearnedVoice)
        Kind.OTHER -> listOf(Job.Describe)
    }

    /**
     * The job a sentence asks for ("bunu özetle", "sesini mp3 yap", "ingilizceye dublajla"), or null when
     * it asks for none of them (then it is an ordinary question about the file).
     */
    fun parse(text: String, kind: Kind): Job? {
        val t = " " + Turkish.normalize(text).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim() + " "
        fun has(vararg w: String) = w.any { t.contains(it) }
        val english = has(" ingilizce", " english")
        val turkish = has(" turkce", " turkceye", " turkish")
        val toTurkish = when {
            turkish && !english -> true
            english && !turkish -> false
            // "İngilizceden Türkçeye": the target is where the sentence goes, which is the last named.
            english && turkish -> t.lastIndexOf("turkce") > t.lastIndexOf("ingilizce")
            else -> true
        }
        val format = when {
            has("mp3") -> AudioFormat.MP3
            has("m4a", " aac") -> AudioFormat.M4A
            has(" wav") -> AudioFormat.WAV
            else -> null
        }
        val lips = has("dudak", "lip sync", "lipsync", "agzi", "agzini")
        val face = kind == Kind.IMAGE || kind == Kind.VIDEO
        val talk = has("konustur", "konussun", " desin ", "soylesin", "soyletsin", "soylet ")
        return when {
            // "Bu yazıyı Türkçeye çevir" is about the writing; "kış manzarasına çevir" changes the photo (D152).
            kind == Kind.IMAGE && io.github.ahmetdurmus1218.jarvis.core.vision.PhotoTranslate.wanted(text) != null -> Job.Translate(toTurkish)
            // "Bu fotoğrafı konuştur: Merhaba" / "bu videoda şunu söylesin: …": new words in a face (D110).
            face && (talk || (lips && kind == Kind.IMAGE)) ->
                Job.LipSync(spokenWords(text), ownVoice = has("sesimle", "klon ses", "ogrendigin ses"))
            has("gurultu", "parazit", "cizirti", "ugultu", "sesi temizle", "sesini temizle", "sesi netlestir", "sesini netlestir") &&
                (kind == Kind.AUDIO || kind == Kind.VIDEO) -> Job.CleanNoise
            has("dublaj", "seslendir") && kind != Kind.DOCUMENT -> Job.Dub(toTurkish, lips = lips && kind == Kind.VIDEO)
            lips && kind == Kind.VIDEO -> Job.Dub(toTurkish, lips = true)
            has(" pdf ", " pdfe ", " pdfye ") && has("cevir", "donustur", "yap", "olarak kaydet") -> Job.ToPdf
            has("tahlil", "kan sonuc", "kan degerler", "test sonuc", "laboratuvar", "degerlerim", "sonuclarimi", "sonuclari yorumla") &&
                (kind == Kind.DOCUMENT || kind == Kind.IMAGE) -> Job.LabResults
            has("sesimle", "klon sesle", "klon sesimle", "ogrendigin sesle", "ogrendigin sesimle") && (kind == Kind.DOCUMENT || kind == Kind.SUBTITLE) ->
                Job.ReadInLearnedVoice
            has("klon", "sesimi ogren", "bu sesi ogren", "sesini ogren", "bu sesle konus", "bu sesle oku") -> Job.CloneVoice
            has("altyazi", " srt", "subtitle") && has("gom", "yaz ", "videoya", "ekle", "bas ", "yak ") && kind == Kind.VIDEO -> Job.BurnSubtitles
            has("altyazi", " srt", "subtitle") && kind != Kind.SUBTITLE -> Job.Subtitles
            has("intro", "giris videosu", "acilis videosu", "jenerik") -> Job.Intro
            has("slayt", "sunum", "slide") -> Job.Slides
            has("sesini cikar", "sesi cikar", "sesini al", "sesi al", "sesini ayir", "muzigini cikar") || (format != null && kind == Kind.VIDEO) ->
                Job.ExtractAudio(format ?: AudioFormat.MP3)
            format != null -> Job.ExtractAudio(format)
            has("mp4", "videoya cevir", "video yap") && kind != Kind.IMAGE && kind != Kind.DOCUMENT -> Job.ToMp4
            has("cevir", "tercume", "translate") && (kind == Kind.DOCUMENT || kind == Kind.SUBTITLE) -> Job.Translate(toTurkish)
            kind == Kind.IMAGE && (
                io.github.ahmetdurmus1218.jarvis.core.vision.PhotoText.wantsText(text) ||
                    has("resmi oku", "fotografi oku", "gorseli oku", "bunu oku")
                ) -> Job.ReadImageText
            kind == Kind.IMAGE && editsPhoto(t) -> Job.EditPhoto(text.trim())
            has("ozet", "ozetle", "kisaca", "ne anlatiyor", "ne diyor") -> Job.Summarize
            has("anlat", "ne var", "nedir", "ne bu", "bu ne") -> Job.Describe
            else -> null
        }
    }

    /** Words that ask for a change in a picture ("arka planı deniz yap", "arabayı mavi yap", "kış manzarasına çevir"). */
    private val photoEdits = listOf(
        "duzenle", "arka plan", "arkaplan", "arka tarafi", "rengini", "renklendir", "siyah beyaz", "degistir", "donustur",
        " ekle", "kaldir", "sil ", " silin", "yok et", "stiline", "tarzinda", "tarzina", "cizgi film", "anime", "yagli boya",
        "sulu boya", "karakalem", "kis manzara", "karli yap", "gece yap", "gunduz yap", "gun batimi", "yaslandir", "genclestir",
        "gozluk", "sapka", "mavi yap", "kirmizi yap", "yesil yap", "sari yap", "beyaz yap", "siyah yap", "mor yap",
        "pembe yap", "turuncu yap", "gri yap", "kahverengi yap", "fotografi yap", "resmi yap", "haline getir", "cevir",
    )

    // A question about the picture ("ne var", "nedir") or a translation of its words is not an edit.
    private fun editsPhoto(t: String): Boolean = photoEdits.any { t.contains(it) } &&
        listOf(" ne ", "nedir", "turkce", "ingilizce", "english", "yaziyi", "yazisini").none { t.contains(it) }

    /**
     * The words a face should say, from the user's own sentence (spelling kept): what follows the first
     * colon, else what is in quotes; "" when there are none (then Rick asks).
     */
    fun spokenWords(text: String): String {
        val quoted = Regex("[\"“”«»]([^\"“”«»]{2,})[\"“”«»]").find(text)?.groupValues?.get(1)
        val afterColon = text.substringAfter(':', "").trim()
        return (afterColon.ifEmpty { quoted.orEmpty() }).trim().trim('"', '“', '”', '«', '»').trim()
    }
}
