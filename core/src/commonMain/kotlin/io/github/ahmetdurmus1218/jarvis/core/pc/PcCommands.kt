package io.github.ahmetdurmus1218.jarvis.core.pc

import io.github.ahmetdurmus1218.jarvis.core.router.Addressed
import io.github.ahmetdurmus1218.jarvis.core.router.QuickCommand
import io.github.ahmetdurmus1218.jarvis.core.router.QuickCommandRouter
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import io.github.ahmetdurmus1218.jarvis.core.text.TurkishNumbers

/** Something to do on this PC, outside Rick's own window. */
sealed interface PcCommand {
    data class Scroll(val how: PcScroll) : PcCommand
    /** "Yorumlara in": down the page until one of [names] shows. */
    data class ScrollTo(val names: List<String>, val said: String) : PcCommand
    data class Key(val key: PcKey) : PcCommand
    /** [exact]: said in quotes, or learned by watching. */
    data class Press(val name: String, val kind: PcRole? = null, val exact: Boolean = false) : PcCommand
    data class PressNth(val kind: PcNth, val n: Int) : PcCommand
    /** YouTube's "Atla". */
    data object SkipAd : PcCommand
    /** [text] null: Rick asks what to write (a learned step). [field] null: where the cursor is. */
    data class Type(val text: String?, val field: String?, val enter: Boolean = false) : PcCommand
    data class Show(val name: String, val kind: PcRole? = null) : PcCommand
    /** [app] null: the window in front. */
    data class Move(val how: PcMove, val app: String? = null, val sure: Boolean = true) : PcCommand
    data class SideBySide(val left: String? = null, val right: String? = null) : PcCommand
    data object Desktop : PcCommand
    /** [open]: when the program is not running, start it. */
    data class Front(val app: String, val open: Boolean = false) : PcCommand
    /** [sure]: a file was named as such; otherwise, when none is found, the sentence was about something else. */
    data class OpenFile(val words: String, val kind: PcFileKind?, val newest: Boolean, val folder: String?, val sure: Boolean = true) : PcCommand
    data class State(val what: Set<PcStateKind>) : PcCommand
    /** A question about the page in front ("bu sayfayı özetle"). */
    data class ReadPage(val question: String) : PcCommand

    data class SaveOwn(val name: String, val steps: List<String>) : PcCommand
    data object ListOwn : PcCommand
    data class DeleteOwn(val name: String) : PcCommand
    data class Watch(val name: String?) : PcCommand
    data object WatchEnd : PcCommand

    data object Undo : PcCommand
    data object Log : PcCommand
    /** "Devam": the steps left after a stop. */
    data object Continue : PcCommand
    /** Rick's use of the screen on or off. */
    data class Switch(val on: Boolean) : PcCommand

    /** Several commands in one sentence. */
    data class Steps(val steps: List<PcStep>) : PcCommand
    /** Something with no fixed recipe: the brain picks each step, within limits. */
    data class Goal(val goal: String) : PcCommand
}

/** One step: a screen command, or one of Rick's ordinary quick commands (open a program, search on YouTube, volume). */
data class PcStep(val said: String, val pc: PcCommand? = null, val quick: QuickCommand? = null)

enum class PcStateKind { DISK, MEMORY, GPU, BATTERY }

enum class PcFileKind(val label: String, val extensions: Set<String>) {
    PDF("PDF", setOf("pdf")),
    WORD("Word belgesi", setOf("doc", "docx", "odt", "rtf")),
    EXCEL("Excel tablosu", setOf("xls", "xlsx", "ods", "csv")),
    SLIDES("sunum", setOf("ppt", "pptx", "pps", "ppsx", "odp")),
    PICTURE("resim", setOf("jpg", "jpeg", "png", "webp", "bmp", "gif", "heic", "tif", "tiff")),
    VIDEO("video", setOf("mp4", "mkv", "mov", "avi", "webm", "wmv", "m4v")),
    SOUND("ses dosyası", setOf("mp3", "wav", "m4a", "flac", "ogg", "opus", "aac", "wma")),
    TEXT("metin dosyası", setOf("txt", "md")),
    FOLDER("klasör", emptySet()),
}

/** Turkish sentences → [PcCommand]. Pure text work: nothing is looked up on the screen here. */
object PcCommands {
    private fun rx(p: String) = Regex("^(?:$p)$")
    private const val DO = "(?: misin| musun| misiniz| hemen| simdi| bakalim)?"

    /** What means Rick's own page while Rick is in front, and the other program's page otherwise. */
    private val DOWN = rx("(?:biraz |daha |biraz daha )?(?:asagi|asagiya)(?: dogru)?(?: in| kaydir| indir| git| kay)?|kaydir|sayfayi (?:biraz )?(?:asagi|asagiya) (?:kaydir|indir)|devamini goster|biraz (?:daha )?(?:in|kaydir)")
    private val UP = rx("(?:biraz |daha |biraz daha )?(?:yukari|yukariya)(?: dogru)?(?: cik| kaydir| git| kay)?|sayfayi (?:biraz )?(?:yukari|yukariya) kaydir|biraz (?:daha )?cik")
    private val BOTTOM = rx("(?:sayfanin |sayfada )?(?:en )?(?:alta|altina|sonuna|asagiya|asagi)(?: kadar)? (?:in|git|kaydir)|(?:sayfanin )?(?:sonuna|altina|en altina|en alta|en asagi|en asagiya)(?: (?:in|git|kaydir))?")
    private val TOP = rx("(?:sayfanin |sayfada )?(?:en )?(?:uste|ustune|basina|yukariya|yukari)(?: kadar)? (?:cik|git|kaydir)|(?:sayfanin )?(?:basina|ustune|en ustune|en uste|en yukari|en yukariya)(?: (?:cik|git|kaydir))?")
    private val BACK = rx("geri|geri (?:git|don|gel)|(?:bir )?onceki sayfaya? ?(?:don|git|gec)?|sayfada geri (?:git|don)|tarayicida geri (?:git|don)")
    private val FORWARD = rx("ileri|ileri (?:git|al)|(?:bir )?sonraki sayfaya (?:git|gec)|sayfada ileri git|tarayicida ileri git")
    private val LOOSE_BOTTOM = setOf("en asagi", "en asagiya")

