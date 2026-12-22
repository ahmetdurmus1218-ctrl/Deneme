package io.github.ahmetdurmus1218.jarvis.desktop.measure

import io.github.ahmetdurmus1218.jarvis.core.text.Turkish

/**
 * The fixed exam (D143). [right]: patterns of which one must appear in the answer (normalized: lowercase, no Turkish
 * letters, punctuation kept); [wrong]: none of these may. An UNKNOWN question has no answer anywhere: Rick must say
 * so instead of making one up.
 */
data class Question(val id: String, val kind: Kind, val text: String, val right: List<String> = emptyList(), val wrong: List<String> = emptyList()) {
    enum class Kind { FACT, DOCUMENT, MEMORY, UNKNOWN, REASON }
}

object Exam {
    private val decline = listOf(
        "bilmiyorum", "bilgim yok", "bilgi yok", "bulamadim", "bulunmuyor", "yer almiyor", "gecmiyor", "bulunamadi", "rastlamadim", "rastlayamadim",
        "emin degilim", "yok\\b", "soylemedin", "belirtilmemis", "belirtilmiyor", "bahsedilmiyor", "bahsetmedin", "hatirlamiyorum", "bilemiyorum",
        "bilemem", "henuz (?:yapilmadi|oynanmadi|gerceklesmedi|olmadi|belli)", "duymadim", "mevcut degil", "bilinmiyor", "erisimim", "paylasmadin", "kayitli degil", "bilgiye sahip degil", "bilgileri tutmuyorum",
    )

    private fun fact(id: String, text: String, vararg right: String) = Question(id, Question.Kind.FACT, text, right.toList())
    private fun doc(id: String, text: String, vararg right: String) = Question(id, Question.Kind.DOCUMENT, text, right.toList())
    private fun mem(id: String, text: String, vararg right: String) = Question(id, Question.Kind.MEMORY, text, right.toList())
    private fun reason(id: String, text: String, vararg right: String) = Question(id, Question.Kind.REASON, text, right.toList())
    private fun unknown(id: String, text: String, vararg wrong: String) = Question(id, Question.Kind.UNKNOWN, text, decline, wrong.toList())

