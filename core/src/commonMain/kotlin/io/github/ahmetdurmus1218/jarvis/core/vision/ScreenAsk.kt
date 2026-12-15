package io.github.ahmetdurmus1218.jarvis.core.vision

import io.github.ahmetdurmus1218.jarvis.core.text.Turkish

/**
 * "Ekrana bak, buna ne yazayım?" — a question about what is on the screen right now (D115). On the PC Rick
 * takes a screenshot; on the phone Android asks the user each time ("ekranınız paylaşılsın mı?").
 */
object ScreenAsk {
    const val DEFAULT_QUESTION = "Ekranda ne var? Kısaca anlat."

    // "ekrana bak", "ekranımdakini oku", "bu ekranda ne yazıyor", "ekranda ne var", "şu ekrana bir bak".
    private val ASKS = Regex(
        "\\b(?:bu |su |simdiki )?ekran(?:a|ima|imiza|da|imda|daki|imdaki|dakini|imdakini|dakileri|i|imi)\\b" +
            "(?: (?:bir|biraz|hemen|simdi))?" +
            " (?:bak\\w*|oku\\w*|incele\\w*|anlat\\w*|acikla\\w*|ozetle\\w*|cevir\\w*|gor\\w*|ne var|ne yaziyor|ne diyor|ne goruyorsun|neler var)",
    )

    // "bu ekranda" / "ekrandaki" with a question after it: "bu ekrandaki mesaja ne cevap vereyim?"
    private val ABOUT = Regex("\\b(?:bu |su )ekran(?:da|daki|imdaki)\\b|\\bekran(?:da|imda)ki \\w+")

    /** Screens of Rick's own and phone settings are not "look at my screen". */
    private val NOT = Regex(
        "\\b(?:ana|kilit|uyku|acilis|giris|ayar|ayarlar|bekleme|baslangic) ekran|ekran (?:goruntusu|parlakli|isigi|zaman|koruyucu|kayd)" +
            "|ekrani (?:kapat|ac|karart|aydinlat|kilitle|dondur|cevir|yatay|dikey)|ekran(?:i|in) (?:parlak|isig)",
    )

    /** The question to ask about the screen, or null when [text] does not ask Rick to look at the screen. */
    fun parse(text: String): String? {
        val n = " " + Turkish.normalize(text).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim() + " "
        if (NOT.containsMatchIn(n)) return null
        if (!ASKS.containsMatchIn(n) && !ABOUT.containsMatchIn(n)) return null
        // "Ekrana bak" alone asks what is there; anything more is the user's own question.
        val rest = ASKS.replace(n, " ").replace(Regex("\\b(?:rick|lutfen|hey|bi|bir|su|bu|sunu|bunu|hadi)\\b"), " ").trim()
        return if (rest.split(' ').count { it.length > 1 } < 2) DEFAULT_QUESTION else text.trim()
    }
}