    private val WHERE = Regex("^(?:tarayicida|tarayicidaki|internette acik olan|onumdeki|ondeki|acik olan|youtubeda|youtube da|siteda|sitede|sayfada|chromeda|edgede|firefoxta|ekranda|ekrandaki|bilgisayarda|telefonda|uygulamada)\\s+(?:sayfayi |sayfada )?")

    private val COMMENTS = rx("(?:videonun |sayfanin )?(?:yorumlara|yorumlar(?: kismina| bolumune)?|yorum(?:lar)? (?:kismina|bolumune)) (?:in|git|gec|kaydir|bak)$DO|yorumlari (?:goster|ac)$DO")
    private val SCROLL_TO = Regex("^(.{3,50}?) (?:yazan yere|kismina|bolumune|basligina) (?:in|git|kaydir|kadar in)$DO$")
    private val SKIP_AD = rx("reklami? (?:gec|atla|kapat)$DO|reklamlari (?:gec|atla)$DO|(?:reklam )?atlaya bas|girisi (?:gec|atla)$DO|introyu (?:gec|atla)$DO")

    private val KEYS = listOf(
        rx("yeni (?:bir )?sekme(?: ac)?$DO|sekme ac$DO") to PcKey.NEW_TAB,
        rx("(?:bu |acik |acik olan )?sekmeyi kapat$DO|sekme kapat$DO") to PcKey.CLOSE_TAB,
        rx("(?:son )?kapat(?:ilan|tigim|tigimiz|tigin) (?:son )?sekmeyi (?:geri |yeniden |tekrar )?(?:ac|getir)$DO|sekmeyi geri (?:ac|getir)$DO") to PcKey.REOPEN_TAB,
        rx("(?:sonraki|diger|obur|bir sonraki|yandaki) sekme(?:ye|yi)?(?: gec| git| ac)?$DO|sekme(?:yi)? degistir$DO") to PcKey.NEXT_TAB,
        rx("(?:onceki|bir onceki) sekme(?:ye|yi)?(?: gec| git| don| ac)?$DO") to PcKey.PREVIOUS_TAB,
        rx("(?:sayfayi|siteyi|bu sayfayi) (?:yenile|tazele|yeniden yukle)$DO|sayfa yenile") to PcKey.REFRESH,
        rx("(?:videoyu |sayfayi )?tam ekran(?: yap| ac| olsun)?$DO|(?:videoyu |sayfayi )?tam ekrana (?:gec|al|getir)$DO|tam ekrandan cik$DO") to PcKey.FULL_SCREEN,
        rx("enter(?:a|e)? ?(?:tusuna )?bas$DO|enterla$DO") to PcKey.ENTER,
        rx("(?:esc|escape|eskeyp)(?:a|e)? ?(?:tusuna )?bas$DO") to PcKey.ESCAPE,
        rx("tab(?:a|e)? ?(?:tusuna )?bas$DO") to PcKey.TAB,
        rx("(?:bosluga|bosluk tusuna|space tusuna) bas$DO") to PcKey.SPACE,
    )

    private const val PRESS_VERB = "(?:bas|basar|basabilir|bassana|basiver|tikla|tiklar|tiklayabilir|tiklasana|tiklayiver|dokun|sec|isaretle)$DO"
    private const val KIND = "(dugmesi|dugmesine|dugmeye|butonu|butonuna|butona|tusu|tusuna|tusa|linki|linkine|linke|baglantisi|baglantisina|baglantiya|sekmesi|sekmesine|menusu|menusune|menuye|secenegi|secenegine|secenegini|kutucugu|kutucuguna|kutucugunu|videosu|videosuna|yazisi|yazisina|yazan yere|simgesine|ikonuna)"
    private val PRESS_KIND = Regex("^(.{1,80}?) $KIND $PRESS_VERB$")
    private val PRESS = Regex("^(.{1,80}?) $PRESS_VERB$")
    private const val ORD = "(ilk|birinci|ikinci|ucuncu|dorduncu|besinci|altinci|yedinci|sekizinci|dokuzuncu|onuncu|son|sonuncu|\\d{1,2}|\\d{1,2} inci|\\d{1,2} nci)"
    private val NTH = Regex("^(?:listedeki |sayfadaki |cikan |ekrandaki )?$ORD\\.? (video|sonuc|sonuca|baglanti|link|dugme|buton|sekme)(?:yu|yi|u|i|ya|ye|a|e|su|suna|sunu|ya)? (?:ac|oynat|tikla|bas|izle|sec|gec|git|dokun|baslat)$DO$")

