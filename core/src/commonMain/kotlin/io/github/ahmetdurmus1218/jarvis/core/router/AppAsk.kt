package io.github.ahmetdurmus1218.jarvis.core.router

import io.github.ahmetdurmus1218.jarvis.core.text.Turkish

/**
 * Rick's own screens and buttons in words, typed or said (D166): "araçları aç", "yolu üç boyutlu göster", "geri al",
 * "cevabı kopyala", "kitaplığı aç". Whole sentences only: anything longer or vaguer is an ordinary question.
 */
sealed interface AppAsk {
    /** The sheet with the glass wheel. */
    data object Tools : AppAsk
    /** The camera (on the PC a picture) for a foreign sign. */
    data object TranslatePhoto : AppAsk
    /** The flight over the way that is on the map. */
    data object Flight : AppAsk
    /** What was deleted or ticked off last comes back. */
    data object Undo : AppAsk
    /** The last answer to the clipboard. */
    data object Copy : AppAsk
    /** The last question once more. */
    data object Again : AppAsk
    data class Open(val place: Guide.Place) : AppAsk

    companion object {
        private const val POLITE = "(?: (?:misin|musun|lutfen|bana|hemen|simdi))*"
        /** "aç", "açar mısın", "göster", "getir": to see a screen. */
        private const val OPEN = "(?: (?:ac|acar|acsana|acabilir|aciver|goster|gosterir|gostersene|getir|getirir)$POLITE)"
        /** Only "aç": where "göster" already means reading the list out. */
        private const val JUST_OPEN = "(?: (?:ac|acar|acsana|acabilir|aciver)$POLITE)"
        private fun rx(p: String) = Regex("^(?:$p)$")

        private val TOOLS = rx("(?:rickin |butun |tum )?araclar(?:i|ini|imi|in)?$OPEN?|arac (?:menusu|listesi|ekrani|carki)(?:nu|ni)?$OPEN?|(?:cam )?carki$OPEN|(?:cam |arac )?cark(?:i|ini)? (?:cevir|dondur)$POLITE")
        private const val SIGN = "(?:tabela|levha|menu|etiket|afis|ambalaj)(?:yi|yu|i)"
        private val PHOTO = rx(
            "(?:kamerayla|kamera ile|fotografla|fotograftan) (?:(?:$SIGN|yaziyi|bunu) )?(?:cevir|tercume et)$POLITE|kamera(?:yla|li)? ceviri(?:si|sini|yi)?$OPEN?|ceviri kamerasi(?:ni)?$OPEN?|" +
                "yazi cevir(?:me|ici|meyi|iciyi)?$OPEN?|yabanci (?:yaziyi|tabelayi|menuyu|levhayi|etiketi) (?:cevir|tercume et|oku)$POLITE",
        )
        private const val WAY = "(?:yolu|rotayi|guzergahi|yolculugu|yolumu|yol tarifini)"
        private const val THREE = "(?:3 ?b|3 ?d|3 boyutlu|uc boyutlu|uc boyutta|3 boyutta)"
        private val FLIGHT = rx(
            "$WAY (?:bana )?$THREE(?: olarak)?(?: goster| gosterir| ac| uc| ucur| izlet)?$POLITE|$THREE $WAY(?: goster| ac)?$POLITE|$THREE (?:ucus|ucusu|harita ucusu|sehir|sehri|yol)(?:u|unu)?(?: ac| baslat| goster| yap)?$POLITE|" +
                "$WAY (?:havadan|yukaridan|kusbakisi) (?:goster|izlet)$POLITE|(?:yolun|rotanin|sehrin) (?:ustunden|uzerinden|icinden) uc(?:ur|alim)?$POLITE|sehirde (?:uc|ucur|ucalim)$POLITE",
        )
        private val UNDO = rx("(?:(?:son )?(?:sildigimi|silineni|sildigini|sildiklerimi|odendiyi) |bunu |onu |son islemi |son yaptigimi )?geri (?:al|alir|alsana|getir|getirir)$POLITE|(?:tamam )?(?:silmekten )?vazgectim geri al|yanlislikla sildim(?: geri (?:al|getir))?")
        private val COPY = rx("(?:(?:bu|su|son|senin|verdigin|az onceki|onceki) )*(?:cevab|yanit)(?:i|ini) (?:panoya )?kopyala(?:r|sana)?$POLITE|(?:bunu|sunu|onu) (?:panoya )?kopyala(?:r|sana)?$POLITE")
        private val AGAIN = rx("(?:(?:soruyu|bunu|ayni soruyu|son soruyu) )?(?:tekrar|yeniden|bir daha|bi daha) (?:dene|dener|denesene|sor|cevapla)$POLITE")

        private val PLACES = listOf(
            Guide.Place.TODO to rx("(?:yapilacaklar|yapilacaklarim)(?:i|imi)?(?: listesi(?:ni)?| ekrani(?:ni)?| listemi)?$JUST_OPEN"),
            Guide.Place.BILLS to rx("(?:faturalar|faturalarim|fatura)(?:in|i)?(?: ekrani(?:ni)?| cuzdani(?:ni|mi)?| listesi(?:ni)?| listemi)$OPEN"),
            Guide.Place.PUZZLES to rx("(?:bulmacalar|bulmaca)(?: ekrani(?:ni)?| listesi(?:ni)?| sayfasi(?:ni)?)$OPEN"),
            Guide.Place.LIBRARY to rx("(?:kitaplik|kitapligi|kitapligimi)(?: ekrani(?:ni)?)?$JUST_OPEN"),
            Guide.Place.HOME to rx("(?:ev paneli|ev ekrani|akilli ev)(?:ni|i|yi)?$OPEN"),
            Guide.Place.LINK to rx("baglanti ekrani(?:ni)?$OPEN"),
            Guide.Place.STUDIO_3D to rx("studyo(?:yu)?$OPEN|studyoya (?:git|gec|gir)$POLITE"),
            Guide.Place.MODELS to rx("(?:modeller|modelleri|beyinler|beyinleri)(?: ekrani(?:ni)?| sayfasi(?:ni)?)?$OPEN|modellere (?:git|gir)$POLITE"),
            Guide.Place.NETLOG to rx("(?:ag|internet) kay(?:di|dini|itlari|itlarini)(?: ekrani(?:ni)?)?$OPEN"),
            Guide.Place.MEMORY_FACTS to rx("(?:hafiza|hafizayi|hafizani|hakkimda)(?: ekrani(?:ni)?| sayfasi(?:ni)?)?$JUST_OPEN"),
            Guide.Place.MEMORY_LEARNED to rx("ogrendikler(?:i|ini|in)(?: ekrani(?:ni)?)?$JUST_OPEN"),
            Guide.Place.MEMORY_DOCS to rx("(?:belgeler|belgelerim) ekrani(?:ni)?$OPEN|belge ekle(?:me)?(?: ekrani(?:ni)?)?$JUST_OPEN?"),
            Guide.Place.THEME to rx("(?:tema|gorunum) ayar(?:i|ini|lari|larini)$OPEN|temalari$OPEN"),
            Guide.Place.VOICE to rx("(?:rickin|senin|rick) ses(?:i|inin)? ayar(?:i|ini|lari|larini)$OPEN"),
            Guide.Place.WAKE to rx("uyanis ayar(?:i|ini|lari|larini)$OPEN"),
            Guide.Place.SETTINGS to rx("(?:rickin|rick|senin|uygulamanin|uygulama) ayarlar(?:i|ini)$OPEN"),
        )

        fun parse(text: String): AppAsk? {
            // "Rick'in ayarlarını aç": the name belongs to it here; elsewhere it is only the call.
            val whole = words(text)
            if (whole.isEmpty() || whole.count { it == ' ' } > 8) return null
            for (n in listOf(words(Addressed.command(text)), whole).distinct()) {
                when {
                    TOOLS.matches(n) -> return Tools
                    PHOTO.matches(n) -> return TranslatePhoto
                    FLIGHT.matches(n) -> return Flight
                    UNDO.matches(n) -> return Undo
                    COPY.matches(n) -> return Copy
                    AGAIN.matches(n) -> return Again
                }
                PLACES.firstOrNull { it.second.matches(n) }?.let { return Open(it.first) }
            }
            return null
        }

        private fun words(s: String) = Turkish.normalize(s).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex(" +"), " ").trim()
    }
}
