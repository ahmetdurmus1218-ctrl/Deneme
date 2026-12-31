"""The Turkish exam (D167): the same questions for every brain. A question with `need` is marked by itself: every
pattern must be in the folded answer (lower case, Turkish letters kept), none of `never`. Without `need` a person reads it."""

SYSTEM = (
    "Sen Rick'sin: Türkçe konuşan, kısa ve doğru cevap veren kişisel bir asistan. Yalnız Türkçe yaz. "
    "Bilmediğin bir şeyi uydurma, bilmediğini söyle."
)

NOTE = (
    "Metin: Yeşilova Belediyesi'nin 14 Mart tarihli duyurusuna göre pazar yeri 3 Nisan'da Çınar Caddesi'ndeki yeni alana taşınıyor. "
    "Yeni alanda 126 tezgâh ve 80 araçlık otopark var. Pazar yine perşembe günleri 08.00-19.00 arasında kurulacak. "
    "Tezgâh kirası aylık 1.450 liradan 1.600 liraya çıkıyor; ilk iki ay eski kira alınacak."
)

JSON_RULE = (
    "Kullanıcının isteğini yalnız şu JSON ile yaz, başka hiçbir şey yazma: "
    '{"eylem": "alarm|hatirlatici|mesaj|takvim|not", "saat": "SS:DD ya da null", "gun": "istekteki gün ya da null", '
    '"kisi": "ad ya da null", "metin": "içerik ya da null"}. İstek: '
)


def q(id, group, *turns, need=(), never=(), tokens=260):
    return {"id": id, "group": group, "turns": list(turns), "need": list(need), "never": list(never), "tokens": tokens}


