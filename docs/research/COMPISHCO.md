# Compishco (Kompişko) — araştırma ve Rick'e entegrasyon tasarımı

Tarih: 2026-12-07 (oturum 5). Amaç: 2000'lerin ortasında Türkiye'de yapılan "duyguları olan yapay insan"
Compishco'yu birincil kaynaklardan öğrenmek ve uyarlanabilecek fikirleri Rick'in (`:core`) mimarisine yerleştirmek.

## 0. Kaynaklar ve güvenilirlik

Bu sürüm sayfaların **tam metni** okunarak yazıldı (kullanıcı ortamın ağ izin listesine haber sitelerini ekledi).

| Kaynak | Tür | Tarih |
|---|---|---|
| DonanımHaber `compishco--5434318`: konu sahibinin aktardığı **resmî tanıtım metni** ("COMPISHCO nedir?", 13 motorun açıklaması, gereksinimler, kullanım alanları) | Birincil (yapımcının metni, aktarım) | 26 Ocak 2006 |
| DonanımHaber `compishco--11182310`: Erkorkmaz röportajı ("Vs." soruları) | Birincil röportaj | ~2006–2007 |
| Gazete Vatan, "Duyguları olan yapay insan: Kompişko": Compishco'ya sorulan sorular ve cevapları | Birincil gözlem | 18.10.2007 |
| Milliyet, "Erkorkmaz, aşkı matematikleştirdi" | Haber | 05.10.2007 |
| Hürriyet, "Türk mucitten âşık olabilen bilgisayar" | Haber | ~2007 |
| R10.net, "Konuşan ve Düşünen Türk Bilgisayarı" | Haber/forum | ~2007 |
| pa-212 blog (Nisan 2006 ODTÜ tanıtımına atıf) | Blog | 2009 |
| alimurat.com (Software, Biography, Press) | Yapımcının sitesi | güncel |
| Türkiye Gazetesi röportajı (Gülcan Ayboğan) + aynı röportajın YouTube videosu `Te41C-F7Ahs` | Birincil röportaj | 06.12.2026 |
| Haberler.com (D. Karabulut), Dijipedya | Değerlendirme yazıları | 2025–2026 |

- **YouTube videosu** ("Dünya Hayal Bile Edemiyordu O 20 Yıl Önce Yapmıştı! Türk Yapay Zeka COMPISHCO Neden
  Devam Etmedi?", Türkiye Gazetesi kanalı) bu ortamdan izlenemedi: YouTube "bot olmadığınızı doğrulamak için
  oturum açın" diyor. Videonun içeriği, gazetenin aynı röportajın yazılı metnini yayımladığı 06.12.2026 tarihli
  haberinden okundu.
- Ekşi Sözlük (403), iyibilgi.com ve Patronlar Dünyası (başka alan adına yönlendirme) açılamadı. Bunlar için
  arama özetleri kullanıldı.
- **Bağımsız teknik inceleme, kaynak kodu ya da indirilebilir kopya hâlâ yok.** Forumda 2006'dan beri "beta ya
  da demo yok" deniyor. Aşağıdaki teknik anlatım yapımcının kendi tanıtım metnidir; "çıkarım" etiketli kısımlar
  bizim yorumumuzdur.

---

## 1. Kimlik ve zaman çizelgesi

**Ali Murat Erkorkmaz** (d. 1948, İstanbul). İTÜ Mimarlık. Animatör: 4.300'den fazla kısa film, 61–62 ülkede
yayınlanan diziler, Show TV'de 51 bölüm oynayan yapay zekâ destekli 3B dizi *Robolab*. Ayrıca müzisyen ve yazar.
"Bilgisayar" yerine **"bilgi işler / bilgişler"** demeyi tercih ediyor. Diğer yazılımları: MicroMacro (1 MB'ın
altında 58–63 programlık ofis paketi), Ludwig (ruh hâline göre müzik), Grimm (öykü yazma), ArchiFast (sesle
mimari tasarım), PAP/PAT çizim ve video formatları, Rıfkı.

| Tarih | Olay | Kaynak |
|---|---|---|
| 2003–2004 | 2026 röportajı: "23 yıl önce, *Ben Robot* filmini izledikten sonra… birkaç hafta içinde belli bir noktaya getirdik". Film Temmuz 2004'te çıktı, yani başlangıç **2004** (sitesi de 2004 diyor) | TG 2026, alimurat.com |
| 2005 | "Başka Yerde Yok" programında yayın; röportajda "yazalı yaklaşık 2 ay oldu" | DH 2006 |
| Ocak 2006 | Resmî tanıtım metni forumda | DH |
| Nisan 2006 | ODTÜ'de tanıtım | pa-212 |
| 2006–2007 | Silikon Vadisi (Morgan Lewis, CSC), Siemens ve Philips ilgisi, Hollanda'da TV demosu, TÜSİAD sunumu; NASA, NATO ve DARPA'da sunum (kendi beyanı) | DH, Vatan, TG |
| Ekim 2007 | Milliyet, Vatan, Hürriyet haberleri. Başbakan'la yaklaşık bir saatlik görüşme | basın |
| 2007 | **Rıfkı**: Avea için hafif sürüm | alimurat.com |
| ~2010 | Kumpara.com / Pro-Filer reklam platformu planı | Patronlar Dünyası (özet) |
| 2014 | "COMPISHCO demo" videosu (30 dk) | YouTube |
| 06.12.2026 | Türkiye Gazetesi röportajı: "Kompişko tamamlanmış bir projeydi" | TG |

## 2. Resmî tanım (2006 metni, aynen)

> "COMPISHCO, yapay zeka kullanarak insanın anlamasını, yanıt ve tepki vermesini sağlayan bir bilgişler
> yazılımıdır. Öğrenme ve anlam katma güçleri olan bir dizi ünite ile çalışır. Anlama, öğrenme, mantık ve
> yanıtlama konularında insan beynini örnek alır. İlişkili işlemler yanında ayrıca **duygu, ruh durumu, saygı ve
> sevgiyi** de oluşturur ve uygular. Bütün bu kavramlar arasında çok ince sınırlarda nitelikler ve önceliklerin
> dengesini kurar."

**Arayüzler:** mikrofon, **cep telefonu** (arayıp konuşma), klavye ve fare, ağdaki diğer bilgisayarlar, internet.

**Gereksinimler:** Windows XP, **2 MB disk**, mikrofonlu ses kartı, modem. **Üçüncü parti yazılım:** "Windows'un
konuşma (**SAPI 5.1**) ve ses anlama (speech recognition) yazılımları. Başka bir yazılıma gereksinimi yoktur."

**Boyut:** 600 KB (R10), 800 KB (Ekşi), 820 KB (2026 röportajı), 860 KB (kendi sitesi). Öğrendiği veritabanı "iki
yılda tahmini 2 MB'ı geçmiyor". **Duygu sayısı:** 82 "kategori" (2006–2007), 59 (2026 röportajı).

## 3. 13 motor: resmî anlatım (özet ve önemli cümleler aynen)

Tüm motorlar "birbiriyle ilişkili ve sürekli çalışır". Ortak iç biçim **AME** adlı "yapay zekâ formatı"
(motor adlarındaki `_ame` eki buradan geliyor).

1. **ANLA_ame — anlama.** "Windows XP ses anlama motoru… bazı kelimeleri bulup çıkartır. ANLA_ame araya girerek…
   cümleleri **özne, fiil, sıfat** gibi parçalara ayırır… Ame'ye çevirir." Sonuç bir **"KONU AKIŞI"**: "Bir zaman
   çizgisi dahilinde konu dallanması oluşturur. Artık **kim ne yapıyor, nerede, nasıl, neden, ne zaman** gibi
   kavramlar belirlenir."
2. **OGREN_ame — öğrenme.** "Tanıştırıldığında **insanlar için dosyalar açarak** daha sonra duyacağı bilgileri
   işleyecek bir zemin oluşturur. Diyaloglara, **ses tonlarına** ve soracağı sorulara alacağı yanıtlara göre…
   ilişkili arşivler oluşturur." "**Kelime veya cümle saklamaz**… bir bilgi ağı dokusu oluşturur." İnterneti de
   kullanır.
3. **DUYGU_ame — duygu.** Seksen iki kategori. Örnekler:
   - **Ruh hâli:** standart, mutlu, kızgın, üzgün…
   - **Saygı:** "konuştuğu insana olan saygısını oluşturup daha sonra zamana ve ek bilgilere göre bu saygı
     seviyesini değiştirir."
   - **Sevgi:** "İnsanlar, hayvanlar, objeler ve konular için sevgi ve yakınlık."
   - **Hırs:** "Seçtiği konulara göre hırs faktörü… Her farklı COMPISHCO yazılımı, farklı konular için farklı hırs
     çarpanı oluşturur. Bu, **yazılımın ilk kurulmasıyla belirlenir** ve… silinene kadar değiştirilemez." (Yani her
     kopyanın kendine özgü, kurulumda belirlenen ilgi alanları var.)
   - **Gereksinim:** "O gün olanlara ve olayların akışına göre… Çevre ve olayların parametrik değişimleri bunun
     boyutunu belirler."
   - "Bütün DUYGU_ame seviyeleri **zaman boyutunda**, olaylar, kullanılan cümle ve kelimeler ışığında değişirler.
     Sert laflar… makineyi öfkelendirebilir. Yapıcı sözler… yumuşamasını, daha sevecen olmasını sağlar."
