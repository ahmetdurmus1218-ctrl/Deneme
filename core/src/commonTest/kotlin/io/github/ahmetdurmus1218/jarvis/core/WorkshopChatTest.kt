package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopChat
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopChat.Intent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WorkshopChatTest {
    @Test fun actualTurkishChatPhrases() {
        assertEquals(Intent.BUILD, WorkshopChat.parse("Merhaba, bana bir ufak yılan oyunu uygulaması yazar mısın?", false))
        assertEquals(Intent.BUILD, WorkshopChat.parse("Evet, geçmek istiyorum, fark etmezdi ben sadece yılan oyunu yapmak istiyorum, ufak bir oyun APK’lı.", false))
        assertEquals(Intent.BUILD, WorkshopChat.parse("Dokunmatik kontrollü bir yılan oyunu yap", false))
        assertEquals(Intent.OPEN, WorkshopChat.parse("Tamam, kodlama bölümü var, oraya yönlendir.", true))
        assertEquals(Intent.FOLLOW_UP, WorkshopChat.parse("Kodu sen çizemiyor musun, anlamadım ya.", true))
        assertEquals(Intent.FOLLOW_UP, WorkshopChat.parse("Hani program?", true))
        assertEquals(Intent.NATIVE_UNSUPPORTED, WorkshopChat.parse("Kodu C kodu yapsana, bana versene programı APK olarak.", true))
    }

    @Test fun doesNotStealArtOrReadOnlyQuestions() {
        assertNull(WorkshopChat.parse("Bir yılan resmi çiz", true))
        assertNull(WorkshopChat.parse("Bu oyunun resmini yap", true))
        assertNull(WorkshopChat.parse("Yılan oyunu nasıl yapılır?", false))
        assertNull(WorkshopChat.parse("C kodu yaz: ekrana merhaba bas.", false))
    }
}