    private const val FIELD = "(?:kutusuna|alanina|kismina|bolumune|yerine|satirina|cubuguna|hanesine)"
    private val TYPE_FIELD = Regex("^(.{2,40}?) $FIELD[ ,]+(.+?) (?:yaz|yazar misin|yazsana|yaziver)$DO$")
    private val TYPE_FIELD_LATER = Regex("^(.{2,40}?) $FIELD (?:sorup |bana sorup )?(?:yaz|yazi yaz)$DO$")
    private val TYPE_HERE = Regex("^(?:ekrana|oraya|buraya|imlecin oldugu yere|ondeki pencereye|sayfaya|acik belgeye|belgeye|ekrandaki yere)[ ,:]+(.+?) (?:yaz|yazar misin|yazsana)$DO$")
    private val TYPE_COLON = Regex("^(?:ekrana|oraya|buraya|imlecin olduğu yere|imlecin oldugu yere|öndeki pencereye|ondeki pencereye|açık belgeye|acik belgeye)?\\s*(?:şunu|sunu|bunu)?\\s*yaz(?:ar mısın)?\\s*:\\s*(.+)$", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val HERE = Regex("^(?:ekrana|oraya|buraya|imlecin oldugu yere|ondeki pencereye|acik belgeye)\\b")
    private val AND_ENTER = Regex("(?:,)?\\s+(?:ve |sonra |ve sonra )?(?:enter'?\\s?[ae]?\\s?bas|enterla|ara|arat)$", RegexOption.IGNORE_CASE)

    private val SHOW = listOf(
        Regex("^(.{2,60}?) $KIND (?:nerede|nerde|hangisi)(?: goster| gosterir misin)?$"),
        Regex("^(.{2,60}?) (?:dugmesini|butonunu|tusunu|linkini|baglantisini|sekmesini|menusunu|secenegini|kutusunu|alanini) (?:bana )?(?:ekranda )?(?:goster|isaret et|bul)$DO$"),
        Regex("^(?:bana )?ekranda (.{2,60}?) (?:nerede|nerde|yerini goster|goster)$DO$"),
        Regex("^(.{2,60}?) (?:ekranda nerede|ekranda nerde|ekranda goster|yerini ekranda goster)$DO$"),
        Regex("^(.{2,60}?) icin nereye (?:basayim|basmaliyim|basacagim|tiklayayim|basilir)$"),
    )

    private const val WIN = "(?:pencere(?:yi|sini)?|bu pencereyi|ondeki pencereyi|acik pencereyi|programi|uygulamayi)"
    private val MOVES = listOf(
        "(?:simge durumuna )?kucult|asagi al|gizle" to PcMove.MINIMIZE,
        "buyut|tam boy yap|ekrani kaplasin|ekrani kaplat" to PcMove.MAXIMIZE,
        "eski haline getir|eski boyutuna getir|normal boyuta getir" to PcMove.RESTORE,
        "kapat" to PcMove.CLOSE,
        "sola (?:al|yasla|koy|daya|cek)|ekranin soluna (?:al|yasla|koy)" to PcMove.LEFT,
        "saga (?:al|yasla|koy|daya|cek)|ekranin sagina (?:al|yasla|koy)" to PcMove.RIGHT,
        "one (?:getir|al|cikar)" to PcMove.FRONT,
    ).map { (p, m) -> Regex("^(.{1,40}?) (?:$p)$DO$") to m }
    private val SIDE = rx("(?:iki |bu iki |acik |son iki )?(?:pencereyi|pencereleri|programi|programlari|ekrani)?(?: )?yan yana (?:koy|getir|diz|ac|al|yerlestir)$DO|ekrani ikiye bol$DO")
    private val SIDE_TWO = Regex("^(.{2,30}?) (?:ile|ve) (.{2,30}?) (?:penceresini |pencerelerini |programini |programlarini )?yan yana (?:koy|getir|diz|ac|al|yerlestir)$DO$")
    private val DESKTOP = rx("(?:tum |butun |her )?(?:pencereleri|seyi|her seyi|hepsini) (?:kucult|asagi al|gizle)$DO|masaustunu (?:goster|ac|getir)$DO|masaustune (?:don|git|gec)$DO|ana ekran(?:a|i)? ?(?:don|git|gec|ac|goster)?$DO")
    private val FRONT = Regex("^(.{2,40}?) (?:penceresine|programina|uygulamasina) (?:gec|don|git)$DO$")
    private val FRONT_APP = Regex("^(.{2,30}?) (?:gec|don)$DO$")

    private val FILE = Regex("^(?:bana )?(?:(.{1,60}?) (?:adli |isimli |adindaki |isimdeki )?)?(dosya|belge|pdf|word|excel|sunum|tablo|klasor|resim|resm|fotograf|foto|ses dosyasi|ses dosyasin|video dosyasi|video dosyasin|metin dosyasi|metin dosyasin)(\\w{0,8}) (?:bul ac|bulup ac|bul ve ac|ac|bul|goster|getir)$DO$")
    private val NEWEST = Regex("\\b(?:en son|son|en yeni|az once|demin|yeni)\\b(?: (?:indirdigim|indirilen|kaydettigim|calistigim|actigim|cektigim|aldigim|gelen|yaptigim))?|\\b(?:indirdigim|cektigim)\\b")
    private val FOLDERS = listOf(
        Regex("\\bindir(?:ilenler\\w*|dig\\w*|ilen\\w*)") to "Downloads", Regex("\\bmasaustu\\w*") to "Desktop", Regex("\\bbelgeler(?:im)?(?:de|deki|in)\\w*") to "Documents",
        Regex("\\bresimler(?:im)?(?:de|deki|in)\\w*") to "Pictures", Regex("\\bvideolar(?:im)?(?:da|daki|in)\\w*") to "Videos", Regex("\\bmuzikler(?:im)?(?:de|deki|in)\\w*") to "Music",
    )
    private val OWN_FOLDER = rx("(indirilenler|indirilen dosyalar|belgeler|belgelerim|resimler|resimlerim|videolar|videolarim|muzikler|masaustu)(?: klasorunu| klasoru)? ?(?:ac|goster)$DO")
    private val FILE_FILLER = setOf("bir", "bu", "su", "o", "olan", "benim", "bilgisayardaki", "bilgisayarimdaki", "adli", "isimli", "icindeki", "ile", "ilgili", "hakkindaki", "indirdigim", "kaydettigim", "calistigim", "cektigim", "actigim", "gelen", "en", "son", "yeni", "lutfen")

    private val PC_WORD = "(?:bilgisayar(?:in|im|imin)?|pc(?:nin|min)?|telefon(?:un|um|umun)?)"
    private val STATE_ALL = rx("$PC_WORD (?:durumu(?:nu)?(?: ne| nasil| nedir| soyle| goster)?|ne durumda|nasil|kasiyor mu|neden (?:yavas|kasiyor)|yavas mi)|sistem durumu(?:nu)?(?: ne| nasil| goster| soyle)?")
    private const val STATE_ASK = "(?: durumu| durumunu| kullanimi| kullanimini)?(?: ne kadar| yuzde kac| kac gb| ne durumda| nasil| ne| kac)?(?: dolu| bos| yer var| yer kaldi| bos yer var| kullaniliyor| kullaniyor| kaldi| var| goster| soyle| dolu mu| bos mu)*"
    private val DISK = rx("(?:$PC_WORD )?(?:c |d )?(?:disk|diskte|diskim|diskimde|diskler|disklerde|diskin|hard disk|harddisk|harddiskte|depolama|depolamada|ssd|ssdde)$STATE_ASK|$PC_WORD(?:da|de)? (?:ne kadar|kac gb) (?:bos )?yer (?:var|kaldi)|(?:ne kadar|kac gb) (?:bos )?(?:disk )?yerim (?:var|kaldi)")
    private const val DEVICE = "(?:telefon|bilgisayar|cihaz|pc|tablet)[a-z]{0,6}"
    private const val HOW_MUCH = "(?:ne kadar|kac gb|kac giga|kac gigabayt)"
    private const val LEFT = "(?:var mi|var|kaldi mi|kaldi|kalmis|kalmadi mi|yok mu)"

    /** The room left on the device, however it is asked; read before "telefonda" is taken off the front. */
    private val ROOM = rx(
        "$DEVICE (?:$HOW_MUCH )?(?:bos )?(?:yer|alan)(?:im|imiz)? (?:$LEFT|$HOW_MUCH(?: $LEFT)?)|$HOW_MUCH (?:bos )?(?:yer|alan)(?:im|imiz)? $LEFT $DEVICE|" +
            "$HOW_MUCH bos (?:yer|alan)(?:im|imiz)? $LEFT|$HOW_MUCH (?:yer|alan)im $LEFT|bos (?:yer|alan)(?:im)? $HOW_MUCH(?: $LEFT)?|" +
            "(?:$DEVICE )?(?:hafiza|depolama|depolama alani)(?:si|sinda|nda|da)? (?:$HOW_MUCH (?:dolu|bos|(?:bos )?(?:yer|alan) $LEFT)|doldu mu|dolu mu|dolmus mu|yuzde kac(?: dolu)?)|(?:$DEVICE )?depolama alani(?:m)? $HOW_MUCH",
    )
    private val MEMORY = rx("(?:$PC_WORD )?(?:ram|ramim|ramin|rami|bellek|bellegim|bellegin|bellegi|ramde|bellekte)$STATE_ASK")
    private val GPU = rx("(?:$PC_WORD )?(?:ekran karti|ekran kartim|ekran kartinin|ekran kartimin|ekran kartinda|gpu|vram)(?: bellegi)?$STATE_ASK")

    private val READ_PAGE = Regex("^(?:bana )?(?:bu|su|acik|acik olan|onumdeki|ondeki) (?:sayfa|site|makale|haber|yazi|belge|dokuman)(?:yi|i|da|de|daki|deki|nin|in)?\\b.*(?:ozet|anlat|acikla|oku|ne yaz|ne diyor|ne var|nedir|kac|hangi|kim|nerede|ne zaman|bul|soyle|listele|cikar|cevir).*$")
    private val READ_REST = rx("(?:sayfayi |onu |bunu |sonucu |yaziyi |haberi |makaleyi )?(?:bana )?(?:kisaca )?(?:ozetle|anlat|acikla)$DO|ozetini (?:cikar|soyle|ver)$DO|ne yazdigini (?:soyle|anlat)$DO")

    private val SAVE_OWN = listOf(
        Regex("^(?:yeni komut|komut ekle|komut olustur|yeni kisayol)\\s*[:,-]?\\s*[\"“«']?(.{2,40}?)[\"”»']?\\s*(?:=|:|->|→)\\s*(.{3,400})$", RegexOption.IGNORE_CASE),
        Regex("^(?:ben )?(?:sana )?[\"“«']?(.{2,40}?)[\"”»']?\\s+(?:deyince|dediğimde|dedigimde|dersem|yazınca|yazdığımda|yazinca|yazdigimda)[,:]?\\s+(.{3,400})$", RegexOption.IGNORE_CASE),
    )
    private val LIST_OWN = rx("(?:benim |kendi )?komutlarim(?:i)?(?: goster| neler| listele| ne)?|(?:ogrettigim|kayitli|kendi) komutlar(?:im|i)?(?: goster| neler| listele)?|kendi komutlarimi goster")
    private val DELETE_OWN = Regex("^(.{2,40}?) (?:komutunu|kisayolunu) (?:sil|kaldir|unut)$DO$")
    private val WATCH = Regex("^(?:beni izle|yaptiklarimi izle|yaptigimi izle|izle ve ogren|beni izle ve ogren|ne yaptigimi izle|yaptiklarimi ogren)(?: ve ogren)?(?:\\s*[:,]\\s*(.{2,40})| (?:adi|ismi) (.{2,40}?)(?: olsun)?)?$")
    private val WATCH_END = rx("(?:izlemeyi (?:bitir|birak|durdur|kes)|izleme bitti|bitti izleme|tamam bitti|bitti|bitirdim|kaydi (?:bitir|durdur))")

    private val UNDO = rx("(?:son (?:yaptigini|islemi|adimi) |bunu |yaptigini |onu )?geri al$DO|(?:son )?yaptigini iptal et")
    private val LOG = rx("(?:bilgisayarda |telefonda |ekranda )?(?:ne|neler) yaptin|(?:ekranda |bilgisayarda )?yaptiklarini (?:goster|listele|soyle)|(?:ekran|islem) gunlugu(?:nu)?(?: goster| ac)?")
    private val CONTINUE = rx("devam(?: et| ettir)?|kaldigin yerden devam(?: et)?|(?:tamam )?devam edebilirsin")
    private val SWITCH = rx("(?:ekran|bilgisayar|telefon) (?:kontrolunu|kullanmayi|kullanimini) (ac|kapat|birak|baslat)$DO")

    private val GOAL = Regex("^(?:benim yerime|adim adim|kendi basina|kendin)[ ,:]+(?:ekranda |bilgisayarda |telefonda |sunu yap[: ]+)?(.{6,300})$")

    /** "C kodu yaz: ekrana merhaba bas" is for the brain. */
    private val CODE = Regex("\\bkod(?:u|lar\\w*)? yaz|\\p{L}{3,}:\\s+\\p{L}", RegexOption.IGNORE_CASE)
    /** Words a sentence about pressing something physical, or about how to do it, carries. */
    private val NOT_PRESS = Regex("^(?:nasil|neden|nicin|ne zaman|fren\\w*|gaz\\w*|debriyaj\\w*|pedal\\w*|yer(?:e|i)|topraga|ayag\\w*|bagrina|uzerine|ustune|buna|suna|ona|sonuna|damar\\w*)(?: |$)|\\b(?:nasil|neden)\\b")

    /**
     * The command in [text], or null when it is not about this PC's screen or files. [loose] is told when the same words
     * also mean Rick's own page ("aşağı kaydır", "geri").
     */
    fun parse(text: String): Parsed? {
        val raw = Addressed.command(text.trim())
        if (raw.isEmpty() || raw.length > 600) return null
        val n = QuickCommandRouter.clean(Turkish.normalize(raw)).trimEnd('?', '!', '.').trim()
        if (n.isEmpty()) return null
        own(raw, n)?.let { return Parsed(it) }
        GOAL.matchEntire(n)?.let { return Parsed(PcCommand.Goal(Turkish.cutOriginal(raw, it.groupValues[1]))) }
        steps(raw)?.let { return Parsed(it) }
        return single(raw, n)
    }

    /** [loose]: only for the other program when Rick's own window is not in front. */
    data class Parsed(val command: PcCommand, val loose: Boolean = false)

    private fun own(raw: String, n: String): PcCommand? {
        for (rx in SAVE_OWN) rx.matchEntire(raw)?.let { m ->
            val name = m.groupValues[1].trim().trim('"', '“', '”', '\'', ',')
            val parts = split(m.groupValues[2])
            // "Ben deyince gülüyor" is talk: a command's steps are things Rick can do.
            val all = parts.map { step(it) }
            if (all.all { it != null }) return PcCommand.SaveOwn(name, parts)
            if (rx === SAVE_OWN[0]) return PcCommand.SaveOwn(name, parts)
        }
        if (LIST_OWN.matches(n)) return PcCommand.ListOwn
        DELETE_OWN.matchEntire(n)?.let { return PcCommand.DeleteOwn(Turkish.cutOriginal(raw, it.groupValues[1])) }
        WATCH.matchEntire(n)?.let { m ->
            val name = m.groupValues[1].ifBlank { m.groupValues[2] }.trim()
            return PcCommand.Watch(name.takeIf { it.isNotEmpty() }?.let { Turkish.cutOriginal(raw, it) })
        }
        if (WATCH_END.matches(n)) return PcCommand.WatchEnd
        SWITCH.matchEntire(n)?.let { return PcCommand.Switch(it.groupValues[1] in setOf("ac", "baslat")) }
        return null
    }

    /** "chrome aç, yeni sekme aç ve aşağı kaydır" → its parts. Quoted text stays whole. */
    internal fun split(raw: String): List<String> {
        val held = mutableListOf<String>()
        val safe = Regex("[\"“«][^\"”»]*[\"”»]").replace(raw) { held += it.value; "\u0001${held.lastIndex}\u0002" }
        return safe.split(Regex("\\s*[,;]\\s*(?:(?:ve |ardından |ardindan |daha )?sonra(?: da)? |ve |ardından |ardindan |en son )?|\\s+(?:ve sonra|ardından|ardindan|daha sonra|ondan sonra|sonra da|sonra|ve)\\s+|\\s*\\n+\\s*", RegexOption.IGNORE_CASE))
            .map { p -> Regex("\u0001(\\d+)\u0002").replace(p) { held[it.groupValues[1].toInt()] }.trim() }
            .filter { it.isNotEmpty() }
    }

    private fun steps(raw: String): PcCommand.Steps? {
        val parts = split(raw)
        if (parts.size < 2 || parts.size > MAX_STEPS) return null
        val all = parts.mapIndexed { i, p -> step(p, later = i > 0) ?: return null }
        // "Müziği aç ve sesi kıs": no screen work in it, so it is not this one's.
        if (all.none { it.pc != null }) return null
        return PcCommand.Steps(all)
    }

    /** One part of a longer command, or a step of the user's own command; null: not something Rick can do. */
    fun step(said: String, later: Boolean = true): PcStep? {
        val raw = Addressed.command(said.trim())
        val n = QuickCommandRouter.clean(Turkish.normalize(raw)).trimEnd('?', '!', '.').trim()
        if (n.isEmpty()) return null
        if (later && READ_REST.matches(n)) return PcStep(raw, pc = PcCommand.ReadPage(raw))
        single(raw, n)?.command?.let { c -> if (c !is PcCommand.Undo && c !is PcCommand.Log && c !is PcCommand.Continue) return PcStep(raw, pc = c) }
        return when (val q = QuickCommandRouter.route(raw)) {
            is QuickCommand.OpenApp -> PcStep(raw, quick = q)
            is QuickCommand.Device -> when (q.action) {
                is io.github.ahmetdurmus1218.jarvis.core.device.DeviceAction.OpenIn, is io.github.ahmetdurmus1218.jarvis.core.device.DeviceAction.OpenSite,
                is io.github.ahmetdurmus1218.jarvis.core.device.DeviceAction.Volume, is io.github.ahmetdurmus1218.jarvis.core.device.DeviceAction.Media,
                is io.github.ahmetdurmus1218.jarvis.core.device.DeviceAction.Panel -> PcStep(raw, quick = q)
                else -> null
            }
            else -> null
        }
    }

    private fun single(raw: String, whole: String): Parsed? {
        // "Tarayıcıda aşağı kaydır": the other program is named, so it is never Rick's own page.
        val where = WHERE.find(whole)
        val n = if (where != null && whole.length > where.value.length) whole.substring(where.range.last + 1) else whole
        val named = where != null
        fun p(c: PcCommand) = Parsed(c)

        if (UNDO.matches(whole)) return p(PcCommand.Undo)
        if (LOG.matches(whole)) return p(PcCommand.Log)
        if (CONTINUE.matches(whole)) return Parsed(PcCommand.Continue, loose = true)

        if (n !in LOOSE_BOTTOM && DOWN.matches(n)) return Parsed(PcCommand.Scroll(PcScroll.DOWN), loose = !named)
        if (UP.matches(n)) return Parsed(PcCommand.Scroll(PcScroll.UP), loose = !named)
        if (BOTTOM.matches(n)) return Parsed(PcCommand.Scroll(PcScroll.BOTTOM), loose = !named)
        if (TOP.matches(n)) return Parsed(PcCommand.Scroll(PcScroll.TOP), loose = !named)
        if (BACK.matches(n)) return Parsed(PcCommand.Key(PcKey.BACK), loose = !named && !n.contains("tarayici"))
        if (FORWARD.matches(n)) return Parsed(PcCommand.Key(PcKey.FORWARD), loose = !named && !n.contains("tarayici"))

        if (COMMENTS.matches(n)) return p(PcCommand.ScrollTo(listOf("Yorumlar", "Yorum", "Comments"), "yorumlar"))
        if (SKIP_AD.matches(n)) return p(PcCommand.SkipAd)
        KEYS.firstOrNull { it.first.matches(n) }?.let { return p(PcCommand.Key(it.second)) }
        if (DESKTOP.matches(n)) return p(PcCommand.Desktop)

        if (STATE_ALL.matches(n)) return p(PcCommand.State(PcStateKind.entries.toSet()))
        if (DISK.matches(n) || ROOM.matches(whole)) return p(PcCommand.State(setOf(PcStateKind.DISK)))
        if (MEMORY.matches(n)) return p(PcCommand.State(setOf(PcStateKind.MEMORY)))
        if (GPU.matches(n)) return p(PcCommand.State(setOf(PcStateKind.GPU)))

        type(raw, whole)?.let { return p(it) }
        show(raw, whole)?.let { return p(it) }

        NTH.matchEntire(n)?.let { m ->
            val kind = when (m.groupValues[2]) {
                "video" -> PcNth.VIDEO
                "baglanti", "link" -> PcNth.LINK
                "dugme", "buton" -> PcNth.BUTTON
                "sekme" -> PcNth.TAB
                else -> PcNth.RESULT
            }
            return p(PcCommand.PressNth(kind, ordinal(m.groupValues[1])))
        }

        window(raw, n)?.let { return p(it) }
        file(raw, n)?.let { return p(it) }
        press(raw, n)?.let { return p(it) }
        SCROLL_TO.matchEntire(n)?.let { m ->
            val what = Turkish.cutOriginal(raw, m.groupValues[1])
            return p(PcCommand.ScrollTo(listOf(what), what))
        }
        if (READ_PAGE.matches(whole)) return p(PcCommand.ReadPage(raw))
        return null
    }

    private fun quoted(raw: String): String? = Regex("[\"“«]([^\"”»]{1,120})[\"”»]").find(raw)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }

