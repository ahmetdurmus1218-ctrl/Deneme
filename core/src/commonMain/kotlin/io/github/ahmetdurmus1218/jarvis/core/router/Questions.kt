package io.github.ahmetdurmus1218.jarvis.core.router

import io.github.ahmetdurmus1218.jarvis.core.text.Turkish

/**
 * Is a sentence a question to Rick rather than the name of something ("Ankara nedir" / "eski bir kale")? Used where
 * both are typed into one box: the Studio's, which draws what is named and answers what is asked.
 */
object Questions {
    private val WORD = Regex(
        "\\b(?:kim|kimdir|kimin|kime|nedir|nedirler|neden|niye|nicin|ne zaman|ne kadar|ne demek|ne ise yarar|ne oldu|nerede|nerededir|" +
            "nereye|nereden|nasil|nasildir|nasilsin|kac|kaci|kacinci|hangi|hangisi)\\b",
    )
    private val PARTICLE = Regex("\\b(?:mi|mu)(?:yim|sin|siniz|yiz|dir|dur|ydi|ydu)?$|\\b(?:misin|musun|misiniz|musunuz)\\b")
    private val ORDER = Regex("\\b(?:acikla|aciklar|anlat|anlatir|karsilastir|ozetle|bilgi ver|cevapla|hesapla)\\b")
    /** A question that asks to be drawn stays a drawing: "fotosentez nasıl olur, şemasını göster". */
    private val DRAWN = Regex("\\b(?:ciz\\w*|sema\\w*|grafi\\w*|diyagram\\w*|resm\\w*|resim\\w*|goster\\w*|model\\w*|canlandir\\w*|3d|yap|yapar|boya\\w*|ekle\\w*)\\b")

    fun asks(text: String): Boolean {
        val n = Turkish.normalize(text).trimEnd('?', '!', '.', ' ')
        if (n.isEmpty() || DRAWN.containsMatchIn(n)) return false
        return text.trim().endsWith("?") || WORD.containsMatchIn(n) || PARTICLE.containsMatchIn(n) || ORDER.containsMatchIn(n)
    }
}