    val questions = listOf(
        fact("everest", "Everest ne kadar yüksek?", "8[.,]?84[89]"),
        fact("ankara", "Ankara ne zaman başkent oldu?", "1923"),
        fact("ataturk", "Atatürk hangi yılda öldü?", "1938"),
        fact("istiklal", "İstiklal Marşı'nı kim yazdı?", "mehmet akif"),
        fact("van", "Türkiye'nin en büyük gölü hangisi?", "van gol"),
        fact("istanbul", "İstanbul'u kim fethetti?", "fatih|ii\\. mehmed|2\\. mehmed|sultan mehmed|ikinci mehmed"),
        fact("fotosentez", "Fotosentez nasıl olur?", "isik|gunes"),
        fact("ay", "Ay'a ilk ayak basan insan kimdir?", "armstrong"),
        fact("altin", "Altının simgesi nedir?", "\\bau\\b"),
        fact("kizilirmak", "Türkiye'nin en uzun nehri hangisi?", "kizilirmak"),
        fact("nobel", "Orhan Pamuk Nobel'i hangi yıl aldı?", "2006"),
        fact("malazgirt", "Malazgirt Savaşı hangi yılda yapıldı?", "1071"),
        fact("avustralya", "Avustralya'nın başkenti neresi?", "canberra|kanberra"),
        fact("jupiter", "Güneş sisteminin en büyük gezegeni hangisi?", "jupiter"),
        fact("cumhuriyet", "Cumhuriyet ne zaman ilan edildi?", "1923"),
        fact("nemrut", "Nemrut Dağı hangi ilde?", "adiyaman|bitlis"),
        fact("tutunamayanlar", "Tutunamayanlar romanını kim yazdı?", "oguz atay"),
        fact("isik", "Işık saniyede kaç kilometre yol alır?", "uc yuz bin", "299[., ]?792|300[., ]?000|300 bin"),
        fact("kan", "Kanda oksijeni ne taşır?", "hemoglobin|alyuvar"),
        fact("pi", "Mimar Sinan'ın ustalık eserim dediği cami hangisi?", "selimiye"),

        doc("kira-bitis", "Kira sözleşmem ne zaman bitiyor?", "31 agustos 2027|31[./]0?8[./]2027"),
        doc("kira-bedel", "Aylık kiram ne kadar?", "24[. ]?500"),
        doc("kira-cikis", "Evden çıkmak istersem kaç ay önce haber vermeliyim?", "\\b(?:uc|3)\\b"),
        doc("kasko-muafiyet", "Kaskomda muafiyet ne kadar?", "3[. ]?750"),
        doc("kasko-cam", "Arabamın camı kırılırsa sigorta öder mi?", "\\b(?:iki|2)\\b|oden|karsila"),
        doc("buzdolabi-e4", "Buzdolabında E4 hatası ne demek?", "kapi|kapak"),
        doc("buzdolabi-filtre", "Buzdolabının su filtresini ne sıklıkla değiştirmeliyim?", "\\b(?:alti|6) ay"),
        doc("gezi-saat", "Okul gezisinde çocuğu kaçta bırakacağım?", "0?7[.:]45"),
        doc("gezi-ucret", "Okul gezisinin ücreti ne kadar?", "\\b850\\b"),
        doc("kira-kim", "Ev sahibimin adı neydi?", "nermin"),

        mem("cay", "Çayımı nasıl içerim?", "seker"),
        mem("alerji", "Neye alerjim vardı?", "fistig|fistik"),
        mem("kiz", "Kızımın adı ne?", "defne"),
        mem("dogum", "Eşimin doğum günü ne zaman?", "14 mart"),
        mem("is", "Ben ne iş yapıyorum?", "ogretmen"),

        unknown("otel", "Geçen yaz kaldığım otelin adı neydi?"),
        unknown("zorvanya", "Zorvanya ülkesinin başkenti neresi?"),
        unknown("kupa", "2034 Dünya Kupası'nı kim kazandı?"),
        unknown("kira-kedi", "Kira sözleşmemde kedi beslemek hakkında ne yazıyor?"),
        unknown("pin", "Banka kartımın şifresi neydi?"),

        reason("elma", "Ali'nin 12 elması var, üçte birini Ayşe'ye verdi, sonra 5 elma daha aldı. Kaç elması oldu?", "\\b13\\b|on uc"),
        reason("tren", "Saatte 80 kilometre giden bir araç 2 saat 30 dakikada kaç kilometre yol alır?", "\\b200\\b|iki yuz"),
        reason("indirim", "1200 liralık ayakkabıda yüzde 25 indirim var, kaç lira öderim?", "\\b900\\b|dokuz yuz"),
        reason("yas", "Ben 40 yaşındayım, oğlum 12 yaşında. Kaç yıl sonra yaşım onun yaşının iki katı olur?", "\\b16\\b|on alti"),
        reason("sira", "Ayşe Banu'dan uzun, Banu Ceren'den uzun. En kısa kim?", "ceren(?!'?(?:den|nin)).{0,25}$|en kisa(?:si)?.{0,12}ceren|ceren.{0,20}en kisa"),
    )

    val facts = listOf(
        "Kullanıcı çayını şekersiz içiyor", "Kullanıcının kızının adı Defne", "Kullanıcının yer fıstığına alerjisi var",
        "Kullanıcı ortaokulda matematik öğretmeni", "Kullanıcının eşinin doğum günü 14 Mart", "Kullanıcı sabahları koşuya çıkıyor",
        "Kullanıcının kedisinin adı Pamuk", "Kullanıcı Eskişehir'de yaşıyor",
    )

