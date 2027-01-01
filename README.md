# Rick — çevrimdışı, ücretsiz, Türkçe kişisel asistan

Rick telefonunuzda (Android) ve bilgisayarınızda (Windows) **tamamen internetsiz** çalışan, Türkçe konuşan
bir yapay zekâ asistanıdır. Konuşmalarınız, hafızası ve belgeleriniz cihazınızdan çıkmaz. Abonelik, API
anahtarı ya da reklam yoktur.

> **Yeni adı Rick.** v0.5.0'a kadar adı "Jarvis"ti. Güncellemeyi eskisini kaldırmadan, üstüne kurun: telefonda
> indirdiğiniz modeller, hafıza ve ayarlar yerinde kalır; bilgisayarda `%LOCALAPPDATA%\Jarvis` klasöründekiler
> ilk açılışta kendiliğinden `%LOCALAPPDATA%\RickVeri` klasörüne taşınır. "Hey Jarvis" demeye devam ederseniz de anlar.

> **v1.24.2.** Yerel dil modelleri (telefonda Gemma 4, PC'de Qwen 3.5 9B), Rick'in kendi
> ses tanıması (Whisper) ve kendi Türkçe sesi (Piper), internetsiz Wikipedia ve belgeleriniz, şifreli hafıza, kamera
> ile el kontrolü (tam ekran; izin verdiğiniz YouTube, Spotify, tarayıcı gibi uygulamalarda arka planda da — banka,
> mesajlaşma ve ödeme uygulamalarında asla), 5 farklı canlı simge görünümü, ev simülasyonu, kitaplık, alkışla
> uyanma, bilgisayarda güvenlik duvarı. Dil modeli kurulmadan da hazır komutlar (saat, alarm, hesap, fener, ses,
> müzik, arama/mesaj hazırlama…) ve kaynaklı Wikipedia cevapları çalışır; serbest sohbet için sohbet ekranındaki
> **"🧠 Rick'in beynini kur"** düğmesine basın. Ayarlar'daki **"Tam çevrimdışı mod"** açıkken Rick hiçbir koşulda
> internete çıkmaz. Ayrıntılar: [`docs/PLAN.md`](docs/PLAN.md).

---

## 1. Hangi dosyayı indireceğim?

GitHub'da bu sayfanın sağındaki **Releases** bölümüne girin, en üstteki sürümü açın. Orada şunlar var:

| Dosya | Ne için |
|---|---|
| `rick.apk` | Telefon uygulaması (Rick). **İnternet izni yoktur.** |
| `rick-kapi.apk` | İsteğe bağlı. Modelleri telefondan indirmek için gereken küçük yardımcı ("Kapı"). |
| `Rick-Setup-x.y.z.msi` | Windows kurulum dosyası. |
| `SHA256SUMS.txt` | Dosyaların parmak izleri (isteyen indirdiği dosyayı kontrol edebilir). |

## 2. Telefona kurulum

1. Telefonda `rick.apk` dosyasını indirin ve açın.
2. Telefon "bilinmeyen kaynaklardan yükleme" izni isterse: **Ayarlar'a git → Bu kaynaktan izin ver** deyin
   (genellikle tarayıcı ya da Dosyalar uygulaması için sorulur), sonra geri dönüp **Yükle**'ye basın.
3. *(İsteğe bağlı)* Modelleri telefondan indirmek isterseniz aynı şekilde `rick-kapi.apk` dosyasını da kurun.
   Kurmazsanız modelleri bilgisayardan kopyalayabilirsiniz (bölüm 4).
4. Rick'i açın. **Kurulum sihirbazı** başlar:
   - Cihazınızı kontrol eder (bellek, boş alan),
   - önerilen paketi gösterir (dil modeli + ses tanıma + ses + Türkçe Wikipedia, toplam boyutla),
   - **tek onay** ister: onay ekranında ne indirileceği, hangi siteden, boyutu ve beklenen parmak izi yazar;
     "Onayla"dan sonra parmak izi / yüz tanıma ya da ekran kilidi PIN'iniz istenir,
   - indirir, her dosyanın SHA-256 özetini doğrular ve "Merhaba efendim, ben Rick. Her şey hazır." der.
   - İsterseniz **"Sonra kur"** deyip modelleri daha sonra sohbet ya da Modeller ekranından kurabilirsiniz.

**Kullanım:** Rick ekrandayken **"Rick, saat kaç"** deyin ya da iki kez alkışlayın; mikrofona basmanız gerekmez
(sohbet ekranının üstündeki **🎙 düğmesiyle** kapatıp açabilirsiniz: "● DİNLİYOR" / "🎙 KAPALI"). İsterseniz alttaki
mikrofon tuşuna **basılı tutup** konuşun ya da yazın. Adı geçmeyen konuşmalar atılır; ses cihazdan çıkmaz.
Örnekler: "Saat kaç?", "Yarın sabah 7'de alarm kur", "5 dakikalık zamanlayıcı", "Kamerayı aç",
"12 artı 30 kaç eder", "5 km kaç mil", "Sus".

**Anında yapılanlar (dil modeli gerekmez):** "feneri aç", "sesi kıs", "müziği durdur", "sonraki şarkı",
"Wi-Fi aç" (panel açılır), "şarjım kaç?", "annemi ara", "Ahmet'e mesaj at: geliyorum", "Ankara'ya yol tarifi".
Arama ve mesajda Rick yalnızca ekranı hazırlar; aramayı ya da göndermeyi siz yaparsınız. Bilgisayarda:
"Spotify'ı aç", "not defterini aç", "sesi aç", "10 dakikalık zamanlayıcı" (Rick açıkken çalar).

## 3. Bilgisayara (Windows 10/11) kurulum

1. `Rick-Setup-x.y.z.msi` dosyasını indirip çift tıklayın.
2. **"Windows bilgisayarınızı korudu"** (SmartScreen) mavi penceresi çıkarsa: **Ek bilgi**'ye tıklayın, sonra
   **Yine de çalıştır**'a basın. (Dosya imzasız olduğu için bu uyarı çıkar; Java kurmanıza gerek yoktur,
   içinde gelir.)
3. Başlat menüsünden **Rick**'i açın. İlk açılışta Windows **bir kez yönetici onayı (UAC)** ister: **Evet** deyin.
   Bu, Rick'in ve kullandığı programların internete çıkışını Windows güvenlik duvarında kapatır. Sonra kurulum
   sihirbazı çalışır. Her indirmede yine UAC sorulur; yalnızca ayrı indirme programı (`rick-kapi.exe`) en fazla
   10 dakikalığına geçebilir ve iş bitince kapı kendiliğinden kapanır. Durum: Ayarlar → **Güvenlik duvarı**.

4. **Mikrofon:** Sohbet ekranında 🎤'a tıklayın. İlk seferde **"Rick'in ses tanımasını indir (375 MB)"**
   düğmesi çıkar; onaylayın. Sonra 🎤'a tıklayıp konuşun, susunca Rick kendisi durur. Ses bilgisayarda çözülür.
   "Mikrofondan hiç ses gelmiyor" derse: Windows Ayarlar → Gizlilik ve güvenlik → Mikrofon →
   "Masaüstü uygulamalarının mikrofonunuza erişmesine izin verin" açık olmalı.
5. **Gerçek model:** Modeller ekranından **Qwen 3.5 9B** ve **llama.cpp (Vulkan)** indirin.

**Sohbet modu:** Üstteki "SOHBET MODU" düğmesine basarsanız Rick cevabını bitirince sizi yeniden dinler;
eller serbest konuşabilirsiniz. Susarsanız ya da "sus" derseniz durur.

Rick'in dosyaları (modeller, hafıza, ayarlar): `%LOCALAPPDATA%\RickVeri` (Gezgin'in adres çubuğuna yazıp Enter'a basarak açabilirsiniz). Programın kendisi `%LOCALAPPDATA%\Rick` klasöründedir; güncelleme ve kaldırma yalnızca o klasörü siler, `RickVeri` klasörüne dokunmaz. 1.24.4 ve öncesinde veriler program klasöründeydi ve her güncelleme onları siliyordu (D131).

## 3b. Rick kendini nasıl geliştirir?

- Yanlış cevaptan sonra **"Hayır, doğrusu …"** deyin ya da cevabın altındaki **👎**'ye basıp doğrusunu söyleyin;
  Rick öğrenir ve benzer sorularda dikkate alır. **👍** beğendiğiniz cevabı örnek olarak saklar.
- Rick birkaç dakika boşta kalınca ilgi alanlarınızı internetsiz Wikipedia'dan okuyup **kaynaklı not** alır
  (Wikipedia paketi kurulu olmalı). Brifingde ne okuduğunu söyler.
- Hafıza ekranı → **Kendini geliştirme**: öğrendikleri ve okudukları listelenir; silebilir ya da kapatabilirsiniz.
- **Siz bir şey yapmasanız da öğrenir:** Cevaptan sonra "teşekkürler" demeniz o cevabı iyi örnek yapar.
  "Anlamadım" demeniz ya da aynı soruyu tekrar sormanız o konuyu araştırma listesine koyar.
- Cevaplayamadığı soruları ve okurken merak ettiği adları sonra kendisi araştırır. İlgi alanlarınız bitince genel
  kültür konularını okur (bilim, tarih, coğrafya, sağlık…).
- Defter büyümez: dolunca en az işe yarayan unutulur, sık kullanılan kalır. Hafıza ekranında **📈 Gelişim seviyesi**
  görünür.
