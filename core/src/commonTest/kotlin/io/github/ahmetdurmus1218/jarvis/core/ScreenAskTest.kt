package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.vision.ScreenAsk
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ScreenAskTest {
    @Test
    fun plainLooksAskWhatIsThere() {
        for (s in listOf("Ekrana bak", "Rick ekrana bir bak", "ekranımda ne var?", "Ekrandakini oku", "şu ekrana bak lütfen", "Ekranı oku")) {
            assertEquals(ScreenAsk.DEFAULT_QUESTION, ScreenAsk.parse(s), s)
        }
    }

    @Test
    fun questionsAboutTheScreenAreKept() {
        for (s in listOf(
            "Ekrana bak, bu mesaja ne cevap yazayım?",
            "Bu ekrandaki yazıyı İngilizceye çevir",
            "ekranımdaki tabloyu özetle ve en yüksek değeri söyle",
            "Ekranda ne yazıyor, kısaca anlat bana",
        )) assertEquals(s, ScreenAsk.parse(s), s)
    }

    @Test
    fun otherScreenTalkIsNotALook() {
        for (s in listOf(
            "Ana ekrana dön", "ekran parlaklığını artır", "Ekranı kapat", "ekran görüntüsü al", "kilit ekranı nasıl değişir",
            "Ekranı yatay çevir", "Bilgisayar ekranı kaç inç olmalı?", "uyku ekranını aç", "Ekran koruyucu öner",
        )) assertNull(ScreenAsk.parse(s), s)
    }
}