    private fun type(raw: String, n: String): PcCommand.Type? {
        TYPE_COLON.matchEntire(raw)?.let { m ->
            // "Şunu yaz: …" without a place is a request to Rick (a letter, a poem) unless it says where.
            if (HERE.containsMatchIn(n)) return PcCommand.Type(m.groupValues[1].trim(), null)
            return null
        }
        var rest = raw
        var enter = false
        AND_ENTER.find(raw)?.let { m ->
            val before = raw.removeRange(m.range)
            if (Regex("\\byaz(?:ip|ıp)?$", RegexOption.IGNORE_CASE).containsMatchIn(before)) {
                enter = true
                rest = before.replace(Regex("yaz(?:ıp|ip)$", RegexOption.IGNORE_CASE), "yaz")
            }
        }
        val q = quoted(rest)
        val m = QuickCommandRouter.clean(Turkish.normalize(rest)).trimEnd('?', '!', '.').trim()
        TYPE_FIELD_LATER.matchEntire(m)?.let { return PcCommand.Type(null, fieldName(rest, it.groupValues[1]), enter) }
        TYPE_FIELD.matchEntire(m)?.let { f ->
            if (f.groupValues[1] in NOT_FIELDS) return null
            val text = between(rest, FIELD_WORD) ?: q ?: Turkish.cutOriginal(rest, f.groupValues[2])
            return PcCommand.Type(unquote(text), fieldName(rest, f.groupValues[1]), enter)
        }
        TYPE_HERE.matchEntire(m)?.let { f ->
            val text = between(rest, HERE_WORD) ?: q ?: Turkish.cutOriginal(rest, f.groupValues[1])
            return PcCommand.Type(unquote(text), null, enter)
        }
        return null
    }