- Telefon ile PC bağlıysa (4b-3) **Eşitle** ile birinin öğrendiğini öbürü de öğrenir.
- Modelin kendisi değişmez (yerel model eğitimi henüz güvenilir değil); gelişen, Rick'in sizden ve kaynaklardan
  öğrendikleridir. Hiçbir şey internete gitmez.

## 3c. Rick'e ne yaptırabilirim? (sorar, sonra yapar)

Açık komutları hemen yapar: "feneri aç", "sesi kıs", "7'de alarm kur", "Ahmet'i ara". Sohbet arasında bir
ihtiyaç söylerseniz önce sorar: "Yarın 7'de kalkmam lazım" → "Saat 07:00 için alarm kurayım mı?". "Evet", "olur"
ya da "tamam" derseniz (veya **Evet** düğmesine basarsanız) yapar; "hayır" derseniz yapmaz. Mesajı
yalnızca hazırlar, gönder tuşuna siz basarsınız. Bilgi kütüphanede yoksa internette bakmayı teklif eder (bölüm 6).

"Ahmet'i ara", "annemi ara", "Ahmet'e telefon et" aramayı başlatır (ilk seferde telefon arama izni sorar).
Rick'in sesini Ayarlar → **Rick'in sesi**'nden kadın ya da erkek seçebilirsiniz; telefonun kendi Türkçe sesleri en
doğal olanlardır (yoksa **Telefona ses ekle**).

Rick'in **canlı bir yüzü** var: göz kırpar, siz konuşurken dinler, konuşurken ağzı oynar. Ayarlar → **Ekranda
Rick'i göster** ile bu yüz her uygulamanın üstünde durur (dokun: konuş, basılı tut: Rick'i aç, sürükle: taşı); bir
süre konuşmazsanız uyur, **iki alkışla** uyanır ve günün haberlerini okumayı teklif eder. "Günün haberleri" dediğinizde
BBC Türkçe başlıklarını okur (Kapı gerekir, her seferinde onay ister). Başka uygulamaların içinde işlem yapmaz:
WhatsApp'tan mesaj göndermez, bankaya girmez.

**Rick'i elinizle yönetin:** ＋ → **El ile yönet** (köşede küçük kamera). Açık elinizi savurunca sayfa kayar; müzik
çalarken sonraki/önceki şarkıya geçer; elinizi açık bekletince durur/devam eder; 🤏 dokundurup bileği çevirince ses
değişir; 👍 bekletince Rick dinler; ✌️ bekletince geri gider; el sallayınca (👋) her şeyi kapatıp ana ekrana döner.
Sesle de "geri", "kapat", "ana ekran", "aşağı kaydır" diyebilirsiniz; Rick hiçbir yerde takılı kalmaz. Ayarlar → Ekranda Rick → "El hareketleri" ile başka uygulamadayken de çalışır.

Kamerada (＋ → El kontrolü) **elinizle havada** kontrol edebilirsiniz: ☝️ işaret parmağınız imleçtir; başparmakla
dokundurmak (🤏) ya da parmağı bir düğmede bekletmek tıklar; 🤏 ile çekmek kaydırır, bileği çevirmek döndürür; açık
eli sola/sağa savurmak sonraki/önceki karta geçer. Rick'in "…ayım mı?" sorularına Evet/Hayır havada tıklanır.

Başka uygulamalara da iş verir: "YouTube'dan Tarkan Şımarık aç", "Spotify'dan Duman çal", "Sezen Aksu
Gidiyorum şarkısını çal", "Google'da kedi bakımı ara". Arama o uygulamaya (yüklü değilse tarayıcıya) verilir;
internete çıkan o uygulamadır, Rick değil, ve Ağ sekmesine yazılır. "İnternette Çanakkale Savaşı ara" ya da bir
sorudan sonra "online ol, bak" derseniz Rick parmak izi/PIN ile onay isteyip Wikipedia'da kendisi bakar (bunun
için `rick-kapi.apk` kurulu olmalı; yoksa Rick bunu söyler ve tarayıcıda açmayı teklif eder).

**Uzun ses ve video kayıtları** için konuşmayı metne çevirme, altyazı, dublaj ve gürültü temizleme
işlemleri telefonda ilk 10 dakikayı, bilgisayarda ilk 30 dakikayı kullanır. Sesin yalnızca bir kısmı
işlendiğinde Rick sonuçta bunu belirtir. Tamamını işlemek için kaydı daha kısa parçalara ayırabilirsiniz.

**Sesinizi öğrenme (izninizle):** bir ses kaydı (en az 4 saniye konuşma; en iyisi 10 saniye, sessiz bir odada) ekleyip
"bu sesi klonla" ya da "sesimi öğren" deyin. Rick önce **"Bu ses sizin mi, ya da sahibinin izni var mı?"** diye sorar;
"evet" demeden hiçbir şey öğrenmez. İlk seferde ses öğrenme modelini (~1,6 GB, onaylı indirme) ister. Sonra
"sesimle oku: …" ya da bir belge ekleyip "öğrendiğin sesle oku" derseniz o sesle okur ve WAV dosyası yapar. Öğrenilen
ses cihazda şifreli durur, kaydın kendisi saklanmaz; "öğrendiğin sesi unut" deyince silinir. Her dosyaya "Yapay ses"
notu yazılır. Başkasının sesini izni olmadan kullanmayın.

**Dudak senkronu (yalnız bilgisayarda):** bir video verip "Türkçe dublaj yap, dudakları da uydur" derseniz konuşan
kişinin ağzı yeni sese göre oynar. Bir yüz fotoğrafı verip "bu fotoğrafı konuştur: Merhaba, ben Rick." derseniz
konuşan bir video yapar ("benim sesimle konuştur: …" derseniz öğrenilen sesinizle). Rick önce yüzün size ait olup
olmadığını ya da sahibinin izni olup olmadığını sorar. İlk seferde Wav2Lip modelini (~145 MB, onaylı) ister; bu
model yalnız kişisel, ticari olmayan kullanım içindir.

**Şarkı yapma (yalnız bilgisayarda):** "yaz tatili hakkında neşeli bir şarkı yap" derseniz Rick sözleri yazar,
besteler ve Türkçe söyler; "30 saniyelik sakin bir fon müziği hazırla" derseniz sözsüz müzik yapar. MP3 Belgeler\Rick
klasörüne kaydedilir. İlk seferde ACE-Step müzik modelini (~5,6 GB, onaylı) ister. Müzik işlemcide yapılır
(ekran kartı sohbet modeline ayrılmış): 1 dakikalık şarkı birkaç dakika sürebilir.

## 4. Modelleri tekrar indirmemek

Rick bir dosyayı indirmeden önce **bu cihazda zaten var mı** diye bakar. Varsa ve SHA-256 özeti kilit listesiyle
aynıysa onu alır, internete hiç çıkmaz:

- **Bilgisayarda** kendiliğinden bakılan yerler: eski `Jarvis` klasörü, **İndirilenler**, **Masaüstü**, **Belgeler**,
  Hugging Face / LM Studio / Ollama model klasörleri. Dosya başka bir yerdeyse (ör. harici disk): Modeller →
  **📂 Klasörde bul** → klasörü seçin; Rick o klasörü hatırlar. Aynı diskteyse dosya kopyalanmaz, yer kaplamaz.
- **Telefonda:** Modeller → **📂 Klasörde bul** → dosyaların olduğu klasörü (ör. **Download**) seçin ve izin verin.
  Rick o klasörü hatırlar; sonraki kurulumlarda da önce oraya bakar.
- Güncellemeyi **eskisini kaldırmadan** kurun: modeller zaten yerinde kalır.

## 4-2. Hangi beyin (model)?

Rick ilk kurulumda cihazınıza uygun **tek** bir model kurar. Diğerleri isteğe bağlıdır: **Modeller** ekranında her
birinin ne olduğu ve ne kadar yer kapladığı yazar; istediğinizi indirip **Ayarlar → Model**'den seçersiniz.
Hepsi sıkıştırılmış (4 bit ya da 2 bit) dosyalardır; boyutlar diskte kapladıkları yerdir.

| Cihaz | Model | Boyut | Ne zaman |
|---|---|---|---|
| PC | Qwen 3.5 9B (önerilen) | 5,7 GB | 8 GB ekran kartına tam sığar; hızlı ve dengeli |
| PC | Qwen 3.5 4B | 2,7 GB | En hızlısı; kısa sohbet ya da kart meşgulken |
| PC | Gemma 4 E4B | 4,6 GB | Küçük ve hızlı |
| PC | Gemma 4 12B | 7,0 GB | Daha bilgili, biraz yavaş |
| PC | Gemma 4 26B-A4B | 14,4 GB | Daha da bilgili; uzman karışımı olduğu için boyuna göre hızlı; 16 GB RAM ister |
| PC | Qwen4 35B-A3B | 16,2 + 11,5 GB | Bilgisi en geniş, en yavaşı |
| Telefon | Gemma 4 E4B (önerilen, 12 GB+ RAM) | 3,7 GB | Resim görür, ses duyar |
| Telefon | Gemma 4 12B | 6,9 GB | Daha bilgili, hesapta daha dikkatli; yaklaşık iki kat yavaş; 16 GB RAM ister |
| Telefon | Gemma 4 E2B | 2,6 GB | Daha az RAM'li telefonlar |
| Telefon | Gemma 4 26B-A4B | 14,4 GB | En doğru cevap, ama yavaş (saniyede 4-5 parça); 16 GB RAM'li, 2022 sonrası güçlü telefonlar; yalnız siz seçince çalışır |
| Telefon | Qwen4 35B (çip) | 19,8 GB | Yalnız Dimensity 9500 çipli, 16 GB RAM'li telefonlarda görünür; yalnız siz seçince çalışır |