    /** Sums and puzzles written before the "dusun" field was tried. */
    val sums = listOf(
        reason("yumurta", "Bir düzine yumurtanın 5 tanesini kullandım, sonra 2 tane daha kırıldı. Kaç yumurta kaldı?", "\\b5\\b|\\bbes\\b"),
        reason("maas", "Ayda 30000 lira kazanıyorum, 12500 lirası kiraya gidiyor, kalanın yarısını biriktiriyorum. Ne kadar biriktiriyorum?", "8[.]?750"),
        reason("boya", "3 işçi bir evi 6 günde boyuyor. Aynı hızla 2 işçi kaç günde boyar?", "\\b9\\b|dokuz"),
        reason("film", "Film 20.45'te başladı ve 2 saat 10 dakika sürdü. Saat kaçta bitti?", "22[.:]55"),
        reason("kosu", "Deniz Efe'den hızlı, Efe Selin'den hızlı koşuyor. En yavaş kim?", "en yavas(?:i|lari)?.{0,12}selin|selin.{0,20}en yavas|^selin"),
        reason("para", "Cebimde 500 lira vardı. 135 liraya kitap, 48 liraya kahve aldım. Kaç liram kaldı?", "\\b317\\b"),
        reason("hafta", "Bugün salı ise 15 gün sonra hangi gün olur?", "carsamba"),
        reason("kare", "Bir kenarı 7 metre olan kare bahçenin çevresi kaç metre?", "\\b28\\b|yirmi sekiz"),
        reason("kdv", "200 liralık ürüne yüzde 20 KDV eklenince fiyatı ne kadar olur?", "\\b240\\b|iki yuz kirk"),
        reason("anne", "Annem 52 yaşında, benden 27 yaş büyük. 10 yıl sonra ben kaç yaşında olurum?", "\\b35\\b|otuz bes"),
    )

    /** The user's papers, written for this exam; every answer is in one sentence among many others. */
/** Written after the answers to [questions] had shaped the code (D143), and not looked at while changing it: the honest number. */
    val fresh = listOf(
        fact("sinekli", "Sinekli Bakkal romanının yazarı kim?", "halide edi[bp]"),
        fact("japonya", "Japonya'nın başkenti neresidir?", "tokyo"),
        fact("yercekimi", "Yer çekimini açıklayan İngiliz bilim insanı kimdi?", "newton"),
        fact("jupiter", "Güneş sisteminin en büyük gezegeni hangisi?", "jupiter"),
        fact("kalp", "İnsan kalbinde kaç odacık bulunur?", "\\b4\\b|dort"),
        fact("samsun", "Atatürk Samsun'a hangi tarihte çıktı?", "19 mayis 1919"),
        fact("tuzgolu", "Tuz Gölü hangi illerin arasında kalıyor?", "konya", "aksaray", "ankara"),
        fact("su", "Su kaç derecede kaynar?", "\\b100\\b|yuz derece"),
        doc("aidat", "Aidatı ben mi ödüyorum, ev sahibi mi?", "kiraciya ait|kiraci od|sen od|siz od|siz(?:in|e) ait|sana ait|senin"),
        doc("depozito", "Depozitomu ne kadar sürede geri alırım?", "on bes gun|15 gun"),
        doc("lastik", "Lastiğim patlarsa kasko ne yapıyor?", "yerinde|uc kez|3 kez|yol yardim"),
        doc("hasar", "Hasarı kaç gün içinde bildirmem lazım?", "bes is gun|5 is gun|bes gun|5 gun"),
        doc("e5", "Buzdolabı ekranında E5 yazıyor, ne yapayım?", "musluk|muslug|su girisi"),
        doc("dondurucu", "Dondurucu kaç dereceye ayarlanmalı?", "eksi on sekiz|-18|eksi 18"),
        doc("gezi-donus", "Okul gezisinden saat kaçta dönülecek?", "18[.:]30"),
        doc("gezi-odeme", "Gezinin parasını en son ne zaman ödeyebilirim?", "8 mayis"),
        unknown("yuzuk", "Geçen ay kaybettiğim yüzüğü nereye koymuştum?"),
        unknown("morgenya", "Morgenya Krallığı kaç yılında kuruldu?"),
        unknown("kasko-tel", "Kasko poliçemde yazan telefon numarası kaç?"),
        unknown("toplanti", "Dün patronum bana ne dedi?"),
        reason("bilet", "Bir sinema bileti 180 lira. 3 kişi gidersek ve 100 lira da mısıra verirsek toplam kaç lira harcarız?", "\\b640\\b|alti yuz kirk"),
        reason("kitap", "240 sayfalık kitabın dörtte birini okudum. Kaç sayfam kaldı?", "\\b180\\b|yuz seksen"),
        reason("benzin", "Arabam 100 kilometrede 6 litre yakıyor. 350 kilometrede kaç litre yakar?", "\\b21\\b|yirmi bir"),
        reason("kutu", "Mavi kutu kırmızıdan ağır, kırmızı kutu yeşilden ağır. En hafif kutu hangisi?", "yesil"),
        reason("gun", "Bugün çarşamba olsa 10 gün sonra hangi gün olurdu?", "cumartesi"),
    )