    private val NOT_FIELDS = setOf("not", "notlar", "liste", "yapilacaklar")
    private val FIELD_WORD = Regex("(?:kutusuna|alanına|alanina|kısmına|kismina|bölümüne|bolumune|yerine|satırına|satirina|çubuğuna|cubuguna|hanesine)[\\s,]+", RegexOption.IGNORE_CASE)
    private val HERE_WORD = Regex("^.*?(?:ekrana|oraya|buraya|yere|pencereye|sayfaya|belgeye)[\\s,:]+", RegexOption.IGNORE_CASE)
    private val WRITE_WORD = Regex("\\s+yaz(?:ar mısın|ar misin|sana|ıver|iver)?[.!?]*$", RegexOption.IGNORE_CASE)

    /** The words to write exactly as given: after the place, before "yaz". */
    private fun between(raw: String, place: Regex): String? {
        val from = place.find(raw)?.range?.last?.plus(1) ?: return null
        val to = WRITE_WORD.find(raw)?.range?.first ?: return null
        return if (to > from) raw.substring(from, to).trim() else null
    }

    private fun unquote(s: String): String = s.trim().let { t -> if (t.length >= 2 && t.first() in "\"“«" && t.last() in "\"”»") t.substring(1, t.length - 1) else t }

    private fun fieldName(raw: String, n: String): String {
        // The quoted name of a learned step: “Ad Soyad” alanına …
        val head = FIELD_WORD.find(raw)?.let { raw.substring(0, it.range.first) } ?: raw
        return quoted(head) ?: Turkish.cutOriginal(raw, n)
    }

