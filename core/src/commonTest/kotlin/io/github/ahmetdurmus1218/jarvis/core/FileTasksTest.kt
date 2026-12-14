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
        assertEquals(Job.LipSync, FileTasks.parse("dudaklarını da uydur", v))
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