**Gemma 4 26B (telefonda):** Bilgisayardaki 26B dosyasının aynısı. Dosya telefonda ya da bilgisayarda varsa indirmeyin: Modeller → "Dosyadan yükle" ile seçin.
"Rick 26B Denemesi" kuruluysa oradaki **26B'yi Rick için kaydet** düğmesi dosyayı İndirilenler'e koyar. Sonra Ayarlar → Beyin'den açın. Dosya depoda kalır,
belleğe her kelime için yalnız gereken parçalar alınır. Zor sorular için uygundur; günlük sohbette Otomatik daha hızlıdır. Telefon ısınır: çok ısınırsa soğuyana
kadar soruyu normal beyin cevaplar. Resim ve ses için Gemma kullanılmaya devam eder.

**Qwen4 35B (çip):** Modeller ekranından iner (güncel Rick **ve** güncel Rick Kapı gerekir; yarıda kalırsa kaldığı yerden sürer), sonra
Ayarlar → Beyin'den açılır. Belleğin çoğunu alır: arka plandaki uygulamalar kapanabilir, telefon ısınabilir. Resim ve ses için Gemma kullanılmaya
devam eder, bu yüzden onu silmeyin. Çip cevap veremezse soruyu eski beyin cevaplar ve Rick bunu söyler. Büyük bir sistem güncellemesi bu beyni
çalışmaz hâle getirebilir. Modeller ekranından tek dokunuşla silinir.

Resim gören PC modellerinin küçük bir "görme eklentisi" (0,2–1,2 GB) vardır; resim sormayacaksanız indirmeniz gerekmez.

İsteğe bağlı hızlandırıcılar (1.26): Qwen 3.5 9B'nin **MTP'li** sürümü (5,9 GB, ayrı dosya; eski Qwen 9B silinmez) ve
Gemma 4 12B / 26B için küçük **yardımcı dosyalar** (~250 MB). Cevabı değiştirmezler; Rick sizin PC'nizde hızlandırıp
hızlandırmadıklarını kendisi ölçer, yavaşlatıyorsa kullanmaz.

**Beyin ve düşünme seçici (1.26):** Sohbette mesaj kutusunun altında iki düğme var:
- **🧠 Otomatik ▾** — kurulu beyinleriniz adıyla, hızıyla ve gücüyle listelenir. Birini seçerseniz siz değiştirene
  kadar o cevaplar. "Otomatik"te Rick bu cihazda ölçtüğü normal beyni kullanır, zor soruda bir üstüne geçer ve
  3 dakika soru gelmezse geri döner. Kurulu olmayanlar gri görünür. Telefonda "PC'nin beyni" de vardır.
- **Düşünme: Orta ▾** — Düşük (düşünmeden, hızlı), Orta (önerilen), Yüksek (her soruda uzun düşünür, daha yavaş).
  Her beyin üç seviyede de çalışır.
- Sesle de olur: "üst beyne geç", "alt beyne geç", "Gemma 12B'ye geç", "normal beyne dön", "düşünmeyi yüksek yap",
  "kendini zorla" (son soruyu daha çok düşünerek yeniden cevaplar).
- Aynı anda tek beyin bellekte durur. PC'de beyin 10 dakika kullanılmazsa bellekten çıkar.

## 4a. Modelleri bilgisayardan telefona taşımak (Kapı kurmadan)

1. Bilgisayarda Rick'i kurun ve Modeller ekranından telefon için olan dosyaları indirin
   *(ya da Releases sayfasındaki `models.lock.json` içindeki adreslerden tarayıcıyla indirin)*.
2. Dosyaları USB kablosuyla telefonun **İndirilenler** klasörüne kopyalayın.
3. Telefonda Rick → **Modeller** → **📂 Klasörde bul** → **Download** klasörünü seçin (hepsini birden bulur).
   Tek bir dosya için **Dosyadan yükle** de kullanılabilir.
4. Rick dosyanın SHA-256 özetini hesaplar; kilit listesindeki bir dosyayla eşleşirse kurar. Eşleşmezse kırmızı
   **"Doğrulanamadı"** uyarısı gösterir ve iki ayrı onay ister — emin değilseniz reddedin.

## 4b. Wikipedia, kitaplar ve belgeler

