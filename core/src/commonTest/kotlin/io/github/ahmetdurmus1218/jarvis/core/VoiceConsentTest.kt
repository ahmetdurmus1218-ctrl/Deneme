package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.media.FileTasks
import io.github.ahmetdurmus1218.jarvis.core.media.FileTasks.Job
import io.github.ahmetdurmus1218.jarvis.core.media.FileTasks.Kind
import io.github.ahmetdurmus1218.jarvis.core.media.VoiceConsent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VoiceConsentTest {
    @Test
    fun consentNeedsAClearYes() {
        assertEquals(true, VoiceConsent.answer("Evet, benim sesim"))
        assertEquals(true, VoiceConsent.answer("evet izni var"))
        assertEquals(true, VoiceConsent.answer("Annem izin verdi"))
        assertEquals(false, VoiceConsent.answer("Hayır"))
        assertEquals(false, VoiceConsent.answer("bu benim sesim değil"))
        assertEquals(false, VoiceConsent.answer("evet ama izni yok"))
        assertNull(VoiceConsent.answer("saat kaç"))
        assertNull(VoiceConsent.answer(""))
    }

    @Test
    fun speakAndForgetCommands() {
        assertEquals("Merhaba Ayşe, iyi ki doğdun!", VoiceConsent.speakRequest("Benim sesimle oku: Merhaba Ayşe, iyi ki doğdun!"))
        assertEquals("yarın görüşürüz", VoiceConsent.speakRequest("Öğrendiğin sesle şunu söyle yarın görüşürüz"))
        assertEquals("İstanbul'a gidiyoruz", VoiceConsent.speakRequest("klon sesle oku \"İstanbul'a gidiyoruz\""))
        assertNull(VoiceConsent.speakRequest("benim sesimle oku"))
        assertNull(VoiceConsent.speakRequest("bu kitabı oku"))
        assertTrue(VoiceConsent.isForget("Öğrendiğin sesi unut"))
        assertTrue(VoiceConsent.isForget("klon sesimi sil"))
        assertFalse(VoiceConsent.isForget("bu notu sil"))
        assertFalse(VoiceConsent.isForget("sesimi aç"))
    }

    @Test
    fun documentReadInLearnedVoice() {
        assertEquals(Job.ReadInLearnedVoice, FileTasks.parse("bunu benim sesimle oku", Kind.DOCUMENT))
        assertEquals(Job.CloneVoice, FileTasks.parse("bu sesi klonla", Kind.AUDIO))
        assertTrue(Job.ReadInLearnedVoice in FileTasks.offers(Kind.DOCUMENT))
    }
}
