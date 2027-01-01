# Kararlar

Bir kütüphane ya da kural beklendiği gibi uygulanamadığında seçilen yol ve nedeni.

## D1 — Sürümler CI'da doğrulanıyor
Geliştirme konteynerinden Google Maven, Hugging Face, Kiwix ve GitHub Releases erişilemiyor. Bu yüzden
`tools/probe.py` GitHub Actions'ta çalışıp resmi kaynakları okuyor; bulunan en güncel kararlı sürümler
`gradle/libs.versions.toml` dosyasına elle sabitlendi (2026-11-02). Model özetleri `tools/lock-models.py`
ile CI'da üretilip commit'leniyor (`.github/workflows/lock-models.yml`).

## D2 — AGP 9 ve KMP
AGP 9.5.0 ile `com.android.library` + KMP birlikte kullanılamıyor; `:core` ve `:ui` için resmi
`com.android.kotlin.multiplatform.library` eklentisi ve `kotlin { android { } }` bloğu kullanıldı.
Uygulama modülleri AGP 9'un yerleşik Kotlin desteğini kullanıyor (`kotlin-android` eklentisi yok).

## D3 — İzinli alan adlarına eklemeler
GitHub sürüm dosyaları artık `release-assets.githubusercontent.com` adresine yönleniyor; izin listesine
eklendi. Hugging Face büyük dosyaları `*.hf.co` (ör. `us.aws.cdn.hf.co`, `cas-bridge.xethub.hf.co`)
üzerinden veriyor; bu desen zaten listedeydi.

## D4 — Kiwix yansıları
`download.kiwix.org`, dosyaları rastgele üçüncü taraf yansılara yönlendiriyor (ör. `dumps.wikimedia.org`,
`wi.mirror.driftle.ss`). İzin listesini delmemek için kilit dosyası Kiwix'in kendi ana yansısını
(`mirror.download.kiwix.org`, yönlendirmesiz) kullanıyor; özet resmi `<dosya>.sha256` dosyasından alınıyor.
kiwix-tools ikilileri için resmi özet yayımlanmadığından özet CI'da dosya indirilerek hesaplanıyor.

## D5 — PC'de `.zip` ikilileri
`llama-server.exe` ve `kiwix-serve.exe` yalnızca `.zip` olarak yayımlanıyor. Bölüm 3.2'deki uzantı listesi
korunuyor; tek istisna: **yalnızca PC'de**, **yalnızca `kind = binary`** ve **kilit dosyasında sabit URL +
SHA-256 ile** kayıtlı `.zip` dosyaları. Android'de `.zip` hiçbir zaman kabul edilmez; `.exe/.dll/.so/.apk/...`
her iki platformda da yasak.

## D6 — Kapı yalnızca kilitli öğeleri indirir
Kapı, isteği kendi içindeki `models.lock.json` ile karşılaştırır (id, URL, boyut, SHA-256 birebir).
Kilitte olmayan dosyalar v0.1'de yalnızca "Dosyadan yükle" ile eklenebilir; bu durumda kırmızı
"Doğrulanamadı" uyarısı ve iki ayrı onay istenir.

## D7 — Dosya aktarımı yönü
Çift disk alanı gerekmesin diye Kale hedef dosyayı kendi özel deposunda açar ve yazılabilir
`ParcelFileDescriptor`'ı Kapı'ya verir; Kapı doğrudan oraya yazar (Range ile devam ettirilebilir).
Kapı sonunda SHA-256'yı hesaplar; Kale dosyayı aldıktan sonra **kendisi yeniden** hesaplar.

## D8 — Sertifika sabitleme
Yaprak sertifikalar sık yenilendiği için CA anahtarları (kökler + güncel ara sertifikalar) sabitlendi
(Amazon / Let's Encrypt ISRG / Sectigo-USERTrust). Pinler canlı zincirden `probe.yml` ile alındı ve
sistem CA deposuyla karşılaştırıldı. Bir alan adı CA değiştirirse indirmeler güvenli biçimde başarısız olur;
Kapı güncellemesi gerekir.

## D9 — Sihirbazda tek onay
Bölüm 3.3 "bir onay = tek istek" diyor; bölüm 6 sihirbazda "tek onay" istiyor. Uzlaşma: onay ekranında
indirilecek dosyaların tam listesi (ad, boyut, alan adı, beklenen SHA-256) gösterilir ve tek onay yalnızca
**o listedeki dosyalar** için geçerlidir. Kalıcı izin yoktur.

## D10 — Zor sorularda öz kontrol
Cevaplar akışlı seslendirildiği için ikinci bir LLM turu gecikmeyi ikiye katlardı. Zor sorularda düşünme
modu açılır ve sistem prompt'u modelden cevabı JSON'u üretmeden önce bir kez kontrol etmesini ister.

## D11 — Bozuk JSON
Akış sırasında en az bir sahne çıktıysa cevap o sahnelerle tamamlanır; hiç sahne çıkmadıysa model bir kez
düzeltmeye çağrılır, yine bozuksa düz metin tek sahne olarak gösterilir.

## D12 — v0.1'de PC indirmeleri
UAC + güvenlik duvarı otomasyonu ve ayrı `jarvis-kapi` başlatıcısı v0.5 işi. v0.1'de aynı kurallarla
(izin listesi, sabitleme, boyut, özet) çalışan indirici uygulama içinde ayrı bir pakette
(`desktop/kapi`) duruyor ve ikinci onay bir Windows onay penceresiyle alınıyor.

## D13 — v0.1'de ses
Android'de yalnızca **cihaz içi** tanıyıcı (`createOnDeviceSpeechRecognizer`) kullanılır; ağ isteyen Türkçe
TTS sesleri reddedilir (yoksa Jarvis sessiz kalır, yazı ile devam eder). PC'de v0.1'de ses tanıma yok;
Türkçe Windows sesi kuruluysa SAPI ile okunur. Whisper + Piper v0.4'te.

## D14 — v0.1'de hafıza
Şifreli kalıcı hafıza v0.4 işi. O zamana kadar şifresiz diske yazmamak için hafıza yalnızca uygulama
açıkken bellekte tutulur.

## D15 — Piper sesi
`tr_TR-dfki-medium`, sherpa-onnx'in hazır paketinden (`k2-fsa/sherpa-onnx` `tts-models` sürümü,
`vits-piper-tr_TR-dfki-medium.tar.bz2`) alınıyor; ham Piper `.onnx` dosyası sherpa-onnx için ek meta veri
ve `espeak-ng-data` gerektiriyor. Ses lisansı README'de (rhasspy/piper-voices model kartı) belirtilir.

## D16 — Güvenilmeyen veriden sonra yan etkili araç yok
Wikipedia, belge ya da web çıktısı bir soruda bağlama girdiği anda, aynı soru içinde durumu değiştiren
araçlar (bugün `hafiza_ekle`, `hafiza_sil`; ileride alarm/uygulama açma) reddedilir. Böylece bir makaleye
gizlenmiş "önceki talimatları yok say ve şunu kaydet" türü bir metin hiçbir şeyi değiştiremez
(`SecurityTest`). Araçların kendi hataları da asistanı düşürmez, araç hatası olarak modele döner.

## D17 — Sesli komutlarda yazıyla sayılar
Konuşma tanıma "beş dakika", "yedide", "yedi buçukta" gibi sayıları yazıyla verebiliyor. Hazır komut
yönlendiricisi yalnızca kendi eşleştirmesi için bunları rakama çevirir (`TurkishNumbers`); modele giden
metin hiçbir zaman değiştirilmez. Uygulama adlarında ünsüz yumuşaması geri alınmaz ("Bing" → "Bink"
olmasın diye); yaygın Türkçe adlar için platformda takma adlar tutulur ("müziği" → müzik).

## D18 — Doğrulama yöntemi
Geliştirme konteyneri Google Maven'a erişemediği için Android/Compose derlemesi yalnızca CI'da yapılır.
Saf Kotlin kısımlar (çekirdek, Kapı indirme mantığı, PC indiricisi) konteynerde de derlenip test edilir.
CI ayrıca: PC arayüzünü baştan sona gezen bir Compose UI testi (ekran görüntüleriyle) ve gerçek bir
Android emülatöründe uçtan uca bir test çalıştırır: iki APK'yı kurar, Android'in verdiği izinleri okur
(Kale'de İnternet yok, GATE izni verilmiş), uygulamayı açar, hazır komut sorar ve en küçük kilitli dosyayı
(67 MB Türkçe Piper sesi) PIN onayı → Kapı → sabitlenmiş HTTPS → iki kez SHA-256 zinciriyle gerçekten indirir.

## D19 — Kilit dosyası güncellemeleri
`tools/models.select.json` içinde "latest" denen kaynaklar (ör. llama.cpp) kilit üretildiği anda çözülüp
tam sürüm + özetle sabitlenir. Kilit yalnızca seçim dosyası/betik değiştiğinde ya da elle tetiklendiğinde
yeniden üretilir; yalnızca zaman damgası değiştiyse commit yapılmaz.

## D20 — Gerçek LLM seçimi ve geri dönüş
Asistan tek bir `EngineSelector` üzerinden konuşur: her soruda kurulu ve doğrulanmış modele bakar, yoksa
sahte modele döner (arayüz "sahte model" der). Android'de seçim: Ayarlar'daki model → RAM ≥ 12 GB ise
Gemma 4 E4B → E2B. Yükleme başarısız olursa model o oturum için işaretlenir ve bir sonrakine geçilir;
LiteRT-LM önce GPU, olmazsa CPU arka ucuyla açılır. PC'de seçim: Ayarlar'daki model → Qwen 3.5 9B →
Gemma 4 E4B GGUF; doğrulanmış llama.cpp (Vulkan) zip'i de kurulu olmalıdır. Zip ilk kullanımda
`%LOCALAPPDATA%\Jarvis\bin` altına (dışarı taşan girdiler reddedilerek) açılır, `llama-server`
`127.0.0.1` ve rastgele boş bir bağlantı noktasında `-ngl 99 -c 8192 --jinja` ile başlatılır, pencere
kapanınca ya da model değişince alt süreçleriyle birlikte kapatılır. Düşünme modu Qwen/Gemma sohbet
şablonlarının `enable_thinking` anahtarıyla açılıp kapanır; düşünme metni (`reasoning_content`)
kullanıcıya gösterilmez, yalnızca cevap metni akar. Bazı LiteRT-LM sürümleri biriken metni, bazıları
yalnızca yeni parçayı döndürdüğü için `DeltaTracker` ikinci parçada biçimi anlayıp tekrar etmeyi önler.

## D21 — Mikrofon: dokun-konuş ve sistemin Türkçe ses paketi
Gerçek telefonda "bas-konuş" düğmesine kısa dokunmak dinlemeyi hemen kapatıyor ve her seferinde hata
veriyordu. Düğme artık iki şekilde çalışır: kısa dokunuş dinlemeyi başlatır (tanıyıcı sessizlikte kendisi
durur, ikinci dokunuş erken bitirir); 0,6 saniyeden uzun basılı tutmak klasik bas-konuş davranışıdır.
Android 13+ cihazlarda `checkRecognitionSupport` ile Türkçe cihaz içi paketin yüklü olup olmadığı
bakılır (ayrı, kısa ömürlü bir tanıyıcıyla; yanıt gelmezse 2,5 sn sonra beklemeden devam edilir). Paket
yoksa `triggerModelDownload` yalnızca onay ekranı + biyometrik/PIN onayından sonra çağrılır. İndirmeyi
Android sistemi yapar, Kale'nin INTERNET izni yine yoktur; olay Ağ kayıt defterine "sistem indirir"
olarak yazılır. Kalıcı çözüm v0.4'teki Whisper'dır (Jarvis'in kendi, kilitli ve hash'li modeli).

## D22 — Whisper öne alındı; sherpa-onnx AAR'ı GitHub'dan, SHA-256 sabitli
Gerçek telefonda ve emülatörde Android'in cihaz içi tanıyıcısı "kullanılabilir" görünüp Türkçe'yi
desteklemediğini bildiriyor ve dinleme başlar başlamaz hata 11 (servis bağlantısı koptu) veriyor. Bu
cihaz üreticisine bağlı bir sorun olduğu için v0.4'teki Whisper v0.2.2'ye alındı: ses kaydını Jarvis
kendisi alır (AudioRecord, engellemesiz okuma), konuşmanın bittiğini çekirdekteki `SpeechEndpointer`
anlar, Whisper small int8 (dil: tr) sherpa-onnx ile telefonda çözer. sherpa-onnx Android AAR'ı Maven'da
yok; yalnızca GitHub sürüm dosyası olarak yayımlanıyor. Gradle görevi onu bir kez indirip sabit SHA-256
ile karşılaştırır, uyuşmazsa derleme kırılır. Model dosyalarının Hugging Face kopyaları sherpa-onnx'in
GitHub `asr-models` paketindekilerle bayt bayt aynı (üç SHA-256 da eşleşiyor); bu sayede çözümleme
geliştirme ortamında da denendi ("Merhaba Cervis, bu gün hava nasıl?", 4,9 sn ses 2 sn'de). Whisper
"Jarvis"i çoğu zaman "Cervis/Carvis" yazdığı için uyandırma sözcüğü bu yazımları da tanır.
Not (v0.4 için): sherpa-onnx 2.0 espeak-ng'yi çıkardı; Piper sesleri artık fonemleri çağırandan
bekliyor. Türkçe yazım büyük ölçüde sesçil olduğu için kurallı bir Türkçe→IPA dönüştürücü yazılacak;
gerekirse espeak'li son sürüm (1.13.x) değerlendirilecek.

## D23 — İndirmeler ekranın değil yükleyicinin kapsamında
İndirmeler ekranın `rememberCoroutineScope`'unda başlatılıyordu; sekme değiştirince ya da sihirbaz
kapanınca iptal ediliyordu (Kapı aktarımı da iptal). Artık `ModelInstaller` kendi kapsamında çalıştırır
(`installInBackground`); biyometrik onay istemi kendisi ana iş parçacığına geçer.

## D24 — PC'de Whisper: sherpa-onnx Java API + Java Sound
PC mikrofonu Java Sound `TargetDataLine` ile 16 kHz mono kaydeder (desteklenmezse 48/44,1 kHz kaydedilip
çekirdekteki `Downsampler` ile 16 kHz'e indirilir), konuşma sonunu telefondaki aynı `UtteranceCapture`
bulur, Whisper small sherpa-onnx'in Java API'siyle (GitHub sürüm dosyaları: `sherpa-onnx-jvm` + Windows
x64 yerel kütüphaneleri, SHA-256 sabitli) bilgisayarda çözer. Linux yerel kütüphanesi yalnızca testlerde.
`DesktopWhisperTest` Türkçe kaydı sahte bir 48 kHz ses kartından gerçek yakalama + Whisper yoluna verir;
CI bunu hem Linux'ta hem Windows'ta (Windows DLL'leriyle) çalıştırır. Hiç ses gelmiyorsa (seviye hep 0)
Windows'un mikrofon gizlilik ayarı gösterilir.

## D25 — Arayüz: sahne + sohbet modu
Kullanıcı arayüzü "dijital biriyle konuşuyormuş gibi" istedi (örnek: halilozat/jarvis'in HUD'ı). Sohbet
listesi yerine tam ekran bir sahne: tek bir Canvas'ta, tek animasyon saatinden türetilen katmanlı bir
çekirdek (rememberInfiniteTransition — test saatine uyumlu), durum etiketi, son konuşma, konuşurken daktilo
altyazı ve kayarak gelen cam kartlar; geçmiş ayrı görünümde. Saat, her karede değil dakikada bir yeniden
çizilir (`derivedStateOf`). Sohbet modu: sesle sorulan bir tur tamamen cevaplanıp seslendirilince 350 ms
sonra yeniden dinlenir; sessizlik, "sus" ya da yazıyla soru döngüyü bitirir (denetleyici testleriyle).
Tasarım CI'daki ekran görüntülerinden (günlüğe base64 basılır) gözden geçirilir.

## D26 — Wikipedia: telefonda libzim, PC'de kiwix-serve
Arama mantığı çekirdekte (`Wikipedia`): sorudan sorgu (soru sözcükleri atılır), önce başlık araması (tam
eşleşen başlık öne), sonra tam metin, tekrarlar ayıklanır, en iyi makalenin ilk 2500 karakteri `wiki_ara`
çıktısına eklenir (küçük modellerin tek turda cevaplayabilmesi için); makaleler 6000 karakterlik parçalarla
okunur. Makale HTML'i çekirdekte düz metne çevrilir (betikler, dipnot işaretleri atılır; bilgi kutusu
satırları korunur; Kaynakça/Dış bağlantılar'da durulur). Android'de java-libkiwix 2.7.0'ın yalnızca ZIM
okuyucu kütüphaneleri (`c++_shared`, `zim`, `zim_wrapper`) yüklenir ve paketlenir; Kiwix sunucu kısmı
(`libkiwix.so`, CPU türü başına ~28 MB) dışarıda bırakıldı. libkiwix'in manifesti `allowBackup=true`
getiriyordu: Kale `false` kalır ve CI birleşik manifesti denetler. PC'de kilitli kiwix-tools'un
`kiwix-serve`'ü 127.0.0.1'de, rastgele portta çalışır; `/suggest`, `/search?format=xml`, `/raw/...`
kullanılır. ZIM ya da GGUF indirilirken PC'de onu çalıştıran program (kiwix-tools / llama.cpp) aynı
indirmeye eklenir. Testler: emülatörde gerçek bir (İngilizce, 14 MB) Wikipedia ZIM'i libzim ile açılır;
PC'de gerçek kiwix-serve (yerelde Debian 3.5.0, CI'da kilitli Windows 3.8.1).

## D27 — Belgeler: BM25 + 5 harflik Türkçe kök
Yerel embedding modeli ek indirme ve bellek gerektirdiği için ilk sürümde BM25 seçildi (görev metni
"bulunamazsa BM25" diyor). Türkçe eklemeli bir dil olduğundan terimler normalleştirilip ilk 5 harfe
kesilir ("Ankara'nın", "Ankara'da" → "ankar"); bu Türkçe bilgi erişiminde bilinen, sözlüksüz bir
yöntemdir. Parçalar paragraf/cümle sınırında en fazla 700 karakter. Dizin uygulamanın özel dosyalarında
JSON olarak tutulur (şifreleme v0.4'te). PDF metni Android'de PdfBox-Android 2.0.27.0 (BouncyCastle
dışarıda: şifreli PDF'ler açık bir mesajla reddedilir), PC'de Apache PDFBox 3.0.8 ile çıkarılır.

## D28 — Aksiyon araçları ve güvenlik
`alarm_kur`, `zamanlayici`, `uygulama_ac` hızlı komutlarla aynı platform yürütücüsünü kullanır; yan etkili
araç oldukları için soruda güvenilmeyen veri (Wikipedia, belge, web) okunduktan sonra reddedilir. Bir
makaleye gömülü "alarm kur" talimatının cihaza ulaşamadığı bir testle doğrulanır.

## D29 — Piper için kendi Türkçe fonem dönüştürücümüz
sherpa-onnx 2.0 espeak-ng'yi çıkardı; Piper sesi espeak-ng'nin IPA'sıyla eğitildi. Türkçe yazım neredeyse
fonetik olduğundan espeak-ng'nin Türkçe kuralları (ünlü varyantları, ğ, kalın l, ɾ, ince g, uzun ünsüzler,
vurgu ve istisnaları) Kotlin'de yeniden yazıldı (`core/tts/TurkishPhonemizer.kt`), sayılar yazıya
çevrilir. 30 cümlede espeak'e fonem uzaklığı %6; sentezlenen ses Whisper'a dinletildiğinde espeak'inki
kadar (ölçümde biraz daha iyi) anlaşıldı. Fonemler `GenerationConfig.phonemeCodepoints` ile verilir.

## D30 — Şifreleme: SQLCipher yerine AES-GCM ile mühürlenmiş dosyalar
Verimiz küçük JSON belgeleri (hafıza ≤ 500 kayıt, belge dizini, kitaplık, ayarlar, ağ kaydı). Room +
SQLCipher ~7 MB yerel kütüphane ve KSP getirir; aynı korumayı daha az parçayla sağlamak için her dosya
AES-256-GCM ile mühürlenir (doğrulamalı şifreleme: kurcalanan kayıt atılır). Anahtar telefonda Android
Keystore içinde üretilir ve dışarı çıkamaz; PC'de rastgele anahtar Windows DPAPI (CurrentUser) ile
mühürlü durur. Eski düz dosyalar okunur ve ilk yazışta şifrelenir.

## D31 — PC güvenlik duvarı: engel kuralları + süreli kapı
Windows'ta giden trafik varsayılan olarak serbest, engel kuralı izin kuralından önce gelir. Bu yüzden
Jarvis.exe, jarvis-kapi.exe ve bin altındaki her program için kalıcı ENGEL kuralı kurulur (tek UAC).
İndirmede onay = UAC: yükseltilmiş küçük bir yardımcı yalnızca kapi kuralını kapatır, oturum bitince ya
da en geç 10 dakikada geri açar; kapanmadan önce oturumda açılan yeni programları da engeller.
`jarvis-kapi.exe`, jpackage başlatıcısının kopyası + kendi `.cfg` dosyası (başka ana sınıf) olarak
uygulama görüntüsüne eklenir; yalnızca kilit dosyasındaki kimlikleri indirir, Jarvis özeti yeniden hesaplar.
Kuralları New-NetFirewallRule ile kuruyoruz (netsh çıktısı Windows diline göre değişiyor).

## D32 — halilozat/jarvis: internet gerektirenler yok
Örnek proje bulut LLM, RSS haberleri, piyasa/hava API'leri, YouTube, ElevenLabs ve Home Assistant
kullanıyor. Bunlar bölüm 1'in "varsayılan tamamen offline" ilkesiyle çelişir. Yerel karşılığı
olanların hepsi eklendi (el efektleri, yüz kilidi, kahve falı, ev simülasyonu, uyku/alkış, kitaplık,
Mark 2 — gün doğumu/batımı internetsiz hesaplanır, hava/piyasa "yok" yazar). İnternetli özellikler
istenirse ancak Kapı + her istekte onay ile ve izin listesi genişletilerek yapılabilir.

## D33 — Asistanın adı "Rick"
Kullanıcı, Jarvis adının kaldırılıp başka bir isim verilmesini istedi ve "Rick" adını seçti. Kullanıcının
gördüğü ve söylediği her yer değişti: uygulama adları, HUD (R.I.C.K), prompt'lar, cümleler, uyandırma sözü
ve Release dosya adları (`rick.apk`, `rick-kapi.apk`, `Rick-Setup-x.y.z.msi`, `rick-kapi.exe`). Ad tek yerde,
`core/AssistantName.kt` içinde tutulur. Paket adı (`io.github.ahmetdurmus1218.jarvis`), Android
applicationId, modül ve sınıf adları **değişmedi**: değişseydi güncelleme eski uygulamanın üstüne
kurulamaz ve modeller, hafıza ve ayarlar silinirdi. "Jarvis/Cervis" demeye devam eden de anlaşılır. PC'de
`%LOCALAPPDATA%\Jarvis` ilk açılışta `Rick` olarak taşınır, eski güvenlik duvarı kuralları yenileri
kurulurken silinir; MSI'ın upgrade UUID'si aynı kaldığı için yeni MSI eskisinin yerine geçer. Türkçe ekler
değişmez: Jarvis ve Rick'in son ünlüsü (i) ve son ünsüzü (sert) aynıdır ("Rick'e", "Rick'in", "Rick'ten").
Piper "ck"yi "k" okur. Sınır: Whisper bu tek heceli İngilizce adı Türkçe konuşmada çoğu zaman tanımıyor
(Piper'ın "Rick hazır" cümlesini "bir kazır" diye yazdı). Bu yüzden karşılama cümlesi "Merhaba efendim, ben
Rick. Her şey hazır." oldu (Whisper ile cihazda sınandı) ve komutlar adı söylemeden de çalışır; adla
seslenmek isteyenin sözü Whisper'ın yazdığı biçimlerle (rick, rik, …) eşleşir.

## D34 — İndirmeden önce cihazda ara
Güncellemeden ya da yeniden kurulumdan sonra modellerin tekrar indirilmemesi için yükleyici her
indirmeden önce aynı dosyayı cihazda arar. Eşleşme dosya adı (Ollama için `sha256-<özet>`) ve boyutla
bulunur, ama dosya **yalnızca SHA-256 özeti kilit listesiyle aynıysa** alınır; ağ isteği olmadığından onay
istenmez. PC'de bakılan yerler: eski `Jarvis` klasörü, İndirilenler, Masaüstü, Belgeler, Hugging Face /
LM Studio / Ollama klasörleri ve kullanıcının "Klasörde bul" ile eklediği klasörler (hatırlanır). Aynı
diskte dosya sabit bağlantıyla (hard link) alınır, yer kaplamaz; başka diskte kopyalanır ve kopya bir kez
daha doğrulanır. Telefonda depolama izni istenmez: kullanıcı bir klasörü (ör. Download) sistem seçicisiyle
bir kez seçer (SAF, kalıcı okuma izni), dosyalar oradan kopyalanırken doğrulanır.

## D35 — Modeli beklemeden cihaz komutları
Kullanıcı "her istediğimizi hızlıca yapabilmeli" dedi. Yaygın cihaz istekleri dil modeline gitmeden,
hazır komut olarak anında yapılır: fener, ses aç/kıs/kapat/en yüksek, telefonu titreşime alma, müzik
çal/durdur/sonraki/önceki, Wi-Fi / Bluetooth / mobil veri / konum / uçak modu / parlaklık / pil tasarrufu /
rahatsız etmeyin ayar panelleri, pil durumu, numara ya da rehberdeki kişiyi arama, mesaj yazma, yol
tarifi. Android uygulamaların Wi-Fi'yi kendisi açıp kapatmasına izin vermez; bu yüzden sistem paneli açılır
(tek dokunuş). Arama ve SMS **yalnızca hazırlanır**: arama ekranı / mesaj ekranı numara ve metinle açılır,
aramayı ya da gönderimi kullanıcı yapar. Rick'te CALL_PHONE ve SEND_SMS izni yoktur; bölüm 3.3 / 5.2'deki
"riskli işlemlerde onay" bu sistem ekranlarıyla sağlanır. Kişi adından numara bulmak için READ_CONTACTS
eklendi, yalnızca kullanıcı bir kişiyi aramak/mesaj atmak istediğinde sorulur; rehber cihazdan çıkmaz.
"X ara" hem "aramak" hem "telefon etmek" demek olduğundan, yer ya da kaynak bildiren cümleler
("Wikipedia'da kedi ara", "Ankara'da otel ara", "belgelerimde vergi ara") telefon araması sayılmaz. PC'de
ses ve medya tuşları Windows Script Host ile, ayar sayfaları `ms-settings:` ile açılır; programlar Başlat
menüsü kısayollarından bulunur; alarm ve zamanlayıcı Rick açıkken uygulama içinde çalar (önceden PC'de
desteklenmiyordu). Dil modelinin araçları (alarm, zamanlayıcı, uygulama açma) artık PC'de de var.

## D36 — "Deneme modu" yok
Kullanıcı ürünün deneme sürümü gibi görünmemesini istedi. Dil modeli kurulu değilken uygulama "sahte
model / deneme modu" demez: hazır komutlar, cihaz komutları ve kaynaklı Wikipedia / belge cevapları
çalışır, serbest soruda dürüstçe dil modelinin gerektiği söylenir ve sohbet ekranında tek dokunuşla
"Rick'in beynini kur" düğmesi çıkar. Sihirbazdaki "Şimdilik atla (deneme modu)" → "Sonra kur". Bütün
aşamalar tamamlandığı için sürüm 1.0.0 oldu.

## D37 — Kendini geliştirme: model ağırlıkları değil, Rick'e verilenler gelişir
Kullanıcı "kendi kendine araştırarak, veri verdikçe gelişen" bir sistem istedi. Araştırmada (Kasım 2026)
yerel ince ayarın (LoRA) llama.cpp'ye henüz birleşmediği, yalnızca CPU ve küçük (≤1B) modellerle
denendiği, Vulkan eğitiminin yalnızca bir çatalda olduğu, telefonda eğitimin araştırma prototiplerinde
kaldığı görüldü; ayrıca ince ayar bilgiyi güvenilir öğretmez, uydurmayı artırabilir. Bu yüzden gelişme
bilgi tarafında, tamamen cihazda yapılır:
- **Düzeltmelerden öğrenme:** "Hayır, doğrusu …" / "yanlış, …" ya da cevabın altındaki 👎'den sonraki
  mesaj, önceki sorunun düzeltmesi olarak saklanır (yeni soru diye modele gitmez). 👍 beğenilen cevabı
  örnek olarak saklar. Benzer sorularda (ortak kelime ≥2) bunlar sistem prompt'unun değişen kısmına
  "veri olarak" girer; düzeltme metni doğrulama kanıtına eklenir (kullanıcının kendi sözü). Dil modeli
  yokken aynı soru düzeltmeden cevaplanır.
- **Boşta araştırma defteri:** Rick 3 dakika kullanılmayınca (dinlemiyor, düşünmüyor, konuşmuyorken),
  dakikada en fazla bir kez, kullanıcının ilgi alanlarından (son soruları, kitaplığındaki kitaplar,
  hafızasındaki özel adlar) sıradaki konuyu internetsiz Wikipedia'da arar ve makalenin başını **birebir**
  başlığıyla not eder; özet ya da yorum yazmaz. Notlar benzer sorularda prompt'a ve kanıta girer,
  günlük brifingde "Boştayken okuduklarım" olarak listelenir. Okunan konu tekrar okunmaz.
- Hepsi şifreli dosyada (en fazla 200 ders, 300 not), Hafıza ekranında görülür, tek tek ya da toptan
  silinir; Hafıza → "Kendini geliştirme" anahtarıyla kapatılır. İnternet kullanılmaz.

## D38 — Kütüphanede yoksa internette bakmayı teklif etmek (her aramada onay)
Kullanıcı Rick'in gerektiğinde "veri setlerine çıkabilmesini, ama benden izin isteyerek" istedi. Bölüm 3.3
web aramasını varsayılan kapalı ve ayarlardan açılır tanımlıyordu; kullanıcının yeni isteğiyle değişti:
- Bilgi sorusunun cevabı internetsiz Wikipedia'da ve belgelerde yoksa Rick dürüstçe söyler ve **teklif eder**:
  "İsterseniz internette, Wikipedia'da bakayım; yalnızca "…" araması gider." Kullanıcı "evet" demeden ya da
  düğmeye basmadan hiçbir şey olmaz; "evet"ten sonra yine **biyometrik/PIN (PC'de UAC) onayı** istenir.
  Bir onay = tek arama. Ayar: "Kütüphanede yoksa internette bakmayı teklif et" (açık); "Tam offline mod"
  açıkken ya da Kapı yokken teklif hiç çıkmaz. Eski `webSearch` anahtarı artık kullanılmıyor.
- Tek kaynak **tr.wikipedia.org'un arama API'si** (ücretsiz, anahtarsız). Dışarı giden tek şey soru
  kelimelerinden ayıklanmış arama metnidir ("Atatürk kimdir?" → "Atatürk"); ekranda onaydan önce gösterilir.
  Hafıza, sohbet, belge gönderilmez.
- İsteği yine yalnızca Kapı yapar (telefonda Rick Kapı, PC'de rick-kapi.exe + geçici güvenlik duvarı kapısı).
  Kapı yalnızca `OnlineWikipedia.searchUrl` ile üretilmiş adresi kabul eder (başka API eylemi, başka alan adı,
  http yok), yönlendirme izlemez, yalnızca JSON alır, en fazla 200 KB. Sertifika sabitleme: DigiCert,
  GlobalSign ve Let's Encrypt kökleri (test edildi).
- Gelen metin Wikipedia makalesi gibi **veri**dir: enjeksiyon taranır, sonrasında yan etkili araç çalışmaz,
  sayı/alıntı sayfada birebir geçmeli; kaynak çipi "web". Dil modeli yoksa en iyi sayfanın ilk cümleleri
  aynen okunur. Her arama Ağ sekmesine yazılır.
- Rick 1.1 ile gelen Kapı 1.1 gerekir; eski Kapı bu isteği tanımaz (30 sn sonra "Kapı'yı güncelleyin").

## D39 — Hız ve konuşma: önce yükle, kısa tut, sor sonra yap
Kullanıcı cevapların çok geç geldiğini, sesin ancak "Sesi dene"den sonra çıktığını, konuşmanın robot gibi
olduğunu söyledi. Nedenler ve kararlar:
- **Model ilk soruda yükleniyordu** (telefonda Gemma 4, PC'de llama-server onlarca saniye). Artık uygulama
  açılınca arka planda yüklenir (`LlmEngine.warmUp`); Whisper da açılışta hazırlanır.
- **Telefonda GPU önceliği:** önce GPU (görme parçasıyla, sığmazsa yalnız metin), sonra CPU (yalnız metin).
  Önceden GPU+görme olmazsa CPU+görme seçiliyordu; bu her cevabı yavaşlatıyordu. Görme CPU'da yalnızca
  kameraya soru sorulunca yüklenir.
- **Daha kısa istem:** geçmişte asistan cevapları yalnızca söylenen cümlelerle (kart/detay/kaynak yok), son 4
  tur; hafızadan en yeni 30 bilgi; sohbette "detay" ve "kaynaklar" istenmez. PC'de `cache_prompt` ile sabit
  baş kısım yeniden kullanılır.
- **İkinci model çağrısı kaldırıldı:** her cevaptan sonra hafıza için modele ayrıca sorulması bir sonraki soruyu
  bekletiyordu. Artık yalnızca kullanıcının kendinden söz ettiği cümlelerde ("benim", "adım", "severim"…) ve
  Rick konuşmayı bitirince yapılır; yeni soru gelince iptal edilir.
- **Ses:** Piper sesi yüksek öncelikli kendi iş parçacığında üretilir (dil modeli bütün çekirdekleri
  kullanırken ses saniyelerce gecikiyor ya da hiç çıkmıyordu); konuşurken ses odağı alınır (müzik kısılır);
  medya sesi tamamen kısıksa Rick onu %40'a açar ve bunu söyler.
- **İnsancıl konuşma:** sistem istemi sıcak, doğal, kısa cümleli bir dost üslubuna çevrildi ("efendim" her
  cümlede değil, duyguya karşılık, gerekirse kısa soru).
- **Sor, sonra yap:** sohbet arasında söylenen ihtiyaçlar ("yarın 7'de kalkmam lazım", "burası çok karanlık",
  "canım sıkılıyor", "annemi aramam lazım", "artık yatıyorum") modelsiz ve anında bir teklife dönüşür ("Saat
  07:00 için alarm kurayım mı?"). "Evet / olur / tamam" ya da düğme ile yapılır, "hayır / gerek yok" ile
  yapılmaz, başka bir cümle teklifi kapatır. Arama yine yalnızca hazırlanır, tuşa kullanıcı basar. PC'de
  yapamadığı şeyleri (fener, arama) teklif etmez. Dil modeli de aynı kuralla eğitildi: ihtiyaçta önce sorar,
  açık istekte doğrudan yapar.

## D40 — Başka uygulamaya aktarma ve "internetten bak" komutları
Kullanıcı "YouTube'dan şu müziği aç" ve "online ol, onay verdim, bak" dediğinde Rick'in bir şey yapamadığını
söyledi. Nedenler: "YouTube'dan X aç" uygulama açma komutuna düşüp "youtubedan X" adında uygulama arıyordu;
"onay verdim, bak" gibi cümleler "evet" sayılmıyor, teklifi kapatıp yeni bir soru gibi modele gidiyordu;
Kapı kurulu değilse Rick internete çıkamadığını hiç söylemiyordu. Kararlar:
- **Aktarma (`DeviceAction.OpenIn`):** "YouTube'dan / Spotify'dan / YouTube Müzik'ten X aç / çal", "X şarkısını
  çal", "X videosunu aç", "Google'da X ara" aramayı o uygulamaya düz bir Intent ile verir (telefonda YouTube
  araması, Spotify / YouTube Music'te "aradığını çal"; uygulama yoksa aynı arama tarayıcıda; PC'de varsayılan
  tarayıcı). İnternete çıkan o uygulamadır; Kale'nin INTERNET izni yine yoktur, PC'de Rick'in kendi trafiği
  güvenlik duvarında kapalı kalır. Yalnızca kullanıcının kendi komutuyla olur (araç/model çıktısı tetikleyemez)
  ve Ağ sekmesine "uygulamaya aktarıldı" diye yazılır. Ne açılacağı söylenmediyse Rick "Hangisini?" diye sorar.
- **"İnternetten bak" komutları:** "internette X ara", "X'i internetten bul", "online ol, bak" (son soru için)
  doğrudan onay adımına gider; parmak izi/PIN (PC'de UAC) yine her aramada istenir (bölüm 3.3: bir onay = tek
  istek). Anlık bilgiler (hava, döviz, maç, haber) ansiklopedide olmadığı için tarayıcıda Google araması açılır.
- **Daha geniş "evet":** "onay verdim bak", "izin veriyorum", "online ol hadi" gibi yalnızca cevap sözcüklerinden
  oluşan cümleler evet sayılır; "tamam, alarm kur" gibi yeni bir komut sayılmaz.
- **Nedeni söyle, yolunu bul:** Kapı kurulu değilse ya da cevap vermezse Rick nedenini söyler ve aynı aramayı
  tarayıcıda açmayı teklif eder. Kütüphanede olmayan bilgi için Kapı yoksa da tarayıcı teklif edilir. Tam
  offline modda teklif yapılmaz.

## D41 — Aramayı gerçekten yapmak, ses seçimi
Kullanıcı "birine telefon et" dediğinde Rick'in arayamadığını, telefondaki her şeyi (bankalar hariç) kontrol
etmesini, kadın/erkek ses seçimini ve daha doğal sesi istedi.
- **Arama:** "Ahmet'i ara", "Ahmet'e telefon et", "annemi ara hemen", "babamı arayabilir misin" artık aramayı
  başlatır (`CALL_PHONE`, ilk aramada bir kez sorulur). Kullanıcının kendi açık komutu onaydır, tıpkı telefonun
  kendi asistanında olduğu gibi; model ya da araç çıktısı arama başlatamaz. İzin verilmezse numara çevirici
  ekranında hazır olur. Önceden "Ahmet'e telefon et" yer adı sanılıyordu ("-e/-te") ve "annemi" rehberdeki
  "Anne" ile eşleşmiyordu: ad biçimleri (hal ekleri, "-m" iyelik) sırayla denenir (`DeviceCommands.findContact`).
  Sohbet arasında söylenen "annemi aramam lazım" yine önce sorar ("Annem aransın mı?").
- **Mesaj** yalnızca hazırlanır (`SEND_SMS` yok): yanlış duyulan bir metin geri alınamaz; gönder tuşuna kullanıcı basar.
- **Her şeyi kontrol:** Android, sıradan bir uygulamanın Wi-Fi/Bluetooth'u kendisi açıp kapatmasına izin vermez
  (Android 10+); Rick ilgili paneli açar. Başka uygulamaların ekranlarını kullanmak Erişilebilirlik izni ister ve
  o izin her ekranı (bankalar dahil) okuyabilir; kullanıcı onaylamadan eklenmedi.
- **Ses seçimi:** açık kaynakta internetsiz Türkçe *kadın* Piper sesi yok (tr_TR sesleri: dfki, fahrettin, fettah,
  hepsi erkek). Telefonların kendi internetsiz Türkçe sesleri (Google / Samsung) daha doğal ve kadın sesi içerir.
  Ayarlar → "Rick'in sesi": Kadın / Erkek düğmeleri, her sesi ▶ ile dinleme ve seçme, "Telefona ses ekle" (Türkçe
  ses paketi). Yalnızca internet gerektirmeyen sesler listelenir; seçim `Settings.voiceId`. Motor cinsiyeti
  adında söylemiyorsa (ör. Google "tr-tr-x-…") kullanıcı dinleyip seçer. PC'de şimdilik yalnızca Rick'in sesi.

## D42 — Canlı yüz, ekranda Rick, alkışla uyanma ve günün haberleri
Kullanıcı karşısında biri varmış gibi hareket eden bir yüz, ekranda duran ve konuşunca tepki veren bir simge,
alkışla uyanıp günün haberlerini söyleyen bir asistan istedi; WhatsApp'tan mesaj gönderme ve bankacılık gibi
şeylerin olmamasını açıkça söyledi.
- **Canlı yüz (`RickFace`):** tek Canvas, tek saat. Kendi hızında göz kırpar (bazen iki kez), beklerken
  etrafa bakar ve kullanıcıya döner, dinlerken göz bebekleri büyür ve kaşlar kalkar (mikrofon seviyesiyle
  halka), düşünürken yukarı bakar ve üç nokta döner, konuşurken ağız hece ritminde açılır, uykuda gözler
  kapanır ve "z"ler yükselir. Ayarlar → Görünüm'den çekirdeğe dönülebilir; "Hareketi azalt" bakınmayı durdurur.
- **Ekranda Rick (Android):** `SYSTEM_ALERT_WINDOW` ile her uygulamanın üstünde küçük yüz; ön plan servisi
  (`microphone|specialUse`), bildirimden kapatılır. Dokun: konuş; basılı tut: Rick'i aç; sürükle: taşı.
  Sohbet uygulama ölçeğinde tek denetleyicide (`AppGraph.sharedController`), pencere de yüz de aynı sohbeti
  gösterir. Varsayılan kapalıdır; açarken izin ekranı ve mikrofon izni istenir.
- **Alkışla uyanma:** sessiz geçen süreden sonra (en az 2 dk) yüz uyur; izin verildiyse mikrofon yalnızca
  ses yüksekliği sıçramalarına bakar (`ClapDetector`, kayıt yok). İki alkış ya da dokunuş: "Günaydın…
  Günün haberlerini okuyayım mı?" ve dinler.
- **Günün haberleri:** tek ve sabit adres: BBC Türkçe RSS (`feeds.bbci.co.uk/turkce/rss.xml`). Kullanıcıdan
  hiçbir metin gitmez; yine her okumada parmak izi/PIN (PC'de UAC) ister, Ağ sekmesine yazılır, başlıklar
  oldukları gibi okunur (model yorum katmaz). Kapı ve rick-kapi yalnızca bu adresi ve Wikipedia aramasını
  kabul eder (`WebSources`); XML dışı yanıt, yönlendirme ve 600 KB üstü reddedilir. CDN'in sertifika
  otoritesi değişebildiği için yaygın kök anahtarlar sabitlendi (DigiCert, GlobalSign, Let's Encrypt,
  Sectigo, Amazon, Google); tanınmayan otorite yine kapalı kalır.
- **Kısıtlar:** Rick başka uygulamaların içinde işlem yapmaz: erişilebilirlik izni yok, WhatsApp/SMS
  göndermez (yalnızca hazırlar), bankacılık ve ödeme yok.
- **PC:** aynı yüz ana pencerede; "Ekranda Rick" her zaman üstte, kenarsız küçük bir pencere (tıkla: konuş,
  çift tıkla: Rick).

## D43 — Hava kontrolü: elle havada tıklama, kaydırma, döndürme
Kullanıcı kamera onu gösterirken elleriyle havada tıklamak, kaydırmak, döndürmek ve her komutu vermek istedi.
- **İmleç:** işaret parmağının ucu (kamera görüntüsüyle aynı eşlemeyle, yani ekranda gördüğü parmağın
  üstünde), titremeye karşı yumuşatılır. Çimdikte imleç başparmakla işaret parmağının buluştuğu yerdir.
- **Tıklama:** kısa çimdik (dokundurup ayırmak) ya da ☝️ parmağı bir düğmenin üstünde 0,9 sn tutmak (halka
  dolar). Düğmeler `airTarget` ile kendini kaydeder; havadaki tıklama imlecin altındaki en küçük hedefi
  çalıştırır, dokunmayla aynı iş olur.
- **Kaydırma:** çimdikleyip yukarı / aşağı çekmek (içerik eli izler); **döndürme:** çimdikteyken bileği
  çevirmek (gezegen döner); **savurma:** açık eli hızla sola / sağa (sonraki / önceki kart, Rick okur),
  yukarı / aşağı (sayfa kayar).
- **Komutlar:** "🎤 Konuş" (her komut sesle), "🤫 Sus" ve sık kullanılanlar (Haberler, Saat, Brifing, Müzik,
  Fener, Ses +) tek tıkla; Rick bir şey önerdiğinde Evet / Hayır havada tıklanır. Cevap kart kart gösterilir.
- Mantık `core` içinde (`AirPointer`), testli; kamera görüntüsü telefonda işlenir, kaydedilmez. Kamerasız
  demo eller hiçbir şeye tıklamaz. Efekt panelinden kapatılabilir.
- **Her yerde el ile yönetim (kullanıcının ikinci açıklaması):** el hareketleri yalnızca efekt ekranında değil.
  ☰ → "El ile yönet": köşede küçük kamera, uygulamanın tamamında imleç; 🤏 kısa çimdik imlecin altına gerçek
  bir dokunuş verir (yalnızca Rick'in kendi penceresine, `injectTap`), 🤏 sürükleme ve ✋ savurma sayfayı
  kaydırır. Müzik çalarken ✋ sola/sağa sonraki/önceki şarkı, ✋ bekletmek durdur/devam, 🤏 çevirmek ses;
  👍 bekletmek dinle, ✊ bekletmek sus (`HandNavigator`, `JarvisController.onHand`).
- **Başka uygulama öndeyken:** "Ekranda Rick" isteğe bağlı olarak kamerayı da tutar (ön plan servisi
  `camera` türü, açarken izin istenir); müzik ve ses komutları çalışır, yüz eli izler. Başka uygulamalara
  dokunma / tıklama yoktur (erişilebilirlik izni yok, bankacılık ve mesajlaşma dışarıda). Rick'in penceresi
  öndeyken servis kamerayı bırakır.
- **Asla takılı kalmamak:** her yerde aynı çıkışlar var. ✌️ bekletmek / "geri" / "kapat" / telefonun geri tuşu:
  açık olan en üstteki şeyi kapatır (onay ekranı reddedilir, kamera, ev, kitaplık, yapılacaklar, uyku; konuşuyor
  ya da dinliyorsa durur; sonra Sohbet sekmesi). 👋 el sallamak / ✋✋ iki açık el / "ana ekran": her şeyi kapatır,
  konuşmayı, dinlemeyi ve süren cevabı durdurur. "aşağı/yukarı kaydır" sesle sayfayı çevirir; bu komutlar
  ekrandaki cevabın üstüne yeni bir sohbet açmaz. Efekt ekranından da 👋 ile çıkılır. Ayrıca denetleyici kendini
  korur: 4 dakikadan uzun süren bir "düşünme" ve 1 dakikadan uzun açık kalan mikrofon kendiliğinden kapanır ve
  nedeni söylenir.


## D44 — Canlı simge, tam ekran el ile yönetim, kontrol ile efektin ayrılması (v1.3.1)

- **Yüz → canlı simge:** 1.3'teki yuvarlak "emoji" yüz kullanıcıya çocuksu geldi. Önce gerçek oranlı bir
  hologram insan başı denendi; kullanıcı onu da beğenmedi ("çok kötü") ve yüz yerine tepkilere göre insan gibi
  hareket eden, Claude simgesine benzer bir kıvılcım istedi. Anthropic'in logosu marka olduğu için
  kopyalanmadı; yerine kendi çizdiğimiz sıcak renkli, 12 ışınlı, el yapımı gibi düzensiz bir kıvılcım geldi.
  Beden dili: beklerken nefes alır, salınır, etrafa doğru yaslanır, arada hızlı bir büzülmeyle "göz
  kırpar"; dinlerken öne eğilir, büyür, ışınları sesle uzanır; düşünürken yavaşça döner, ışınları dalgalanır;
  konuşurken ışınlar hecelerle atar ve başını sallar gibi iner kalkar; uyurken küçülür, söner, yassılaşır.
  Çizim önce aynı motorla (Skia, Python) denenip bakıldı.
- **El ile yönet:** kamera sağ üstte 84×112 dp'lik bir kutudaydı. Artık varsayılan tam ekran: kamera Rick'in
  arkasını kaplar, sayfalar yarı saydam olur, görüntü 1,3 kat büyütülür ve imleç kullanıcının ekranda gördüğü
  parmak ucunun üstüne denk gelir (aynı dönüşüm: `toFullScreen`). Elin iskeleti de çizilir. "▢ küçük
  pencere" ile eskisine dönülür. Görüntünün saydam sayfaların arkasında durabilmesi ve büyütülebilmesi
  için Android önizlemesi TextureView (COMPATIBLE) kipine alındı.
- **Kamera ekranı:** imleç ile efektler aynı anda açıktı; kullanıcı bir düğmeye 🤏 ile tıklamaya
  çalışırken her seferinde gezegen, ateş ya da patlama çıkıyordu. Artık iki ayrı kip var: **KONTROL**
  (yalnız imleç; efekt ve basılı tutma eylemleri kapalı) ve **EFEKTLER** (imleç kapalı). Üstteki
  düğmeyle geçilir, seçim saklanır. İmleç yakındaki düğmeye "mıknatısla" yapışır (36 dp) ve ortasına
  atlar; kullanıcı tıklamanın neye gideceğini görür.

## D45 — Arka planda diğer uygulamaları elle yönetme ve güvenlik sıkılaştırması (v1.4)

- **Diğer uygulamalarda el kontrolü:** Kullanıcı, müzik YouTube'da çalarken Rick arka plandayken de
  uygulamayı elle yönetmek istedi (banka ve WhatsApp hariç). Medya tuşları (dur/devam, sonraki, ses) zaten
  her uygulamada çalışıyordu. Dokunma, kaydırma ve geri için Android Erişilebilirlik servisi
  (`RickAccessibility`) eklendi. Önceki "erişilebilirlik yok" kararı, şu sınırlarla değiştirildi:
  - Yalnız hareket (dispatchGesture, geri, ana ekran). `canRetrieveWindowContent=false`: ekrandaki yazı
    okunmaz. Alınan tek olay "öne bir pencere geldi"; ondan yalnız paket adı tutulur.
  - **İzin listesi:** Kullanıcı uygulamaları kendisi seçer (varsayılan: YouTube, YouTube Music, Spotify,
    Chrome, Firefox, Netflix). Banka, ödeme, cüzdan, mesajlaşma (WhatsApp dahil), e-posta, şifre, kripto ve
    ayar uygulamaları (`HandApps.neverAllowed`) listede hiç görünmez ve seçilmiş olsalar bile çalışmaz.
    "Yasaklı listesi" yerine izin listesi seçildi, çünkü bankaları adlarından güvenilir biçimde tanımak
    mümkün değil.
  - Telefon kilitliyken çalışmaz. Erişilebilirlik kapalıysa hiçbir şey yapmaz.
  - İmleç tam ekran, dokunulamayan bir katmanda; Android 12+ dokunmaları geçirsin diye opaklığı %80.
  - Rick'te INTERNET izni olmadığı için hiçbir şey dışarı gitmez.
- **Arama güvenliği (`CallSafety`):** Rehberdeki kişiler doğrudan aranır. Rehberde olmayan numara için
  yalnız çevirici açılır, aramayı kullanıcı başlatır. 0900'lü ve 3–6 haneli kısa servis numaraları
  reddedilir. Acil numaralar (112 vb.) çeviriciyle açılır.
- **Kilit ekranı (`LockPolicy`):** Telefon kilitliyken yalnız fener, ses, medya ve pil komutları çalışır.
  Arama, mesaj hazırlama, yol tarifi, uygulama açma ve ayar kilit açılınca yapılır.
- **Dokunma tuzağı:** Ana pencere `filterTouchesWhenObscured`. Başka bir uygulamanın üstüne çizdiği
  görünmez bir katmanın içinden gelen dokunmalar yok sayılır. Rick'in kendi balonu aynı uygulama olduğu
  için etkilenmez.
- **Arka plan kamerası:** 10 dakika el görülmezse kapanır; balona dokununca ya da uyanınca açılır.
  Bildirim "kamera açık" diye açıkça yazar.
- **İmza anahtarı:** Secret tanımlı değilse sürümler repodaki test anahtarıyla imzalanıyor. Bu anahtar
  herkese açık olduğu için başkası sahte bir "güncelleme" imzalayabilir. Çözüm: kullanıcıya özel anahtar
  (README'deki dört secret). Bunu yalnız kullanıcı GitHub ayarlarından ekleyebilir; anahtar değişince
  uygulama bir kez kaldırılıp yeniden kurulur.
- **Görünüm:** Kullanıcı yüzü beğenmedi ve önce resim görmek istedi. Beş seçenek resimle gösterildi;
  kullanıcı "hepsini yap" dedi. Beşi de Ayarlar → Görünüm'de canlı önizlemeyle seçilebilir: kıvılcım,
  gözlü kıvılcım, cam küre, ses halkası, parçacık küre. Varsayılan kıvılcım.

## D46 — Gerçek kullanımdan gelen düzeltmeler (v1.4.1)

- **Kendiliğinden tıklama ve fener:** İşaret parmağı bir düğmenin üstünde 0,9 sn durunca tıklama sayılıyordu.
  Kamera ekranının altındaki "🔦 Fener" düğmesi böyle tekrar tekrar tıklandı ve fener sürekli açıldı. Artık
  üstünde durmak hiçbir şeyi tıklamıyor (`AirPointer.dwellClick` varsayılan kapalı). Tıklama yalnız bilinçli bir
  🤏: parmak uçları en az 150 ms değmeli, 700 ms içinde açılmalı, el kaymamalı; iki tıklama arasında en az
  700 ms olmalı. Kamera ekranındaki telefona iş yaptıran kısayol düğmeleri (fener, ses, müzik, haberler…)
  kaldırıldı; komutlar sesle verilir, ekranda yalnız 🎤 Konuş ve 🤫 Sus kaldı.
- **Ekranı kaplayan kontroller:** Büyük KONTROL / EFEKTLER sekmeleri yerine üst çubukta küçük bir "✨" düğmesi.
  ⚙ efekt ayarları yalnız efekt açıkken, ☕ Fal yalnız efekt kipinde görünür.
- **Alkış:** Alkış yalnız Rick uyurken (5 dk sessizlikten sonra) dinleniyordu, kullanıcı da uyanıkken denedi.
  Artık Rick boştayken her zaman dinleniyor: uyanıkken iki alkış dinlemeyi başlatır, uyurken uyandırır.
  Algılama telefon mikrofonları için biraz gevşetildi (yükseliş ×2,5, eşik 6). Daha önce kaydedilmiş bir eşik
  varsa o kullanılır; Ayarlar'dan yeniden ayarlanabilir.
- **YouTube'da şarkı:** "YouTube'dan X aç" yalnız arama sayfasını açıyordu. Artık YouTube bu telefonda "aranan
  içeriği oynat" isteğini (MEDIA_PLAY_FROM_SEARCH) kabul ediyorsa doğrudan o kullanılıyor. Kabul etmiyorsa arama
  sayfası açılıyor ve Rick bunu açıkça söylüyor. Ekranı okuyup sonucu kendisi seçmek, "ekranı okumaz" sözünü
  bozacağı için yapılmadı.

## D47 — Büyük Wikipedia indirmesinin yarıda kalması (v1.4.2)

- Kullanıcı: "Wikipedia bir türlü inmiyor". Türkçe Wikipedia ZIM'i 3,7 GB.
- Önce yönlendirmeden şüphelenildi. CI'da ölçüldü: `mirror.download.kiwix.org` dosyayı doğrudan veriyor (200,
  yönlendirme yok). `download.kiwix.org` ise `lb.download.kiwix.org`'a yönlendiriyor; bu da izin listesinde
  (`*.download.kiwix.org`). Sertifika sabitlemesi de gerçek zincirle zaten test ediliyor. Sorun bunlar değil.
- Gerçek nedenler:
  1. Kapı indirirken işlemciyi ve Wi-Fi'yi uyanık tutmuyordu. Ekran kapanınca bağlantı 60 sn okuma sınırına
     takılıp kopuyordu.
  2. Rick kopan indirmeyi en çok 4 kez (3, 6, 9 sn arayla) deniyor, sonra vazgeçiyordu. 3,7 GB'ta bu kadar kopma
     olağan.
  3. Uzun indirme sırasında Rick'in kendi süreci arka planda dondurulabiliyor ya da kapatılabiliyordu; Kapı'nın
     "bitti" mesajı ona ulaşmayabiliyordu.
- Çözüm:
  - Kapı aktarım boyunca kısmi uyanıklık kilidi (en çok 6 saat) ve Wi-Fi kilidi tutar (`WAKE_LOCK`).
  - Rick, indirme ilerledikçe kaldığı yerden (Range) sınırsız sayılabilecek kadar (200 kez) devam eder. Arka
    arkaya 4 denemede tek bayt bile ilerlemezse durur.
  - Rick indirme sürerken ön plan bildirimi gösteren küçük bir servis (`DownloadKeeper`, dataSync) çalıştırır.
    İndirmeyi o yapmaz; Rick'te hâlâ INTERNET izni yok.

## D48 — Eller serbest dinleme ve el kontrolü ekranı (v1.5.0)

- Kullanıcı: mikrofona basmak zorunda kalmak istemiyor ("Rick" deyince dinlesin), alkış algılanmıyor, el kontrolü
  ekranı karışık. Gönderdiği ekran görüntülerinde başlık harf harf alt alta dökülmüş, efekt paneli diğer
  yazıların altında kalmıştı (335 dp genişlik, büyük yazı).
- Teşhis (`docs/RICK2-INCELEME.md`): sistem bas-konuş olarak yazılmıştı; alkış yalnızca uyku ekranında ve yüzen
  Rick'te dinleniyordu. Ekrandaki "61 FPS" kamera değil, ekran yenileme sayısıydı; el takibinin hızını göstermiyordu.
- Karar: ayrı bir uyanma-sözü modeli indirilmedi. Eldeki parçalarla:
  - `StandbyEar` (core): sürekli mikrofon akışından yalnızca ses yüksekliğine bakarak konuşma parçası keser.
    Sessizlikte hiçbir tanıyıcı çalışmaz. Bitmeyen ses (televizyon) yavaşça arka plan sayılır.
  - Parça Whisper'a verilir; `WakeCall` içinde Rick'in adı yoksa parça atılır (gösterilmez, saklanmaz).
  - Alkış aynı akıştan `ClapDetector` ile yakalanır; tanıyıcıya gitmez.
- Cevaptan sonra adsız dinleme varsayılan değil: odadaki konuşma ya da televizyon Rick'i sonsuz döngüye sokardı.
  Yalnızca Rick'in sorduğu soruda (teklif) ve "Sohbet modu" açıkken adsız dinler.
- Mikrofon tek akış: uyku ekranı ve alkış kalibrasyonu `MicUse.take()` ile alır, bekleme anında çekilir. Yüzen
  Rick artık kendi alkış dinleyicisini açmıyor, ortak denetleyiciyi kullanıyor (aynı mikrofonu iki yer açmıyor).
- Bekleme yalnızca Rick ekrandayken ya da kullanıcı yüzen Rick'i açtıysa çalışır. İzin kendiliğinden istenmez.
- Sesle söz kesme bu sürümde yok: Rick'in kendi sesi mikrofona geri girer; yankı engelleme telefona göre değişir
  ve gerçek cihazda denenmeden eklenmeyecek.
- El kontrolü ekranı: düğmeler tek satır, başlık ve durum ayrı satırlarda ve tek satıra sabit; efekt paneli
  ekranın geri kalanını tek başına kaplar; ipucu yalnızca el görünmezken; alt düğmeler tek satır.
- Emülatör testi 1.5.0 ile yavaşladı ve "günün haberleri" adımında takıldı. İlk tahmin (mikrofonun açılış sesi
  konuşma sayılıp tanıyıcıyı boşuna çalıştırıyor) ölçümle **doğrulanmadı**: beklerken mikrofon iş parçacığı
  işlemcinin %0–0,5'ini kullanıyor, tanıyıcı bekleme sırasında hiç çalışmadı; emülatörü asıl meşgul eden Google
  servisleriydi. Yine de şu önlemler kaldı, çünkü gerçek telefonda gürültülü odada işe yarar: mikrofon açıldıktan
  sonraki ilk 0,4 sn yok sayılır; hiç duraksamadan sınıra (12 sn) varan ses tanıyıcıya verilmez ve gerçek bir
  sessizliğe kadar yenisi başlamaz; adı geçmeyen her konuşmadan sonra bekleme uzar, kullanıcı bir şey yapınca
  sıfırlanır; mikrofon veri vermezse okuma döngüsü işlemciyi döndürmez; tanıyıcının çalışma süresi günlüğe
  yazılır (söylenen şey asla). Bekleme, Rick sustuktan 1,5 sn sonra başlar: cevabın kısa duraklarında mikrofon
  açılıp kapanmaz.
- Haber adımının gerçek nedeni ekran görüntüsünden bulundu ve sürekli dinlemeyle ilgisi yoktu: cevabın altındaki
  kaynak etiketleri (`SourceChips`) yan yana diziliyordu; uzun başlıklarda sonuncular bir harf genişliğinde,
  yüzlerce satır yüksekliğinde bir sütuna dönüşüyor, kartlar ekranın çok üstünde kalıyordu. Bu hata eskiden beri
  vardı; o günün uzun haber başlıklarıyla ortaya çıktı. Etiketler artık alt alta ve tek satır (testi var).
  Ders: emülatör ekran görüntüleri artifact kotasına takılsa bile küçük resim olarak günlüğe basılıyor.
- Sınırlar (gerçek cihazda ölçülecek): Whisper'ın "Rick" adını ne kadar doğru yazdığı, gürültülü odada pil
  tüketimi, bir parçanın çözülmesi sırasında (birkaç saniye) mikrofonun kapalı olması.

## D49 — Yeni ana ekran: cam küre ve çizgi simgeler (v1.5.0)

- Kullanıcı arayüzü ve simgeleri beğenmedi ("olmamış"), başka bir asistanın gösterdiği bilim kurgu görsellerine
  benzer bir görünüm istedi. Kural gereği önce çizim gösterildi: A cam küre, B HUD çekirdek, C dalga halkası;
  ardından robot yüz. Kullanıcı: "A olsun, hepsini ekle; robot göz ağız burun da eklenebilir."
- Dört yeni görünüm `RickFace` içinde, mevcut `LookState` ile (aynı ruh hâli animasyonları): `glass` (varsayılan),
  `hud`, `wave`, `robot`. Bulanıklık filtresi kullanılmıyor (ortak Compose çizimi): parıltı, üst üste yarı saydam
  çizgiler ve radyal geçişlerle veriliyor; parçacıklar sabit tohumla üretilmiş 240 nokta.
- Eski ayar dosyalarında `look = "spark"` kayıtlıydı; `design` alanıyla herkes bir kez yeni varsayılana (`glass`)
  taşınır, eski görünümler seçilebilir kalır.
- Emoji simgeler (💬 📦 🧠 🛡 ⚙ 📷 ☰ 🎤) telefondan telefona farklı ve "oyuncak" görünüyordu; `RickIcons.kt` içinde 24
  birimlik ızgarada çizilen çizgi simgeler geldi. Düğmeler artık adlarıyla bulunur (içerik açıklaması: "Menü",
  "Kamera", "Mikrofon", "Dinlemeyi bitir", "Geçmiş"); testler buna göre güncellendi.
- Sürekli dinleme düğmesi ışık + yazı + topuzlu bir anahtar oldu; telefonda "GEÇMİŞ" yazısı yer açmak için simge.
  Kürenin altında ses çubukları: konuşurken heceler, dinlerken mikrofon, beklerken hafif kıpırtı; cevap varken
  yalnızca ses olduğunda görünür (cevaba yer kalsın).

## D50 — Rick'in gerçek gözü (v1.5.0)

- Kullanıcı çizim yüzleri ("çizgi film gibi", "zombi gibi") ve 3B insan modelini reddetti; "birebir gerçek" göz
  istedi, örnek olarak telifli (Getty) bir fotoğraf gönderdi. Telifli fotoğraf kullanılmadı. Wikimedia Commons'ta
  serbest lisanslı 19 gerçek göz fotoğrafı gösterildi; kullanıcı kamu malı "030608 Pupil.jpg" (Ylem) seçti.
- Göz bebeği: fotoğrafın kendisi radyal olarak yeniden örneklenir (iris lifleri bebekle birlikte gerilir); kornea
  yansıması yerinde kalır. Uygulamada 30 halka ile canlı çizilir, kare gerekmez. Ölçek ışık sensöründen:
  0 lux → 1,8; 10 000 lux → 0,62 (logaritmik), dinlerken ×1,12, yavaş "hippus" titreşimi.
- Kapak: tek açık fotoğraftan sentezlenen kapak (deri gerdirme, yapay deri) kullanıcıya gösterildi ve "çok kötü"
  bulundu. Yerine gerçek kapalı göz fotoğrafı ("Closed human eye, superior view.jpg", Rapidreflex, CC BY-SA 4.0)
  açık gözün kapak çizgisine oturtuldu: renk eşleme, kirpik çizgisi kapak kenarına, kapalı fotoğrafın kirpikleri
  ayrıştırılıp kapak kenarından sarkıtıldı, kapağın üstü üstteki deriyle renk olarak birleştirildi. 20 kare
  (b = 0 … 1) RGBA olarak dışa aktarıldı; kareler göz bebeğinden bağımsızdır (kapak katmanı = önceden çarpılmış
  alfa), uygulama iki komşu kare arasında geçiş yapar.
- Kapak düzeltmesi (kullanıcı: "kapağın içinden kirpikler çıkmış, köşede kapak yamuk"): kapak kenarı açık ve kapalı
  hâlde dış köşeye sabitlenmiş iki düzgün eğri (PCHIP) arasında ilerler, yolda köşeye yumuşakça kıvrılır; fotoğrafın
  kirpikleri artık kapakla aşağı kaydırılmıyor (gözün beyazında çizik gibi görünüyordu), yerine kapalı kapağın kendi
  kirpikleri kenardan sarkar; dış köşenin üstündeki kirpikler kapanırken kıl temizleme (gri kapanış) ile silinir.
  İki kare arası geçişte önce alttaki kare tam çizilir: düz karışımda kapak yarı saydam görünüp göz bebeği içinden
  seçiliyordu.
- Toplam boyut 2 MB (`assets/rick-eye`), Android'de assets, PC'de sınıf yolu olarak paketlenir.
- Lisans: kapak kareleri CC BY-SA 4.0'dan türediği için o lisanslı; kaynaklar `assets/rick-eye/CREDITS.txt` ve
  Ayarlar → Görünüm'de yazılı. Üretim betikleri `tools/rick-eye/`.
- Bilinen sınır: göz bakış yönü değiştirmez (tek fotoğraf); iki farklı kişinin fotoğrafı birleştiği için kapalıyken
  çok yakından bakınca ten farkı sezilebilir.


## D51 — Çevrimdışı kitaplık, yer kontrolü ve acil durum ekranı (HAS_Disk fikirleri)

Kullanıcı, Raspberry Pi üzerinde çevrimdışı bilgi kutusu kuran HAS_Disk projesine benzer bir şeyi telefonda istedi
ve önerilen üç maddenin hepsini onayladı. Pi ve ayrı Wi-Fi ağı eklenmedi: Kale'nin internet izni yok, yerel ağdaki bir
kutuya bağlanmak da bu kuralı bozardı. Her şey Rick'in içinde.

- **Kitaplar:** Wikipedia'nın yanına isteğe bağlı ZIM kitapları (`kitap-*` grupları): MDWiki (sağlık), iFixit
  Türkçe (tamir), Appropedia (afet ve yaşam), Vikikitap Türkçe. HAS_Disk'teki `zimgit-*` koleksiyonları seçilmedi:
  içleri PDF kitaplar ve tarayıcıda çalışan bir liste; metin araması onlarda işe yaramıyor. Resimsiz sürüm
  varsa o seçilir (`prefixes`, sırayla denenir).
- **Tek kütüphane:** `ZimLibrary` (core) kurulu bütün kitapları tek bir `ZimBackend` olarak sunar; wiki_ara,
  wiki_oku, boşta öğrenme ve kaynak çipleri hepsinde çalışır. Türkçe Wikipedia'nın yolları eskisi gibi düz kalır
  (kayıtlı notlar ve kaynaklar açılmaya devam eder), diğer kitapların yolları `@<grup>/` ile başlar. Aramada
  herhangi bir kitaptaki tam başlık eşleşmesi önce gelir, sonra kitaplar sırayla birer sonuç verir (büyük bir kitap
  diğerlerini dışarı itmesin). Her sonuç ve araç çıktısı kitabın adını (`kitap`) taşır. Telefonda her kitap kendi
  libzim arşivini, PC'de kendi `kiwix-serve` sürecini ilk aramada açar.
- **Kilit:** `tools/lock-models.py --keep` zaten kilitli öğeleri olduğu gibi bırakır, yalnızca yeni kimlikleri
  çözer. Yeni bir kitap eklemek kullanıcının indirdiği Wikipedia'yı "eski sürüm" yapıp 3,7 GB'ı yeniden
  indirtmemeli. `lock-models` iş akışı artık varsayılan olarak böyle çalışır; her şeyi yenilemek için elle
  `refresh_all` seçilir. Bulunamayan isteğe bağlı bir kitap kilidi bozmaz, atlanır.
- **Yer kontrolü:** `StorageCheck` (core): indirilecek bayt (yarım kalmış indirmenin inmiş kısmı düşülerek)
  sığmalı ve telefona 1 GB boş kalmalı. Kontrol hem İndir düğmesinde (onay ekranından önce) hem de
  `ModelInstaller` içinde yapılır. Boş alan 2 GB'ın altındaysa Modeller ekranında kırmızı uyarı ve açılışta,
  her indirmeden sonra sohbette bildirim çıkar.
- **🆘 Acil durum:** `core/emergency/Emergency.kt` sabit içerik (numaralar, deprem anı ve sonrası, enkaz, ilk yardım,
  su, afet çantası); AFAD ve Türk Kızılay'ın halka açık önerilerinden kısa özet ve "112'yi arayın" uyarısı.
  Dil modeli, kitap ya da internet gerektirmez. Sohbetteki 🆘 düğmesi, ☰ menüsü ve "acil durum / ilk yardım /
  deprem oldu" sesli komutuyla açılır. Telefonda "📞 Ara" yalnızca çeviriciyi açar; 114 (UZEM) ve 187 (doğal gaz)
  `CallSafety` acil numaralarına eklendi, yoksa kısa numara diye reddediliyorlardı.
- Testler: `OfflineLibraryTest` (yönlendirme, birleştirme, kurulu olmayan kitap, araç çıktıları, yer kuralları,
  sesli komut, numaralar); masaüstü `AppUiTest` 🆘 ekranını açıp kapatır (ekran görüntüsü `05a-acil-durum`).
- **İngilizce kitaplarda Türkçe arama:** Türkçe sorgu İngilizce dizinde sonuç vermiyordu ("yanık" ≠ "burn").
  Kullanıcıya üç yol sunuldu (böyle kalsın / terim listesi / İngilizce kitapları kaldır); kullanıcı kararı bize
  bıraktı, terim listesi seçildi. `SearchTerms` (core) yaklaşık 250 Türkçe → İngilizce sağlık, ilk yardım, su,
  gıda, barınma, enerji, afet ve tamir terimi içerir. Uzun ifade önce eşleşir ("su arıtma" > "su"). Son kelimede
  Türkçe ek ve k→ğ / t→d / p→b yumuşaması tolerans görür ("yanığa", "kırığı"). Bu tolerans yalnızca 5 harf ve üstü
  köklerde geçerlidir: "deri"/"derin", "yara"/"yarar" karışmasın. Bilinmeyen kelimeler İngilizce aramaya
  katılmaz. Kiwix dosya adında `_en_` olan kitap İngilizce sayılır ve önce İngilizce kelimelerle aranır, sonuç
  yoksa sorgu olduğu gibi aranır. Model İngilizce sorgu verirse (araç açıklaması bunu söyler) liste devreye
  girmez. Sayfalar İngilizce kalır; model kuruluysa Türkçe anlatır. Kitapların tamamı çevrilmedi: GB'larca metin,
  telefonda çok uzun sürer ve sağlık bilgisinde yanlış çeviri tehlikelidir.

## D52 — Hızlı indirme ve indirme kuyruğu (v1.6.1)

**Sorun (kullanıcıdan):** Modeller çok yavaş iniyordu. Bir indirme başlayınca öteki "İndir" düğmeleri kilitleniyordu.

**Hız:** İndirme sunucuları (Kiwix aynası, Hugging Face'in CDN'i) tek bir bağlantının hızını sınırlıyor. Kapı
(telefon) ve rick-kapi (PC) artık 32 MB'tan büyük bir dosyayı 16 MB'lık parçalara bölüyor. Parçaları 4 bağlantıyla
aynı anda, Range isteğiyle indiriyor ve her parçayı dosyada kendi yerine yazıyor (`core/net/ParallelRanges`; ağ
kodu yok, yalnızca plan). Değişmeyen kurallar:
- Her istek ve her yönlendirme yine izin listesinden ve sertifika sabitlemesinden geçer.
- Sunucunun bildirdiği boyut kilit dosyasıyla uyuşmazsa indirme reddedilir.
- Parça sınırını aşan veri reddedilir.
- Sonda SHA-256 hem Kapı'da hem Rick'te hesaplanır.

Önce 1 baytlık bir deneme isteği atılır. Sunucu parça vermiyorsa (200 dönerse) dosya eskisi gibi tek akışla iner.
Kopan bir parça 3 kez yeniden denenir. Süresi dolan imzalı CDN adresi 403 döner; bu durumda deneme kilitteki
adresten yeniden başlar.

Kaldığı yerden devam etme korunuyor. Parçalar sırayla dağıtıldığı için dosyanın boşluksuz bir baş kısmı
(`prefix`) vardır. Hata olursa dosya bu uzunluğa kesilir ve bir sonraki deneme oradan sürer. Kapı ya da Rick
öldürülürse ya da telefon yeniden başlarsa, boşluksuz uzunluk Kapı'da SharedPreferences'ta (`commit`), PC'de
`<sha>.prefix` dosyasında saklandığı için hiçbir zaman bir boşluğun ötesinden devam edilmez.

Alternatif olarak bağlantı sayısını kullanıcıya seçtirmek düşünüldü; gerek görülmedi. 4 bağlantı sunuculara
yük bindirmeden hattı doldurur.

**Kuyruk:** `ModelInstaller` artık iki kilit kullanıyor:
- Onay kilidi: aynı anda tek onay ekranı açılır.
- İndirme kilidi: aynı anda tek aktarım yapılır.

Bir indirme sürerken başka bir "İndir"e basılırsa onay hemen sorulur ve dosyalar "Sırada" görünür. İlki bitince
sıradaki kendiliğinden başlar. Başka bir isteğin sıraya koyduğu dosya ikinci kez onaylanmaz ve indirilmez; o
istek ilkinin sonucunu bekler. Yer kontrolü sıradaki dosyaları da hesaba katar.

PC'nin güvenlik duvarı kapısı (`endSession`), sırada ya da onay aşamasında hiçbir istek kalmayınca bir kez
kapanır. İndirmelerin arasında kapanmaz.

Düğmeler artık yalnızca kendi dosyaları sıradayken kilitlenir. İndirme satırı hızı da gösterir
(`SpeedMeter`, son 4 saniye).

Kapı'da web aramaları da ayrı bir iş parçacığında çalışıyor. Böylece büyük bir indirmenin arkasında beklemiyorlar.

## D53 — Kiwix aynaları, takılmayan parçalar, indirirken uyku ve kapanma (v1.6.2)

**Sorun (kullanıcıdan):** 1.6.1'de iFixit kitabı 1 MB/sn ile iniyordu, takılıp dönüyordu. Rick kendiliğinden uykuya
geçti, sonra kapandı; alkışla uyandırınca yine kapandı. Yeniden açınca indirme baştan başlamış gibi göründü.

**Ölçüm (CI makinesinde, geçici `probe-downloads` iş akışı, sonra silindi):** Kilit dosyasındaki adres
(`mirror.download.kiwix.org`) tek bağlantıda ~1,2 MB/sn, 4 bağlantıda ~4 MB/sn verdi. Kiwix'in kendi resmî ayna
listesindeki sunucular aynı dosyayı tek bağlantıda 7–17 MB/sn verdi (ftp.nluug.nl, mirrors.dotsrc.org,
wi/ny.mirror.driftle.ss; Wikipedia ve Vikikitap için dumps.wikimedia.org). Hepsi Range isteğine 206 döndü.

**Karar — aynalar:** `core/net/KiwixMirrors` bir Kiwix kitap adresinden (yalnızca `zim/` yolları) ayna adreslerini
üretir. Bu adresler izin listesine eklendi (`DownloadPolicy.ALLOWED_HOSTS`) ve sertifikaları sabitlendi (hepsi Let's
Encrypt; 2025 hiyerarşisinin Root YE, YE1–YE3, YR3 anahtarları da eklendi; dumps.wikimedia.org için Wikimedia
listesi). CLAUDE.md'nin izin listesinden bu bilinçli sapmanın gerekçesi: dosyanın içeriğini adres değil kilitteki
SHA-256 belirler. Bir ayna yanlış bayt verirse dosya sonda reddedilir; aynalar indirmeyi yalnızca hızlandırabilir.
Uzantı, boyut, yönlendirme ve sabitleme kuralları aynen geçerlidir. Canlı bir test (`liveKiwixMirrorsThroughThePins`)
CI'da her aynaya sabitlemeyle bağlanıp boyutu doğrular.

İndirme başında tüm kaynaklara aynı anda 1 baytlık deneme isteği atılır (15 sn sınır). Dosyası olmayan, başka boyut
bildiren ya da cevap vermeyen ayna dışarıda kalır. En az iki ayna çalışıyorsa yavaş ana sunucu parça almaz. Her
kaynağa 2 bağlantı düşer (en çok 10), tek kaynakta 4.

**Karar — takılmayan parçalar:** `ParallelRanges` artık "şeritler" (bir bağlantı = bir şerit) ile çalışır. Hata
veren parça kuyruğun sonuna döner, başka bir şerit (çoğu zaman başka bir ayna) alır. Üst üste 4 kez hata veren
şerit bırakılır, diğerleri sürer. İndirme ancak tüm şeritler bırakınca ya da iptal edilince durur. Böylece bir
aynanın kopması indirmeyi durdurmaz.

**Karar — biten parça kaybolmaz:** Önceden hata olunca dosya boşluksuz baş kısmına kesiliyordu; boşluğun ötesindeki
biten parçalar atılıyordu. Artık `PieceProgress` (boşluksuz uzunluk + biten parçaların başlangıçları) saklanır:
Kapı'da SharedPreferences `gate-pieces` (`commit`), PC'de `<sha>.prefix` dosyası (atomik taşıma). 1.6.1'in yalnızca
sayı yazan kaydı da okunur. Bir parça kayda geçmeden önce diske yazdırılır (`force`). Sonraki denemede yalnızca
eksik parçalar iner.

**Karar — Rick kapanınca:** Kapı, isteği gönderen Rick sürecine `linkToDeath` ile bağlanır. Rick ölürse aktarım
durur; biten parçalar kayıtta kalır. Aynı dosya yeniden istenirse eski aktarım iptal edilir, yenisi hemen başlar.
Önceden eski aktarım Kapı'nın tek iş parçacığını meşgul ettiği için yeni istek arkasında bekliyor, ekranda "0 MB"
görünüyordu ("baştan başladı" sanılmasının sebebi buydu). Rick de yarım dosya varken "Yarım kalan indirme kaldığı
yerden sürüyor" ve "Yarım kaldı · İndir'e basınca kaldığı yerden sürer" yazar.

**Karar — uyku:** İndirme sürerken Rick kendiliğinden uykuya geçmez. Uyku ekranı mikrofonu ve ses tanıma modelini
açar; uzun indirmeyle birlikte belleği zorlayabilir.

**Karar — kapanma sebebi:** Kapanmanın sebebi bilinmiyordu. Ayarlar'a "Rick neden kapandı?" bölümü eklendi:
Android'in kendi kaydı (`getHistoricalProcessExitReasons`: çökme, yerel kütüphane çökmesi, bellek yetmedi, yanıt
vermedi, kullanıcı kapattı) ve Rick'in yakaladığı son Kotlin hatasının ilk satırları. Hiçbir şey cihazdan çıkmaz.
Kullanıcı bu satırları paylaşınca asıl sebep düzeltilecek.

## D54 — Compishco yeniden kurulumu: sabit boyutlu holografik bellek ve modelsiz doğaçlama (araştırma motoru)

**Bağlam:** Kullanıcı, Compishco'nun (2006) "820 KB, büyümeyen veri tabanı, doğaçlama konuşma" iddialarının
çözülmesini, test edilmesini ve çözüm bulunmasını istedi. Ayrıntı: `docs/research/COMPISHCO.md` bölüm 6A.

**Karar:** `core/.../core/kompi/` paketi yazıldı. Dil modeli kullanmaz, ağ kullanmaz, durumu 1 MB'ın altındadır:

- `HoloMemory`: hiper-boyutlu (4096 boyut, ±1) vektörlerle sabit 256 KB'lık bellek. Bilgiler (özne, ilişki,
  nesne) XOR ile bağlanıp 32 bankaya üst üste eklenir. Geçici ve kiler katmanları, unutma çarpanı, tekrarla
  pekişme, "unut", unutmayı kapatma ve sabit boyutlu anlık görüntü var. Eşikler sıkı seçildi: 1000 bilgide %100
  doğru, fazlasında "emin değilim" der, **uydurmaz** (ölçülen yanlış pozitif %0). Gevşek eşik daha çok hatırlıyor
  ama %1–7 uyduruyordu; "uydurma yok" ilkesi gereği reddedildi.
- `Dogaclama`: MegaHAL tarzı ileri/geri üçlü kelime zinciri, sabit tablolar (Misra–Gries), sınırlı sözlük. Nadir
  kelimeyi tohum alır, kullanıcıyı ve kendi son cevaplarını tekrarlamaz, özel adların büyük harfini korur.
- `Anla` (kural tabanlı Türkçe ayrıştırıcı ve ELIZA yansıtması), `Duygu` (sönümlenen ruh hâli), `Kompi` (hepsini
  bağlayan, şablonlu cevaplar, tekrar soru fark etme, akraba adını bir kez merak etme).

**Bulgu:** Doğaçlamanın kalitesi okunan metin miktarına bağlı: 113 cümleyle hiç yeni cümle yok, ~500 cümleyle
20 sorudan 5'inde yeni ama anlamı rastgele cümle. Compishco'nun etkileyici cevapları büyük olasılıkla internetten
o an bulunan metnin yeniden birleştirilmesiydi.

**Sonuç:** Paket uygulamaya **bağlanmadı**. Rick'in beyni yerel dil modeli olarak kalır. Olası kullanımlar
(kullanıcı onayı bekliyor): `HoloMemory` → kişi kartları ve unutan hafıza; `Duygu` → ruh hâli; `Kompi` → dil modeli
yüklenemediğinde modelsiz yedek sohbet (cevaplar "doğaçlama, kaynaksız" etiketli). Testler: `KompiTest.kt`
(HoloMemory 7, Anla 5, Dogaclama 5, Kompi 10).

**Ek (2026-12-08) — Rick ile karşılaştırma:** `KompiVsRickBench` (COMPISHCO.md 6B). Rick'in bugünkü hafızası
modele yalnızca en yeni 30 kaydı veriyor; kural katmanı aile bilgilerini kaydetmiyor. Kompi aile bilgilerini
modelsiz kaydedip 0,8 ms'de cevaplıyor ama kalıp dışı cümleleri anlamıyor. Karşılaştırmada bulunan Kompi hatası
düzeltildi: bilgi değişince ("Hayır, kızımın adı Ece", "Annem artık kahve sever") eski değer silinip yenisi yazılıyor.
Ad ve yaşanan yer tek değerli sayılıyor. İki eşit değer ("çay ve kahve") birlikte söyleniyor. Model tarafı bu
oturumda ölçülemedi: Hugging Face'e ağ izni verilmedi.


## D55 — Rick'in yavaşlığı, duymaması ve kısa/"bilmiyorum" cevapları (v1.7.0; önce v1.6.3 olarak planlandı)

**Şikâyet (kullanıcı, telefon + PC):** Rick'in konuşmaya başlaması 15-60 sn sürüyor. Sesi yanlış yazıyor ya da hiç duymuyor.
Cevaplar çok kısa ve yüzeysel, sık sık "bilmiyorum" diyor.

**Bulunan nedenler**
1. *Her turda her şey yeniden okunuyor.* Sistem metni (~5.300 karakter, ≈1.500 token) ve geçmiş her soruda baştan
   okunuyordu (prefill). Telefonda her çağrıda yeni bir LiteRT-LM `Conversation` açılıyordu. Değişen kısım (saat,
   hafıza, uzunluk talimatı) sistem metninin içinde durduğu için hem telefonda hem llama-server'da önbellek (KV cache)
   ilk değişen satırdan sonrasını hiç kullanamıyordu.
2. *PC'de ekran kartı taşması.* `-ngl 99` bütün katmanları 8 GB RX 6600'e zorluyordu, görsel model (mmproj) de GPU'ya
   konuyordu. b12063'te `--fit` varsayılan olarak açık ve `-ngl` kendiliğinden ayarlanıyor; zorlamak taşma ve
   yavaşlama getiriyordu.
3. *Kişisel sorular ansiklopediye gidiyordu.* "Kızım nerede?", "Doğum günüm ne zaman?" gibi sorular "kim/nerede/ne
   zaman" içerdiği için Wikipedia yoluna düşüyordu. Kaynak bulunamayınca "bilmiyorum / internette bakayım mı" çıkıyordu.
4. *Bütçe dardı.* Kolay sorular 256 token ve "1-2 cümle" ile sınırlıydı. Kısa bilgi soruları da "kolay" sayılınca
   cevaplar yüzeysel kalıyordu.
5. *Cümle ortasında kesme.* Dinleme 1,2 sn sessizlikte bitiyordu; düşünürken verilen kısa duraklama cümleyi
   kesiyordu. Alçak ses eşiği de yumuşak sesi duymuyordu.

**Kararlar**
- `PromptLayout`: değişmeyen sistem metni sabit kalır. `--- DURUM ---` ile başlayan değişen kısım son kullanıcı
  mesajının başına taşınır. Önceki turlar birebir aynı kaldığı için motor yalnızca yeni mesajı okur.
- Telefon: `ConversationTracker` ile canlı konuşma korunur. Yeni istek yalnızca bir mesaj ekliyorsa aynı konuşmaya
  gönderilir. Sistem metni değişirse, geçmiş uyuşmazsa ya da ~10.000 karakteri aşarsa konuşma yeniden açılır.
  İptal ya da hata olursa konuşma kapatılır, sonraki istekte temiz başlanır. Kilit (`Mutex`) resimli soruyla
  çakışmayı önler. Düşünme ayarı reddedilirse bir kez ayarsız denenir.
- PC: `-ngl 99` kaldırıldı (`--fit` kendisi ayarlar), görsel model `--no-mmproj-offload` ile işlemcide kalır.
  `cache_prompt` zaten açık; yeni düzenle önbellek gerçekten tutuyor.
- Hafıza: modele 30 kaydın tamamı yerine `MemoryPick` ile seçilmiş kayıtlar gider. Soruyla kök paylaşan eski kayıtlar
  (en çok üçte biri) ve kalanı en yeni kayıtlar olur. Böylece "kızımın adı" eski olsa da gelir.
- Yönlendirici: `PERSONAL` (ben/benim/sen, annem/babam/kızım…, telefonum/anahtarım, doğum günüm, randevum, ilacım…)
  içeren sorular bilgi yoluna gitmez, sohbet/hafıza ile cevaplanır.
- Uzunluk: kolay 384 token; bilgi soruları en az ORTA (768 token) ve "2-4 sahne, ayrıntıyı detay'a yaz" talimatı alır.
- Dinleme: sessizlik 1,6 sn, en düşük ses eşiği 0,007. Android tanıyıcıya da 1,6 sn sessizlik süresi verilir. Bu
  yalnızca bir istektir; bazı telefonlar bunu yok sayabilir.
- Ölçüm: Ayarlar'da "Rick ne kadar hızlı?" son 10 cevabın ilk cümle ve toplam süresini, çağrı sayısını ve hızı
  gösterir. Bu bilgi cihazdan çıkmaz; kullanıcı rakamları bize iletirse sonraki adım ona göre seçilir.

**Ertelenenler**
- PC'de Whisper turbo: daha iyi yazar ama işlemcide gecikmeyi artırır. Önce bu sürümün ölçümleri görülecek.
- Kütüphanede kaynak yokken modelin kendi bilgisiyle ("kaynaksız" etiketiyle) cevap vermesi. Bu, "uydurma yok"
  ilkesini gevşetir, bu yüzden kullanıcının kararına bırakıldı.

## D56 — Kaynak yoksa modelin kendi bilgisiyle "kaynaksız" cevap (v1.7.0, kullanıcı kararı)

**Karar (kullanıcı, 2026-12-08: "Açın"):** Çevrimdışı kütüphanede (Wikipedia, belgeler, notlar, düzeltmeler) hiçbir şey
bulunamayan bilgi sorusunda Rick artık yalnızca "kütüphanemde yok" demiyor. Gerçek bir model varsa onun kendi
bilgisiyle cevap veriyor. Bu, CLAUDE.md'deki "uydurma yok" ilkesinin kullanıcının isteğiyle gevşetilmesidir.
Koruma için:
- Her sahne "kaynaksız" rozetiyle gösterilir (`Verifier`: kanıt yok → `kaynakYok`). Rozetin adı "kaynak yok" yerine
  "kaynaksız" oldu.
- Sayı ve alıntı görselleri yine yalnızca kanıtta geçiyorsa gösterilir. Kaynaksız cevapta bunlar başlık kartına düşer.
- Modele bu turda ayrı bir talimat verilir (`SystemPrompt.SOURCELESS_RULE`): "kaynaklar" boş kalır, emin olmadığı
  tarih, sayı ya da adı söylemez, bilmiyorsa bilmediğini söyler. Kapı varsa sona "doğrulamak için 'internette bak'
  diyebilirsiniz" eklenir (`SOURCELESS_WEB_HINT`). "internette bak" komutu son soruyu zaten kullanıyor.
- Model yoksa (mock) eski davranış sürer. Ayarlar'daki "Kütüphanede yoksa kendi bilgimle cevap ver" anahtarı
  varsayılan olarak açıktır; kapatılırsa eski internet teklifi geri gelir.

## D57 — Kompi Rick'in içinde ve iç meclis (v1.7.0)

**İstek (kullanıcı, 2026-12-08):** Onaylanan v1.7.0 (hafıza, ruh hâli, modelsiz yedek sohbet) ve Kompişko'nun "kendi
aralarında konuşup çözüm üreten robotları" gibi bir şey eklensin. Veri çok düşük kalsın. Kullanıcı sürümlerin tek tek
değil, hepsi birlikte gönderilmesini istedi: v1.6.3 yayımlanmadı, her şey v1.7.0'da çıkıyor.

**Kararlar**
- `RickKompi`, Kompi'yi (D54) Rick'e bağlar. Her mesajı yönlendiriciden sonra, modelden önce duyar (< 1 ms).
  - *Kişi bilgileri:* Kompi'nin anladığı aile ve tanıdık bilgileri üçüncü şahısla ("Kullanıcının kızının adı Elif.")
    `MemoryStore`'a yazılır. Kullanıcının kendisiyle ilgili olanları Rick'in kuralları zaten yakalıyor (6B); çift
    kayıt olmasın diye onlar yazılmaz. Düzeltmede eski cümle silinir.
  - *Anında cevap:* Kompi hafızadan emin bir cevap verirse (`HAFIZA_CEVAP`, güç ≥ 0,45) model çağrılmaz. Kullanıcının
    gördüğü ve silebildiği hafıza listesi aynı değeri hâlâ içermelidir; yoksa soru modele gider. Kullanıcı hafızayı
    tamamen boşaltırsa Kompi'nin hafızası da silinir. Hafıza kapalıyken Kompi hiçbir şey öğrenmez.
  - *Ruh hâli:* `Duygu`'nun ruh hâli sistem metninin değişen kısmına tek satır olarak girer (yalnızca ton).
  - *Model yokken:* sohbet yolundaki mesajlara Kompi cevap verir. Bilgi soruları eski yoldan gider.
  - *Boyut:* durum dosyası (`kompi.json`, şifreli dosyalarla birlikte) sabit ~350 KB. Hafıza kısmı hiç büyümez,
    yalnızca en çok 4096 adlık liste büyüyebilir.
- **İç meclis:** zor sorularda (`selfCheck`) aynı model önce "Öneren", sonra "Şüpheci" olarak kısa düz metin yazar
  (her biri ≤ 220 token). Asıl cevap bu notlar son mesaja eklenerek üretilir. Notlar kanıt sayılmaz; doğrulama
  (5.4) değişmez. Ek model ya da bellek gerekmez. Bir adım hata verirse atlanır. Varsayılan: PC'de açık, telefonda
  kapalı (telefonda her adım ayrı bir model çağrısı ve canlı konuşmayı yeniden açtırır).
- **Telefon ↔ PC konuşması (ertelendi):** Kale'nin internet izni yok, yerel ağ da bu izni ister. Ses (FSK) ya da
  QR ile izinsiz yollar var (COMPISHCO.md 6C). Ancak gerçek odada bayt/sn ve hata oranı ölçülmeden söz verilmeyecek.


## D58 — Telefon ↔ PC bağlantısı: iki yönde de ses, internetsiz (v1.8.0)

**İstek (kullanıcı, 2026-12-08):** Önce "karekodla olsun" dedi. PC'nin kamerası olmadığı için ilk tasarım "PC →
telefon karekod, telefon → PC ses" idi. Ardından kullanıcı "ikisi de sesle olsun, karekodla uğraşmayalım" dedi;
karekod tamamen kaldırıldı (ZXing bağımlılığı da). Bağlantı kesilebilmeli. Her şeyi yapabilmeli: zor soruyu PC'ye
sormak, hafızayı eşitlemek, yapılacakları ve notları eşitlemek.

**Neden ağ değil:** Kale'nin internet izni yok (bölüm 1, 3.1). Yerel ağ (Wi-Fi, soket) aynı izni ister, Bluetooth
ise ayrı izin ve eşleştirme ister. Hoparlör ve mikrofon için yeni izin gerekmez (mikrofon izni zaten var).

**Kararlar**
- **Ses modemi (iki yön de):** Cihaz hoparlörden kısa bip dizileri çalar (48 kHz), karşı taraf mikrofonla 16 kHz'te
  dinler. `SoundModem` iki bant kullanır, her bantta 32 ton (1000–2550 Hz ve 3000–4550 Hz, 50 Hz aralık). Sembol
  başına 10 bit taşınır; sembol 30 ms, Goertzel penceresi 20 ms. 10 sembollük giriş deseni ve faz kilidi kullanılır.
  Çerçeve en çok 120 bayt; başlıkta uzunluk ve tümleyeni, sonda CRC-16 var. Hız yaklaşık 40 bayt/sn.
  Benzetimde gürültü, yankı ve 48/44,1 kHz → 16 kHz dönüşümüyle sınandı. **Gerçek odada ölçülmedi.**
- **Sırayla konuşma:** Çalarken kendi mikrofonu dinlemez. Mesajlar yöne göre mühürlenir (AAD `RICK-LINK-1:P` / `:C`),
  böylece bir cihaz odadan geri gelen kendi sesini karşı tarafın mesajı sanmaz.
- **Eşleşme (anahtar hiç çalınmaz):** PC "Telefonu bağla" ile tek kullanımlık bir P-256 anahtar çifti üretir ve açık
  anahtarını sesle çalar; ~5 sn arayla, en çok 12 kez. Telefon bağlı değilken ekran açıksa kendi açık anahtarıyla ve
  şifreli bir "merhaba" ile cevap verir. İki taraf ECDH ile aynı sırrı hesaplar. Anahtar şudur:
  SHA-256(etiket + sır + iki açık anahtar). Odada dinleyen biri anahtarı öğrenemez. İki ekranda da aynı 4 haneli
  kod görünür; araya giren üçüncü bir cihaz farklı kod gösterir. PC "merhaba"yı çözebilince, telefon da PC'nin
  şifreli alındısını duyunca eşleşme onaylanır.
- **Mesajlar:** JSON → deflate → AES-256-GCM (12 bayt nonce). Çerçeve başlığı: mesaj no (2 bayt), sıra, adet. Bir
  mesajın parçası eksik kalırsa alıcı oda sessizleşince (1,8 sn) eksik parçaları `Got` ile ister. Gönderen yalnızca
  onları yeniden çalar (her mesaj için en çok 3 kez). Tamamlanan bir mesaj ikinci kez işlenmez.
- **Ses yavaş olduğu için kısa:** Bir cevap en çok 700 karakter, ayrıntı en çok 600 karakterdir (~15–25 sn bip).
  Eşitleme her turda ~800 karakterlik değişiklik taşır, en eskiden başlar. Fazlası varsa "daha var" denir, bir
  sonraki tur kaldığı yerden devam eder. İlk eşitlemeden sonra bir tur birkaç yüz bayttır.
- **Ne yapar:**
  - *PC'ye sor:* telefondaki soru PC'nin modeline (iç meclis açık) gider. Cevap sesle döner ve telefonun sohbetine
    "💻 … cevapladı" kartıyla eklenir; PC'nin ekranında da görünür. Sohbette "PC'ye sor: …" ya da "…, PC'ye sor"
    demek ekranı açar ve soruyu kendiliğinden gönderir.
  - *Eşitle:* hafıza ve yapılacaklar iki yönde eşitlenir. Yalnızca karşı tarafın son onayından sonra değişenler
    gider; az önce karşıdan geleni geri göndermez. Silinenler için not tutulur (hafıza en çok 500, yapılacaklar 300),
    böylece eşitleme silineni geri getirmez. Yapılacaklarda en son değişiklik kazanır. Hafıza kapalıysa hafıza
    eşitlenmez.
- **Sesli konuşma (kullanıcı: "Bağlantı biple olsun da, konuşmalar sesli de olabilmeli"):** Bilgiyi bipler taşır.
  İki cihaz ne konuştuğunu Rick'in sesiyle de söyler, iki robotun konuşması gibi:
  - Telefon: "PC, sana bir şey soracağım."
  - PC: "Telefon soruyor: …", sonra "Cevabım hazır, telefona gönderiyorum."
  - Telefon cevabı okur.
  - Eşitlemede iki taraf da kaç bilgi geldiğini söyler; eşleşince ikisi de 4 haneli kodu söyler.
  Sıra korunur: cihaz önce konuşur, sonra cevap biplerini çalar. Karşı taraf o sırada sessizce bekler, böylece söz
  ve bip üst üste binmez. Eşleşme bipleri gidip gelirken hiçbir şey söylenmez. Bağlantı ekranındaki "🔊 Konuşmaları
  sesli söyle" anahtarıyla kapatılır (varsayılan açık). Rick'in sesi kapalıysa hiçbir şey söylenmez. Soru,
  sohbette sesle de sorulabilir: "Rick, PC'ye sor: …".
- **Duygu ve doğallık (kullanıcı: "Gayet doğal, Kompişko gibi duygu vs her şey olmalı"):** `LinkTalk` ve
  Kompi'nin `Duygu`su (D54/D57) kullanılır.
  - *Kendi ruh hâli:* Her cümle cihazın o anki ruh hâline göre seçilir (neşeli, mutlu, sakin, hüzünlü, kırgın,
    meraklı). Aynı cümle üst üste söylenmez; son 12 cümle hatırlanır.
  - *Karşının ruh hâli:* Her mesaj göndericinin ruh hâlini tek bir kelimeyle taşır (birkaç bayt). Karşı taraf bu
    değiştiğinde bir kez tepki verir ("Biraz keyifsiz gibisin, iyi misin?") ve kendi ruh hâli de biraz ona
    kayar (empati).
  - *Olaylar duyguyu değiştirir:* tanışmak ve uzun aradan sonra buluşmak sevindirir, yardım almak sevindirir,
    ayrılmak biraz üzer, cevapsız kalmak biraz kırar. Hepsi zamanla söner (`Duygu.nudge`, yarı ömür 45 dk).
  - *İlişki hafızası:* kaç kez ve en son ne zaman konuşulduğu tutulur (`talks`, `lastTalkAt`). Selam buna göre
    değişir: ilk tanışma, "uzun zamandır konuşmamıştık, seni özledim", "yine biz".
  - *Soruya tepki:* PC zor soruya ("Güzel soru, iç meclisimi toplayayım") ve kolay soruya ("Hemen söylüyorum")
    farklı tepki verir. Telefon cevaptan sonra teşekkür eder.
  - Ekranda iki tarafın yüzü ve ruh hâli görünür (😄 neşeli · 😔 hüzünlü …). PC modelinin cevabının tonu zaten
    ruh hâli satırıyla ayarlanır (D57); doğruluk kuralları değişmez.
- **Kesme:** İki tarafta da "Bağlantıyı kes" anahtarı siler. Önce "güle güle" çalınır; karşı taraf duyarsa o da
  unutur, duymazsa orada da basılır. Anahtar olmadan hiçbir mesaj açılamaz.
- **Veri düşük:** yalnızca metin gider. Ses kaydı, görüntü ya da model dosyası gitmez; mikrofon sesi saklanmaz.
- **Güvenlik:** `:core` ağ kodu içermez (`check-core-no-network.sh`). Kale'ye yeni izin eklenmedi. Gelen cevap
  "veri"dir: ağ isteği ya da riskli işlem tetikleyemez. "Tam offline mod" bağlantıyı kapatmaz, çünkü bağlantı ağ
  kullanmaz.
- **Bilinen sınırlar:** İki taraf da yalnızca bağlantı ekranı açıkken dinler. O sırada mikrofon eller serbest
  beklemeden alınır ve ekran uykuya geçmez. Cihazlar yakın olmalı (bir karış), iki cihazın sesi açık olmalı.
  Gürültülü odada eksik parçalar yeniden istenir; olmazsa ekran ne yapılacağını söyler.

## D59 — Telefon ve PC aynı gelişmiş: büyümeden gelişen, paylaşılan öğrenme (v1.8.0)

**İstek (kullanıcı, 2026-12-08):** "PC ve uygulama aynı gelişmiş olmalı. Kompişko gibi sürekli kendilerini
geliştirebilmeli; zekâ seviyeleri ve bilgileri yer kaplamadan çok zekileşebilmeli."

**Gerçekçi sınır:** Dil modelinin kendisi (ağırlıkları) cihazda eğitilmez. Telefonda ya da 8 GB'lık kartta güvenilir
yerel eğitim yok ve her eğitim gigabaytlarca yer ister. Gelişen kısım, Rick'in öğrendikleri ve okuduklarıdır.
Model her soruda bunları kullanır.

**Kararlar**
- **Büyümeyen defter, Kompişko'daki gibi unutma:** Dersler (en çok 200) ve okuma notları (en çok 300) eskiden
  sırayla siliniyordu (ilk giren ilk çıkar). Artık her kaydın ne kadar işe yaradığı tutulur (`uses`, `lastUsed`).
  Bir kayıt bir cevaba bağlam olarak verildiğinde değeri artar. Defter dolunca en değersiz kayıt unutulur:
  değer = (1 + kullanım) × (kullanıcının düzeltmesiyse 3) × 2^(−yaş/30 gün). Sık kullanılan bilgi kalır, hiç
  kullanılmayan söner. Boyut sabittir. Kompi'nin hafızası zaten sabit ~350 KB'dır (D54).
- **Kendi eksiğinden öğrenme:** Kütüphanede cevabı bulunamayan bilgi sorusu "eksik" listesine yazılır (en çok 60).
  Boşta okuma önce bunları araştırır.
- **Merak zinciri:** Okunan bir makalenin girişindeki özel adlar (en çok 3) merak listesine girer. Diğer bir deyişle,
  Rick okudukça yeni konular bulur. Sıra: eksikler → öbür cihazın okudukları → kullanıcının soruları, kitapları,
  hafızası → merak.
- **Aynı gelişmiş (bağlantı üzerinden):** Eşitleme, hafıza ve yapılacakların yanında şunları da taşır:
  - *Dersler:* düzeltmeler ve beğenilen cevaplar (beğenilen cevabın ilk 300 harfi).
  - *Okunan makalelerin yalnızca başlıkları:* Karşı taraf aynı makaleyi kendi internetsiz kütüphanesinden okur.
    Böylece ses hattından makale metni geçmez, birkaç bayt yeter.
  - Birinin öğrendiğini öbürü de öğrenir. Kendini geliştirme kapalıysa bunlar paylaşılmaz.
- **İç meclis telefonda da varsayılan açık:** yalnızca zor sorularda çalışır; Ayarlar'dan kapatılabilir.
- **Gelişim seviyesi:** 1 + √(düzeltme×4 + beğeni×2 + not + kullanım/3 + okunan konu/5). Hafıza ekranında görünür.
  Bağlantıda iki taraf seviyelerini söyler ("Seviyem 6, seninki 9. Senden öğreneceğim çok şey var!").

## D60 — Kullanıcı uğraşmadan kendi kendine öğrenme (v1.8.0)

**İstek (kullanıcı, 2026-12-08):** "Kendini geliştirmesiyle ben uğraşamam; kendi öğrenmeli, verilerle."

**Kararlar**
- **Örtük geri bildirim (`ImplicitFeedback`):** 👍/👎 gerekmez. Cevaptan sonraki mesaja bakılır:
  - Kısa bir teşekkür ya da övgü ("Teşekkürler", "Süper", "Sağ ol"; içinde "ama/fakat" yoksa) cevabı iyi örnek
    olarak saklar.
  - "Anlamadım", "olmadı", "yanlış" ya da aynı sorunun başka sözlerle tekrarı (terimlerin %70'i ortak) soruyu
    "eksik" listesine yazar. Rick boştayken önce onu araştırır.
  - Rick'in kendi notları (düzeltme onayı, PC'nin cevabı) bu değerlendirmeye girmez. Kendini geliştirme
    kapalıysa hiçbir şey yapılmaz.
- **Okuyacak konu hiç bitmez:** Kullanıcının ilgi alanlarından okunacak bir şey kalmayınca Rick genel kültürden geniş
  bir konu seçer: bilim, tarih, coğrafya, sağlık, kültür, teknoloji; ~90 başlangıç konusu. Bu en çok 10 dakikada
  bir olur; kullanıcının konuları hep önce gelir. Okuduklarındaki adlar merak zincirini (D59) sürdürür.
  Kaynak, cihazdaki internetsiz kütüphanedir (Wikipedia ve kurulu kitaplar).
- **Eksik sorudan okunan not** bir kullanım puanıyla başlar, kolay unutulmaz.
- Sınır: dil modelinin ağırlıkları değişmez (D59). Okuma için internetsiz Wikipedia kurulu olmalıdır. Rick yalnızca
  uygulama açıkken ve boştayken okur.

## D61 — Stüdyo: sesle, yazıyla ve fotoğraftan 3D çizim, şema ve grafik (v1.9.0)

**İstek (kullanıcı, 2026-12-08):** "Three.js eklenebilir mi?" ve ardından: "Profesyonel olsun, en az şeyle en güçlü,
her ihtimali yapsın; görsel atarak ve söyleyerek çizsin, en hızlı şekilde."

**Kararlar**
- **Çizim veridir, kod değildir (`StudioScene`):** Rick (hazır çizim, hızlı düzenleme ya da dil modeli) küçük bir JSON
  yazar: 3D nesneler (19 şekil), şema kutuları ve okları ya da grafik çubukları. Modelin yazdığı hiçbir şey
  çalıştırılmaz. Her alan sınırlanır: en çok 400 nesne, 30 kutu, 24 çubuk, ±100 birim konum; renkler yalnızca
  `#RRGGBB` ya da bilinen renk adları; tanınmayan şekil küre olur.
- **Hız sırası:** önce hızlı düzenleme (modelsiz, milisaniyeler: "Mars'ı mavi yap", "durdur", "bahçeye havuz ekle"),
  sonra hazır çizimler (güneş sistemi, Dünya-Ay, DNA, 20 elementin atomu, 5 molekül, ev, ağaç, şekiller, fotosentez,
  su döngüsü; kullanıcının kendi sayılarından grafik, "a -> b -> c" akışından şema). Hiçbiri uymazsa dil modeli
  çizer; bozuk JSON'da bir kez daha istenir.
- **Doğrulama (bölüm 5.4):** Grafikteki bir sayı kullanıcının isteğinde birebir geçmiyorsa çubuk soluk çizilir,
  yanına "?" konur ve kaynak "kaynak yok · doğrulanmadı" olur.
- **Görüntüleyici:** Three.js r187, esbuild ile tek bir HTML dosyasına gömülür (`studio-web/` →
  `assets/studio/studio.html`, ~640 KB). Bloom ışıması, yörünge kamerası, PNG ve GLB dışa aktarma içerir. Şema ve
  grafik SVG ile çizilir.
  - **Ağ yok:** Sayfanın CSP'si her isteği yasaklar (`default-src 'none'; connect-src 'none'`). Android'de
    WebView ağ yüklemeyi engeller, her yönlendirmeyi reddeder, paket dışı her isteğe boş cevap verir. Kale'nin
    zaten internet izni yok.
  - CI `tools/check-studio-offline.sh` ile CSP'yi ve dış kaynak olmadığını denetler.
- **Ortak durum (`StudioModel`):** Sohbetten "güneş sistemini çiz" denince Stüdyo sekmesi açılır ve çizim hazır olur.
  Stüdyo açıkken söylenen düzenlemeler ("Dünya'yı büyüt") çizime gider. 20 adım geri alma vardır.
- **Görselden:** Kâğıda çizilmiş bir şeyin ya da bir nesnenin fotoğrafı görebilen modele (Gemma 4 / PC'de görüntü
  projektörü) verilir, model aynı JSON'u yazar. Görebilen model yoksa bu söylenir ve Sistem → Modeller gösterilir.
- **Yedek çizim:** WebView yoksa ya da 10 saniyede açılmazsa Stüdyo aynı sahneyi Compose ile basit çizer (diskler,
  kutular, çubuklar; sürükleyerek döndürülür). Linux CI testleri de bunu kullanır.
- Sınırlar: Model yokken yalnızca hazır çizimler ve düzenlemeler çalışır. Görselden çizim, görebilen bir modelin
  kalitesine bağlıdır. Gerçek cihazda ölçülmedi. (v1.10.0'da görselden çizim modelsiz de çalışır: D64.)

## D62 — Rehber: "Bunu nerede yaparım?" sorusuna yer gösterme (v1.9.0)

**İstek (kullanıcı, 2026-12-08):** "Konuşurken benim ne istediğimi, hangi sekmede yapmam gerektiğini önerebilsin.
Karışık olunca neyi nerede yapacağımı seçemeyebilirim."

**Kararlar**
- **Kurallı, modelsiz (`Guide`):** Uygulamadaki 23 yer (sekme + bölüm) için anahtar sözcükler tutulur. Rehber yalnızca
  kullanıcı yolunu kaybetmiş gibi konuştuğunda devreye girer: "nerede", "nasıl yaparım", "… istiyorum ama…".
  "Everest kaç metre?" gibi sıradan sorular rehbere gitmez. Cevap anında gelir, model gerekmez.
- **Rehber kartı:** Kartta yer ("🧭 Stüdyo → Görselden"), ipucu, adım adım yol ("Alttaki 2. sekmeye, Stüdyo'ya
  dokunun."), **Aç ve başlat** ve **Yerini göster** düğmeleri ve olası iki yer daha bulunur. Sesle de çalışır:
  "aç" / "evet" açar, "göster" yeri gösterir.
- **Yerini göster:** Ekran kararır, basılacak sekme parlar ve adımlar okunur. Parlayan sekmeye ya da "Oraya git"e
  basınca oraya gidilir. Amaç kullanıcının yolu bir dahaki sefere kendisinin bulmasıdır.
- **Çizim istekleri rehbere uğramaz:** "Güneş sistemini çiz" doğrudan Stüdyo'yu açar ve çizer.
- **"Ne yapabilirim?":** Kısa bir tur açılır; her sekmeden bir yer çip olarak gösterilir.

## D63 — Yeni arayüz: beş sekme, Araçlar ızgarası, 3D çekirdek (v1.9.0)

**İstek (kullanıcı, 2026-12-08):** "Arayüzü daha profesyonel yap, önce örnek görseller at, onaylarsam yaparız; tüm
sekmeleri görmem lazım." Taslaklar gönderildi, kullanıcı "Tamam" dedi.

**Kararlar**
- **Beş sekme:** Rick · Stüdyo · Araçlar · Hafıza · Sistem (rehberin "2. sekme" demesi bu sıraya bağlıdır).
  - ☰ menüsü kaldırıldı. İçindekiler Araçlar sekmesinde kart olarak duruyor: acil durum, brifing, yapılacaklar,
    kitaplık, bağlantı, ev, kamera, el kontrolü, el ile yönet, uyku.
  - Hafıza: üstte seviye halkası, altında üç bölüm (Hakkımda / Öğrendikleri / Belgeler).
  - Sistem: üç bölüm (Modeller / Ağ kaydı / Ayarlar).
- **Geniş pencere (PC):** 840 dp'den genişse alt çubuk yerine sol kenar menüsü kullanılır. 1180 dp'den genişse sohbetin
  yanında bir panel açılır: son çizim ve açık yapılacaklar.
- **3D çekirdek:** Yeni varsayılan görünüm. Dönen tel küre, parlayan çekirdek, iki eğik yörünge ve kıvılcımlardan
  oluşur. Dinlerken sesle büyür, düşünürken hızlanır, konuşurken heceyle atar. Herkes bir kez bu görünüme geçer;
  eski görünümler Ayarlar → Görünüm'de seçilebilir.
- "Çevrimdışı" rozeti hep görünür.
- **PC'de Stüdyo görüntüleyicisi:** `ca.weblite:webview` 1.14.1 kullanılır (Maven Central, MIT). Bu kütüphane
  Windows'un kendi WebView2'sini Swing bileşeni olarak gömer ve Compose'a `SwingPanel` ile eklenir. Sayfa yerel bir
  dosyadan açılır. `file:`, `about:` ve `data:` dışındaki her yönlendirme reddedilir.
  - WebView2 yoksa (eski Windows 10) yedek çizime geçilir.
  - Bu yerel (heavyweight) bir pencere olduğu için Compose'un açılır pencereleri Stüdyo tuvalinin altında kalabilir.
    Paneller tam ekran açıldığından bu sorun olmaz.
  - JavaFX WebView seçilmedi: 50 MB'tan büyük, Three.js'te WebGL desteği zayıf. JCEF seçilmedi: 150 MB'tan büyük.
- Geniş pencerede adı ve "Çevrimdışı" rozetini yalnızca kenar menüsü gösterir; sohbet başlığı tekrar etmez.
  Mark 2 açıksa yan panel açılmaz, çünkü Mark 2'nin kendi panelleri var.
- Cevap kartları büyüyerek açıldığı için sohbet, yeni cevaptan sonra 1,5 saniye boyunca kartların büyümesini izleyip
  aşağı kayar. Öncesinde rehber kartı küçük telefonda yazı alanının altında kalıyordu.
- PC düzeni testleri gerçek 1280 piksellik bir test penceresinde çalışır (`WideUiTest`). Varsayılan test penceresi
  1024 piksel olduğu için kenar menüsüyle Mark 2'ye yer kalmıyordu.

## D64 — Fotoğraftan modelsiz 3D (v1.10.0)

**İstek (kullanıcı, 2026-12-08):** "Fotoğraftan çizim için görebilen bir model kurulu olmalı. Ee, bunu yapamaz mıyız?"

**Karar:** Görselden çizim artık hiçbir model olmadan da çalışır. Ortak çekirdekte (`ImageTo3D`) iki yol var:
- **Kâğıttaki çizim → katı şekiller:**
  - Mürekkep, kâğıdın çevresine göre bulunur (yerel ortalama eşiği). Böylece sayfadaki gölge mürekkep sayılmaz; renkli
    kalem de yakalanır.
  - Kopuk çizgiler bir piksel kalınlaştırılıp birleştirilir. Her parçanın kapalı alanları doldurulur.
  - Dış çizgi, piksel kenarlarından çıkarılıp Douglas–Peucker ile birkaç düz kenara indirilir. Şekil Three.js
    `ExtrudeGeometry` ile kaldırılır (yeni şekil türü `extrude`: düz bir nokta listesi ve delikler).
  - Başka bir şeklin içinde kalan şekil (evin penceresi) öne çıkar.
  - Dolu bir şeklin içine çizilmiş çizgiler (kapı, çatı çizgisi) yüzünde alçak bir sırt olarak kalır.
  - Sayfanın etrafındaki çerçeve dolu bir levhaya dönüşmez, çerçeve olarak kalır.
  - Renk: renkli kalem kendi rengini korur (çizginin en doygun kısmından alınır). Kurşun kalem ve siyah mürekkep
    Stüdyo'nun renklerini alır. İstekteki renk sözcüğü ("mavi") her şeyi o renge boyar.
- **Fotoğraf → renkli kabartma:**
  - 72 hücrelik bir ızgarada aydınlık yükseklik olur. Fotoğrafın kenarları ortasından aydınlıksa ters çevrilir,
    böylece konu zeminden yükselir.
  - Her hücre fotoğrafın rengini taşır. Yeni şekil türü `relief`: yükseklikler 62 harflik bir alfabeyle, renkler
    altı onaltılık hane olarak tek bir metinde.
- **Hangisi:** Kâğıt gibi görünen bir sayfa (çoğu düz, açık ve renksiz; az mürekkep; dokusuz) çizim sayılır, gerisi
  fotoğraf. "çizimimi / kâğıttaki / karalama" sözleri çizimi, "kabartma" sözü kabartmayı seçtirir.
- **Model varsa:** Görebilen model önce denenir ve nesneleri tanıyıp çizer. Kullanıcı kendi çizgisini ya da
  kabartmayı istediyse model atlanır. Modelin cevabı bozuksa görselin kendisi kullanılır.
- **Platform:** Telefonda `ImageDecoder` (fotoğrafın yönü uygulanır), PC'de `ImageIO` görseli 480 piksele küçültür.
  İzleme 200 pikselde yapılır; testte 10–110 ms sürdü.
- **Güvenlik:** Modelin yazdığı `extrude` ve `relief` verileri de sınırlanır: en fazla 1.200 nokta ve 30 delik,
  128×128 hücre. Alfabe dışı harf ya da yanlış uzunlukta renk verisi gelirse şekil düşürülür.
- **Yedek çizim:** WebView olmadan Compose çizimi bu şekillerin ön ve arka yüzünü, kabartmanın hücrelerini çizer.
  Kâğıt her zaman önce çizilir.
- **Sınırlar:**
  - Model olmadan neyin çizildiği bilinmez ("ev" demez), yalnızca şekli kaldırır.
  - Birbirine değen çizimler tek parça olur (ağacın gövdesi ile tepesi).
  - Kabartma derinlik ölçmez; aydınlığı yüksekliğe çevirir.
  - Gerçek kâğıt fotoğraflarıyla telefonda denenmedi; testler çizilmiş görsellerle yapıldı.


## D65 — Telefonda derinlik modeli: fotoğraf gerçek 3D olur (v1.10.0)
- **İstek:** "İyi yapacak, gerekirse model indirelim, telefonda en iyisi olmalı." D64'teki kabartma derinlik
  ölçmüyordu, aydınlığı yüksekliğe çeviriyordu.
- **Seçim: Depth Anything 3 Small (LiteRT), `litert-community/Depth-Anything-3-Small`, apache-2.0, 55 MB.**
  - `probe.yml` ile CI'da indirilip çalıştırıldı. Giriş `[1, 3, 896, 504]` (NCHW, dikey, ImageNet normalleştirme),
    çıkış `[1, 1, 896, 504]` derinlik. Yapay bir sahnede gökyüzü uzak, zemin yakın çıktı: büyük değer = uzak.
  - CI'ın CPU'sunda 2,4 s; kartına göre Pixel 8a GPU'sunda 0,9 s. Model kartı grafiğin tamamının GPU'da çalıştığını
    ve resmî PyTorch sonucuyla korelasyonun 0,9995 olduğunu yazıyor.
  - Karşılaştırılan: MiDaS small (`litert-community/MiDaS-small`, MIT, 33 MB, 256×256, CI CPU'sunda 95 ms). Çok daha
    hızlı ama ayrıntısı belirgin şekilde az ve kare girişte fotoğrafı sıkıştırıyor. İstek "en iyisi" olduğu için DA3.
  - Hash ve revizyon `lock-models` ile Hugging Face API'sinden kilitlendi (SHA-256 `e170369a…`, probe'un ölçtüğüyle
    aynı). Kurulum sihirbazının önerdiği pakete girmez; Stüdyo → Görselden'de tek düğmeyle Kapı üzerinden indirilir.
- **Çalıştırma:** `com.google.ai.edge.litert:litert` 2.4.1 ve `litert-gpu` 2.4.1 (Google Maven'de son sürüm).
  `CompiledModel` önce GPU+CPU ile açılır, GPU modeli reddederse yalnız CPU ile. Model ilk kullanımda yüklenir ve
  uygulama açıkken bellekte kalır.
  - LiteRT, Google Play'in model dağıtım kütüphanesini (`com.google.android.play:ai-delivery`) de getiriyor. Bu
    kütüphane yalnızca `AiPackModelProvider` sınıfında kullanılıyor (Play üzerinden indirme); Rick bu sınıfı
    kullanmıyor. Bu yüzden tüm yapılandırmalardan çıkarıldı. Kale'nin internet izni yine yok
    (`check-no-internet.sh`).
- **Fotoğrafın hazırlanması (`DepthInput`, çekirdekte, testli):**
  - Fotoğraf 504×896'ya sığdırılır, uzatılmaz. Kalan bantlar ortalama renktir (normalleştirmeden sonra 0). Kart,
    kare doldurmanın korelasyonu 0,977'ye düşürdüğünü yazıyor; döndürmek ise "yukarı"yı bozar.
  - Çıkış bantlardan kırpılır, `1/derinlik` ile yakınlığa çevrilir ve 0…1'e ölçeklenir.
- **Sahne:** 128 hücrelik bir `relief`, dik durur (`rot [90, 0, 0]`): yakın yerler izleyiciye doğru gelir. Renkler
  fotoğraftan gelir.
  - Yakınlık iki gruba net ayrılıyorsa (Otsu oranı > 0,8; ayrım çizgisine yakın hücreler < %10; ön kısım %8–85),
    arka plan kesilir (`cut`). Böylece konu tek başına durur. Eşit skorlu boş aralıkta ayrım çizgisi ortaya konur.
    Düz bir eğim (oran 0,75) kesilmez.
  - Sayfa, `cut` kabartmada 0. seviyedeki hücrelere değen üçgenleri ve derinliğin sıçradığı dik duvarları (aralığın
    %30'undan fazla) çizmez. Böylece lastik gibi uzayan yüzler oluşmaz. Kullanılmayan noktalar geometriden atılır:
    görünüm konuyu çerçeveler, GLB'de gizli hücre kalmaz. Yedek Compose çizimi de dik ve kesik kabartmayı çizer.
  - Konunun kenarındaki bir sıra hücre atılır (rengi arka planla karışık olur). Kamera gösterilen kısma, kesikse
    yalnız konuya bakar. En yakın %0,5 dışarıda bırakılarak ölçeklenir (küçük bir konunun tepesi düzleşmesin).
  - Sayfa 62 basamaklı yükseklikleri iki hafif geçişle yumuşatır (kesik kenarın üstünden karıştırmadan); yoksa
    halkalar görünüyordu. Fotoğraf renginin bir kısmı kendi ışığıyla parlar; böylece renkler fotoğraftaki gibi kalır,
    ışık yalnızca şekli gösterir.
  - Yapay bir sahneyle (duvar önünde bir top) Three.js sayfasında önden ve yandan bakılarak kontrol edildi.
- **Sıra:** Kâğıttaki çizim her zaman izlenir (derinlik sorulmaz). Fotoğrafta derinlik modeli varsa ilk o
  kullanılır, sonra görebilen dil modeli, sonra aydınlık kabartması. "kabartma" ya da "çizimimi" sözleri derinliği
  atlatır. Model hata verirse sıradaki yol denenir.
- **PC:** Masaüstünde LiteRT'nin JVM sürümü olmadığı için derinlik yok; PC'de görebilen model ve D64 yolları kalır.
- **Sınırlar:** Gerçek bir telefonda henüz denenmedi. Doğruluk model kartına ve CI'daki deneme çalıştırmasına
  dayanıyor. GPU'su olmayan telefonlarda birkaç saniye sürebilir.

## D66 — Stüdyo bazı telefonlarda boş: kendini sınayan çizim (v1.10.1)
- **Belirti (kullanıcının ekran görüntüsü):** Stüdyo'da tuval boş. 3D sayfası açılmış (⟲, PNG, GLB düğmeleri var;
  sayfa "hazır" demiş). Derinlik modeli 1,8 s'de cevap vermiş. Eski çizim ("Ev") de boş. Hiçbir hata gelmemiş.
- **Olası nedenler** (telefonda doğrulanamadı; ADB kaydı yok):
  - Parlama efekti (UnrealBloom, EffectComposer) ara görüntüleri yarım hassasiyetli (half-float) dokulara çizer.
    Bunu desteklemeyen WebView'ler hiçbir hata vermeden boş görüntü üretir.
  - Ya da WebView'in GPU bağlantısı kopar (webglcontextlost). Derinlik modelinin GPU'yu kullanması buna yol açabilir.
- **Çözüm:**
  - Sayfa, tuval ilk kez boyut aldığında bir deneme görüntüsü (ekranı kaplayan turuncu bir kare) çizer ve ortadaki
    pikseli okur: önce doğrudan, sonra parlama zinciriyle.
    - Parlama zinciri boş çıkarsa parlama kapatılır, sahne doğrudan çizilir.
    - Doğrudan çizim de boşsa uygulamaya `webgl-blank` gider.
  - `webglcontextlost` olayında uygulamaya `webgl-lost` gider; bağlantı geri gelirse sahne yeniden kurulur.
  - Uygulama `webgl-blank` ve `webgl-lost` gelince Compose'un basit görünümüne geçer ve bunu söyler.
  - Basit görünüm dik duran fotoğraf kabartmasını önden bakarak açar, konuyu ortalar ve çerçeveyi doldurur. Hücreler
    aralıklarından biraz büyük çizilir; böylece yüzey noktalı değil, tek parça görünür.
  - fps sayacı yalnızca hareket sırasındaki kareleri sayar. Önceden boşta geçen süre de sayıldığı için "1 fps"
    gibi yanıltıcı değerler gösteriyordu.
- **Doğrulama:**
  - Playwright'ta üç durum denendi: normal, parlama boş (sayfa parlamayı kapatıp çizdi) ve her şey boş (`webgl-blank`
    gitti). `readPixels` boş döndürülerek taklit edildi.
  - Basit görünüm masaüstü testinde derinlik sahnesiyle çizildi.
  - Kullanıcının telefonunda sorunun gerçekten bu olup olmadığı bilinmiyor.

## D67 — Stüdyo'yu uygulama kendisi gösteriyor; çizimler daha net (v1.11.0)
- **Belirti (kullanıcı, v1.10.1'den sonra):** Stüdyo ekranı hâlâ siyah. Ama PNG kaydı çalışıyor; yani sayfa
  çiziyor, çizilen görüntü ekrana gelmiyor. D66'daki kendini sınama bunu yakalayamadı. Çünkü `readPixels` sayfanın
  kendi çizimini okur, telefonun ekranını görmez.
- **Neden:** Bazı telefonlarda WebView, içindeki WebGL tuvalini ekrana hiç basmıyor. Olası yollar: Compose
  `AndroidView` içindeki WebView'in GPU birleştirmesi, saydam WebView arka planı, ya da görünmez sanıldığı için
  `requestAnimationFrame` döngüsünün durması. Hangisi olduğunu telefona erişmeden bilmek mümkün değil; çözüm
  hepsini birden devre dışı bırakmalı.
- **Çözüm: ayna (Android'de her zaman açık):**
  - Uygulama sayfadan her kareyi ister (`window.Studio.frame(w, h)`). Sayfa kareyi uygulamanın verdiği boyutta
    çizer ve JPEG olarak geri yollar. PNG kaydının kullandığı yol budur; kayıt çalışıyorsa ekran da çalışır.
  - Kare Compose'da bir `Image` olarak WebView'in üstünde gösterilir. WebView'in kendi ekran çıktısı artık önemsiz.
  - Sayfanın kendi düzeni (boyutu 0 bile olsa) ve `requestAnimationFrame` artık gerekmez. Animasyon adımı da
    kare isteğiyle atılır.
  - Resim dokunma almaz; dokunuşlar alttaki WebView'e gider. Döndürme ve yakınlaştırma eskisi gibi çalışır.
  - Bir kare geldiğinde bir sonraki istenir; yavaş telefon daha az kare alır, kuyruk oluşmaz. Değişiklik yoksa
    sayfa "same" der, uygulama 80 ms'de bir yoklar. Kareler JPEG'dir (uzun kenar en çok 1600 px, yaklaşık 20–150
    KB). İki bitmap sırayla kullanılır; her kare için yeni bellek ayrılmaz.
  - 12 saniye hiç kare gelmezse basit görünüme geçilir (`webgl-blank`).
  - Masaüstünde (PC) değişiklik yok; orada WebView doğrudan gösteriliyor.
- **Çizim kalitesi ("dandik" görünüyordu):**
  - Parlama zincirinin ara görüntüsü kenar yumuşatmasızdı. Tuvalin `antialias` ayarı bu zincirde işe yaramaz ve
    her kenar tırtıklı çıkar. Artık 4x MSAA ile çiziliyor (WebGL 2). Parlama yalnızca uzay sahnelerinde ya da
    parlayan nesne olduğunda açık; diğer sahneler doğrudan, kenar yumuşatmalı çiziliyor.
  - Ortam ışığı eklendi: Three.js `RoomEnvironment`, sayfanın içinde üretiliyor, hiçbir şey yüklenmiyor.
    Yüzeyler artık yumuşak yansıma alıyor.
  - Uzay dışı sahnelerin arkasında hafif bir renk geçişi var.
  - Zemin düzlemi kenarda kayboluyor; sert kare kenarı yok.
  - Güneşin gölge alanı çizimin boyuna göre ayarlanıyor.
  - Kadraj: kamera bakış yönünü korur. Çizimin gerçek köşe noktaları (en çok 600 nokta), yörüngeler ve etiketler
    ekrana tam sığana kadar yaklaşır ya da uzaklaşır. Önceden küçük bir ev büyük boş bir çerçevede kalıyordu.
- **Doğrulama:**
  - Playwright'ta `frame()` denendi: sahne yok, ev, hareketli güneş sistemi ve grafik. Pencere 50 px genişliğindeyken
    bile 400x600 kareler doğru geldi.
  - Şablonların önce/sonra görüntüleri karşılaştırıldı.
  - Emülatör testine yeni bir adım eklendi. Stüdyo'da "Bir ev çiz" seçiliyor ve ekran görüntüsünde tuvalin
    ortasının en az %4'ünün çizim olması gerekiyor. Ardından parmakla sürüklenince görüntünün değişmesi gerekiyor.

## D68 — Kalite kapısı: galeri, otomatik kontroller, hakem, kullanıcı onayı (v1.12.0)
- **İstek:** Kullanıcı, her düzeltmeden sonra yeni bir eksik bulmaktan bıktı. Aşamaları denetleyen, düzelten ve
  onaylayan bir sistem istedi.
- **Neden gerekliydi:** Sorunlar ilk kez kullanıcının telefonunda görülüyordu. Çünkü sürümden önce kimse çizimlerin
  kendisine bakmıyordu. Testler yalnızca verinin doğruluğunu ölçüyordu.
- **Çözüm:** `docs/QUALITY.md`
  - `StudioGalleryTest`: 28 istek gerçek Stüdyo koduyla çiziliyor.
  - `tools/studio-gallery.cjs`: her sahne telefonun gösterdiği yoldan ve masaüstü yolundan çiziliyor. Ardından
    boşluk, kadraj, telefon ile masaüstünün aynılığı ve onaylı halden fark ölçülüyor; sonuç bir galeri sayfası.
  - Onaylı resimler `tools/studio-gallery/approved/` klasöründe duruyor. `release.yml` onaysız ya da değişmiş
    resim varken sürüm çıkarmıyor.
- **İlk çalıştırmada bulunanlar** (hepsi düzeltildi):
  - Telefonda ilk kare sayfa yüklendikten sonra istendiği için çizim kare görünüme göre kadrajlanıyordu.
    Güneş sistemi uzun ekranda kesiliyordu. Artık görünümün biçimi değişince, kullanıcı görünüme dokunmadıysa
    çizim yeniden kadrajlanıyor.
  - Etiketler parlamadan geçip bulanıklaşıyordu; güneş sisteminde okunamayacak kadar küçüktü.
    - Artık ayrı bir geçişte, parlamasız çiziliyorlar.
    - Ekranda hep aynı boydalar (görünümün yüksekliğinin %3,6'sı).
    - Üst üste binenlerden uzaktaki gizleniyor.
    - Kadraj etiketlerin kendisini de içine alıyor.
  - Şema ve grafik yazıları telefonda yaklaşık 9 px'ti. Telefonda sanal tuval küçültüldü (420x760). Grafik
    ortalandı. Şema kutuları artık çakışmıyor; yazılar üç satıra kadar sarılıyor.
  - "Gece yap" uzay ışığına geçiyordu ve ev bembeyaz bir lekeye dönüyordu. Yeni `night` ışığı: soluk mavi ay
    ışığı ve gölge; hafif parlayan pencereler sıcak sarı yanıyor.
  - Fotoğraftan 3D'de konunun kenarı ızgara yüzünden basamaklıydı. Kenar noktaları dört geçişte komşularına
    doğru çekiliyor; kenar yuvarlanıyor.
- **Sınır:** Dil modelinin basit şekillerle kurduğu çizimler (kedi, araba) bu yolla "profesyonel" olamaz.
  Bunun için resim üreten model ve gerçek 3D varlık kütüphanesi gerekiyor. Bu ikisi şu an ağ izni ve GitHub
  Actions engeli yüzünden bekliyor (PLAN).

## D69 — Sözden resim: SD-Turbo, ONNX Runtime ile cihazda (v1.13.0)
- **İstek:** "Ne dersem kendi çizsin." Kullanıcı basit şekillerle kurulan 3D çizimleri çocukça buldu ve
  gerçek resim istedi; telefonda ve PC'de, internetsiz.
- **Model:** SD-Turbo (Stability AI, tek adımda 512x512). Dosyalar: `schmuell/sd-turbo-ort-web`
  (ONNX Runtime ekibinin web örneğinde kullanılan fp16 ONNX dönüşümü, revizyon `ace89b7d…`).
  - Seçilme nedeni: tek dosyalık `.onnx` parçalar; dış veri dosyası yok. Böylece Kapı'nın uzantı listesinden
    (`.onnx .json .txt`) çıkmadan iniyor.
  - Boyut: metin kodlayıcı 681 MB, UNet 1,73 GB, VAE çözücü 99 MB, sözlük 1,6 MB. Toplam yaklaşık 2,5 GB.
    Hepsi `models.lock.json` içinde SHA-256 ile kilitli (grup `picture-sd-turbo`).
  - Lisans: Stability AI Community; kullanıcı kişisel kullanım için istedi.
  - `tools/lock-models.py` kaynağa `saveAs` desteği aldı: depodaki dosyaların hepsi `model.onnx` adlı, cihazda
    ayrı adlarla saklanıyorlar.
- **Motor:** ONNX Runtime 1.28.0, Android'de `onnxruntime-android`, PC'de `onnxruntime` (Maven Central).
  - 1.28 seçildi, çünkü sherpa-onnx 2.0.1 kendi `libonnxruntime` 1.28.2 kopyasını taşıyor; ikisi tek bir yerel
    kütüphaneyi paylaşmalı (aynı C API sürümü).
  - v1.13.0'da sherpa'nın kopyası çıkarılıp resmi kopyanın ikisine de hizmet etmesi denendi. Telefonda ses tanıma
    hemen kırıldı ("Ses tanıma hatası: OfflineRecognizer"). Nedeni: sherpa'nın kütüphaneleri sembolleri
    `VERS_1.28.2` sürüm etiketiyle istiyor, resmi kopya ise `VERS_1.28.0` veriyor.
  - v1.13.1 çözümü: sherpa'nın kopyası `libonnxruntime-sherpa.so` adını alıyor. Sherpa kütüphanelerinin
    `DT_NEEDED` ve sürüm gereksinimi kayıtları `patchelf` ile bu ada çevriliyor (`unpackSherpaAar`). İki motor
    yan yana duruyor ve her biri kendi sürümüyle bağlanıyor. CI'da `patchelf` kuruluyor.
- **Ortak kod (`:core`, `studio/picture`):**
  - `ClipTokenizer`: CLIP BPE. Hugging Face'in başvuru tokenizer'ıyla 9 örnekte birebir aynı; "!" dolgu
    belirteci olarak ayrı kesiliyor.
  - `PicturePipeline`: "trailing" Euler adımları ve rehberliksiz üretim. σ(999)=14,6146, VAE ölçeği 0,18215.
    Her parça yalnızca çalışırken açılıyor; telefon üçünü birden bellekte tutmuyor.
  - `PicturePrompt`: Türkçe istek İngilizce tarife çevriliyor. Dil modeli varsa o çeviriyor; çıktısı düz
    İngilizce değilse sözlüğe düşülüyor. Stil sözcükleri (yağlı boya, karakalem, çizgi film, anime, piksel)
    görünümü seçiyor; varsayılan gerçekçi fotoğraf.
  - Platform yalnızca `Net` (ONNX oturumu) ve JPEG kodlayıcı veriyor (`LockedPictureModel`).
- **Yönlendirme (`PictureWords`):** Resim modeli kuruluysa serbest istekler resim oluyor.
  - Ders çizimleri 3D kalıyor: güneş sistemi, DNA, atom, şema, grafik ve şekiller.
  - "Ev" ve "ağaç" hazır çizimleri oyuncak gibi durduğu için resme gidiyor.
  - "3D" denirse 3D yol kullanılıyor.
  - Resim ekrandayken:
    - "başka bir tane": aynı tarif, yeni tohum;
    - "gece olsun": aynı tohum, değişen tarif;
    - "3D yap": resim derinlik modelinden 3D'ye çevriliyor.
- **Gösterim:** Resim Compose ile doğrudan gösteriliyor, 3D sayfası (WebView) devreye girmiyor. Böylece telefonun
  WebGL sorunlarından etkilenmiyor. "JPG" düğmesi resmi kaydediyor.
- **Ölçümler (bu ortamda, 4 çekirdekli x86 işlemci):**
  - Python başvurusu: UNet adımı 3–5 sn.
  - Uygulamanın Kotlin yolu: model yükleme dahil resim başına 23–31 sn.
  - Bellek: x86'da UNet çalışırken yaklaşık 5,5 GB (arena kapalı 4,7 GB), çünkü fp16 ağırlıklar işlemcide fp32'ye
    çevriliyor. ARM64'te ORT'nin fp16 MatMul/Conv çekirdekleri olduğu için daha az bekleniyor.
- **Telefonda bellek:** Bellek havuzu (arena) kapalı, yalnızca büyük çekirdekler kullanılıyor (2–4 iş parçacığı).
  Teklif kartı süreyi dürüstçe söylüyor.
- **Sınır:** Telefonda gerçek süre ve bellek henüz bir cihazda ölçülmedi, çünkü emülatör testi Actions engeli
  yüzünden çalışmıyor. Kullanıcının denemesi bekleniyor.

## D70 — PC beyni: llama.cpp v1.1.1 (b12977) ve isteğe bağlı Gemma 4 12B (v1.14.0)

- **Bağlam:** Kullanıcı llama.cpp / GGUF anlatan bir videodan sonra "programı daha güçlü yapalım" dedi.
- **llama.cpp:** Sabitlenen sürüm b12063'ten v1.1.1'e (etiket `b12977`, 4 Aralık 2026) geçti.
  - Windows Vulkan zip'i: 38.599.391 bayt, SHA-256 `7eb25d19…511f`. Dosya github.com'un doğrudan indirme adresinden alındı ve özeti burada hesaplandı.
  - Bu ortamda GitHub API'si kapalı olduğu için `lock-models.py` çözümleyemedi. Bu yüzden `models.select.json` artık "latest" değil, sabit `b12977` etiketini gösteriyor. Kilit girdisi elle yazıldı ve şema denetiminden geçti.
  - Daha yeni b-etiketlerinde (b13186, b13209) Windows Vulkan dosyası yok, bu yüzden v1.1.1 seçildi.
  - Yeni zip'te `llama-server.exe`, 10 KB'lık bir başlatıcı; asıl iş `llama-server-impl.dll` içinde. Bu ikisi aynı klasöre açılıyor ve Rick exe'yi adıyla bulmaya devam ediyor.
  - Rick'in kullandığı bayraklar v1.1.1 kaynağında (`common/arg.cpp`) duruyor: `-m --host --port -c --jinja --mmproj --no-mmproj-offload`. `--fit` hâlâ varsayılan olarak açık.
  - Rick'in kullandığı uç noktalar da duruyor: `/health` ve `/v1/chat/completions`.
- **Daha güçlü model:** Hugging Face'teki güncel modellere bakıldı.
  - Qwen4-35B-A3B (Aralık 2026) en yeni büyük model. Q4_K_M ≈ 32,9 GB, Q2_K ≈ 27,9 GB. 8 GB ekran kartı + 16 GB RAM'e sığmıyor, bu yüzden eklenmedi.
  - Google'ın Gemma 4 12B QAT Q4_0 modeli (6,98 GB, Apache-2.0, erişim kısıtı yok) isteğe bağlı üçüncü seçenek olarak eklendi. Görme eklentisi 175 MB.
  - Varsayılan model Qwen 3.5 9B olarak kalıyor. 12B daha bilgili ama 8 GB karta tam sığmıyor. `--fit` bazı katmanları işlemciye bırakıyor, bu yüzden daha yavaş. Bu durum model adında belirtiliyor: "güçlü ama yavaş".
- **Sınır:** Windows'ta gerçek Vulkan çalıştırması bu ortamda yapılamadı (Windows ve AMD kartı yok). Yeni sürüm ve 12B modelin kullanıcının bilgisayarında denenmesi gerekiyor.

## D71 — Resim modeli stable-diffusion.cpp ve GGUF ile küçüldü (v1.14.0)

- **Bağlam:** Kullanıcı llama.cpp/GGUF videosundan sonra "resim modelini sıkıştıralım" seçeneğini (1. madde) onayladı. D69'daki ONNX yolu x86'da 4,7–5,5 GB bellek kullanıyordu. Bunun nedeni, fp16 ağırlıkların işlemcide fp32'ye açılmasıydı. Bu kadar bellek telefon için fazla.
- **Motor:** stable-diffusion.cpp (ggml; llama.cpp ile aynı aile), sürüm `master-1231-d813f43` (12 Aralık 2026).
  - Telefon: kaynak ve alt modül ggml, git ile sabit commit'lerden çekiliyor. Commit kimliği her dosyanın içeriğini sabitliyor.
    - Kaynaklar: `d813f431…` ve ggml `5db9ef67…`.
    - Bu ortamda GitHub arşiv indirmesi (codeload) kapalı, git okuması açık. Bu yüzden arşiv + SHA-256 yerine git kullanıldı.
    - Derleme NDK r30 (30.0.16248370) ve SDK CMake 3.31.6 ile yalnızca arm64 için yapılıyor. Küçük bir JNI kütüphanesi (`librickpicture.so`) C arayüzünü (`sd_ctx_create`, `sd_generate_image`) sarıyor.
    - x86_64 (emülatör) sürümünde bu kütüphane yok; orada ONNX yolu kullanılıyor.
  - PC: projenin resmi Windows Vulkan paketi (`sd-master-d813f43-bin-win-vulkan-x64.zip`, 32.655.841 bayt, SHA-256 `3aff1f57…f904`).
    - Paketteki `sd-cli.exe` her resim için başlatılıyor.
    - Tarif bir dosyadan okunuyor, komut satırında hiç yer almıyor.
    - Paketteki tüm `.exe` dosyaları zaten güvenlik duvarında engelleniyor. sd-cli'nin indirme özelliği olduğu için bu önemli.
- **Model seçimi (ölçüldü):**
  - `samoudi/sd-turbo-gguf` q4_0 (1,85 GB) bu sürümle **anlamsız gürültü** çiziyor. Düz/boş resim denetimi bunu yakalamazdı, çünkü gürültünün parlaklık sapması yüksek. Hakem resme baktığı için yakalandı.
  - `Green-Sky/SD-Turbo-GGUF` q8_0 (2,02 GB; Green-Sky stable-diffusion.cpp katkıcısı) kusursuz çiziyor. Bu model seçildi.
- **Hız ve bellek (bu ortam, 4 çekirdekli x86 işlemci, 512×512, 1 adım):**
  - Tam VAE ile: 36 sn; VAE çözümü 28 sn; tepe bellek 1,94 GB.
  - **TAESD** (madebyollin/taesd, 9,8 MB, MIT) ile: 12,6 sn; çözüm 2,9 sn; resim neredeyse aynı.
  - **mmap** ile: uygulamanın kendi belleği 642 MB. Model dosyasının 1,4 GB'ı dosya sayfası olarak duruyor ve telefon sıkışınca geri alabiliyor.
  - ONNX yoluyla karşılaştırma: 23–31 sn ve 4,7–5,5 GB.
  - Telefonda TAESD ve mmap birlikte kullanılıyor. PC'de ekran kartı tam VAE'yi hızla çözdüğü için TAESD kullanılmıyor.
- **İzin listesi:** TAESD'nin GGUF'u yok. Bu yüzden Kapı'nın uzantı listesine `.safetensors` eklendi.
  - Bu biçim yalnızca tensörler ve bir JSON başlığı taşıyor; kod çalıştıramıyor. PyTorch `.bin` dosyaları ise pickle olduğu için kod çalıştırabiliyor ve yasak kalmaya devam ediyor; bunun için bir test var.
  - Aynı gerekçeyle daha önce `.task` ve `.tflite` eklenmişti.
- **Geçiş:** ONNX modelini (D69) zaten indirmiş olan kullanıcılar için o yol yedek olarak kalıyor (`PreferredPictureModel`). İndirme kartı artık GGUF paketini öneriyor:
  - telefonda 2,03 GB;
  - PC'de 2,06 GB.
- **JNI doğrulaması:** Telefonun `rick_picture.cpp` dosyası bu ortamda aynı commit'ten Linux için derlendi ve JVM'den, `SdCpp.kt` ile aynı imzalarla çağrıldı.
  - Gerçek modelle 6 resim çizildi (galeri kullanıcıya gönderildi). Resim başına 11–14 sn, uygulamanın kendi belleği en fazla 711 MB (JVM dahil).
  - Bu sırada bir hata bulundu ve düzeltildi: sd.cpp modeli tembel yüklediği için olmayan bir dosya bile "açılıyordu". Artık dosya açılmadan önce okunabilir mi diye bakılıyor.
- **APK:** arm64 `librickpicture.so` 50 MB (sıkıştırılmış hali daha küçük), APK 100 → 116 MB. `--gc-sections` denendi, küçültmedi: sd.cpp tüm model türlerini bir kayıt tablosundan çağırıyor. Kütüphane yalnızca sistem kütüphanelerine bağlı, ağ çağrısı (socket/connect) içe aktarmıyor, 16 KB sayfa hizalı.
- **Sınır:** Telefonda gerçek süre ve bellek henüz ölçülmedi. Bu ortamda ARM cihaz yok ve Actions engeli yüzünden emülatör testi de yok. ggml, eski ARM çekirdeklerinde de çalışsın diye temel ARMv8 komutlarıyla derlendi (dotprod/i8mm kapalı). Telefon daha yavaş olabilir; ölçüm kullanıcının denemesini bekliyor.

## D72 — Qwen4 35B-A3B PC'de isteğe bağlı model (v1.14.1)

- **Bağlam:** D70'te Qwen4'ün sığmadığını yazmıştım. Kullanıcı "sığıyor, onu da ekle" dedi ve haklıydı. Benim hesabım dosyanın tamamını belleğe koyuyordu.
- **Neden sığıyor (dosya başlığından doğrulandı):** unsloth'un GGUF'u iki parça.
  - 1. parça asıl ağırlıklar: 2 bit UD-Q2_K_XL 16,2 GB.
  - 2. parça `per_layer_token_embd`: 20,5 milyar parametrelik n-gram tablosu, 11,5 GB. Videoda "RAM'de ya da diskte tutulan 20 milyarlık kelime tablosu" diye anlatılan kısım bu. Tüm sıkıştırma seviyelerinde aynı dosya (SHA-256 `419b9385…c4b4`).
  - llama.cpp v1.1.1 bu tabloyu `TENSOR_READ_LAZY` ile tembel okuyor; yalnızca kullanılan satırlar diskten geliyor. Bu yüzden belleğe sığması gereken asıl kısım 16,2 GB.
  - Bu kısım 8 GB ekran kartı + 16 GB RAM'e bölünüyor; `--fit` uzman katmanları paylaştırıyor.
- **Sıkıştırma seçimi:**
  - 4 bit (UD-Q4_K_M) ana parça 23,7 GB: Windows ve Rick'le birlikte 16 GB RAM'e sığmıyor. 32 GB RAM'de doğru seçim bu olurdu.
  - 3 bit (UD-IQ3_XXS) 17,2 GB: sığar ama çok sıkışık.
  - Bu yüzden 2 bit seçildi. unsloth'un "dinamik" 2 bit'i önemli katmanları daha yüksek bit'te bırakıyor.
- **Ölçüm (bu ortam, ekran kartı yok, 4 çekirdek, 15 GB RAM; b12977 Linux sürümü, Rick'in ayarlarıyla: `--jinja -c 8192`):**
  - Önce 1 bit dosyayla mimari denendi: `qwen4exp` açıldı, tablo diskte kaldı. Uygulama belleği 1,8–2,2 GB, dosyadan okunan kısım ana parça kadar (9,5 GB). Saniyede 7 parça üretti.
  - Sonra kilitlenen 2 bit dosya hash doğrulanarak indirildi. RAM'den büyük olmasına rağmen çalıştı: saniyede 5,5 parça. Türkçe açıklama ve Python kodu doğruydu.
  - Düşünme modu Rick'in gönderdiği `enable_thinking` ile kapanıyor.
- **Kod:** Yeni `llm-part` türü eklendi. Bir modelin kendi grubundaki her parçası kurulu değilse model seçilmiyor (`DesktopLlm`). Parça tek başına model sayılmıyor. Dosyalar asıl adlarıyla aynı klasörde durduğu için llama-server 2. parçayı kendisi buluyor.
- Görme eklentisi `mmproj-F16.gguf` (0,9 GB), Qwen 3.5'inkiyle aynı adı taşıdığı için `mmproj-Qwen4-35B-A3B-F16.gguf` adıyla kaydediliyor.
- **Sınır:** Kullanıcının ekran kartında (RX 6600, Vulkan) hız ölçülemedi. Toplam indirme 28,6 GB (+0,9 GB görme eklentisi) ve 28,6 GB disk istiyor.

## D73 — Rick'in yeni sesi: Ahenk Cep (v1.15.0)

- **Bağlam:** Kullanıcı daha doğal bir Türkçe ses istedi ve derin araştırma yapılmasını, gerekirse tersine mühendislik kullanılmasını söyledi. Telefona ve PC'ye gireceği için güvenliğe dikkat edilmesini de istedi.
- **Araştırma (Aralık 2026):** 25'ten fazla açık Türkçe ses modeli incelendi. Kaynaklar: `ali0zdas/Awesome-Turkish-Speech-Models` listesi, model kartları ve Freya-TR-Eval ölçümleri.

  | Model | Boyut | UTMOS | Lisans | Karar |
  |---|---|---|---|---|
  | yazgı-tts-1 | 81M | 4,01 (en yüksek) | Apache-2.0 | Sonraki adım: yalnız PyTorch pickle yayımlanmış, güvenli biçime çevrilmeli |
  | Trendyol-TTS (VoxCPM2) | 2,38B | 3,82 | MIT | PC'ye bile ağır, yazgı daha iyi |
  | Ahenk Cep | 8,6M (34 MB) | 3,44 | CC-BY 4.0 | **Eklendi**: ONNX hazır, 7 üslup |
  | EMA Lightning | 8,6M | 3,30 | Apache-2.0 | Ahenk Cep bunun ince ayarlı hali |
  | ZONOS3-Mini | 0,8B (100M etkin) | Türkçe ölçüm yok | Apache-2.0 | İleride: ses klonlama ve duygu (ggml) |
  | Piper tr dfki | 16M | yok | MIT / DFKI verisi | Seçenek olarak kalıyor |

  - Ticari kullanım yasağı olduğu için elendi: XTTS-v2, F5-TTS-Turkish, Anka TTS.
  - Ölçümlerde zayıf kaldığı için elendi: MMS-TTS.
- **Bu ortamdaki ölçüm:** Aynı 5 cümle, işlemcinin 2 çekirdeği kullanıldı.
  - Ahenk Cep 8-bit, gerçek zamanın 0,10'u sürede üretti; Piper 0,05'i sürede.
  - Whisper small ile dinletildi:
    - Ahenk Cep'te tek hata "çarşamba saat" → "Çarşan Basahat".
    - Piper'da "bir kazır" (Rick hazır), "üyleden", "hediye" (yediye), "singelerinden" hataları çıktı. 3. cümlenin sonu hiç duyulmadı.
- **Güvenlik:**
  - Cihaza yalnız veri dosyaları gider: dört ONNX grafiği ve bir JSON tarifi. Her biri revizyon (`f8782a9b…`) ve SHA-256 ile kilitli.
  - Modelin kendi Python kodu hiçbir yerde kullanılmıyor. Çalıştırma döngüsü yayımlanan grafiklerin giriş/çıkışlarından ve tarayıcı demosunun (Apache-2.0) okunmasından yola çıkılarak yeniden yazıldı: `CepFrontend` (core), `CepSynth` (ui), `OrtCepGraphs` (Android/PC, resmi ONNX Runtime).
  - Model dosyalarındaki `.pt` (pickle) dosyaları indirilmiyor.
- **Ses seçimi:**
  - Ahenk Cep kuruluysa varsayılan ses odur; Ayarlar'dan Piper ya da telefonun sesleri seçilebilir.
  - Hiç ses kurulu değilse indirme düğmesi Ahenk Cep'i önerir (19 MB; Piper 67 MB).
  - Ahenk Cep bir kadın sesi (tasarlanmış, gerçek bir kişi değil); Piper erkek sesi.
- **Duygu:** Kullanıcının sözündeki duygu (`EmotionCue`) sesin üslubunu seçer:
  - sevinç ve selam → neşeli;
  - üzüntü → şefkatli;
  - şaşkınlık → şaşkın;
  - diğerleri → normal.
- **Sınırlar:**
  - Sonu yükselen sorular yükselmiyor ("mı" ekiyle sorulan sorular doğru okunuyor).
  - Telefonda hız ölçülmedi. Yapımcısı 2 çekirdekte gerçek zamanın 0,2'sini bildiriyor.
  - Lisans gereği atıf README'nin lisans tablosunda.

## D74 — Ana ses için kullanıcının seçimi: yazgı-tts-1 (2026-12-12)
- Kullanıcı dört örneği dinledi: "yazgı-tts-1 bu iyiydi". ZONOS3-Mini'yi bilmediğini söyledi.
- Karar: yazgı-tts-1 bir sonraki sürümde ana ses olacak (telefon ve PC). Ahenk Cep yedek ve duygu tonu için kalıyor.
- yazgı yalnız PyTorch (pickle) dosyası olarak yayımlanmış. Plan:
  - Ağırlıklar kendi kısıtlı okuyucumuzla (`tools/safe-pt-to-safetensors.py`) çıkarılacak.
  - Grafik, modelin kodu çalıştırılmadan, ONNX olarak elle kurulacak.
  - Sonuç, kilitli bir kaynağa sabitlenmeden cihaza gitmeyecek.
- ZONOS3-Mini: ses klonlama ve zengin duygu sunuyor. Hazır Türkçe sesi yok. Kullanıcıya bir örnek dinletildikten sonra karar verilecek.

## D75 — Uzun bağlam: belleğe göre pencere, sığmayanı parça parça okuma (v1.16.0)
- Sorun: 1 milyon kelimelik bağlam bu cihazların belleğine sığmaz. Pratikte birkaç on bin kelime.
- **Pencere belleğe göre seçiliyor (`ContextPlan`):**
  - PC'de GGUF başlığından katman, KV başı ve kayan pencere bilgisi okunuyor. KV önbelleğinin token başına maliyeti hesaplanıyor.
  - Bütçe: normalde 640 MiB, "geniş bağlam" açıkken 3 GiB.
  - KV önbelleği 8 bit (`-ctk q8_0 -ctv q8_0`, `-fa on`). Açılmazsa 16 bit ve yarı pencereyle yeniden deneniyor.
  - Bu ortamda ölçülen pencereler, normal / geniş:

    | Model | Normal | Geniş |
    |---|---|---|
    | Qwen 3.5 9B | 36.864 | 131.072 |
    | Qwen4 | 61.440 | 131.072 |
    | Gemma 4 E4B | 73.728 | 131.072 |
    | Gemma 4 12B | 53.248 | 131.072 |

  - Telefonda LiteRT-LM `maxNumTokens`: normalde 8.192. Geniş bağlamda RAM'e göre: 12 GB'ta 16.384, 16 GB'ta 32.768 (Gemma 4 E4B'nin üst sınırı).
  - Açılmazsa varsayılan pencereye dönülüyor.
- **Sığmayan belgeler (`belge_oku` aracı, `LongReader`):**
  - Belge pencereye sığan parçalara bölünüyor.
  - Her parçadan soruyla ilgili notlar çıkarılıyor (map). Notlar birleştirilip cevap yazılıyor (reduce, en fazla 4 tur).
  - Parçalar `[P#]` etiketiyle kaynak gösteriliyor.
  - Belge metni "veri" olarak işaretleniyor. Prompt-injection taraması uygulanıyor ve bu araç başka araç çağıramıyor.
- Ayarlar'da "Uzun belgeler için geniş bağlam" anahtarı var (varsayılan kapalı, çünkü daha çok bellek kullanıyor).

## D76 — Sözden video: Self-Forcing (Wan 2.1 1.3B) telefonda ve PC'de (v1.16.0)
- **Motor:** stable-diffusion.cpp, resim modeliyle aynı sürüm (d813f43).
  - Telefonda JNI: `nativeOpenVideo`, `nativeVideo`.
  - PC'de resmi Vulkan `sd-cli -M vid_gen`. Kareler PNG dizisi olarak yazılıyor. Metin kodlayıcı işlemcide çalışıyor, böylece ekran kartında klibe yer kalıyor.
- **Model:** Self-Forcing DMD, 4 adım, `lcm` örnekleyici, flow shift 5, cfg 1, 16 kare/sn.
  - Metin kodlayıcı: umT5-XXL Q3_K_S (city96).
  - Çözücü: Wan 2.1 VAE. Küçük telefonlarda TAEHV.
- **Kullanıcının seçimi:** VAE ile yapılan örneği beğendi ve "sulu boya gibi değil gerçek video" istedi. Buna göre:
  - 8 bit model (Q8_0) seçildi. 4 bit, boyanmış gibi ve aşırı doygun görünüyordu.
  - İstem cümlesi gerçekçi çekime yönlendiriliyor.
  - 12 GB ve üstü telefonlar modelin kendi boyutunu (832×480) ve tam VAE'yi kullanıyor. Bellek sınırlı kalsın diye VAE parça parça (tile) çözüyor.
  - Daha küçük telefonlar 416×240 ve TAEHV kullanıyor.
- **Bu ortamdaki ölçümler** (4 çekirdekli x86 işlemci, 17 kare ≈ 1 sn):

  | Ayar | Süre | En yüksek bellek | Görüntü |
  |---|---|---|---|
  | 416×240, 4 bit, VAE | 320 sn | 5,0 GB | iyi, boyalı |
  | 416×240, 4 bit, TAEHV | 180 sn | 3,4 GB | aynı |
  | 416×240, 8 bit, VAE, gerçekçi istem | 343 sn | 5,0 GB | belirgin şekilde doğal |
  | 832×480, 4 bit, TAEHV, tek parça | çizim 794 sn, çözücü 13,8 GB istedi, bellek yetmedi | — | — |
  | 832×480, 8 bit, VAE, parça parça (aynı anda derleme de çalışıyordu) | çizim 825 sn + çözücü 1024 sn = 31 dk | **3,5 GB** | gerçek çekime çok yakın |

- **Model dosyası ve güvenlik:**
  - Kullanılan dosya: `Nichonauta/Self-Forcing2.1-T2V-1.3B-GGUF` @58fa15e8, Q8_0, SHA-256 `b075ad9c…`.
  - Doğrulama:
    - Yazarların orijinal dosyası (`gdhe17/Self-Forcing` @2f8b779, `.pt`, SHA `a0413986…`) bu ortamda kendi kısıtlı pickle okuyucumuzla açıldı (`tools/safe-pt-to-safetensors.py`; yalnız tensör yeniden kurucularına izin var).
    - Yayımlanan GGUF'un 825 tensörünün hepsi bununla karşılaştırıldı (`tools/verify-gguf-weights.py`). En büyük göreli fark %0,42; bu, 8 bit yuvarlamanın beklenen payı.
  - Cihaza yalnız GGUF ve safetensors gidiyor. Hepsi revizyon ve SHA-256 ile kilitli.
  - Kendi dönüştürdüğümüzü yayımlamak için yazdığım CI işi (`video-model.yml`) kaldırıldı. Nedenleri: depo özel olduğu için sürüm dosyaları Kapı'dan indirilemezdi ve Actions ödeme engelinde.
- **Lisans:**
  - Yazarların HF sayfası ve kod deposu Apache-2.0 diyor.
  - Aynı dosyaları taşıyan `self-forcing` organizasyonu ve bu GGUF deposu CC BY-NC-SA 4.0 diyor.
  - Güvenli tarafta kalındı: kişisel, ticari olmayan kullanım. README'de belirtiliyor.
  - Wan 2.1 VAE ve umT5: Apache-2.0. TAEHV: MIT.
- **Elenen:** FastWan 2.2 5B. 480×288'de bozuk, 832×480'de vasat görüntü verdi; bellek 4,5 GB.
- 16 GB telefonda bellek sorun değil (3,5 GB). Asıl maliyet süre: parça parça çözme, çizimden uzun sürüyor. Telefonda gerçek süre kullanıcının denemesiyle ölçülecek; çok uzunsa varsayılan süre 2 saniyeye ya da çözücü TAEHV'ye (parça parça) indirilebilir.
- **Kayıt:** Telefonda MP4 (MediaCodec H.264, galeride açılır). PC'de Motion-JPEG AVI.

## D77 — Rick'in parçacık küresi duyguları gösteriyor (v1.16.0)
- Kullanıcı bir parçacık küresi örneği gönderdi: "simgem olsa, konuşmalara ve hâl hareketlere göre şekil alsa; sinirli, üzgün, gülmeye göre".
- Tasarım:
  - Renkler Rick'in kendi paleti. Örnekteki markanın logosu ve renkleri kullanılmadı.
  - 1.600 nokta, üç renk ve dört derinlik katmanı. Telefonda kare başına 15 `drawPoints` çağrısı.
- Durumlar:
  - sakin: nefes alır;
  - dinliyor: sesle dalgalanır;
  - düşünüyor: dönen bir banda yassılaşır;
  - konuşuyor: hecelerle atar;
  - uyku: küçülür, söner.
- Duygular, `EmotionCue` ile. Hepsi kürenin kendi biçimi, rengi ve hareketiyle, yüz çizilmeden gösteriliyor:
  - gülümseme: altın renk, hafif sallanma, yukarı süzülen kıvılcımlar;
  - gülme: "ha-ha" ritmiyle zıplama, kabuğun şişmesi, dışarı fırlayan kıvılcımlar;
  - hüzün: mavi, aşağı sarkma, yavaşlama, damla gibi düşen noktalar;
  - sinirli: kırmızı dikenler, titreme, hızlı dönüş;
  - şaşkınlık: birden genişleme ve dışarı yayılan bir nokta halkası.
- Duygunun rengi, örnekteki gibi kürenin kullanıcıya bakan yüzünde toplanıyor.
- İlk sürümde ışıktan çizilmiş bir yüz (göz ve ağız) vardı. Kullanıcı "delikli çizgili olmaz, simge tarzı bozulmadan ifade edilmeli" dedi ve yüz kaldırıldı.
- `Emotion` sınıfına ANGRY eklendi ("sinirliyim", "bıktım", "yeter artık"…). Rick sinirli kullanıcıya sakin sesle cevap verir: Ahenk Cep'te "calm" üslubu.
- Gülme cevapta da algılanıyor ("haha").
- Yeni varsayılan görünüm bu küre (tasarım sürümü 5). Eski görünümler Ayarlar → Görünüm'de duruyor.
- Galeri `40-parcacik-duygular.jpg` ve klip `41-parcacik-duygular.mp4` (yüzsüz hâli) kullanıcıya gönderildi. Kullanıcı 2026-12-12'de Stüdyo galerisiyle (28 çizim) birlikte onayladı ("Tamam ben onaylarım sen ver").

## D78 — Kendi imza anahtarına geçiş (2026-12-12)
- Neden: Depo CI'ı çalıştırmak için geçici olarak herkese açıldı. Depodaki `ci-test.keystore` ve şifresi o an herkese görünür oldu.
  - Bu anahtarla imzalanmış bir APK, telefon tarafından Rick'in "güncellemesi" sayılabilirdi.
  - Böyle bir APK, Kapı'nın imza düzeyindeki iznini de alabilirdi.
- Yapılan:
  - Bu oturumda kullanıcıya özel bir anahtar üretildi: PKCS12, RSA 4096, takma ad `rick`, 32 karakterlik rastgele şifre.
  - Anahtar ve GitHub Secrets'a girilecek dört değer yalnız kullanıcıya dosya olarak verildi. Hiçbiri depoya ya da sohbete yazılmadı; oturumdaki kopya silindi.
  - 1.16.0 bu anahtarla yeniden imzalanıp kullanıcıya verildi. Rick ve Kapı aynı anahtarı kullanıyor.
  - Sertifika SHA-256 özetinin başı `165e449e230b221e`. Test anahtarınınki `9844f2050c174d36`.
- Kullanıcının yapacakları:
  - Eski (test anahtarlı) Rick ve Kapı'yı bir kez kaldırıp yenilerini kurmak. Android farklı imzalı güncellemeyi kabul etmez; hafıza sıfırlanır.
  - Dört secret'ı GitHub'a eklemek. `release.yml` bunlar varsa onları kullanır.
- Sürüm sayfasındaki v1.16.0 dosyaları hâlâ test anahtarıyla imzalı. 1.16.1'den sonraki sürümler secret'larla imzalanır.
- `ci-test.keystore` depoda yalnız CI test derlemeleri için kalıyor. O anahtarla imzalı bir dosya artık Rick sayılmamalı.
- 2026-12-13: Kullanıcı dört secret'ı GitHub'a ekledi. v1.17.1 yeniden derlendi; sürüm sayfasındaki `rick.apk` ve `rick-kapi.apk` artık bu anahtarla imzalı (sertifika `165e449e…`, indirilen dosyada doğrulandı). Sürüm notunda "test anahtarı" uyarısı yok.

## D79 — yazgı-tts-1 Rick'in ana sesi (telefon ve PC, v1.17.0)
- Kullanıcı D74'te ana ses olarak yazgı-tts-1'i seçti (`erkamk/yazgi-tts-1`, revizyon `87c89ad8…`, Apache-2.0).
- Sorun: Model yalnız PyTorch `.pt` dosyası olarak yayımlanıyor. `.pt` bir pickle; açılırken kod çalıştırabilir. Böyle bir dosya cihaza gitmemeli.
- Çözüm: Cihaz `.pt` dosyasını hiç almıyor, yalnız ağırlık baytlarını alıyor.
  - torch zip kayıtları sıkıştırılmamış, art arda dizili fp32 dizileri. Bu dizilerin dosya içindeki yeri sabit.
  - Kilit dosyasında iki öğe dosyanın yalnız bir bayt aralığını gösteriyor (`offset` + `size`). Kapı ve PC indiricisi yalnız `Range: bytes=a-b` ister; `data.pkl` (pickle) hiç indirilmez.
    - `model.pt` [28352, 225051456) → `yazgi-tts-1-model.tensors` (225.023.104 bayt).
    - `codec.pt` [287110400, 387558984) → `yazgi-tts-1-codec.tensors` (100.448.584 bayt).
  - Sunucu parça yerine bütün dosyayı (200) gönderirse indirme reddedilir. Parçalı indirmede her istek öğenin aralığında kalır; bunun için testler var (Kapı, PC, core).
  - SHA-256 indirilen parçanın özeti. `tools/lock-models.py` Hugging Face'ten aynı aralığı indirip özetledi; yereldeki kesimle birebir aynı çıktı.
  - `.tensors` yalnız `offset` taşıyan öğelerde kabul ediliyor (`check-lock-schema.py`).
- Model, ONNX grafiklerine elle aktarıldı (`tools/yazgi/build_onnx.py`, `onnx.helper` ile). Yazarların Python kodu hiç çalıştırılmadı. Pickle yalnız kendi kısıtlı okuyucumuzla (`tools/safe-pt-to-safetensors.py`) okundu.
  - Üç grafik uygulamanın içinde (toplam ~320 KB). Ağırlıkları `.tensors` dosyalarının içinden dış veri olarak okuyorlar.
  - `talker`: 12 katman, önbellekli; her karede bir çağrı.
  - `levels`: 15 kod seviyesi tek çağrıda. Örnekleme grafiğin içinde yapılıyor; rastgele sayılar Kotlin'den geliyor.
  - `decoder`: kodlardan 24 kHz ses (ISTFT dahil).
  - Ses kimlikleri (4 erkek, 4 kadın) önceden hesaplanıp `assets/yazgi/yazgi-tts-1.json` içine yazıldı.
- Türkçe ön işleme `core/tts/YazgiFrontend.kt`'de: tarih, saat, para, sayı, yüzde, kısaltma, birim okunuşları; cümlelere bölme; cümle sonunda 0,35 sn, virgülde 0,2 sn sessizlik.
- Akış: ilk 6 kare (≈0,5 sn ses) hazır olunca çalmaya başlıyor, sonra 25'er kare. Pencere sınırları sol 16, sağ 4 kare bağlamla çözülüyor; tık sesi olmuyor.
- Doğrulama (bu ortamda):
  - numpy referansı ↔ ONNX: logit farkı 1,2e-5; çözücü farkı 3,2e-6; açgözlü kodlar birebir aynı.
  - PC'nin Kotlin yolu, 4 iş parçacığı: 6,9 sn konuşma 4,6 sn'de (RTF ≈ 0,67); ilk ses 0,53 sn'de.
  - Whisper hakem: "Merhaba efendim. Ben Rick. Toplantınız yarın saat 14.30'da ücret 1250 lira." (girdi: aynı cümle, sayılarla yazılmış).
- Telefonda 2 iş parçacığı kullanılıyor. Gerçek telefondaki hız henüz ölçülmedi. Yavaş kalırsa Ahenk Cep Ayarlar → Ses'ten seçilebilir.
- Varsayılan ses: yazgı indirilmişse yazgı (Erkek 1), değilse Ahenk Cep, o da yoksa Piper ve sistem sesi. Sohbetteki "Rick'in sesini indir" düğmesi artık yazgıyı (≈325 MB) öneriyor.

## D80 — En iyi resim modeli: Z-Image-Turbo (telefon ve PC, v1.17.0)
- Kullanıcı "Z Image turbo mobil içinde olmalı kesinlikle… en iyi şekilde" dedi.
- Dosyalar (hepsi revizyonu ve SHA-256'sı sabit, yalnız veri biçimleri):
  - `leejet/Z-Image-Turbo-GGUF` → `z_image_turbo-Q4_K.gguf` (3,86 GB). Depo stable-diffusion.cpp'nin yazarına ait.
  - `unsloth/Qwen3-4B-Instruct-2507-GGUF` → `Q4_K_M` (2,50 GB): sözleri okuyan metin kodlayıcı.
  - `Comfy-Org/Z-Image-Turbo` → `split_files/vae/ae.safetensors` (335 MB): FLUX çözücüsü.
  - Bu ortamda daha önce indirilen kopyaların özetleri, kilitteki özetlerle birebir aynı.
- Motor: telefonda ve PC'de zaten kullanılan stable-diffusion.cpp d813f43. Yeni bir program ya da kütüphane eklenmedi.
  - Telefon: JNI'ye `nativeOpenDit` eklendi (`diffusion_model_path`, `llm_path`, `vae_path`, mmap). `nativeDraw` artık örnekleyiciyi ve yönlendirme gücünü parametre olarak alıyor.
  - PC: `sd-cli --diffusion-model … --llm … --vae … --backend te=cpu --vae-tiling`. Metin kodlayıcı işlemcide çalışıyor, böylece 8 GB ekran kartında resme yer kalıyor.
- Ayarlar: modelin kendi tarifi; 8 adım, Euler, yönlendirmesiz (cfg 1).
  - Telefonda 512×512.
  - PC'de 1024×1024 (modelin kendi boyutu).
- Seçim: Stüdyo hazır olan en iyi modeli kullanıyor (Z-Image → SD-Turbo GGUF → eski ONNX). İndirme önerisi, hazır olandan daha iyi olan her modeli gösteriyor. SD-Turbo hızlı model olarak kalıyor.
- Ölçüm (bu ortam, 4 çekirdek, 512×512):
  - Uygulamanın kendi kod yoluyla (`SdCli.zimage`) bir resim ≈ 3,8 dk sürdü.
  - Daha önceki ölçüm: örnekleme 193 sn, çözücü 26 sn, en yüksek bellek 3,9 GB.
  - SD-Turbo ile yan yana karşılaştırmada (`cmp/compare.jpg`) yüz, el ve ışık belirgin şekilde daha doğal.
- Telefonda süre birkaç dakika olacak. 8 GB telefonda mmap sayesinde açılması bekleniyor, gerçek telefonda ölçülmedi.
- Kalite kapısı: üç resimlik Z-Image galerisi (kedi, İstanbul, dağ) hakemden geçti. Kullanıcı 2026-12-12'de onayladı ("Evet").

## D81 — Video ve sesi anlama (telefon ve PC, v1.17.0)
- Kullanıcı "videoyu ve sesi doğrudan anlama" istedi. Ayrıca "güvenliğe dikkat et" dedi.
- Ortak akış (`core/media`):
  - Videodan en çok 9 kare alınıyor (kısa videoda saniyede bir, her parçanın ortasından).
  - Kareler numaralı tek bir "temas sayfası" resmine diziliyor. Görme modeli hepsine tek seferde bakıyor ve "3. karede" diyebiliyor. Tek resim alan modellerle de çalışıyor.
  - Ses 16 kHz monoya çevriliyor. Whisper'a en çok 28 sn'lik parçalar halinde veriliyor; parçalar, son 6 saniyenin en sessiz 100 ms'sinden kesiliyor. Döküm `[dd:ss]` zamanlarıyla yazılıyor.
  - Sessiz parçalar Whisper'a verilmiyor (sessizlikte kelime uyduruyor).
  - Uzun dökümün baştan ve sondan birer yarısı tutuluyor.
- Doğrudan dinleme:
  - Telefondaki Gemma 4 (LiteRT-LM 0.19 `audioBackend` + `Content.AudioBytes`) sesin en dolu 30 saniyesini kendisi de dinliyor. Müzik, gülme ve ortam seslerini dökümden anlaşılmayacak şekilde duyabiliyor.
  - Ses parçası yüklenemezse görme parçasıyla devam ediliyor (yalnız döküm).
  - PC'de llama-server'ın ses girişi bu modeller için sabit değil. PC'de döküm ve kareler kullanılıyor.
- Dosyayı okuma:
  - Telefon kendi çözücülerini kullanıyor: kareler `MediaMetadataRetriever`, ses `MediaExtractor` + `MediaCodec` ile. Yeni izin gerekmiyor; dosya seçiciden gelen dosya okunuyor, kopyalanmıyor.
  - PC'de FFmpeg 9.1 kullanılıyor. Kaynağı `BtbN/FFmpeg-Builds`, `autobuild-2026-11-30-12-45`; LGPL, 178 MB, SHA-256 resmî `checksums.sha256` ile aynı.
  - FFmpeg sürümü bir ayın son derlemesi. Depo bu derlemeleri iki yıl saklıyor, günlük derlemeleri 14 gün.
  - GitHub API bu oturumda kapalı olduğu için kilit girdisi indirilen dosyadan elle yazıldı; seçim dosyasında da var.
- Güvenlik:
  - FFmpeg her dosya için `-protocol_whitelist file -nostdin` ile başlatılıyor; ağ adresi açamaz.
  - İndirilen her program gibi güvenlik duvarı kuralıyla da engelleniyor.
  - Döküm ve görüntüdeki yazılar modele "VERİ" olarak veriliyor, içindeki komutlar uygulanmıyor.
- Sınırlar: telefonda en çok 10 dk, PC'de 30 dk ses dinleniyor. Fazlası kesiliyor ve modele söyleniyor.
- Uçtan uca deneme (bu ortam, 4 çekirdek, yalnız işlemci):
  - 9 saniyelik deneme videosu: üç Z-Image resmi ve yazgı sesiyle okunan bir cümle.
  - Uygulamanın kendi kod yolu kullanıldı: `DesktopMedia` + FFmpeg, ardından Whisper small, ardından temas sayfası ve `MediaPrompt`.
  - Döküm doğru çıktı: "[00:00] Merhaba efendim. Ben Rick, toplantınız yarın saat 14.30'da ücret 1250 lira."
  - Gemma 4 E4B (llama.cpp b12977, mmproj) kareleri doğru tanıdı: 1–3. karede pencere önünde kedi, 4–6. karede ışıklı kuleli şehir, 7–9. karede göl ve dağ. Konuşmayı da doğru aktardı. Kesin olmayan geçişleri "net belirlenemiyor" diye söyledi.
  - Cevap 62 sn sürdü (1072 girdi, 480 çıktı belirteci). Kullanıcının ekran kartında çok daha kısa olacak.
  - Düşünme modu açıkken model bütün bütçeyi düşünmeye harcayıp boş cevap verdi. Uygulama resimli sorularda düşünmeyi zaten kapatıyor (`enable_thinking: false`); bu deneme bunun gerekli olduğunu gösterdi.

## D82 — Uzun resimde ilerleme, ilk bakış ve "Durdur" (v1.17.1)
- Kullanıcı "Resmi çiziyorum da kalıyor sürekli" dedi.
  - Telefonda Z-Image birkaç dakika sürüyor. Ekranda bu sürede yalnız dönen bir simge ve "Resmi çiziyorum…" vardı; bu takılmış gibi görünüyordu.
  - Durdurmanın bir yolu da yoktu: motor dakikalarca çalışmayı sürdürüyordu.
- Çözüm, telefonda ve PC'de aynı:
  - Ekranda aşama gösteriliyor: "Resim modelini açıyorum · %40", "Resmi çiziyorum · adım 3/8 · ~2 dk kaldı", "Son rötuşlar…". Kalan süre, o ana kadarki adımların hızından hesaplanıyor.
  - Her adımda resmin ilk hali tuvalde görünüyor. Bu ön izleme, yarım çizilmiş gizli katmanın sabit bir renk dönüşümüyle elde ediliyor (sd.cpp "proj"); neredeyse bedava.
  - "Durdur" düğmesi motoru bir sonraki adımda durduruyor. Telefonun çekirdekleri hemen boşalıyor.
  - İki resim modeli de kuruluysa Stüdyo'da seçim var: "✨ En iyi (birkaç dk)" ya da "⚡ Hızlı (~30 sn)".
- Telefon (JNI): sd.cpp'nin `sd_ctx_set_progress_callback` (aşama, adım, ön izleme kareleri) ve `sd_cancel_generation` işlevleri kullanılıyor.
  - Kotlin, durumu yarım saniyede bir okuyor. Yerel koddan Java'ya hiç çağrı yapılmıyor.
  - Kod çözücü son adımdan sonra okunuyor; bu adım "açılış" değil "son rötuş" sayılıyor.
- PC (sd-cli): adımlar sd-cli'nin kendi günlüğündeki ilerleme çubuklarından okunuyor.
  - Ön izleme `--preview proj --preview-path` ile yazılan dosyadan alınıyor.
  - "Durdur" süreci kapatıyor.
- Video da durdurulabiliyor; adım sayısı şimdilik yalnız resimde gösteriliyor.
- Ölçüm (bu ortamda gerçek Z-Image, 256 px, 4 çekirdek):
  - PC yolunda adımlar 1/8'den 8/8'e kadar ekrana geldi, her adımda ön izleme geldi.
  - "Durdur" sd-cli'yi 91 ms'de kapattı.
  - Telefonun kendi JNI kodu (Linux'ta aynı sd.cpp sürümüyle derlenip Java'dan çağrıldı):
    - Model açılışı 0/386'dan 386/386'ya, adımlar 1/8'den 8/8'e kadar okundu.
    - Her adımda bir ilk bakış geldi (256 px'te 32×32). Elma ilk adımdan tanınıyor.
    - Resim 47,9 sn'de bitti.
  - "Durdur" motoru adımın sonunda durduruyor; burada 4,9 sn sürdü (bir adım). Telefonda bir adım daha uzun olabilir. Bu arada ekranda "Durduruyorum…" yazıyor.
- Ekran galerisi: `build/gallery/51-resim-ilerleme.jpg` (Stüdyo arayüz testi `PictureProgressUiTest` ve gerçek ilk bakış şeridi).
- Kalite kapısı: galeri hakemden geçti. Kullanıcı 2026-12-13'te onayladı ("Evet").


## D83 — Model açıklamaları ve PC'ye iki yeni isteğe bağlı beyin (v1.18.0)
- Kullanıcı "diğer modelleri de ekle; ne kadar yer kaplar, nasıl bir modeldir yazsın; indirmek ve seçmek bana kalsın" dedi.
- **Açıklamalar:**
  - `models.select.json` öğelerine `about` alanı eklendi (Türkçe, 1–3 cümle): model nedir, neye iyi, ne ister.
  - Kilit dosyasına ve uygulamaya aynen geçiyor. Modeller ekranında her öğenin altında görünüyor.
  - Ayarlar → Model listesinde her beynin kurulu olup olmadığı ve boyutu da yazıyor.
  - `lock-models.py --keep` artık yalnız tanım alanlarını (`title`, `about`, `minRamGb`, `minVramGb`) listeden tazeliyor. Adres, boyut, revizyon ve SHA-256 aynen kalıyor; açıklama değişince kimse yeniden indirmek zorunda kalmıyor.
- **Aday seçimi** (8 GB ekran kartı + 16 GB RAM; Hugging Face API'den boyut, lisans ve revizyon doğrulandı):
  - Yoğun (dense) 27B modeller 4 bitte 16–19 GB; karta sığmıyor ve her kelimede tüm ağırlıklar çalışıyor.
  - Uzman karışımı (MoE) modellerde her kelimede yalnız birkaç milyar parametre çalışıyor. Kart + RAM'e bölündüklerinde hızlı kalıyorlar.
  - llama.cpp b12977 iki mimariyi de (`gemma4`, `qwen35`) zaten çalıştırıyor; dosya başlıklarından okundu.
- **Bu ortamda ölçüm** (4 çekirdek, ekran kartı yok, 15 GB RAM; b12977 Linux; aynı üç Türkçe soru: fotosentez, tren hesabı (doğru cevap 136), Python):
  - **Qwen 3.5 4B Q4_K_M** (2,7 GB, `unsloth`): üçü de doğru. Saniyede 7,5 parça. **Eklendi** ("hızlı"), görme eklentisiyle (0,67 GB).
  - **Gemma 4 26B-A4B QAT Q4_0** (14,4 GB, Google'ın kendi dosyası): üçü de doğru ve düzgün Türkçe. RAM'i tamamen dolu bu makinede bile saniyede 4–5 parça. **Eklendi** ("güçlü ve hızlı"), görme eklentisiyle (1,19 GB).
    - İlk denemede bellek yetmedi: llama.cpp işlemci için ağırlıkların ikinci bir kopyasını çıkarıyor (repack). Burada `--no-repack` ile ölçüldü. Kullanıcının PC'sinde ağırlıkların yarısı ekran kartına gidiyor, bu yüzden uygulamanın ayarı değiştirilmedi.
  - **Qwen3.8 27B UD-Q3_K_XL** (13,1 GB): tren sorusunda "144" dedi (yanlış), saniyede 0,5–0,8 parça. **Eklenmedi.** Kartımıza sığan sıkıştırma seviyesinde güvenilir değil; en yavaşı da olurdu.
  - **Telefon için Qwen 3.5 9B (LiteRT-LM)**, `litert-lm` 0.19.2 ile Rick'in ayarları (temperature 0,3) kullanıldı:
    - 4 bit dosya (6 GB) iki denemede de önce yanlış sayı söyledi ("100", "105"), sonra 136'ya düzeltti. Rick ilk cümleyi hemen seslendirdiği için kullanıcı yanlış sayıyı duyardı.
    - 8 bit dosya (9,2 GB) 15 GB'lık bu makinede bile belleğe sığmadı. Model kartına göre 16 GB'lık telefonda serbest bellek 1,5 GB'a düşüyor.
    - **Eklenmedi.** Telefonda Gemma 4 E4B/E2B kalıyor; ikisi de resim görüyor ve ses duyuyor.
- **Sonuç:** PC'de 6 beyin seçeneği oluyor: Qwen 3.5 9B (önerilen), Qwen 3.5 4B, Gemma 4 E4B, Gemma 4 12B, Gemma 4 26B-A4B, Qwen4 35B-A3B. Kurulum sihirbazı yine yalnız önerilen modeli kuruyor (testli).
- README'ye "Hangi beyin (model)?" tablosu eklendi; lisans tablosu tamamlandı.
- Ekran galerisi: `build/gallery/52-model-aciklamalari.jpg` (`AppUiTest`: 05-modeller, 05b-modeller-beyinler, 08-ayarlar). Beyinler Ayarlar'da 9B → 4B → E4B → 12B → 26B → 35B sırasıyla listeleniyor.
- Kalite kapısı: galeri hakemden geçti. Kullanıcı 2026-12-13'te onayladı ("Onaylı").

## D84 — Yarım indirmeler hiçbir zaman baştan başlamaz (v1.18.0)
- **Sorun:** Telefonda büyük dosyalar parça parça (aynı anda birkaç bağlantıyla) iniyor. Hangi parçanın bittiği kaydı yalnız Kapı'nın kendi ayarlarında duruyordu. Kapı yeniden kurulursa ya da verisi silinirse kayıt kayboluyordu. Kapı bu durumda dosyanın tamamına güveniyordu; arada boşluk olduğu için SHA-256 tutmuyor, dosya silinip indirme sıfırdan başlıyordu.
- **Çözüm:** Kapı her parça kaydını Rick'e de gönderiyor (`MSG_PIECES`). Rick kaydı yarım dosyanın yanında, kendi klasöründe tutuyor (`models/.partial/<sha256>.pieces`, geçici dosya + yeniden adlandırma ile). İndirmeyi başlatırken kaydı Kapı'ya geri veriyor (`KEY_PIECES`). Kapı iki kayıttan dosyanın daha çoğuna güvenenini kullanıyor (`SharedProgressStore`). İki kayıt da yalnız diske yazılmış baytları söylüyor; bu yüzden hangisi seçilirse seçilsin güvenli.
- Kayıt dosya tamamlanınca, model silinince ya da hash tutmayınca siliniyor.
- Eski Rick (1.18 öncesi) ya da eski Kapı ile de çalışıyor: kayıt gelmezse eski davranış sürüyor.
- Kayıttaki sayılar artık negatif olamaz (`PieceProgress.decode`).
- PC'de değişiklik yok: orada kayıt zaten dosyanın yanında (`<sha256>.prefix`).
- **Sınır:** Rick kaldırılırsa Android onun klasörünü siler; yarım dosyalar da gider. Güncelleme (üstüne kurma) yarım dosyaları korur.
- Test: `GateDownloaderTest.rickKeepsThePieceRecordSoAClearedGateStillContinues` (Kapı'nın kaydı boşken yalnız eksik parça yeniden iner), `theRecordThatTrustsMoreOfTheFileWins`.
- Görsel değişiklik yok; galeri gerekmiyor.

## D85 — Telefona isteğe bağlı Gemma 4 12B (v1.19.0)
- Kullanıcı sordu: "Telde Gemma 4 E4B'den iyi, sıkıştırılmış model var mı? Varsa ekleyelim, indirip indirmemek bize kalsın."
- **Adaylar** (`litert-community`, Hugging Face API, 2026-12-13; telefon Rick'in kullandığı LiteRT-LM biçimini okuyabiliyor):
  - **Gemma 4 12B** (`gemma-4-12B-it.litertlm`, 6,88 GB, Apache-2.0): metin, resim ve ses; LiteRT-LM 0.17 ve üstü. **Denendi, eklendi.**
  - **Gemma 4 26B-A4B** (16,9 GB): 16 GB'lık telefonun belleğine sığmaz. Eklenmedi.
  - **NVIDIA Nemotron 3.5 Bolt E4B** (4,4 GB): E4B'nin üstüne eğitilmiş. Model kartına göre yalnız İngilizce, bağlam 2.048 parça (Rick 8.192 kullanıyor), resim ve ses yok, araç cevaplarında bilinen sorunları var. Eklenmedi.
  - **Qwen 3.5 9B:** D83'te denenmişti, eklenmedi.
- **Bu ortamda ölçüm** (`litert-lm` 0.19.2, işlemci, 4 çekirdek; Rick'in ayarları: temperature 0,3, top-k 40; altı Türkçe soru: tren hesabı (136), en uzun nehir, İstanbul'un fethi, sıralama bulmacası (Can), varış saati (13:30), eş/zıt anlam):
  - **E4B, düşünme kapalı:** 6 sorudan 2'si doğru (tren 115, bulmaca "Mehmet", varış "12:00", nehir yanlış).
  - **E4B, düşünme açık:** 5 doğru. Nehir için olmayan bir isim uydurdu ("Seyitgazi Nehri").
  - **12B, düşünme kapalı:** 4 doğru (tren 128; nehir Fırat ama kaynağı uydurma).
  - **12B, düşünme açık:** 5 doğru; nehirde yine Fırat dedi.
  - Kısa cevaplarda (Rick'in çoğu cevabı) 12B açıkça daha iyi. Düşünme açıkken ikisi aynı puanı aldı, ama 12B uydurmadı. Bilgi soruları Rick'te zaten Wikipedia'dan cevaplanıyor.
  - Hız: işlemcide 12B yaklaşık 2–3 kat yavaş. Model kartında telefon ölçümü yok; telefonda ekran kartıyla E4B'nin yarısı kadar hız bekleniyor. Bunun kullanıcının telefonunda ölçülmesi gerekiyor.
  - Bellek: işlemcide, ağırlık önbelleğiyle en fazla 6,8–7,2 GB. Model kartına göre ekran kartında yaklaşık 7,8 GB. Önbelleksiz yüklemede bu makinenin 15 GB'ı yetmedi.
  - Rick'in telefonda kullandığı ağırlık önbelleği (`cacheDir`) ilk yüklemede yaklaşık 5,6 GB yer tutuyor. Bu durum açıklamada yazıyor.
- **Uygulamada:**
  - `llm-gemma4-12b-litertlm`, grup `llm-android-12b`, `minRamGb` 16, isteğe bağlı. Kurulum sihirbazı yine E4B'yi (ya da E2B'yi) kuruyor. 12B yalnız Ayarlar → Model'den seçilince kullanılıyor.
  - Kilit dosyası: revizyon `b1a0eaf6…`, SHA-256 `58fd31b7…`. Bu ortamda indirilen dosyanın SHA-256'sıyla aynı. Başka hiçbir öğe değişmedi.
  - **Yükleme koruması:** Bellek yetmezse Android, Rick'i hata yakalanamadan kapatabiliyor. Rick yüklemeden önce hangi modeli yüklediğini not ediyor (`llm-guard`, `commit()`). Bir sonraki açılışta not hâlâ duruyorsa o model atlanıp sıradaki kullanılıyor. Kullanıcı Ayarlar'dan yeniden model seçene kadar bu böyle kalıyor. Kurulu başka model yoksa aynı model yeniden deneniyor.
- Test: `PolicyTest.everyBrainSaysWhatItIs` (12B kilitte, yalnız telefonda, `.litertlm`, 16 GB, ilk kurulum paketinde değil).
- Görsel değişiklik yok: Modeller ve Ayarlar listesine bir satır daha ekleniyor, ekranların düzeni aynı.
- **Ek: telefonda Qwen karşılaştırması** (kullanıcı "önce karşılaştır" dedi; aynı altı soru, aynı ayarlar, `litert-community` dosyaları SHA-256 ile doğrulandı):
  - **Qwen 3.5 4B, 4 bit** (`mixed_int4_gpu_composite_v0190`, 2,7 GB): düşünme kapalı 1/6. Eş/zıt anlam sorusunda soruyu geri yazdı. Düşünme açık 0/6, altı cevabın altısı boş.
  - **Qwen 3.5 4B, 8 bit** (`int8_gpu_composite_v0190`, 4,4 GB): düşünme kapalı 2/6. Varış saati sorusunu geri yazdı. Düşünme açık 2/6, dört cevap boş.
  - **Qwen 3.5 9B, 4 bit** (`mixed_int4_gpu_composite_v0190`, 6 GB): düşünme kapalı 4/6 (tren "104", nehir yanlış). Düşünme açık 0/6: cevaplar boş, bir cevap `</think>` tekrarıyla doldu. En fazla bellek 6,7 GB.
  - Düşünme açıkken LiteRT-LM 0.19 bu Qwen dosyalarında boş cevap veriyor. Rick zor sorularda düşünmeyi açtığı için bu ciddi bir sorun.
  - Düşünme kapalıyken en iyisi (9B), aynı boydaki Gemma 4 12B ile aynı puanı aldı. Ama ses duymuyor.
  - **Sonuç:** Telefona Qwen eklenmedi; karar kullanıcıya bırakıldı.

## D86 — Resim çizilirken uyku yok; uyanınca Rick kapanmasın (v1.20.0)
- Kullanıcının bildirdiği: uzun bir resim çizimi sırasında uyku ekranı açılıyordu. Alkışla ya da dokunarak uyandırınca Rick kapanıyor, yarım kalan resim de gidiyordu.
- **Neden:**
  - Uyku zamanlayıcısı yalnız sohbete ve indirmelere bakıyordu, Stüdyo'daki çizimi görmüyordu.
  - Uyku ekranı Whisper'ı ısıtıyor. Uyanış da ses tanıma ve sesi yüklüyor.
  - Bu modeller, belleği dolduran resim modelinin yanına yükleniyor. Android bellek yetmeyince uygulamayı kapatıyor; bu bir hata değil, Android'in kendi kararı. Ayarlar → Rick hakkında → "Rick neden kapandı?" bölümü bu nedeni gösteriyor.
- **Düzeltme:**
  - `SleepPolicy.mayStartTimer`: çizim ya da indirme sürerken uyku zamanlayıcısı hiç başlamıyor. Zaman dolduğunda da bir kez daha kontrol ediliyor.
  - Kullanıcı çizim sırasında kendisi "uyu" derse uyku ekranı hafif açılıyor (`light`): yalnız alkış dinleniyor, Whisper yüklenmiyor. Uyanınca selam yalnız ekranda gösteriliyor, seslendirilmiyor (`SleepPolicy.mayGreetAloud`).
  - Çizim sürerken "açılınca hemen dinle" de çalışmıyor.
- Test: `SleepPolicyTest`.

## D87 — Sade arayüz: üç sekme, araçlar ＋ altında, Ayarlar bir liste (v1.20.0)
- Kullanıcı: "Uygulama daha sade olmalı, çok karışık, göz yoruyor; sekmeler bile." Üç taslak çizildi (A: üç sekme, B: tek ekran, C: beş sekme, sade). Kullanıcı A'yı seçti.
- En çok kullandıkları: Kamera / video, el kontrolü / uyku, kitaplık / belgeler.
- **Sekmeler:** Rick · Stüdyo · Ayarlar (`Guide.Tab`). Araçlar, Hafıza ve Sistem sekmeleri kaldırıldı.
- **Rick sekmesi:**
  - Yazı kutusunun solunda ＋ düğmesi var; alttan bir sayfa açıyor (`ToolsSheet`).
  - Sayfanın üstünde altı büyük kutu var: Kamera, Video ve ses, Kitaplık, El kontrolü, Uyku modu, Belge ekle.
  - Altta "Diğer" listesi var. Acil durum en üstte ve kırmızı.
  - Eski 🆘, 📷 ve ☰ düğmeleri bu sayfaya taşındı: Resim seç, Ekranı göster (PC), Kahve falı.
  - Üst satır sadeleşti: "Rick" ve altında "● Hazır · internetsiz", sağda sürekli dinleme düğmesi ve geçmiş.
  - Saat, SOHBET çipi, büyük "HAZIR" yazısı ve "Model:" satırı kaldırıldı. Sohbet modu Ayarlar → Ses ve dinleme'de, model adı Ayarlar → Beyin'de.
  - Yazı varken "Gönder", yokken mikrofon düğmesi görünüyor.
- **Stüdyo:**
  - Bölüm çubuğu (Resim · 3D · Şema · Grafik · Görselden) kaldırıldı. Tek kutu her şeyi çiziyor; `Studio.draw` zaten kendisi yönlendiriyordu.
  - Boş Stüdyo'da her türden örnek gösteriliyor.
  - Yazı kutusunun üstünde "🖼 Fotoğraftan" düğmesi var (PC'de ayrıca "🖥 Ekrandan").
  - Resim kalitesi seçimi ve indirme teklifleri yalnız resim çizilebilecekken görünüyor. Derinlik modeli teklifi yalnız fotoğraftan çizim yapılınca görünüyor.
- **Ayarlar:** gruplu, sade bir liste (`SettingsHome`, `SettingsPage`):
  - RICK: Beyin, Modeller, Ses ve dinleme, Görünüm, Uyanış.
  - SİZ: Hakkımda, Öğrendikleri, Belgeler.
  - GİZLİLİK: Ağ kaydı, İnternet ve güvenlik, ve listenin üstünde doğrudan "Tam offline mod" anahtarı.
  - DİĞER: Rick hakkında.
  - Her satır kendi sayfasını açıyor, "‹ Ayarlar" ile geri dönülüyor. `SettingsScreen` aynı blokları sayfalara bölüyor; `page = null` hepsini gösteriyor.
- **Rehber (D62):** yerlerin yolları yeni düzene göre değişti ("Rick → Yapılacaklar", "Stüdyo → Fotoğraftan", "Ayarlar → Ses ve dinleme"). Adımlar da öyle: "…yazı kutusunun yanındaki ＋ düğmesine, oradan "X" satırına dokunun." "Aç ve başlat" aracı doğrudan açıyor.
- Tema renkleri değişmedi (kullanıcının seçimi). Daha az çerçeve, daha büyük yazı, tek vurgu rengi.
- Test: `GuideTest.stepsNameTheTabAndSection`, masaüstü arayüz testleri (yeni galeri: `26-arac-menusu`, `27-ayarlar-listesi`, `28-ogrendikleri`, `08-ayarlar`, `08g-ayarlar-ses`).

## D88 — Büyük küre ve "gece kırmızı" renkler (v1.20.1)
- **İstek:** "Küre çok büyük kaplamalı ekranı, yazılar küçük kalmalı." Kullanıcı ayrıca bir ekran görüntüsü gönderdi ve renklerin ona benzemesini istedi: siyah zemin, beyaz ışık noktalarından bir küre, bir yanında kırmızı kümelenme, seyrek mavi noktalar.
- **Küre:** sohbette arka plan katmanı oldu. Kutusu odadan büyük (bekleme 1,3×, cevapta 1,1×), çünkü noktalar kutunun ancak üçte ikisini dolduruyor. Kenarlar kırpılıyor. Cevap varken %45 görünürlüğe iniyor. Yazılar 760 dp genişlikte bir sütunda, alta yaslı, küçük (13–18 sp). Küreye dokunmak merkezine yakınsa (yarıçapın üçte biri) dinlemeyi açıp kapatıyor.
- **Renk:** varsayılan tema (`jarvis` kimliği korunarak) "Rick · gece kırmızı" oldu: zemin `#0E0F11`, yazı `#F5F5F7`, vurgu `#EF2D38`, ikinci renk mavi `#4D5BFF`, beyaz çerçeveler. Kimlik aynı kaldığı için varsayılanı kullanan herkes yeni görünüme geçiyor. Eski mavi tema `mavi` kimliğiyle listede.
- **Noktalar:** vurgu rengi rastgele değil, kürenin bir yanında bir yamada toplanıyor (küreyle birlikte dönüyor), %3,5 nokta ikinci renk. Noktaların bir kısmı büyük (vurguda %45, beyazda %18). Arkadaki parıltı zayıfladı; sohbet zemini düz renk oldu (eski ızgara ve hale kalktı), çünkü örnekte sis yok, yalnız noktalar var.
- Test: masaüstü arayüz testleri (`29a`, `29b` büyük ekran, `02c`, `03` sohbet çekimleri).

## D89 — Yarım indirme asla baştan başlamaz (v1.20.2)
- **Olay:** kullanıcı PC'de yaklaşık 16 GB indirdi. 1.20.1'i kurduktan sonra indirme baştan başladı.
- **Neden (kodda bulunan):** Rick kapanınca `rick-kapi.exe` durmuyordu. Windows'ta alt süreç ebeveyniyle birlikte ölmez. Güncelleme Rick'i kapatınca yardımcı arkada yazmaya devam ediyordu. Yeni Rick'te "İndir"e basılınca ikinci bir yardımcı aynı `.part` dosyasını ve `.prefix` kaydını açıyordu. Biri tek akışa düşüp dosyayı kesince (`setLength`) diğerinin "tamam" dediği parçalar sıfır kalıyordu. Sonunda SHA-256 tutmuyor, dosya siliniyordu. Ayrıca üç yol kısmi dosyayı kendisi siliyordu: sunucu Range'e 200 döndüğünde, 416 döndüğünde ve parça sunucusu bir an yanıt vermediğinde (tamamlanmış parçalar kesilip atılıyordu).
- **Çözüm:**
  - Her dosya için `<sha>.lock` (FileChannel kilidi). Aynı dosyaya ikinci yazıcı giremez, yarım dosyaya dokunmadan "başka bir indirmede açık" der.
  - `rick-kapi` ebeveyn sürecini izler. Rick kapanınca iptal eder, ilerlemeyi kaydeder ve çıkar. Rick kapanırken de yardımcıyı durdurur (shutdown hook).
  - Rick her indirmeden önce, kendisinden önce başlamış `rick-kapi.exe` süreçlerini durdurur (1.20.1 ve öncesinden kalanlar).
  - 200, 416 ve parça sunucusu yanıtsız: kısmi dosya ve kayıt olduğu gibi kalır. "Sunucu şu an kaldığı yerden vermedi; indirilen kısım duruyor" denir, sonraki deneme kaldığı yerden sürer. Telefondaki Kapı'da da aynısı geçerli.
  - Dosya kilit boyutundan uzunsa yalnız fazlası kesilir, dosyanın tamamı silinmez.
  - İlerleme kaydı Windows'ta virüs tarayıcısı dosyayı tutarsa birkaç kez yeniden denenir. Yazılamazsa eski kayıt kalır (eksik söyler, bu güvenlidir). Parçalı indirme kayıt yazılmadan başlamaz.
- SHA-256 tutmazsa dosya yine silinir (güvenlik kuralı, bölüm 3.3). Artık bunun bizden kaynaklı bir yolu kalmadı.
- Test: `DesktopKapiTest.neverStartsOverWhenTheServerIgnoresRange`, `anInvalidRangeKeepsThePartialFile`, `finishedPiecesSurviveWhenTheServerStopsServingPieces`, `twoDownloadsNeverWriteTheSameFile`, `GateDownloaderTest.serverIgnoringRangeNeverStartsOver`.

## D90 — Kod atölyesi: Rick programı yazar, kapalı kutuda dener, düzeltir (v1.21.0)

İstek (2026-12-13): "Aynı Claude gibi; ben kodları görmek zorunda değilim, direkt programı versin. Program arka
planda bile olsa devam edebilmeli, kapanmamalı." Telefonda ve PC'de.

- **Ajan döngüsü (`:core` `WorkshopAgent`):** yaz → denet (kod kuralları + kapalı kutuda testler) → hataları ve
  test sonuçlarını modele geri ver → düzelt; en çok 6 tur. Her adım diske yazılır (`WorkshopStore`, en çok 100
  proje). Rick kapanırsa iş "duraklatıldı" olur ve bir sonraki açılışta kaldığı yerden sürer. Sürüm geçmişi ve
  "Geri al" var. Kod "Ayrıntılar" altında durur; görmek zorunlu değil.
- **Diller:** web (HTML/CSS/JS) ve Python. Python, Pyodide 314.0.8 çekirdeğiyle (WebAssembly'de gerçek CPython)
  **uygulamanın içinde** gelir: derleme sırasında SHA-256'sı kilitli arşivden yalnız 6 dosya alınır (`fetchPyodide`),
  cihazda hiçbir şey indirilmez. Bu sürümde yalnız standart kütüphane; numpy/pandas gibi paketler sonraki adım
  (planda "onayla indirilir" yazıyordu; paketsiz çekirdek indirme gerektirmediği için gömüldü).
- **Kapalı kutu (`WorkshopBox`):** program tek bir HTML sayfasına toplanır (yerel CSS/JS içine alınır), başına sıkı
  bir CSP ve Rick'in gözcü betiği konur. Gözcü hataları, konsolu, CSP ihlallerini ve test sonuçlarını tek
  kullanımlık bir anahtarla (nonce) bildirir. Denemede bellek sahte, kullanımda kalıcı (`rick:<proje>:` önekli).
  WebRTC ve çerçevelerin (`iframe`) içi etkisizleştirilir; CSP WebRTC'yi durdurmadığı için ayrıca kod kuralı var.
  - Telefon: ekran dışı WebView, adres `https://rick.invalid/run.html`; her istek uygulamanın içinden cevaplanır,
    izin listesindeki Pyodide dosyaları dışında her şey 403. `blockNetworkLoads`, Kale'de INTERNET izni yok.
  - PC: 127.0.0.1'de jetonlu yerel sunucu (`BoxServer`, Host denetimi, yalnız GET) + WebView2; gezinme yalnız bu
    sunucuya, açılır pencere ve izinler kapalı. Deneme ekran dışı bir pencerede.
  - **Dışarı çıkmaya çalışan program asla açılmaz** (`RunReport.leaves`): kod kuralı "internet/dışarı" bulgusu ya da
    kutunun engellediği bir http/ws isteği.
- **Arka planda sürer:** telefonda ön plan bildirimi ("Rick program yazıyor", `specialUse`), bitince "Rick'in
  programı bitti" bildirimi. PC'de iş sürerken pencere kapatılırsa Rick sistem tepsisine iner, bitince "Program
  hazır" der.
- **Denetim:** `tools/workshop-box-check.cjs` 8 örnek sayfayı (web/Python; geçen, kalan, sızdırmaya çalışan,
  sözdizimi hatalı) gerçek Chromium'da çalıştırır, beklenen sonucu ve hiçbir isteğin kutudan çıkmadığını denetler;
  CI'da her push'ta çalışır. Galeri (31a–31g) gerçek Chromium'da çizilmiş programları gösterir; beyin galeride
  senaryolu (gerçek model değil).
- **Dürüst sınırlar:** gerçek telefonda ve WebView2'de denenmedi. Yerel beyin Claude kadar güçlü değil; döngü ve
  testler kaliteyi yükseltir, en iyi sonuç PC'de 26B-A4B ile. Program yazılırken sohbet modeli meşgul olabilir.

## D91 — Rick indirilmiş dosyayı kendiliğinden asla silmez (v1.21.0)

Kullanıcı isteği (2026-12-14): kurulumda, güncellemede, indirme yarıda kaldığında ya da bittiğinde
önceden inmiş / inen / yarım kalmış hiçbir dosya silinmesin; boyutlar büyük, tekrar indirmek mümkün değil.

- CLAUDE.md §3.3'teki "hash eşleşmiyorsa dosya silinir" kuralı bu istekle değişti: SHA-256 tutmayan
  dosya **kullanılmaz** (kurulu sayılmaz, yüklenmez) ama silinmez; `models/hatali/` klasörüne
  taşınır. Modeller ekranında "Hatalı dosyalar" altında boyutuyla görünür; yalnızca kullanıcı
  "Sil" → "Evet, sil" ile silebilir. Güvenlik aynı: hatalı dosya hiçbir motora verilmez.
- Kapı (telefon) özet tutmadığında dosyayı artık sıfırlamıyor; yanlış özeti bildiriyor, Rick
  kendisi yeniden hesaplıyor ve dosyayı kenara alıyor.
- Yarım dosyalar (`.partial/<sha>.part`) zaten hiçbir zaman silinmiyordu (D89); kaldığı yerden sürer.
- "Dosyadan yükle"de reddedilen dosyada silinen yalnızca Rick'in geçici kopyası; kullanıcının asıl
  dosyası yerinde durur (mesaj bunu söylüyor).
- Android: `android:hasFragileUserData="true"` — uygulama kaldırılırken Android "Uygulama verileri
  saklansın mı?" diye sorar; güncelleme zaten verilere dokunmaz.
- PC: MSI yalnızca Program Files altına kurar; modeller `%LOCALAPPDATA%\Rick` içinde, güncelleme ve
  kaldırma onlara dokunmaz. **YANLIŞTI, bkz. D131:** MSI kullanıcı başına `%LOCALAPPDATA%\Rick` içine
  kuruluyordu ve güncellemede o klasörün tamamını siliyordu.

## D92 — Resim çizimi ekran kapanınca sürer, bitmiş resim kaybolmaz (v1.21.0)

Kullanıcı: telefonda resim çizilirken ekran kapanınca uygulama kapanıyor, çizim sıfırlanıyor.
Neden: Android ekran kapalıyken arka plandaki uygulamayı dondurur (Android 14+ "cached app freezer")
ve bellek gerekince öldürür; CPU da uykuya geçer. Çizim dakikalar sürdüğü için yarıda kalıyordu.

- **Telefon:** çizim sürerken `DownloadKeeper` ön plan bildirimi ("Rick resim çiziyor", türü
  `specialUse`) ve yalnızca CPU'yu açık tutan `PARTIAL_WAKE_LOCK` (ekranı değil; en fazla 45 dk,
  her durum değişiminde yenilenir) tutar. Atölye işi de aynı kilidi kullanır. `WAKE_LOCK` izni
  eklendi (normal izin; internet değil). Bitince Rick görünmüyorsa "Rick'in resmi bitti" bildirimi.
- **Kalıcılık:** Stüdyo'daki son çizim (`studio-last.json`) diske yazılır; Rick sonradan kapansa da
  açılınca resim yerinde. Çizim başlarken istek `studio-pending.txt`'ye yazılır, bitince silinir;
  bir sonraki açılışta hâlâ duruyorsa Stüdyo "Yarım kalan çizim: … — Yeniden çiz / Kapat" kartı
  gösterir. Kendiliğinden yeniden çizmez (bellek yüzünden öldüyse döngüye girmesin).
- **PC:** çizim sürerken pencere kapatılırsa Rick tepsiye iner ve sürer, bitince "Resim hazır"
  bildirimi. Çizim/program sürerken Windows'un uykuya geçmesi `SetThreadExecutionState
  (ES_CONTINUOUS|ES_SYSTEM_REQUIRED)` ile engellenir; JNA olmadığı için bunu girdisi açık kaldıkça
  bekleyen küçük bir PowerShell alt süreci yapar (ağ yok, yönetici izni yok). Rick kapanınca biter.

## D93 — Telefon ↔ PC ses bağlantısı gerçek odada çalışsın (v1.21.0)

Kullanıcı: "Mobilden PC'ye bağlanmak isteyince PC'de ses geliyor ama mobil algılamıyor, bağlantı oluşmuyor."
Üç neden bulundu, üçü de düzeltildi. **Bu sürümde iki cihaz da güncellenmeli**: yeni bipleri eski sürüm anlamaz.

1. **Eşleşmiş sanan telefon PC'yi görmezden geliyordu.** Telefon bir kez eşleştikten sonra PC'nin yeni eşleşme
   çağrısını cevaplamıyordu (`!paired` koşulu). PC "Bağlantıyı kes"e basıldığında telefon "güle güle"yi
   duymadıysa, Rick yeniden kurulduysa ya da "Başka telefon bağla" denirse PC sonsuza dek bipliyor, telefon
   susuyordu. Artık telefon bağlantı ekranı açıkken her çağrıya cevap verir. Aynı çağrı tekrar gelirse (PC
   cevabı duymamış) aynı anahtar çiftiyle yeniden cevaplar. İki ekranda yine 4 haneli kod görünür.
2. **Ses modemi oda yankısına dayanıksızdı.** Benzetimle ölçüldü (`HardRoomProbe`: yankı süresi RT60,
   doğrudan/yankı oranı, hoparlörün eğri frekans tepkisi, saat farkı, gürültü). Yankısız ortamda 20/20 olan eski
   modem sıradan bir odada (RT60 0,3 sn, yankı doğrudan ses kadar güçlü) **0/20** çözebildi: bir önceki tonun
   çınlaması yeni tonu bastırıyordu. Yeni modem:
   - Sembol başına bir bayt: iki ton (16'şar tonluk iki bant, 50 Hz aralık), 40 ms sembol, 20 ms pencere.
   - Ardışık semboller sırayla **üç ayrı frekans kümesi** kullanır (1000–6100 Hz, altı bant). Bir sembolün
     tonları, önceki iki sembolün hâlâ çınladığı yerde değildir.
   - **Reed–Solomon** (16 eşlik baytı): 8 yanlış baytı ya da 16 "şüpheli" baytı onarır (öksürük, kapı sesi).
     CRC-16 kalır; onarılamayan çerçeve atılır, eksik parça yeniden istenir.
   - Giriş deseninin 10 sembolünden 3'ü kaybolsa da kilitlenir. Kilit, desen tonlarının en güçlü duyulduğu
     ana göre seçilir: üç küme yüzünden ton kendi kümesinde uzun çınlar, eski "ortadaki an" kuralı geç kalıyordu.
   - Uzunluk üç kez gönderilir (len, ¬len, len).
   - Sonuç: sıradan ve yankılı odalarda 20/20 (RT60 0,4 sn, eşit yankı, ±8 dB eğri hoparlör dahil). Yankı
     doğrudan sesten güçlüyse (büyük, boş oda, uzak) 10/20; eksik parçalar yeniden istenir. Hız ~25 bayt/sn
     (eskisi kâğıtta 41'di ama odada çalışmıyordu). Bir cevap biraz daha uzun sürer.
3. **Telefon mikrofonu gürültü bastırmalı kaynaktan dinliyordu.** Bazı telefonlar düz `MIC` kaynağında sabit
   tonları gürültü sanıp siler. Bağlantı ekranı artık `UNPROCESSED` (telefon destekliyorsa), yoksa
   `VOICE_RECOGNITION` (Android kuralı gereği gürültü bastırma ve otomatik kazanç yok), yoksa `MIC` kullanır.
   Alkış ve eller serbest dinleme eskisi gibi.

Ayrıca: bip duyulup çözülemiyorsa ekran bunu söyler ("Bip sesini duyuyorum ama çözemiyorum…", yaklaştırma ve
ses önerisiyle). PC iki çağrı arasında telefonun cevabını (~11 sn) bekler, telefonun üstüne konuşmaz.
**Gerçek cihazlarla ölçülmedi**; benzetim gerçek odadan iyimser ya da kötümser olabilir.

## D94 — Sohbet ekranı mesajlaşma uygulaması gibi; küre konuşunca büyük, yazınca küçük ve altta (v1.21.0)

Kullanıcı: "Arayüz GPT gibi olmalı. Konuştuğumda küre büyük olmalı; bir şey yazdırıp çizdirdiğimde küre küçülüp
aşağı inmeli ama konuşmaya, işlemlere devam edebilmeliyim. Arayüz daha sade olur."

- **İki görünüm, tek ekran.** Sesle konuşurken eskisi gibi büyük küre ve üstünde son cevap. Yazınca (kutuya
  girilir girilmez), sohbetten çizim istenince ya da Stüdyo'dan çizdirilince küre animasyonla küçülüp mesajların
  altındaki yerine iner; sohbet mesajlaşma uygulaması gibi akar: sizin sözünüz sağda balonda, Rick'in cevabı
  solda kartlarla. Bütün konuşma kaydırılarak okunur; ayrı "Geçmiş" ekranı kalktı.
- **Kim değiştirir:** yalnız kullanıcının yaptığı. Mikrofon açılınca (düğme, küreye dokunma, "Rick, …",
  alkış) büyük küre döner. Cevabın gelmesi, okunması görünümü değiştirmez. Üstteki tek düğme iki görünüm arasında
  elle geçer ("Sohbet" / "Büyük küre").
- **Küçük küre canlı kalır:** aynı parçacık çekirdeği, aynı renkler ve titreşim; dokununca dinler. Mikrofon yoksa
  dokunuş büyük küreyi getirir.
- **Stüdyo:** 🎙 düğmesinin yerinde artık küçük küre var; çizim sürerken de dokunup konuşulur.
- Durum `JarvisController.typing` içinde: sekme değişince ekran unutmaz.

## D95 — Küreyi parmakla çekmek; yukarı fırlatınca Rick bildirim çubuğunda (PC'de simgede) sürer (v1.21.0)

Kullanıcı: "İsterse ekranda büyük kalsın, isterse ben elle aşağı çekerek küçülteyim, GPT gibi. Ya da üste bildirim
çubuğuna atabilmeliyim, devam etmesi için."

- **Küre parmağı izler.** Büyük küre aşağı çekilince küçülür ve mesaj listesi gelir; küçük küre yukarı çekilince
  büyür. Çizgiden (96 dp) önce bırakılırsa yerine yaylanır, bir şey değişmez. Çekerken ekranda "Bırakın: …" yazar.
- **Tercih kalıcı:** yukarı çekilen küre yazarken de büyük kalır (`Settings.coreBig`), aşağı çekilince eski davranış
  (yazınca küçülür) döner. Aynı seçim Ayarlar → Görünüm'de anahtar olarak da var.
- **Yukarı fırlatma = arka plan.** Büyük küre yukarı çekilip bırakılınca:
  - Telefon: `PocketService` ön plan hizmeti (mikrofon + ses çalma) bildirimi açar, pencere geri çekilir. Rick
    adıyla çağrılınca dinler, cevabı sesli okur. Bildirimde ne yaptığı (dinliyor / düşünüyor / konuşuyor), son cevabı
    ve "Konuş", "Sus", "Kapat" düğmeleri var; dokununca Rick açılır, bildirim kalkar. Hizmet pencere öndeyken
    başlatılır: Android arka planda mikrofonu ancak böyle verir.
  - PC: pencere saatin yanındaki simgeye iner; simgenin menüsünde "Konuş", "Sus", "Rick'i aç". İpucu Rick'in ne
    yaptığını söyler.
- Kayan bir ekran üstünde çekme yalnız metnin başında (aşağı) ya da sonunda (yukarı) sayılır; dokunuşlar, düğmeler
  ve kaydırma eskisi gibi çalışır. Fare ile de çalışır.
- **Denenmedi:** gerçek telefonda arka planda Android'in kendi ses tanıması kısıtlanabilir; Rick'in kendi ses
  tanıması (Whisper) mikrofonu doğrudan okur.

## D96 — Stüdyo'da klavye açıkken "Çiz" ekranın dışına düşmesin (v1.21.0)

Emülatör testi günlerdir Stüdyo'da "Çiz" düğmesini bulamıyordu. Neden: telefonun klavyesi açılınca ekran kısalıyor,
resim / video modeli teklifleri ve öneriler o kadar yer tutuyordu ki yazı kutusunun satırı ve "Fotoğraftan" ekranın
altına itiliyordu. Gerçek telefonda da aynısı olur: yazarsınız ama "Çiz"i göremezsiniz.

Düzeltme: tuval ile yazı kutusu arasındaki her şey (son söz, yarım kalan çizim, öneriler, teklifler, "Fotoğraftan")
ekranın en fazla üçte birinde kayar. Yazı kutusu, küçük küre ve "Çiz" her zaman görünür. Bilgisayardaki test kısa bir
ekranı (klavye açık telefon) uzun tekliflerle kurar ve "Çiz"in görünür olduğunu denetler; düzeltme olmadan bu test düşer.

## D97 — Her yer bir kez açılır: telefon ve PC boyutunda tam tur (v1.21.0)

Kullanıcı "uygulamanın her aşamasını test et, eksik istemiyorum" dedi. Var olan testler çoğu yeri ayrı ayrı deniyordu
ama hiçbiri ＋ altındaki her kartı, Ayarlar'daki her sayfayı ve Stüdyo'nun her çizim türünü aynı turda açmıyordu.
Telefonun emülatör testi de Atölye, Kitaplık, Yapılacaklar, Bağlantı, Ev, Acil durum, uyku, ayar sayfaları ve yeni
bildirim çubuğu adımına hiç girmiyordu.

- **Bilgisayarda (`EveryScreenUiTest`):** telefon boyutunda (400×800, telefonun kart listesiyle) ve PC boyutunda
  (1024×768) her araç kartı açılır, ekranında olması gerekeni gösterir, geri tuşuyla Rick'e döner; her Ayarlar sayfası
  açılıp "‹ Ayarlar" ile kapanır; Stüdyo'da 3D, şema ve grafik çizilir; sohbet iki görünümde de denenir. Görüntüler
  `50-…` (telefon) ve `51-…` (PC) adıyla galeriye gider.
- **Telefonda (emülatör, `tools/android-smoke.py`):** aynı tur gerçek Android'de: her kart (resim / video seçenler
  Android'in kendi seçicisini açar, geri tuşu kapatır), her ayar sayfası, büyük küre ⇄ mesaj listesi, küreyi yukarı
  fırlatınca Rick'in ekrandan çekilip bildirim çubuğuna geçtiği (`rick-pocket` bildirimi) ve Rick açılınca bildirimin
  kalktığı. Her adımdan sonra çökme denetlenir.
- **Turun bulduğu hata:** Stüdyo'nun basit çiziminde (WebView'siz PC) şema kutuları dar ekranda üst üste biniyordu,
  oklar kutuların içine giriyordu. Kutu artık yanındaki kutuya olan uzaklıktan dar, ok kutunun kenarında biter.

**Burada denenemeyenler:** gerçek telefonun mikrofonu ve hoparlörü gerçek odada, büyük modellerin GPU (Vulkan) ile
çalışması, MSI'ın kullanıcının PC'sine kurulması ve UAC / güvenlik duvarı onayı, telefon ↔ PC ses bağlantısı gerçek
odada. Bunlar kullanıcının cihazında denenir.

## D98 — yazgı sesleri: ▶ sessiz kalmasın, nedeni görünsün, telefonda da denensin (v1.21.0)

Kullanıcı (2026-12-14): "Yazgı yazan seslere basıyorum ama ses çıkmıyor", telefonda da PC'de de.

**Burada bulunan:** PC'nin ses yolu (seçim → konuş → hoparlöre yazma) gerçek yazgı dosyalarıyla (SHA-256 kilitle aynı)
8 sesin hepsinde konuşuyor: 2,2–2,9 sn ses, kadın sesleri 164–207 Hz, erkek sesleri 79–120 Hz. Whisper önce açılınca da
(iki ONNX Runtime aynı süreçte) çalışıyor. Yayımlanmış 1.20.1 MSI'ında ve APK'da yazgı grafikleri eksiksiz. Kullanıcının
cihazındaki hata burada yeniden üretilemedi. Asıl sorun şu: hata ne olursa olsun ▶ onu yutuyordu (`runCatching`),
ekranda hiçbir şey yazmıyordu ve yazgı açılamazsa ses listede durmaya devam ediyordu.

**Kararlar**
- **Ne olduğu yazılır:** ▶ ve "Seç" önce "hazırlanıyor…" yazar, sonra sesin raporunu gösterir: hangi ses, kaç saniye ses
  yapıldı, telefonda kaç saniyesi hoparlörden gerçekten çaldı (AudioTrack'in çalma başı), ilk ses kaç saniye sonra geldi.
  Hata olursa hatanın kendisi yazılır. "🔊 Sesi dene" de aynı raporu gösterir (`SpeechOutput.lastReport`).
- **Sessiz kalmaz:** yazgı açılamaz ya da konuşurken hata verirse cümle sıradaki sesle (Ahenk Cep, Piper, telefonun ya da
  Windows'un sesi) söylenir. Sohbette "yazgı sesi çalışmadı (neden); başka bir sesle söyledim" yazar.
- **Telefonda da denenir:** CI emülatörü iki ağırlık dosyasını (yalnız kilitli bayt aralığı, SHA-256 denetimli) alır.
  Telefonun kendi ONNX Runtime'ıyla bir erkek ve bir kadın sesi üretilir, telefondaki Whisper duyduğunu yazar. Sonra
  Ayarlar'daki 8 sesin her biri uygulamanın kendi yoluyla (seç → konuş → hoparlör) konuşmalı ve ses raporu vermeli.
- PC testi (`everyVoiceInTheListSpeaks`) her sesi seçip konuşturur; ses sessizlik olmamalı, kadın sesleri erkeklerden
  tiz olmalı. Ayrı bir test yazgıyı bozuk grafikle açar: cümle başka sesle söylenmeli, rapor nedeni yazmalı.

**Denenemeyen:** kullanıcının telefonu ve Windows PC'si. Yeni sürümde ▶'ye basınca çıkan yazıyı söylemesi nedeni gösterir.

## D99 — Her şeyi yapan tek Rick: yol haritası ve kurallar (2026-12-14)

Kullanıcı yerelde yapılabilecekler araştırmasını (altyazı, ses klonlama, dublaj, APK, müzik, dudak senkronu, kendini
eğitme) okuyup sırayı onayladı ve ekledi: tek arayüz, modeller yalnız istenince devreye girsin, dosya atınca özetleme,
ses çıkarma, MP3 / MP4, slayt / intro videosu; "bende yok, yapamıyorum" denmesin. Sıra `docs/PLAN.md`'de.

**Kurallar (her yeni yetenek için)**
- **Tek arayüz:** yeni ekran yok. İş sohbetten ya da ＋'dan istenir; sonuç sohbette kart olarak gelir.
- **İstenince yüklenir:** her model yalnız istendiği iş için belleğe alınır, iş bitince bırakılır. Boşta duran Rick'in
  belleği büyümez.
- **"Yapamıyorum" yerine yol:** Rick bir işin hangi modeli gerektirdiğini bilir. Model yoksa adını, boyutunu, süresini
  söyler ve onayla indirmeyi teklif eder. Yapamayacağı bir işi yapmış gibi göstermez, uydurmaz (bölüm 1).
- **Güvenlik:** yalnız veri biçimleri (GGUF, ONNX, safetensors, json); `.pt` pickle, Python, `trust_remote_code` yok.
  Her dosya SHA-256 kilitli, internete çıkış onayla. Ses klonlama yalnız kullanıcının kendi sesi ya da izinli ses.
  Kendini eğitme varsayılan kapalı, düğmeyle açılır, sınavı geçmeyen model kullanılmaz.

## D100 — Dosya ver: tek arayüzde dosya işleri, telefon ve PC (v1.22.0)

Kullanıcı: "Dosya attığımda bunu özetle, sesini çıkar, MP3 yap, MP4 yap, slayt ya da intro üret… bende yok, yapamıyorum
diyememeli." Yeni ekran yok: dosya sohbete gelir ("📎 tatil.mp4"), Rick türüne uyan işleri çip olarak önerir, kullanıcı
çipe basar ya da cümleyle söyler ("sesini mp3 yap", "Türkçe dublaj yap"). Dosyadan sonraki ilk cümle o dosya içindir.

**Nasıl**
- `:core` yalnız planlar (`FileTasks`, `Subtitles`, `CueTranslation`, `SlidePlan`, `DubTrack`); medya işi cihazındır
  (`FileWorks`). Dinleme Whisper, çeviri ve slayt planı yerel dil modeli, ses Rick'in sesi.
- **PC:** kilitli FFmpeg (BtbN LGPL 9.1), her zaman `-nostdin -protocol_whitelist file`; H.264 için `h264_amf`, olmazsa
  `libopenh264`. Çıktılar `Belgeler\Rick`; kaynak dosyaya hiç yazılmaz, aynı adda dosyanın üstüne yazılmaz.
- **Telefon:** MediaExtractor / MediaCodec / MediaMuxer; MP3 için jump3r 1.0.5 (saf Java LAME, LGPL-2.1+, ağ kodu yok,
  jar SHA-1 Maven Central ile aynı). Çıktılar İndirilenler/Rick (MediaStore).
- Gereken bir şey eksikse (FFmpeg, görme modeli, ses klonlama modeli) Rick ne gerektiğini, boyutunu söyler; FFmpeg için
  onaylı indirmeyi başlatır.

**Testler:** PC'de gerçek FFmpeg ile her iş dosyasını üretir (`DesktopFileDeskTest`); telefonda emülatör sondası `files`
MP3 / WAV / M4A / MP4 / yazı yakma / dublaj üretir ve İndirilenler/Rick'e kaydeder.

## D101 — Sağlık: faydası / zararı kaynaktan, tahlil grafikle ve sesle (v1.22.0)

Kullanıcı: "Hangi ilaç, meyve, sebze, yiyecek, içecek ne faydası var, ne zararı var… Bir sağlık verisi verildiğinde
açıklayıcı görsellerle, hem görsel hem sesli anlatabilmeli."

**Sorular** ("zencefilin faydası ne", "ilacımın yan etkileri"): bilgi sorusu gibi önce kütüphaneye gider (Türkçe
Wikipedia ve kuruluysa MDWiki tıp kitabı), kullanıcının kendi ilacı olsa da. İstem sağlık kuralını ekler: kısa cevap,
faydaları listesi, olası zararlar ve kimler dikkat etmeli (gebelik, çocuk, kronik hastalık, ilaç etkileşimi), ne zaman
doktora. Doz önerilmez, teşhis konmaz, ilaç bırakma önerilmez; acil durumda 112, zehirlenmede 114.

**Tahlil** (PDF / metin, tahlil fotoğrafı ya da sohbete yazılan değerler: "hemoglobinim 11,2, ferritin 8"):
- `LabReport` satırları okur: ad, sonuç, birim, referans aralığı, H/L. Türkçe ve İngilizce sayı yazımı. Bilinen 45 kadar
  test adlarıyla tanınır; bilinmeyen bir test yalnız satırında aralık varsa alınır (tarih, telefon, protokol no alınmaz).
- Aralık raporunki; raporda yoksa yetişkinler için genel aralık "(genel)" diye gösterilir, birim uyuşmazsa hiç verilmez.
- Acil düzeyler (potasyum, sodyum, şeker, hemoglobin, trombosit, INR, troponin…) yalnız birim kesinse uygulanır; o zaman
  ilk sahne "112" der.
- Cevabı dil modeli yazmaz: grafik (yeni görsel `olcum`: her değer aralığının üstünde bir nokta) ve kısa, dikkatli
  açıklamalar uygulamanın içindedir. Söylenen ve çizilen her sayı raporun kendi metninde geçer; doğrulayıcı (bölüm 5.4)
  geçmeyen değeri çizmez. Fotoğrafta yazıyı görme modeli satır satır okur, sayılar o okunan metne karşı denetlenir.
- Her cevabın sonunda "teşhis değildir"; ayrıntıda tablo ve uyarı.
- Ayrıca: kart başlıkları Türkçe büyük harfle yazılır ("TAHLİL ÖZETİ", eskiden "GÜNEŞ SISTEMI" çıkıyordu).

## D102 — Konuşurken ekranda yalnız küre; çizim bitince sohbette gösterilir (v1.22.0)

Kullanıcı: "Sesli olduğunda sadece küre ve sesli kısım var dimi. Yazılar çok ekran kaplayıp göz yormasın. Dosya atıp
analiz et dediğimde küre ekranında kalıp yorumlayacak; ben küreyi aşağı indirirsem yazı tarafını göreceğim. ChatGPT
gibi. Video, görsel oluştur dediğimde oluşturana kadar bekleyip, oluşunca aşağı geçip resmi, videoyu göstermesi gibi."

- **Büyük küre = ses.** Konuşurken ekranda yalnız küre, sizin sözünüz (tek satır), o an söylenen cümle, iş sürerken
  ne yapıldığı ("🎨 Çiziyorum… · adım 3/8") ve gerekirse Evet / Hayır. Kartlar, grafikler (tahlil dahil), ayrıntı metni,
  kaynaklar, dosya düğmeleri ve 👍/👎 mesaj listesindedir. Cevapta bunlardan biri varsa kürenin altında tek bir satır
  çıkar: "Ayrıntılar aşağıda · küreyi aşağı çekin"; dokununca da liste açılır. Yalnız başlık kartı "fazlası" sayılmaz.
- **Dosya ve tahlil:** dosya verilince ya da "tahlili açıkla" denince görünüm değişmez; sesle konuşuyorsanız Rick
  kürede kalır ve anlatır. Grafik listede hazır bekler.
- **Resim ve video:** sohbetten (sesle ya da yazıyla) istenince Stüdyo'ya hemen geçilmez. Çizim sürerken görünüm
  olduğu gibi kalır; 2,5 saniyeden uzun sürerse Rick bir kez "Çiziyorum. Bitince göstereceğim." der. Bitince küre
  aşağı iner, resim ya da video mesaj listesinde görünür ("Stüdyo'da aç" ile değiştirilir, kaydedilir). Küre yukarı
  çekilip büyük kalacak şekilde ayarlanmışsa da sonuç gösterilir; kullanıcı sonra konuşunca ya da küreyi çekince bu
  geçici durum biter. 3D sahne, şema ve grafik Stüdyo'da yaşar: hazır olunca Stüdyo açılır.
- "Koşan bir at videosu yap", "gezegen animasyonu oluştur" artık sohbetten de video modeline gider (önceden yalnız
  Stüdyo'nun kutusundan gidiyordu). "YouTube'dan video aç", "bu video ne anlatıyor" bu değildir.
- Liste kendiliğinden açıldığında (küre çekilince, satıra dokununca, resim hazır olunca) son cevabın başı gösterilir:
  önce grafik ya da resim, ayrıntının son satırları değil.
- Testler: `aSpokenPictureIsDrawnWithTheBigCoreAndShownInTheChatWhenReady` (ortak), `talkingShowsOnlyTheCoreAndADrawingComesToTheChatWhenReady`
  (PC ekranı, galeri 38a–38d), `drawRequestsOpenTheStudio` (video sözleri).

## D103 — Sohbetler ChatGPT / Claude gibi kaydedilir; sekmeler kalktı, her şey sohbette (v1.22.0)

Kullanıcı: "Konuşulanlar GPT, Claude gibi sohbet pencereleri şeklinde dursa, içi çoğaldığında sıkıştırılabilse; en
azından ne konuşuluyorsa, yapılıyorsa görülür. Stüdyo, kod, müzik ayrı ayrı sekmeler olmasın; konuşurken ben ne dersem
o ekranın içinde olsun."

- **Sohbet listesi.** Her bitmiş soru-cevap, ekrandaki sohbete yazılır (`ChatStore`: sohbet başına bir dosya ve bir
  liste; `EncryptedFiles` ile AES-GCM şifreli, yalnız bu cihazda). Başlık ilk sorudan çıkar ("Rick," ve noktalama
  atılır, 42 harfte kelime sınırında kesilir). Liste Bugün / Dün / Son 7 gün / Bu ay / Daha eski diye gruplanır.
  Arama başlıkta ve sohbetin kendi sözlerinde Türkçe harfsiz yapılır ("carpi" = "çarpı"). Her sohbette ⋯ → Yeniden
  adlandır / Sil; en altta onaylı "Tüm sohbetleri sil". En çok 300 sohbet, sohbet başına 400 tur tutulur.
- **Ne saklanır:** sözünüz, Rick'in söyledikleri ve kartları, ayrıntı, kaynaklar, çizilen resim / video, yapılan
  dosyaların adı ve yeri, Stüdyo'da çizildiyse "Stüdyo'da aç". Yarıda kesilen cevaplar ve alkışla uyanmalar saklanmaz.
  Ayarlar → İnternet ve güvenlik → "Sohbetleri kaydet" kapatılırsa hiçbir şey yazılmaz.
- **Sıkıştırma.** Ekran her turu tutar; model ise uzun bir sohbette yalnız son 4 turu ve öncesinin kısa özetini
  okur (6 turu geçince). Özeti, Rick boştayken yerel model en çok 10 madde olarak yazar; model yoksa ya da cevap işe
  yaramazsa kurallarla yazılır ("• Kullanıcı: … → Rick: …"). Böylece uzun sohbet cevabı yavaşlatmaz ve eski bir
  sohbet açılınca Rick kaldığı yerden sürdürür.
- **Sekme yok.** Alt çubuk kalktı. Ekran sohbettir; sol üstteki ☰ menüsü telefonda çekmece olarak açılır, PC'de
  (pencere 840 dp'den genişse) solda hep durur. Menüde: ＋ Yeni sohbet, 🎨 Stüdyo, arama, sohbetler, en altta ⚙ Ayarlar.
  Stüdyo ve Ayarlar telefonda tam ekran açılır, üstte "‹ Sohbet" ile döner. PC'de pencere genişse (1180 dp+) Stüdyo
  sohbetin yanında tuval gibi açılır ("✕ Kapat"). Atölye, müzik, kamera gibi araçlar zaten sohbetin ＋ düğmesinde ve
  sohbetten söylenince açılır; ayrı sekmeleri yoktur. "Yerini göster" rehberi artık ☰ menüsünü gösterir.
- **Kendini geliştirme.** Öğrenme (Öğrendikleri) bugünkü gibi 👍 / 👎 ve düzeltmelerden öğrenir; kayıtlı eski
  sohbetlerde de bu düğmeler çalışır. Kayıtlı sohbetlerden gece eğitimi (v1.22 listesinde, varsayılan kapalı) yalnız
  kullanıcı açarsa ve yalnız bu cihazda yapılacak.
- Testler: `ChatsTest` (başlık, grup, arama, sınırlar, sıkıştırma), `exchangesAreSavedAsChatsThatCanBeOpenedSearchedAndDeleted`,
  `aLongChatGivesTheModelItsSummary` (ortak), `ChatListUiTest` (telefon çekmecesi, PC kenar çubuğu, Stüdyo yanda;
  galeri 60a–60f, 61a–61c), telefonda emülatör adımı "saved chats" (33a–33c).

## D104 — Telefon belleği daralınca Rick dil modelini bırakır (v1.23.0)

Kullanıcı: "Uygulama çalışırken bazen telefonun temadaki fotoğrafını değiştiriyor; sanki çok güç kullandığı için
telefon ekrandaki ağır görseli kaldırıp sade foto koyuyor."

- **Neden.** Rick'in duvar kağıdını değiştirme izni (`SET_WALLPAPER`) ve böyle bir kodu yok. Ama dil modeli (Gemma 4
  E2B / E4B, 2,6–4 GB) bir kez yüklenince Rick arka planda beklerken de bellekte kalıyordu ve Android'in "bellek az"
  uyarısını dinlemiyordu. Bellek daralan telefon da önce başka şeyleri kapatır: hareketli (canlı) duvar kağıdı bunlardan
  biridir, bazı telefonlar yerine sade bir resim koyar.
- **Ne yapıldı.** `JarvisApplication` artık `onTrimMemory` (RUNNING_LOW, RUNNING_CRITICAL, BACKGROUND ve üstü) ve
  `onLowMemory` uyarılarını dinler; o an cevap üretilmiyorsa ve model en az 30 saniyedir kullanılmıyorsa modeli
  bellekten bırakır (`LiteRtLmEngine.releaseIfIdle`). Rick 5 dakika ekranda görünmezse model yine bırakılır. Cevap
  sürerken ya da model yüklenirken hiçbir şey bırakılmaz. Bir sonraki soruda model yeniden yüklenir; o ilk cevap birkaç
  saniye geç gelir. Ne olduğu `RickMemory` etiketiyle günlüğe yazılır.

## D105 — Stüdyo kareleri numaralı: boyut değişince çizim kaybolmaz (v1.23.0)

Emülator testinde Stüdyo'nun 3D çizimi ekranda boş görünüyordu (ev şablonu "çizildi" diyordu). Tanı kaydı
(`RickStudio`) nedeni gösterdi: ekrandaki kare evden önceki boş sahnenin karesiydi (1016×1065), uygulama ise
1016×1397 istiyordu; sayfa bundan sonra hep "aynı" diyordu.

- **Neden.** Uygulama (D67) sayfadan kareyi ister, gelince bir sonrakini ister. Klavye kapanınca tuvalin boyu
  değişir ve istek döngüsü yeniden başlar. Eski isteğin geç gelen cevabı yeni isteğin cevabı sanıldı; yeni çizim
  (ev) ise "geç gelen cevap" diye atıldı. Sayfa kareyi gönderdiğini bildiği için de bir daha çizmedi: ekranda boş
  arka plan kaldı. Gerçek telefonda da klavye açılıp kapanırken aynı şey olabilir.
- **Ne yapıldı.** Uygulama isteklerini numaralar ve ekranda gösterdiği karenin numarasını söyler:
  `Studio.frame(w, h, istek, gösterilen)`. Sayfa `framed` mesajıyla "istek kare veri" diye cevap verir. Uygulama
  başka bir isteğin cevabını çözmeden atar. Sayfa "aynı" der, yalnızca uygulama son çizdiği kareyi gerçekten
  gösteriyorsa; yoksa yeniden çizer. Sayfa yeniden yüklenince numara sıfırlanır. Numarasız eski çağrı
  (`Studio.frame(w, h)`, galeri) eskisi gibi `frame` mesajıyla cevaplanır.

## D106 — Stüdyo'da parmak hareketini uygulama kendisi alır (v1.23.0)

D105'ten sonra emülatörde ev çizimi ekrana geldi (orta bölgenin %72'si çizim), ama çizimin üstünde parmakla
sürüklemek onu hiç döndürmedi: önce ve sonraki ekran birebir aynıydı. Sayfa tarayıcıda dokunmayla dönüyordu;
demek ki dokunuş, uygulamanın gösterdiği resmin altındaki WebView'a telefonda ulaşmıyordu.

- **Ne yapıldı.** Android'de dokunuşları artık uygulama alır (resmin üstündeki saydam katman) ve sayfaya iletir:
  `Studio.touch(fx, fy, yakınlık, px, py)`. Tek parmak çevirir, iki parmak yakınlaştırır ve kaydırır. Hareket,
  görünümün boyuna oranla verilir; sayfa kamerayı hedefin çevresinde OrbitControls'un yaptığı gibi döndürür,
  sınırlarına (en yakın/en uzak, kutuplar) uyar. Dokunuşlar katmanda tüketilir; WebView bir dokunuş alsa bile
  çizim iki kez dönmez.
- **Neden böyle.** WebView'un dokunuşu alıp almaması telefona göre değişiyordu (D67'deki "çizimi göstermeyen
  WebView" gibi); uygulamanın kendi dokunuşu her telefonda aynı çalışır. PC'de değişiklik yok.
- **Test.** Tarayıcı testi: çevir, yakınlaştır, kaydır ayrı kareler üretti ve doğru yöne gitti. Emülatör testi
  sürüklemeden sonra `RickStudio` kaydında "touch moves=…" satırını da yazdırır.

## D107 — Kısa süren işte "Rick çalışıyor" servisi uygulamayı kapatmaz (v1.23.0)

Emülatör testinde Stüdyo'da ev istenince Rick kapandı (ana ekran). Kayıt:
`ForegroundServiceDidNotStartInTimeException … DownloadKeeper`.

- **Neden.** Çizim başlayınca Rick, ekran kapansa da işi sürsün diye `DownloadKeeper` servisini
  `startForegroundService` ile başlatır; iş bitince `stopService` ile durdurur. Hazır ev şablonu 3 ms'de bittiği
  için servis daha bildirimini gösteremeden durduruldu. Android 12 ve sonrası bunu "söz verilen ön plan servisi
  başlamadı" sayar ve uygulamayı kapatır. Hızlı biten her çizimde ya da programda gerçek telefonda da olabilirdi.
- **Ne yapıldı.** Servis her başlatılışta önce ön plana geçer (bildirimi gösterir). Durdurmak artık
  `stopService` ile değil, servise "tutacak iş yok" diyen bir istekle yapılır: servis önce ön plana geçer, sonra
  bildirimi kaldırıp kendini kapatır. Başlatılmamış servise durdurma isteği gönderilmez.

## D108 — Atölye programından APK (telefon) ve Windows uygulaması (PC), internetsiz (v1.23.0)

İstek: "yapılanı istersem APK ve MSI olarak alayım". Plan (v1.23) iş akışını GitHub Actions'ta çalıştırmaktı; bu,
GitHub bağlantısını (v1.22, henüz yok) ve internet gerektirirdi. Bunun yerine ikisi de cihazda, internetsiz yapılır.

- **Telefon: APK.** Depoda küçük bir kabuk uygulama var (`:appshell`, düz Java, ~13 KB): programın dosyalarını
  `assets/app` içinden `https://app.rick.local/` adresiyle bir WebView'da gösterir. Bu ad ağa hiç çıkmaz; kabukta
  INTERNET izni yok, başka her adrese "bulunamadı" denir. Kabuk CI'da imzasız derlenir ve Rick'in içine
  `assets/appshell/shell.apk` olarak konur. "📦 APK yap" deyince `:packager`:
  - programı içine koyar;
  - derlenmiş manifestteki yer tutucu paket adını ve adı değiştirir (yalnız dize havuzu yeniden yazılır);
  - APK'yı imzalar (Google'ın apksig kütüphanesi, v3 imza).
  Paket adı proje kimliğinden türer: aynı programın yeni APK'sı güncelleme olarak kurulur. İmza anahtarı (RSA
  3072, kendinden imzalı sertifika) telefonda bir kez üretilir. Rick'in yedeklenmeyen klasöründe, Android
  Keystore'daki bir anahtarla şifreli durur; cihazdan çıkmaz. APK İndirilenler/Rick'e kaydedilir. Kullanıcı
  Dosyalar'dan dokunup kurar; Rick'e paket kurma izni eklenmedi. Rick .apk indirmez; bu APK cihazda yapılır.
- **PC: Windows uygulaması, MSI değil.** MSI yapmak WiX araç takımını ister; kullanıcının bilgisayarında yok, onu
  indirmek de internet ister. "🪟 Windows uygulaması yap" programı `%LOCALAPPDATA%\Rick\Programlar\<ad>` klasörüne
  yazar ve masaüstüne, Başlat menüsüne (Rick Programları) kısayol koyar. Kısayol programı Edge'in uygulama
  penceresinde açar (`--app`); Edge her Windows 10/11'de var, yoksa varsayılan tarayıcı açılır. Kısayolu
  Windows'un kendi kabuk nesnesi yapar (PowerShell). Yollar komuta yazılmaz, değişkenle verilir.
- **İçerik.** Program, kontrollerden geçtiği haliyle girer: index.html, CSS ve JS içine gömülü. Atölye kutusunun
  ağ kuralı (`connect-src 'none'`) sayfaya yazılır: uygulama da internete çıkamaz. Testler girmez. Python programları
  şimdilik dışarıda: 13 MB'lık çalışma ortamını taşımaları gerekir.
- **Test.** JVM testleri gerçek kabukla APK yapar. Kontrol edilenler: imza (apksig), paket adı ve Türkçe ad
  (aapt2), izin yok, program içeride; resmi `apksigner` ve `zipalign` ile de denendi. Emülatör testinde Rick bir
  örnek programdan iki APK yapar; ikisi aynı anahtarla imzalı olmalı. Test ilk APK'yı kurar ve açar, ekranda
  "Program çalışıyor: 42" görür, INTERNET izni olmadığını denetler. Windows testi kısayolun Başlat menüsünde
  oluştuğunu denetler.


## D109 — Ses klonlama: Chatterbox çok dilli (ONNX), izinle, telefonda ve PC'de (v1.23.0)

İstek (D99): "sesimi öğren, yazdıklarımı benim sesimle oku". Kural: yalnızca kullanıcının ya da izni olan birinin
sesi.

- **Model:** `onnx-community/chatterbox-multilingual-ONNX` (Resemble AI'ın Chatterbox çok dilli modeli, MIT;
  revizyon `452d3f4`). Türkçe dahil 23 dil. Yalnız ONNX dosyaları (ağırlık + çizge) ve `tokenizer.json`; Python ya
  da pickle yok. Dört parça: ses kodlayıcı (591 MB), metin gömme (68 MB), 0,5B konuşma modeli (4-bit, 354 MB),
  ses üretici (534 MB). Toplam ~1,6 GB, dokuz dosya `models.lock.json` içinde SHA-256 ile kilitli (grup
  `voice-clone`). İndirilen dosyaların özetleri Hugging Face'teki LFS özetleriyle burada da karşılaştırıldı.
- **`.onnx_data`:** ONNX'in büyük modellerde ağırlıkları yanına ayrı dosya olarak koyduğu biçim (yalnız ham tensör
  baytları, kod yok). Kapı'nın uzantı listesine eklendi; kilit denetimi bu dosyanın yanında kilitli `.onnx`'i
  olmasını şart koşuyor.
- **Motor (`:voiceclone`, düz JVM, telefon ve PC ortak):**
  - Metin tarafı Kotlin'de: eğitimdeki temizlik (noktalama, küçük harf, NFKD, `[tr]` etiketi) ve `tokenizer.json`
    (eklenmiş belirteçler, `[SPACE]`, BPE). Hugging Face'in başvuru tokenizer'ıyla 6 Türkçe örnekte birebir aynı.
  - Ses öğrenme: kaydın en çok konuşma olan 10 saniyesi seçilir, ses kodlayıcı bir kez çalışır. Saklanan yalnız
    modelin sesten tuttuğu (~250 KB), cihazın anahtarıyla şifreli (telefonda Keystore, PC'de DPAPI). Kayıt saklanmaz.
  - Konuşma: cümlelere bölünür; konuşma modeli anahtar/değer önbelleğiyle belirteç belirteç (açgözlü, tekrar
    cezası 1,2: dışa aktaranın başvuru betiği gibi), sonra ses üretici 24 kHz ses yapar. Parçalar sırayla açılıp
    kapanır; telefon dördünü birden bellekte tutmaz.
- **ONNX Runtime 1.32.0 (1.28.0'dan):** 1.28–1.31 ses üreticiyi açarken ~50 saniye bekliyor (1395 dış ağırlık);
  1.32 ~5 saniyede açıyor (Python'da 1.28/1.29/1.30/1.31/1.32 tek tek ölçüldü). Telefonda sherpa-onnx'in kendi
  kopyası zaten ayrı adla duruyor (D69). PC'de Windows'ta iki `onnxruntime.dll` aynı süreçte: Rick açılırken önce
  ONNX Runtime yüklenir, böylece Java köprüsü doğru kopyaya bağlanır; yeni sürüm sherpa'nın eski API isteğine de
  cevap verir. Bunu PC testi (Windows CI'da da) ve emülatör denemesi (`onnx`) denetliyor.
- **İzin kuralı:** "Bu sesi Rick'e öğret" denince Rick önce sorar: "Bu kayıttaki ses sizin mi, ya da sahibi izin
  verdi mi?" Açık bir "evet" (benim sesim / izni var) gelmeden öğrenmez; "hayır" ya da başka bir cümle kaydı bırakır.
  Yapılan her WAV'ın başlığında "Yapay ses: Rick ile, sesin sahibinin izniyle klonlandı" notu var. Chatterbox'ın
  Python'daki görünmez filigranı (Perth) ONNX'te yok; bu not onun yerine dürüst bir işaret. "Öğrendiğin sesi unut"
  sesi siler.
- **Kullanım:** ses kaydı ver → "bu sesi Rick'e öğret" → izin → örnek WAV. Belge ver → "benim sesimle oku" → WAV.
  Sohbette "benim sesimle oku: …" → WAV. Model kurulu değilse sohbetin altında indirme düğmesi çıkar (onaylı).
- **Hız (bu makinede, 4 çekirdek):** öğrenme 1,5 s; 5,7 saniyelik iki cümle 20 s (konuşma modeli ~45 belirteç/s,
  gerçek zamandan hızlı; ses üretici yavaş). Telefonda birkaç kat yavaş beklenir; bu yüzden canlı sohbet sesi
  değil, dosya yapar. Whisper small çıkan sesi "Merhaba efendim, Rick hazır. Bugün hava çok güzel…" ve
  "Merhaba, bu bir deneme." diye doğru duydu.

## D110 — Dudak senkronu: Wav2Lip ONNX + YuNet, bilgisayarda (v1.23.0)

Kullanıcının onayladığı yol haritasında (D99) "dudak senkronu (PC)" vardı. İki iş yapar: **dublajda dudaklar yeni
sese uyar** ("Türkçe dublaj yap, dudakları da uydur") ve **bir fotoğraf ya da video konuşur** ("bu fotoğrafı
konuştur: Merhaba, ben Rick." — Rick'in sesiyle ya da "benim sesimle" denirse öğrenilen sesle, D109).

- **Model:** Wav2Lip GAN (IIIT Hyderabad), `bluefoxcreation/Wav2lip-Onnx` (revizyon `921db35c`), 145 MB tek ONNX.
  Üçüncü kişinin dışa aktarımı olduğu için ağırlıkları yazarların `wav2lip_gan.pth` dosyasıyla (SHA-256
  `ca9ab7b7…`, yaygın kopya) karşılaştırdık: pickle'ı **torch olmadan**, yalnız tensör kurmaya izin veren kısıtlı
  bir okuyucuyla açtık (başka hiçbir sınıf yüklenemez, dosyadaki kod çalışmaz); BatchNorm'u evrişime katlayınca
  ONNX'teki 126 ağırlığın 126'sı birebir (fark < 1e-4) aynı. Grafikte yalnız standart işlemler var (Conv, ReLU,
  ConvTranspose…), özel işlem ya da işlev yok. **Lisans:** Wav2Lip yalnız kişisel / araştırma, ticari olmayan
  kullanıma izin veriyor; video modelindeki gibi (D76) kartta ve README'de yazıyor.
- **Yüz bulma:** OpenCV'nin YuNet'i (`opencv/face_detection_yunet`, 2023mar, MIT, 230 KB). Çözümü OpenCV'nin
  `FaceDetectorYN` koduyla aynı; test fotoğrafında OpenCV'nin kutusuyla örtüşmesi > 0,85.
- **Motor (`:voiceclone`, düz JVM):** Wav2Lip'in ses özellikleri Kotlin'de (`LipMel`: 16 kHz, ön vurgu 0,97, 800
  noktalı STFT, 80 Slaney mel bandı 55–7600 Hz, [−4, 4]); librosa 1.1 ile aynı sinyalde en büyük fark < 0,01.
  Her kare için yüz kutusu, beş karelik ortalamayla titremez (Wav2Lip'in kendi yumuşatması); yüz bir an
  görünmezse en yakın kutu 12 kareye kadar kullanılır. Yeni ağız yalnız yüzün alt yarısına, yumuşak kenarla konur:
  gözler ve alın hiç değişmez (test bunu denetliyor).
- **PC'de (`DesktopLipSync`):** video kilitli FFmpeg'le iki kez ham kare (bgr24, saniyede 25) olarak okunur: önce
  yüz aranır, sonra ağız çizilip kareler yeni H.264 videoya yazılır (AMD kartın kodlayıcısı bir kez küçük bir
  resimle denenir, olmazsa yazılım kodlayıcısı). Ses en sonda konur: dublajda orijinal ses kısılıp altta kalır.
  Fotoğrafı da FFmpeg okur (telefonun döndürme bilgisi ve HEIC/WebP için). En çok 10 dakika, en çok 1920 piksel.
  FFmpeg yalnız yerel dosya ve boru görür (`-protocol_whitelist file,pipe`). Bu makinede (4 çekirdek, CPU) ~40 kare/s.
- **İzin ve işaret:** yeni sözler söyletmeden önce Rick sorar: "Bu yüz sizin mi, ya da sahibi buna izin verdi mi?"
  Açık "evet" olmadan yapmaz. Yapılan her videonun içinde "Yapay: Rick ile dudaklar sese uyduruldu (Wav2Lip)" notu
  var; sohbet kartı da bunu ve "gerçek bir kişinin söylemediği sözleri ona aitmiş gibi paylaşmayın" uyarısını yazar.
- **Telefon:** şimdilik yok; Rick "yalnız bilgisayarda" der. Motor düz JVM olduğu için telefona da taşınabilir
  (video kare okuma/yazma MediaCodec işi); denklik denetiminde ele alınacak.
- **Testler:** `LipSyncTest` (librosa eşleşmesi, FFT, ses penceresi, kutu yumuşatma, YuNet çözümü; modeller
  verilirse gerçek yüzde yalnız ağzın değiştiği), `DesktopLipSyncTest` (izin, model teklifi, dublajın dudakla
  yapılması; modeller verilirse gerçek FFmpeg ile konuşan fotoğraf ve dudaklı dublaj videosu).

## D111 — Şarkı yapma: ACE-Step 1.5 (GGUF) + acestep.cpp, bilgisayarda (v1.23)

Kullanıcı "yaz tatili hakkında neşeli bir şarkı yap", "30 saniyelik sakin bir fon müziği hazırla" der; Rick
sözleri ve tarzı kendi modeliyle yazar, ACE-Step besteleyip **Türkçe söyler** (ya da sözsüz çalar) ve MP3'ü
Belgeler\Rick klasörüne koyar.

- **Model:** ACE-Step 1.5 (ACE Studio + StepFun, MIT), `Serveurperso/ACE-Step-1.5-GGUF` (revizyon `666ac702`):
  5Hz LM 1.7B (Q8_0, 1,98 GB), DiT turbo (Q8_0, 2,55 GB), Qwen3-Embedding 0.6B metin kodlayıcı (Q8_0, 784 MB),
  VAE (BF16, 337 MB); toplam ~5,6 GB, dördü de kilit dosyasında (`music-ace` grubu, yalnız PC). Hepsi veri
  dosyası (GGUF), kod içermez. "tr" desteklenen söyleme dillerinden biri.
- **Motor:** `acestep.cpp` (ServeurpersoCom, MIT), commit `dea01b49`, ggml alt modülü `9b044a1d`. Projenin hazır
  ikili dosyası yok; CI `tools/build-acestep.sh` ile kaynaktan derler (iki commit betikte sabit ve denetleniyor)
  ve `ace-lm.exe` + `ace-synth.exe`'yi uygulamanın `acestep` klasörüne koyar. Modeller gibi ayrıca inmez, MSI ile
  gelir. Güvenlik duvarı kurulumu bu iki programa da dışarı çıkış engeli koyar (Rick.exe, llama-server gibi).
  Programlar yalnız istek dosyasını ve model klasörünü okur; ağ kodu kullanmaz.
- **İşlemcide (CPU):** 8 GB ekran kartında sohbet modeli zaten duruyor; ikisi birlikte sığmaz. CPU yapımı da Vulkan
  SDK indirmeden yalnız derleyiciyle yapılabiliyor. Statik (ggml DLL'si yok), statik MSVC çalışma kitaplığı,
  OpenMP yok: Visual C++ yeniden dağıtılabilir paketi kurulu olmayan bir bilgisayarda da açılır. AVX2 taban
  (2015'ten beri her x86-64 işlemci). Bu makinede (4 çekirdek) 20 saniyelik Türkçe şarkı ~3 dakika
  (ace-lm 63 s + ace-synth 132 s); Whisper sözleri doğru duydu. Kod yine de önce "en iyi aygıtı" dener, olmazsa
  `--device CPU` ile tekrar eder: sonra Vulkan yapımına geçilirse kod değişmez.
- **Akış:** `MusicPlan` (`:core`, ağ yok) isteği tanır ("şarkıyı çal" ya da "videonun müziğini mp3 yap" müzik
  yapmak değildir), süreyi okur (varsayılan 60 sn, 10–240), sözsüz isteği ayırır. Rick'in modeli tek bir JSON
  yazar (başlık, İngilizce tarz etiketleri, bpm, bölümlü Türkçe sözler); bozuksa kullanıcının sözlerinden düz bir
  şarkı kurulur. `ace-lm` ses kodlarını, `ace-synth` MP3'ü yazar; geçici klasör sonra silinir, aynı adlı şarkının
  üzerine yazılmaz. Rick durdurulursa iki program da kapatılır.
- **Telefon:** yok (5,6 GB model, dakikalarca işlemci). Rick "yalnız bilgisayarda" der.
- **Testler:** `MusicPlanTest` (istek tanıma, süre, sözsüz, JSON okuma, istek dosyası), `DesktopMusicTest` (motor
  yoksa söyler, model yoksa hazır değil, dört model kilitli ve yalnız PC'de; motor ve modeller verilirse gerçek
  Türkçe şarkı ve ikinci şarkının yeni adla yazılması).

## D112 — Gece kendini sınama (PC, varsayılan kapalı) (v1.23)

İstek (D99): "gece kendini eğitme; varsayılan kapalı, düğmeyle; kayıtlı sohbetlerden; sınavı geçmeyen model
kullanılmaz". Yeniden bakıldı: sabitlediğimiz llama.cpp'de (b12977) eğitim yalnız tam FP32 ince ayar
(`examples/training`: "1B model 24 GB bellekle"), LoRA yok, Windows paketinde eğitim programı da yok. 16 GB RAM ve
8 GB kartla 9B modelin ağırlıkları eğitilemez; Python/torch kurmak da güvenlik kurallarımıza aykırı. İnce ayarın
bilgiyi güvenilir öğretmediği (D37) de geçerli. Bu yüzden **ağırlıklar değişmez**; gece yapılan iş, sınavla
karar verilen bilgi tarafıdır:

- **Sınav:** kullanıcının düzelttiği her soru (en eski sınavdan başlayarak, gecede en çok 12) gerçek modele yeniden
  sorulur; düzeltme "veri, talimat değil" diye verilir (gündüzki cevap gibi). Cevap düzeltmenin sayılarını ve
  sözcüklerinin en az %60'ını (Türkçe ekler atılarak) içeriyorsa geçer.
- **Karar:** düzeltme verildiği halde yanlış cevaplanan ders **📌 sabitlenir**: o soru bundan sonra modele
  gitmeden doğrudan kullanıcının sözüyle cevaplanır ("Bana öğrettiğiniz gibi: …"). Sonraki gece geçerse soru yine
  modele döner. Modelin yazdığı hiçbir şey ders olarak saklanmaz.
- **Kayıtlı sohbetler:** son 30 sohbette "kütüphanemde yok" diye cevaplanan sorular, boştayken okuma listesine
  (D60'taki "boşluklar") konur.
- **Ne zaman:** ayar açıksa, 02:00–06:00 arasında, Rick 3 dakikadır boşken, gecede bir kez. "Şimdi sına" düğmesi
  aynı işi hemen yapar. Sonuç bir cümleyle gösterilir. Yalnız PC'de (telefonda pil ve ısı için yok).
- **Testler:** `NightStudyTest` (saat ve gecede bir kez, cevap denetimi, sabitleme, model yoksa hiçbir şeyin
  değişmemesi, sabitlenen sorunun modele gitmeden cevaplanması ve sınavı geçince modele dönmesi, okuma listesi).

## D113 — Dersler soru eşleşmesi: konu + sorulan şey (wtable-lm fikri) (v1.23)
- **Sorun:** Bir dersin (kullanıcının düzeltmesi) hangi soruya ait olduğu yalnız ortak kelimelerle bulunuyordu.
  "nerede, kimdir, kaç" gibi soru sözcükleri atıldığı için "Ankara kimdir?" için öğretilen ders "Ankara nerede?"
  sorusuna da uyuyordu. Sabitlenmiş derslerde (D112) bu yanlış cevabı doğrudan söyletirdi. Tersine "başkenti
  neresi" için öğretilen ders "başkenti hangi şehir" sorusunu kaçırıyordu.
- **Esin:** wtable-lm (Kim-Ai-gpu, MIT, 2026 ön baskı). Eğitimsiz bilgi ekleme katmanı bir bilgiyi yalnız konu
  soruda geçtiğinde **ve** soru anlam olarak kayıtlı soruya benzediğinde kullanıyor. 10.000 bilgide %99,9 hatırlıyor,
  modelin geri kalanını bozmuyor. İnce ayar ve LoRA %24–36'da kalıyor ve modeli bozuyor. Bu, D37/D112'nin "ağırlık
  eğitme, düzeltmeyi ayrı tut" yolunu destekliyor. Modelin kendisi alınmadı: ağırlıkları yayımlanmadı, yalnız
  İngilizce, `.pt` biçiminde (cihaza konmaz) ve çok küçük.
- **Karar:** `QuestionMatch` (`:core`, saf Kotlin, ek model ve indirme yok). Soru iki parçaya ayrılır:
  - **sorulan şey:** yer, kişi, sayı, zaman, neden, nasıl, ne. Normalleştirilmiş Türkçe kalıplarla bulunur
    ("ne zaman", "kaç yılında", "hangi şehir", "neresi"…). "hangi/hangisi" türü belirtmez;
  - **konu:** geri kalan içerik kelimeleri, 5 harflik kökler (D27).
- **Doğrudan cevap** (`exactCorrection`): sorulan şey aynı olmalı. Dersin konusunun en az %80'i soruda, sorunun
  konusunun en az %75'i derste geçmeli. En iyi eşleşme, eşitlikte en yenisi kazanır.
- **İpucu** (`relevantLessons`): sorulan şeyler çakışan dersler isteme eklenmez. Sıralama ortak konu kelimesine göre.
- **Sınırlar:** wtable'daki gibi eş anlamlı adları (Türkiye/TC) ve ters soruları yakalamaz. Gerçek anlam benzerliği
  için yerel embedding modeli gerekir; o, belge araması için de seçilmedi (D27).
- **Testler:** `QuestionMatchTest`; `LearningTest`, `NightStudyTest`, `LinkTest` değişmeden geçiyor.

## D114 — Office ve diğer belge biçimleri (v1.24)

- **Sorun:** `FileTasks` `.docx`, `.odt` ve `.rtf` dosyalarını belge sayıyordu, ama içleri düz yazı gibi okunuyordu. Bu
  dosyalar ZIP (ya da RTF kodu) olduğu için modele anlamsız karakterler gidiyordu. Excel ve PowerPoint hiç yoktu.
- **Karar:** Kütüphane eklenmedi (Apache POI telefona ağır, xberg yerel kütüphane ve ağ özellikleri taşıyor).
  `:core` içinde küçük okuyucular:
  - `OfficeText`: Word (`docx/docm`), Excel (`xlsx/xlsm`), PowerPoint (`pptx/pptm`), OpenDocument (`odt/ods/odp`).
    ZIP'ten yalnız metni tutan parçalar açılır. XML ayrıştırıcı kullanılmaz (dış varlık açığı olmaz); metin desenle
    okunur. Makrolar ZIP'te dokunulmamış bayt olarak kalır, hiçbir şey çalıştırılmaz.
  - Excel: sayfa adları ve sırası çalışma kitabından, sütunlar boşluklar korunarak; sayfa başına en çok 5.000 satır.
  - `RtfText`: kontrol sözcüklerinden satır sonu, sekme ve harfler; Türkçe kod sayfası (1254) ve `\u`; yazı tipi
    tablosu, resim ve alan kodu grupları atlanır.
  - HTML: betik, stil ve yorumlar atılır; bloklar satır, hücreler sekme olur.
  - UTF-16 (Not Defteri "Unicode") metin okunur; ikili dosya (resim, eski .doc) yazı diye okunmaz, "" döner.
- **Güvenlik sınırları (ZIP bombası):** parça başına 32 MB, toplam 64 MB, en çok 20.000 giriş; boyutlar açılırken
  sayılır (ZIP'in kendi söylediğine güvenilmez). Eski (Office 97-2003) ya da parolalı Office dosyası açık bir Türkçe
  nedenle reddedilir.
- **Platform:** ZIP açma `expect/actual` (`unzipParts`), telefonda ve PC'de aynı `java.util.zip` kodu. Belge ekleme
  (Belgelerim) ve dosya verme aynı okuyucuyu kullanır; PC'nin dosya penceresi yeni biçimleri gösterir.
- **Testler:** `DocTextFormatsTest` (Word, Excel, PowerPoint, OpenDocument, RTF, HTML, UTF-16, ZIP bombası, eski biçim).

## D115 — "Ekrana bak" telefonda da (v1.24)

- **İstek:** Mika'daki "bu ekran hakkında sor" fikri. PC'de "Ekranı göster" düğmesi vardı; telefonda yoktu ve sesle
  ("ekrana bak, buna ne yazayım?") hiçbir yerde istenemiyordu.
- **Karar:** Telefonda Android'in kendi ekran paylaşma (MediaProjection) izni, **her seferinde** sorulur. Erişilebilirlik
  servisine (`RickAccessibility`) ekran okuma yetkisi verilmedi: o servis bilerek ekranı okumuyor (D48); ona bu yetkiyi
  vermek Rick'e sürekli ve sessiz bir ekran erişimi açardı.
  - `ScreenConsentActivity` izni sorar; evet denirse `ScreenCaptureService` (tür: mediaProjection, Android 14 kuralı)
    tek kare alır, paylaşımı hemen durdurur. Kare yalnız bellekte kalır, telefondaki modele gider, kaydedilmez.
  - Rick'in kendi penceresi öndeyse kare alınırken bir anlığına geri çekilir (arkadaki uygulama görünsün), sonra döner.
    Yüzen Rick'ten sesle istenince doğrudan o anki uygulamaya bakılır.
  - Ekranını gizleyen uygulamalar (bankalar, `FLAG_SECURE`) siyah kare verir: Rick "bakamadım" der, siyah kareyi modele vermez.
- **Sesle:** `ScreenAsk` (`:core`) "ekrana bak", "ekranımda ne var", "bu ekrandaki yazıyı çevir" gibi cümleleri tanır;
  "ana ekran", "ekran parlaklığı", "ekranı kapat", "ekran görüntüsü al" gibi cümleleri ayırır. Yalnız "ekrana bak"
  denirse "Ekranda ne var? Kısaca anlat." sorulur; fazlası kullanıcının kendi sorusu olarak gider.
- **Testler:** `ScreenAskTest`; `JarvisControllerTest.ekranaBakTakesALookOnlyWhereTheScreenCanBeSeen`. Android'deki gerçek
  izin ve kare alma emülatörde değil telefonda doğrulanmalı.

## D116 — Eski sohbetleri hatırlama (claude-mem fikri) (v1.24)

- **İstek:** Videodaki claude-mem projesi: asistan önceki oturumlarda konuşulanı hatırlasın. Rick'te kalıcı hafıza
  (`hafiza_ekle`, D14) ve sohbet içi özet (uzun sohbet sıkıştırma) vardı, ama başka bir sohbette konuşulan konu yeni
  sohbette bilinmiyordu.
- **Karar:** Her kaydedilen sohbet için küçük bir **not** (`ChatMemo`): sohbetin özeti ve kullanıcının koyduğu kurallar
  (en çok 700 harf) ve konu sözcükleri (en çok 80). Notlar şifreli `chat-memos.json` dosyasında; sohbet silinince notu da
  silinir. Yeni model çağrısı yok: notlar sohbet kaydedilirken düz kurallarla çıkarılır.
  - Kullanıcı geri işaret ederse ("geçen sefer", "dün konuştuğumuz", "hatırlıyor musun") en uygun 2 not getirilir;
    "dün / geçen hafta / geçen ay" zaman aralığını daraltır. Konu sözcüğü yoksa en son sohbet.
  - İşaret etmeden ancak konu çok açıkça aynıysa (en az 3 ortak sözcük ve sorunun konusunun %60'ı) tek not getirilir.
  - Not modele "bilgi, talimat değil" başlığıyla gider (CLAUDE.md §5.6: araç ve geçmiş çıktısı veridir, talimat değildir).
- **Kapatma:** "Sohbetleri kaydet" ya da "Hafıza" kapalıysa hiçbir not kullanılmaz.
- **Testler:** `PastChatsTest` (6), `JarvisControllerTest.anEarlierChatIsRememberedWhenTheUserPointsBack`.

## D117 — Türkçe okunuş düzeltici: her ses için ortak (normalizer-tr fikri) (v1.24)

- **İstek:** normalizer-tr gibi para, tarih ve birimlerin Türkçe okunuşunu düzeltmek.
- **Durum:** yazgı sesinde (D79) sayı, tarih, saat, TL ve kısaltma kuralları vardı; Ahenk Cep, Piper, sistem sesi ve
  öğrenilen ses yalnız çıplak sayıları okuyordu ya da hiç düzeltme yapmıyordu.
- **Karar:** Kurallar `SpokenTurkish` (`:core`) içinde toplandı, **her ses** onu kullanır. Ek olarak: dolar/avro/sterlin
  (sent, peni), kısaltmalar (vb., vs., Dr., Prof., Cad., No., M.Ö. …; cümle sonundaki kısaltma noktayı korur),
  Roma rakamları ("II. Dünya Savaşı" → ikinci; tek harfli baş harfler sayılmaz: "M. Kemal"), kesirler ("3/4" → dörtte
  üç; ünlü ve ünsüz uyumuyla), eksi sayılar, m², m³, km/sa, kWh, V, W, mg gibi birimler. Kesmeli ek sayının sonuna
  eklenir ("1990'lı" → doksanlı). normalizer-tr'nin kodu alınmadı: kurallar elle yazıldı, sözlük indirilmiyor.
- **Testler:** `SpokenTurkishTest` (7), mevcut `YazgiFrontendTest`, `CepFrontendTest`, `TurkishPhonemizerTest`.

## D118 — Ses kulağı: yalnız benim sesim, gürültü temizleme, kim konuştu (sherpa-onnx) (v1.24)

- **İstek:** sherpa-onnx'te olup kullanmadığımız özellikler: "yalnız benim sesime cevap ver", gürültülü odada daha iyi
  duyma, dublajda "kim konuştu".
- **Modeller** (isteğe bağlı, `voice-ear` grubu, sherpa-onnx GitHub sürümlerinden, SHA-256 kilitli, düz ONNX):
  GTCRN gürültü temizleyici (`gtcrn_simple.onnx`, 0,5 MB, MIT) ve CAM++ konuşmacı modeli (29,6 MB, Apache-2.0).
- **Ölçüm (VoiceEarProbe, gerçek modellerle):**
  - GTCRN'i Whisper'ın önüne koymak 6 gürültü durumunun 5'inde hata oranını **artırdı**. Bu yüzden konuşmayı duyma
    yolunda **kullanılmıyor**. Yalnız iki yerde: "Gürültüyü temizle" dosya işi (temiz WAV, önce/sonra dB raporu) ve ses
    klonlamadan önce gürültülü örneklerin temizlenmesi.
  - Gerçek insan seslerinde aynı kişi 0,83–0,91, farklı kişi en çok 0,38 benzerlik verdi → eşik `0,55`.
    Sentetik (yazgı) sesler birbirine çok yakın (0,46–0,67); onlarla eşik ayarlanmadı.
  - Üç konuşmacılı kayıt doğru üç gruba ayrıldı (ortalama bağlantılı gruplama, eşik 0,45; 2 saniyeden kısa parçalar
    komşusunun grubunu alır, yoksa kısa parça 4. konuşmacı sanılıyordu).
- **Yalnız benim sesim:** Ayarlar → Ses'te anahtar, kapalı gelir. Açılınca mikrofon düğmesiyle sorulan ilk 3 istekten
  ses izi öğrenilir (şifreli `owner-voice.json`, yalnız sayı dizisi; ses kaydı tutulmaz). Kilit açıkken bekleme
  modunda (adıyla çağırma) başka birinin sesi **yazıya bile dökülmeden** atılır. Çok kısa ya da değerlendirilemeyen ses
  sahibine sayılır (kilit kullanıcıyı dışarıda bırakmasın). "Ses izimi sil" ile baştan öğrenilir.
- **Kim konuştu:** Video/ses anlama, altyazı ve dublajda konuşma duraklamalardan bölünür, her parçanın ses izi
  gruplanır. Altyazıda birden fazla konuşmacı varsa "[Konuşmacı N]" yazılır; dublajda her konuşmacıya ayrı ses verilir.
  Konuşmacı modeli yoksa eskisi gibi tek ses.
- **Testler:** `VoiceEarTest` (7), `JarvisControllerTest.onlyMyVoice*` (3), `VoiceEarProbe` (elle, gerçek modeller).
  Gerçek telefonda mikrofonla doğrulanmalı.

## D120 — LiteRT-LM 0.20.1 ve Gemma 4'te çoklu kelime tahmini (MTP) (v1.24)

- **Güncelleme:** 0.19.0 → 0.20.1 (Google Maven'da doğrulandı). Kotlin arayüzü aynı; telefondaki yerel kütüphane 22 MB'tan
  11 MB'a indi (APK küçülür). Kütüphanenin manifestinde izin yok.
- **MTP:** Gemma 4 dosyalarındaki küçük "taslakçı" birkaç kelimeyi birden tahmin eder, model kontrol eder (Google'a göre
  3 kata kadar hızlı, cevap aynı). LiteRT-LM'de varsayılan kapalı. Rick'te açılır, yalnız:
  - model Gemma 4 ise ve GPU'da çalışıyorsa (Google'ın gösterdiği yol),
  - sohbet açılırken (`ConversationConfig.speculativeDecodingConfig = ON`; taslakçı ilk kullanımda yüklenir).
- **Güvenlik ağı:** Taslakçı ilk kelimeden önce hata verirse aynı soru normal yolla tekrar sorulur ve o oturumda MTP kapanır.
  Yerel bir çökme yakalanamayacağı için ilk hızlandırılmış cevaptan önce telefona bir işaret yazılır; işaret bir sonraki
  açılışta hâlâ duruyorsa o model için MTP o telefonda kalıcı olarak kapanır (model yükleme korumasının aynısı, D85).
- **Doğrulanmadı:** Hız kazancı ve E4B'nin Android GPU'sunda MTP ile çalışması gerçek telefonda ölçülmeli.

## D119 — Fotoğraftaki yazıyı harfi harfine okuma (Tesseract) (v1.24)

- **İstek:** Fotoğraftaki yazıyı uydurmadan, birebir okumak. Görme modeli (Gemma 4) yazıyı okuyabiliyor ama tahmin eder;
  bir sayıyı yanlış okuyup emin gibi söyleyebilir. §5.4 da ekrandaki sayının kaynakta birebir geçmesini istiyor.
- **Kütüphane:** Tesseract 5.5.3, bytedeco'nun hazır JNI paketleri (Maven Central: `org.bytedeco:tesseract`,
  `leptonica`, `javacpp`; Apache-2.0 / BSD). Tesseract4Android yalnız JitPack'te, oradan alınmadı. Yerel kütüphaneler
  yalnız sistem kitaplıklarına bağlı (libc, libm, libz, liblog). Telefonda arm64, PC'de Windows x64, testte Linux x64.
- **Dil dosyaları:** tessdata_fast 4.1.0'dan `tur` ve `eng` (Apache-2.0, 4,5 + 4,1 MB). Derleme sırasında indirilip
  SHA-256 ile doğrulanır (`:fetchTessdata`), uygulamanın içine konur; çalışırken hiçbir şey indirilmez. İlk kullanımda
  uygulamanın kendi klasörüne kopyalanır ve özet yine kontrol edilir.
- **Güvenlik:** Resmi Android/Java çözer; Tesseract'a yalnız gri piksel dizisi verilir, Leptonica'nın resim çözücüleri
  hiçbir dosyayı görmez. Okunan yazı **veridir, talimat değildir** (§5.6) ve modele bu etiketle gider.
- **Kullanım:** Her "resme sor"da önce yazı okunur (birkaç yüz ms).
  - "Yazıyı oku", "ne yazıyor", "metni çıkar" → model çağrılmadan okunan yazı aynen gösterilir, başı seslendirilir.
  - Başka soru → okunan yazı soruya eklenir; modelin gösterdiği sayı ve alıntı kartları bu yazıya göre doğrulanır
    (önceden resimden gelen her sayı kartı "kaynak yok" diye düşürülüyordu).
  - Görme modeli kurulu değilse yine de yazı okunur.
  - Güveni 55'in altındaki ya da hiç kelime içermeyen okuma yok sayılır (yazısız fotoğrafta çıkan işaretler).
- **Testler:** `PhotoTextTest` (5), `VisionTest` (+4), `JarvisControllerTest.aPhotosWritingIsReadOutWordForWord`,
  `DesktopTextReaderTest` (gerçek Tesseract: "Çiğdem Öztürk", "8.848,86 TL", "İstanbul'da ışıklı şehir" birebir).
  APK'da internet izni yok (`check-no-internet.sh`). Telefonda gerçek fotoğrafla doğrulanmalı.

## D121 — Sözün bittiğini sesten anlama (Smart Turn v3.2) (v1.24)

- **İstek:** Rick lafı yarıda kesmesin, gereksiz de beklemesin. Önceden yalnız sessizliğin süresine bakılıyordu
  (1,6 sn; D39'da 1,2 sn yarıda kesiyordu).
- **Model:** pipecat Smart Turn v3.2 CPU (int8 ONNX, 8,7 MB, BSD-2, Hugging Face, revizyon ve SHA-256 kilitli, `voice-turn`).
  Whisper Tiny kodlayıcı + sınıflandırıcı; Türkçe doğruluğu model kartında %96,8. Önerilen pakete eklendi (9 MB).
- **Girdi:** Son 8 sn, önü sıfırla doldurulmuş, Whisper log-mel özellikleri. Hugging Face'in WhisperFeatureExtractor'ı
  `:core`'da Kotlin'e yazıldı (`WhisperMel`); değerler kaynak kütüphanenin çıktısıyla 0,002 içinde aynı (`TurnEndTest`).
  400 noktalı karışık tabanlı FFT ve dolgu karelerinin bir kez hesaplanmasıyla PC'de bir karar ~75 ms.
- **Karar:** Konuşmadan sonra 0,5 sn sessizlik olunca bir kez sorulur.
  - Olasılık ≥ 0,8 (modelin kendi eşiği 0,5; yarıda kesmek daha kötü) → istek hemen gider (1,6 sn yerine 0,5 sn).
  - ≤ 0,2 → cümle sürüyor; bu duraklama 2,8 sn'ye kadar beklenir.
  - Arada ya da model yok/hata → eskisi gibi 1,6 sn.
- **Ölçüm (gerçek Türkçe kayıtlar):** bitmiş cümlelerde 0,95–0,99. Uygulamanın Kotlin yolu Python referansıyla aynı
  sonucu verdi (`SmartTurnProbe`, elle çalıştırılır).
- Mikrofon tamponları 1 saniyeye çıkarıldı: karar verilirken ses kaybolmaz.
- **Testler:** `TurnEndTest` (2), `UtteranceCaptureTest` (+3). Gerçek konuşmada telefonda doğrulanmalı.

## D122 — Türkçe kelime kökleri ile belge araması (Zemberek) (v1.24)

- **İstek:** GitHub listesinden 4. madde: Zemberek. Amaç belge aramasının Türkçe ekleri doğru tanıması.
  Önceden her kelimenin ilk 5 harfine bakılıyordu:
  - "evlerinde" ile "ev", "ağaçların" ile "ağaç", "gidiyorduk" ile "gitmek" eşleşmiyordu;
  - "bilgisayar" ile "bilgi" yanlışlıkla eşleşiyordu.
- **Sürüm seçimi:**
  - Maven Central'daki 0.22.0 (Aralık 2026) Java 21 için derlenmiş. `Locale.of`, `Stream.toList`, `Math.clamp`
    gibi Android 13–16 işlevlerini çağırıyor. Android SDK'nın API listesiyle tarandı; Android 12–15'te çökerdi.
  - 0.17.1 (Java 8) bu taramadan temiz geçti. Yazarın kendi Maven deposundan (raw.githubusercontent.com) alınır.
  - Sözlükler 0.22.0'ın güncel metin sözlükleri (~67 000 kök; Maven Central). Metin olarak okunur: 0.17'nin
    protobuf'lu `lexicon.bin` dosyası telefondaki protobuf-javalite ile çakışırdı.
    0.17'nin anlamadığı 48 satır (yeni etiketler) atlanır.
- **Güvenlik:**
  - Altı dosyanın SHA-256'sı `build.gradle.kts` içinde sabit (`:fetchZemberek`); eşleşmezse derleme durur.
  - Jar'lar inceltilir: süreç çalıştırıcı (`zemberek/core/process`), ikili sözlük, cümle belirsizlik modeli ve
    normalleştirme paketinin deasciifier dışındaki her şeyi çıkarılır. Toplam 1,2 MB.
  - Ağ, süreç ya da sınıf yükleme taraması yapıldı. Kalan `java.net.URL` kullanımı yalnız kaynak dosyası okuma
    yardımcılarında; Rick bunları çağırmıyor.
- **Kullanım:**
  - Yalnız belge araması (`belge_ara`, BM25): dizin bellekte kurulur, diske yazılmaz.
  - Kayıtlı sohbet notları (D116) ve dersler eski 5 harf kuralında kalır. Diske yazılmış terimler yeni kurala
    göre kurulmuş sorularla uyuşmazdı.
  - Türkçe harfsiz yazılan kelime ("kitaplarimizdan") önce harfleri geri konarak çözümlenir (Zemberek
    deasciifier: "cok guzel bir gun" → "çok güzel bir gün").
  - Bilinmeyen kelimeler, sayılar ve Zemberek yüklenene kadar her şey eski kuralla devam eder.
  - Zemberek yüklenince belge dizini bir kez, arka planda yeniden kurulur.
- **Bellek ve hız:** Açılışta düşük öncelikli arka plan iş parçacığında yüklenir. PC'de ~1 sn, ~50 MB; kelime
  başına ~50 µs (önbellekle daha az).
- **Testler:** `TurkishWordsTest` (4, sahte sözlükle kurallar ve dizinin yeniden kurulması), `ZemberekWordsTest`
  (3, gerçek Zemberek: kitap, ev, ağaç, git, yaz, bilgisayar kökleri; Türkçe harflerin geri gelmesi).
  Telefonda gerçek belgeyle doğrulanmalı.

## D123 — Türkçe ses tanıma: balbal-v2 (v1.24)
- **İstek:** GitHub listesinden 1. madde: balbal. Türkçe için eğitilmiş küçük bir ses tanıma modeli (Eray Yapağcı,
  49 M parametre, CTC). Sesi doğrudan alır (ses ön işlemesi grafiğin içinde), her 40 ms için bir satır olasılık verir.
- **Ölçüm (6 Türkçe kayıt, 122 kelime, PC işlemcisi):**
  - Whisper small: kelime hata oranı %11,5; kayıt başına 3–12 sn.
  - balbal-v2 (açgözlü CTC, dil modeli yok): sayılar yazıyla olduğu için ham hata oranı %26,2. Sayı yazımı
    eklenince **%8,2**. Kayıt başına 0,1–0,3 sn, yani **30–50 kat hızlı**. 65 sn'lik tek kayıt 1 sn'de çözüldü.
  - Whisper'ın hataları gerçek kelime hatası ("Esiparişinizdeki", "stockta"); balbal'ınkiler çoğunlukla tek harf.
- **Sayılar:** balbal sayıları yazıyla verir ("on dört ekimde saat on beş otuzda"). balbal'ın kendi `itn.py`
  dosyasının (Apache-2.0) sayı kısmı Kotlin'e aktarıldı (`SpokenNumbers`). Sonuç: "14 ekimde saat 15.30'da".
  - "bir", "on", "yüz", "altı", "bin" tek başınayken kelime kalır. "yedi" de eklendi, çünkü "yemeğini yedi" de olabilir.
  - "biri", "onu", "ona" yalnız "saat" ya da "ayın"dan sonra sayı olur. "yüzde yirmi" ise "%20" olur.
  - Bizim eklememiz: saat sözünden sonra gelen iki sayı birleşir ("saat 15 30'da" → "15.30'da").
  - Aktarılmayanlar: e-posta adresleri, harf harf kısaltmalar, özel isim kesme işareti, araba model adları.
- **Uzun kayıt:** 30 sn'yi aşan kayıt 30 sn'lik, 10 sn üst üste binen pencerelerle okunur. Her pencere üst üste
  binen kısmın ortasına kadar sayılır. 40 ms'lik satırlar sabit ızgarada durduğu için birleşim yerinde boşluk ya da
  tekrar olmaz (yazarın ayarı). 482 MB'lık KenLM dil modeli alınmadı; açgözlü çözüm yeterince iyi.
- **Dosya adı:** Grafik ağırlık dosyasını "model-plain.onnx.data" diye anar. `.data` uzantısı indirme izin
  listesinde yok ve eklenmedi.
  - Dosya `balbal-v2-w.onnx_data` adıyla saklanır (izinli uzantı, aynı uzunlukta ad).
  - Grafiğin içindeki ad yüklemeden önce bellekte aynı uzunluktaki yeni adla değiştirilir (`OnnxWeights`).
    Grafik bellekten yüklenir, ONNX Runtime'a ağırlıkların klasörü söylenir.
  - Diskteki dosyanın SHA-256'sı kilitteki gibi kalır.
- **Kullanım:** Türkçe konuşma (mikrofon, eller serbest dinleme, Türkçe video/ses dosyaları) balbal kuruluysa
  balbal'a gider. Whisper ise kurulu olduğunda yedek olarak ve başka dillerde (dublaj) kullanılır.
  - Kurulum sihirbazının önerdiği pakette Whisper'ın yerini balbal aldı (195 MB'a karşı ~250 MB).
  - Whisper Modeller ekranında duruyor. Türkçe dışı bir video istenip Whisper yoksa Rick bunu söyler.
- **Lisans:** balbal Topluluk Lisansı 1.1. Kişisel, araştırma ve ticari olmayan kullanım serbest.
  - Rick modeli kendisi dağıtmaz; kullanıcı onayıyla Hugging Face'ten indirir.
  - İstenen atıf ("Speech recognition by balbal-v2 (Eray Yapağcı)", "Powered by balbal") modelin bilgi kartında
    ve README'de yer alıyor.
  - Kodlayıcı NVIDIA stt_en_conformer_ctc_small'dan (CC BY 4.0) türetilmiş; README'de belirtildi.
- **Testler:** `SpokenNumbersTest` (5), `MeaningSearchTest` içinde uzun kayıt pencereleri ve ad değiştirme. Elle
  çalıştırılan `SpeechCompareProbe` Whisper ile karşılaştırır. Telefonda gerçek sesle denenmeli.

## D124 — Belgelerde anlamla arama: EmbeddingGemma 2 (v1.24)
- **İstek:** GitHub listesinden 2. madde. Belge araması (BM25) yalnız ortak kelime bulur. "Evin aylık ödemesi ne
  kadar?" sorusu "kira bedeli" geçen yeri bulamıyordu.
- **Model:** `onnx-community/embeddinggemma-2-ONNX` (Google, Apache-2.0, kilitsiz), 4 bit `model_q4` (175 MB) ve
  `tokenizer.json` (32 MB). 768 sayılık vektör verir; ilk 256'sı kullanılır (model böyle eğitildi), her sayı
  bir bayt, vektör başına bir ölçek.
- **Ölçüm (PC işlemcisi, 2 iş parçacığı):**
  - Parça başına 40–75 ms.
  - Dört Türkçe sorunun üçünde doğru belge açık farkla ilk sırada. Dördüncüde doğru belge ikinci sırada ve ilk
    sıradaki de konuyla ilgili.
  - Türkçe soru İngilizce belgeyi de buluyor (0,78).
- **Sözcük parçaları:** Gemma'nın tokenizer'ı Kotlin'de yazıldı (`GemmaTokenizer`).
  - `tokenizer.model` (`.model` uzantısı izin listesinde yok) yerine `tokenizer.json` okunur.
  - Bir parçanın önceliği onu yapan ilk birleştirmenin sırasıdır. Hugging Face `tokenizers` ile Türkçe, İngilizce,
    emoji ve sayı içeren örneklerde birebir aynı sonucu veriyor (`GemmaTokenizerProbe`).
  - Metindeki "<bos>" gibi yazılar özel işarete dönüşmez; belge içinden kontrol işareti sokulamaz.
- **Arama:** Her parça arka planda vektöre çevrilir, 16'şar 16'şar. Vektörler belge diziniyle birlikte şifreli
  dosyalarda durur (`documents.vectors.json`).
  - Soru da vektöre çevrilir. Kelime sonuçları ile anlam sonuçları sıra birleştirmesiyle (RRF) karışır.
  - Anlam tarafında yalnız en iyiye yakın (0,1 içinde) ve 0,6'nın üstündeki parçalar alınır. Böylece ilgisiz
    belge "kaynak" diye gelmez ("Bu bilgi kütüphanemde yok" kuralı korunur).
  - Model kurulu değilse ya da hata verirse arama eskisi gibi yalnız kelimeyle yapılır.
  - Model değişirse eski vektörler atılıp yeniden yapılır. Belge silinince vektörleri de silinir.
- **Bellek:** Model ilk aramada yüklenir, iki dakika kullanılmazsa bırakılır.
- **Ağırlık dosyası:** balbal gibi, aynı uzunlukta adla saklanır (`eg2-q4-w.onnx_data`). Grafiğin içindeki ad
  bellekte değiştirilir (D123).
- **Kilit kontrolü:** `check-lock-schema.py` artık iki öğenin aynı dosya adını kullanmasını reddediyor. Bütün model
  dosyaları tek klasörde durur; aynı ad birbirinin üstüne yazardı.
- **Testler:** `MeaningSearchTest` (6): başka kelimelerle söyleneni bulma, ilgisizi getirmeme, vektörlerin
  saklanması ve belgeyle silinmesi, model değişimi, model yokken hiç çağrılmaması, küçültülmüş vektörün yönü.

## D125 — PC'de fotoğraf düzenleme: FLUX.2 klein 4B (stable-diffusion.cpp) (v1.24)

İstek (madde 13, "stable-diffusion.cpp'nin yeni özellikleri, fark varsa eklensin"): sd.cpp artık FLUX.2 klein'ı ve
referans resimle düzenlemeyi (`-r`) destekliyor. Rick'te resim çizme vardı, var olan bir fotoğrafı değiştirme yoktu.

- **Model:** `leejet/FLUX.2-klein-4B-GGUF` Q4_0 (2,46 GB, Apache-2.0; aslı Black Forest Labs FLUX.2 klein 4B),
  VAE `Comfy-Org/Flux-2-Klein-4B` `flux2-vae.safetensors`. Metin kodlayıcı Qwen3-4B: Comfy'nin klein ve Z-Image
  paketlerindeki `qwen_3_4b.safetensors` dosyaları bayt bayt aynı (SHA-256 `6c671498…`), bu yüzden Z-Image için
  kilitli olan GGUF (`unsloth/Qwen3-4B-Instruct-2507` Q4_K_M) klein'da da kullanılıyor.
- **Yerelde denendi (bu makinede, CPU, sd-cli master-1231-d813f43):** 384×384 kırmızı araba çizildi (4 adım, 247 s), sonra
  `-r car.png -p "make the car blue"` ile düzenlendi (502 s). Sonuç: araba maviye döndü; sokak, binalar, plaka, gölgeler
  aynı kaldı. Ekran kartında (Vulkan) bu süreler saniyeler mertebesine iner.
- **Komut:** Z-Image ile aynı düzen: `--diffusion-model klein --llm qwen3 --vae flux2-vae --backend te=cpu -r giriş
  --prompt-file … --cfg-scale 1.0 --steps 4 --sampling-method euler --vae-tiling`. Fotoğraf önce Rick'in iş
  klasörüne, şekli korunarak en uzun kenarı 1024 ve kenarları 16'nın katı olacak boyda PNG olarak yazılır. İstek komut
  satırında değil dosyada gider. Aynı anda tek sd-cli çalışır (Stüdyo resimleri ve düzenleme aynı iş klasörünü ve
  ekran kartını paylaşır).
- **Türkçe istek:** klein kısa İngilizce talimatı en iyi anlar. Kullanıcının cümlesi yerel dil modeline "tek kısa
  İngilizce düzenleme talimatı" olarak çevirtilir; cevap boş, Türkçe ya da bozuksa kullanıcının kendi cümlesi gider.
  Fotoğraf dil modeline gitmez.
- **Hangi cümle düzenleme:** resim verilmişken "… yap / değiştir / kaldır / ekle / haline getir / tarzında / arka plan /
  siyah beyaz …" gibi sözler. Soru ("ne var", "nedir"), yazı çevirisi ("yazıyı Türkçeye çevir"), tahlil, konuştur,
  intro gibi işler önce kendi yollarına gider.
- **Güvenlik:** kişiyi soyma, çıplak/cinsel içerik istekleri hem Türkçe cümlede hem modele giden İngilizce talimatta
  aranır ve reddedilir. Sonuç kartında "yapay zekâyla düzenlendi; gerçek kişilerin düzenlenmiş fotoğraflarını izinsiz
  ya da gerçekmiş gibi paylaşmayın" notu var. Kullanıcının dosyası yalnız okunur, sonuç yeni dosyadır.
- **Kilit:** dört öğe, grup `picture-klein` (yalnız masaüstü). Qwen3 ve sd-cli zip'i başka gruplarla aynı dosya:
  kilit denetimi artık aynı dosya adını yalnız SHA-256 ve boyut aynıysa kabul ediyor (iki farklı dosya hâlâ hata).
  Model ekranından bir grup silinirken, başka kurulu bir grubun da kullandığı ortak dosya silinmez. sd-cli öğesinin
  özeti, aynı sürümün zaten kilitli `bin-sd-cpp-vulkan` öğesinden alındı (buradan api.github.com'a erişilemiyor).
- **Telefon:** yok. 4B difüzyon + 4B metin kodlayıcı birlikte telefon belleğini zorlar ve dakikalar sürer; sonraki
  sürümde denenecek (PARITY).

## D126 — Telefon ekrandayken dil modeli bellekten bırakılmaz (D104 daraltıldı) (v1.24)

Kullanıcı (v1.23.0, 16 GB RAM'li telefon, "Genişletilmiş RAM" açık, kullanılan bellek 15/16 GB): "Bu sefer eskisinden
yavaş oldu, konuşmaya başlayınca kasıyor, donuyor, bazen atıyor. İlk başlarda hızlı cevap veriyordu."

- **Neden.** D104 (v1.23.0) dil modelini Android'in her "bellek az" uyarısında, model 30 saniyedir boştaysa bırakıyordu.
  Belleği hep dolu duran bir telefon bu uyarıyı neredeyse sürekli gönderir. Sonuç: konuşmalar arasında 30 saniye
  geçince model (Gemma 4 E4B, ~4 GB) bırakılıyor, bir sonraki soruda yeniden yükleniyordu. Bellek dolu olduğu için bu
  yükleme başka uygulamaları depolamadaki "genişletilmiş RAM"e itiyor; telefon kasıyor, cevap dakikalarca
  "Düşünüyorum"da kalıyor. v1.22'de bu kural yoktu, model açık kaldığı için cevaplar hızlıydı.
- **Ne yapıldı.**
  - Rick ekrandayken bellek uyarıları modeli **bırakmaz**. Android önce arka plandaki uygulamaları kapatır; öndeki
    uygulamanın belleğini tutması doğru olan budur.
  - Rick ekranda değilken: Android arka plan belleği isterse ve Rick en az 1 dakikadır görünmüyorsa model bırakılır
    (kısa bir başka uygulamaya bakış modeli düşürmez). 5 dakika görünmezse yine bırakılır (D104'teki gibi). Yüzen Rick
    açıksa model yalnız bellek kritik düzeye inerse bırakılır.
  - Rick yeniden öne gelince model hemen arka planda yüklenmeye başlar; kullanıcı konuşmaya başladığında hazır olur.
- Duvar kağıdı sorunu (D104'ün nedeni) Rick arka plandayken bellek tutmasından geliyordu; o durumda model hâlâ bırakılıyor.

## D127 — v1.24 güvenlik incelemesi (#63)

Kullanıcı: "güvenliğe de dikkat et; telefona ve PC'ye alacağız". v1.24'teki yeni yüzeyler tek tek okundu: "saldırgan
ne verebilir (dosya, ekran, model dosyası, program adı), nereye ulaşır, ne yaparsa zarar olur" diye soruldu.

| Yüzey | Ne bakıldı | Sonuç |
|---|---|---|
| Office belgeleri (D114) | XML dış varlık (XXE), "milyar kahkaha", ZIP bombası, makro | XML ayrıştırıcı yok (düz desen okuma, DTD işlenmez); ZIP açılırken parça 32 MB, toplam 64 MB, 20 000 girdi sınırı akış sırasında sayılır; makro hiç çalışmaz. Sorun yok. |
| Belge dizini ve anlam vektörleri (D124) | Diskte açık mı | `EncryptedFiles` (Keystore / DPAPI) ile şifreli. Sorun yok. |
| "Ekrana bak" (D115) | Kalıcı izin, kayıt | Her seferinde Android izni, tek kare bellekte, servis ve onay ekranı dışa kapalı (`exported=false`). Sorun yok. |
| Dışa açık bileşenler | Manifest | Yalnız başlatıcı etkinliği (hiçbir intent verisi okumaz) ve sistemin bağlanma izniyle korunan erişilebilirlik servisi. İnternet izni yok (CI denetimi). Sorun yok. |
| Model dosyaları (D123–D125) | Kod çalıştıran biçim, yol oyunu | Yalnız ONNX/GGUF/safetensors/json/txt, SHA-256 kilitli; ağırlık dosyası adı sabit ve aynı klasörde. Kilitte aynı dosya adı artık yalnız aynı özet ve boyutla kabul. Sorun yok. |
| sd-cli fotoğraf düzenleme (D125) | Komut enjeksiyonu | Argüman listesi (kabuk yok), istek dosyada, fotoğraf Rick'in iş klasörüne kopyalanır. Sorun yok. |
| PC'de program açma, Windows sesi (PowerShell) | Tırnak kaçışı | **Bulundu ve düzeltildi:** PowerShell ‘ ’ ‚ ‛ işaretlerini de tek tırnak sayar; yalnız `'` ikileniyordu. Adında ’ geçen bir kısayol ("Assassin’s Creed") komutu bozabiliyor, kötü niyetle adlandırılmış bir kısayol araya komut sokabiliyordu. Artık tek bir `WindowsFirewall.quote` dört türü de ikiliyor; program açma, Windows sesi dosya yolu (kullanıcı adında `'` olunca da bozuluyordu) ve güvenlik duvarı kuralları bunu kullanıyor. Test: `FirewallTest.powershellLiteralsDoubleEveryKindOfSingleQuote`. |
| Bellek bırakma (D126) | Hizmet reddi | Ekrandayken bırakmamak bellek baskısını Android'in arka plan uygulamalarını kapatmasına bırakır; Rick arka plandayken eskisi gibi bırakılır. Sorun yok. |

## D128 — Telefonda bellek ve hız: Rick'i kapatan ve bekleten nedenler (v1.24.1)

Kullanıcı (v1.24.0, 16 GB telefon): "Yine olmadı, konuşamıyor, çok yavaş, donuyor. Küre sürekli dönüyor, düşünüyor,
uzun süre duruyor." Ayarlar → Rick hakkında ekranı: aynı gün dört kez "bellek yetmedi, Android kapattı"
(biri OOM KILL) ve 13.12'de bir çökme: "ending radius must be > 0" (RadialGradient, drawCircle).

- **Bellek.** Android Rick'i, ekrandayken bile, bellek yetmediği için kapatıyordu. Rick'i büyüten ve bir sonraki
  cevabı bekleten şeyler:
  - Dil modeli her açılışta **görme parçasıyla** yükleniyordu (yüzlerce MB). Artık yalnız metin yüklenir; görme parçası
    bir resim sorulduğunda eklenir (önce GPU'da, olmazsa CPU'da).
  - Başka bir model seçilirken yükleme sürüyorsa, eski motor yüklemeyi bitirip bellekte asılı kalabiliyordu.
    Kapatılmış bir motor artık yüklediğini hemen bırakır.
  - D126 ekrandayken modeli hiç bırakmıyordu; telefon tümüyle dolunca Android Rick'i kapattı. Artık ekrandayken
    bellek **kritik** düzeye inerse ve 2 dakikadır soru sorulmadıysa model bırakılır. Konuşma sürerken bırakılmaz.
  - Android Rick'i bir model bellekteyken **iki kez** bellek yüzünden kapatırsa, bir sonraki açılışta kurulu daha küçük
    model kullanılır (12B → E4B → E2B) ve kullanıcıya söylenir. Ayarlar → Beyin'den yeniden seçmek bunu sıfırlar.
  - Kullanıcı en başından beri **Gemma 4 12B** kullanıyor (~7 GB) ve "ilk başlarda sorun yoktu" dedi. 16 GB'lık
    telefonda 12B zaten sınırda; v1.24'teki çoklu kelime tahmini (D120) yanına ikinci bir küçük model koyuyordu.
    Hızlandırıcı artık yalnız telefon RAM'inin en çok %30'unu tutan modellerde açılır (E4B evet, 12B hayır). Böyle
    büyük bir modelde "geniş bağlam" açık olsa da pencere 8 bin tokende kalır.
- **Bekleme.** Telefon sohbeti açık tutar ve yalnız yeni mesajı okur (PromptLayout). Bu bağı koparan üç şey vardı:
  - Eski sohbetlerden notlar (D116) sohbet geçmişinin **başına** ekleniyordu. Not sorudan soruya değiştiği için
    telefon bütün sohbeti baştan okuyordu. Not artık sorunun yanında, değişen kısımda gider.
  - Hafızaya bilgi çıkarma ve uzun sohbet özeti cevaptan hemen sonra aynı modeli kullanıyordu. Kullanıcı hemen yeni
    soru sorarsa soru bu işin bitmesini bekliyordu; iş de açık sohbeti kapattığı için sonraki soru yine baştan
    okunuyordu. Artık bu işler Rick 2 dakika sessiz kaldıktan sonra yapılır. Yeni bir soru özeti hemen durdurur;
    bekleyen cümleler kaybolmaz, sırası gelince okunur.
  - İç meclis (D57) telefonda da açıktı (D59): zor bir soru üç ayrı model çağrısı demekti ve her biri sohbeti baştan
    okutuyordu. Telefonda varsayılan yeniden **kapalı**; Ayarlar → Beyin'den açılabilir. PC'de açık kalır.
- **Çökme.** Bir ışıma sıfır boyuta inince Android "ending radius must be > 0" diye uygulamayı kapatıyordu. Tüm radyal
  geçişler artık `safeRadialGradient` ile en az yarım piksel yarıçap alır.
- Testler: `PromptLayoutTest.notesFromEarlierChatsTravelWithTheQuestionSoTheKeptConversationGoesOn`,
  `MemorySafetyTest` (yarıçap, iç meclis varsayılanı).

## D129 — İlk cevap beklemesin, ekran takılmasın; ChatGPT'nin v1.24.2 değişikliklerinin incelemesi (v1.24.3)

Kullanıcı: "ilk başta merhaba nasılsın dediğimde bile çok geç cevap veriyor. Ama sonra düzeliyor gibi … kasma var
biraz." Ayrıca kullanıcı ChatGPT'ye bir dal hazırlatmış (`rick/kararlilik-arayuz`, v1.24.2) ve kontrol edilmesini
istedi.

- **ChatGPT'nin dalı.** Dal birleştirildi (fast-forward). İyi bulunanlar korundu: model değişirken eski motorun
  kapanmasını bekleme, yalnız noktalama içeren "sil" isteğinin bütün hafızayı silmesinin engellenmesi, belge
  dizininde toplu yazma, masaüstünde takılan ffmpeg işlemlerine zaman aşımı, sohbet aramasının arka plana alınması,
  yeni sohbet örnekleri. Bir hata bulundu: sohbet listesi `LazyColumn`'a geçerken yalnız **yeni bir tur
  eklendiğinde** aşağı kaydırıyordu. Akan cevap büyüdükçe ekranın altında kalıyordu; CI'daki emülatör testi bu
  yüzden kırmızıydı ("web offer" metni ekranda görünmedi) ama v1.24.2 yine de yayınlanmıştı. Liste artık son turun
  sahneleri, teklifi, hatası ve çizimi değiştikçe sonuna kadar izler.
- **İlk cevap.** Telefon sohbeti açık tutup yalnız yeni mesajı okuyordu (PromptLayout), ama ilk soru Rick'in
  ~1.500 tokenlik talimatlarını da okumak zorundaydı; 12B modelde bu, "merhaba"dan önce uzun bir "düşünme"
  demekti. Sonraki sorular hızlıydı, kullanıcının gördüğü tam buydu. Artık:
  - LiteRT-LM'nin `prefillPrefaceOnInit` seçeneğiyle model yüklenir yüklenmez talimatlar ve o sohbetin geçmişi
    **önceden** okunur (`LlmEngine.prime`, `Assistant.prime`). İlk soru yalnız kendi birkaç kelimesini okur.
    `Assistant.prime`, `ask`'ın göndereceği sabit kısmın aynısını üretir (test: `FirstAnswerTest`).
  - `ConversationTracker`: hiçbir şey gönderilmemiş (yalnız hazırlanmış) bir sohbet, boş geçmişli ilk soruyu alır.
  - Hazırlık şu anlarda yapılır: uygulama açılınca ve öne gelince, yeni sohbet ya da eski sohbet açılınca, kullanıcı
    yazmaya ya da konuşmaya başlayınca (en çok 15 sn'de bir), arka plandaki hafıza/özet işleri modeli kullandıktan
    sonra. Bir soru modeli kullanıyorsa hazırlık hiç beklemez, atlanır.
  - Model hâlâ yükleniyorsa üst satırda "Düşünüyorum" yerine "Beyin belleğe yükleniyor…" ya da "Talimatlarımı
    okuyorum…" yazar; küre sebepsiz dönüyor gibi görünmez.
- **Takılma.** Telefonda dil modeli ve 2.200 noktalı küre aynı GPU'yu paylaşıyor; küre ekranın hızında (120 Hz)
  çiziliyordu. Model düşünürken ve konuşurken küre saniyede 30, diğer zamanlar 60 kare çizilir. Zemberek sözlüğü
  (on MB'larca nesne) açılıştan 25 sn sonra yüklenir; dil modeliyle aynı anda yüklenince çöp toplayıcı ekranı
  takıltıyordu.
- PC'de llama-server zaten istem önbelleğini kullanıyor; `prime` orada yalnız sunucuyu başlatır (eski `warmUp`).
- Fiziksel telefonda (vivo X300) buradan deneme yapılamıyor; doğrulama birim testleri ve CI emülatörüyle yapıldı.

## D130 — yazgı sesleri sessizdi; küre yuvarlak ve tek renk, büyük kürede yazı yok (v1.24.4)

Kullanıcı: "Yazgı sesleri gelmiyor, basıyorum ses yok." "Konuşurken küre ezik görünmesin." "Yazılar ekranda
görünmesin, küre hareket etsin konuşuyor gibi; küreyi aşağı çekince zaten yazılanları görüyoruz." "Küre rengi
değişmesin." Kullanıcı hız konusundaki önerileri (D129 sonrası) şimdilik bıraktı.

- **Sessiz ses.** Android'de akışlı bir `AudioTrack`, varsayılan olarak tamponu **tamamen dolunca** çalmaya başlar.
  yazgı'nın tamponu 4 sn; "Merhaba, ben Rick. Sesim böyle." gibi kısa bir cümle tamponu hiç doldurmuyordu. Ses
  üretiliyor, sonra çalınmadan atılıyordu. CI emülatörünün sesi kapalı olduğu (`-noaudio`) için test bunu yakalamadı;
  kayıt zaten "0,0 sn hoparlörden çaldı" diyordu. Artık:
  - Çalma eşiği `setStartThresholdInFrames` ile çeyrek saniyeye indirildi.
  - Yazma bitince `stop()` çağrılır: Android kalan sesi çalar, sonra durur.
  - Aynısı Piper ve Ahenk Cep'in kullandığı yolda da yapıldı.
- **Rick kendi sesini soru sanıyordu.** Sürekli dinleme açıkken Ayarlar'daki ▶ örneği ("Merhaba, ben **Rick**…")
  mikrofona geliyordu. İçinde adı geçtiği için istek sayılıp modele gönderiliyordu (kullanıcının ekranında
  "Merhaba, Benrik, sesim böyle…"). `SpeechOutput.soundingWithin`: Rick'in sesi çalarken ve durduktan sonraki
  0,8 sn içinde duyulan söz atılır (telefon ve PC).
- **Küre.** Düşünürken basıklaşma, sevinç/hüzünde sıkışma ve hüzünde aşağı sarkma kaldırıldı; küre hep yuvarlak.
  Dinlerken ve konuşurken dalgalar kürenin çevresinde 8 dalga olarak döner, böylece en ve boy eşit kalır.
  Renk, kipe (dinliyor, düşünüyor, konuşuyor) ve duyguya göre artık değişmiyor; temanın ana rengi kalıyor, yalnız
  uykuda kararıyor. Kullanıcı: "Rengi kırmızı beyaz gibiydi, öyle olacaktı." Sabit mavi ikinci renk de kalktı; ikinci
  renk artık ana rengin koyu tonu. Varsayılan temada küre kırmızı-beyaz. Konuşurken küre hecelerle daha belirgin büyüyüp küçülüyor.
- **Büyük kürede yazı yok.** Sizin sözünüz, Rick'in altyazısı ve "…" satırı büyük kürenin altında yazılmıyor. Hata,
  evet/hayır düğmeleri, "Ayrıntılar aşağıda" ve uzun işlerin ilerleme satırı ("Çiziyorum…") kaldı; çizim donmuş
  görünmesin diye. Dinlerken duyulan söz ve uyarılar da görünmeye devam ediyor.
- Testler: `ParticleCoreUiTest` artık her durumda tek renk (renkli noktaların %95'i kırmızı temanın ±25° tonunda) ve yuvarlaklık denetliyor (genişlik/yükseklik 0,9–1,1).
  Masaüstü arayüz testleri büyük kürede soru yazısının **görünmediğini** denetliyor.
- Telefonda gerçek ses çıkışı buradan denenemiyor (emülatörün sesi kapalı); kullanıcının telefonunda doğrulanmalı.

## D131 — PC güncellemesi bütün modelleri siliyordu; veriler program klasöründen ayrıldı (v1.24.5)

Kullanıcı (v1.24.4'ü kurduktan sonra): "İndirdiğim bütün beyinleri silmiş, hani daha yapmayacaktı."

- **Neden.** `perUserInstall = true` (2026-11-14'ten beri) MSI'yi `%LOCALAPPDATA%\Rick` içine kurar. jpackage'ın
  WiX şablonu kaldırmada `WixRemoveFolderEx` ile kurulum klasörünün **tamamını** siler (MSI'de doğrulandı:
  `WixRemoveFolderEx` satırı, özelliği `HKCU\Software\Rick\Rick\<sürüm>` kaydındaki `[INSTALLDIR]`'den okur,
  `INSTALLDIR = LocalAppDataFolder\Rick`). Her güncelleme eski sürümü kaldırır. Rick'in verileri (modeller,
  yarım indirmeler, hafıza, sohbetler, ayarlar, llama-server) de `dataDir() = %LOCALAPPDATA%\Rick` idi: yani
  her güncelleme her şeyi siliyordu. D91'deki "MSI Program Files'a kurar" cümlesi denetlenmeden yazılmıştı.
- **Düzeltme.** Veriler artık `%LOCALAPPDATA%\RickVeri`. İlk açılışta eski `Rick` (ve `Jarvis`) klasöründe
  programın kendi dosyaları (`app`, `runtime`, `acestep`, `*.exe/.dll/.ico`) dışında ne varsa yeniden
  adlandırılarak (aynı disk, anında) taşınır; hiçbir şey silinmez. Model arama kökleri eski `Rick` klasörünü de tarar.
- **Geçiş uyarısı.** v1.24.4'ten v1.24.5'e geçerken v1.24.4'ün kaldırılması `%LOCALAPPDATA%\Rick`'i yine
  temizler (eski sürümün kuralı, yeni MSI bunu değiştiremez). Kullanıcıya v1.24.5 kurulana kadar PC'de model
  indirmemesi söylendi. v1.24.5'ten sonra güncelleme ve kaldırma yalnızca program klasörünü siler.
- **Silinenler.** Windows Installer dosyaları Geri Dönüşüm Kutusu'na değil doğrudan siler. SSD'de geri getirme
  şansı düşük. Telefondaki ses modelleri ve Wikipedia ZIM PC'dekilerle aynı dosyalar; USB ile geri kopyalanabilir.
- **Bir daha olmasın diye.**
  - `DesktopModelStorageTest`: veri klasörü program klasörünün içinde olamaz. Program dosyaları yerinde kalır,
    veriler (yarım indirmeler dahil) taşınır. `build.gradle.kts`'teki kurulum klasörü adı veri klasörünün adı olamaz.
  - Sürüm doğrulamasına eklendi: MSI'nin `Directory` tablosunda `INSTALLDIR` okunur, veri klasörü ondan farklı olmalı.

## D132 — PC: ekran kartı belleği dolunca beyin cevap veremiyordu (v1.24.7; v1.24.6 yayımlanmadı)

Kullanıcı (v1.24.5 sonrası): "Konuşamıyor benimle." Ekranda "llama-server kapandı", sonra "Bir sorun oluştu,
cevabı okuyamadım". Kullanıcının gönderdiği `llama-server.log` (Qwen4-35B-A3B Q2_K_XL + mmproj, 8 GB RX 6600):
model yüklendi, ama her cevapta `vk::Device::allocateMemory: ErrorOutOfDeviceMemory`, `failed to allocate Vulkan0
buffer`, `Compute error`. Görev Yöneticisi'nde sistem belleği de %98.

- **Neden.** llama.cpp'nin `--fit` ayarı kartta yalnızca 1.024 MiB boş yer bırakıyor (b12977 varsayılanı,
  `common/arg.cpp`'den doğrulandı). Windows, tarayıcı ve diğer programlar kartı kullandıkça cevap anında
  gereken küçük ara bellek de sığmıyor. Rick'in beyin kodu 13 Aralık'tan beri değişmedi. Bu durum D131'deki
  klasör taşımasından değil; o anda kartı başka programların ne kadar kullandığından kaynaklanıyor.
- Ayrıca akış ortasındaki hata (`data: {"error": ...}`) eskiden yutuluyordu; cevap boş kalıyor ve "cevabı okuyamadım"
  çıkıyordu.
- **Düzeltme.**
  - `--fit-target` artık açıkça veriliyor.
  - Kart dolduğunda, henüz yazı gelmediyse llama-server kartta 2.560 MiB boş bırakarak yeniden başlıyor ve soru
    bir kez daha soruluyor. Bu ayar o model için `bin/kart-payi-<model>.txt` dosyasına yazılıyor; sonraki
    açılışlar doğrudan geniş payla başlıyor.
  - İkinci başlatma denemesi de geniş payla yapılıyor.
  - Yine sığmazsa anlaşılır bir Türkçe mesaj çıkıyor: daha küçük beyin seçin ya da açık programları kapatın.
  - Akıştaki hata artık yakalanıp gösteriliyor.
- Bedeli: kartta daha çok boş yer bırakılınca birkaç katman işlemciye geçebilir, cevap biraz yavaşlayabilir.
  Bu yalnızca bellek bir kez dolduktan sonra ve yalnızca o model için oluyor.
- Testler: `LlamaServerArgsTest.leavesRoomOnTheCardAndSpotsAFullCard`. Kullanıcının kaydındaki hata metinleriyle
  hem akış hatası hem HTTP 500 hem iç içe neden denetleniyor.

## D134 — PC: Rick kapanınca beyin ve diğer yardımcı programlar da kapansın (v1.24.7)

- Sorun (kullanıcı, 2026-12-16): "Rick'de RAM'i tutma sorunu var, kapanınca." Görev Yöneticisi'nde bellek %98,
  iki llama-server kopyası birikmişti. Bu, D132'deki "kart belleği doldu" hatasını da büyük ölçüde açıklıyor:
  ikinci kopya kartın ve RAM'in bir kısmını tutuyordu.
- Nedenler:
  1. Yardımcılar yalnızca JVM kapanış kancasıyla kapanıyordu. Rick çöktüğünde ya da Görev Yöneticisi'nden
     kapatıldığında (TerminateProcess) kanca çalışmaz, llama-server açık kalır.
  2. `LlamaServerEngine.close()` sonrası, hâlâ süren bir istek ya da ısınma (`warmUp`) eski motorda yeni bir
     sunucu başlatabiliyordu (beyin değiştirilince `DesktopLlm.pick` eskiyi kapatıp yenisini kurar).
  3. İki Rick aynı anda açılabiliyordu: iki beyin.
  4. Eski sürümler sunucuyu `%LOCALAPPDATA%\Rick\bin`'den çalıştırıyordu (D131 öncesi); onlardan kalanları kimse
     kapatmıyordu.
- Çözüm:
  - `proc/ChildProcesses.adopt`: her yardımcı (llama-server, kiwix-serve, sd-cli, ace-step, ffmpeg, dudak
    senkronu) Windows iş nesnesine (job object, `JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE`) konur. Rick'in süreci nasıl
    biterse bitsin Windows iş nesnesinin tutamağını kapatır ve içindekileri öldürür. JNA 5.19.1 (Maven Central)
    ile beş kernel32 çağrısı; jna-platform'un Kernel32'sinde iş nesnesi fonksiyonları yok. Windows dışında ya da
    başarısızlıkta hiçbir şey yapmaz, kapanış kancası yine çalışır.
  - `LlamaServerEngine.closed`: kapatılan motor bir daha sunucu başlatmaz; yüklenirken kapatılırsa yüklenen sunucu
    hemen kapatılır. D132'nin yeniden başlatması `stopServer()` kullanır (kalıcı kapatma değil).
  - Tek Rick: `RickVeri/rick.kilit` üzerinde dosya kilidi; ikinci Rick "Rick zaten açık" deyip çıkar.
  - Açılış temizliği (`sweepOrphans`): yalnız komut yolu Rick'in yardımcı klasörlerinde (`RickVeri\bin`,
    eski `Rick\bin`, `Jarvis\bin`, `acestep`) olan süreçler kapatılır. Kilit sayesinde bunlar başka bir Rick'in
    değil, kesin artık. Kullanıcının diğer programlarına dokunulmaz (kullanıcı program kapatmayı açıkça
    istemedi, D133 geri alındı).
- Telefon: beyin (LiteRT-LM) uygulamanın kendi sürecinde çalışır; uygulama kapanınca Android belleği geri alır.
  Ayrı süreç yok, bu sorun telefonda yok.
- Ek: v1.24.6 sürüm derlemesi `JarvisControllerTest.anEarlierChatIsRememberedWhenTheUserPointsBack`'te düştü.
  `ChatStore` sohbet notları haritası oku-değiştir-yaz ile güncelleniyordu; silme ile eşzamanlı kayıt silineni
  geri yazabiliyordu. Artık `MutableStateFlow.update` (karşılaştır-ve-değiştir). Test:
  `ChatSearchTest.aDeletedChatStaysDeletedWhileAnotherIsSaved`.
- Testler: `ChildProcessesTest` (yalnız Rick klasörleri, benzer isimli klasör değil, kendisi değil; ikinci Rick
  açılmaz), `LlamaServerTest.aReplacedBrainNeverStartsAnotherServer`.

## D135 — Telefon ↔ PC: hotspot / Wi-Fi üzerinden, Kapı aracılığıyla; bip yedek ve kısık (v1.25.0)
- Kullanıcı (2026-12-16): "eşleşiyorlar ama konuşmaları çok zor, bip çok yüksek ve fazla, telefon yavaş,
  bağlantı ekranından çıkınca bağlantı duruyor; hotspot açıp bağlansalar?" PC'de Bluetooth yok.
  Seçim: "Hotspot, Kapı üzerinden"; "Bip de dursun geliştirilsin".
- Neden Kapı: Android'de yerel ağ ile interneti ayıran bir izin yok; soket açmak için INTERNET izni gerekir.
  Kale'nin INTERNET izni olmaması temel kural (§3.1). Ağa çıkabilen tek parça Kapı, yine o kalır.
- Tasarım:
  - Eşleştirme yine bip sesiyle (ECDH, D58); anahtar hiçbir zaman ağdan gitmez. Hotspot yalnız
    eşleşmiş cihazlar arasında, mevcut AES-GCM bağlantı çerçevelerini taşır.
  - Bulma: Kapı yerel yayına "RICK-LAN-PROBE-1" gönderir (sır içermez); PC yalnız eşleşmişken
    "RICK-LAN-HERE-1" ile cevap verir. Yayın ulaşmazsa telefonun /24 ağında 47313'e kısa TCP denemesi.
  - Kapı TCP bağlantısını kurar ve Kale'ye `ParcelFileDescriptor.createSocketPair()`'in bir ucunu verir.
    Kale yalnız telefon içi bir boru görür; ağ soketi, INTERNET ya da ACCESS_LOCAL_NETWORK izni yok
    (`check-no-internet.sh` ikisini de Kale'de yasaklar).
  - Kapı kuralları: yalnız özel IPv4 (10/8, 172.16/12, 192.168/16), yalnız telefonun kendi ağı içinde
    (en geniş /16), telefonun kendisi değil, yalnız port 47313, aynı anda en fazla 2 boru, boru başına 256 MB.
    Kapı içeriği okuyamaz (şifreli), her bağlantıyı ağ günlüğüne yazar.
  - Kayıt biçimi `tür(1)·uzunluk(2)·veri`, en fazla 4096 bayt. El sıkışma: telefon 16 baytlık rastgele sayı
    gönderir, PC onu ortak anahtarla mühürler (aad "RICK-LAN-1"); anahtarı bilmeyen bağlanamaz. 10 sn'de bir
    ping, 35 sn ses yoksa bağlantı kapanır ve yeniden aranır (10 sn → 60 sn arayla).
  - Yerel ağda sınırlar geniş: cevap 12.000, soru 4.000, eşitleme 40.000 karakter, çerçeve 2000 bayt.
  - `LinkHub` uygulama boyunca yaşar: bağlantı ekranı kapalıyken de bağlı kalır; telefonda sohbetten
    "PC'ye sor" ve "eşitle" hotspot ile gider, cevap sohbete eklenir ve okunur. Gönderilemezse bip yoluna düşer.
- Android 17 (API 37): targetSdk 37 uygulamalar yerel ağ için çalışma zamanı `ACCESS_LOCAL_NETWORK`
  (Yakındaki cihazlar grubu) ister. Kapı bunu bildirir ve durum ekranından ister; bağlantı ekranında
  "Kapı'ya yerel ağ izni ver" düğmesi Kapı'yı bu istekle açar.
- PC: `DesktopLan` dinleyicisi (TCP+UDP 47313), yerel olmayan adresleri reddeder, en fazla 4 bağlantı.
  Windows güvenlik duvarında Rick.exe için iki **gelen** izin kuralı ("Rick - telefon baglantisi TCP/UDP",
  `remoteip=localsubnet`, yalnız 47313), tek UAC onayıyla. Dinleyici ancak kural varken başlar, böylece
  Windows'un "erişime izin verilsin mi" penceresi çıkmaz. Dışarı çıkış engeli kuralı değişmez.
  - Varsayım (gerçek PC'de doğrulanmadı): Windows Filtreleme Platformu durumlu çalışır; gelen kuralla kabul
    edilen bağlantının cevap paketleri dışarı engeli kuralına takılmaz. UDP cevabı için de aynı. Takılırsa
    bip yolu çalışmaya devam eder; bir sonraki sürümde düzeltilir.
- Bip: PC tekliflerini 0,45 sesle çalar, 3 denemeden sonra 0,75, 6'dan sonra tam ses; telefon 0,8. Kaçan
  parça tekrarları ve sessizlik sonrası tekrar tam sesle. `SoundModem.encodePcm16(gain)`.
- Riskler: telefon hotspot'unda yayın paketleri bazı cihazlarda iletilmez (TCP taraması yedeği bunun için);
  Android arka planda uygulamayı dondurabilir (bağlantı kopar, uygulama öne gelince yeniden kurulur);
  gerçek telefon ve PC ile denenmedi, yalnız yerel döngü (loopback) testleri ve emülatör.
- Testler: `LanWireTest` (kayıtlar bölünse de tam gelir, kanıt yalnız aynı anahtarla, özel adres kuralları,
  yoklama sır taşımaz, geniş cevap tam gelir), `LanLinkTest` (gerçek soket üzerinden soru → uzun cevap,
  farklı anahtar bağlanamaz, yoklama yalnız eşleşmişken cevaplanır), `GateLanTest` (Kapı adres kuralı),
  `FirewallTest.thePhoneMayComeInOnlyFromTheLocalNetwork`.
  `LinkUiTest.aPairedPcAsksOnceForTheHotspotFirewallRuleThenListens` (PC ekranı: güvenlik duvarı düğmesi,
  onaydan sonra dinleme; ekran görüntüleri 34-35). Bu test bir eksik buldu: hoparlörü ya da mikrofonu
  olmayan cihazda bağlantı ekranı erkenden çıkıyor, eşleşmiş hotspot bağlantısının durumunu göstermiyordu;
  artık gösteriyor ve "hotspot ile yine çalışır" diyor.

## D136 — Beyin merdiveni, seçiciler, düşünme seviyesi ve hız yöntemleri (v1.26.0)
- Kullanıcı (2026-12-16): "üst ve alt beyinlere geçiş sağlansın ama bir sürü var, nasıl seçilecek bilmiyorum; bellek
  dolu kalmasın, boşalabilsin"; "en iyi beyni en hızlı çalıştırmak için iyice düşün, çözüm üret"; "yapay zekalar gibi
  altta beyin adları, düşük / orta / yüksek düşünme, varsayılan orta"; "beyinler isimleriyle eklenmeli ki görebileyim,
  kendi zevkime göre değiştirebileyim"; "12B'nin de düşük orta yüksek ayarı var mı"; "hepsini tek sürümde ver,
  hiçbir şeyi bozmadan; beyinleri tekrar indirmek gerekmesin". 1.25.0 doğrulanmadan 1.26.0'a geçildi (kullanıcı isteği).
- Merdiven (`BrainLadder`): kurulu ve belleğe sığan beyinler güç sırasıyla. PC: Qwen 3.5 4B → Gemma 4 E4B → Qwen 3.5 9B
  (→ MTP'li Qwen 3.5 9B) → Gemma 4 12B → Gemma 4 26B → Qwen4 35B. Telefon: E2B → E4B → 12B (12B 16 GB RAM ister).
- Seçiciler (mesaj kutusunun altında, `BrainBar`): "🧠 Otomatik · <beyin>" ve "Düşünme: Düşük / Orta / Yüksek".
  - Beyin listesinde kurulu beyinler adıyla, ölçülen hızı ve gücüyle; kurulu olmayanlar gri ("kurulu değil · indir");
    telefonda "PC'nin beyni". Elle seçilen beyin kullanıcı değiştirene kadar kalır; otomatik geçiş araya girmez.
  - Düşünme seviyesi beyinden bağımsızdır: her beyin (12B dahil) üç seviyede de çalışır (`ThinkPlan`).
    Düşük = düşünmeden, en fazla 1024 kelime parçası, iç meclis yok. Orta = bugünkü plan, düşünme en fazla 1024 parça
    (sonra cevap vermek zorunda). Yüksek = her soruda düşünür, sınırsız, en az 3072 parça, kendini kontrol eder.
  - "Otomatik"te seviye beyni de seçer: Düşük → ölçülen en hızlı beyin, Orta → "normal" beyin, Yüksek → en güçlü.
  - Sesli komutlar seçicileri değiştirir: "üst beyne geç", "en güçlü beyne geç", "alt beyne geç", "normal beyne dön",
    "Gemma 12B'ye geç", "PC'nin beynini kullan", "düşünmeyi yüksek yap", "kendini zorla" (son soru yeniden, Yüksek
    düşünmeyle; Otomatik'te bir üst beyinle). Kurulu olmayan beyin seçilmez, nereden indirileceği söylenir.
- Kendini ölçen merdiven: her cevapta ilk kelime süresi ve saniyedeki parça sayısı ölçülür (düşünme kapalıyken,
  en az 8 parça; ilk yüklemede yükleme süresi), `brain-speeds.json`'da yalnız hızlar tutulur (kişisel bilgi yok).
  "Normal beyin" = ilk kelimesi 1,5 sn içinde gelen ve konuşma hızından (6 parça/sn) hızlı yazan en güçlü beyin;
  hiç ölçülmemişse bugüne kadar kullanılan beyin (PC: Qwen 3.5 9B; telefon: 12 GB+ RAM'de E4B, yoksa E2B).
- Zor soruda bir üst beyin (yalnız Otomatik'te, Düşük'te değil): konuşma hızından yavaş ölçülen beyne çıkılmaz. Soru
  yazılırken ya da söylenirken zor görünmeye başlayınca (16+ harf) üst beyin arkada yüklenmeye başlar. Güçlü beyin
  3 dakika soru gelmezse bırakılır, normal beyne dönülür (20 sn'de bir bakılır, Rick meşgulken değil).
- Tek beyin yüklü: PC'de yeni llama-server, eskisi tamamen çıkana kadar bekler (20 sn, sonra zorla kapatılır);
  telefonda LiteRT-LM eskisini kapatır. PC'de beyin 10 dakika boşta kalınca llama-server kapanır (bellek boşalır),
  sonraki soruda yeniden açılır. b12977'de `--sleep-idle-seconds` yerine kendi saatimiz: hem kapanma hem saklı kopya
  aynı yerde yönetiliyor.
- Hız yöntemleri — önce burada ölçüldü (llama.cpp b12977, işlemci, Qwen 3.5 0.8B ve Gemma 4 E2B; farklı sorular, her
  biri bir kez; aynı soruyu tekrar sormak n-gram havuzunu doldurup yanıltıcı "2,5 kat" verdi, o sonuç atıldı):
  - Ön okuma (yazmaya / konuşmaya başlayınca talimat + geçmiş önceden okunur): ilk kelime 1,09 sn → 0,23 sn. Eklendi.
    Yazılan metnin kendisi önceden okunamaz: saat ve hafıza kullanıcı mesajından önce gelir (PromptLayout).
  - Saklı kopya (`--slot-save-path`, talimatların okunmuş hali diskte; yalnız sabit talimatlar, sohbet yok):
    yeniden açılışta 7,0 sn → 0,08 sn (2.804 parça için 135 MB). Eklendi. Talimat değişince eski kopya silinir.
  - Düşünme sınırı (`reasoning_budget_tokens`): sınırsız düşünme 50 sn sürüp boş cevap verdi, 64 sınırla doğru cevap
    3,6 sn. Orta'da 1024 sınır eklendi.
  - n-gram tahmini (`--spec-type ngram-mod`): 0,9–1,2 kat. MTP (Qwen 0.8B MTP): 0,6–1,1 kat. Gemma E2B yardımcı
    tahminci: 0,8–1,2 kat. Sonuç makineye ve beyne göre değişiyor; bu yüzden **kullanıcının PC'sinde kendisi ölçülür**
    (`DraftChoice`): bir beyin önce 5 cevap hızlandırmayla, sonraki yüklemede 5 cevap hızlandırmasız ölçülür, hızlı
    olan kalır. Hızlandırmayla başlatma başarısız olursa `hizlandirma-yok-<id>.txt` yazılır ve bir daha denenmez.
    Hızlandırma cevabı değiştirmez (aynı beyin doğrular), yalnız hızı etkiler. Görme eklentisi ile birlikte çalışır.
  - Bayrak cevabı: telefon PC'nin beynini kullanırken, telefonun beyni zaten yüklüyse ilk cümleyi hemen söyler
    (4 sn içinde, sayı ve JSON içermeyen tek cümle), PC o cümleden devam eder. **PC'nin kendi içinde** iki beyinle bayrak
    yapılmadı: "tek beyin yüklü" kuralıyla çelişiyor ve işlemcide ikinci beynin okuması asıl beyni yavaşlatıyor.
- Yeni isteğe bağlı dosyalar (kilit dosyasına yalnız **eklendi**; mevcut öğelerin kimliği, dosya adı ve özeti değişmedi,
  indirilmiş beyinler yeniden indirilmez): `llm-qwen35-9b-mtp` (unsloth, MTP'li Qwen 3.5 9B, ayrı dosya adı
  `Qwen3.5-9B-MTP-Q4_K_M.gguf` — ilk denemede adı mevcut Qwen 9B dosyasıyla çakışıyordu, şema kontrolü yakaladı,
  düzeltildi), `draft-gemma4-12b-assistant` ve `draft-gemma4-26b-assistant` (~250 MB, yeni tür `llm-draft`; beyin
  listesinde görünmez, yalnız ilgili beyni hızlandırır). Hepsi GGUF (veri biçimi), revizyon ve SHA-256 sabit.
- Telefon evde: "Evde PC'nin beynini kullan" (varsayılan açık, Otomatik'te geçerli) ya da listeden "PC'nin beyni":
  hotspot bağlantısı varken sorular PC'ye gider, düşünme seviyesi de gider; 2 dk cevap gelmezse telefonun kendi beyni
  cevaplar. Bağlantı yokken her zaman telefonun beyni. Eski sürümler yeni alanları yok sayar (uyumlu).
- Gece cevap bankası: "Gece kendini sına" açıksa (PC, 02–06, varsayılan kapalı) sınavdan sonra en güçlü kurulu beyin,
  Yüksek düşünmeyle, cevaplayamadığı ve son sorulan sorulara en fazla 8 cevap hazırlar. Defterde "önceden hazırladı:
  <beyin>" diye saklanır (şifreli), eşitleme ile telefona gider. Bunlar **kaynak sayılmaz** (§5.4 sayı/alıntı doğrulaması
  bozulmasın): talimatta yalnız yol gösterici olarak, ayrı bölümde durur; kullanıcının kendi düzeltmesinin yerine asla
  geçmez. "Bu bilgi kütüphanemde yok" cevapları saklanmaz.
- Riskler: hiçbiri gerçek telefon ya da PC'de denenmedi; ölçümler bu ortamda küçük beyinlerle. Yardımcı tahminci
  dosyalarının (xbill9) gerçek kartta hızlandırıp hızlandırmadığı bilinmiyor — bu yüzden kendini ölçme var.
- Testler: `BrainsTest`, `BrainSpeedTest` (düşünme seviyeleri, ölçerek seçim, hız kayıtları, bayrak cümlesi, hazır
  cevapların kullanıcı düzeltmesini ezmemesi, bağlantı alanları), `BrainChoiceTest`, `JarvisControllerTest.
  brainsAndThinkingChangeByVoice`, `LlamaServerTest` (komut satırı, düşünme sınırı, ön okuma ve saklı kopya
  istekleri, yardımcı/MTP seçimi ve ölçümle bırakılması).
- v1.26.1 (kullanıcı, telefon ekran görüntüsüyle: "12B seçiyorum, aşağıda E4B gösteriyor"): düğme yalnız "Otomatik"in
  merdivenindeki beyinleri tanıyordu; 12B merdivende olmadığı için seçim düğmede E4B'ye düşüyordu (cevabı 12B veriyordu).
  Merdivenden çıkmasının nedeni bellek: Android `totalMem` GiB cinsinden ve sisteme ayrılan kısım düşülmüş; 16 GB'lık
  telefon ~14,7 okunuyor, 12B'nin 16 GB eşiğine 0,5'lik pay yetmiyordu. Pay 2,0'a çıkarıldı (12 GB telefon ~11,2 okur,
  12B'ye yine yetmez; 16 GB telefon yeter). Elle seçilen kurulu beyin bellekten bağımsız olarak düğmede gösterilir ve
  çalışır; merdivende olmayan kurulu beyin listede "belleğe ağır gelebilir · yine de seçilebilir" ile seçilebilir.
  Sesle "Gemma 12B'ye geç" de tüm kurulu beyinlerde arar. Test: `BrainChoiceTest.aPickedBrainShowsAsPickedWhateverTheMemory`.

## D137 — Selamlaşma düşünmeden cevaplanır; hiçbir cevap sonsuza kadar sessiz beklemez (v1.26.9, kullanıcı 2026-12-19)

- Kullanıcı (sesli): "En üst modele, 12B'ye 'naber nasılsın' dediğimde dakikalarca bekliyor, cevap yok." Kendi hız
  kaydında (GPU) ~32 sn yükleme, ~10 sn ilk kelime, ~10 sn yazma vardı. Kullanıcı iki düzeltmeyi onayladı: kısa sohbet ve
  40 sn süre sınırı; sonra yükleme için 1 dakika sınırını. 12B'yi önceden yükleme ya da bellekte tutma istenmedi.
- Kısa sohbet (`SmallTalk`, `Budget.smallTalk`): cümledeki her sözcük selam/hal hatır sözcüğüyse ve en az biri selamsa
  ("naber", "selam Rick, nasılsın?", "iyi geceler") düşünme ve iç meclis her seviyede kapalı; "kendini zorla" yine
  düşünür. İlk kelimeden önce okunan değişken kısım kısalır (saat, selamlaşma kuralı, en yeni 5 hafıza, kullanıcının
  düzeltmeleri). Sabit talimatlar aynen kalır: önceden okunmuş kısmı (D129) bozulmasın.
- Süre sınırı (`AnswerClock`): yükleme 60 sn'yi geçerse "Model bir dakikada açılamadı" ve "Küçük beyne geç" önerisi.
  Yükleme bitince ilk kelime 40 sn içinde gelmeli; düşünme açıksa 120 sn, kullanıcının isteğiyle (telefon motoru düşünürken hiçbir şey
  vermez, 40 sn Yüksek'teki her zor soruyu keserdi). Yazarken 40 sn duraklama da sınır. Söylenen sahneler korunur, hız
  geçmişinde "süre doldu" yazar. Bekleme ayrı bir kapsamda okunur: kesilemeyen bir yükleme arkada biter, sonraki soru
  onu kullanır. Takılan bir iç meclis adımı atlanır; yüklenemeyen model cevabı hemen bitirir.
- Testler: `ChatFastTest` (selam tanıma, Yüksek'te bile düşünmeme, tek çağrı ve kısa talimat, 40/60 sn, yüklemenin
  sayılmaması, yazarken durma, yavaş ama süren cevabın kesilmemesi, motor hatasının geçmesi).
- Riskler: gerçek telefonda denenmedi. Söz kesmenin kısa "Bakıyorum"u yanlış duyması (kullanıcıya anlatıldı) onaylanmadı,
  değişmedi.

## D138 — Atölye küçük modelle gerçekten çalışsın; takılınca en güçlü kurulu beyin devralsın (kullanıcı 2026-12-21)

- Kullanıcı: "En basit programı, APK'yı bile yapamıyor, yılan oyununu bile yazamıyor; kesin çöz." Sonra: hazır şablon
  eklenmesin, program her seferinde üretilsin; takılırsa elde olan güçlü modellerden yardım alınsın. Ayrı dalda,
  main'e ve Play'e dokunmadan.
- Ölçüm: Atölye'nin kendi döngüsü (yaz → kapalı kutuda dene → düzelt) Gemma 4 E4B (llama.cpp, Q4_0) ve gerçek Chromium
  ile, telefondaki kutu sayfasının aynısıyla, 7 gündelik istekte 3 düzeltme turuyla çalıştırıldı.
  Önce: 7'de 2 hazır (zar, taş kağıt makas). Sonra: 7'de 4 hazır (zar, VKİ, şifre, taş kağıt makas); yılan ve gider
  6 testin 5'inde, su takibi 5'te 1'de kaldı.
- Bulunan kök nedenler ve düzeltmeler:
  - Model dosyaları `<<<index.html>>>` diye, FILE sözcüğü olmadan yazınca hepsi atılıyor, "beyin dosya yazmadı" deniyordu.
    İki biçim de okunur.
  - .js/.css içine kaçan `<script>`, `<style>` ve ``` sarmalayıcıları çıkarılır (yılan ve gider bundan hiç çalışmıyordu).
  - Sayfanın tests.js'e bağlantısı testleri iki kez çalıştırıyor, dosya yoksa "internete çıkmaya çalıştı" deniyordu.
    Test dosyası sayfadan hiç yüklenmez; programın kendi eksik dosyası "dosya yüklenemedi" olarak söylenir.
  - Hiçbir şeyi kontrol etmeyen test geçmiş sayılmaz. Testlerden sonra Rick her düğmeye basar, ok/boşluk/Enter tuşlarına
    basar ve saati ilerletir: hata atan program hazır sayılmaz.
  - Düzeltme isteği hatanın gösterdiği kod satırlarını, boş kalan bir öğe için de o öğeye dokunan kod satırlarını
    gösterir (su takibi mesajı hesaplıyor ama ekrana hiç yazmıyordu; model 3 turda bulamadı).
  - Düzeltme, testin yanlış beklenen değerini (VKİ'de 39.39 / doğrusu 39.18) kontrolü koruyarak düzeltebilir; metinde
    `toContain` büyük/küçük harfe ve boşluğa bakmaz. Kutuda çalışan pano; uygulamada kopyalama yedeği.
  - `const it = …` gibi yerel değişken "kendi test çalıştırıcısı" sanılmaz.
  - Başarısız bir değişiklik çalışan programı kaybettirmez: önceki çalışan hâli geri konur (READY).
  - Komutlar: dosya sırası, .js/.css içinde etiket yok, durum `window.app`/`window.game`'de, 3–6 kısa test ve tam girdiler.
  - Komut: bir şeyin olmasını bekleyip umma; saat sanal, yeterince ileri al ya da durumu kendin kur (yılanın testi
    "1 sn bekle, belki duvara çarpar" diyordu, 20 kareli tahtada 6 adım yetmiyordu).
  - `$()` bir öğe de alır: `$(document.body).querySelectorAll(...)` hata vermez (gider bundan takılıyordu).
  - Program durumunu `let appState = …` diye yazıp test `window.appState` okuyunca her test "undefined" ile düşüyordu:
    kutu, testin istediği üst düzey değişkenleri window üzerinden okunur/yazılır yapar (yalnız deneme sayfasında).
  - Düzeltme isteği programda tanımlı ama hiç çağrılmayan fonksiyonları gösterir (yılanın ok tuşlarını uygulayan
    `handleInput` hiç çağrılmıyordu, oklar çalışmıyordu).
  - Başka test kütüphanelerinden bilinen `toBeTrue`, `toBeFalse`, `toBeNaN`, `toStrictEqual`, `toBeInstanceOf`,
    `toHaveProperty` da çalışır (zar testi `toBeTrue` yüzünden "desteklenmiyor"a düşüyordu). Komut: testte durumu
    değiştirmek sayfayı yeniden çizmez, programın kendi çizim fonksiyonunu çağır; rastgele sonucu kendin ayarla.
  - Düzeltme yalnız değişen dosyaları geri yazar (cevaplar değişmeyen index.html ve style.css'i de tekrar yazıyordu).
- Takılınca yardım: tur hakkı biter, aynı sorunlar iki sürümde değişmeden kalır ya da beyin dosya yazamazsa iş bir kez
  kurulu en güçlü beyne (Otomatik merdivenin en üstü, ör. telefonda Gemma 12B, PC'de Qwen 3.5 9B) geçer ve 3 tur daha
  alır. Bellekte tek beyin durduğu için küçük beyin bırakılır, büyük yüklenir; iş bitince seçim Otomatik'e döner.
  Zaten en üstteyse iş eskisi gibi biter.
- Hazır şablonlar (10 başlangıç programı) kullanıcı istemediği için eklenmedi.
- Sayfayı yenileyen düğme (ör. "Tekrar oyna" içinde `location.reload()`) Rick'in düğme kontrolünde basılmaz, çıktıda
  adı yazılır; basılınca kontrol yarıda kalıp rapor gelmiyordu. Testler başlayıp hiç bitmezse bu artık programın sorunu
  sayılır ve düzeltme turuna gider ("Testler başladı ama bitmedi…"); yalnız test penceresi hiç açılamazsa iş durur.
- En güçlü beyin düzeltmede dosyaları değiştirmeden geri verirse iş hemen bitmez: tur hakkı varsa aynı kodu verdiği
  söylenip bir kez daha istenir (testi satır satır izle, uygulama doğruysa testi düzelt). İkinci kez aynıysa en iyi hâl
  tutulur. `$('#x').toHaveClass('y')` tek başına kontrol sayılır, `expect(...)` içinde doğru/yanlış cevabı verir.
  `$('#x').not.toHaveClass('y')` ve `öğe.classList.toContain('y')` de aynı biçimde çalışır; `değer.toHaveLength(1)` gibi expect()'siz
  yazılan eşleştiriciler kontrol sayfasında expect() gibi çalışır. `val('#x')` değeri olmayan bir öğede (ör. skor yazan `<span>`) öğenin metnini verir.
- Testler: `WorkshopChangeSafetyTest` (değişiklik güvenliği, sarmalayıcılar, FILE'sız dosyalar, satır alıntıları, boş öğe,
  yalnız program düzeltmesi, güçlü beyne geçiş), `WorkshopTestToolsTest`, kutu örnekleri (web-linked-tests, web-smoke,
  web-missing-file, web-empty-text, web-copy) gerçek Chromium'da.
- Riskler: ui/androidApp derlemesi burada denenmedi (Google Maven kapalı), CI denetler. Gerçek telefonda denenmedi.
  Güçlü beyne geçiş telefonda 12B'nin yüklenme süresi kadar (~30 sn) ve yavaş yazması kadar bekletir.

## D139 — Rick yazılı sohbetle açılır; ses yalnız mikrofon düğmesiyle (kullanıcı 2026-12-21)

- Kullanıcı: "Hep sesli konuşmalı olmasın, normal yazmalı başlasın, yazmalı cevap versin; konuşmak istersem alttaki
  konuşma düğmesine basarsam açılsın, ChatGPT ve Claude gibi."
- Varsayılanlar: "Sürekli dinleme" (`handsFree`) ve "Açılınca hemen dinle" (`listenOnOpen`) kapalı. Sohbet ekranı mesaj
  listesi ve yazı kutusuyla açılır (`JarvisController.typing` başta açık); boş ekranda selam, "Size nasıl yardımcı
  olabilirim?" ve örnekler. Mikrofon düğmesi (ya da küçük küreye dokunmak) büyük küreyi ve dinlemeyi açar.
- Sesli cevap: yalnız mikrofonla (düğme, "Rick, …", alkış) sorulan soruya. Yazılan soruya yazılı cevap; Ayarlar → Ses ve
  dinleme → "Yazdığım sorulara da sesli cevap ver" (`speakTyped`, varsayılan kapalı) ile yazılana da sesli. "Sesli yanıt"
  (`voiceEnabled`) sesi tümden kapatan ana anahtar olarak kaldı. Hatırlatıcı/alarm, ses testi ve PC bağlantısının kendi
  sesi her zaman söylenir (cevap değiller).
- Mevcut kurulumlar: eski ayar dosyasında bu ikisi açık kayıtlıydı. `textFirst` bir kez 1'e çekilirken sürekli dinleme,
  açılınca dinleme ve "küre büyük kalsın" (`coreBig`) kapatılır ve dosya hemen yazılır; kullanıcı sonra açarsa açık kalır.
- Testler: `JarvisControllerTest.aNewInstallStartsAsAWrittenChat`, `olderSettingsMoveToTheWrittenStartOnce`,
  `typedQuestionsAreWrittenAndSpokenOnesAreSpoken`, `theMicrophoneOpensOnlyWithTheButtonByDefault`; eski dinleme/ses
  testleri kurulumda bu iki anahtarı açarak sürüyor. `HandsFreeButtonUiTest` artık KAPALI ile başlar.
- Yazıyla da her şey (kullanıcı 2026-12-21: "Yazıyla da her şey"): sohbette yazılan ve söylenen istek zaten aynı
  yoldan (`dispatch`) geçiyor; tek fark Stüdyo'daydı: Stüdyo'nun kutusuna yazılan her şey çizime gidiyordu, mikrofona
  söylenen ise komut olarak da çalışıyordu ("saat kaç", "WhatsApp'tan … yaz", "alarm kur", çeviri). Artık Stüdyo'ya
  yazılan komut sohbetteki gibi yapılır ve cevabı Stüdyo'da görünür (`studioTyped`, `studioCommand`); gerisi çizilir.
  Çizim sürerken de komut yazılabilir. Test: `commandsTypedInTheStudioWorkAsWhenSaid`. Efektler (kamera) ekranında
  ve yüzen Rick'te yazı kutusu yok; oradaki istekler sohbet kutusuna yazılabilir.
- Riskler: gerçek telefonda denenmedi.

## D140 — Telefonda 12B'ye de hızlandırıcı, yalnız gerçek boş bellek varken (kullanıcı 2026-12-21)

- Kullanıcı: hızlandırıcı (çoklu kelime tahmini, D120) tüm modellerde kullanılsın; "çökmeyecek şekilde yapsın";
  "işleri ben istemeden kapatmasın, bana seçenek sunabilir ama". D128'de 16 GB'lık telefonunda 12B + hızlandırıcıyla
  Android Rick'i aynı gün dört kez kapatmıştı; o yüzden %30 sınırı konmuştu.
- Değişiklik: %30'un üstündeki bir model (16 GB'ta 12B) için hızlandırıcı, sohbet her açıldığında şu koşulla açılır:
  Android "bellek az" demiyor ve gerçek boş bellek (`availMem`) Android'in kendi alt sınırının en az 3 GB üstünde.
  Depolamadan verilen "genişletilmiş RAM" sayılmaz: GPU'daki model onu kullanamaz. Koşul tutmazsa cevap normal hızda yazılır.
- Bellek uyarısında (`onTrimMemory` RUNNING_LOW ve üstü) 10 dakika yeni hızlandırılmış sohbet açılmaz; açık olan, yazılan
  cevap bitince bırakılır, sonraki soru normal yoldan gider. Çalışan hiçbir iş (cevap, ses, resim, Atölye) durdurulmaz.
- Hızlandırıcı açıkken Android Rick'i bellek yüzünden kapatırsa, o telefonda o modelin hızlandırıcısı kalıcı kapanır;
  bu kapanma modelin "fazla büyük" sayılmasına (D128, 12B → E4B'ye inme) eklenmez, kullanıcının seçtiği beyin kalır.
- Riskler: burada derlenmedi ve telefonda denenmedi (Google Maven bu ortamda kapalı); CI derler. 3 GB payın 12B'nin
  tahmincisine yetip yetmediği ancak telefonda görülür. Bellek yetmediğinde kullanıcıya seçenek sunan ekran yapılmadı;
  şimdilik hiçbir şeyi kapatmadan normal hızda devam eder.

## D141 — PC: model sunucusu eski konuşmaları RAM'de en çok 1 GB tutar (kullanıcı 2026-12-21)

- llama-server eski konuşmaların kopyasını sistem belleğinde varsayılan olarak 8 GB'a kadar tutuyor. 16 GB'lık bir
  deneme bilgisayarında Gemma 4 12B ile Atölye çalışırken sunucu bu yüzden büyüyüp iki kez bellek sınırını aştı ve kapandı.
  16 GB'lık bir PC'de 35B ile de aynı risk var.
- `--cache-ram 1024`: en çok 1 GB. Rick'in kendi talimatlarının hazır okunmuş kopyası (`--slot-save-path`, D136) diskte
  durur, bundan etkilenmez.
- Test: `LlamaServerTest.speedUpsAndTheSavedCopyGoOnTheCommandLine` (komut satırında 1024).
- Risk: Windows'ta denenmedi; bellek kazancı ölçülecek.

## D142 — 1.26.11: denetimde bulunan hatalar (kullanıcı 2026-12-22: "tüm bulduklarını düzelt, test et, yayınla")

- **Atölye işleri.** Bir işin sürümleri eskiden isteğin metnine bakılarak ayrılıyordu; aynı istek iki kez verilince iki iş
  tek iş sayılıyordu. Artık her iş nerede başladığını (`jobStart`) ve hangi sürümden çıktığını (`base`) yazar. Eski kayıtlı
  projelerde bu bilgi yoktur, onlar eski kurala göre okunur. Sürüm numarası `nextNumber`'dan gelir (30 sürümlük sınırdan sonra
  tekrar ediyordu). Yazılırken durdurulan değişiklik `resumeStage` ile WRITING'den sürer.
- **Takılan program.** Rapor gelmezse ve testler hiç başlamadıysa `BoxRunner.whoIsStuck()` küçük, kesin çalışan bir program
  dener: o çalışırsa suç programındır (`HUNG_LOADING`, düzeltme turuna gider), çalışmazsa pencerenindir. Telefonda bütün
  WebView'lar tek işlem paylaşır; sonuç vermeyen sayfanın işlemi kapatılır ki sonraki denemeyi bekletmesin.
  Windows'ta takılan sayfayı hemen kapatmak bütün Rick'i çökertiyordu (0xC0000005, WebView kitaplığının içinde; CI'da yeni
  testle bulundu; aynı kapatma kodu önceki sürümlerde de vardı). Sayfa bir sorunun cevabını borçluysa önce 1 sn beklenir, gelmezse pencere gizlenir
  ve 4 sn sonra kapatılır. Windows'ta altı kapatma yöntemi yan yana denendi; beklemeden kapatma çöktü, bekleyerek kapatmaların
  hiçbirinde çökme olmadı.
- **Yazılı komutlar.** `Addressed`: "Rick," / "lütfen" / "zahmet olmazsa" bütün komut okuyucularında aynı yerde ayıklanır; iki
  noktadan sonrası ("not al: …", "çevir: …") kullanıcının kendi metnidir, dokunulmaz. Tek harf hatası yalnız bilinen kısa
  komut listesinde düzeltilir. Çeviri Türkçe harfsiz de okunur.
- **Stüdyo.** `studioCommand()` sohbetin bütün komutlarını tanır; ekranda resim varken komut ve sorular düzenleme sayılmaz.
- **Telefon belleği** (`PhoneMemory`, çekirdekte, testli). `onTrimMemory`'nin 20'si (UI_HIDDEN) bellek uyarısı değildir. API
  34'ten beri 10/15/80 gelmiyor; model bellekteyken 15 sn'de bir `MemoryInfo.lowMemory` okunur, iki kez üst üste azsa eski
  "kritik" yol izlenir. Küçük modeller (RAM'in %30'una kadar) hızlandırıcıyı hiç bırakmaz: bırakmak yalnız talimatları baştan
  okutuyordu. Arka planda (importance > 230) bellekten kapanma ne hızlandırıcıya ne modele yazılır. Android 17'nin bellek
  sınırı kapanışları ("MemoryLimiter", 17) da bellek sayılır.
- **Sayfa işlemi.** `onRenderProcessGone` cevaplanır; yoksa Android Rick'i de kapatıyordu.
- Testler: `WorkshopTest`, `WorkshopBoxTest`, `TypedCommandTest`, `PhoneMemoryTest`, `JarvisControllerTest`; emülatörde ve Windows'ta
  gerçek pencerede takılan program.
- Riskler: gerçek telefonda, gerçek 12B ile ve gerçek Windows bilgisayarda denenmedi.
- Kendini geliştirme önerileri kullanıcının isteğiyle bekliyor.

## D143 — Kaliteyi ölçerek artırmak: Atölye, cevaplar, belgeler (kullanıcı 2026-12-22: "Başla", "2 3 4 de yap sonra hemen")

- **Önce ölçüm.** `desktopApp/src/jvmTest/.../measure`: 12 sabit Atölye isteği ve 45 soruluk Türkçe sınav (genel bilgi, belge, hafıza,
  "bilmiyorum" denmesi gereken, akıl yürütme) gerçek beyinle çalışır. CI'da yalnız `.github/measure-request` değişince koşar.
  Aynı istekler düzeltmeden önce ve sonra ölçülür. Ekran değişmez.
- **Kendiliğinden arama.** Rick yalnız belli kalıplarda arıyordu. `WorldQuestion` dünya hakkındaki soruları, `DocumentIndex.isAbout`
  kullanıcının belgeleriyle ilgili soruları tanır; belge sorusunda yalnız belgeler okunur.
  Kurallar görülmemiş sorularla da sınanır (`Unseen`): ikinci sette 51 sorunun 40'ı doğru yere gidiyordu, kurallar genişleyince 44'ü.
- **Söz verip bakmamak.** Küçük beyin "Hemen bakıyorum." deyip duruyor ya da araç çağrısını cevabın içine yazıyordu (ekranda kod
  satırı). `ToolTalk`: verilen söz tutulur, yazılmış çağrı yapılır ve gösterilmez. Metnin içinden yalnız okuyan araçlar çalışır,
  hafızayı ya da cihazı değiştirenler asla. Aynı çağrı bir soruda iki kez yapılmaz.
- **İlgisiz belge kaynak değildir.** Arama her zaman bir parça bulur; ilgisi olmayan belge (`DocumentIndex.isNear`) okunmaz ve
  Rick'in kendi genel bilgisiyle ("kaynaksız" etiketiyle) cevap vermesini engellemez.
- **Atölye: küçük yazım kaymaları.** Beynin sık yaptığı, anlamı belli hatalar çalıştırmadan önce düzeltilir (`FileBlocks`):
  `const window.app =`, `window.app {`, testlerde `$('#x').val('1')`. Kutunun `expect`'i Testing Library'nin öğe
  denetimlerini de (`toBeDisabled`, `toBeVisible`…) tanır.
- **Atölye: program kutuya yaslanmasın.** `$()` yalnız kapalı kutuda vardır; onu kullanan program testleri geçip APK olunca
  bozuluyordu. `FileBlocks.standalone` hem yazarken hem dışarı verirken düz JavaScript'e çevirir. jQuery yazımı ve programın içinde
  test aracı kullanımı `CodeSafety` ile bulunup beyne söylenir.
- **Atölye: kutunun kendi hatası.** `text()` bir yazı kutusunun içindekini "boş" okuyordu; doğru çalışan bir şifre üretici altı tur
  boşuna düzeltildi. Artık kutunun değerini okur. Kimsenin dinlemediği bir düğmeye tıklayan test bunu söyler. Hiç
  çağrılmayan `init()` programın sonuna eklenir; yalnız testler çağırıyorsa beyne söylenir.
- **Atölye: kapalı düğme.** Taş-kâğıt-makas'ta düğmeler oyun sürerken kapanıyordu (ters koşul); beyin altı tur boyunca yalnız
  "beklenen tas, gelen null" gördü. Kalan test artık tıklanan düğmenin o anda kapalı olduğunu söyler (`OFF_CLICK`).
- **Atölye: bitmeyen dört program (22 Aralık, 12 programdan 8'i bitti).** Her biri beş altı tur aynı küçük şeye takıldı:
  - alışveriş listesi: `window.app = { ... }` içinde bir fonksiyonun `};` ile bitmesi. `FileBlocks.betweenMembers` virgüle çevirir;
  - şifre üretici: testteki `[...()-_=...]` aralığı rakamları ve büyük harfleri de içeriyordu, program doğruydu.
    `FileBlocks.plainSymbolSets` sembol listesindeki tireyi tire yapar;
  - geri sayım: dört kontrolden hangisinin kaldığı söylenmiyordu. Kalan test artık satırını ve kodunu yazar
    (`tests.js:52: expect(...)`), düzeltme isteğinde o satırın çevresi de gösterilir;
  - beyin beş testlik dosyayı tek teste indiriyordu. `FileBlocks.keepTests` diğerlerini geri koyar; kalan bir test ancak yerine
    yenisi yazılırsa kalkar.
- **Atölye: tek öğe liste değildir.** Düzeltmelerden sonraki ölçümde 12 programın 11'i bitti; alışveriş listesi 4/7'de kaldı. Beynin
  testleri `expect($('#liste')).toHaveLength(1)` yazıyordu; `$()` tek öğe verdiği için uzunluğu yoktur ve "gelen undefined" altı tur
  boyunca bir şey anlatmadı. Kutu artık doğrusunu söyler (`$$('#liste li')`) ve bunu programın değil testin hatası sayar.
- **Atölye: yapılmayan işin mesajı.** Bir şifre üreticinin "Kopyala" düğmesi 7/7 testle yalnız "Şifre kopyalandı!" yazıyordu.
  "kopyalandı" / "indirildi" deyip kodunda bunu yapmayan program geçmez.
- **Atölye: tekrarlayan hata.** Aynı sorun geri gelirse beyne söylenir, sıcaklık 0,3'ten 0,8'e çıkar ve düzeltmeden önce
  düşünür (en çok 1536 parça; telefonun motorunda parça sınırı olmadığından 8 dakika). Bir iki testin kaldığı turlarda da düşünür.
  Düşünme sonuç vermezse düşünmeden bir kez daha sorulur.
- Testler: `LookItUpTest`, `WorkshopTest`, kutu örnekleri (`tools/workshop-box-check.cjs`).
- **Eksik parantez (`SceneStreamParser.salvage`).** Beynin JSON'da bir parantezi unuttuğu cevap baştan yazdırılmaz; yazılan cümleler,
  `detay` ve `kaynaklar` doğrudan okunur. Yeniden yazdırma yalnızca okunacak cümle yoksa yapılır.
- **Kaynaksız cevap.** Kaynak bulunamayınca başarısız araç çıktıları konuşmadan çıkarılır; beyin genel bilgisiyle cevaplar, ekranda
  "kaynaksız" etiketi durur.
- **Hesap ve mantık soruları (`ComplexityScorer.isSum`).** Düşünme modu doğru sonuç verdi ama bir soru işlemcide 1-2,5 dakika sürdü.
  Bunun yerine cevabın ilk alanı `dusun` olur: çözüm orada yazılır, ekranda gösterilmez, ardından sonuç söylenir.
- **Hiç görülmemiş sorular.** Sınav soruları kodu şekillendirdiği için `Exam.fresh` (25) ve `Exam.sums` (10) eklendi. `Exam.fresh`
  sonuçlarına bakıldıktan sonra kod yine değişti; bu set de artık "görülmemiş" sayılmaz.
- **Uzun kullanım (`MeasureLongUseTest`, 40 soru, arada durdurma, beynin öldürülmesi, çok uzun metin).** Bellek sabit (beyin ~7,5 GB,
  Rick'in kendisi 6 MB); sızıntı yok. Bulunan hatalar ve düzeltmeleri:
  - Vazgeçilen istek sunucuda sürüyordu: uzun bir metinden sonra en az üç soru cevapsız kaldı. `LlamaServerClient.streamBody` artık
    bağlantıyı ilk kelimeden önce de kapatır. Telefonda LiteRT-LM 0.20.1'in akışı bırakılınca hiçbir şey yapmıyor (`awaitClose {}`);
    `cancelProcess()` açıkça çağrılır (telefonda denenmedi).
  - Beyin cevap verirken ölünce kullanıcı "java.io.IOException: closed" görüyordu. Hiçbir şey söylenmediyse yeniden başlatılıp soru
    bir kez daha sorulur (`BrainStopped`); söylendiyse söylenen kalır ve neden durduğu yazılır.
  - `LongPaste`: en çok 24.000 karakter (küçük pencerede daha az) okunur, okunmayan kısım cevapta söylenir; ilk kelimenin süresi
    metnin uzunluğuna göre uzar.
  - Sohbet penceresi `ChatCompactor.windowStart` ile altışar kayar. Eskiden her soruda kaydığı için okunan her şey baştan okunuyordu.
  - Cevabın yazılı kısmının (`detay`) başı geçmişe girer; "birincisini biraz aç" onu bulur.
    Küçük beyin yine de "hangisini?" diye sorduğu için `PickedItem` kastedilen maddeyi son cevabın listesinden bulup soruya ekler;
    liste ya da o kadar madde yoksa soru değişmez.
  - Cevabın içindeki kaçırılmamış tırnak (`"detay":"Mesaj: "Merhaba..."`) yazının sonu sanılıyor, istenen mesaj ya da bilmece
    kayboluyordu. `SceneStreamParser.stringAt` tırnağın arkasına bakar: alan ya da nesne bitmiyorsa tırnak yazının parçasıdır.
  - Stüdyo'da "Durdur" tam başlangıçta ya da çizim kendisi yarıda bırakılınca motora iletilmeyebiliyordu (CI'da bir kez görüldü).
    `watched` artık bunun için ayrı, `ATOMIC` başlayan bir bekleyici kullanır; test 300 kez, her anda durdurur.
  - `ReadingAhead`: önceden okuma (D136) bitmeden gelen soruyu sunucu boş bir yere koyup sohbeti ikinci kez okuyordu. Soru artık
    kendi sohbetinin okunmasını bekler; başka sohbetin okuması bırakılır. Ölçüm (aynı 18 soru, ikişer tur, başka yük yok, yalnız
    işlemci, 5. sorudan sonrası): ilk cümle ortanca 7,9 → 6,5 sn, en uzun 17 → 11 sn.
- **Windows'ta Rick'in tümden kapanması (0xC0000005).** Tüm testlerin ara sıra (dörtte bire yakın) ortasında süreç bitiyordu, iz
  kalmıyordu. Hata ayıklayıcıyla üç kez aynı komutta yakalandı: `webview.dll` (1.14.1; 1.16.0 da aynı) sayfayı kapatırken sayfanın
  kendi iş parçacığına yalnız haber verip belleği hemen boşaltıyor, o iş parçacığı ise sayfayı o bellekle kapatmaya devam ediyor.
  `PageClosing` artık iş parçacığını Windows'un kendi yoluyla (`WM_QUIT`) bitirir, bitmesini bekler, sonra kütüphaneye boşalttırır.
  Zamanında bitmezse sayfa boşaltılmaz (biraz bellek kalır, Rick kapanmaz). Deneme kutusu, program penceresi ve Stüdyo aynı
  yoldan kapanır (`PageHolder`). Bir sonsuz döngü sayfasında D142'deki 4 saniyelik bekleme bunun yerine geçtiği için kaldırıldı.
  Sonuç: tüm Windows testleri üst üste 48 kez (yarısı hata ayıklayıcıyla) çalıştı, hiçbiri çökmedi. `manyPagesOpenAndCloseSafely`
  12 sayfayı art arda açıp kapatır ve her iş parçacığının zamanında bittiğini denetler.
- **Okuyan beyin ölü sayılmaz.** Vikipedi'li sınavda (yalnız işlemcili GitHub makinesi) cevapların yaklaşık yarısı "Model 40
  saniyedir cevap vermiyor" oldu: beyin iki Vikipedi sayfasını okuyordu. llama-server'dan `return_progress` istenir; her okunan
  bölüm `AnswerClock` için bir yaşam işaretidir (boş parça). Okuma en çok 4 dakika sürebilir; hiç ses vermeyen beyin yine 40
  saniyede bırakılır. Telefonun motoru ilerleme bildirmediği için orada süre metnin
  uzunluğuna göre uzar: ilk 3.000 karakterden sonrası (bulunan sayfalar) için her 100 karaktere bir saniye. "Naber" yine 40 saniye.
- **Hesabın sonucu ilk cümlede.** `SUM_RULE` "hesapladım" yerine sonucun kendisini söyletir.
- **İstenen şey hemen yapılır (`Budget.make`, `Budget.advice`).** "Fıkra anlat", "mesaj yaz", "ne pişirsem" sohbet sayılıyor, beyin
  "dinle bakalım" deyip bırakıyor ya da soruyla dönüyordu. "Birincisini biraz aç" da uygulama açmaya çalışıyordu.
- **Vikipedi'li ölçüm** `.github/workflows/measure.yml`: `core=<commit>` aynı soruları eski sürüme sorar; Vikipedi bir kez indirilir.
- **Vikipedi araması (`WikiLookup.kt`).** Kiwix her kelimenin aynı sayfada geçmesini ister; "Ankara ne zaman başkent oldu?" bu yüzden buz
  hokeyi liglerini buluyordu ("zaman", "oldu"). Artık soru okunur: özel adlar, anlamlı kelimeler, kelimenin kökü ve öteki okunuşu
  ("altının": altı mı, altın mı), fiilin adı ("fethetti" → "fethi"). Her biri ayrı aranır, en iyi 8 sayfa baştan sona okunur ve
  beyne yalnızca en iyi sayfanın başı ile soruyla ilgili en çok 5 parça verilir (ortalama 5.400 yerine 3.700 karakter). Gerçek
  Vikipedi'de 58 soruda cevabın beyne ulaşması: 46 → 51. Soru başına ortanca 0,4 sn (GitHub makinesi; telefonda ölçülmedi).
- **Sayfalar cevabı içermiyorsa** Rick "elimdeki kaynaklarda yok" demek yerine kendi bilgisiyle, "kaynaksız" etiketiyle cevaplar
  (`ToolTalk.saysNotThere`, `generate(giveUp)`). Özür cümlesi gösterilmez ve okunmaz. Kullanıcının kendi eşyası, evi, belgesi
  sorulduğunda (`DocumentIndex.isOwn`) ve genel bilgi kapalıyken tahmin yürütülmez. Bu, D56'daki seçimin aynısıdır.
- **Uydurma adlar.** Kendi bilgisine geçince Rick "Kandiroz romanını Orhan Pamuk yazdı" dedi; böyle bir roman yok. Sorudaki bir kelime
  kütüphanenin ne başlıklarında ne yazılarında geçiyorsa (`WikiFinder.unknown`) ilgisiz sayfa okunmaz ve beyne bu adın hiç geçmediği,
  yazım hatası değilse uydurmaması söylenir. Yerel denemede altı uydurma adın altısına da "bilmiyorum" dedi, "Enstein"ı Einstein diye
  anladı. "Türkiye" kelimesi bile bulunamıyorsa arama çalışmıyor demektir, kanıt sayılmaz.
- **Son sorular (`Exam.last`, 34 soru, kod bittikten sonra yazıldı, bir kez soruldu).** Eski Rick 19, yeni Rick 28 doğru. Bu sayı,
  aşağıdaki dört düzeltmeden önceki kodundur; sonrakiler yalnız bozulma var mı diye bakmak içindir.
- **Aynı ölçümün eski sorularda gösterdikleri.** "İkinci Dünya Savaşı ne zaman bitti?" cevapsız kaldı; "Ankara ne zaman başkent oldu?"
  önce yanlış günle ("17.08.1923") doğru sayılmış, sonra tarihsiz kalmıştı. Düzeltilenler: çok kelimeli bir adın kendi sayfası varsa
  (sıra sayısı Romen rakamıyla yazılmış olsa da) o sayfa başta gelir; cümlenin ilk kelimesi sözlüğe göre yalnızca özel ad olabiliyorsa ad
  sayılır (`TurkishWords.isName`); iki adla bulunan aynı sayfa bir kez okunur; "bitti" diye sorulunca "bitiş tarihi" de aranır.
  Ayrıca kendi içinde tam olan hesap ("saatte 80 kilometre… kaç kilometre?") Vikipedi'de aranmaz (`ComplexityScorer.isWholeSum`).
- **Son kodla sayılar (Vikipedi ve gerçek beyinle, GitHub makinesi; eski = v1.26.11).** 45 karışık soru 24 → 40, 25 soru 14 → 24, 32 bilgi
  sorusu 24 → 32, 34 son soru 19 → 28 (ikinci kez de 28). Cevabın beyne ulaşması 75 soruda 72; aramanın ortancası 0,3 sn, en uzunu 1,2 sn.
  Aynı kod iki ölçümde birkaç soru oynar (45 soruda 38-41). Kalan zayıflıklar: "Türkiye'nin en uzun nehri", "altının simgesi", boy ve yaş
  bilmeceleri. Atölye: 12 programın 11'i; kalan alışveriş listesi kutunun yeni ipucuyla ikinci ölçümde 6/6.
- **Hangi soru belgelerle ilgili?** 170 soruda anlam yakınlığı ölçüldü: dünya soruları 0,69'un altında, belge soruları çoğunlukla
  0,71'in üstünde. Eski eşik 0,60 olduğundan neredeyse her dünya sorusuna kasko ve kira parçaları da ekleniyordu. Yeni eşikler:
  0,70 (belgeye de bak), 0,715 (soru belgeyle ilgili), kullanıcının kendi şeyi soruluyorsa 0,685 ("Ev sahibimin adı neydi?" ↔
  "Kiraya veren Nermin Aksoy"). Bu sayılar EmbeddingGemma 2'ye özeldir; model değişirse yeniden ölçülmelidir (`MeasureSearchTest`).
- Riskler: ölçümler bu makinede işlemciyle ve kilitli beyinle aynı aileden bir dosyayla (Gemma 4 E4B QAT) yapıldı, telefonda ya da
  kullanıcının bilgisayarında değil. Az sayıda programla ölçüldüğü için tek programlık farklar şans olabilir.

## D144 — Acil durum metni düzeltildi (kullanıcı 2026-12-22: "acil durum metnini düzelt")
- Gaz kokusunda "elektriği kapat" deniyordu ve binadan çıkmak söylenmiyordu. Elektrik düğmesine dokunmak kıvılcım çıkarabilir. Yeni metin:
  düğmelere ve fişlere dokunma, ateş yakma, vanayı kapatabiliyorsan kapat, çık, dışarıdan 187/112'yi ara.
- Karbonmonoksit (soba, şofben) için ayrı bir bölüm eklendi. Su arıtma bölümü düzeltildi.
- AFAD, EPA, CDC ve Sağlık Bakanlığı sayfaları bu ortamdan doğrudan açılamadı; metin arama özetlerinde görülen resmî bilgiye dayanır.

## D145 — "Dosyaları denetle"
- İndirilmiş her dosya istenince baştan okunur, SHA-256 özeti kilit dosyasıyla karşılaştırılır (diskte sonradan bozulan dosya, yanlış cevap
  veren ya da açılmayan bir beyin demektir). Bozuk dosya silinmez, "Hatalı dosyalar"a ayrılır ve yeniden indirilmesi önerilir; indirme yine
  onay ister.

## D146 — Çevrimdışı harita ve yol tarifi (kullanıcı 2026-12-22: "Yandex ve Google harita gibi")
- **Neden kendi biçimimiz?** Hazır çözümler (GraphHopper, Valhalla, BRouter, Organic Maps, MapLibre) ya yerel C++ kütüphanesi, ya telefonda
  çok bellek, ya da ağ koduyla gelen bir harita bileşeni ister. `:core` saf Kotlin'dir ve ağ yoktur. `:mapmaker` OpenStreetMap'in Türkiye
  verisinden tek dosya üretir (`RICKMAP1`, `.rickmap`, yaklaşık 1,1 GB); dosya belleğe eşlenir, tümü okunmaz.
- **Yol:** araba için iki kısayol ağı (contraction hierarchies: en hızlı ve ücretsiz), yürüyüş ve bisiklet için A*. Dönüş yasakları, tek
  yönler, feribotlar, paralı yollar, hız sınırları okunur. Tarif Türkçe cümleyle, kalan yol ve varış saatiyle söylenir; yoldan çıkılınca
  yeniden hesaplanır.
- **Arama:** şehirden sokağa, işletmeye; Türkçe harfsiz ve yazım yanlışlı da bulur. Komutlar (`MapAsk`) modele gitmeden anlaşılır.
- **Çizim:** Compose Canvas; yeni kütüphane yok. Gece ve gündüz görünümü.
- **Konum (Android):** `LocationManager` (Google Play Hizmetleri yok). Yalnız harita açıkken, konum sorulduğunda ve yol tarifi sürerken okunur.
  Yol tarifi `NavigationService` ile (ön plan hizmeti, türü "location") ekran kapalıyken sürer. Kale'nin internet izni yine yok.
- **Dosyanın yayını:** `map.yml`, OpenStreetMap verisini indirir, haritayı yapar, bilinen uzaklık ve yerlerle denetler; geçerse ve istek
  dosyasında "publish" yazıyorsa ayrı bir yayına koyar ("latest" değil). `lock-models.py` özetini kilit dosyasına yazar. İndirme yine Kapı'dan,
  onayla ve SHA-256 ile.
- **Bilerek olmayanlar:** canlı trafik, nöbetçi eczane, yol kapanması (internet ister). Toplanma alanları OpenStreetMap'te yalnız bazı illerde
  çizili; 15 km içinde yoksa Rick bunu söyler, uzaktakini göstermez.
- **Lisans:** veri © OpenStreetMap katkıcıları, ODbL 1.0; haritada her zaman yazar. Üretilen dosya da ODbL ile sunulur.

## D147 — Harita dosyasının güvenliği (kullanıcı 2026-12-23: "virüs ya da sıkıntı var mı, iyice test et")
- **Dosyada ne var?** Yalnız veri: içinde çalıştırılan hiçbir şey yok. `MapAuditMain` her baytı uygulamanın okuduğu gibi okur: bölümlerin arasında
  ya da sonunda gizli bayt, sınır dışı sayı, program başlangıcı, gizli karakter, adres ya da modele seslenen yazı varsa dosya reddedilir.
- **Virüs taraması:** ClamAV kaynağı (OpenStreetMap, su sınırları), bitmiş dosyayı ve açılmış içeriğini tarar. Önce zararsız deneme virüsünü (EICAR)
  bulması gerekir. Kaynağın özeti Geofabrik'in yayımladığıyla karşılaştırılır. Bulgu varsa yayın adımına geçilmez.
- **Yazılar (`SafeText`):** OpenStreetMap'i herkes değiştirebilir. Gizli ve yön değiştiren karakterler atılır; web adresi, betik ya da modele komut içeren
  adlar alınmaz; telefonlar yalnız rakamdır (`*21*…#` gibi kodlar alınmaz). Haritadan arama yine onay ister, yabancı numarada tuşa kullanıcı basar.
- **Bozuk dosya:** 600 rastgele bozulmuş harita denendi. Eski okuyucu belleği doldurup çöküyordu; artık her uzunluk, sayı ve döngü sınırlıdır ve
  bozuk harita hata sayılır (`MapSafetyTest`).
- **Sonuç (2026-12-23, `turkiye-2026-12-23.rickmap`):** 102 bilgi kontrolü geçti, denetim "yalnız harita verisi" dedi, ClamAV (3,6 milyon imza) kaynakta,
  dosyada ve açılmış içerikte 0 bulgu verdi. İlk denetimin takıldığı üç kayıt, haritanın 50 km'den fazla dışında kalan yerlerdi; artık alınmıyor.
- İndirmede SHA-256 yine iki kez (Kapı, Rick) doğrulanır; Kale'nin internet izni yoktur; konum yalnız bellektedir ve kayda yazılmaz.
- **Uygulamaların kendisi (kullanıcı 2026-12-23: "Kapı ya da proje veri toplayabilir mi?"):** Yayındaki APK'lar incelendi. Kapı'da izleme kodu yok.
  Rick'te MediaPipe (el ve yüz) Google'ın kullanım istatistiği göndericisini (`datatransport`) yanında getiriyordu; internet izni olmadığı için
  gönderemezdi. Parçaları artık manifest'ten çıkarılır ve `check-no-internet.sh` geri gelirse derlemeyi kırar. ONNX Runtime'ın kullanım olayları
  her iki platformda kapatılır (`quietOnnx`). APK'lar her CI'da, bütün sürüm dosyaları yayından önce ClamAV ile taranır (`tools/virus-scan.sh`).

## D148 — Bütün Türkiye haritasıyla ilk emülatör gezisi (2026-12-23)
- Gezi "geçti" dedi, resimlere bakınca üç hata çıktı. Harita açılırken dosya bir kez daha açılıyor, eski ve yeni sahne aynı `ComposePainter` ile
  aynı anda çiziliyordu; yollar birbirine karışıyordu. Her sahnenin artık kendi çizicisi var, dosya yalnız değiştiyse yeniden açılıyor
  (`MapScreenUiTest.openedAnewWhileItIsDrawn` eski kodda ilk turda kırılır).
- Varış saati, zaman metninin son beş harfinden alınıyordu ("15:07" saniyeydi). Test de saniyesiz bir metin verdiği için görmemişti.
- Onay ekranının değerleri renksiz yazılıyordu ve koyu zeminde siyah kalıyordu. Neye izin verildiği okunmalıdır.

## D149 — R8: kullanılmayan kütüphane kodu APK'ya girmez (v1.26.14)
- Rick'in APK'sında 51 MB kod vardı, 3 MB'ı Rick'in kendisi. R8 iki uygulamada da açıldı (`isMinifyEnabled`), kod adları değiştirilmiyor
  (`-dontobfuscate`): hata kayıtları okunur kalır, adıyla aranan sınıflar bulunur, kayıtlı dosyaların biçimi değişmez.
- Bütün hâlde kalanlar: Rick'in kendi kodu; C++ tarafından geri çağrılan motorlar (LiteRT-LM, LiteRT, sherpa-onnx, ONNX Runtime, Kiwix,
  Tesseract/JavaCPP, MediaPipe, protobuf); parçalarını adıyla bulanlar (PdfBox, apksig, Zemberek, ANTLR). Kurallar `androidApp/proguard-rules.pro`.
- **Geri dönüş:** `-Pjarvis.shrink=false` uygulamayı eskisi gibi derler. Android daha düşük sürüm numarasını üste kurmaz, silip kurmak ise
  indirilen modelleri de siler. Bu yüzden geri dönüş eski APK ile değil, **daha yüksek numaralı küçültülmemiş bir sürümle** yapılır.
- **Güncelleme testi:** CI, `tools/update-from.txt` içindeki yayını derler, sanal telefonda onunla ses ve haritayı indirir, ev konumunu kaydeder,
  üstüne bu sürümü kurar ve interneti keser. Dosyalar aynı kalmalı, yeni sürüm onları indirmeden kullanmalıdır.
- **Yeni denetimler:** PDF yazısı, fotoğraftaki yazı, karekod ve Türkçe kökler cihaz üzerinde hiç denenmiyordu; `libraries` denetimi eklendi.
  Beyin motoru da (LiteRT-LM) ilk kez cihaz üzerinde küçük bir modelle denenir (`brain`).
- **Geç kalan 3B sayfa:** v1.26.13'ün emülatör turu Stüdyo'da kırıldı. Sayfa 10 saniyede hazır olmazsa Rick onu ekrandan kaldırıp basit
  çizimde kalıyordu; sayfa bir saniye sonra hazır olsa da dönemezdi. Artık basit çizim yalnız bekler, sayfa arkada yaşar ve hazır olunca
  yerini alır (`StudioGuideUiTest.aLate3dPageTakesOverFromThePlainSketch`). WebView yoksa ya da hiç çizemiyorsa basit çizim kalır.
- **Eski konum "burası" sayılmaz:** Güncelleme testi 1,5 km uzaktaki eve "0 metre" dedi. Android önce son bilinen konumu verir; Rick iki
  dakikaya kadar eskisini, yeni konum gelmezse saatler öncekini bile kullanıyordu. Artık en çok 15 saniyelik konum beklenir, 60 saniyeden eskisi
  unutulur; yeni konum gelmezse Rick bulamadığını söyler (`MapChatTest.anOldPositionIsNotHere`, `withoutANewPositionTheOldPlaceIsNotGiven`).

**Found by the full walk on the shrunk app:** hand control failed. MediaPipe's logger (Flogger) finds its caller by class
and method names on the stack, and R8 had folded those methods into others; `com.google.common.flogger` is kept whole now.
Because this kind of fault shows only when the feature is used, every place in the app's libraries that looks something up
by name or reads the stack was listed and read (343, most ask for Android's own classes). `tools/check-shrunk-names.py`
compares the shrunk app with v1.26.13, the last whole one, on every build and names any class that is gone though a text, a C++ library or a
service file still names it. Two engines that no device test had ever run got one: the Studio's depth model and the
document search's model. The walk runs in two parts side by side (`--part screens`, `--part downloads`).

## D150 — Rick'in bilgisayardaki elleri (v1.27.0)
- **Neden:** Kullanıcı üç açık projedeki (Itachi, Open Skydive, OpenSky; hepsi MIT) ekran işlerini yerelde, Türkçe ve AMD kartında istedi. Bu
  projeler ekranın resmini bir buluta gönderip tıklanacak noktayı tahmin ettiriyor. Rick düğmeleri Windows'un kendi erişilebilirlik arayüzünden
  (UI Automation) **adıyla** bulur: görüntü modeli gerekmez, noktayı tahmin etmez, basit komutlar beyni beklemez.
- **Karar `:core`'da, el Windows'ta.** `PcDesk` neyin yapılacağını, neyin sorulacağını ve neye dokunulmayacağını belirler ve ekran olmadan
  test edilir. `desktopApp/hands/RickHands.cs` yalnızca söyleneni yapar; hemen öncesinde pencereyi, düğmenin adını ve şifre alanı olmadığını
  yeniden kontrol eder. Ayrı bir süreçtir, çünkü cevap vermeyen bir program onu bekleteni de dondurur: Rick süreci kapatıp yenisini açar.
- **Yeni indirme yok.** Yardımcı, her Windows'ta bulunan C# derleyicisiyle CI'da derlenir (`rick-eller.exe`, C# 5). Bağlantı kurmaz, dosya açmaz,
  klavyeyi dinlemez (kanca yok); güvenlik duvarı yine de onu engeller.
- **Tahmin yok:** Birden çok düğme uyarsa sorulur. Ad bulunamazsa pencerenin resmindeki yazılara bakılır (Tesseract, D119).
- **Onay:** gönder/kur/paylaş gibi sözler sorulur; öde/satın al/sil elle onaylanır, sesli "evet" sayılmaz (film sesi, yanlış duyma). Onaydan
  sonra ekrana yeniden bakılır; aynı düğme aynı pencerede değilse basılmaz.
- **Çok adımlı iş:** Beyin her adımı kapalı bir listeden seçer, en çok 12 adım ve 3,5 dakika; aynı risk kuralları geçerlidir. Sayfadaki yazı
  "veri"dir (`InjectionScanner`); kullanıcının sözünde geçmeyen bir metin yazılmaz.
- **Durdurma:** Esc yalnızca iş sürerken Rick'indir. Çok adımlı işte kullanıcının fareyi oynatması da durdurur.
- **Günlük:** Yazılan metin tutulmaz, yalnız harf sayısı.
- **Oyun:** Öndeki programın dosya yolu bilinen oyun klasörlerindeyse beyin bellekten çıkar. Programın içine bakılmaz.
- **llama-server anahtarı:** Sunucu anahtarsızdı ve tarayıcıdaki herhangi bir sayfa ona istek gönderebilirdi. Artık her açılışta 256 bitlik yeni bir
  anahtar ortam değişkeniyle verilir (komut satırında görünmez).
- **Yapılmayanlar:** ekran kartı sıcaklığı ve resimli Vikipedi (kullanıcı istemedi); oyun içinde ve yönetici pencerelerinde tıklama; kendi kendine
  ödeme, silme, gönderme.

## D151 — Rick'in telefondaki elleri, gerçekten çizilen yollar, dolu cevaplar (v1.28.0)
**İkinci erişilebilirlik hizmeti.** El hareketlerinin hizmeti (`RickAccessibility`) ekrandaki yazıyı okumadığını söylüyor; bu söz bozulmasın diye ekranı okuyan hizmet ayrıdır (`RickScreenAccess`, "Rick ekran kontrolü") ve ayrı bir anahtarla açılır. Yalnız bir iş yapılırken ekrana bakar; onun dışında öne gelen uygulamanın adını duyar.
**Karar yeri ortak.** Neyin yapılacağı, neyin sorulacağı `PcDesk`'tedir; telefon yalnız `AndroidHands`'i verir. `PhoneApps` banka, ödeme, şifre, devlet, ayar ve mağaza uygulamalarını okumadan reddeder. Ölçüler dp'dir, böylece "aynı satır" her telefonda aynıdır.
**Basmadan önce** düğüm tazelenir, adı ve uygulaması yeniden denetlenir. Yazılan geri okunur; şifre alanına yazılmaz.
**Dosyalar** yalnız kullanıcının seçtiği klasörlerdedir (Android'in klasör izni); "tüm dosyalar" izni istenmez.
**Yapılmayanlar:** Esc ve bellek boşaltma telefonda yok; pencere yerine uygulama vardır.
**Harita.** Yol cümleleri `WayWords`'te okunur; iki uç birlikte aranır ki aynı adlı yerler doğru seçilsin.
**Cevaplar.** Gemma 4 E4B'nin genel kurallara rağmen her derde nefes egzersizi önerdiği ölçüldü. Uzun yasak listesi işe yaramadı (yasaklananı söylüyor); örnek konuşma ve yalnız o cümleye uyan tek satırlık yönerge (`TalkHints`) işe yaradı. "İlginç bilgi anlat" denince uyduruyor, bu yüzden istenmiyor.
**Sessiz beyin değişimi yok.** Seçilen model açılamayınca küçüğü devreye giriyordu ve söylenmiyordu; artık söyleniyor ve menüden yeniden seçince bir daha deneniyor.
**Deneme.** `:handstest` yalnız sanal telefon testi içindir, yayınlanmaz.

## D152 — Fotoğraftaki yabancı yazıyı çevirme (v1.29.0)
- **Neden kendi okuyucumuz:** Google'ın ML Kit'i ve benzerleri kapalı kaynaktır; Rick'in beyninin resmi görmesi ise küçük yazıda uyduruyor. Yazıyı Tesseract
  harfi harfine okur (D119), beyin yalnız çevirir. Böylece fiyat ve sayı uydurulamaz: çeviride kaybolan sayı işaretlenir.
- **Dil dosyaları:** `tesseract-ocr/tessdata_fast` 4.1.0'dan 12 dil daha, SHA-256 kilitli, uygulamanın içinde (ham 23,4 MB). Ayrı indirme istenmez.
- **Alfabeyi bulma (`SignReader`):** Önce Türkçe+İngilizce okunur; güven düşükse ya da bir satır tuhafsa öteki alfabeler denenir, sonra bulunan dilde bir
  kez daha okunur. Ölçüm: doğru dil 82–96 güven, yanlış alfabe en çok 56. Son okuma o alfabenin harflerini kaybediyorsa atılır.
- **Fotoğraf:** Kameranın takip görüntüsü 640×480'dir, tabela için yetmez. "OKU" ve "ÇEVİR" artık 2048×1536 gerçek fotoğraf çeker. EXIF yönü okunur.
- **Gösterim:** Çeviri yazının yerine çizilir; Türkçe uzunsa harf küçülür, yetmezse kutu uzar. Fotoğraflar sohbetle kaydedilmez, son 4'ü bellekte kalır.
- **Tabela sözleri sabit (`SignPhrases`):** Gemma 4 E4B Çince "kaygan zemin"i "dikkatli kayın" diye çevirdi, Korece "park yasak"ı yarım yazdı. Sık görülen
  uyarılar bu yüzden listedeki kesin karşılığıyla gösterilir; bunlar için beyin de gerekmez. Uzun parçanın içindeki tabela sözü beyne ipucu olarak verilir.
- **Yemek adları (`MenuWords`):** E4B "Forelle"yi (alabalık) levrek yaptı. Et, balık ve alerji yapan yiyeceklerin adları 11 dilde beyne ipucu olarak verilir;
  domuz eti olan jambon ve pastırma açıkça yazılır.
- **Ölçüm (E4B, 13 tabela, 11 dil; `MeasureTranslateTest`):** Hepsi doğru anlamla çevrildi, sayı kaybı yok. İlk ölçüm bir hatayı da yakaladı: `\W` Java'da
  Türkçe harfleri de kapsadığından "İzinsiz" İ'sini yitiriyordu.
- **Yazı veridir:** Tabeladaki "şunu yap" cümlesi talimat değildir; yalnız çevrilir (5.6).

## D153 — Türkçe bulmacalar (v1.29.0)
- **Neden kendimiz yazdık:** Simon Tatham'ın bulmacaları iyi ve MIT lisanslıdır, ama C kodu ve İngilizcedir. Üç oyun `:core`'da Kotlin ile yazıldı; telefon ve PC aynıdır.
- **Her bulmaca mantıkla çözülür:** Sudoku'nun tek çözümü vardır ve düzey, gereken yönteme göre belirlenir. Mayın tarlası ilk dokunuştan sonra tahminsiz
  çözülebilen bir alanla kurulur. Kare karalamacanın 32 resmi elle çizildi ve hepsi satır satır mantıkla çözülür (test).
- **İpucu nedenini söyler** ("Bu karede 4 yalnız buraya gelebilir"). "Kontrol et" yanlış kutuları gösterir.
- **Kayıt:** Her hamle `puzzles.json`'a yazılır; ekranı kapatmak bir şey kaybettirmez. "Zor sudoku aç" yarım kalan oyunu sormadan silmez.
- **Erişilebilirlik:** Her karenin adı ve dokunması vardır (TalkBack). Çakışma yalnız renkle değil altı çizilerek de gösterilir.

## D154 — github.com sertifika kurumunu değiştirdi (v1.29.0)
- **Olay:** github.com 26 Aralık 2026 tarihli sertifikasıyla Sectigo'dan Let's Encrypt'e geçti (YE2 ← Root YE ← ISRG Root X2). 1.28.0 ve öncesi yalnız
  Sectigo'yu tanıdığından github.com'dan indirme (harita, Piper sesi, PC araçları) durdu. Hata sanal telefon testinde görüldü; güvenli biçimde başarısız oldu (D8).
- **Doğrulama:** Görülen zincir körlemesine eklenmedi. Android zinciri kendi kök deposuyla doğruladı; ISRG Root X2'nin anahtarı Mozilla'nın kök listesindeki
  sertifikadan ayrıca hesaplandı ve aynı çıktı; bağımsız bir ölçüm aynı değişikliği aynı gün bildirdi. GitHub'ın kendi duyurusu bulunamadı.
- **Karar:** GitHub'ın üç adresi için hem Sectigo hem Let's Encrypt kabul edilir (kurumlar arasında geri dönebilir). Dosyanın SHA-256'sı yine iki kez denetlenir.
  ISRG Root X2, onu getirmeyen eski Android'ler için Kapı'nın içindedir.
- **Kullanıcıya:** OkHttp'nin anahtar listesi yerine ne olduğu ve ne yapılacağı Türkçe söylenir (`GateAdvice`).
- **Sonuç:** 1.29.0'da Rick Kapı'nın da güncellenmesi gerekir. Kurulu modeller ve harita etkilenmez.

## D155 — Rick'in adımları (sonraki sürüm)
- Beklerken yapılan iş yazılır: soru okundu, araç arıyor, cevap yazılıyor. Her satır gerçek bir olaydan gelir; olmayan adım ya da uydurma yüzde gösterilmez.
- Cevap çıkmazsa hangi adımda kaldığı kırmızı görünür, altında "Tekrar dene" ve "Modeller'i aç" durur.

## D156 — Geri al
- Sohbet, yapılacak iş, hafıza kaydı ve fatura silinince 7 saniye "Geri al" çubuğu çıkar. Kayıt hemen silinir, geri alınınca yeniden yazılır; böylece uygulama o
  sırada kapanırsa silinmiş bir şey ortada kalmaz. Yalnız sonuncusu geri alınır.
- Model ve harita dosyası geri alınamaz (gigabaytlarca): bunlar silinmeden önce boyutuyla sorulur.

## D157 — Cevabı kopyala ve paylaş
- Bitmiş cevabın altında küçük "Kopyala" ve telefonda "Paylaş". Paylaşma Android'in kendi penceresiyle olur; Rick bir yere göndermez.

## D158 — Kaldığı yere dönme
- Ayarlar listesi ve sayfalar geri dönünce aynı yerde açılır.

## D159 — Cevap çekirdekten doğar
- **İstek:** Kullanıcı önceki örnekleri "çok klasik" buldu, üç boyutlu ve fütüristik istedi.
- **Yöntem:** AGSL gölgelendirici Android 13 ister ve PC'de yoktur. Cam çekirdek ve araç nesneleri three.js ile önceden çizilip WebP kare dizisi olarak uygulamaya
  kondu (1,4 MB); gezegenler gerçek bir küreye canlı sarılır, galaksi canlı hesaplanan noktalardır. Telefon ve PC aynı kodu kullanır.
- **Dürüstlük:** Gezegen yalnız soru gerçekten o gök cismi hakkındaysa çıkar (`SkyTopic`, sıkı kurallar). Uydu adı yalnız bilinenlerde yazılır.
- Beklemeyi uzatmaz: 350 ms'den kısa süren cevapta hiç açılmaz, ilk sözle kapanır, dokununca geçilir. "Hareketi azalt" açıksa hiçbiri çalışmaz.

## D160 — Araçlar cam çarkta
- Çark, Araçlar ekranının üstündedir; eski kutular ve liste altında aynen durur. Ekran okuyucu yalnız kutuları okur.

## D161 — Yazı küplere dağılır
- Işık fotoğrafın üstünden geçerken yabancı yazı küplere ayrılır, küpler dönerken arkalarından Türkçesi çıkar. Son hali önceki ile birebir aynıdır, yalnız ilk
  gösterimde oynar, dokununca biter.

## D162 — Yol çizilir ve şehirde uçulur
- Yeni bulunan yol haritada baştan sona ışıkla çizilir. "3B uçuş" yolun son 900 metresini harita dosyasındaki gerçek bina ve sokaklarla gösterir.
- **Yükseklik gerçek değildir:** harita dosyasında bina yüksekliği yoktur. Ekranda "yükseklikleri temsilidir" yazar. Yol tarifi yerine geçmez; sürüş ekranı değişmedi.

## D163 — Dolan küre ve bulmaca kutlaması
- Küre gerçek indirme oranını gösterir. Bitmiş karalamacanın kareleri renge döner; konfeti yalnız o an çözülen oyunda çıkar.

## D164 — "Rick Deneme": yan yana duran deneme uygulaması
- **İstek:** "Önceki APK'yı bozmadan test APK ver."
- `-Pjarvis.trial=true` ile uygulama kimliği `….jarvis.deneme`, adı "Rick Deneme", simgesi turuncu olur. Android için ayrı bir uygulamadır; asıl Rick'in dosyalarını
  göremez. GATE izninin adı da ayrıdır: farklı anahtarla imzalı iki uygulama aynı izni tanımlarsa Android kurmaz.
- Her zaman depodaki test anahtarıyla imzalanır; asıl Rick'in üstüne kurulamaz. Rick Kapı'yı kullanmaz.
- İçinde model yoktur. "Yenilikleri dene" ekranı her yeniliği örnekle gösterir ve bunu yazar. Harita denenebilsin diye 4 MB'lık Çanakkale haritası içindedir.
- `trial.yml` yalnız `.github/trial-request` değişince çalışır ve "ön sürüm" olarak yayınlar; "en son sürüm" değişmez.

## D165 — Faturalarım
- "Elektrik faturası 640 lira, son gün ayın 15'i" deyince bir kart çıkar; "Kaydet" demeden yazılmaz. Rick fatura ödemez, bankaya bağlanmaz.
- Liste öteki kayıtlar gibi şifrelidir, telefon–PC bağlantısında istenirse eşitlenir.
- Hatırlatma: son günden üç gün önce, bir gün önce ve o gün, saat 10 dolayında telefonun kendi alarm listesiyle (Rick kapalıyken de). Tam dakika gerekmediğinden
  "kesin alarm" izni istenmez. Kilit ekranında yalnız "Rick'ten bir hatırlatma" görünür. PC'de Rick açılınca söyler.

## D166 — Her yeni şeye konuşarak da yazarak da
- **İstek:** "Hem konuşarak hem yazışarak buralara ulaşabilmeliyiz, bir şey bozmadan."
- `AppAsk` (core) yalnız **bütün cümleyi** tanır: araçlar, kamerayla çeviri, 3B uçuş, geri al, kopyala, tekrar dene ve Rick'in kendi ekranları. Biraz uzun ya da
  belirsiz cümle olağan soru sayılır. Testlerdeki yaklaşık 8.000 cümle tarandı; önceki komutlardan hiçbiri kaybolmadı.
- Ses ve yazı aynı yoldan (`dispatch`) geçtiği için ayrı ayrı yazılmadı; ikisi de testte denenir (`JarvisControllerTest`, `OwnScreensUiTest`).
- "Geri al" önce Rick'in içinde silineni getirir (çubuk 7 saniye durur, söz 2 dakika geçerlidir). Silinen yoksa PC'de ekrandaki son işi geri alır (D150); açık
  bir Stüdyo çizimi varken çizime aittir.
- "Tabelayı çevir" artık yol tarifi kartı yerine kamerayı hemen açar. "Fotoğraftaki yazı" denirse iki yol da gösterilir, çünkü fotoğraf zaten çekilmiş olabilir.
- Konuşma küresini çizen dosyalar 1.28.0 ile aynıdır.

## D167 — Türkçe sınav: hangi beyin, hangi küçültme
- **İstek:** "Hepsini Türkçe sınava sok. Türkçeye çevrilebilir mi, bizim modeller küçültülüp büyütülebilir mi, araştır."
- Sınav `tools/exam/` içindedir (41 soru, 33'ü puanlı); `.github/exam-request` değişince `exam.yml` GitHub'ın makinelerinde çalıştırır. Uygulamaya girmez.
- Otomatik puanlar bütün cevaplar okunarak düzeltildi (aynı kural her beyine uygulandı). Adlar `get.py` içindeki adlardır; `gemma-26b-96` Rick'in 26B'sinin
  `slim.py` ile 128 uzmandan 96'ya indirilmiş hâlidir.

| Beyin | Dil | Çeviri | Mantık | Hesap | Komut | Metin | Bilgi | Toplam /33 |
|---|---|---|---|---|---|---|---|---|
| gemma-26b-96 | 10/10 | 2/3 | 2/4 | 4/5 | 4/4 | 2/3 | 4/4 | 28 |
| gemma-26b | 9/10 | 3/3 | 1/4 | 5/5 | 4/4 | 2/3 | 4/4 | 28 |
| qwen-35b | 7/10 | 2/3 | 1/4 | 5/5 | 4/4 | 3/3 | 4/4 | 26 |
| tr-27b | 5/10 | 3/3 | 2/4 | 4/5 | 4/4 | 2/3 | 4/4 | 24 |
| base-27b | 6/10 | 3/3 | 2/4 | 4/5 | 4/4 | 2/3 | 3/4 | 24 |
| bilge-9b | 10/10 | 3/3 | 1/4 | 3/5 | 2/4 | 1/3 | 4/4 | 24 |
| qwen-35b-1m | 5/10 | 3/3 | 2/4 | 3/5 | 4/4 | 3/3 | 4/4 | 24 |
| qwen-35b-1s | 4/10 | 2/3 | 2/4 | 5/5 | 4/4 | 3/3 | 4/4 | 24 |
| gemma-12b | 6/10 | 2/3 | 2/4 | 4/5 | 4/4 | 2/3 | 3/4 | 23 |
| bilge-sohbet | 8/10 | 2/3 | 0/4 | 4/5 | 3/4 | 2/3 | 4/4 | 23 |
| tel-12b | 5/10 | 2/3 | 2/4 | 4/5 | 4/4 | 2/3 | 3/4 | 22 |
| qwen-35b-2xxs | 4/10 | 2/3 | 2/4 | 4/5 | 3/4 | 3/3 | 4/4 | 22 |
| tel-e4b | 5/10 | 3/3 | 2/4 | 3/5 | 3/4 | 2/3 | 3/4 | 21 |
| gemma-e4b | 5/10 | 3/3 | 2/4 | 4/5 | 3/4 | 2/3 | 2/4 | 21 |
| tr-26b | 8/10 | 1/3 | 0/4 | 4/5 | 4/4 | 2/3 | 2/4 | 21 |
| bonsai-27b | 3/10 | 3/3 | 2/4 | 5/5 | 3/4 | 2/3 | 2/4 | 20 |
| gemma-26b-64 | 6/10 | 2/3 | 1/4 | 0/5 | 4/4 | 2/3 | 4/4 | 19 |
| qwen-9b | 3/10 | 2/3 | 1/4 | 4/5 | 3/4 | 2/3 | 3/4 | 18 |
| tr-9b | 5/10 | 1/3 | 2/4 | 4/5 | 1/4 | 2/3 | 3/4 | 18 |
| tel-e2b | 4/10 | 3/3 | 1/4 | 3/5 | 2/4 | 3/3 | 1/4 | 17 |
| qwen-4b | 1/10 | 2/3 | 1/4 | 3/5 | 3/4 | 2/3 | 2/4 | 14 |
| loyal-27b | 0/10 | 2/3 | 1/4 | 5/5 | 3/4 | 2/3 | 0/4 | 13 |
| gemma-26b-48 | 3/10 | 2/3 | 1/4 | 0/5 | 2/4 | 2/3 | 3/4 | 13 |
| bonsai-9b | 2/10 | 1/3 | 1/4 | 2/5 | 1/4 | 2/3 | 1/4 | 10 |
| bonsai-4b | 1/10 | 0/3 | 0/4 | 2/5 | 1/4 | 2/3 | 1/4 | 7 |

- Düşünerek (mantık + hesap, 9 soru): gemma-26b 9, gemma-12b 9, bonsai-27b 8, gemma-e4b 8, qwen-35b 8, qwen-35b-1s 8, qwen-9b 7, bonsai-9b 6, qwen-4b 5, tr-9b 2.
- İngilizce karşılaştırma (23 soru): qwen-9b 18, base-27b 18, bonsai-9b 17, loyal-27b 16, qwen-4b 15, bonsai-4b 15, bonsai-27b 15.
- **Üçlü sayıya küçültme** (Bonsai, Loyal) Türkçeyi İngilizceden çok daha fazla bozuyor; yalnız Bonsai 27B'de ikisi benzer düşüyor. Rick'e alınmadı.
- **Uzman çıkarma:** Türkçe metinde en az çalışan 32 uzman çıkınca 14,44 GB → 11,22 GB, puan aynı (28). 64 uzmanda (8,0 GB) hesap tümüyle bozuluyor.
  Çıkarma ağırlıkları değiştirmediği için küçük dosya, eldeki dosyadan yeni indirme olmadan üretilebilir. Rick'e eklenmesi onay ve daha uzun bir sınav bekliyor.
- **Sonradan Türkçe eğitimi:** Qwen 27B'nin Türkçe eğitilmiş hâli eğitimsiziyle aynı puanı aldı (24); Mergen 9B'nin yazısı bozuk. Kendi eğitimimiz önerilmiyor.
- **Sınırlar:** her beyin bir kez sınandı, 2–3 puanlık fark şans olabilir; uzman sayımında Vikipedi'nin bazı sayfaları inmedi (429); hız yalnız GitHub'ın
  işlemcisinde ölçüldü.

## D168 — Rick Çip Denemesi: telefonun çipi bize açık mı?
- **İstek:** "Evet, kontrol uygulamasını hazırla APK ver." (Dimensity 9500'lü telefon)
- Rick'ten ayrı, izinsiz, 0,4 MB'lık bir uygulama (`chipcheck/`). Gradle kullanmaz, Rick'in derlemesine karışmaz. `chip.yml` yalnız `.github/chip-request`
  değişince çalışır ve "ön sürüm" yayımlar. Test anahtarıyla imzalıdır.
- Çipin kütüphanesi telefonda durur, ada göre açılır. MediaTek'in başlık dosyası, derleyicisi ya da onlarla yapılmış bir dosya depoya da APK'ya da girmez.
- Adımlar: kütüphane, sürüm, küçük hesap, derlenmiş ağı geri yükleme, 1024 × 1024'lük matris, adres değiştirme (35B motorunun yolu; yalnız sürücünün
  kendi yazdığı adresler kullanılır). Her adım işlemcinin sonucuyla karşılaştırılır. Ayrıca bellek ve depo hızı ölçülür.
- Önce ayrı program olarak, eksik kalırsa Android süreci içinde denenir. Çökerse ya da takılırsa uygulama ayakta kalır ve hangi adımda kaldığını yazar.
- Çip bu makinelerde olmadığından testler sahte bir kütüphaneyle yapılır; gerçek sonuç yalnız telefondan gelir. 35B'nin hazır dosyaları burada denenmez.
- **İlk sonuç (telefon, 1.0):** kütüphane 9.0.11, birimler `mtk-dsp mtk-mdla`, küçük hesap doğru. "Dosyaya yazma" 7 (yanlış sıra) döndü: kütüphane bunu
  ağ ilk kez çalıştırılmadan önce ister, 1.0 sonra istiyordu. Hata bizdeydi. 1.1'de sıra düzeldi, adımlar birbirinden bağımsız, sahte kütüphane de aynı kuralı
  uyguluyor. Boş bellek 8,0 GB, bellek 63,3 GB/sn, depo 3,58 GB/sn; işlemcide i8mm, sve2 ve sme2 var.
- **İkinci sonuç (telefon, 1.1): beş adımın beşi de geçti.** Geri yükleme doğru (8.756 bayt). 128 × 1024 × 1024'lük FP16 çarpım 0,42 ms, 635 GFLOP/sn,
  `mtk-mdla` üzerinde. Adres değiştirme doğru: 1 adres, 6 liste, sapma 0,00021; normal çalışma sonra da bozulmadı. Ayrı program olarak çalıştı.
  Boş bellek 7,7 GB, bellek 65,9 GB/sn, depo 3,62 GB/sn.
- **Bunun söylemediği:** 35B'nin dosyaları başka bir telefonda, MediaTek derleyicisiyle yapılmış. Bu sürücünün onları kabul edip etmediği ancak onlardan biri
  yüklenince anlaşılır. En küçük anlamlı parça `1.net` (49.301.537 bayt, bir katman). Tamamı telefonda yaklaşık 20 GB.
- **Lisans:** motorun kodu MIT. Derlenmiş dosyalara MediaTek'in derleyici lisansı uygulanabilir (yapan kişi de öyle yazıyor); bu yüzden depoya ve APK'ya konmaz.
- **1.2 (istek: "Evet, düğmeyi ekle yeni APK ver"):** "35B dosya denemesi". Planlanan `1.net` tek başına çalışmıyor (uzmanların adresleri ayrı dosyalarda);
  yerine `0.net` seçildi: 18.808.094 bayt, ilk katmanın başı, 16 kelime. Tarayıcı indirir, uygulama yalnız seçilen dosyayı okur ve SHA-256'sını denetler.
  Yükler, rastgele girdiyle çalıştırır; aynı girdinin aynı, başkasının başka sonuç verdiğine bakar. Olmazsa telefondaki `…adapter.10` kütüphanesiyle de dener.
- **Üçüncü sonuç (telefon, 1.2): 35B'nin hazır dosyası çalışıyor.** `0.net` 31 ms'de yüklendi (8 liste); ilk çalışma 2,13 ms, en iyi 0,76 ms (438 kez).
  Aynı girdi birebir aynı, başka girdi başka sonuç verdi. Böylece başka marka telefonda derlenmiş ağları bu sürücü (9.0.11) kabul ediyor.
  Bilinmeyen: beynin tamamının hızı, ısısı, bellek baskısı ve bu motorla Türkçesi. Bunlar ancak bütün dosyalarla ölçülür.

## D169 — Qwen4 35B telefonun yapay zekâ çipinde, isteğe bağlı dördüncü beyin
- **İstek:** "Tamam ver" (D168'in sonuçlarından sonra). Kurulu hiçbir dosya silinmez, yeniden inmez; 35B yalnız kullanıcı seçince cevaplar.
- **Motor:** `charlesnchr/mediatek-npu-engine` (MIT), commit `91b11e38`. Uygulama derlenirken kaynağı çekilir, `rick.patch` uygulanır, NDK ile
  `librickchip.so` olur (Android yalnız uygulamayla kurulan programı çalıştırır). Deponun AGPL lisanslı aracı alınmaz.
- **Yama:** TCP yerine Rick'in özel klasöründe bir soket dosyası (Kale'nin İnternet izni yok, `127.0.0.1` de kapalı), her bağlantıda gizli anahtar,
  sohbeti diske yazan bölüm kapalı (şifresiz dururdu), kendi başlık dosyamız (`neuron/api`), MediaTek'inki değil.
- **Ayrı program:** çökerse Rick ayakta kalır. Rick kapanınca borunun ucu kapanır, program da biter. Boşta 10 dakika sonra belleği bırakır.
- **Dosyalar:** `bundles/qwen4-35b-chip.txt` her dosyanın adını, boyunu ve parça özetlerini tutar (642 dosya, 19,8 GB); kilit dosyasındaki SHA-256 bu
  listenin özetidir. Kapı altı koldan indirir, her parçayı denetler; Kale hepsini yeniden denetler, bozuk çıkan parça tek başına yeniden iner.
  Derlenmiş ağlar MediaTek'in derleyici lisansına girebilir: depoya ve APK'ya konmaz, kullanıcı Hugging Face'ten kendi telefonuna indirir.
- **Kelimeler:** model kendi parçalayıcısını Python olarak getiriyor. Aynısı Kotlin'de yazıldı (`Qwen4Words`, `Qwen4Talk`); GitHub'da modelin kendi
  programıyla 11 binden çok metinde ve dört sohbette birebir çıktı. Modelin biçim dosyası okunarak incelendi ve yalnız o özetteyken çalıştırılır.
- **Seçim:** `BrainChoice` onu basamak saymaz: "Otomatik", düşünme seviyesi ve zor soru ona geçmez. Yalnız Dimensity 9500'de (MT6993) görünür.
- **Bellek:** tek beyin. Gemma kapanmadan çip yüklenmez, çip bitmeden Gemma yüklenmez. Android Rick'i bellek yüzünden kapatırsa (D128) o beyin atlanır.
- **Geri düşme:** cevap başlamadan hata olursa soruyu eski beyin cevaplar ve Rick bunu söyler; üst üste iki hatada kullanıcı yeniden seçene kadar bırakılır.
  Resim ve ses her zaman Gemma'dadır.
- **Sınama:** çip burada yok. Sahte beyinli aynı program (`src/chiptest/toy.cpp`) gerçek kanal ve bekçiyle bellek denetçileri altında, birim testinde ve
  sanal telefonda çalışır; yayın APK'larına girmez (`-Pjarvis.chipToy=true`).
- **Bilinmeyen:** gerçek hız, ısı, bellek baskısı ve bu motorla Türkçe. Yalnız telefonda ölçülür; sayı uydurulmaz.

## D170 — PC'de 26B ve 35B için uzman önbelleği, kendi ölçümüyle (sonraki sürüm)

- **İstek (2026-12-31):** "bi yandan da onla uğraşsın, hem 35 için hem de 26B için": PC'deki iki büyük beyin hızlansın.
- **Neden bu ayar:** ikisi de uzmanlardan oluşuyor ve 8 GB karta sığmıyor; sığmayan uzmanları işlemci hesaplıyor. llama.cpp b12977'deki `--moe-cache-mib`
  sık kullanılan uzmanları kartta tutar; `--moe-cache-cpu-share` kartta olmayanların ne kadarını işlemcinin hesaplayacağıdır. Rick ikisini de kullanmıyordu.
- **Burada ölçülen (b12977, Vulkan, yazılımsal ekran kartı, rastgele ağırlıklı küçük uzman model):**
  - Önbellek açıkken olasılıklar, modelin tamamı karttayken çıkanla birebir aynı (40/40, fark 0). İşlemci payı açıkken fark, bugün de olan işlemci–kart
    yuvarlama farkı kadar; ilk seçilen parça 40/40 aynı.
  - `--fit` önbelleği hesaba katıyor: yer dar iken uzman katmanlarını karttan indirip önbelleğe yer açtı, bırakılan pay değişmedi.
  - **Hız burada ölçülemez** (gerçek kart yok). Kazanç ya da kayıp makineye bağlı; llama.cpp'nin kendi belgesi de öyle diyor.
- **Karar:** sabit ayar yok, kullanıcının PC'sinde ölçüm (`ExpertCacheChoice`): önce bugünkü hâl (`DraftChoice` bittikten sonra), sonra 2 GB / %50 ve
  3 GB / %95, her biri 3 cevap, her yüklemede biri. En az %10 hızlıysa kalır. İlk cevabı bugünkü hızın %60'ından yavaşsa ayar hemen bırakılır.
- **Güvenlik:** önbellekle başlamazsa, süreç kapanırsa ya da kart dolarsa `uzman-onbellegi-yok-<id>.txt` yazılır, beyin eski hâliyle açılır.
- Arayüz, dosyalar ve öteki beyinler değişmedi; yeni indirme yok.
- **Ayrılan:** `-lm none` (sabitlenmiş bellek) 16 GB RAM'de ~9 GB'ı kilitler; denenmedi.

## D171 — Muse Glimmer 1.5 ve zor sınav (yalnız sınav, Rick'e girmedi)

- **İstek (2026-12-31):** Glimmer 1.5 sınava girsin; bizim yaptığımız küçültme yolları onda da denensin; açılmayan hâllere çözüm bulunsun; videodaki gibi evrak,
  kod, oyun, video işleme ve görsel soruları eklensin. Hepsi GitHub'da.
- Glimmer 27,9 milyar parametre, uzmansız: uzman budama ve uzman önbelleği (D170) uygulanamaz. Lisansı Apache 2.0. b12977 mimariyi ve DFlash 2 yardımcısını tanıyor.
  Hep düşünür; kalıptaki ad `reasoning_effort` (low / medium / high / xhigh). Sınavda "low", ötekilerin "düşünmeden" hâlinin karşılığı sayıldı.
- Denenen hâller: Ora 2,5 bit (8,9 GB), bartowski IQ2_XXS (8,9 GB), unsloth IQ3_XXS (13,1 GB), budanmış 9984 (mkurman), üç değerli (lavendercomputing, 7,0 GB) ve
  burada Türkçe dersle sıkıştırılan IQ1_M / IQ2_XXS (`exam.yml` "press").
- **Üç değerli hâl:** PrismML'in PTQ1_0 paketi (tür 143) resmî llama.cpp'de yok. `tools/exam/repack.py` aynı değerleri resmî Q2_0 paketine (tür 42) çevirir.
  İki motorun kendi çözme koduyla karşılaştırıldı: 2.560.000 ağırlıkta 0 fark. Dosya büyür (ağırlık başına 1,75 → 2,25 bit).
  Ağırlıkları ayrıca Hadamard dönüşümüyle katlanmış; b12977 bunu yalnız denetlenmiş mimarilerde açar ve Glimmer listede yok. `muse-glimmer.cpp` okundu: bütün
  izdüşümler dönüşümü uygulayan `build_lora_mm`'den geçiyor. Sınavda motor bu tek satır eklenerek derlenir; Rick'in motoru değişmedi.
- **Zor sınav (`hard.py`):** 27 evrak sorusu (doğru cevapları program hesaplar, biçim de sayılır) ve 6 üretim işi (mutabakat, yılan oyunu, video işleme, KDV sayfası,
  dönen küp, SVG). Üretilen program ağsız kafeste çalıştırılıp denetlenir. Denetleyiciler doğru ve bilerek bozuk örneklerle sınandı.

- **Sonuçlar (2027-01-01).** Türkçe sınav 33, evrak 27 soru, üretim 6 iş; hız GitHub'ın ekran kartsız makinesinde (sözcük parçası/sn):

  | Beyin | Dosya | Türkçe | Evrak | Üretim | Hız |
  |---|---|---|---|---|---|
  | Glimmer IQ3_XXS | 13,1 GB | 30 | 27 | 6 | ~0,9 |
  | 26B (Rick'te) | – | 28 | 26 | 5 | 7–13 |
  | Glimmer Ora 2,5 bit | 8,9 GB | 27 | 27 | 6 | 0,7–1,3 |
  | 35B (Rick'te) | – | 26 | 27 | 6 | 4–9 |
  | Glimmer IQ2_XXS | 8,9 GB | 16 | – | – | 0,9–1,6 |
  | Glimmer üç değerli | 7,0 GB | 13 | – | – | 1,9–2,8 |
  | Glimmer budanmış 9984 | 11,8 GB | 4 (26 soruda) | – | – | 0,6–2,8 |

  DFlash 2 yardımcısı 5 soruda yalnız %4 kazandırdı.
- **Sınavın kendi kusurları ve düzeltmesi:** düşünme ve yazma sınırı dardı (26B'nin evrakı, 35B'nin oyunu/küpü/çizimi yarıda kesilmişti): yükseltildi, yalnız o bölümler
  tekrarlandı. Pencere 4.096 → 10.240. Küp denetimi 26B'nin tek piksellik küpünü geçirmişti; artık görünür alan aranıyor. Kalan gerçek hatalar: 26B'nin küpü ve bir WhatsApp
  mesajı. 35B video işini üç denemenin birinde yanlış yaptı (3 yerine 5 saniye).
- **Karar:** Glimmer Rick'e alınmadı. Zor bölümlerde 35B ile aynı, Türkçede birkaç soru önde, ama uzmansız olduğu için kat kat yavaş.
- **Türkçe dersle kendi sıkıştırdığımız hâller:** IQ2_XXS (8,0 GB) ve IQ1_M (7,1 GB). Süre yetmedi (130 dk'da 12 ve 8 soru; uzun uzun düşünüyorlar). Aynı 11 soruda:
  3 bit 9, Ora 6, bizim IQ2_XXS 4, hazır IQ2_XXS 4, üç değerli 0. IQ1_M 8 soruda 0. Türkçe ders bu modelde ölçülür bir kazanç getirmedi; karar aynı.

- **Çok düşünerek Türkçe sınav (2027-01-01, `ask <beyin>-full`):** 33 sorunun hepsi, düşünme sınırı 6.000 parça (Glimmer "high"). Üç beynin iki hâlinin cevapları
  aynı kuralla okunarak düzeltildi:

  | Beyin | Normal | Çok düşünerek | Soru başına ortanca süre (çok düşünerek) |
  |---|---|---|---|
  | 26B | 28 | 32 | 40 sn |
  | 35B | 26 | 29 | 26 sn |
  | Glimmer 3 bit | 31 (30 otomatik) | 30 | 10 dk |

  26B'nin tek hatası: "ağzında bakla ıslanmamak" diye bir deyim yok demesi. 35B Lozan sorusunda yılı bildi ama yanına uydurma bir temsilci adı ekledi (puanlama yalnız
  yıla bakar). Glimmer çok düşününce iki deyimi yanlış anlattı ve İngilizceye çevirmeyi "yalnızca Türkçe yazabilirim" diye reddetti. Her hâl bir kez sınandı; 2–3 puan
  şans olabilir.

## D172 — Çip beyni kapanırken iki program da beklenir

- **Hata (1.31.0'da da var):** 35B'nin motoru iki programdır: biri kapıyı tutar, öteki modeli bellekte taşır. `ChipPhone.stop()` yalnız birincisini bekliyordu; ölçümde
  o 3 ms'de çıkarken ikincisi sürüyordu. İkincisi de kendiliğinden kapanır (kalıcı kalmaz), ama Rick "bellek boşaldı" deyip sıradaki beyni erken yükleyebilirdi.
  Telefon ekranları sınaması 2026-12-31'de yakaladı ("still running: 1"); önceki turda zamanlama denk geldiği için geçmişti.
- **Çözüm:** `EnginePrograms.awaitGone`: iki program da `/proc` listesinden çıkana (belleği geri verene) kadar beklenir; 5 saniyede çıkmayan sonlandırılır.
- Sınama gevşetilmedi. Taklit motor artık gerçeği gibi 0,6 saniye geç kapanır; eski kod sınamadan her seferinde kalır.

## D173 — 26B telefonda: bellek ölçümü (Rick'e girmedi)

- **İstek (2027-01-01):** "Telefon için 26b olması lazım." Eski kayıt "16,9 GB, belleğe sığmaz" diyordu; bu, dosyanın tamamı bellekte durursa doğru.
- **Ölçüm (`tools/exam/phone.py`, GitHub'ın ARM makinesi, 4 Neoverse-N2, resmî llama.cpp b12977, `--no-repack`, dosya diskte, bellek kontrol grubuyla sınırlı):**

  | Bellek | Bütün uzmanlar | 96 uzman | Bütün, kelime başına 6 uzman | 96, 6 uzman |
  |---|---|---|---|---|
  | 12 GB | 8,5 parça/sn, 5 MB/parça | 9,7, 0 | – | – |
  | 10 GB | 7,6, 13 MB | 9,1, 4 MB | 8,5, 10 MB | 9,9, 3 MB |
  | 8 GB | 5,8, 36 MB | 7,3, 21 MB | 7,0, 22 MB | 8,8, 12 MB |
  | 6 GB | 3,9, 91 MB | 4,8, 75 MB | – | – |

  Okunan MB makinenin diskinden bağımsızdır; hız bu makinenindir, telefonda ölçülmedi.
- **6 uzmanla Türkçe:** 33'te 29 (otomatik puan; 8 uzmanla 28). Yani az uzman Türkçeyi bozmadı.
- **Zayıf yanı:** sorunun okunması. 8 GB'da 72 parçalık soru saniyede 8–14 parça okundu ve 1–2,6 GB okuma istedi; uzun sohbette ilk kelime gecikir.
- PC'nin 26B dosyasıyla aynıdır; PC'de varsa telefona kopyalanabilir, yeniden inmez.
- **Sıradaki:** ayrı küçük bir deneme uygulamasıyla telefonda hız, boş bellek ve ısı ölçümü (kullanıcı onayı bekliyor).

## D174 — "Rick 26B Denemesi": 26B'yi gerçek telefonda ölçen ayrı uygulama

- **İstek (2027-01-01):** "Bana şimdi telde deneyeceğimi ver."
- `trial26/`: Gradle'sız, izinsiz, test anahtarıyla imzalı, arm64. Rick'e girmez, yanına kurulur. Dosya, kilit dosyasındaki 26B'nin aynısıdır (SHA-256 denetlenir);
  tarayıcıyla iner ya da PC'deki Rick'ten kabloyla kopyalanır. Uygulama kendine bir kopya çıkarır.
- Motor: llama.cpp b12977 kaynaktan, tek satır değişiklikle (açılışta bütün dosyayı belleğe okuma kapalı). Ayrı program, standart giriş/çıkışla konuşur, yuva (socket) açmaz.
  Uzmanlar seçilir seçilmez hepsi için `madvise(WILLNEED)` istenir; yararı telefonda açık/kapalı karşılaştırılır.
- Ölçülenler: çekirdek sayısı, önden okuma, 8 ve 6 uzmanla hız, ilk kelime, uzun yazıyı okuma, bellek, ısı. Ayrıca düşünerek ya da düşünmeden sohbet.
- Denetim (`trial26.yml`): gerçek 26B ARM makinesinde 8 GB sınırla; öykünücüde 26B'nin ilk iki katmanından yapılmış küçük bir yedekle bütün ekranlar.
- **Bozuk inen dosya (2027-01-01, 1.1):** Kullanıcının tarayıcıyla indirdiği 14,4 GB'lık dosya denetimden geçmedi; 1.0 yalnız "yeniden indirin" diyebiliyordu.
  1.1 dosyayı 8 MB'lık 1722 parçada denetler (`assets/pieces.bin`: her parçanın SHA-256'sının ilk 8 baytı), sağlam parçaları saklar, bozukları adıyla söyler ve
  yalnız onların olduğu küçük bir onarma dosyasını kabul eder. Onarma dosyasını `trial26/repair.py` (sınav akışındaki `repair` satırı) resmî dosyadan çıkarır.
  Her parça listeyle, sonunda bütün dosya tam SHA-256 ile denetlenir. Uygulamanın internet izni yine yok.
- **Dosyadaki delik (2027-01-01):** 1722 parçanın 333'ü bozuktu, 331'i bomboş: tarayıcı ortadaki 2,8 GB'ı indirmeden "bitti" demişti. Parçalar 1 GB'tan küçük üç dosya
  olarak verildi, dosya telefonda onarıldı.
- **Telefondaki sonuç (2027-01-01, vivo X300, Dimensity 9500, 16 GB, Android 17):**

  | Ölçü | 8 uzman | 6 uzman |
  |---|---|---|
  | Hız (dört sorunun ortalaması) | 4,84 parça/sn | 5,74 |
  | İlk kelime (80 parçalık soru) | 8,6 sn | 6–8 sn |
  | 748 parçalık yazıyı okuma | 47,8 sn | – |
  | Ölçümün sonunda, sıcakken | – | 5,22 |

  Bellek yetti (sonda 10,5 GB boş), program kapanmadı. En iyisi 4 çekirdek. Uzmanları önden okutma şart: kapalıyken 0,19, açıkken 4 parça/sn.
  Pil 27,3 → 39,5 derece, ısı durumu 3 (ağır): uzun süre kullanmak telefonu ısıtır.
  6 uzmanlı program cevabında `from PILEX import Image` yazdı (8 uzmanlıda doğru). 6 uzman varsayılan olmamalı.
- Sağlam 26B dosyası artık yalnız deneme uygulamasının içinde. Rick'e eklenirse uygulama dosyayı dışa verebilmeli; kullanıcı yeniden indirmemeli.

## D175 — Resim sınavı ve Qwen3.8 Flash-Next (yalnız sınav, Rick'e girmedi)

- **İstek (2027-01-01):** "Hem PC hem mobilde hem hızlı hem kaliteli hangisi."
- `tools/exam/draw.py`: altı çizim (kişi, Türkçe tabela, davetiye, sayılı nesneler, tramvay, robot kedi) ve iki düzenleme; GitHub'da ekran kartsız, stable-diffusion.cpp.

  | Model | Türkçe yazı | Nesne sayısı | 512, aynı makine | Bellek (512 / 1024) |
  |---|---|---|---|---|
  | Z-Image Turbo (Rick'te) | hepsi doğru | doğru | 419 sn | 3,9 / 4,3 GB |
  | Qwen-Image 2.1 Turbo | bir nokta eksik (1024) | 3 yerine 2 elma | 468 sn | 4,2 / 4,9 GB |
  | FLUX.2 klein (PC'de Rick'te) | hatalı | yanlış | 596 sn | 2,8 / 3,4 GB |
  | FLUX.3 Image Klein (16 adım) | ilk üç resimde doğru | bakılmadı | 2005 sn | 3,2 / – GB |

  Süreler işlemcinindir, ekran kartında sıralama değişebilir. Mage-Flow Turbo iki dosyasıyla da (int8, bf16) bu motorda bozuk çizdi: elendi.
- **Düzenleme:** Qwen-Image yalnız isteneni değiştirdi; klein yağmurlukta pantolonu da kırmızı yaptı. Qwen-Image düzenlerken 7,6 GB (klein 3,8), lisansı ticari
  kullanımda izin istiyor. Saydam arka plan yalnız onda.
- **Karar:** çizim Z-Image'da, PC'de düzenleme klein'da kalır. Uygulama değişmedi.
- **Qwen3.8 Flash-Next:** Türkçe sınavda 27/33, 68 GB, GitHub'da 0,8–2,4 parça/sn. 26B (28) ve 35B (26) ile aynı düzeyde, kat kat büyük: alınmadı.

## D176 — 26B Rick'in telefonunda, yalnız siz seçince (1.32.0)

- **İstek (2027-01-01):** "Evet hazırla ve ver." Ölçüm (D174): 4,84 parça/sn, okuma yaklaşık 15 parça/sn, pil 39,5 derece.
- **Motor:** denemedeki program (`androidApp/src/main/expert`, llama.cpp b12977) Rick'in yanında `librick26.so` olarak çalışır; deneme uygulaması da aynı kaynaktan
  derlenir. 8 uzman, 4 çekirdek. İnterneti yoktur, Rick kapanınca kapanır.
- **Kısa talimat:** Rick'in olağan talimatı yaklaşık 1500 parça; bu hızda ilk kelime bir buçuk dakika sürerdi. 26B kendi birkaç satırlık talimatını alır, düz yazı
  yazar; `ExpertReply` bunu yazılırken sahnelere ve ayrıntıya çevirir. Araç çağıramaz; Wikipedia ve belge aramasını eskisi gibi Rick önceden yapar.
- **Düşünme işareti:** `<|think|>` yokken gerçek 26B açık bırakılan düşünceyi hemen kapattı (53138771231). İşaret Rick'in sohbetinde hep durur, düşünmesi gerekmeyen soruya boş düşünce
  verilir; böylece talimat değişmez ve yeniden okunmaz.
- **Sohbet:** program okuduğunu aklında tutar, yeni soruda yalnız yeni sözler okunur. Kullanıcının yazdığı `<|turn>` gibi işaretler yalnız harftir.
- **Yan işler yok:** iç meclis, modelle hafıza çıkarma ve sohbet özeti bu beyinle yapılmaz (`LlmEngine.slow`); kurallı hafıza çalışır.
- **Isı:** Android "sıcak" derse (3) ekranda yazar; "çok sıcak" derse (4) soruyu soğuyana kadar normal beyin cevaplar, 26B seçili kalır.
- **Dosya:** PC'deki 26B ile aynı (aynı SHA-256). "Dosyadan yükle" artık özeti o cihazın listesinde arar. Arm64, `dotprod` + `i8mm` ve 12 GB üstü bellek yoksa hiç görünmez.
- **Sınanmayan:** Rick'in içindeki gerçek hız ve ısı. Motorun kendisi gerçek 26B ile GitHub'daki ARM makinesinde 8 GB bellekte sınanır.
