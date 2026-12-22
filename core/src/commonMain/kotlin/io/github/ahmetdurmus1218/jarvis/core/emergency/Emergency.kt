package io.github.ahmetdurmus1218.jarvis.core.emergency

/** One emergency number ("112", "Acil çağrı: ambulans, itfaiye, polis, jandarma"). */
data class EmergencyNumber(val number: String, val what: String)

/** One section of the emergency screen: a title and short, numbered steps. */
data class EmergencySection(val icon: String, val title: String, val steps: List<String>)

/**
 * The "🆘 Acil durum" screen: built into the app, so it opens with no language model, no book and no
 * internet. Short general guidance summarised from AFAD and Kızılay public advice; it never replaces
 * the emergency services, which the screen tells the user to call first.
 */
object Emergency {
    const val TITLE = "🆘 ACİL DURUM"

    const val DISCLAIMER =
        "Genel bilgilendirmedir, sağlık personelinin ya da yetkililerin yerini tutmaz. Hayati tehlike varsa önce 112'yi arayın. " +
            "Kaynak: AFAD, Türk Kızılay ve Sağlık Bakanlığı'nın halka açık önerilerinden; suyun arıtılması ABD EPA ve CDC önerilerinden özetlenmiştir."

    val numbers: List<EmergencyNumber> = listOf(
        EmergencyNumber("112", "Acil çağrı: ambulans, itfaiye, polis, jandarma"),
        EmergencyNumber("114", "Zehir danışma (UZEM)"),
        EmergencyNumber("177", "Orman yangını ihbar"),
        EmergencyNumber("187", "Doğal gaz acil"),
        EmergencyNumber("158", "Sahil güvenlik"),
    )

    /** The section the user's words are about ("gaz kokusu var"), opened first; null: the first one. */
    fun sectionFor(said: String): String? {
        val n = io.github.ahmetdurmus1218.jarvis.core.text.Turkish.normalize(said)
        val word = when {
            "zehirlen" in n || "karbonmonoksit" in n -> "Karbonmonoksit"
            "gaz" in n -> "Gaz kokusu"
            "ilk yardim" in n -> "İlk yardım"
            else -> return null
        }
        return sections.first { it.title.startsWith(word) }.title
    }