- **Wikipedia:** Modeller → "Türkçe Wikipedia (resimsiz)" → İndir (3,7 GB; Wi-Fi'de indirin). Kurulunca bilgi
  soruları kaynak gösterilerek cevaplanır.
- **Kitaplar (📚):** Modeller ekranındaki "Kitaplar" bölümünden isteğe bağlı olarak:
  - **Sağlık:** MDWiki tıp ansiklopedisi (İngilizce),
  - **Tamir:** iFixit tamir rehberleri (Türkçe),
  - **Afet ve yaşam:** Appropedia: su, enerji, tarım (İngilizce),
  - **Vikikitap:** Türkçe açık kitaplar.

  Kurulan her kitap internetsiz okunur. Rick sorularınızda Wikipedia ile birlikte bunlara da bakar ve cevabın
  hangi kitaptan geldiğini gösterir. İngilizce kitapların içi İngilizcedir. Siz yine Türkçe sorarsınız: Rick
  "yanık", "kanama", "su arıtma" gibi kelimeleri kendi terim listesiyle İngilizceye çevirip arar (dil modeli
  olmadan da), dil modeli kuruluysa bulduğunu Türkçe anlatır.
- **Yer kontrolü:** İndirmeden önce Rick telefonda yer olup olmadığına bakar. Telefonun kendisi için her zaman
  1 GB boş bırakır, yetmiyorsa ne kadar yer açmanız gerektiğini söyler. Boş alan 2 GB'ın altına inince Rick sizi
  uyarır.
- **Belgeleriniz:** ＋ → "Belge ekle" (ya da Ayarlar → Belgeler). Sonra "kira sözleşmemde depozito ne kadar?" gibi sorun.
  Belgeler yalnızca cihazınızda saklanır.

## 4b-2. 🆘 Acil durum

Sohbet ekranında yazı kutusunun altındaki **🆘** düğmesine basın ya da "Rick, acil durum", "ilk yardım",
"deprem oldu" deyin. Açılan ekranda:

- önemli numaralar (112, 114 zehir danışma, 177 orman yangını, 187 doğal gaz, 158 sahil güvenlik); telefonda
  **📞 Ara** numarayı çevirir, aramayı siz başlatırsınız,
- deprem anında ve sonrasında yapılacaklar, enkaz altında kalınca,
- temel ilk yardım (kanama, yanık, kırık, boğulma), içme suyu güvenliği, afet çantası.

Bu ekran uygulamanın içindedir: dil modeli, kitap ya da internet olmadan hemen açılır. Bilgiler AFAD ve Türk
Kızılay'ın halka açık önerilerinden özetlenmiştir; sağlık personelinin yerini tutmaz.

## 4b-1. 🌍 Yabancı yazıyı çevirme ve 🧩 bulmacalar
- **Yazı çevir:** Telefonda Rick'in kamerasını açın, tabelayı ya da menüyü ortalayın ve **ÇEVİR**'e dokunun. Bir fotoğrafı ＋ (Araçlar) →
  "Yazı çevir" ile de verebilirsiniz; bilgisayarda yol budur. Türkçesi fotoğrafın üstüne, yazının durduğu yere yazılır. "Aslını göster"
  çeviriyi kaldırır, "Büyüt" tam ekran açar. Altında yazının aslı ve çevirisi alt alta durur.
- Okuyabildiği diller: Almanca, Fransızca, İspanyolca, İtalyanca, Portekizce, İngilizce, Rusça, Yunanca, Arapça, Farsça, Çince, Japonca, Korece, Türkçe.
- Okuma da çeviri de cihazınızda yapılır; fotoğraf hiçbir yere gönderilmez. Ek indirme yoktur, ama çeviri için kurulu bir beyin gerekir.
- El yazısı, süslü harfler ve çok uzaktaki tabelalar yanlış okunabilir. İlaç, alerji ve güvenlik gibi önemli konularda çeviriye tek başına güvenmeyin.
- **Bulmacalar:** ＋ (Araçlar) → "Bulmacalar" ya da "sudoku aç", "mayın tarlası oynayalım", "kare karalamaca aç" deyin. Üçünün de kolay, orta ve
  zor düzeyi vardır; internet ve model gerekmez. Yarım kalan oyun saklanır. "İpucu" yalnız cevabı değil, nedenini de söyler.

## 4b-1a. 🧾 Faturalarım
- "Elektrik faturası 640 lira, son gün ayın 15'i" deyin ya da yazın; çıkan kartta **Kaydet**'e dokunun. ＋ (Araçlar) → "Faturalarım" listeyi ve toplamı gösterir.
- Rick son günden üç gün önce, bir gün önce ve o gün hatırlatır. Telefonda bunun için bildirim izni sorulur.
- Rick fatura **ödemez**, bankaya bağlanmaz. Liste yalnız cihazınızda, şifreli durur.

## 4b-1b. 🗣 Konuşarak ya da yazarak ulaşma
Bunların hepsini hem söyleyebilir hem yazabilirsiniz:

| Söyleyin / yazın | Ne olur |
|---|---|
| "araçları aç" | araçların çarkı açılır |
| "faturalarımı göster" | fatura cüzdanı |
| "kamerayla çevir", "tabelayı çevir" | telefonda kamera, bilgisayarda resim seçme |
| "beni Kordon'a götür", sonra "yolu üç boyutlu göster" | yol, sonra üstünden uçuş |
| "sudoku aç", "haritayı aç", "kitaplığı aç", "yapılacakları aç", "stüdyoyu aç" | o ekran |
| "geri al" | son sildiğiniz geri gelir (iki dakika içinde) |
| "cevabı kopyala", "cevabı paylaş", "tekrar dene" | son cevap için |

## 4b-2a. 🗺 Çevrimdışı harita ve yol tarifi

Sohbet ekranında **＋ → 🗺 Harita**. İlk açılışta **"Haritayı indir"** düğmesine basın (yaklaşık 1,2 GB, bir kez). Sonrası
tümüyle internetsizdir: bütün Türkiye'nin yolları, sokakları, mahalleleri, eczaneleri, hastaneleri, benzinlikleri cihazınızdadır.

- Telefonda indirmek için Rick Kapı'nın 1.26.13 ya da daha yeni sürümü gerekir; eski Kapı harita dosyasını tanımaz.
- **Yerinizi görün:** telefonda konumunuz haritada durur ("neredeyim?"). Bilgisayarda konum alıcısı olmadığı için
  başlangıç yerini siz yazarsınız.
- **Arayın:** şehir, ilçe, mahalle, sokak, dükkân, hastane, koordinat. Yazım yanlışı yaparsanız da bulur.
- **Yol tarifi alın:** araç, yaya, bisiklet; varsa birkaç yol seçeneğiyle. "Paralı yolsuz" seçebilir, ara durak ekleyebilirsiniz.
- **Başlat** deyince adım adım, sesli yönlendirir. Yoldan çıkarsanız yolu yeniden hesaplar. Ekran kapansa da sürer.
- **Söyleyin ya da yazın:** "Ankara Kalesi'ne götür", "en yakın eczane", "eve götür", "arabayı buraya park ettim",
  "arabam nerede", "İzmir'den Bursa'ya kaç kilometre?", "acil servise götür".

**İnternetsiz olduğu için bilemediği şeyler:** canlı trafik, yol kapanmaları, nöbetçi eczane, açılış saatlerinin bugünkü hâli.
Süreler yaklaşıktır; yoldaki levha ve polis her zaman Rick'ten önce gelir. Harita gönüllülerin çizdiği OpenStreetMap'ten
yapılır; bazı yerlerde eksik olabilir. Deprem **toplanma alanları** yalnız bazı illerde çizilmiştir: yakınınızda yoksa Rick bunu söyler,
resmî yeri e-Devlet'ten önceden öğrenin.

## 4b-2b. 🖱 Bilgisayarda: Rick açık programları kullansın

Telefon için bir sonraki bölüme bakın. Komutu yazabilir ya da mikrofona söyleyebilirsiniz. Rick, kendi penceresi dışında **en öndeki** pencerede çalışır.

| Ne istiyorsunuz? | Örnek |
|---|---|
| Basmak | "Kaydet düğmesine bas", "Hakkımızda linkine tıkla", "ilk videoyu aç", "2. sonucu aç" |
| Yazmak | "arama kutusuna ucuz bilet yaz ve ara", "Ad Soyad alanına … yaz", "buraya … yaz" (imleç neredeyse) |
| Gezinmek | "aşağı kaydır", "yorumlara in", "sayfanın başına çık", "tarayıcıda geri git", "yeni sekme aç", "tam ekran yap" |
| YouTube reklamı | "reklamı geç" (ekranda "Atla" düğmesi varken) |
| Yerini görmek | "kaydet düğmesi nerede göster" (halka çizer, basmaz) |
| Pencereler | "Chrome ile Word'ü yan yana koy", "pencereyi küçült", "Chrome'a geç", "Spotify'ı kapat" |
| Dosya açmak | "vergi dosyasını aç", "son indirdiğim PDF'i aç", "indirilenler klasörünü aç" |
| Bilgisayarın durumu | "bilgisayarın durumu nasıl", "diskte ne kadar yer kaldı", "ekran kartı ne durumda" |
| Sayfayı anlatmak | "bu sayfayı özetle" |
| Kendi komutunuz | "işe başla deyince Chrome aç, Spotify aç"; sonra yalnızca "işe başla". Liste: "komutlarım neler" |
| Göstererek öğretmek | "beni izle" deyin, işi bir kez yapın, "izlemeyi bitir" deyin |
| Birkaç adım birden | "Google'da Troya antik kenti ara, ilk sonucu aç ve özetle" |

- **Durdurmak:** Esc'e basın ya da "dur" deyin. Birkaç adımlı işte farenizi oynatmanız yeter.
- **Sorar:** gönderme, paylaşma ve kurma. **Ödeme ve silme** için sohbetteki **Evet** düğmesine elinizle basmanız gerekir; sesli "evet" sayılmaz.
- **Dokunmaz:** şifre alanları, şifre programları, komut pencereleri, yönetici izniyle açılmış pencereler, oyunların içi.
- "ne yaptın" yaptıklarını listeler, "geri al" son işi geri alır (kapatılan pencere ya da gönderilen mesaj geri gelmez).
- Tamamen kapatmak: Ayarlar → İnternet ve güvenlik → **Ekran kontrolü**, ya da "ekran kontrolünü kapat".
- Oyun açılınca Rick ekran kartının belleğini oyuna bırakır (Ayarlar → Beyin).
- Adıyla çağırmak ("Rick, aşağı kaydır"): Ayarlar → Ses ve dinleme → **Sürekli dinleme**. Kapalı gelir.

## 4b-2c. 🖱 Telefonda: Rick açık uygulamayı kullansın

Aynı komutlar telefonda da çalışır. Rick, **en son kullandığınız** uygulamada iş yapar; Rick'i açıp yazmanız ya da baloncuğa söylemeniz yeter.

**Bir kez izin verin** (Android bunu yalnız sizin elinizle açtırır):
1. Rick → Ayarlar → **İnternet ve güvenlik** → **"Ekran kontrolü iznini aç"**.
2. Listede (bazı telefonlarda "Yüklü uygulamalar" içinde) **"Rick ekran kontrolü"** → Aç.
3. "Kısıtlanmış ayar" uyarısı çıkarsa: Rick'teki **"Rick'in uygulama sayfası"** düğmesi → sağ üstteki **⋮** → **"Kısıtlanmış ayarlara izin ver"**, sonra 1. adımı yineleyin.

| Ne istiyorsunuz? | Örnek |
|---|---|
| Basmak, yazmak | "Paylaş düğmesine bas", "başlık alanına alışveriş listesi yaz" |
| Gezinmek | "yorumlara in", "aşağı kaydır", "geri", "ana ekrana dön", "YouTube'a geç" |
| YouTube reklamı | "reklamı geç" (ekranda "Atla" düğmesi varken) |
| Yerini görmek | "Ayarlar düğmesi nerede göster" (halka çizer, basmaz) |
| Sayfayı anlatmak | "bu sayfayı özetle" |
| İki uygulama birden | "YouTube ile Notlar'ı yan yana aç" (telefon izin veriyorsa) |
| Dosya açmak | "kira sözleşmesi dosyasını aç"; önce Ayarlar'da **"Dosya klasörü ekle"**. Android, İndirilenler klasörünün tamamını seçtirmez; içinde bir klasör seçin |
| Telefonun durumu | "telefonda ne kadar yer var", "telefonun durumu nasıl" |

- **Durdurmak:** ekrandaki **"Rick'i durdur"** düğmesi ya da "dur".
- **Sorar:** gönderme ve arama. **Ödeme ve silme** için **Evet** düğmesine elinizle basmanız gerekir.
- **Hiç bakmaz ve dokunmaz:** banka, ödeme, yatırım, şifre, e-Devlet, e-Nabız, telefonun ayarları, uygulama mağazası, şifre alanları. Telefon kilitliyken çalışmaz.
- Rick ekrana yalnız siz bir şey isteyince bakar; okuduğu telefondan çıkmaz.
- Bazı banka uygulamaları, bu izin açıkken uyarı gösterebilir ya da açılmayabilir. O zaman izni aynı yerden kapatın.

## 4b-3. 📱 ↔ 💻 Telefonu bilgisayara bağlamak (internetsiz)

Telefon ile PC **internet olmadan** konuşur. İki yol var; Rick hangisi varsa onu kullanır:

- **Hotspot / Wi-Fi (hızlı, sessiz — 1.25'ten itibaren):** İki cihaz aynı hotspot'a ya da aynı ev Wi-Fi'sine bağlıysa
  mesajlar oradan gider. Bip yok; cevap birkaç saniyede gelir, kesilmez, bağlantı ekranı kapalıyken de çalışır.
  Telefonda bunun için **Rick Kapı** (`rick-kapi.apk`) kurulu olmalı: telefondaki Rick'in kendisinin internet ya da
  ağ izni yoktur, yerel ağa yalnız Kapı çıkar, o da **yalnız eşleştiğiniz PC'ye**.
- **Bip sesleri (yedek):** Hotspot yoksa iki cihaz hoparlörden kısa bip sesleri çalar, öbürü mikrofonla dinler.
  Bipler önce kısık çalınır; karşı taraf duymazsa yükselir.

**Bir kez eşleştirin** (bu adım her zaman bip sesiyle olur; anahtar hiç gönderilmez)
1. Telefonda Rick → **＋** → **Bağlantı** satırına dokunun.
2. PC'de Rick → **＋** → **Bağlantı** → **Telefonu bağla**.
3. Telefonu PC'nin yanına koyun (bir karış), iki cihazın da sesi açık olsun. Birkaç saniye bip sesi duyulur.
   Ardından iki ekranda da **aynı 4 haneli kod** ve "Bağlandı" çıkar. Kodlar farklıysa "Bağlantıyı kes"e basıp
   tekrar deneyin.

**Hotspot'u açmak** (bir kez)
1. Telefonda hotspot'u açın ve PC'yi ona bağlayın (ya da iki cihazı aynı ev Wi-Fi'sine bağlayın).
2. **PC'de** bağlantı ekranında **"Hotspot için izin ver (bir kez yönetici onayı)"** düğmesine basın ve Windows'un
   sorusuna **Evet** deyin. Bu, Windows güvenlik duvarında yalnız **aynı yerel ağdan** ve yalnız **Rick'e gelen**
   bağlantılara izin verir; Rick'in internete çıkış engeli aynen kalır.
3. **Telefonda** Android 17 ve sonrasında bağlantı ekranı "Kapı'ya yerel ağ izni ver" derse düğmeye basıp izin
   verin. (Kapı eski sürümse onu da bu sürümle güncelleyin.)
4. İki ekranda da **"📶 Hotspot / Wi-Fi ile bağlı"** yazar. Artık bağlantı ekranını kapatabilirsiniz.

**Kullanmak**
- **PC'ye sor:** Sohbette "PC'ye sor: …" deyin ya da bağlantı ekranında soruyu yazıp "PC'ye sor"a basın. Hotspot
  bağlıysa ekran açılmaz; cevap telefonun sohbetine eklenir ve okunur. Hotspot yoksa bağlantı ekranı açılır ve
  bip kullanılır (iki tarafta da bağlantı ekranı açık olmalı).
- **Eşitle:** Hafıza ve yapılacaklar iki cihazda aynı olur. Sildikleriniz geri gelmez. Hotspot bağlanınca telefon
  bir kez kendiliğinden eşitler.
- **Duygular:** İki Rick kendi ruh hâlleriyle konuşur, birbirlerinin moralini fark eder, uzun aradan sonra
  birbirini özler. Bağlantı ekranında ikisinin de yüzü ve ruh hâli görünür.
- **Sesli konuşma:** Bağlantı ekranı açıkken iki cihaz ne konuştuklarını Rick'in sesiyle de söyler. İstemezseniz
  "🔊 Konuşmaları sesli söyle" anahtarını kapatın.
- **Hotspot'u kapatmak:** bağlantı ekranındaki "📶 Hotspot / Wi-Fi ile bağlan" anahtarı. Kapalıyken yalnız bip kullanılır.
- **Bağlantıyı kes:** İki tarafta da aynı adlı düğme. Karşı tarafa da haber verilir; duymadıysa orada da basın.

**Bip için:** PC'nin hoparlörü ve mikrofonu olmalı (Windows Ayarlar → Gizlilik ve güvenlik → Mikrofon → masaüstü
uygulamalarına izin). Gürültülü odada bir parça duyulmazsa cihaz onu kendiliğinden, daha yüksek sesle tekrar ister.
Ses yavaştır: bir cevap 20–40 saniye sürebilir. Ekranda "Bip sesini duyuyorum ama çözemiyorum" yazarsa cihazları
yaklaştırın, karşı tarafın sesini açın (çok yüksek değil), cihazları kumaş ya da yastık üstüne koymayın.

**İki cihazda da aynı sürüm olmalı.** Telefon daha önce eşleşmişse sorun değil: PC'de "Telefonu bağla"ya basınca
yeniden eşleşir.

**Hotspot bağlanmıyorsa:** iki cihaz gerçekten aynı ağda mı (PC telefonun hotspot'una bağlı mı)? PC'de Rick açık mı
ve "Hotspot için izin ver" yapıldı mı? Telefonda Kapı kurulu ve güncel mi? Bağlantı ekranındaki "PC'yi şimdi ara"
düğmesiyle tekrar deneyin. Bu arada her şey bip sesiyle çalışmaya devam eder.

## 4b-4. 🛠 Atölye: Rick'e program yazdırmak (internetsiz)

1. Rick → **＋** → **Atölye**.
2. Ne istediğinizi yazın: "Market listesi yap: ürün ekleyeyim, alınanları işaretleyeyim" ya da "Aylık bütçemi
   özetleyen bir Python programı". İsterseniz "Uygulama" ya da "Python" seçin, yoksa Rick seçer.
3. Rick programı yazar, kendi kendine dener ve hataları düzeltir. Bitince "Hazır, 6/6 test geçti" yazar ve
   program açılır. Dokunarak kullanın.
4. Değişiklik için alttaki kutuya yazın ("düğmeler daha büyük olsun"). Eski sürüme "Ayrıntılar → Sürümler →
   Geri al" ile dönersiniz. Kod da "Ayrıntılar"da durur.

Programlar kapalı bir kutuda çalışır: internete çıkamaz, başka siteye gidemez, telefonunuzun dosyalarına erişemez.
Dışarı çıkmaya çalışan bir program hiç açılmaz. Rick program yazarken başka uygulamaya geçebilirsiniz; telefonda
bildirim çıkar, PC'de pencereyi kapatırsanız Rick saatin yanındaki simgeye iner. Bitince haber verir. Python
programları bu sürümde yalnız Python'un kendi kütüphanesini kullanır. Yerel beyin Claude kadar güçlü değildir: en
iyi sonuç PC'de büyük modelle (Gemma 4 26B-A4B) alınır.

## 4b2. Sekmeler, Stüdyo ve rehber (v1.9)

Altta (PC'de solda) üç sekme var (v1.20'den beri): **Rick** (sohbet) · **Stüdyo** (çizim) · **Ayarlar**.
- **Sohbet (v1.21):** Sesle konuşurken küre ekranı doldurur. Yazmaya başlayınca ya da çizim isteyince küre küçülüp
  aşağı iner, konuşma mesajlaşma uygulaması gibi akar (siz sağda, Rick solda; yukarı kaydırıp hepsini okursunuz).
  Küçük küreye dokunup konuşun, büyük küre geri gelir. Sağ üstteki düğme iki görünüm arasında geçer.
- **Küreyi çekin:** büyük küreyi aşağı çekin, küçülür; küçük küreyi yukarı çekin, büyür ve yazarken de büyük kalır.
  Büyük küreyi **yukarı çekip bırakırsanız** Rick telefonda bildirim çubuğunda, PC'de saatin yanındaki simgede
  sürer: adıyla çağırınca dinler, sesli cevap verir. Bildirimdeki "Kapat" bunu bitirir, dokunmak Rick'i açar.
- **＋ düğmesi** (yazı kutusunun solunda): tüm araçlar. Üstte büyük kutular: Kamera, Video ve ses, Kitaplık,
  El kontrolü, Uyku modu, Belge ekle. Altta "Diğer": Acil durum, Resim seç, Kahve falı, Günlük brifing,
  Yapılacaklar, Bağlantı, Ev, El ile yönet.
- **Ayarlar** düz bir liste: Beyin, Modeller, Ses ve dinleme, Görünüm, Uyanış · Hakkımda, Öğrendikleri, Belgeler ·
  Ağ kaydı, İnternet ve güvenlik, Tam offline mod · Rick hakkında. Bir satıra dokunun; "‹ Ayarlar" ile geri dönün.

**Stüdyo:** Söyleyin, yazın ya da fotoğraf verin; Rick çizsin.
- **3D:** "Güneş sistemini çiz", "DNA'yı 3D çiz", "oksijen atomu çiz", "bir ev çiz". Parmağınızla (PC'de fareyle)
  döndürün ve yakınlaştırın. Hazır çizimler modelsiz, anında gelir.
- **Değiştirme:** "Mars'ı mavi yap", "Dünya'yı büyüt", "bahçeye havuz ekle", "gece yap", "durdur". ↶ geri alır.
- **Şema:** "Fotosentezi şemayla anlat" ya da "fikir -> taslak -> test".
- **Grafik:** "Elma 3, armut 5, muz 2 grafiği". Söylemediğiniz bir sayı "?" ile işaretlenir.
- **Fotoğraftan** (Stüdyo'da yazı kutusunun üstündeki düğme): Kâğıda çizdiğiniz şeyin fotoğrafını seçin; çizimdeki şekiller 3D'ye kalkar, iç içe olanlar öne
  çıkar. Bir fotoğraf seçerseniz renkli bir 3D kabartmaya dönüşür. İkisi de modelsiz çalışır. Görebilen bir model
  kuruluysa fotoğraftaki nesneleri tanıyıp ayrı ayrı çizer. Kendi çizginizi istiyorsanız "çizimimi kaldır",
  kabartma istiyorsanız "kabartma yap" yazın. En iyi sonuç için beyaz kâğıda koyu ya da renkli kalemle çizin ve
  yukarıdan, gölgesiz çekin.
- **Telefonda fotoğraf için en iyisi:** fotoğraftan çizdikten sonra çıkan "Derinlik modelini indir (55 MB)" düğmesine bir kez
  basın. Sonra seçtiğiniz fotoğraf gerçek 3D olur: yakın yerler öne çıkar, öndeki şey arka plandan ayrılır.
- **PNG** (resim) ya da **GLB** (3D model) olarak kaydedin: telefonda İndirilenler/Rick, PC'de Belgeler\Rick.
- Rick sekmesinde "… çiz" demeniz de yeter; Stüdyo kendiliğinden açılır.
- Her şey internetsiz çalışır (Three.js uygulamanın içinde). PC'de Windows'un WebView2 bileşeni kullanılır; o yoksa
  basit görünümle çizilir.

**Rehber:** "Evimin planını çizmek istiyorum ama nerede yapacağımı bilmiyorum" ya da "Model indirmeyi nereden
yaparım?" deyin. Rick yeri, ipucunu ve yolu gösterir. **Aç ve başlat** sizi oraya götürür. **Yerini göster**
basılacak sekmeyi parlatır ve adımları söyler. "Ne yapabilirim burada?" derseniz kısa bir tur açılır.

## 4c. Eğlenceli özellikler

- **El kontrolü:** ＋ → "El kontrolü" (bilgisayarda demo). İlk seferde küçük el/yüz takibi
  paketini indirin. ✋ ateş, ✋✋ mühür halkaları, 🤏 gezegen ("Rick, Mars yap"), ✊→✋ patlatma, ☝️☝️ şimşek, ☝️ ışık izi.
  Basılı tutun: 👍 dinle, ✌️ "bu ne?", ✊ sus. ⚙ ile efektleri tek tek kapatın, adınızı yazın (yüz kilidi).
- **Kahve falı:** ＋ → "Kahve falı" ile fincan fotoğrafını seçin (görebilen model gerekir).
- **＋ düğmesi:** acil durum, günlük brifing, yapılacaklar, kitaplık, bağlantı, ev, kamera, el kontrolü, uyku
  modu (v1.20'ye kadar Araçlar sekmesindeydi).
- **Günlük brifing:** "Rick, brifing ver" ya da "aydınlat beni": tarih, gün ışığı, yapılacaklar, okuduğunuz kitap, ev.
- **Yapılacaklar (✅):** "not al: süt al", "yapılacaklarım neler?", "fatura tamam".
- **Temalar:** Ayarlar → Görünüm: yedi tema, yazı boyutu, "Hareketi azalt".
- **Ev (🏠):** ışıklar ve kahve makineleri uygulamanın içinde canlandırılır: "bana bol köpüklü bir Türk kahvesi yap".
- **Kitaplık (📚):** "Kitaplığıma Davranış'ı ekle", "Oblomov'da 120. sayfadayım", raf fotoğrafından ekleme.
- **Uyku:** 5 dakika boşta kalınca uyur; iki kez alkışlayıp "uyan Rick" deyin (ya da ekrana iki kez dokunun).
  Ayarlar → Uyanış'tan alkış eşiğini ayarlayabilir, kendi gizli ritminizi kaydedebilirsiniz.
- **Mark 2:** Ayarlar → Ekran → Mark 2: yoğun HUD (bilgisayarın geniş ekranında tam hali).

## 5. Sık sorunlar

- **Mikrofon çalışmıyor / "Türkçe'yi internetsiz desteklemiyor":** Birçok telefonun kendi ses tanıması Türkçe'yi
  internetsiz yapamıyor. Sohbet ekranında çıkan **"Rick'in ses tanımasını indir (375 MB)"** düğmesine basın
  (onay + parmak izi/PIN). Bundan sonra Rick kendi ses tanımasını (Whisper) kullanır: ses kaydı telefonda
  çözülür, hiçbir yere gönderilmez. Mikrofona bir kez dokunun, konuşun; susunca kendisi durur.
- **Rick yazıyor ama sesli okumuyor:** Sohbette çıkan **"🔊 Rick'in sesini indir"** düğmesine basın ya da Modeller
  ekranından **yazgı** sesini (325 MB, en doğal ses), **Ahenk Cep** sesini (19 MB, hızlı ve duygulu) ya da eski **Piper Türkçe ses** paketini (67 MB) indirin; Rick kendi sesiyle konuşur. Hangi sesin konuşacağını Ayarlar → Ses'ten seçebilirsiniz. O zamana kadar telefonun internetsiz Türkçe sesi kullanılır (Ayarlar → Erişilebilirlik →
  Metin okuma'dan indirilebilir). Rick internet gerektiren sesleri bilerek kullanmaz.
- **Alkışla uyanmıyor / kendiliğinden uyanıyor:** Ayarlar → Uyanış → Kalibre et: bir kez alkışlayınca nokta yanmalı,
  konuşunca yanmamalı. Gerekirse eşiği değiştirin.
- **Bilgisayarda indirme "UAC onayı verilmedi" diyor:** Güvenlik duvarı açıkken her indirme için Windows'un
  yönetici onayına **Evet** demeniz gerekir.
- **Bilgisayarda bellek dolu kalıyor / "Rick zaten açık" diyor:** Rick kapanınca beyin programı da kapanır (Rick
  çökse ya da Görev Yöneticisi'nden kapatılsa bile). Eski bir sürümden arkada kalan beyin programını Rick bir sonraki
  açılışta kendisi kapatır. "Rick zaten açık" diyorsa Rick görev çubuğunda ya da saatin yanındaki simgelerde açıktır.
- **"Kapı yüklü değil":** `rick-kapi.apk`'yı kurun ya da bölüm 4'teki yolu kullanın.
- **Kapı kurulu ama "Kapı servisine bağlanılamadı":** İki APK'nın aynı sürümden olduğundan emin olun. Biri
  test anahtarıyla, diğeri kendi anahtarınızla imzalıysa birlikte çalışmazlar — ikisini de silip aynı sürümün
  ikisini birden kurun.
- **"Ekran kilidi ayarlı değil":** Güvenlik için onaylar parmak izi/PIN gerektirir. Telefonda bir ekran kilidi ayarlayın.
- **Güncellerken "uygulama yüklenmedi":** Önceki sürüm farklı bir anahtarla imzalanmış olabilir. Eskisini
  kaldırıp yenisini kurun. Kaldırırken Android "Uygulama verileri saklansın mı?" diye sorarsa **evet** deyin:
  modeller telefonda kalır. (Sormazsa modelleri yeniden indirmemek için önce bölüm 4'teki **Klasörde bul** yolunu
  kullanın.) Normalde güncellemeyi eskisini kaldırmadan kurun; güncelleme hiçbir dosyayı silmez.
- **Resim çizerken ekran kapandı:** Rick çizmeyi sürdürür (bildirimde "Rick resim çiziyor" yazar), bitince haber
  verir. Telefon yine de Rick'i kapatırsa Stüdyo'da "Yarım kalan çizim — Yeniden çiz" çıkar.
- **Yazılar ekrana sığmıyor:** Telefonda büyük yazı ayarı açıksa Rick düğmeleri yazı kutusunun altına alır.
  Rick'in kendi yazı boyutu: Ayarlar → Görünüm.

## 6. Gizlilik garantileri ve nasıl kontrol edilir

- **Telefondaki Rick'in internet izni yoktur.** Kontrol: Ayarlar → Uygulamalar → Rick → İzinler (ya da
  "Uygulama ayrıntıları" altındaki tüm izinler). Listede **"İnternet"/"Ağ erişimi" bulunmaz**. Bu kural her
  derlemede otomatik denetlenir (`tools/check-no-internet.sh`); izin sızarsa sürüm hiç oluşmaz.
- **İnternete çıkabilen tek parça Rick Kapı'dır.** Kendi başına hiçbir şey yapmaz; yalnızca siz Rick'te
  onay verdiğinizde, yalnızca listedeki sitelerden (huggingface.co, download.kiwix.org, github.com ve bunların
  indirme sunucuları), yalnızca model/veri dosyalarını (`.litertlm .onnx .gguf .zim .tar.bz2 .json .txt .task .tflite .safetensors .rickmap`)
  indirir; ayrıca sizin onayladığınız tek tek Wikipedia aramalarını (`tr.wikipedia.org`) yapar.
  `.apk .exe .so .jar` gibi çalıştırılabilir dosyaları asla indirmez. Bağlantılar sertifika
  sabitlemeli HTTPS'tir. Kapı'yı kaldırırsanız Rick tamamen çevrimdışı çalışmaya devam eder.
  Bir işi daha vardır (1.25): telefon ↔ PC bağlantısında, aynı hotspot ya da Wi-Fi'deki **eşleştiğiniz PC'ye**
  Rick'in şifrelediği mesajları taşır. Yalnız yerel ağ adreslerine (192.168…, 10…, 172.16–31…), yalnız Rick'in
  bağlantı noktasına (47313); internete değil. Rick'in kendisine yalnız telefon içi bir boru verir, ağ soketi değil.
- **Her indirilen dosya doğrulanır:** SHA-256 özeti, uygulamanın içine gömülü `models.lock.json` ile karşılaştırılır
  (Kapı bir kez, Rick bir kez daha). Uyuşmazsa dosya **kullanılmaz** ve kırmızı uyarı gösterilir. Rick dosyayı
  kendiliğinden silmez (büyük dosyaları tekrar indirmek zor): **Ayarlar → Modeller → Hatalı dosyalar** altında
  durur, isterseniz oradan silersiniz.
- **Her ağ olayı kayıt altındadır:** Rick → **Ayarlar → Ağ kaydı**: zaman, alan adı, bayt, onay şekli.
- **Konumunuz cihazdan çıkmaz.** Konum izni yalnız haritayı ilk kullandığınızda sorulur. Rick konumu yalnız harita açıkken,
  siz "neredeyim" gibi bir şey sorduğunuzda ve yol tarifi sürerken okur; geçmişini tutmaz. Yol tarifi sürerken telefonun
  bildirim çubuğunda bir bildirim durur, oradaki **Bitir** ile kapanır. Kaydettiğiniz ev, iş ve park yeri şifreli saklanır.
- **Telemetri, analitik, reklam ve çökme raporu yoktur.** Hazır bileşenlerin yanında gelen istatistik kodu da sökülür ya da kapatılır, dosyalar yayından önce virüs taramasından geçer. Yedekleme/cihazlar arası aktarım da kapalıdır.
- **Hafıza, belgeler, kitaplık, ayarlar ve ağ kaydı şifrelidir** (AES-256-GCM). Telefonda anahtar Android Keystore'da
  üretilir ve dışarı çıkamaz; bilgisayarda anahtar Windows hesabınıza bağlı (DPAPI). Kamera görüntüleri hiçbir yere
  kaydedilmez; yüz kilidi tanıma değil yalnızca yüz algılamadır.
- **Bilgisayarda güvenlik duvarı:** Rick.exe, llama-server, kiwix-serve ve diğer programlar için dışarı çıkış engeli.
  Hotspot bağlantısını açarsanız (bölüm 4b-3) iki **gelen** kural daha eklenir ("Rick - telefon baglantisi TCP/UDP"):
  yalnız yerel ağdan, yalnız 47313 numaralı bağlantı noktasına, yalnız Rick.exe'ye. Dışarı çıkış engeli değişmez.
  Kontrol: Başlat → "Windows Defender Güvenlik Duvarı ve Gelişmiş Güvenlik" → Giden Kurallar → "Rick - …" kuralları.
- **İnternette arama yalnızca izninizle:** Bir bilgi kütüphanede yoksa Rick "internette, Wikipedia'da bakayım mı?"
  diye sorar. "Evet" derseniz önce dışarı gidecek tek metni (yalnızca arama kelimeleri, ör. "Atatürk") gösterir,
  sonra parmak izi/PIN (bilgisayarda UAC) onayı ister. Bir onay = tek arama. Yalnızca `tr.wikipedia.org` sorulur;
  hafızanız, sohbetiniz ve belgeleriniz gönderilmez. Kapatmak için: Ayarlar → "Kütüphanede yoksa internette
  bakmayı teklif et". Bu özellik için Kapı'nın 1.1 sürümü gerekir.
- **"Tam offline mod"** (Ayarlar) açıkken hiçbir indirme ve internet araması yapılmaz.

### Bu güvenceler nasıl denetleniyor?

Her değişiklikte GitHub otomatik olarak şunları yapar; biri bile başarısız olursa sürüm yayımlanmaz:
- Telefon uygulamasının izinlerini APK'dan okur; "İnternet" görürse durur.
- Gerçek bir Android emülatöründe iki uygulamayı kurar, Android'in verdiği izinleri okur, Rick'i açar,
  "saat kaç" diye sorar ve Kapı üzerinden en küçük modeli (Türkçe ses, 67 MB) gerçekten indirip iki kez
  doğrular.
- Bilgisayar arayüzünü baştan sona gezen bir test çalıştırır (sihirbaz, sohbet, onay ekranı, ağ kaydı).
- İndirme kurallarını (izinli siteler, yasak dosya türleri, boyut sınırı, sertifika sabitleme, yarıda kalan
  indirmeyi sürdürme, bozuk dosyayı silme) ve "dış içerik okunduktan sonra hafıza değiştirilemez" kuralını
  ayrı ayrı test eder.

## 7. İmza anahtarı (isteğe bağlı, bir kez yapılır)

Release'deki APK'lar, sizin anahtarınız tanımlanmadıysa depodaki **herkese açık test anahtarıyla**
(`ci-test.keystore`) imzalanır ve sürüm notunda "test anahtarıyla imzalı" yazar. Kendi anahtarınızı tanımlamak için:

1. Bilgisayarda bir anahtar dosyası oluşturun (Java'nın `keytool` aracı Android Studio ile gelir):
   `keytool -genkeypair -keystore jarvis.jks -alias jarvis -keyalg RSA -keysize 3072 -validity 10000`
   Sorulan şifreyi bir yere not edin.
2. Dosyayı metne çevirin. Windows PowerShell'de:
   `[Convert]::ToBase64String([IO.File]::ReadAllBytes("jarvis.jks")) | Set-Clipboard`
   (metin panoya kopyalanır).
3. GitHub'da depo sayfası → **Settings** → **Secrets and variables** → **Actions** → **New repository secret**
   ile şu dördünü ekleyin:
   - `ANDROID_KEYSTORE_BASE64` → panodaki metin
   - `ANDROID_KEYSTORE_PASSWORD` → anahtar deposu şifresi
   - `ANDROID_KEY_ALIAS` → `jarvis`
   - `ANDROID_KEY_PASSWORD` → anahtar şifresi (aynıysa aynısını yazın)
4. Bundan sonraki sürümler sizin anahtarınızla imzalanır. `jarvis.jks` dosyasını ve şifreyi kaybetmeyin;
   kaybederseniz güncellemeler eski kurulumun üzerine kurulamaz.

## 8. Sürümü yayımlamak (tek seferlik tıklama)

Kurulum dosyaları her yeni sürüm etiketinde otomatik üretilir. Yeni bir sürüm yayımlamak için:
1. GitHub'da depo sayfası → sağdaki **Releases** → **Draft a new release** (ya da "Create a new release").
2. **Choose a tag** kutusuna `v0.1.0` yazın → **Create new tag: v0.1.0 on publish**.
3. **Target** olarak geliştirme dalını (`claude/new-session-2w03vz`) ya da birleştirildiyse `main`'i seçin.
4. **Publish release**'e basın. Birkaç dakika içinde `rick.apk`, `rick-kapi.apk`, `Rick-Setup-0.1.0.msi`,
   `models.lock.json` ve `SHA256SUMS.txt` bu sürüme kendiliğinden eklenir ve sürüm notu yazılır
   (Actions sekmesinde "release" iş akışını izleyebilirsiniz).

## 9. Lisanslar ve modeller

| Bileşen | Kaynak | Lisans |
|---|---|---|
| Gemma 4 E4B / E2B (LiteRT-LM) | `litert-community` (Hugging Face) | Apache-2.0 |
| Qwen 3.5 9B Q4_K_M (GGUF) | `unsloth/Qwen3.5-9B-GGUF` | Apache-2.0 |
| Gemma 4 E4B Q4_0 (GGUF) | `ggml-org/gemma-4-E4B-it-GGUF` | Apache-2.0 |
| Gemma 4 12B (LiteRT-LM, telefonda isteğe bağlı) | `litert-community/gemma-4-12B-it-litert-lm` | Apache-2.0 |
| Gemma 4 12B QAT Q4_0 ve Gemma 4 26B-A4B QAT Q4_0 (GGUF, PC'de isteğe bağlı) | `google/gemma-4-12B-it-qat-q4_0-gguf`, `google/gemma-4-26B-A4B-it-qat-q4_0-gguf` (Google'ın kendi dosyaları) | Apache-2.0 |
| Qwen 3.5 4B Q4_K_M, Qwen4 35B-A3B UD-Q2_K_XL (GGUF, PC'de isteğe bağlı) | `unsloth/Qwen3.5-4B-GGUF`, `unsloth/Qwen4-35B-A3B-GGUF` | Apache-2.0 |
| Whisper small (sherpa-onnx) | `csukuangfj/sherpa-onnx-whisper-small` | MIT (OpenAI Whisper) |
| yazgı-tts-1 (Rick'in ana sesi) | `erkamk/yazgi-tts-1` (Hugging Face, revizyon `87c89ad8`); cihaza yalnız ağırlık baytları iner, grafikler Rick'in kendi aktarımı (`tools/yazgi`) | Apache-2.0. Ses yapaydır, gerçek bir kişinin sesi değildir. |
| Ahenk Cep (ikinci ses) | `ozgurguler/ahenk-cep-tr` (Hugging Face); EMA Lightning (`canberkkkkkk/ema-lightning`, Apache-2.0) tabanlı | CC BY 4.0. Atıf: "Ahenk Cep, Ahenk (https://github.com/ozguradmin/ahenk-turkish-tts), CC BY 4.0"; Alania Turkish Synthetic Speech ve Alania Turkish Domain Text by PatientDesk AI, CC BY 4.0. Ses yapaydır, gerçek bir kişinin sesi değildir. |
| Video modeli Self-Forcing (Wan 2.1 T2V 1.3B, Q8_0 GGUF) | `Nichonauta/Self-Forcing2.1-T2V-1.3B-GGUF`; ağırlıklar yazarların `gdhe17/Self-Forcing` dosyasıyla birebir karşılaştırıldı (D76) | Yazarlar Apache-2.0 diyor, GGUF deposu ve `self-forcing` organizasyonu CC BY-NC-SA 4.0 diyor: **yalnız kişisel, ticari olmayan kullanım**. |
| Video metin kodlayıcı umT5-XXL (Q3_K_S GGUF), Wan 2.1 VAE | `city96/umt5-xxl-encoder-gguf`, `Comfy-Org/Wan_2.1_ComfyUI_repackaged` | Apache-2.0 |
| Z-Image-Turbo (en iyi resim modeli, Q4_K GGUF) | `leejet/Z-Image-Turbo-GGUF` (stable-diffusion.cpp'nin yazarı; aslı Tongyi-MAI/Z-Image-Turbo) | Apache-2.0 |
| Z-Image metin kodlayıcısı Qwen3 4B Instruct 2507 (Q4_K_M GGUF), FLUX VAE | `unsloth/Qwen3-4B-Instruct-2507-GGUF`, `Comfy-Org/Z-Image-Turbo` | Apache-2.0 |
| FLUX.2 klein 4B (fotoğraf düzenleme, Q4_0 GGUF; yalnız PC) ve FLUX.2 VAE | `leejet/FLUX.2-klein-4B-GGUF` (aslı black-forest-labs/FLUX.2-klein-4B), `Comfy-Org/Flux-2-Klein-4B` | Apache-2.0 |
| TAEHV (küçük video çözücü) | `OzzyGT/taew2_1` (aslı `madebyollin/taehv`) | MIT |
| Piper `tr_TR-dfki-medium` | `k2-fsa/sherpa-onnx` `tts-models` (kaynak: `rhasspy/piper-voices`) | piper-voices deposu MIT; sesin eğitim verisi DFKI'nin Türkçe ses verisidir — ayrıntı için model kartına bakın: <https://huggingface.co/rhasspy/piper-voices/blob/main/tr/tr_TR/dfki/medium/MODEL_CARD> |
| Türkçe Wikipedia (ZIM) | Kiwix | CC BY-SA 4.0 |
| MDWiki (ZIM) | Kiwix / mdwiki.org | CC BY-SA 4.0 |
| iFixit Türkçe (ZIM) | Kiwix / iFixit | CC BY-NC-SA 3.0 (ticari olmayan kullanım) |
| Appropedia (ZIM) | Kiwix / appropedia.org | CC BY-SA 4.0 |
| Vikikitap Türkçe (ZIM) | Kiwix / Wikibooks | CC BY-SA 4.0 |
| Qwen4 35B-A3B, Dimensity 9500 için derlenmiş (telefonda isteğe bağlı) | `charlesnchr/Qwen4-35B-A3B-Dimensity-9500`, revizyon `05c5cc6e`; sözcük listesi `Qwen/Qwen4-35B-A3B` | Ağırlıklar Apache 2.0. Derlenmiş ağlara MediaTek'in derleyici lisansı uygulanabilir: uygulamada yoktur, siz indirirsiniz |
| mediatek-npu-engine (35B'nin motoru, uygulamanın içinde) | `charlesnchr/mediatek-npu-engine` commit `91b11e38`, derlenirken kaynaktan yapılır (D169) | MIT |
| llama.cpp: PC'de `llama-server`; telefonda 26B'nin motoru (uygulamanın içinde, derlenirken kaynaktan yapılır, D176) | `ggml-org/llama.cpp` b12977 | MIT |
| Ekran yardımcısı (`rick-eller.exe`, uygulamanın içinde) | bu depo, `desktopApp/hands/RickHands.cs`; düğmeyi yeniden bulma yöntemi `saadkamal/opensky`'dan | OpenSky MIT, © 2026 Saad Kamal and Opensky contributors |
| JNA (Windows iş nesnesi, D134) | `java-native-access/jna` | Apache 2.0 (LGPL 2.1 ile çift lisans) |
| kiwix-tools | Kiwix | GPL-3.0 |
| Türkiye haritası (`.rickmap`; Geofabrik'in Türkiye verisinden `:mapmaker` ile üretilir) | OpenStreetMap | Veri © OpenStreetMap katkıcıları, ODbL 1.0 (https://www.openstreetmap.org/copyright); harita dosyası da ODbL 1.0 ile sunulur |
| Dünya küresindeki kıyı çizgileri | Natural Earth (`world-atlas` 2.0.2 ile) | Kamu malı |
| Harita simgeleri | Google Material Icons / Symbols | Apache-2.0 |
| FFmpeg 9.1 (yalnızca PC; video ve ses dosyalarını okur) | `BtbN/FFmpeg-Builds` (aylık kalıcı derleme, LGPL sürümü) | LGPL-2.1 |
| Pyodide 314.0.8 (Atölye'de Python; uygulamanın içinde gelir) | `pyodide/pyodide` GitHub Releases, SHA-256 kilitli | MPL-2.0 (CPython: PSF lisansı) |
| MediaPipe el/yüz modelleri (hand_landmarker, BlazeFace) | Google (`storage.googleapis.com/mediapipe-models`) | Apache-2.0 |
| Görme eklentileri (mmproj GGUF) | `unsloth` / `ggml-org` | Apache-2.0 |
| Chatterbox çok dilli (ses öğrenme; ONNX, 4-bit dil modeli) | `onnx-community/chatterbox-multilingual-ONNX` (aslı Resemble AI `chatterbox`), revizyon `452d3f43` | MIT. Öğrenilen sesle yapılan her dosyaya "Yapay ses" notu yazılır. |
| Wav2Lip GAN (dudak senkronu, ONNX; yalnız PC) | `bluefoxcreation/Wav2lip-Onnx` (aslı Rudrabha/Wav2Lip); ağırlıklar yazarların dosyasıyla birebir karşılaştırıldı (D110) | **Yalnız kişisel / araştırma, ticari olmayan kullanım.** Yapılan videolara "yapay" notu yazılır. |
| YuNet yüz bulma (ONNX) | `opencv/face_detection_yunet` | MIT |
| ACE-Step 1.5 (şarkı yapma; GGUF, 4 dosya; yalnız PC) | `Serveurperso/ACE-Step-1.5-GGUF` (aslı ACE Studio + StepFun `ACE-Step-1.5`), revizyon `666ac702` | MIT |
| acestep.cpp (müzik motoru, uygulamanın içinde) | `ServeurpersoCom/acestep.cpp` commit `dea01b49`, CI'da kaynaktan derlenir (D111) | MIT |
| GTCRN gürültü temizleyici, CAM++ konuşmacı modeli (ONNX; "yalnız benim sesim", "kim konuştu") | `k2-fsa/sherpa-onnx` GitHub sürümleri (CAM++: 3D-Speaker) | MIT; Apache-2.0 |
| Smart Turn v3.2 (sözün bittiğini anlama, ONNX) | `pipecat-ai/smart-turn-v3` (Hugging Face), revizyon `f766f81d` | BSD-2-Clause |
| Tesseract 5.5.3 + Leptonica (fotoğraftaki yazıyı okuma; uygulamanın içinde gelir) | `org.bytedeco:tesseract` / `leptonica` / `javacpp` (Maven Central) | Apache-2.0; Leptonica BSD-2; JavaCPP Apache-2.0 / GPLv2+CE |
| Tesseract'ın 14 dil dosyası: Türkçe, İngilizce, Almanca, Fransızca, İspanyolca, İtalyanca, Portekizce, Rusça, Yunanca, Arapça, Farsça, Çince, Japonca, Korece (uygulamanın içinde gelir) | `tesseract-ocr/tessdata_fast` 4.1.0, SHA-256 kilitli | Apache-2.0 |
| Zemberek (Türkçe kelime kökleri ve harf düzeltme; uygulamanın içinde gelir) | kod 0.17.1 (`ahmetaa/maven-repo`), sözlükler 0.22.0 (`io.github.ahmetaa`, Maven Central), SHA-256 kilitli | Apache-2.0 |
| ANTLR 4.7.2 çalışma kitaplığı ve Guava (Zemberek için) | `org.antlr:antlr4-runtime`, `com.google.guava:guava` (Maven Central) | BSD-3-Clause; Guava Apache-2.0 |
| balbal-v2 (Türkçe ses tanıma, ONNX) — *Speech recognition by balbal-v2 (Eray Yapağcı). Powered by balbal: https://github.com/erayyap/balbal* | `erayyapagci/balbal-v2` (Hugging Face), revizyon `9c1deb3d`; sayı yazımı balbal'ın `itn.py` dosyasından aktarıldı (Apache-2.0) | balbal Community License 1.1 (kişisel ve ticari olmayan kullanım serbest; "balbal-v2 by Eray Yapağcı, licensed under the balbal Community License 1.1"). Ses kodlayıcısı NVIDIA stt_en_conformer_ctc_small'dan türetilmiştir (CC BY 4.0). |
| EmbeddingGemma 2 (belgelerde anlamla arama, ONNX 4 bit) | `onnx-community/embeddinggemma-2-ONNX` (Hugging Face), revizyon `daa72c51` | Apache-2.0 |

Kesin sürümler, adresler ve SHA-256 özetleri: [`models.lock.json`](models.lock.json).

---

**Geliştirme:** görev tanımı [`CLAUDE.md`](CLAUDE.md), plan [`docs/PLAN.md`](docs/PLAN.md), kararlar
[`docs/DECISIONS.md`](docs/DECISIONS.md), değişiklik notları [`docs/changelog/`](docs/changelog/).