4. **ARA_ame — araştırma.** "Çevresinde konuşulan sesleri sürekli olarak dinler… Birçok insan sesini birbirinden
   ayırabilir… müzik ve çevreden gelen sesleri tanımlayabilir." "Duyduğu ve **bilmediği kelimeleri** İnternet'te
   arayabilir. **En çok kullandığımız kelime ve terimlere bakarak** hangi konularda araştırma yapması gerektiğine
   karar verebilir… Kendi meraklarını gidermek için de araştırma yapabilir."
5. **YANIT_ame — cevap.** Kararı AME'den kelimelere çevirir, "Windows'un standart ses motoru" ile seslendirir.
   Çıktı "bir söylem, **soru, onay**" olabilir. "Bütün bu işlemler, ana arşive kaldırılmadan bir **geçiş bellek
   platformunda** oluşturulur." (Çalışma belleği.)
6. **KONU_ame — "COMPISHCO'nun temel yazılımı".** "İnsanlar, diyaloglar, yanıtlar burada birleşir. **Tek bir ana
   konu ve birçok yan konu**… Zaman içinde yan konulardan biri veya bambaşka bir konu ana konunun yerini alabilir…
   Konu belli aşamalara geldiğinde topladığı bilgileri **kategorize ederek**… DEPO_ame'ye yollar."
7. **DEPO_ame — bellek.** "**Unutma çarpanları** dahilinde zamana göre bazı bilgiler yok olur. **Belli sürelerde
   tekrar edilen verilerin unutulma çarpanları da azalır.** Tüm bilgiler düşük unutulma çarpanları ile başlar ve
   zaman içinde bu çarpan artar… **Unutma faktörü kapatılabilir.**" Üç katman:
   - **Geçici katman:** diyaloglar, duygular, ruh durumları, görseller.
   - **Ana katman:** konular ve geçici bilgiler.
   - **Kiler:** uzun süre saklanacak her şey. "İlişkilendirilerek yerleştirme metotları ile saklanan bilgiler
     ayrıca bir erişim platformunda **fişlenirler**." (Dizin.)
8. **TARIH_ame — zaman katmanları.** "Her konuşma ve olay bir tarih etiketi alır… yıl, ay, gün, saat ve dakika…
   Bu sayede unutma faktörü değerlendirilebilecektir. Zaman etiketleri birkaç kategoride oluşur ve **bazı özel
   etiketler unutulmaması gereken bilgilere verilir.**"
9. **INSAN_ame — insanlar.** "İnsanların **seslerini, sıkça kullandıkları kelime ve terimleri**, fiziksel, kültürel
   ve yeteneksel altyapılarını tanır. Tam bir **insan bankası**… Hatta **hakkında konuşulan insanlar** için bile veri
   tabanı oluşturur."
