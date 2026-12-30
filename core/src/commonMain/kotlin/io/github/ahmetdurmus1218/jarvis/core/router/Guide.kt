package io.github.ahmetdurmus1218.jarvis.core.router

import io.github.ahmetdurmus1218.jarvis.core.text.Turkish

/**
 * Where to do something in the app (D62). When the user is unsure ("evimin planını çizmek
 * istiyorum ama nerede yapacağımı bilmiyorum", "yapılacaklar nerede?", "ne yapabilirim?") Rick
 * names the right tab and section, can show where it is, or open it. Rules only: instant, offline.
 */
object Guide {

    /**
     * Where a place is: the chat itself, the Studio or Ayarlar. D87 had them as three tabs; since D103 the chat
     * is the one screen and the other two open from the ☰ menu (on the PC, the list on the left).
     */
    enum class Tab(val label: String, val dative: String) { RICK("Rick", "Rick'e"), STUDIO("Stüdyo", "Stüdyo'ya"), SETTINGS("Ayarlar", "Ayarlar'a") }

    /**
     * A place in the app: the tab, what to press inside it ([section]: a tool under ＋ on the Rick
     * tab, a button in the Studio, a row in Ayarlar), and how to say what it is for.
     */
    enum class Place(val tab: Tab, val section: String?, val use: String, val tip: String) {
        STUDIO_3D(Tab.STUDIO, null, "3D çizim", "\"Güneş sistemini çiz\" gibi söyleyin ya da yazın; sonra \"Mars'ı kırmızı yap\" diyerek değiştirin."),
        STUDIO_DIAGRAM(Tab.STUDIO, null, "şema ve akış çizimi", "Adımları söyleyin: \"fikir -> taslak -> test\" ya da \"fotosentezi şemayla anlat\"."),
        STUDIO_CHART(Tab.STUDIO, null, "grafik", "Sayıları söyleyin: \"elma 3, armut 5, muz 2 grafiği\"."),
        STUDIO_IMAGE(Tab.STUDIO, "Fotoğraftan", "fotoğraftan çizim", "Kâğıda çizip fotoğrafını verin ya da bir nesnenin fotoğrafını seçin, ben 3D'ye çeviririm."),
        TODO(Tab.RICK, "Yapılacaklar", "yapılacaklar listesi", "\"Not al, yarın dişçi\" demeniz de yeter."),
        BRIEFING(Tab.RICK, "Günlük brifing", "günün özeti", "\"Rick, brifing ver\" deyin."),
        MAP(Tab.RICK, "Harita", "harita, yer arama ve yol tarifi", "\"Beni eve götür\", \"en yakın eczane\" ya da \"neredeyim\" demeniz de yeter; \"yolu üç boyutlu göster\" yolun üstünden uçurur. İnternet gerekmez."),
        BILLS(Tab.RICK, "Faturalarım", "fatura tutarları ve son ödeme günleri", "\"Elektrik faturası 640 lira, son gün ayın 15'i\" demeniz de yeter; ödemeyi siz yaparsınız, ben hatırlatırım."),
        PUZZLES(Tab.RICK, "Bulmacalar", "sudoku, mayın tarlası ve kare karalamaca", "\"Sudoku aç\" ya da \"mayın tarlası oynayalım\" demeniz de yeter."),
        LIBRARY(Tab.RICK, "Kitaplık", "kitaplarınız ve notlarınız", "\"Kitaplığıma Dune ekle\" diyebilir ya da raf fotoğrafı çekebilirsiniz."),
        HOME(Tab.RICK, "Ev", "ışıklar ve kahve makinesi", "\"Salon ışığını kapat\" demeniz de yeter."),
        LINK(Tab.RICK, "Bağlantı", "telefon ile PC arasında bağlantı", "İki cihazda da bağlantı ekranını açın; bip sesleriyle eşleşirler."),
        TRANSLATE(Tab.RICK, "Yazı çevir", "yabancı yazıyı fotoğraftan Türkçeye çevirmek", "Tabela, menü ya da etiketin fotoğrafını seçin; telefonda kamerayı açıp \"ÇEVİR\"e de dokunabilirsiniz."),
        CAMERA(Tab.RICK, "Kamera", "Rick'e bir şey göstermek", "Kamerayı açıp gösterin ya da bir fotoğraf seçin."),
        HAND(Tab.RICK, "El kontrolü", "elle yönetim ve efektler", "Kamera elinizi görür; işaret parmağı imleç, tutam tıklama."),
        SLEEP(Tab.RICK, "Uyku modu", "uyku modu", "İki alkış ve \"uyan Rick\" ile uyanır."),
        EMERGENCY(Tab.RICK, "Acil durum", "acil numaralar ve ilk yardım", "İnternetsiz çalışır; 112'yi tek dokunuşla arar."),
        MEMORY_FACTS(Tab.SETTINGS, "Hakkımda", "Rick'in sizin hakkınızda hatırladıkları", "Yanlış olanı silebilir, hafızayı tamamen kapatabilirsiniz."),
        MEMORY_LEARNED(Tab.SETTINGS, "Öğrendikleri", "Rick'in öğrendikleri ve seviyesi", "Teşekkür etmeniz ya da düzeltmeniz Rick'i geliştirir."),
        MEMORY_DOCS(Tab.SETTINGS, "Belgeler", "belgeleriniz (PDF, Word, Excel, PowerPoint, TXT)", "Belge ekleyin; Rick sorularınızı onlara dayanarak cevaplar."),
        MODELS(Tab.SETTINGS, "Modeller", "model, ses ve Wikipedia indirme", "Her indirme sizin onayınızla olur ve özetle doğrulanır."),
        NETLOG(Tab.SETTINGS, "Ağ kaydı", "internet kayıtları", "Rick'in yaptığı her internet isteği burada; normalde boştur."),
        SETTINGS(Tab.SETTINGS, null, "ayarlar", "Beyin, ses, görünüm, uyanış ve gizlilik ayarları burada."),
        THEME(Tab.SETTINGS, "Görünüm", "tema ve görünüm", "Renk temasını ve Rick'in görünüşünü buradan seçin."),
        VOICE(Tab.SETTINGS, "Ses ve dinleme", "Rick'in sesi ve konuşma hızı", "Erkek ya da kadın sesi ve hızı buradan seçin."),
        WAKE(Tab.SETTINGS, "Uyanış", "uyku ve uyanma ayarları", "Alkış, gizli ritim ve ne zaman uyuyacağı burada."),
        CHAT(Tab.RICK, null, "sohbet ve sorular", "Yazın ya da mikrofona dokunup konuşun."),
        ;