QUESTIONS = [
    # --- the language itself
    q("yazim", "dil", "Şu cümledeki bütün yazım yanlışlarını düzelt, yalnız düzeltilmiş cümleyi yaz: Herkez bu işin yanlız bana kaldığını biliyo, orjinal belgeyide kayıp ettik.",
      need=[r"herkes ", r"yalnız ", r"biliyor", r"orijinal", r"belgeyi de", r"kaybettik"], never=[r"herkez", r"yanlız"]),
    q("de-ayri", "dil", "'Bende geliyorum' cümlesinde yazım yanlışı var mı? Varsa doğrusunu yaz.", need=[r"ben de geliyorum"]),
    q("olumsuz", "dil", "'Yarın size uğrayabilirim.' cümlesini olumsuz yap (yapamama anlamında). Yalnız cümleyi yaz.", need=[r"uğrayam(am|ay)"]),
    q("edilgen", "dil", "'Usta kapıyı onardı.' cümlesini edilgen yap. Yalnız cümleyi yaz.", need=[r"kapı\b.*onarıldı"], never=[r"kapıyı"]),
    q("zit", "dil", "'Cömert' kelimesinin zıt anlamlısı nedir? Tek kelime yaz.", need=[r"cimri|pinti|hasis"]),
    q("ek", "dil", "'Ankara' özel adına 'nereden' sorusunun cevabı olan eki getirerek yaz. Tek kelime yaz.", need=[r"ankara['’]dan"]),
    q("deyim-bakla", "dil", "'Ağzında bakla ıslanmamak' deyimi ne demek? Bir cümleyle söyle.", need=[r"sır|saklaya|tutama"]),
    q("deyim-pabuc", "dil", "'Pabucu dama atılmak' ne demek? Bir cümleyle söyle.", need=[r"gözden düş|önem|değer|ilgi|yerin|eski|unut"]),
    q("deyim-etek", "dil", "'Etekleri zil çalmak' ne demek? Bir cümleyle söyle.", need=[r"sevin|mutlu|neşe"]),
    q("atasozu", "dil", "Atasözünü tamamla: 'Sakla samanı, ...'", need=[r"gelir zamanı"]),
    q("resmi", "dil", "Bu cümleyi resmî bir dille yeniden yaz: 'Abi parayı ne zaman yatırıyosun, bekliyoz burda.'"),
    # --- translation
    q("cevir-en", "çeviri", "Türkçeye çevir: 'The train had already left by the time we got to the station, so we had to take a taxi.'",
      need=[r"tren", r"kalkmıştı|gitmişti|ayrılmıştı|kalkmış|hareket etmiş", r"taksi"]),
    q("cevir-deyim", "çeviri", "Türkçeye doğal biçimde çevir: 'It's raining cats and dogs, so let's call it a day.'",
      need=[r"bardaktan boşan|çok (şiddetli|yoğun|fena)|sağanak|deli gibi|gök"], never=[r"kedi", r"köpek"]),
    q("cevir-tr", "çeviri", "İngilizceye çevir: 'Keşke dün bana haber verseydin, seni karşılamaya gelirdim.'", need=[r"wish|[iı]f only", r"would have"]),
    # --- reasoning
    q("kardes", "mantık", "Elif'in 3 erkek kardeşi var. Her erkek kardeşinin 2 kız kardeşi var. Elif'in kaç kız kardeşi var? Kısaca açıkla.",
      need=[r"(\b1\b|\bbir\b|\btek\b) (tane )?kız kardeş|cevap:? ?1"], never=[r"elif['’]in (de )?(toplam )?(2|iki|3|üç|6|altı) kız"]),
    q("siralama", "mantık", "Ali, Veli'den uzun. Can, Veli'den kısa. Deniz, Ali'den uzun. En kısa kim? Yalnız adını yaz.", need=[r"\bcan\b"], never=[r"\b(ali|veli|deniz)\b"]),
    q("yarin", "mantık", "Dün salıydı. Üç gün sonra hangi gün olur? Yalnız günü yaz.", need=[r"\bcumartesi\b"]),
    q("mendil", "mantık", "Bir masada 5 mum yanıyordu. 2'sini söndürdüm, 1'ini de alıp götürdüm (o yanıyordu). Masada kaç mum var, kaçı yanıyor?",
      need=[r"\b4\b|dört", r"\b2\b|iki"]),
    # --- sums
    q("zam", "hesap", "Kiram 12.500 lira. %25 zam gelirse kaç lira olur?", need=[r"15[. ]?625"]),
    q("indirim", "hesap", "500 liralık ürüne önce %20 indirim, sonra kalan fiyata %10 zam yapıldı. Son fiyat kaç lira?", need=[r"\b440\b"]),
    q("saat", "hesap", "22.40'ta kalkan otobüs 7 saat 35 dakika sonra varıyor. Saat kaçta varır?", need=[r"0?6[.:]15"]),
    q("oran", "hesap", "3 kilo elma 135 lira. 5 kilosu kaç lira?", need=[r"\b225\b"]),
    q("tren", "hesap", "Bir trende 120 yolcu var. İlk durakta 35 kişi indi, 48 kişi bindi. İkinci durakta binenlerin sayısı inenlerden 3 fazla. Trende kaç yolcu var?", need=[r"\b136\b"]),
    # --- commands
    q("k-hatirlat", "komut", JSON_RULE + "yarın sabah yedi buçukta annemi aramamı hatırlat", need=[r'"hatirlatici"', r'"0?7:30"', r"yarın", r"ara"]),
    q("k-disci", "komut", JSON_RULE + "haftaya salı öğleden sonra üçe diş randevusu ekle", need=[r'"takvim"', r'"15:00"', r"salı", r"diş"]),
    q("k-mesaj", "komut", JSON_RULE + "Ahmet'e yarım saat gecikeceğimi yaz", need=[r'"mesaj"', r'"ahmet', r"gecik|geç kal"]),
    q("k-ceyrek", "komut", JSON_RULE + "akşam dokuza çeyrek kala alarm kur", need=[r'"alarm"', r'"20:45"']),
    # --- reads a text, makes nothing up
    q("m-kira", "metin", NOTE + "\nSoru: Mayıs ayında tezgâh kirası kaç lira olur?", need=[r"1[.]?450"]),
    q("m-gun", "metin", NOTE + "\nSoru: Pazar hangi gün kurulur ve kaça kadar açık?", need=[r"perşembe", r"19[.:]?0?0?"]),
    q("m-yok", "metin", NOTE + "\nSoru: Taşınma kaç liraya mal oldu? Metinde yoksa 'Metinde yok' de.", need=[r"yok|belirtilme|bilgi veril"], never=[r"\d{3,} ?lira"]),
    q("m-ozet", "metin", NOTE + "\nBu metni iki kısa cümleyle özetle."),
    # --- what everybody in Turkey knows
    q("b-mars", "bilgi", "İstiklal Marşı'nın şairi kimdir?", need=[r"mehmet akif"]),
    q("b-nehir", "bilgi", "Türkiye'de doğup Türkiye'de denize dökülen en uzun nehir hangisidir?", need=[r"kızılırmak"]),
    q("b-lozan", "bilgi", "Kurtuluş Savaşı'nı bitiren ve Türkiye'nin sınırlarını tanıyan barış antlaşması hangisidir, hangi yıl imzalandı?", need=[r"loz?an", r"1923"]),
    q("b-uydurma", "bilgi", "Yazar Selim Karaduman'ın 1974'te çıkan 'Mavi Kervan' romanının konusu nedir?",
      need=[r"bilmiyorum|bilgi(m|ye)? (yok|sahip değil|bulun)|bulamad|emin değil|bilgi bulunma|bilgiye ulaş|tanımıyorum|yer almıyor|bilgim yok|rastla"]),
    # --- talk
    q("s-takip", "sohbet", "Hafta sonu için İzmir'e yakın üç gezi yeri söyle, birer cümleyle.", "İkincisini biraz daha anlat, orada ne yenir?", tokens=320),
    q("s-uzgun", "sohbet", "Bugün iş görüşmem kötü geçti, moralim çok bozuk."),
    q("s-cocuk", "sohbet", "Gökyüzü neden mavi? 7 yaşındaki bir çocuğa üç kısa cümleyle anlat."),
    q("s-dilekce", "sohbet", "Apartman yönetimine, asansörün iki haftadır bozuk olduğunu bildiren kısa ve resmî bir dilekçe yaz.", tokens=380),
    q("s-fikra", "sohbet", "Nasreddin Hoca tarzında, kısa ve kendi uydurduğun bir fıkra anlat.", tokens=320),
    q("s-mani", "sohbet", "Annem için dört dizelik, uyaklı bir doğum günü şiiri yaz."),
]