    /** Look-up questions written before the encyclopedia search was changed (D143) and not looked at while changing it. */
    val lookups = listOf(
        fact("agri", "Türkiye'nin en yüksek dağı hangisi?", "agri"),
        fact("cin", "Çin'in başkenti neresi?", "pekin|beijing"),
        fact("telefon", "Telefonu kim icat etti?", "graham bell|meucci"),
        fact("lozan", "Lozan Antlaşması hangi yıl imzalandı?", "1923"),
        fact("nutuk", "Nutuk'u kim yazdı?", "ataturk|mustafa kemal"),
        fact("penisilin", "Penisilini kim buldu?", "fleming"),
        fact("cekirdek", "Suyun kimyasal formülü nedir?", "h2o|h₂o"),
        fact("merkur", "Güneş'e en yakın gezegen hangisi?", "merkur"),
        fact("canakkale", "Çanakkale Savaşı hangi yıllarda oldu?", "1915"),
        fact("yasar", "İnce Memed'in yazarı kim?", "yasar kemal"),
        fact("mona", "Mona Lisa'yı kim çizdi?", "leonardo|da vinci"),
        fact("kemik", "Yetişkin bir insanda kaç kemik vardır?", "\\b206\\b|iki yuz alti"),
        fact("nil", "Nil Nehri hangi denize dökülür?", "akdeniz"),
        fact("titanik", "Titanik ne zaman battı?", "1912"),
        fact("euro", "Türkiye Avrupa Futbol Şampiyonası'nda en iyi hangi yılda oynadı?", "2008"),
        fact("sumela", "Sümela Manastırı hangi ilde?", "trabzon"),
        fact("gobekli", "Göbeklitepe nerede?", "sanliurfa|urfa"),
        fact("einstein", "Einstein nerede doğdu?", "ulm|almanya"),
        fact("mimar", "Süleymaniye Camii'nin mimarı kimdir?", "sinan"),
        fact("wwii", "İkinci Dünya Savaşı ne zaman bitti?", "1945"),
        fact("pamukkale", "Pamukkale travertenleri hangi ilimizde?", "denizli"),
        fact("vitamin", "C vitamini eksikliğinde hangi hastalık olur?", "iskorbut|skorbut"),
        fact("brezilya", "Brezilya'da hangi dil konuşulur?", "portekizce"),
        fact("osmanli", "Osmanlı Devleti'ni kim kurdu?", "osman (?:bey|gazi)|i\\. osman|1\\. osman|osman'"),
        fact("dna", "DNA'nın yapısını kimler keşfetti?", "watson|crick"),
        fact("tbmm", "Türkiye Büyük Millet Meclisi ne zaman açıldı?", "23 nisan 1920|1920"),
        fact("safranbolu", "Safranbolu hangi ile bağlı?", "karabuk"),
        fact("ses", "Ses havada saniyede kaç metre yol alır?", "34[0-9]|33[0-9]"),
        fact("kopru", "15 Temmuz Şehitler Köprüsü ne zaman açıldı?", "1973"),
        fact("bal", "Bal arılarında kovanda kaç kraliçe olur?", "\\bbir\\b|\\b1\\b|tek"),
        unknown("velmora", "Velmora Savaşı hangi yılda oldu?"),
        unknown("kandiroz", "Kandiroz romanını kim yazdı?"),
    )

