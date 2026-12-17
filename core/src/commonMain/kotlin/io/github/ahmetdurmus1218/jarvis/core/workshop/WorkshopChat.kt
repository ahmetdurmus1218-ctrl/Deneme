package io.github.ahmetdurmus1218.jarvis.core.workshop

import io.github.ahmetdurmus1218.jarvis.core.text.Turkish

/** Small, offline intent gate. A question about code or an art request is not a build. */
object WorkshopChat {
    enum class Intent { BUILD, OPEN, FOLLOW_UP, NATIVE_UNSUPPORTED }

    private val build = Regex("""\b(?:yap|yazar|yaz|uretir|uret|olustur|gelistir|kodla|hazirla)(?:\p{L}*)\b""")
    private val artifact = Regex("""\b(?:uygulama\p{L}*|program\p{L}*|oyun\p{L}*|apkl?[iy]?|web sayfa\p{L}*|hesaplayici\p{L}*)\b""")
    private val native = Regex("""(?<!\p{L})(?:c kod\p{L}*|c dili\p{L}*|c\+\+(?: kod\p{L}*)?|native apk|yerel android uygulama\p{L}*)(?!\p{L})""")
    private val art = Regex("""\b(?:resm\p{L}*|resim\p{L}*|fotograf\p{L}*|afis\p{L}*|illustrasyon\p{L}*|gorsel\p{L}*|cizim\p{L}*)\b""")
    private val how = Regex("""\b(?:nasil|nereden|nedir|ne demek|ornegi|ornek kod|ogret|ne ise yarar)\b""")
    private val open = Regex("""\b(?:atolye\p{L}*|kodlama bolum\p{L}*)\b.*\b(?:ac|yonlendir|gec)(?:\p{L}*)\b""")
    private val follow = Regex("""\b(?:hani program|program nerede|kodu[^.!?]*cize\p{L}*|kodu goster|kodu ac|oyunu ac|programi ac|apk nerede|tamam yap iste)\b""")

    fun parse(text: String, hasPreviousWorkshop: Boolean): Intent? {
        val n = Turkish.normalize(text).replace(Regex("""\s+"""), " ").trim()
        if (native.containsMatchIn(n) && artifact.containsMatchIn(n) && (build.containsMatchIn(n) || hasPreviousWorkshop)) return Intent.NATIVE_UNSUPPORTED
        if (open.containsMatchIn(n)) return Intent.OPEN
        if (hasPreviousWorkshop && follow.containsMatchIn(n)) return Intent.FOLLOW_UP
        if (how.containsMatchIn(n)) return null
        if (!artifact.containsMatchIn(n) || !build.containsMatchIn(n)) return null
        if (art.containsMatchIn(n) && !Regex("""\b(?:uygulama\p{L}*|program\p{L}*)\b""").containsMatchIn(n)) return null
        // “Bir oyunun resmini yap” is art, even when it mentions the subject of the drawing.
        if (Regex("""\b(?:resmini|fotografini|gorselini|afisini)\b""").containsMatchIn(n)) return null
        return Intent.BUILD
    }
}