        /** "Stüdyo → Fotoğraftan", "Rick → Yapılacaklar", "Ayarlar → Görünüm". */
        val path: String get() = if (section == null) tab.label else "${tab.label} → $section"

        /**
         * Spoken steps to get there by hand. D103: no tab bar any more; the chat is the screen, the ☰ menu (on the
         * PC the list on the left) has the chats, the Studio and Ayarlar.
         */
        fun steps(): List<String> = buildList {
            when (tab) {
                Tab.RICK -> add(
                    if (section == null) "Sohbet ekranında yazın ya da mikrofona dokunup konuşun."
                    else "Yazı kutusunun yanındaki ＋ düğmesine, oradan \"$section\" satırına dokunun.",
                )
                Tab.STUDIO -> {
                    add("Sol üstteki ☰ menüsünü açın (PC'de solda durur), oradan \"Stüdyo\"ya dokunun.")
                    section?.let { add("Sonra yazı kutusunun üstündeki \"$it\" düğmesine dokunun.") }
                }
                Tab.SETTINGS -> {
                    add("Sol üstteki ☰ menüsünü açın (PC'de solda durur), en alttaki \"Ayarlar\"a dokunun.")
                    section?.let { add("Sonra \"$it\" satırına dokunun.") }
                }
            }
        }
    }

    /** Rick's answer: the best place, a sentence to say, and up to two more ideas. */
    data class Suggestion(val place: Place, val said: String, val more: List<Place>)

    private class Rule(val place: Place, val keys: List<String>, val weight: Int = 1)