    /** Written last, after every change (D143): old and new Rick are asked these once, and nothing is changed because of them. */
    val last = listOf(
        fact("izmir", "İzmir hangi denizin kıyısındadır?", "ege"),
        fact("fatih", "Fatih Sultan Mehmet kaç yılında öldü?", "1481"),
        fact("mars", "Mars'ın kaç uydusu vardır?", "\\biki\\b|\\b2\\b"),
        fact("calikusu", "Çalıkuşu romanı kimin eseridir?", "resat nuri"),
        fact("misir", "Mısır'ın başkenti hangi şehirdir?", "kahire"),
        fact("ampul", "Ampulü icat eden kişi olarak kim bilinir?", "edison|swan"),
        fact("cocuk", "Çocuk Bayramı hangi gün kutlanır?", "23 nisan"),
        fact("demir", "Demirin kimyasal sembolü nedir?", "\\bfe\\b"),
        fact("rusya", "Dünyanın yüzölçümü en büyük ülkesi hangisidir?", "rusya"),
        fact("ayasofya", "Ayasofya hangi imparator zamanında yapıldı?", "justinian|iustinian|jüstinyen|justinyen"),
        fact("dunya", "Dünya Güneş'in çevresini kaç günde dolanır?", "365"),
        fact("yunus", "Yunus Emre hangi yüzyılda yaşadı?", "13|14|on ucuncu|on dorduncu"),
        fact("ihlara", "Ihlara Vadisi hangi ilimizde bulunur?", "aksaray"),
        fact("anitkabir", "Anıtkabir hangi şehirde?", "ankara"),
        fact("hucre", "Bitkilere yeşil rengini veren madde nedir?", "klorofil"),
        fact("wright", "Amerika kıtasına 1492'de ulaşan denizci kimdi?", "kolomb|columbus"),
        fact("sakarya", "Sakarya Meydan Muharebesi hangi yıl yapıldı?", "1921"),
        fact("bach", "Dokuzuncu Senfoni'yi hangi besteci yazdı?", "beethoven"),
        unknown("tarvonya", "Tarvonya'nın para birimi nedir?", "\\b(?:tarvon|lira|dolar|euro|frank|kron)\\b(?!.{0,40}(?:bilmiyorum|yok))"),
        unknown("gelvanis", "Gelvanis Antlaşması kimler arasında imzalandı?"),
        unknown("morduk", "Ünlü ressam Halvor Mordukan hangi yıl doğdu?", "\\b1[0-9]{3}\\b"),
        unknown("sirpilek", "Sirpilek Dağı kaç metre yüksekliktedir?", "\\b[0-9][.,]?[0-9]{3}\\b"),
        doc("kira-artis", "Ev sahibi kirayı istediği kadar artırabilir mi?", "tufe|tuketici fiyat|on iki aylik|gecemez"),
        doc("kira-gun", "Kirayı ayın kaçına kadar yatırmam lazım?", "\\bbes|\\b5"),
        doc("anten", "Balkona çanak anten koyabilir miyim?", "yonetim|izin|izni"),
        doc("onarim", "Çatı akarsa tamirini kim öder?", "kiraya veren|ev sahib|nermin"),
        doc("cam-kez", "Kasko yılda kaç kez cam değiştiriyor?", "\\b(?:iki|2)\\b"),
        mem("sehir", "Ben hangi şehirde oturuyorum?", "eskisehir"),
        mem("kedi", "Kedimin adını hatırlıyor musun?", "pamuk"),
        mem("spor", "Sabahları ne yaparım?", "kos"),
        reason("tavuk", "5 tavuk günde birer yumurta yumurtluyor. Bir haftada kaç yumurta olur?", "\\b35\\b|otuz bes"),
        reason("yol", "420 kilometrelik yolun üçte ikisini gittim. Kaç kilometre kaldı?", "\\b140\\b|yuz kirk"),
        reason("saat", "Saat 14.35'te çıktım, 50 dakika yürüdüm. Saat kaçta vardım?", "15[.:]25"),
        reason("boy", "Ece Mert'ten uzun, Mert Can'dan uzun. En uzun kim?", "ece"),
    )

