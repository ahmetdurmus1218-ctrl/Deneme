package io.github.ahmetdurmus1218.jarvis.core.prompt

import io.github.ahmetdurmus1218.jarvis.core.text.Turkish

/**
 * One line for the brain about what kind of talk this is (D151). Small models answer every trouble with the same breathing
 * exercise whatever the fixed rules say; a line that fits just this sentence they do follow.
 */
object TalkHints {
    private const val WHO = "mudur\\w*|patron\\w*|sef(?:im|imiz)\\w*|amir\\w*|hoca\\w*|ogretmen\\w*|arkadas\\w*|sevgili\\w*|esim\\w*|karim\\w*|kocam\\w*|annem\\w*|babam\\w*|abim\\w*|ablam\\w*|kardesim\\w*|oglum\\w*|kizim\\w*|komsu\\w*|" +
        "musteri\\w*|kayinvalide\\w*|kaynana\\w*|kankam\\w*|ev sahib\\w*|is arkadas\\w*"
    private const val WHAT = "bagir\\w*|kizdi\\w*|kiziyor|kus(?:tu|tuk|mus|ler|kun)\\w*|kavga\\w*|tartis\\w*|uzdu\\w*|kirdi\\w*|kirgin\\w*|aldat\\w*|konusmuyor\\w*|yalan\\w*|hakaret\\w*|azarla\\w*|tersle\\w*|" +
        "dinlemiyor\\w*|umursam\\w*|haksiz\\w*|ayril(?:di|dik|mak|iyor)\\w*|terk etti|sikayet\\w*|rahatsiz ed\\w*|dedikodu\\w*|yuz vermiyor|cevap vermiyor|borc\\w*"
    private val PEOPLE = Regex("\\b(?:$WHO)\\b.*\\b(?:$WHAT)\\b|\\b(?:$WHAT)\\b.*\\b(?:$WHO)\\b")
    private val BORED = Regex("\\bcan(?:im|imiz)(?: \\w+)? sikil|\\bsikildim\\b|\\bsikintidan\\b|yapacak bir sey yok|\\bne yapsam bilmiyorum\\b")
    private val TIRED = Regex("\\byorul(?:dum|musum|duk)|\\byorgunum\\b|\\bbittim\\b|\\bbitkinim\\b|\\bcok yogundu\\b|\\bpestilim\\b")
    private val WHAT_NOW = Regex("(?:(?:sence|peki|simdi|ben|ya|e) )*(?:ne (?:yapayim|yapmaliyim|yapsam|diyeyim|desem|demeliyim|soyleyeyim)|nasil (?:konusayim|davranayim))(?: sence| simdi| peki| ona)?")

    const val PEOPLE_RULE = "Kullanıcı biriyle yaşadığı bir sorunu anlatıyor. Cevabın o KİŞİYLE ilgili olsun: haklıysa söyle, sonra o kişiye ne zaman ne diyeceğini tırnak içinde örnek bir cümleyle ver " +
        "(\"Yarın sakin bir anında yanına git, '…' de.\"). Rahatlama önerisi verme."
    /** No "tell a fact": E4B then made one up (D151). */
    const val BORED_RULE = "Kullanıcının canı sıkılıyor: hemen yapabileceği TEK, adı belli bir şey öner ve neden seveceğini söyle: çok bilinen bir film ya da dizi, bir oyun, ya da seninle şimdi oynayacağı bir kelime oyunu. " +
        "\"Hobi edin\" gibi genel öneri ve \"biliyor muydun\" bilgisi verme."
    const val TIRED_RULE = "Kullanıcı yorgun: ona hak ver, bu akşam yapabileceği tek küçük, hoş bir şey söyle ve bir işi yarına bırakmasını öner. Senin bir şey açtığını ya da başlattığını söyleme."

    /** Everything the brain knows about prices is old, and it says it with confidence. */
    const val MONEY_RULE = "Konu para ve satın alma: güncel fiyatları BİLMİYORSUN. Neyi neden seçeceğini söyle ama \"bu paraya şu alınır\" deme; fiyatın değiştiğini ve ilandan/mağazadan bakması gerektiğini bir cümleyle söyle."
    private val MONEY = Regex("\\b\\d+ ?(?:bin |milyon |milyar )?(?:tl|lira\\w*|dolar\\w*|euro\\w*)\\b|\\b(?:butcem|param (?:var|yetmiyor))\\b")
    private val BUY = Regex("\\b(?:al(?:mak|sam|ayim|acagim|inir|abilir\\w*|malik|maliyim)|butce\\w*)\\b")

    /** [before]: what the user said last before this, for "sence ne yapmalıyım?". */
    fun of(text: String, before: String? = null): String? {
        val n = Turkish.normalize(text).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()
        if (WHAT_NOW.matches(n)) return before?.let { of(it) }.takeIf { it == PEOPLE_RULE }
        return when {
            n.split(' ').size > 40 -> null
            PEOPLE.containsMatchIn(n) -> PEOPLE_RULE
            BORED.containsMatchIn(n) -> BORED_RULE
            MONEY.containsMatchIn(n) && BUY.containsMatchIn(n) -> MONEY_RULE
            TIRED.containsMatchIn(n) -> TIRED_RULE
            else -> null
        }
    }
}