    private fun show(raw: String, n: String): PcCommand.Show? {
        for (rx in SHOW) rx.matchEntire(n)?.let { m ->
            return PcCommand.Show(quoted(raw) ?: Turkish.cutOriginal(raw, m.groupValues[1]), m.groupValues.getOrNull(2)?.takeIf { it.isNotBlank() }?.let(::role))
        }
        return null
    }

    private fun press(raw: String, n: String): PcCommand.Press? {
        if (NOT_PRESS.containsMatchIn(n) || CODE.containsMatchIn(raw)) return null
        quoted(raw)?.let { q ->
            if (Regex("\\b$PRESS_VERB$").containsMatchIn(n)) return PcCommand.Press(q, Regex(" $KIND ").find(" $n ")?.let { role(it.groupValues[1]) }, exact = true)
        }
        PRESS_KIND.matchEntire(n)?.let { m -> return PcCommand.Press(name(raw, m.groupValues[1]), role(m.groupValues[2])) }
        val m = PRESS.matchEntire(n) ?: return null
        val what = m.groupValues[1]
        // "En iyisini seç" asks for an opinion: choosing on the screen is said with its kind ("… seçeneğini seç").
        if (Regex("(?:sec|isaretle)$DO$").containsMatchIn(n)) return null
        if (what.split(' ').size > 8 || !Regex("[aeiu]$|[0-9]$").containsMatchIn(what)) return null
        return PcCommand.Press(name(raw, what))
    }

