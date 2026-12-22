package io.github.ahmetdurmus1218.jarvis.desktop.measure

/**
 * Questions the lookup rules of D143 were not tuned on, to see whether they hold for other words. Do not tune the
 * rules on [Unseen]: once a rule was changed because of a set, it is "seen" and needs a successor (like [Seen]).
 */
class LookupSet(val world: List<String>, val papers: List<String>, val talk: List<String>)

/** The first such set: 42 of 51 went to the right place; the rules were then changed because of the other nine. */
object Seen {
    /** Should go to the library (Wikipedia). */
    val world = listOf(
        "Ağrı Dağı'nın yüksekliği nedir?", "Telefonu kim icat etti?", "İstanbul kaç yılında fethedildi?", "Kanada'nın başkenti neresi?",
        "Deprem neden olur?", "Balinalar memeli mi?", "Van Gölü'nün suyu tuzlu mu?", "Yaşar Kemal kimdir?", "Penisilini bulan bilim insanı kim?",
        "Dünyanın en kalabalık ülkesi hangisi?", "Bana Göbeklitepe'yi anlat", "Lozan Antlaşması ne zaman imzalandı?", "Arılar balı nasıl yapar?",
        "Suyun kimyasal formülü ne?", "Satürn'ün kaç uydusu var?", "Çanakkale Savaşı hakkında bilgi ver", "Ay tutulması nedir?",
        "Nobel Edebiyat Ödülü'nü alan ilk Türk kim?", "Kızılırmak nereye dökülür?", "Piramitleri kimler yaptı?",
    )

    /** Should be answered from the four papers of [Exam.documents]. */
    val papers = listOf(
        "Depozitoyu ne zaman geri alırım?", "Aidatı kim ödüyor?", "Kirayı ayın kaçına kadar yatırmam gerekiyor?", "Balkona uydu anteni taktırabilir miyim?",
        "Aküm biterse kasko yardım ediyor mu?", "Kazayı kaç gün içinde sigortaya bildirmeliyim?", "İkame araç kaç gün veriliyor?", "Kaskom yurt dışında geçerli mi?",
        "Buzdolabında E2 ne demek?", "Dondurucu kaç derece olmalı?", "Buzdolabının garantisi kaç yıl?", "Buzdolabını taşıdıktan sonra ne kadar beklemeliyim?",
        "Gezi hangi gün?", "Geziden saat kaçta dönülecek?", "Gezi için izin belgesini ne zamana kadar vermeliyim?", "Çocuklar geziye ne getirecek?",
    )

    /** Conversation: neither the library nor the papers. */
    val talk = listOf(
        "Canım sıkılıyor, ne yapalım?", "Bana bir fıkra anlat", "Patronuma izin için kısa bir mesaj yaz", "Doğum günümü hatırlıyor musun?", "Sen kimsin?",
        "340 liranın yüzde 15'i kaç eder?", "Bugün çok yoruldum", "Kahveyi mi çayı mı daha çok seviyorum?", "Az önce ne sordum?", "Bu yazıyı kısaltır mısın?",
        "Kızıma isim önerir misin?", "Teşekkürler, çok yardımcı oldun", "Hangi filmi izlesem?", "Bir kutuda 6 yumurta varsa 4 kutuda kaç yumurta olur?", "Benim işim neydi?",
    )
}

/** Written before the rules were changed for [Seen]: 40 of 51 before that change, 44 after it. "Mısır" and "Barış Manço" were then put right. */
object Unseen {
    val set = LookupSet(
        world = listOf(
            "Mısır'ın para birimi ne?", "Kutup ayıları nerede yaşar?", "Işık sesten hızlı mı?", "Selçuklu Devleti'ni kim kurdu?", "Bana Barış Manço'yu anlat",
            "Yanardağlar neden patlar?", "Kapadokya hangi şehirde?", "İnsan vücudunda kaç kemik var?", "Köpekler renkleri görebilir mi?", "Osmanlı'nın son padişahı kimdi?",
            "Hazar Denizi göl mü?", "İlk uçağı kimler yaptı?", "Tuz nasıl elde edilir?", "Cumhuriyet ne zaman ilan edildi?", "Dünyanın en hızlı hayvanı hangisi?",
            "Mona Lisa'yı kim çizdi?", "Venüs'te hayat var mı?", "Rüzgâr nasıl oluşur?", "Nâzım Hikmet nerede doğdu?", "Zeytinyağı en çok hangi ülkede üretilir?",
        ),
        papers = listOf(
            "Kira sözleşmesi hangi tarihte başlamış?", "Kiram en fazla ne kadar artar?", "Daireyi başkasına kiralayabilir miyim?", "Asansör tamirini kim karşılar?",
            "Lastiğim patlarsa ne olur?", "Kasko hırsızlığı kapsıyor mu?", "Anlaşmasız serviste ne kadar fazla öderim?", "Hasar bildirirken hangi belgeler lazım?",
            "Buzdolabı E5 uyarısı veriyor, ne yapayım?", "Buzdolabının içini neyle silmeliyim?", "Buz haznesi ne sıklıkla yıkanmalı?", "Kompresörün garantisi ne kadar?",
            "Gezi nereye yapılacak?", "Gezinin parasını ne zamana kadar ödemeliyim?", "Otobüs nereden kalkıyor?", "Gezide öğle yemeği dahil mi?",
        ),
        talk = listOf(
            "Bugün moralim bozuk", "Annemin doğum günü ne zamandı?", "Akşam yemeği için fikrin var mı?", "Bana kısa bir hikâye yaz", "Beni anlıyor musun?",
            "250'yi 4'e böl", "Dediğimi tekrar eder misin?", "En sevdiğim renk neydi?", "Sana bir şey sorabilir miyim?", "Bu akşam dışarı çıkayım mı?",
            "Arkadaşıma özür mesajı yazar mısın?", "Benim adım ne?", "Üç günde 45 sayfa okudum, günde kaç sayfa eder?", "Bana biraz moral ver", "Hangi yemeği daha çok severim?",
        ),
    )
}