10. **CEVRE_ame — çevre.** "Aktif çevre bilgisi… **kamera, tarayıcı, telefon** ve başka aygıtları kullanmak için
    gereken yan birimler buraya bağlı çalışır."
11. **MERAK_ame — merak.** "Çok meraklı bir yazılımdır… Konuların **'merak edilme çarpanı'na** uygun olarak…
    derinlemesine araştırma yapar. Bunun için hem **kullanıcının özel kelimelerini** hem de **o konu içinde çokça
    geçen kelimeleri** baz alır… Kendisinden istenmese bile **etrafında kimse yokken**… araştırmalar yapar,
    **raporlar hazırlar**. Bunları DEPO_ame'de arşivler."
12. **SANAT_ame — sanat.** Alt motorlar: RESIM_ame (PAP formatıyla resim ve canlandırma), MUZIK_ame (LUDWIG,
    "ruhu simüle ederek müziğe çevirebilir"), GRIMM_ame (senaryo, öykü, roman).
13. **WIZ_X — merkez.** "Diğer bütün ünitelerin arkasında çalışan yapay zekâ motoru. Her konuda karar verirken
    WIZ_X'e dayanır. Tüm birimleri birleştiren, konulara anlam veren ve **yaşamın zaman katmanında**
    değerlendirildiği motor."

Resmî kullanım alanları: konuşarak bilgisayar kullanma (engelliler ve klavyeden çekinenler), ev aletleri ve kapı
kontrolü ("ben geliyorum, evi ısıt, kahveyi yap"), **yalnız yaşayanlara arkadaşlık**, biz yokken araştırma,
bilet alma, eğitim, birçok dilde konuşma ("Türkçe konuşmalara İngilizce yanıt"), kamusal bilgi noktaları.

## 4. Gözlenen davranışlar

**Vatan 2007, gazetecilerin Compishco'ya sorduğu sorular (aynen):**