    val sections: List<EmergencySection> = listOf(
        EmergencySection(
            "🏚", "Deprem anında",
            listOf(
                "ÇÖK – KAPAN – TUTUN: sağlam bir masanın yanına çök, başını ve enseni kollarınla koru, sarsıntı bitene kadar tutun.",
                "Pencere, cam, ayna ve devrilebilecek dolaplardan uzak dur.",
                "Asansöre binme; merdivene ya da balkona koşma.",
                "Dışarıdaysan binalardan, elektrik direklerinden ve ağaçlardan uzak, açık bir alana geç.",
                "Araçtaysan güvenli bir yerde dur; köprü, üst geçit ve tünel altında durma. Sarsıntı bitene kadar araçta kal.",
            ),
        ),
        EmergencySection(
            "🧭", "Deprem sonrası",
            listOf(
                "Önce kendini, sonra çevrendekileri kontrol et.",
                "Gaz kokusu varsa: gaz vanasını kapat, kapı ve pencereleri aç, binadan hemen çık. Kibrit, çakmak yakma; düğme, priz ve şaltere dokunma. 187'yi ya da 112'yi dışarıdan ara.",
                "Gaz kokusu yoksa: ocağı, gaz ve su vanasını, elektrik şalterini kapat.",
                "Hasarlı binaya girme; artçı sarsıntılara hazırlıklı ol.",
                "Telefonu kısa tut, mümkünse mesaj gönder: hatlar kurtarma için gerekli.",
                "Toplanma alanına git ve yetkililerin duyurularını dinle.",
            ),
        ),
        EmergencySection(
            "🧱", "Enkaz altında kalırsan",
            listOf(
                "Paniğe kapılma, gereksiz hareket etme; tozu solumamak için ağzını ve burnunu bir bezle kapat.",
                "Kibrit ya da çakmak yakma (gaz kaçağı olabilir).",
                "Borulara ya da duvara vurarak, varsa düdük çalarak sesini duyur.",
                "Bağırmayı son çare olarak kullan: gücünü ve havanı korur.",
            ),
        ),
        EmergencySection(
            "👃", "Gaz kokusu",
            listOf(
                "Gaz vanasını kapat, kapı ve pencereleri aç, herkesi alıp binadan hemen çık.",
                "Kibrit, çakmak, sigara yakma. Işık düğmesine, prize, elektrik şalterine, zile ve asansöre dokunma: küçük bir kıvılcım patlatabilir.",
                "Telefonu içeride kullanma. Dışarı çıkınca 187'yi (doğal gaz acil) ya da 112'yi ara.",
                "Yetkililer güvenli diyene kadar içeri girme.",
            ),
        ),
        EmergencySection(
            "🫁", "Karbonmonoksit (soba, şofben, kombi, mangal)",
            listOf(
                "Rengi ve kokusu yoktur. Belirtileri: baş ağrısı, baş dönmesi, mide bulantısı, halsizlik, uyku hâli. Evde birkaç kişide birden başlarsa bundan şüphelen.",
                "Kapı ve pencereleri aç, herkesi hemen temiz havaya çıkar ve 112'yi ara. İyi hissetsen de sağlık ekibine görün.",
                "Baygın birini almaya girerken kendini tehlikeye atma: giremiyorsan dışarıda kal, 112'ye içeride kimin kaldığını söyle.",
                "Solumuyorsa temiz havada kalp masajına başla.",
                "Önlem: bacayı ve cihazları her yıl kontrol ettir, havalandırma deliğini kapatma, yatmadan önce sobaya yakıt atma, lodoslu havada soba yakma. Mangalı, jeneratörü ve çalışan aracı kapalı yerde kullanma. Karbonmonoksit alarmı tak.",
            ),
        ),
        EmergencySection(
            "🩹", "İlk yardım – temel adımlar",
            listOf(
                "Önce kendi güvenliğini sağla, sonra yaralıya yaklaş. 112'yi ara.",
                "Bilinci ve solunumu kontrol et: seslen, omzuna hafifçe dokun; 10 saniye göğsün inip kalktığına bak.",
                "Bilinci kapalı ama soluyorsa: yan yatır (koma pozisyonu), yanından ayrılma.",
                "Solumuyorsa: 112'yi ara ve göğüs kemiğinin ortasına 30 bası yap (yetişkinde 5–6 cm derinlik, dakikada 100–120 hız); yardım gelene kadar sürdür.",
                "Yaralıyı, hayati tehlike (yangın, çökme) yoksa yerinden oynatma.",
            ),
        ),
        EmergencySection(
            "🩸", "Kanama",
            listOf(
                "Temiz bir bezle yaranın üzerine doğrudan ve sürekli bastır.",
                "Bez kanla dolarsa kaldırma; üzerine yenisini koyup bastırmaya devam et.",
                "Kırık yoksa kanayan kolu ya da bacağı kalp seviyesinin üstüne kaldır.",
                "Yaraya saplanmış cismi çıkarma; etrafını destekleyerek sabitle.",
            ),
        ),
        EmergencySection(
            "🔥", "Yanık",
            listOf(
                "Yanan yeri hemen serin (buz gibi değil) akan suyun altında tut: en az 10, mümkünse 20 dakika.",
                "Buz, diş macunu, yoğurt ya da yağ sürme.",
                "Su toplamış kabarcıkları patlatma; deriye yapışan giysiyi çekme.",
                "Yüzük, saat gibi sıkan eşyaları şişmeden çıkar; yanığı temiz bir bezle gevşekçe ört.",
            ),
        ),
        EmergencySection(
            "🦴", "Kırık ve burkulma",
            listOf(
                "Kırık şüphesi olan yeri hareket ettirme, düzeltmeye çalışma.",
                "Bulunduğu şekilde, iki yanındaki eklemleri de içine alacak biçimde sabitle (karton, tahta, sargı).",
                "Açık yarada önce kanamayı durdur, yarayı temiz bezle ört.",
            ),
        ),
        EmergencySection(
            "😮", "Boğulma (yabancı cisim)",
            listOf(
                "Kişi öksürebiliyorsa öksürmesini destekle, sırtına vurma.",
                "Öksüremiyor, konuşamıyorsa: öne eğ, kürek kemiklerinin arasına elinin topuğuyla 5 kez vur.",
                "Çıkmazsa arkasına geç, yumruğunu göbeğin biraz üstüne koy ve içeri-yukarı doğru 5 kez çek (Heimlich); ikisini sırayla tekrarla.",
                "Bilinci kaybolursa 112'yi ara ve göğüs basısına başla.",
            ),
        ),
        EmergencySection(
            "💧", "İçme suyu güvenliği",
            listOf(
                "Şüpheli suyu içmeden önce kaynat: kaynamaya başladıktan sonra en az 1 dakika kaynat, kapalı kapta soğut.",
                "Bulanık suyu önce temiz bir bezden süz ya da bekletip tortusunu çöktür.",
                "Kaynatamıyorsan: etiketinde %5–9 sodyum hipoklorit yazan, kokusuz ve katkısız çamaşır suyundan litre başına 2 damla ekle (su bulanık ya da çok soğuksa 4 damla), karıştır, en az 30 dakika beklet.",
                "Etikette oran yazmıyorsa ya da ürün parfümlü, renkli, koyu kıvamlı ya da deterjanlıysa içme suyuna katma. Çamaşır suyunu başka temizlik ürünüyle karıştırma.",
                "Bu yollar mikropları azaltır; yakıt, ilaç, ağır metal gibi kimyasalları temizlemez. Öyle bir şüphe varsa suyu içme.",
                "Kapalı, açılmamış ambalajlı su en güvenlisidir.",
            ),
        ),
        EmergencySection(
            "🎒", "Afet ve acil durum çantası",
            listOf(
                "Su ve bozulmayan yiyecek (birkaç günlük).",
                "El feneri, yedek pil, düdük, powerbank.",
                "İlk yardım malzemesi ve düzenli kullanılan ilaçlar.",
                "Kimlik, tapu, sigorta gibi belgelerin fotokopileri ve bir miktar nakit.",
                "Battaniye ya da termal örtü, yedek kıyafet, hijyen malzemeleri.",
                "Çantayı kolay ulaşılan bir yerde tut; içindekileri yılda bir kontrol et.",
            ),
        ),
    )
}