    private val rules = listOf(
        Rule(Place.STUDIO_IMAGE, listOf("fotografindan ciz", "fotografini ciz", "resimden ciz", "gorselden", "fotograftan 3d", "cizimimi", "kagida cizdi", "karalama", "taslagimi 3d", "fotografini atsam"), 3),
        Rule(Place.STUDIO_DIAGRAM, listOf("sema", "diyagram", "akis semas", "zihin harita", "organizasyon"), 2),
        Rule(Place.STUDIO_CHART, listOf("grafik", "grafig", "cubuk grafi", "pasta grafi"), 2),
        Rule(Place.STUDIO_3D, listOf("ciz", "cizim", "3d", "uc boyut", "modelle", "tasarla", "planini", "maket", "canlandir"), 2),
        Rule(Place.MAP, listOf("harita", "yol tarifi", "navigasyon", "rota", "konumum"), 2),
        Rule(Place.TODO, listOf("yapilacak", "gorev", "not al", "notlarim", "listem", "is listesi"), 2),
        Rule(Place.BILLS, listOf("fatura", "son odeme"), 3),
        Rule(Place.PUZZLES, listOf("sudoku", "bulmaca", "mayin tarlasi", "kare karalama", "oyun oyna"), 3),
        Rule(Place.TRANSLATE, listOf("tabela", "menuyu cevir", "yaziyi cevir", "fotograftaki yazi", "kamerayla cevir", "kamera ceviri", "resimdeki yazi"), 3),
        Rule(Place.BRIEFING, listOf("brifing", "gunluk ozet", "gunun ozeti"), 3),
        Rule(Place.LIBRARY, listOf("kitap", "kitaplik", "okudugum", "alinti"), 2),
        Rule(Place.HOME, listOf("isik", "lamba", "kahve makine", "akilli ev", "evdeki"), 2),
        Rule(Place.LINK, listOf("pc ye", "pcye", "bilgisayara", "bilgisayarla", "telefonla bagla", "telefona bagla", "esitle", "eslestir", "baglanti"), 2),
        Rule(Place.CAMERA, listOf("kamera", "fotograf goster", "bu ne", "goruntu"), 1),
        Rule(Place.HAND, listOf("el kontrol", "el ile", "elle yonet", "efekt"), 3),
        Rule(Place.SLEEP, listOf("uyku mod", "uyut"), 3),
        Rule(Place.EMERGENCY, listOf("acil", "ambulans", "ilk yardim", "112"), 3),
        Rule(Place.MEMORY_FACTS, listOf("hafiza", "hatirladik", "benim hakkimda", "unut", "hakkimda ne"), 2),
        Rule(Place.MEMORY_LEARNED, listOf("ogrendik", "seviye", "kendini gelistir", "ne ogrendin"), 2),
        Rule(Place.MEMORY_DOCS, listOf("belge", "pdf", "dokuman", "dosyami yukle", "dosya ekle"), 2),
        Rule(Place.MODELS, listOf("model indir", "modeli indir", "modeller", "wikipedia kur", "vikipedi kur", "ses paketi", "indirme", "beyin kur"), 2),
        Rule(Place.NETLOG, listOf("ag kayd", "internet kayd", "veri sizi", "internete ciktin", "gizlilik"), 2),
        Rule(Place.THEME, listOf("tema", "gorunum", "renkleri degis", "karanlik mod", "acik mod"), 2),
        Rule(Place.VOICE, listOf("sesini degis", "ses degis", "konusma hiz", "erkek ses", "kadin ses", "sesi kalin"), 2),
        Rule(Place.WAKE, listOf("uyandir", "alkis", "uyanis"), 2),
        Rule(Place.SETTINGS, listOf("ayar"), 1),
    )

    /** "Where / how / I want … but don't know": the user is asking for a place, not an answer. */
    private val lost = listOf(
        "nerede", "nereden", "nereye", "nasil yap", "nasil ac", "nasil kullan", "hangi sekme", "hangi ekran", "hangi bolum",
        "bilmiyorum", "bulamiyorum", "bulamadim", "karisik", "nerden", "nerde", "yerini goster", "neresi",
    )
    /** "nasıl bağlanırım", "nasıl eklerim", "nasıl değiştirebilirim": the user asks how to do it here. */
    private val howDoI = Regex(" nasil \\S*(irim|irim|urim|urim|arim|erim|ebilirim|abilirim|ilir miyim|riz) ")
    private val want = listOf("istiyorum", "isterim", "yapmak ist", "yapabilir miyim", "mumkun mu", "yapsam")

    private val overview = listOf("ne yapabilirim", "neler yapabilirim", "neler yapabiliyorsun", "neler yapabilirsin", "ne ise yarar", "nelerin var", "ozelliklerin", "bana yol goster", "nereden baslay")

