package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.router.AppAsk
import io.github.ahmetdurmus1218.jarvis.core.router.Guide
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Rick's own screens and buttons in words (D166): what opens them, and what must stay an ordinary sentence. */
class AppAskTest {
    private fun all(want: AppAsk, vararg said: String) { for (s in said) assertEquals(want, AppAsk.parse(s), s) }

    @Test
    fun screensAndButtonsAreOpenedInWords() {
        all(AppAsk.Tools, "Araçları aç", "araçlar", "Rick, araçları göster", "Araçları açar mısın?", "cam çarkı aç", "Araç çarkını aç lütfen", "çarkı çevir", "araclari ac")
        all(AppAsk.TranslatePhoto, "Kamerayla çevir", "yazı çevir", "Yazı çeviriciyi aç", "kamera çevirisini aç", "kamerayla tabelayı çevir", "yabancı menüyü çevir", "Fotoğrafla çevir")
        all(AppAsk.Flight, "Yolu üç boyutlu göster", "yolu 3 boyutlu göster", "rotayı 3D göster", "3B uçuş", "Üç boyutlu uçuşu başlat", "yolun üstünden uç", "şehirde uçalım", "yolu havadan göster", "yolu 3b göster")
        all(AppAsk.Undo, "Geri al", "bunu geri al", "sildiğimi geri al", "Son sildiğimi geri getir", "yanlışlıkla sildim", "yanlışlıkla sildim geri al", "Rick geri al lütfen")
        all(AppAsk.Copy, "Cevabı kopyala", "son cevabını kopyala", "bunu kopyala", "cevabı panoya kopyala", "Bu cevabı kopyalar mısın")
        all(AppAsk.Again, "Tekrar dene", "yeniden dene", "bir daha dene", "soruyu tekrar sor", "tekrar cevapla")
    }

    @Test
    fun everyToolOfTheSheetHasWords() {
        fun open(p: Guide.Place, vararg said: String) = all(AppAsk.Open(p), *said)
        open(Guide.Place.TODO, "yapılacakları aç", "yapılacaklar listesini aç", "Yapılacaklarımı aç")
        open(Guide.Place.BILLS, "fatura cüzdanını aç", "faturalar ekranını aç")
        open(Guide.Place.PUZZLES, "bulmacalar ekranını aç")
        open(Guide.Place.LIBRARY, "kitaplığı aç", "Kitaplığımı açar mısın")
        open(Guide.Place.HOME, "ev panelini aç")
        open(Guide.Place.LINK, "bağlantı ekranını aç")
        open(Guide.Place.STUDIO_3D, "stüdyoyu aç", "stüdyoya geç")
        open(Guide.Place.MODELS, "modelleri aç", "beyinleri göster")
        open(Guide.Place.NETLOG, "ağ kaydını aç")
        open(Guide.Place.MEMORY_FACTS, "hafızayı aç")
        open(Guide.Place.MEMORY_DOCS, "belge ekle")
        open(Guide.Place.THEME, "temaları göster")
        open(Guide.Place.SETTINGS, "Rick'in ayarlarını aç", "uygulama ayarlarını aç")
    }

    /** The words that belong to something else, or are only questions, are left alone. */
    @Test
    fun ordinarySentencesAreNotTaken() {
        for (s in listOf(
            "kamerayı aç", "haritayı aç", "ayarları aç", "Spotify'ı aç", "YouTube'u aç", "müziği tekrar çal", "sesi aç", "saat kaç",
            "araçlar arasında en hızlısı hangisi", "araç muayenesi ne zaman", "aracımı bul", "cevabı paylaş", "bunu İngilizceye çevir",
            "İngilizceye çevir: tabela", "5 doları liraya çevir", "geri", "geri dön", "siparişi nasıl geri alırım", "sözümü geri aldım",
            "kitaplık nasıl yapılır", "bir küp çiz", "üç boyutlu yazıcı nedir", "3 boyutlu bir küp yap", "uçuş ne kadar sürer", "İzmir'e uçuş var mı",
            "bana yapılacakları söyle", "yapılacakları göster", "hafızanda ne var", "hafızayı sil", "belgelerimi aç", "indirilenleri aç",
            "tekrar", "tekrar söyle", "tekrar et", "müziği yeniden başlat", "model nedir", "tarkan'ı aç", "bağlantıyı kes", "",
        )) assertNull(AppAsk.parse(s), s)
    }
}
