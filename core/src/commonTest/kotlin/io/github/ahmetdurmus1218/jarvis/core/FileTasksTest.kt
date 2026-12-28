package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.media.FileTasks
import io.github.ahmetdurmus1218.jarvis.core.media.FileTasks.AudioFormat
import io.github.ahmetdurmus1218.jarvis.core.media.FileTasks.Job
import io.github.ahmetdurmus1218.jarvis.core.media.FileTasks.Kind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FileTasksTest {
    @Test
    fun kindsByNameAndType() {
        assertEquals(Kind.VIDEO, FileTasks.kindOf("tatil.MP4"))
        assertEquals(Kind.AUDIO, FileTasks.kindOf("kayıt.m4a"))
        assertEquals(Kind.DOCUMENT, FileTasks.kindOf("rapor.pdf"))
        assertEquals(Kind.SUBTITLE, FileTasks.kindOf("film.srt"))
        assertEquals(Kind.VIDEO, FileTasks.kindOf("content", "video/mp4"))
        assertEquals(Kind.OTHER, FileTasks.kindOf("x.bin"))
    }

    @Test
    fun theWritingInAPictureIsTranslatedAndThePictureChanged() {
        val i = Kind.IMAGE
        assertTrue(Job.Translate(true) in FileTasks.offers(i))
        for (s in listOf("çevir", "bunu Türkçeye çevir", "bu tabelayı çevir", "menünün Türkçesi ne")) assertEquals(Job.Translate(true), FileTasks.parse(s, i), s)
        assertTrue(FileTasks.parse("kış manzarasına çevir", i) !is Job.Translate)
        assertTrue(FileTasks.parse("bunu pdf'e çevir", i) !is Job.Translate)
        assertEquals(Job.ReadImageText, FileTasks.parse("yazıyı oku", i))
    }

    @Test
    fun theUsersWordsPickTheJob() {
        val v = Kind.VIDEO
        assertEquals(Job.Summarize, FileTasks.parse("bunu özetle", v))
        assertEquals(Job.ExtractAudio(AudioFormat.MP3), FileTasks.parse("sesini çıkar mp3 yap", v))
        assertEquals(Job.ExtractAudio(AudioFormat.MP3), FileTasks.parse("MP3 yap", v))
        assertEquals(Job.ExtractAudio(AudioFormat.WAV), FileTasks.parse("sesini wav olarak al", v))
        assertEquals(Job.Subtitles, FileTasks.parse("altyazı çıkar", v))
        assertEquals(Job.BurnSubtitles, FileTasks.parse("altyazıyı videoya göm", v))
        assertEquals(Job.Dub(true), FileTasks.parse("Türkçe dublaj yap", v))
        assertEquals(Job.Dub(false), FileTasks.parse("ingilizceye dublajla", v))
        assertEquals(Job.Dub(true), FileTasks.parse("ingilizceden türkçeye seslendir", v))
        assertEquals(Job.Dub(true, lips = true), FileTasks.parse("dudaklarını da uydur", v))
        assertEquals(Job.Dub(true, lips = true), FileTasks.parse("Türkçe dublaj yap, dudakları da oynasın", v))
        assertEquals(Job.Dub(false, lips = true), FileTasks.parse("ingilizce dublaj yap dudak senkronlu", v))
        assertEquals(Job.LipSync("Merhaba, ben Rick."), FileTasks.parse("Bu fotoğrafı konuştur: Merhaba, ben Rick.", Kind.IMAGE))
        assertEquals(Job.LipSync("İyi bayramlar", ownVoice = true), FileTasks.parse("benim sesimle \"İyi bayramlar\" desin", Kind.IMAGE))
        assertEquals(Job.LipSync(""), FileTasks.parse("Ahmet'in fotoğrafını konuştur", Kind.IMAGE))
        assertEquals(Job.LipSync("Hoş geldiniz"), FileTasks.parse("bu videoda şunu söylesin: Hoş geldiniz", v))
        assertEquals(Job.ToMp4, FileTasks.parse("mp4'e çevir", Kind.VIDEO))
        assertEquals(Job.ToMp4, FileTasks.parse("bunu mp4 yap", Kind.AUDIO))
        assertEquals(Job.CloneVoice, FileTasks.parse("bu sesi klonla", Kind.AUDIO))
        assertEquals(Job.Slides, FileTasks.parse("bundan slayt videosu yap", Kind.DOCUMENT))
        assertEquals(Job.Intro, FileTasks.parse("kanalım için intro hazırla", Kind.IMAGE))
        assertEquals(Job.Translate(false), FileTasks.parse("ingilizceye çevir", Kind.SUBTITLE))
        assertNull(FileTasks.parse("bu kim yazmış acaba", Kind.DOCUMENT))
    }

    @Test
    fun everyKindHasOffers() {
        Kind.entries.forEach { assertTrue(FileTasks.offers(it).isNotEmpty(), "$it") }
        assertEquals(Job.Summarize, FileTasks.offers(Kind.VIDEO).first())
    }
}