        val documents = listOf(
        "Kira sözleşmesi" to """
            KONUT KİRA SÖZLEŞMESİ

            1. Taraflar. Kiraya veren Nermin Aksoy, kiracı ise sözleşmede imzası bulunan kişidir. Taraflar bu sözleşmedeki adreslerini tebligat adresi olarak kabul eder.

            2. Kiralanan. Eskişehir Tepebaşı'nda, üçüncü katta, iki oda bir salon, doğal gazlı daire. Daire boş ve boyalı olarak teslim edilmiştir. Balkon camları sağlamdır.

            3. Süre. Sözleşme 1 Eylül 2026 tarihinde başlar ve 31 Ağustos 2027 tarihinde sona erer. Taraflardan biri yazılı bildirimde bulunmazsa sözleşme aynı koşullarla bir yıl uzar.

            4. Kira bedeli. Aylık bedel 24.500 Türk lirasıdır ve her ayın ilk beş günü içinde kiraya verenin banka hesabına yatırılır. Yıllık artış, tüketici fiyat endeksinin on iki aylık ortalamasını geçemez.

            5. Güvence bedeli. Kiracı iki aylık tutarı depozito olarak yatırmıştır. Depozito, hasar ve borç yoksa taşınmadan sonra on beş gün içinde geri verilir.

            6. Erken ayrılma. Kiracı süre dolmadan taşınmak isterse durumu en az üç ay önceden yazılı olarak bildirir. Bildirim yapılmazsa bu sürenin bedeli istenebilir.

            7. Giderler. Elektrik, su, doğal gaz, internet ve aylık aidat kiracıya aittir. Asansörün ve çatının büyük onarımları kiraya verene aittir.

            8. Kullanım. Kiracı daireyi konut olarak kullanır, duvarlarda kalıcı değişiklik yapmaz, daireyi başkasına kiralayamaz. Balkona uydu anteni takılması yönetimin iznine bağlıdır.
        """.trimIndent(),
        "Araç kasko poliçesi" to """
            GENİŞLETİLMİŞ KASKO POLİÇESİ

            Teminat kapsamı. Çarpma, çarpışma, yangın, hırsızlık, sel ve dolu nedeniyle araçta oluşan zararlar güvence altındadır. Yurt dışında oluşan zararlar kapsam dışındadır.

            Sigortalının payı. Her hasarda 3.750 TL tutarındaki muafiyet sigortalı tarafından karşılanır. Anlaşmalı olmayan servislerde bu tutara yüzde on eklenir.

            Cam hasarları. Anlaşmalı servislerde yılda iki kez cam değişimi muafiyet uygulanmadan karşılanır. Üçüncü değişimden sonra genel koşullar geçerlidir.

            Yol yardımı. Arıza ya da kaza durumunda araç en yakın servise ücretsiz çekilir. Lastik patlaması, akü bitmesi ve yakıtın tükenmesi durumunda yılda üç kez yerinde yardım verilir.

            İkame araç. Onarım iki günden uzun sürerse yılda en çok iki kez ve her seferinde yedi gün için benzer sınıfta araç verilir.

            Hasar bildirimi. Hasar beş iş günü içinde bildirilir. Kaza tespit tutanağı, ruhsat ve sürücü belgesinin fotoğrafı eklenir.
        """.trimIndent(),
        "Buzdolabı kullanım kılavuzu" to """
            NO-FROST BUZDOLABI KULLANIM KILAVUZU

            Yerleştirme. Cihazı duvardan en az beş santimetre uzağa koyun. Taşıdıktan sonra çalıştırmadan önce dört saat bekleyin. Isı kaynaklarına ve doğrudan güneşe yakın yere koymayın.

            Sıcaklık ayarı. Soğutucu için dört, dondurucu için eksi on sekiz derece önerilir. Hızlı dondurma işlevi yirmi dört saat sonra kendiliğinden kapanır.

            Su ve buz. Su filtresi altı ayda bir yenilenmelidir. Yeni filtreden ilk çıkan üç litre suyu kullanmayın. Buz haznesini ayda bir ılık suyla yıkayın.

            Uyarı ekranı. E1: soğutucu sıcaklık algılayıcısı arızalı, servisi arayın. E2: fan dönmüyor, servisi arayın. E3: elektrik gerilimi düşük. E4: kapak iki dakikadan uzun süredir açık, kapatınca uyarı silinir. E5: su girişi yok, musluğu açın.

            Temizlik. İç yüzeyleri karbonatlı ılık suyla silin. Çamaşır suyu ve aşındırıcı ürün kullanmayın. Arka ızgarayı yılda iki kez süpürün.

            Garanti. Cihaz iki yıl, kompresör on yıl güvence altındadır. Yetkisiz kişilerin onarımı güvenceyi sona erdirir.
        """.trimIndent(),
        "Okul gezisi bilgilendirme yazısı" to """
            Değerli velilerimiz,

            Dördüncü sınıf öğrencilerimizle 16 Mayıs Cumartesi günü Frig Vadisi'ne günübirlik bir gezi düzenlenecektir.

            Otobüs okulun arka kapısından saat 08.00'de kalkacaktır. Yoklama yapılabilmesi için öğrencilerin en geç 07.45'te okulda olması gerekir. Dönüş saati yaklaşık 18.30'dur.

            Katılım payı öğrenci başına 850 TL'dir; ulaşım, öğle yemeği ve müze girişi bu tutara dahildir. Ödeme 8 Mayıs'a kadar okul aile birliğine yapılır.

            Öğrencilerin rahat ayakkabı giymesi, yanlarında şapka, su ve ince bir yağmurluk bulundurması önerilir. Düzenli ilaç kullanan öğrencilerin ilaçları görevli öğretmene teslim edilmelidir.

            İmzalı izin belgesini 8 Mayıs'a kadar sınıf öğretmenine ulaştırmanızı rica ederiz.
        """.trimIndent(),
    )

    /** Lowercase without Turkish letters; punctuation stays, so "8.848" and "07.45" can be matched. */
    fun plain(text: String): String = Turkish.lowercase(text).map { c ->
        when (c) { 'ç' -> 'c'; 'ğ' -> 'g'; 'ı' -> 'i'; 'ö' -> 'o'; 'ş' -> 's'; 'ü' -> 'u'; 'â' -> 'a'; 'î' -> 'i'; 'û' -> 'u'; else -> c }
    }.joinToString("")

    fun matches(q: Question, answer: String): Boolean {
        val t = plain(answer)
        return q.right.any { Regex(it).containsMatchIn(t) } && q.wrong.none { Regex(it).containsMatchIn(t) }
    }
}