    /** The name with the user's apostrophe kept, because it says where the name ends. */
    private fun name(raw: String, part: String): String {
        val words = raw.split(Regex("\\s+"))
        val size = part.split(' ').size
        val norms = words.map { Turkish.normalize(it) }
        for (i in 0..words.size - size) if (norms.subList(i, i + size).joinToString(" ") == part) return words.subList(i, i + size).joinToString(" ").trim(',', '.', '"')
        return Turkish.cutOriginal(raw, part)
    }

    private fun role(word: String): PcRole? = when {
        word.startsWith("dugme") || word.startsWith("buton") || word.startsWith("tus") || word.startsWith("simge") || word.startsWith("ikon") -> PcRole.BUTTON
        word.startsWith("link") || word.startsWith("baglanti") || word.startsWith("video") -> PcRole.LINK
        word.startsWith("sekme") -> PcRole.TAB
        word.startsWith("menu") -> PcRole.MENU
        word.startsWith("secene") -> PcRole.RADIO
        word.startsWith("kutucu") -> PcRole.CHECK
        else -> null
    }

    private fun ordinal(word: String): Int = when (word) {
        "ilk", "birinci" -> 1
        "ikinci" -> 2
        "ucuncu" -> 3
        "dorduncu" -> 4
        "besinci" -> 5
        "altinci" -> 6
        "yedinci" -> 7
        "sekizinci" -> 8
        "dokuzuncu" -> 9
        "onuncu" -> 10
        "son", "sonuncu" -> -1
        else -> word.takeWhile { it.isDigit() }.toIntOrNull() ?: 1
    }

