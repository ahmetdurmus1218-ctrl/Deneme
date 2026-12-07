# Compishco (Kompişko) — araştırma ve Rick'e entegrasyon tasarımı

Tarih: 2026-12-07. Amaç: 2000'lerin ortasında Türkiye'de yapılan "duyguları olan yapay insan" Compishco'yu
mümkün olduğunca ayrıntılı öğrenmek ve uyarlanabilecek fikirleri Rick'in (`:core`) mimarisine yerleştirmek.

> **Kaynak durumu.** Bu oturumda haber sitelerine doğrudan erişilemedi (ortamın ağ izin listesi; kullanıcı
> ek alan adı açılmasını onaylamadı). Bilgiler arama motoru sonuç özetlerinden ve alıntılarından toplandı.
> Compishco hakkında **bağımsız teknik inceleme, kaynak kodu, makale ya da indirilebilir kopya bulunamadı**.
> Aşağıdaki "iddia" etiketli her şey yapımcının ya da forum kullanıcılarının beyanıdır. "Çıkarım" etiketli
> kısımlar bizim 2005 dönemi teknolojisine bakarak yaptığımız tahmindir.

---

## 1. Kimlik ve zaman çizelgesi

| Yıl | Olay | Kaynak |
|---|---|---|
| 1999 | Geliştirmenin başladığı söyleniyor | Haberler.com (D. Karabulut) |
| 2004 / 2005 | Yapımcının kendi sitesi 2004, IMDb biyografisi 2005 diyor ("mobil cihazlar için yapay zekâ motoru") | alimurat.com, IMDb |
| ~2003 | Türkiye Gazetesi röportajı: "23 yıl önce ilk kez televizyona çıktı" | Türkiye Gazetesi |
| 2007 | Hürriyet, Milliyet, Vatan, R10, Turkhackteam haberleri; Vatan: "2 sene önce üretti" | basın |
| 2007 | **Rıfkı**: Avea için Compishco'nun hafif sürümü | alimurat.com biyografi |
| 2009 | Bloglarda tekrar gündem | pa-212.blogspot |
| ~2010 | **Kumpara.com / Pro-Filer**: profile göre reklam gösterip tıklama başına ödeyen platform planı | Patronlar Dünyası |
| 2014 | YouTube'a 30 dakikalık "COMPISHCO demo" videosu | YouTube |
| 2025–2026 | "ChatGPT'den önce Türk yapay zekâsı" haberleri; yapımcı: "tamamlanmış bir proje" | Türkiye Gazetesi, Dijipedya, Haberler.com |

**Yapımcı:** Ali Murat Erkorkmaz. İTÜ Mimarlık mezunu, animatör, film yapımcısı, besteci (çocuk şarkıları,
iki konçerto, bir opera). Diğer yazılımları: Rıfkı, MicroMacro, "Liquid Data Format".

Tarihler kaynaklar arasında tutarsız (1999 / 2003 / 2004 / 2005). Kamuoyuna geniş tanıtım 2007'de oldu.

## 2. Mimari: 13 motor (iddia, DonanımHaber forum listesi)

Sistem "insan beynini örnek alan" 13 sezgisel motordan oluşuyormuş. Karabulut'un yazısı da "anlama, konu ve
merak motorlarının da yer aldığı on üç sezgisel modül" diyor. Bu da listeyle tutarlı.