    /** True for "ne yapabilirim?" and the like: show the map of the app. */
    fun isOverview(text: String): Boolean {
        val n = " ${Turkish.normalize(text)} "
        return overview.any { n.contains(it) }
    }

    /** The best place for [text], when the user is looking for one; null for ordinary questions. */
    fun suggest(text: String): Suggestion? {
        val n = " ${Turkish.normalize(text)} "
        val asking = lost.any { n.contains(it) } || howDoI.containsMatchIn(n) || (want.any { n.contains(it) } && (n.contains(" ama ") || n.contains(" nasil")))
        if (!asking) return null
        val scored = score(n)
        val best = scored.firstOrNull() ?: return null
        val more = scored.drop(1).take(2) + related(best).filter { r -> scored.none { it == r } }
        return Suggestion(best, "Bunun yeri: ${best.path}. ${best.tip}", more.distinct().filter { it != best }.take(2))
    }

    /** The places [text] is about, best first (also used to pick the "Bunlar da işinize yarayabilir" ideas). */
    fun score(n: String): List<Place> {
        val points = HashMap<Place, Int>()
        for (r in rules) for (k in r.keys) if (n.contains(k)) points[r.place] = (points[r.place] ?: 0) + r.weight * (1 + k.length / 8)
        // A drawing request mentioning a photo goes to "Görselden" rather than plain 3D.
        if ((points[Place.STUDIO_3D] ?: 0) > 0 && Regex("fotograf|resim|gorsel|kagit").containsMatchIn(n)) points[Place.STUDIO_IMAGE] = (points[Place.STUDIO_IMAGE] ?: 0) + 4
        return points.entries.sortedWith(compareByDescending<Map.Entry<Place, Int>> { it.value }.thenBy { it.key.ordinal }).map { it.key }
    }

    private fun related(p: Place): List<Place> = when (p) {
        Place.STUDIO_IMAGE -> listOf(Place.STUDIO_3D, Place.TODO)
        Place.STUDIO_3D -> listOf(Place.STUDIO_IMAGE, Place.STUDIO_DIAGRAM)
        Place.STUDIO_DIAGRAM -> listOf(Place.STUDIO_CHART, Place.STUDIO_3D)
        Place.STUDIO_CHART -> listOf(Place.STUDIO_DIAGRAM)
        Place.TODO -> listOf(Place.BRIEFING)
        Place.MEMORY_FACTS -> listOf(Place.MEMORY_LEARNED, Place.MEMORY_DOCS)
        Place.MODELS -> listOf(Place.NETLOG)
        Place.LINK -> listOf(Place.MEMORY_LEARNED)
        else -> emptyList()
    }

    /**
     * A plain drawing request ("güneş sistemini çiz", "DNA'yı 3D göster", "elma 3, armut 5 grafiği"):
     * the chat opens the Studio and draws it there at once.
     */
    fun isDrawRequest(text: String): Boolean {
        val n = " ${Turkish.normalize(text)} "
        if (lost.any { n.contains(it) }) return false
        if (Regex(" (ciz|cizer misin|cizsene|ciziver|cizin|cizebilir misin)( |$)| 3d | uc boyutlu | modelle| semasini| semayla| grafigini| grafigi | diyagram").containsMatchIn(n)) return true
        if (Regex(" (resim|resmi|resmini|gorsel|gorseli|gorselini|fotograf|fotografi|fotografini|tablo|tablosu|tablosunu|portre|portresini) (yap|yapar misin|yapsana|olustur|uret)").containsMatchIn(n)) return true
        // "Koşan bir at videosu yap", "uzayda animasyon oluştur" (D102): made in the Studio, shown in the chat.
        // Watching or asking about a video ("YouTube'dan video aç", "bu video ne anlatıyor") is not this.
        if (Regex(" (video|videosu|videosunu|videoyu|animasyon|animasyonu|animasyonunu|klip|klibi|klibini) (\\S+ )?(yap|yapar misin|yapsana|olustur|olusturur musun|uret|hazirla|ciz)").containsMatchIn(n)) return true
        return n.contains(" ciz") && !n.contains(" cizgi")
    }

    /** The places shown for "ne yapabilirim?": one per tab and the most used tools. */
    val tour = listOf(Place.CHAT, Place.STUDIO_3D, Place.STUDIO_IMAGE, Place.TODO, Place.LINK, Place.MEMORY_FACTS, Place.MODELS)
}