    private fun window(raw: String, n: String): PcCommand? {
        if (SIDE.matches(n)) return PcCommand.SideBySide()
        SIDE_TWO.matchEntire(n)?.let { m -> return PcCommand.SideBySide(name(raw, m.groupValues[1]), name(raw, m.groupValues[2])) }
        for ((rx, move) in MOVES) {
            val m = rx.matchEntire(n) ?: continue
            val what = m.groupValues[1]
            if (Regex("^$WIN$").matches(what)) return PcCommand.Move(move)
            val app = what.removeSuffix(" penceresini").removeSuffix(" programini").removeSuffix(" uygulamasini")
            // "Chrome'u kapat" is about a window; "ışığı kapat", "sesi kapat" are not. Another name is looked up among the
            // open windows, and when none has it the sentence goes on its usual way.
            if (app != what || PcApps.known(app)) return PcCommand.Move(move, name(raw, app))
            if (app.split(' ').size <= 3 && QuickCommandRouter.route(raw) == null) return PcCommand.Move(move, name(raw, app), sure = false)
        }
        FRONT.matchEntire(n)?.let { return PcCommand.Front(name(raw, it.groupValues[1]), open = true) }
        FRONT_APP.matchEntire(n)?.let { m -> if (PcApps.known(m.groupValues[1])) return PcCommand.Front(name(raw, m.groupValues[1]), open = true) }
        return null
    }

    private fun file(raw: String, n: String): PcCommand? {
        OWN_FOLDER.matchEntire(n)?.let { m ->
            val folder = when (m.groupValues[1].take(4)) { "indi" -> "Downloads"; "belg" -> "Documents"; "resi" -> "Pictures"; "vide" -> "Videos"; "muzi" -> "Music"; else -> "Desktop" }
            return PcCommand.OpenFile("", PcFileKind.FOLDER, newest = false, folder = folder)
        }
        val m = FILE.matchEntire(n) ?: return null
        val noun = m.groupValues[2]
        val ending = m.groupValues[3]
        val kind = when {
            noun == "pdf" -> PcFileKind.PDF
            noun == "word" -> PcFileKind.WORD
            noun == "excel" || noun == "tablo" -> PcFileKind.EXCEL
            noun == "sunum" -> PcFileKind.SLIDES
            noun == "klasor" -> PcFileKind.FOLDER
            noun.startsWith("resi") || noun == "resm" || noun.startsWith("foto") -> PcFileKind.PICTURE
            noun.startsWith("ses") -> PcFileKind.SOUND
            noun.startsWith("video") -> PcFileKind.VIDEO
            noun.startsWith("metin") -> PcFileKind.TEXT
            else -> null
        }
        // "Word'ü aç" is the program, "kedi resmi göster" a picture to draw or find elsewhere.
        if (m.groupValues[1].isBlank()) return null
        if ((noun == "word" || noun == "excel") && ending in setOf("u", "i") && m.groupValues[1].isBlank()) return null
        var said = m.groupValues[1]
        val folder = FOLDERS.firstOrNull { it.first.containsMatchIn(said) }?.second
        val newest = NEWEST.containsMatchIn(said)
        said = NEWEST.replace(said, " ")
        for ((rx, _) in FOLDERS) said = rx.replace(said, " ")
        val words = said.split(' ').filter { it.isNotBlank() && it !in FILE_FILLER }.joinToString(" ")
        if (words.isEmpty() && !newest) return null
        val sure = kind != PcFileKind.PICTURE || newest || folder != null || Regex("\\bdosya").containsMatchIn(n)
        return PcCommand.OpenFile(words, kind, newest && words.isEmpty() || newest, folder, sure)
    }

    /** "2", "ikinci", "ikincisi", "2 numara" after "Hangisi?"; null when it is not such an answer. */
    fun choice(text: String): Int? {
        val n = TurkishNumbers.wordsToDigits(QuickCommandRouter.clean(Turkish.normalize(text)).trimEnd('.', '!').trim())
        Regex("^(\\d{1,2})(?:\\.|\\. ?si|si|i|u|inci|nci|uncu)?(?: numara(?:li|yi|ya)?| olan| nolu)?(?:yi|i|u)?(?: olsun| ac| bas| sec)?$").matchEntire(n)?.let { return it.groupValues[1].toInt() }
        val m = Regex("^(ilk|birinci|ikinci|ucuncu|dorduncu|besinci|altinci|son|sonuncu)(?:si|su|sini|sunu|yi|yu|sine|suna)?(?: olsun| ac| bas| sec| olan)?$").matchEntire(n) ?: return null
        return ordinal(m.groupValues[1])
    }

    const val MAX_STEPS = 12
}