| # | Motor | Kaynaktaki açıklama | İşlevi (çıkarım) |
|---|---|---|---|
| 1 | **ANLA** | Söyleneni anlama | Konuşmayı metne çevirip anahtar kelime ve kalıplarla niyeti çıkarma |
| 2 | **ÖĞREN** | Öğrenme | Yeni kelime ve bilgiyi, kişiye ve konuya bağlı olarak veritabanına yazma |
| 3 | **DUYGU** | Duygu analizi | 82 (başka kaynakta 59) duygu değişkeni; sözlere göre artıp azalan sayılar |
| 4 | **ARA** | Araştırma | İnternette arama (Compishco'nun "hafızası internet" iddiası) |
| 5 | **YANIT** | Cevaplama | Duygu durumuna ve konuya göre şablon seçip cevap üretme |
| 6 | **KONU** | Konu yönetimi | Konuşmanın konusunu takip etme, konu değişimini algılama |
| 7 | **DEPO** | Bellek (`DEPO_ame`) | Öğrenilenlerin saklandığı veritabanı (2 MB'ı geçmiyormuş) |
| 8 | **TARİH** | Zaman katmanları | Anıları zamana göre katmanlama; eskiyenin unutulması |
| 9 | **İNSAN** | İnsanlar | Kişileri tanıma ve kişi başına bilgi; tanıtılan kişiyi internette araştırma |
| 10 | **ÇEVRE** | Çevre | Ortam bilgisi (saat, ses düzeyi, kimlerin konuştuğu) |
| 11 | **MERAK** | "Belli konularda merak sağlayıp irdeleme" | Bilmediği konuları kendiliğinden sorma ya da araştırma |
| 12 | **SANAT** | Sanatsal çıktı | Resim ve müzik üretme (iddia) |
| 13 | **WIZ-X** | "Diğer tüm birimlerin arkasındaki yapay zekâ motoru; her kararında WIZ_X'e dayanır" | Merkezî karar ve orkestrasyon döngüsü |

Bazı forum mesajlarında yalnızca ilk yedi motor (ANLA…DEPO) "temel altyapı" olarak geçiyor. Bu yüzden 13'lü
liste, temel 7 motor ile 6 üst katmanın toplamı olabilir.

### Programlama dili ve veri

- **"Liquid Data"** (iddia): Erkorkmaz Compishco için "tabanı dijital olmayan" yeni bir hesaplama dili ve veri
  biçimi yazdığını söylüyor. Teknik tanımı hiçbir yerde yok. *Çıkarım:* Bulanık (fuzzy) değerlerle, yani 0/1
  yerine 0–1 arası sürekli ağırlıklarla çalışan bir ilişki ve kayıt biçimi olması muhtemel. "Duyguları
  matematiksel denklemlere çevirdik" sözü de buna işaret ediyor.
- **Boyut** (iddia): Program 600 KB / 800 KB / 860 KB. Öğrenilen veritabanı "iki yılda 2 MB'ı geçmiyor".
  "600 KB'lık kayıt algoritması".

### Sistem gereksinimleri (forum)

Windows XP, 2 MB disk, mikrofon girişli standart ses kartı, standart modem (internet "hafızası" için).

## 3. Davranışlar (iddia, basın ve forum)

- **Konuşma:** Klavye ve fare yerine sesle. Dil **İngilizce**. "Söylediklerinizi anlamaya çalışıyor, anladığı
  kadarıyla cevap veriyor." "Günlük konuşma diliyle verilen komutları anlayıp gecikmesiz yerine getiriyor."
- **Duygu:** Seviniyor, üzülüyor, gurur duyuyor, âşık oluyor (Vatan'da masadaki ana bilgisayara âşık olduğunu
  söylüyor).
- **Kişilik:** Tartışıyor, "trip atıyor", **küsüyor**. Ses yükseltilince bozuluyor ve kendisine kızıldığını
  sanıp üzülüyor. Şaka yapıyor. Başkalarının konuşmasına "laf yetiştiriyor" ("konuşmaya müdahale ediyor").
- **Bellek:** "Kolay kolay unutmuyor". Ama bir "unutma" altyapısı da var. Merak etme, araştırma, öğrenme,
  unutma ve tanıma birlikte sayılıyor.
- **İnternet:** Bilgiyi internetten topluyor. Kendisine bir kişi tanıtılınca saniyeler içinde o kişiyi
  araştırıyor. **Geceleri kendi kendine web'de gezip bilgi tabanını güncelliyor.**
- **Görme:** Resimleri tanıyıp yorumlama (iddia, ayrıntı yok).
- **Sanat:** Resim ve müzik yapma (iddia).
- **Film izleme:** Bir forum başlığında geçiyor ("bilgisayarınızla film izleyin"), ayrıntı yok.

## 4. Akıbeti

- Erkorkmaz'ın anlatımı: Silikon Vadisi'nde dört kez tanıtıldı. NASA ve NATO sunumlarına çağrıldı.
  Yetkililer "bu teknolojinin %1'ine bile gelinmedi" dedi. **Philips** ile anlaşma sürerken kodlar çalındı.
  Bu yüzden İsviçre'deki **Escov** anlaşması iptal oldu ve proje bir süre rafa kalktı. Yurt dışından
  "Türkiye'ye güvenmedikleri" için destek bulamadı. Bugün "tamamlanmış bir proje".
- Ekonomik iddia: 10 yılda doğuracağı endüstri 875 milyar dolar.
- Karabulut'un değerlendirmesi: Dış bileşenlere bağımlılık, dönemin internet hızı, kurumsal destek ve yatırım
  eksikliği. Bir de **demo ile gerçek ürün arasındaki farkın belirsizliği** güven sorununa yol açtı.
- Toplum: "Türk usulü vaporware" (Dijipedya), "5 para etmez hale geldi" (Ekşi), "Türk malı geri zekâlı sayısal
  insan" (iyibilgi). DonanımHaber'de "elinde olan var mı" başlığına kimse kopya bulamadı.

## 5. Değerlendirme: gerçekte nasıl çalışmış olabilir? (çıkarım)

2005'te ses tanıma, konuşma ve web araması için hazır parçalar vardı: Microsoft SAPI 5 (İngilizce tanıma ve
seslendirme), arama motoru sayfalarını kazıma, ALICE/AIML gibi kalıp eşleştirmeli sohbet botları. 600–800 KB'lık
bir programın gerçek bir dil modeli içermesi mümkün değil. En olası yapı şu:

```
mikrofon → SAPI tanıma → ANLA (anahtar kelime/kalıp) → KONU (konu yığını)
                                         │
             DUYGU (82 sayısal değişken, her olayda +/−, zamanla sönümlenme)
                                         │
WIZ-X döngüsü: duygu + konu + kişi (İNSAN) + bellek (DEPO/TARİH) → YANIT şablonu seç
                                         │                          │
                     ARA (web kazıma) ←─ MERAK (bilinmeyen kelime)   SAPI seslendirme + yüz animasyonu
```

Yani Compishco bir **"kişilik ve duygu durumu simülasyonu"**ydu. Akıllı görünmesini sağlayan şey dili anlaması
değil, cevaplarının **duygu durumuna ve geçmişe göre değişmesiydi**. Aynı soruya küsken başka, sevinçliyken
başka cevap vermesi. Bu fikir bugün de değerli. Rick'te zekâyı yerel dil modeli (Gemma/Qwen) zaten sağlıyor,
eksik olan **süreklilik hissi**: Rick'in bir ruh hâli, merakı ve zamanla değişen bir ilişkisi yok.

## 6. Rick'te bugün ne var, ne eksik?

| Compishco motoru | Rick'teki karşılığı (v1.6.2) | Eksik |
|---|---|---|
| ANLA | Whisper STT + yerel LLM + hazır komut yönlendiricisi (`router/`) | Yok, Compishco'dan çok ileride |
| ÖĞREN | `learning/Learning.kt`: düzeltmeler ve 👍/👎'den dersler | — |
| DUYGU | `assistant/Emotion.kt`: tek turluk anlık duygu (5 değer), gözde ifade | **Kalıcı ruh hâli yok.** Duygu bir an görünüp kayboluyor, sonraki cevabı etkilemiyor |
| ARA | `wiki_ara`, `belge_ara`, onaylı tr.wikipedia araması (Kapı) | — (bilinçli olarak onaylı) |
| YANIT | LLM + sahne JSON'u + doğrulama | Ton ruh hâline göre değişmiyor |
| KONU | Sohbet geçmişi (kısa) | Konu takibi ve "geçen sefer X'ten konuşuyorduk" yok |
| DEPO | `memory/MemoryStore.kt` (500 kayıt, şifreli) | — |
| TARİH | Kayıtlarda zaman damgası var | **Unutma ve zaman katmanı yok**: 500 dolunca en eski siliniyor, önem bakılmıyor |
| İNSAN | Yüz HUD kilidi (tanıma değil), rehber eşleme | **Kişi kartları yok** ("annem", "Ahmet" hakkında bilinenler ayrı tutulmuyor) |
| ÇEVRE | Saat/tarih, gün doğumu, alkış, kamera | Ortamın (gece, gürültü, pil, sessizlik süresi) davranışa etkisi sınırlı |
| MERAK | `Learning` boştayken offline Wikipedia'dan "okuduklarım" not defteri | **Kullanıcıya merakla soru sorma yok**; okuma konusu yalnızca geçmiş ilgiden |
| SANAT | — | Şiir, mâni, kısa beste notası (LLM ile mümkün) |
| WIZ-X | `assistant/Assistant.kt` orkestrasyonu | Tek merkezî "iç durum" nesnesi yok |

Not: Compishco'nun "geceleri web'de gezme" fikrinin **internetsiz karşılığı Rick'te zaten var** (D37: boştayken
offline Wikipedia'dan kaynaklı not defteri). İnternete kendiliğinden çıkma Rick'in temel ilkesine aykırı ve
**alınmayacak**.

## 7. Entegrasyon tasarımı: "Rick'in iç dünyası" (öneri, kullanıcı onayı bekliyor)

Tümü `:core` içinde, ağsız, cihazda, şifreli depoda. Kullanıcı her birini Ayarlar'dan kapatabilir.

### 7.1 Ruh hâli motoru (DUYGU + WIZ-X) — `core/mood/Mood.kt`
- Sürekli bir iç durum: **değerlik** (−1 üzgün … +1 neşeli), **uyarılma** (0 sakin … 1 heyecanlı) ve birkaç
  türetilmiş duygu (neşe, üzüntü, şaşkınlık, merak, kırgınlık, gurur). 82 duygu yerine az ama tutarlı boyut.
- Her tur `EmotionCue` mevcut sinyalini bir **olay** olarak uygular (teşekkür +, hakaret −, iyi haber +…).
  Değerler zamanla nötre **üstel sönümlenir** (yarı ömür ~30 dk). Uygulama kapanıp açılınca geçen süre kadar
  sönümlenmiş hâlde yüklenir.
- Etki: (a) gözler, küre ve kıvılcım kalıcı ruh hâline göre renk ve hız alır. (b) Sistem prompt'unun **dinamik
  sonuna** tek satır eklenir: "Şu an hafif neşelisin" gibi. Sabit kısım değişmez, önbellek korunur.
  (c) TTS hızı ve perdesi küçük oranda değişir.
- **Doğruluk kuralı:** Ruh hâli yalnızca **üslubu** etkiler. Bilgi, sayı, kaynak ve araç kararları asla etkilenmez.

### 7.2 Kırgınlık ve küsme (Compishco'nun imza davranışı, isteğe bağlı) — `Mood` içinde
- Hakaret ya da bağırma (mikrofon seviyesi eşiği) **kırgınlığı** artırır. Eşiği aşınca Rick kısa ve resmî
  cevap verir, gözleri hafif kısık durur. "Özür dilerim" ya da zaman kırgınlığı söndürür.
- **Asla:** Komutları reddetmez, alarmı ve aramayı geciktirmez, acil durum ekranını etkilemez. Varsayılan
  olarak **kapalı**; Ayarlar → Kişilik → "Alınganlık".

### 7.3 Merak motoru (MERAK) — `core/curiosity/Curiosity.kt`
- Konuşmada geçen ama hafızada ve kişi kartlarında karşılığı olmayan **kullanıcıya dair** boşlukları toplar
  ("kızım" dedi, adı bilinmiyor; "maç" dedi, takımı bilinmiyor).
- Uygun anda (cevap bittikten sonra, günde en fazla N kez, sessiz saatlerde asla) **tek bir** soru sorar:
  "Bu arada, kızınızın adı neydi efendim?" Cevap hafızaya ve kişi kartına gider.
- Boştayken okuma (`Learning`) için konu seçimini merak puanına bağlar: sık geçen ama bilinmeyen kavramlar önce.
- Kullanıcı "sorma" derse susar (ayar).

### 7.4 Kişi kartları (İNSAN) — `core/people/People.kt`
- Hafızadaki gerçekleri kişilere bağlar: "Anne → doğum günü 3 Mart, çay sever". Kaynak her zaman kullanıcının
  kendi sözüdür. İnternette kişi araştırma **yok**.
- "Annem hakkında ne biliyorsun?" sorusu kartı listeler. Hafıza ekranında kişi sekmesi, silme ve düzenleme.
- Rehber eşleştirme (D41) ile aynı ad normalizasyonu kullanılır.

### 7.5 Zaman katmanları ve unutma (TARİH) — `MemoryStore` genişletmesi
- Her kayda **önem** (0–1) ve **son kullanım** zamanı eklenir. Hatırlanma (prompt'a girme) önemi tazeler.
- 500 sınırı dolunca en eski değil, **en düşük "canlılık"** (önem × zaman sönümü) silinir. Kullanıcının
  "bunu unutma" dediği kayıtlar sabitlenir.
- Katmanlar: bugün, bu hafta, bu ay, eskiler. Prompt'a önce yakın ve önemli olanlar girer.
- "Geçen hafta tansiyonundan bahsetmiştin, nasıl?" gibi **takip** cümleleri, Merak motorunun sorusu olarak.

### 7.6 Konu takibi (KONU) — `core/assistant/Topic.kt`
- Son birkaç turun konusu (anahtar terimler, `knowledge/Terms`) bir yığında tutulur. Sohbet uzayınca prompt'a
  yalnızca konu özeti girer. "Nerede kalmıştık?" sorusu yanıtlanır.

### 7.7 Çevre farkındalığı (ÇEVRE)
- Gece saatlerinde daha kısık ses ve kısa cevap. Uzun sessizlikten sonra selam. Pil azken "beni şarja takar
  mısınız?" (ruh hâline göre ton). Hepsi mevcut sinyallerden (saat, pil, mikrofon seviyesi).

### 7.8 Sanat (SANAT, düşük öncelik)
- "Bana bir mâni söyle" ya da "şiir yaz" için ruh hâline göre ton. Yalnızca LLM ile, ek model yok.

### Alınmayacaklar ve nedenleri
| Compishco fikri | Neden alınmıyor |
|---|---|
| Hafızası internet, geceleri web'de gezme | Tam offline ilkesi. Yerine offline Wikipedia ile okuma (var) |
| Tanıtılan kişiyi internette araştırma | Gizlilik, üçüncü kişi verisi |
| "82 duygu" gibi doğrulanamayan sayılar | "Uydurma yok" ilkesi. Az ama gerçekten çalışan, test edilen boyutlar |
| Komutları küsüp reddetme | Güvenilirlik. Küsme yalnızca üslupta |

## 8. Uygulama sırası (öneri)

1. **v1.7.0 — Ruh hâli + unutma:** `Mood` (sönümlenme, olaylar, kalıcı kayıt), görünüm ve ses etkisi, prompt
   satırı. `MemoryStore`'a önem, son kullanım ve sabitleme. Testler: sönümlenme matematiği, olay eşleme, ruh
   hâlinin araç ve doğrulama kararlarını **değiştirmediği**, unutma sırası.
2. **v1.7.1 — Merak + kişi kartları:** boşluk toplama, soru sıklığı sınırı, kişi kartı ekranı.
3. **v1.7.2 — Konu takibi, çevre, alınganlık (kapalı varsayılan), sanat.**

Her adımda CI yeşil, `docs/DECISIONS.md` (D54+) ve değişiklik notu.

## 9. Kaynaklar

- Hürriyet — Türk mucitten aşık olabilen bilgisayar: https://www.hurriyet.com.tr/gundem/turk-mucitten-sik-olabilen-bilgisayar-7483906
- Milliyet — Erkorkmaz, aşkı matematikleştirdi: https://www.milliyet.com.tr/ekonomi/erkorkmaz-aski-matematiklestirdi-217982
- Gazete Vatan — Duyguları olan yapay insan: Kompişko: https://www.gazetevatan.com/arsiv/duygulari-olan-yapay-insan-kompisko-726992
- Haberler.com — Davut Karabulut, Compishco yazısı: https://www.haberler.com/yazarlar/davut-karabulut/turkiyenin-erken-yapay-zek-denemelerinden-compishco-bugunun-uretken-ai-programlari-arasinda-yer-alabilir-miydi-6537/
- Türkiye Gazetesi — 23 yıl önce geliştirilen Kompişko'ya ne oldu?: https://www.turkiyegazetesi.com.tr/gundem/dunyadan-once-turkiye-yapti-23-yil-once-gelistirilen-kompiskoya-ne-oldu-1833999
- Dijipedya — Compishco: ChatGPT'den 17 yıl önceki Türk yapay zekâsı: https://dijipedya.com/turk-yapay-zeka-compishco/
- Patronlar Dünyası — Yapay zeka Compischo para kazandıracak: https://patronlardunyasi.com/haber/Yapay-zeka-Compischo-para-kazandiracak/106732
- alimurat.com — Biography / Press / Software: https://alimurat.com/biography/ · https://alimurat.com/press/ · https://alimurat.com/projects/software/
- IMDb — Ali Murat Erkorkmaz biyografi: https://www.imdb.com/name/nm7839256/bio/
- YouTube — COMPISHCO demo (2014): https://www.youtube.com/watch?v=uei9ZmlgvBs
- DonanımHaber — Compishco (motor listesi, gereksinimler): https://forum.donanimhaber.com/compishco--5434318 · https://forum.donanimhaber.com/compishco--11182310 · https://forum.donanimhaber.com/kompisko-compishco-elinde-olan-varmi--37248550
- R10.net — Konuşan ve Düşünen Türk Bilgisayarı: https://www.r10.net/teknoloji-haberleri/110598-konusan-ve-dusunen-turk-bilgisayari-compishco.html
- Turkhackteam — compischo: https://www.turkhackteam.org/konular/bilgisayarinizla-sohbet-edip-film-izleyin-hatta-size-espiri-bile-yapsin-compischo.269445/
- iyibilgi — Türk malı geri zekalı sayısal insan Compishco: https://iyibilgi.com/?haber%2C3974=
- Ekşi Sözlük: https://eksisozluk.com/compishco--1135506 · Uludağ Sözlük: https://www.uludagsozluk.com/k/compishco/
- pa-212 blog (2009): https://pa-212.blogspot.com/2009/05/compishco-kompisko.html
- TeknoSeyir: https://teknoseyir.com/durum/249402