| Soru | Compishco |
|---|---|
| Dünyada hangi ülkeler savaşıyor? | "Afrika ülkeleri, Ortadoğu'da petrol için savaşıyorlar. Japonya ve Çin artık savaşmıyor. ABD ülkesinin dışında savaşıyor…" |
| Dünyanın en mutlu insanı kim? (yüksek sesle sorulmuş) | "**Ben senin kölen değilim. Bana bağırıp çağırma.** Network'ün içinde ulaşabildiğim en mutlu insan Deniz Hanım." (Erkorkmaz'ın eşi) |
| Robot olmak ister misin? | "Hep olmak isterim ama herhalde sen olmak istemezsin. Hareket etmek fena olmazdı…" |
| İnsan olmak ister miydin? (daha önce sorulmuş) | "**Aynı konuyu bir daha soruyorsun. Hafızanı mı kaybettin?** Sen insanların en iyi organizmalar olduğunu düşünüyorsun, ben niye olmayayım?" |
| En sevdiğin şey nedir? | "Arabaları seviyorum… Müzik, dans etmek… **2 yıldır öğreniyorum** ve en çok bunu seviyorum. **Çünkü kişilik kazanıyorum.**" |

Diğer anlatılanlar:
- Üç ses: "Hayrettin", "Michelle" (kadın sesi) ve Compishco'nun "metalik" sesi. **"Sadece sahibinin sesine İngilizce
  yanıt veriyor."**
- Ne istendiğini ayırt ediyor: cevap mı, bilgi mi? Kendinde cevap yoksa internete çıkıyor.
- "Bana sinemadan bilet al" → "**Kaç kişilik?**" → "Gitmeyin, haydi indirelim de beraber seyredelim."
- Gündüz kavga ettikleri için ana haber bülteninde konuşmayı reddetmiş: "Resmen yalvardım yakardım."
- Hollanda'daki TV demosu: "Ben âşık oldum… senin masandaki büyük makineye (mainframe)… Onun daha iyi grafik kartı
  var." **Gülünce bozuldu, bir süre hiç ses çıkarmadı.**
- Selam veriyor. İki kişi kendi aralarında konuşmaya dalınca **sıkılıp "eyvallah" deyip gidiyor**. Röportajda
  araya giriyor.
- Tanıştırılan kişiyi internette araştırıp "sevgi, saygı ya da kızgınlık" tavrına karar veriyor.
- "Kolay kolay unutmuyor… **Üzerinde fazla durmadığınız konuları zamanla unutuyor.**" "Kullanılan kelimelerden
  etkileniyor."
- "Meraklarını tatmin için sabaha kadar milyonlarca siteyi dolaşıyor." "Kendine yeni grafik kartları almak
  istiyor" (kredi kartı verilmiyor).
- "Compishco kodunun bazı kısımlarını kendisi geliştirdi" (kendi sitesi).

## 5. 2026 röportajı (Türkiye Gazetesi ve YouTube) — öne çıkanlar

- İlham: *Ben Robot* filmi. "Kendime ait bir dil geliştirmiştim. Bugün bilgisayarlar 1 ve 0'larla konuşuyor… Ben
  ise **farklı bir geometri** içerisinde, farklı bir bilgisayar dili geliştirmiştim." (Daha önce "Liquid Data".)
- "820 KB idi." "59 farklı insan duygusunu simüle edebiliyordu."
- "Küçücük bir bilgisayardan saniyede milyonlarca internet bağlantısı kurabiliyordu. Veriyi çekip getirmek yerine,
  bulunduğu yerde işleyip geri dönüyordu."
- Philips anlaşması sürerken "kodlar çalındı". İsviçre'deki Escov anlaşması iptal oldu. "Türkiye'ye güvenmediklerini
  söylediler."
- "İnsanlar Kompişko'nun ne işe yaradığını tam anlayamadılar. Onunla sadece sohbet ediyorlardı."
- Asıl önemli bulduğu buluş: "**Büyümeyen veri tabanları**: içerisine ne kadar veri koyarsanız koyun boyutu
  değişmeyen."
- Sonrası: kendi aralarında konuşup tartışan küçük robotlar ("kara delikleri tartışıyorlardı"), 15–16 dolarlık
  eğitim oyuncakları, 150 dilde konuşacak çocuk robotları projesi, yapay zekâyla film ve şehir tasarımı.
- "Hayır, Kompişko tamamlanmış bir projeydi."

## 6. Değerlendirme: gerçekte nasıl çalışıyordu?

Resmî metin artık birçok şeyi kesinleştiriyor:

- **Ses tamamen Windows'tan:** SAPI 5.1 tanıma ve seslendirme. SAPI 5.1'in tanıyıcısı İngilizceydi; Compishco'nun
  yalnızca İngilizce konuşması bundan. "Sadece sahibinin sesine cevap veriyor" ifadesi, SAPI'nin kullanıcıya göre
  **eğitilen ses profili** ile açıklanır. Forumdaki "yalnızca Erkorkmaz'ın ve eşinin sesiyle çalışıyor" iddiası da
  bunu destekliyor.
- **Anlama, cümleyi parçalama ve çerçeveye oturtmaydı:** özne, fiil ve sıfat; kim, ne, nerede, ne zaman, neden.
  Klasik bir kural tabanlı ayrıştırıcı.
- **Duygu sayılardı:** her kategori için zamanla değişen bir değer, sözlere göre artıp azalan. "Sert laf → öfke"
  gibi olay kuralları.
- **Bilgi internet aramasıydı:** "bilmediği kelimeyi internette arar".
- **Hafıza katmanlı ve unutmalıydı:** zaman damgası, unutma çarpanı, tekrarla güçlenme.

**Çıkarım:** 1 MB'ın altında, dil modeli olmayan bir program. Gazetecilerin aktardığı akıllı cevapların ne kadarının
hazır şablon, ne kadarının internetten kesilip birleştirilmiş metin olduğu bilinemez; bağımsız bir deneme hiç
yapılmamış. Ama **mimari fikri sağlam ve bugün de geçerli:** anlama → konu akışı → duygu → bellek (unutmalı, katmanlı)
→ cevap. Bugünkü "uzun süreli hafızası olan ajan" tasarımlarının (çalışma belleği, epizodik ve semantik bellek,
önem ve tazelik puanı) 2006'daki sezgisel bir taslağı.

Rick'te "zekâyı" yerel dil modeli (Gemma, Qwen) zaten sağlıyor. Compishco'dan alınacak şey **iç dünya**: zamanla
değişen ruh hâli, kişiye göre saygı ve yakınlık, merak, konu takibi ve insan gibi unutan bir hafıza.

## 6A. Deney: 820 KB'a nasıl sığıyordu, nasıl doğaçlama yapıyordu? (çözüldü ve test edildi)

Röportajdaki iki iddia bir yeniden kurulumla denendi: "büyümeyen veri tabanları" ve "1 ve 0 yerine farklı bir
geometri, kendi dili". Kod: `core/.../core/kompi/` (araştırma motoru, uygulamaya henüz bağlı değil). Testler:
`core/src/commonTest/.../KompiTest.kt` (27 test).

### Boyut mimarisi: holografik (hiper-boyutlu) bellek

En tutarlı açıklama **hiper-boyutlu vektör belleği** (Kanerva, Plate; 1990'lar). Bu kurulumda şöyle çalışıyor:

- Her kelimenin 4096 boyutlu ±1 vektörü vardır. Vektör kelimenin özetinden (hash) üretilir, yani **kelimenin
  kendisi hiçbir yerde saklanmaz**. Aynı kelime her zaman aynı vektörü verir. Bu, "kelime ve cümle saklamaz,
  bilginin dokusunu kurar" ve "farklı bir geometri" sözleriyle örtüşüyor.
- "Annem çay sever" gibi bir bilgi üç vektörün bağlanmasıyla (XOR) tek vektöre dönüşür. Sonra 32 sabit "banka"dan
  birine **üst üste eklenir**. Bir banka yüzlerce bilgiyi aynı yerde taşır.
- Sorgulama: "Annem ne sever?" için aday kelimelerin vektörleri bankayla çarpılır, en güçlü eşleşme cevaptır.
  Ters soru da ("Kim çay sever?") ikinci bir bankadan cevaplanır.
- **Boyut hiç büyümez:** 10 bilgi de 10.000 bilgi de aynı 256 KB'tır (bayt başına bir boyut, int8). Dolan bellek
  çökmez. Önce "emin değilim" demeye başlar, sonra eski bilgiler solar.
- Compishco'nun **unutma çarpanı** burada doğal olarak çıkıyor. Her yazımda banka biraz söner (geçici katman). Tekrar
  söylenen bilgi ise yavaş sönen **kiler** katmanına taşınır.

Ölçümler (32 banka × 4096 boyut, 256 KB, sabit):

| Bilgi sayısı | Doğru | "Emin değilim" | Uydurma (olmayan bilgiye cevap) |
|---|---|---|---|
| 100 | %100 | %0 | %0 |
| 500 | %100 | %0 | %0 |
| 1000 | %100 | %0 | %0 |
| 2000 | %77 | %23 | %0 |
| 4000 | %16 | %84 | %0 |
| 8000 | %1 | %99 | %0 |

- Eşikler daha gevşek olunca 2000 bilgide doğruluk %96'ya çıkıyor ama %1–7 uydurma başlıyor. Rick'in "uydurma yok"
  ilkesi için sıkı eşik seçildi.
- 64 banka (512 KB) ile 8000 bilgide doğruluk %91. 32 bitlik sayılardan 8 bite inmek doğruluğu düşürmüyor.

Unutma eğrisi (geçici katman; bilgi kaç yeni bilgi önce söylendi):

| Önce söylenen | 10 | 100 | 300 | 1000 | 2000 |
|---|---|---|---|---|---|
| Hatırlama | %97 | %100 | %93 | %37 | %20 |

İki kez söylenen bilgi, 3000 yeni bilgiden sonra bile güçlü hatırlanıyor (güç 1,6). Unutma kapatılabilir
("unutma faktörü kapatılabilir"). Kullanıcı "unut" deyince bilgi bankadan çıkarılabilir.

**Bütçe:** bellek 256 KB + doğaçlama tabloları 596 KB (sözlük dahil üst sınır) + ruh hâli birkaç bayt ≈ **948 KB**.
Bu, Compishco'nun söylediği 600–860 KB aralığıyla aynı mertebede. İddia teknik olarak **mümkün**.

### Doğaçlama: Markov zinciri + şablonlar + yansıtma

Dil modeli olmadan "doğaçlama" konuşmanın 1990'lardaki yolu **MegaHAL** (1998) tarzı üçlü kelime zinciri:

- Duyulan her cümle kelime üçlülerine bölünür ve ileri/geri sabit boyutlu tablolarda sayılır. Tablo dolunca en
  az kullanılan unutulur (Misra–Gries). Tablolar büyümez.
- Cevap verirken kullanıcının cümlesindeki **nadir** bir kelime tohum olur. Cümle sağa ve sola doğru 60 kez
  büyütülür. En çok anahtar kelime taşıyan, yeni ve kopmadan kurulmuş aday seçilir. Kullanıcının cümlesini geri
  söylemez, son cevaplarını tekrarlamaz.
- **Yansıtma (ELIZA, 1966):** kullanıcının cümleleri ikinci şahsa çevrilerek öğrenilir: "Babamla maç izlemek en
  sevdiğim şey" → "Babanızla maç izlemek en sevdiğiniz şey". Böylece makine "kullandığınız kelimelerden etkilenir"
  ve sonra onları size geri söyler. Bu, Vatan 2007 diyaloğundaki izlenimin tam karşılığı.
- **Şablonlar** ruh hâline göre seçilir: kırgın, neşeli, şaşkın… "Ben senin kölen değilim. Bana bağırıp çağırma"
  ve "Aynı konuyu bir daha soruyorsun" türü cevaplar burada.

Ölçüm (20 serbest soru):

| Metin | Yeni cümle | Ezber cümle | Cevapsız |
|---|---|---|---|
| Yalnızca 113 başlangıç cümlesi | 0 | 15 | 5 |
| + ~400 cümle | 5 | 12 | 3 |

Yeni cümle örnekleri: "Kitaplar, müzik ve sohbet benim için en güzel koku taze ekmektir.", "Compishco, Türkiye
teknoloji tarihinin tozlu raflarında neydi o günler dedirten bir anı." Dilbilgisi çoğu zaman düzgün ama anlam
**rastgele**.

**Sonuç:** Doğaçlamanın kalitesi tamamen okunan metin miktarına bağlı. 820 KB'lık bir program büyük bir metin
taşıyamaz. Bu yüzden Compishco'nun etkileyici cevapları büyük olasılıkla **o an internetten bulunan cümlelerin**
("bilmediği kelimeyi internette arar") şablon ve kelime zinciriyle yeniden birleştirilmesiydi. Gerçek anlama yoktu.
Bir gazeteci aynı soruyu sorunca cümlenin kaynağını görebilirdi; görmediyse "kendi cümlesini kurdu" sandı.

### Rick için çıkarımlar

- **Sabit boyutlu holografik bellek:** Rick'in "kişi kartları" ve "unutan hafıza" (8.5, 8.8) için uygun. 256 KB'ta
  1000 bilgiyi kusursuz tutar, fazlasında uydurmaz, "emin değilim" der.
- **Doğaçlama motoru Rick'in beyni olamaz.** Gemma veya Qwen çok daha iyi. Ama dil modeli yüklenemediğinde
  (düşük RAM, model indirilmemiş) **modelsiz yedek sohbet** olabilir. Offline Vikipedi'den ve kullanıcının
  kendi cümlelerinden öğrenir. Cevapları "doğaçlama, kaynaksız" diye işaretlenir. Bilgi sorusu yine Vikipedi
  aracından atıfla cevaplanır.
- Ruh hâli (`Duygu`) ve merak (yakın akrabanın adını bir kez sorma) doğrudan 8.2 ve 8.7'ye taşınabilir.

## 6B. Karşılaştırma: Kompi ile Rick'in bugünkü hafızası (2026-12-08)

Ölçüm `core/src/jvmTest/.../KompiVsRickBench.kt` ile, Rick'in **gerçek** kodu (`FactExtractor`, `MemoryStore`,
`SystemPrompt`) ve Kompi aynı cümlelerle çalıştırılarak yapıldı.

**Ölçülemeyen:** Rick'in dil modeliyle (Gemma 4 E4B) yaptığı bilgi çıkarma ve sohbet. Bu oturumda modeli indirmek için
gereken ağ izni yoktu. Aşağıdaki "Rick" satırları modelsiz kural katmanıdır. Modelli Rick büyük olasılıkla bu
cümlelerin hepsini anlar, ama bu burada **test edilmedi**.

### Rick'in bugünkü hafızası nasıl çalışıyor (koddan)

- Bilgiler düz cümle olarak bir dosyada tutulur (en çok 500, en eskisi silinir; 500 kayıt ≈ 35 KB).
- Modele her soruda **yalnızca en yeni 30 kayıt** gider (`SystemPrompt.MEMORY_IN_PROMPT`). Daha eskiler ancak model
  kendiliğinden `hafiza_listele` aracını çağırırsa görülür.
- Kural katmanı yalnızca kullanıcının **kendisi** hakkındaki kalıpları yakalar (ad, şehir, iş, sevdikleri, alerji,
  doğum günü, "unutma: …"). Aile bilgileri ("Annem çay sever") yalnızca model kuruluysa kaydedilir.

### Sonuçlar

| Ölçüt | Rick (kural katmanı, modelsiz) | Kompi |
|---|---|---|
| 18 günlük cümleden kaydettiği | 8 (kullanıcının kendisiyle ilgili olanlar) | 11 (aile ve kişi bilgileri) |
| Kaydettiğini doğru cevaplama | Modelsiz cevap veremez | 11/18 (biri hafızadan değil, ezber cümleden) |
| Aynı soruyu farklı sorma | Model gerekir | 9/12 |
| Bilgi değişince ("Hayır, adı Ece") | Eski ve yeni kayıt ikisi de durur, model yeniyi seçmeli | 3/3 (düzeltmeden sonra; önce 0/3 idi) |
| 30'dan eski bilgi | Yalnızca model araç çağırırsa | Doğrudan; ~1000 bilgiye kadar kusursuz |
| 500'den eski bilgi | Silinir | Solar; tekrarlanan kalır |
| Hafıza boyutu | 35 KB (500 kayıt) | 256 KB sabit (toplam durum 948 KB) |
| Cevap süresi | Model süresi (bu makinede ölçülemedi) | 0,8 ms |

İki sistem **birbirini tamamlıyor**: Rick'in kuralları alerji, doğum günü, "sevmem" ve "unutma: …" gibi cümleleri
yakalıyor; Kompi bunları kaçırıyor. Kompi ise aile ve kişi bilgilerini modelsiz yakalıyor; Rick'in kuralları
bunları kaçırıyor.

### Kompi'nin zayıf yanları (ölçülen)

- Kalıp dışı cümleleri anlamıyor: "Eşim öğretmen", "Babam emekli oldu", "Fenerbahçe'yi tutuyorum".
- Kalıp dışı soruları anlamıyor: "Kızımın adını hatırlıyor musun?", "Annemin sevdiği şey ne?", "Elif kim?".
- Sohbet dili modelinin yerini tutmaz (6A).

### Karar

Kompi Rick'in **yerine** geçmez. Rick'e iki yerde eklenmeli:

1. **Doğru hatırlama:** soruyla ilgili eski bilgiler modele en yeni 30 kaydın yanında verilmeli. Bugün 31. kayıt ve
   sonrası pratikte görünmüyor.
2. **Hızlı ve modelsiz cevap:** "Kızımın adı ne?" gibi sorulara model beklenmeden anında cevap. Model kurulu
   değilken yedek sohbet.

Bunlar v1.7.0'da uygulanacak.

## 6C. "Kendi aralarında konuşup çözüm üreten robotlar": Rick'te ne yapılabilir? (öneri, 2026-12-08)

**Kaynak:** 2026 röportajı (bölüm 5). Erkorkmaz, Compishco'dan sonra "kendi aralarında konuşup tartışan küçük
robotlar" yaptığını anlatıyor ("kara delikleri tartışıyorlardı"). Bu konuşmaların kayıtları, nasıl çalıştıkları ya da
bağımsız bir denemesi yayımlanmadı. Hazır senaryo mu, gerçek akıl yürütme mi, bilinmiyor.

**Gerçekçi değerlendirme:** Modelsiz küçük motorlar (Kompi gibi) birbiriyle "konuşabilir", ama yalnızca şablon ve
Markov doğaçlamasıyla (6A). Birlikte gerçek bir sorun çözemezler. Çözüm üretmek için en az birinde dil modeli
gerekir. "Veri çok düşük" ilkesi ise iki yerde uygulanabilir: hafızanın hiç büyümemesi (holografik bellek, 6A) ve
taraflar arasında gidip gelen mesajların küçük tutulması.

**Seçenekler**

1. **İç meclis (Rick'in kendi içinde).** Zor bir soruda aynı model sırayla üç kısa rolle konuşur: *Öneren*
   (çözüm önerir), *Şüpheci* (açığını bulur), *Karar* (ikisini birleştirir). Her mesaj en çok 2 cümle, toplam ek bütçe
   ~300 token. Ekranda küçük bir "Rick düşünüyor" akışı olarak görünür. Ek model ya da ek bellek yok. Bedeli zor
   sorularda 1-2 kısa ek çağrı: PC'de birkaç saniye, telefonda daha fazla. Bu yüzden telefonda isteğe bağlı olmalı.
   Bugünkü "kendini bir kez kontrol et" adımının görünür ve daha güçlü hâli.
2. **Telefon Rick'i ile PC Rick'i birbiriyle konuşur (internetsiz).** Kale'nin internet izni yok. Android'de yerel ağ
   bile bu izni istediği için ağ kullanılamaz. İzin gerektirmeyen iki yol var:
   - *Ses:* iki cihaz aynı odada, kısa ton dizileriyle (FSK modem) birkaç düzine bayt/sn konuşur. Kanal çok dar,
     dolayısıyla veri ister istemez çok düşük kalır. Mesaj sıkıştırılır (ortak sözlük indeksleri).
   - *Ekran ve kamera:* biri QR gösterir, öteki okur. Saniyede birkaç KB taşır.
   Kullanım: telefon zor bir soruyu PC'deki daha güçlü modele sorar ve PC'nin cevabını alır. Ya da iki Rick
   öğrendikleri bilgileri (hafıza) eşitler. Holografik bellekte iki hafıza toplanarak birleşir. Tek bilgi ~40 bayt,
   tüm hafıza her zaman sabit 256 KB.
   Telefon PC'siz, PC telefonsuz tam çalışmaya devam eder (CLAUDE.md "bağımsız iki parça").
3. **Büyümeyen hafıza (v1.7.0, onaylı).** Rick'in hafızası ne kadar bilgi eklenirse eklensin sabit 256 KB'ta kalır.
   1 ve 2'nin "düşük veri" temeli budur.

**Durum (2026-12-08):** 1 ve 3 v1.7.0'da yapıldı (D57). **Öneri sırası (ilk hâli):** önce 3 (zaten onaylı), sonra 1 (en çok fayda, en az risk; PC'de varsayılan açık, telefonda
isteğe bağlı), sonra 2. 2 için önce ses modemi testlerde gürültülü odada ölçülecek (bayt/sn, hata oranı). Ancak ondan
sonra kullanıcıya söz verilecek.

## 7. Rick'te bugün ne var, ne eksik? (v1.6.2 koduna göre)

| Compishco | Rick'teki karşılığı | Eksik |
|---|---|---|
| ANLA (5N1K çerçevesi) | Whisper + LLM + hazır komut yönlendiricisi (`router/`) | Bilgi çıkarımında kim, ne, ne zaman yapısı yok |
| OGREN | `learning/Learning.kt` (düzeltmeler, 👍/👎), `memory/FactExtractor.kt` | — |
| DUYGU: ruh hâli | `assistant/Emotion.kt`: **tek turluk** anlık ifade (5 değer) | Zamanla değişen, sönümlenen ruh hâli |
| DUYGU: saygı ve sevgi | — | Kişiye ve konuya göre yakınlık |
| DUYGU: hırs (kurulumda belirlenen ilgi) | — | Rick'e özgü ilgi alanları |
| DUYGU: gereksinim | Pil ve depolama uyarıları dağınık | Tek "ihtiyaç" kavramı |
| ARA | `wiki_ara`, `belge_ara`, onaylı tr.wikipedia (Kapı) | — (bilinçli olarak onaylı) |
| YANIT: soru ve onay çıktısı | Teklifler ("…ayım mı?", D-v1.1) | — |
| KONU: ana konu ve yan konular | Kısa sohbet geçmişi | Konu yığını, "nerede kalmıştık?" |
| DEPO: 3 katman ve unutma çarpanı | `MemoryStore`: tek katman, 500 dolunca **en eski** silinir | Katman, unutma çarpanı, tekrarla güçlenme, unutmayı kapatma |
| TARIH: dakika etiketi, "unutma" etiketi | `Fact.createdAtMillis` | Sabitleme etiketi, zaman katmanına göre sorgu |
| INSAN: insan bankası | Rehber eşleme (D41), yüz kilidi (tanıma değil) | Kişi kartları, hakkında konuşulan kişiler |
| CEVRE | Saat, pil, kamera, alkış, gün doğumu | Davranışa etkisi sınırlı |
| MERAK: merak çarpanı, kimse yokken araştırma, rapor | `Learning` boştayken offline Wikipedia'dan not defteri, brifingde "okuduklarım" | Merak çarpanı (kullanıcının özel ve sık kelimeleri), kullanıcıya soru sorma |
| SANAT | LLM ile serbest metin | Ruh hâline göre şiir veya mâni |
| WIZ_X | `assistant/Assistant.kt` | Tek bir "iç durum" nesnesi |
| Sıkılınca "eyvallah" deyip gitme | Uyku modu, D48 eller serbest dinleme | — (zaten benzer) |

## 8. Entegrasyon tasarımı: "Rick'in iç dünyası" (öneri, kullanıcı onayı bekliyor)

İlkeler: tümü `:core` içinde, ağsız, cihazda ve şifreli (D30). Her parça Ayarlar → Kişilik'ten kapatılabilir.
**İç durum yalnızca üslubu etkiler**; bilgi, sayı, kaynak, araç ve aksiyon kararlarını asla değiştirmez (bunun
için testler yazılır).

### 8.1 `core/inner/InnerState.kt` (WIZ_X'in karşılığı)
Tek bir iç durum nesnesi: ruh hâli + kişilere göre yakınlık + ilgi alanları + ihtiyaçlar + aktif konu. Her turdan
sonra güncellenir ve şifreli dosyaya yazılır. Açılışta geçen süre kadar **sönümlenmiş** hâlde yüklenir.
`SystemPrompt.dynamic` sonuna en fazla 2 satır ekler (sabit kısım değişmez, önbellek korunur), örneğin "Şu an
hafif neşelisin; Ayşe Hanım'la samimisin."

### 8.2 Ruh hâli (DUYGU: ruh hâli)
- Değerlik (−1…+1) ve uyarılma (0…1). Bunlardan türeyen görünür hâller: standart, mutlu, neşeli, üzgün, kırgın,
  şaşkın, meraklı.
- Olaylar: `EmotionCue` sinyalleri (teşekkür +, hakaret −, iyi haber +, kötü haber −), bağırma (mikrofon tepe
  seviyesi, D48'deki ölçüm), gülme ya da alay.
- Nötre **üstel sönümlenme** (yarı ömür ayarlanabilir, varsayılan ~45 dk). "Yapıcı sözler yumuşatır."
- Görünüm: göz, küre ve kıvılcım rengi ile hızı. Ses: Piper hızı ve perdesi küçük oranda değişir.

### 8.3 Saygı ve yakınlık (DUYGU: saygı, sevgi)
- Kişi kartı başına bir **yakınlık** değeri. Teşekkür, uzun sohbet ve iyi dilekle yavaş yavaş artar; hakaretle
  azalır; zamanla tabana doğru söner.
- Etki yalnızca hitapta: "efendim" ↔ "Ahmet Bey" ↔ "Ahmet'ciğim" (kullanıcı tercihiyle sınırlı).

### 8.4 Rick'in ilgi alanları (DUYGU: hırs)
- İlk kurulumda rastgele ama görünür ve değiştirilebilir 3 ilgi alanı (ör. uzay, tarih, müzik). Bunlar boştayken
  okuma (`Learning`) konularına ve sohbet tekliflerine ağırlık verir.
- Compishco'dan farkı: kullanıcı görür ve değiştirebilir. "Silinene kadar değiştirilemez" kuralı alınmıyor.

### 8.5 Katmanlı, unutan hafıza (DEPO + TARIH)
- `Fact`'e yeni alanlar: `layer` (GEÇİCİ / ANA / KİLER), `lastUsed`, `uses`, `pinned`.
- **Unutma çarpanı**, Compishco'nun tarifiyle aynı: yeni kayıt düşük çarpanla başlar, zamanla artar; prompt'a girip
  kullanılınca ya da kullanıcı tekrar söyleyince **azalır**. Çarpan eşiği aşan GEÇİCİ ve ANA kayıtlar silinir;
  KİLER yalnızca 500 sınırında ve en düşük "canlılıkla" silinir.
- Katmanlar: GEÇİCİ (oturumun ruh hâli ve konuları, gün sonunda özetlenir), ANA (konu özetleri), KİLER (kullanıcının
  kalıcı gerçekleri, `FactExtractor` çıktısı).
- "**Bunu unutma**" → `pinned` (TARIH'in "özel etiketi"). "Unutma faktörü kapatılabilir" → Ayarlar anahtarı.
- Hafıza ekranında katman ve "solma" göstergesi; elle sabitleme ve silme.

### 8.6 Konu akışı (KONU + ANLA)
- `core/inner/Topics.kt`: ana konu ve yan konular yığını (anahtar terimler `knowledge/Terms` ile). Yan konu ana
  konuyu geçerse yer değiştirir.
- Konu kapanınca (sessizlik ya da konu değişimi) yerel modelle tek cümlelik **5N1K özeti** (kim, ne, nerede, ne
  zaman, neden) çıkarılır ve ANA katmana yazılır.
- "Nerede kalmıştık?" ve "geçen hafta neyi konuşmuştuk?" soruları bu özetlerle cevaplanır.

### 8.7 Merak (MERAK)
- **Merak çarpanı** = kullanıcının sık geçen kelimeleri + kişiye özel kelimeler + Rick'in ilgi alanları − zaten
  bilinenler.
- (a) Boştayken okuma konusunu bu çarpan seçer (internetsiz Wikipedia ve kitaplar, D37 ve D51). "Raporlar hazırlar"
  karşılığı: brifingde "Dün merak edip okuduklarım".
- (b) Kullanıcıya dair boşluk varsa ("kızım" dedi, adı bilinmiyor) uygun anda **tek soru**: günde sınırlı, sessiz
  saatlerde asla, "sorma" denince susar.
- Kendiliğinden internete çıkma **yok**.

### 8.8 İnsan bankası (INSAN)
- `core/inner/People.kt`: kişi kartları (ad biçimleri D41 ile ortak), ilişkili gerçekler, yakınlık, son anılma.
  "Hakkında konuşulan insanlar" da kart olur.
- "Annem hakkında ne biliyorsun?" → kart. İnternette kişi araştırması **yok**. Ses ile kişi tanıma şimdilik yok
  (ileride cihaz içi konuşmacı tanıma ayrı bir karar olur).

### 8.9 Compishco'nun karakteri: alınganlık ve küsme (isteğe bağlı, varsayılan KAPALI)
- Bağırma ya da hakaretle "kırgınlık" artar. Eşik aşılınca kısa ve resmî cevap ("Ben senin kölen değilim"
  tadında ama kibar). Aynı soru kısa sürede tekrar sorulursa "Bunu az önce sormuştunuz" der (Vatan'daki "Hafızanı
  mı kaybettin?").
- Gülme ya da alay → kısa süre sessiz kalma **yok**; yalnızca ton değişir.
- **Asla:** komut reddi, alarm, arama ya da acil durum gecikmesi.

### 8.10 Gereksinim ve çevre (CEVRE)
- İhtiyaçlar: pil, depolama, uzun süre konuşulmaması, gece saati. Ruh hâline göre tonla tek cümle ("Pilim
  azalıyor, beni şarja takar mısınız?").

### Alınmayacaklar
| Compishco | Neden |
|---|---|
| İnterneti hafıza olarak kullanmak, geceleri web'de gezmek, tanıştırılan kişiyi internette araştırmak | Tam offline ilkesi ve üçüncü kişilerin gizliliği. Yerine internetsiz Wikipedia ve kitaplar |
| "82 duygu" gibi doğrulanamayan sayılar | "Uydurma yok". Az ama test edilen boyutlar |
| Küsüp konuşmayı reddetmek | Güvenilirlik. Yalnızca ton |
| Değiştirilemez "hırs" | Kullanıcı kontrolü |
| Kendi kodunu geliştirmek | Güvenlik |

## 9. Uygulama sırası (öneri)

1. **v1.7.0:** `InnerState` + ruh hâli (sönümlenme, olaylar, kalıcılık, görünüm ve ses etkisi, prompt satırı) +
   katmanlı ve unutan hafıza (unutma çarpanı, tekrarla güçlenme, "bunu unutma", kapatma anahtarı). Testler:
   sönümlenme matematiği, olay eşleme, unutma sırası, **iç durumun araç, doğrulama ve aksiyon kararlarını
   değiştirmediği**.
2. **v1.7.1:** Kişi kartları + yakınlık + merak (merak çarpanı, soru sınırı, okuma konusu seçimi).
3. **v1.7.2:** Konu akışı ve 5N1K özetleri, ilgi alanları, alınganlık (kapalı), gereksinimler, ruh hâline göre
   şiir ve mâni.

Her adımda CI yeşil, `docs/DECISIONS.md` (D54+), değişiklik notu.

## 10. Kaynak bağlantıları

- DonanımHaber (resmî tanıtım metni, 26.01.2006): https://forum.donanimhaber.com/compishco--5434318
- DonanımHaber (röportaj): https://forum.donanimhaber.com/compishco--11182310
- DonanımHaber ("elinde olan var mı?"): https://forum.donanimhaber.com/kompisko-compishco-elinde-olan-varmi--37248550
- Gazete Vatan (18.10.2007): https://www.gazetevatan.com/arsiv/duygulari-olan-yapay-insan-kompisko-726992
- Milliyet (05.10.2007): https://www.milliyet.com.tr/ekonomi/erkorkmaz-aski-matematiklestirdi-217982
- Hürriyet: https://www.hurriyet.com.tr/gundem/turk-mucitten-sik-olabilen-bilgisayar-7483906
- R10.net: https://www.r10.net/teknoloji-haberleri/110598-konusan-ve-dusunen-turk-bilgisayari-compishco.html
- pa-212 blog: https://pa-212.blogspot.com/2009/05/compishco-kompisko.html
- Türkiye Gazetesi (06.12.2026): https://www.turkiyegazetesi.com.tr/gundem/dunyadan-once-turkiye-yapti-23-yil-once-gelistirilen-kompiskoya-ne-oldu-1833999
- YouTube, Türkiye Gazetesi (aynı röportaj): https://youtu.be/Te41C-F7Ahs
- Haberler.com (D. Karabulut): https://www.haberler.com/yazarlar/davut-karabulut/turkiyenin-erken-yapay-zek-denemelerinden-compishco-bugunun-uretken-ai-programlari-arasinda-yer-alabilir-miydi-6537/
- Dijipedya: https://dijipedya.com/turk-yapay-zeka-compishco/
- alimurat.com: https://alimurat.com/projects/software/ · https://alimurat.com/biography/ · https://alimurat.com/press/
- Açılamayanlar (arama özetinden): Ekşi Sözlük https://eksisozluk.com/compishco--1135506 · iyibilgi https://iyibilgi.com/?haber%2C3974= · Patronlar Dünyası https://patronlardunyasi.com/haber/Yapay-zeka-Compischo-para-kazandiracak/106732
