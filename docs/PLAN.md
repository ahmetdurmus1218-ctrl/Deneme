# Jarvis — Plan ve durum

Kaynak görev: [`CLAUDE.md`](../CLAUDE.md). Her aşama çalışan bir GitHub Release ile biter.
İşaretler: `[x]` bitti · `[~]` kısmen / sonraki aşamaya taşındı · `[ ]` yapılmadı.

## Şimdi — Qwen4 35B telefonun yapay zekâ çipinde (D169, kullanıcı: "Tamam ver")
- [x] 25 beyin sınandı, rapor kullanıcıya verildi (2026-12-31).
- [x] Rick Çip Denemesi 1.1 (D168): telefonda beş adımın beşi de geçti, 35B motorunun yolu açık.
- [x] Rick Çip Denemesi 1.2: 35B'nin tek dosyası telefonda açıldı ve doğru çalıştı.
- [x] Onaylandı (2026-12-31): 35B, Rick'in içinde isteğe bağlı dördüncü beyin.
- [x] Motor Rick'in yanında ayrı program olarak derlenir; konuşma bir soket dosyasından geçer, sohbet diske yazılmaz.
- [x] 641 + 1 dosyalık indirme (Kapı): kaldığı yerden sürer, her parça iki kez denetlenir.
- [x] Sözcük parçalayıcı ve sohbet biçimi modelin kendi programıyla birebir (GitHub'da 226 bin sözcüklük gerçek listeyle).
- [x] Beyin ve Modeller ekranlarında satır; "Otomatik" onu hiç seçmez; çökerse eski beyin cevaplar.
- [x] Sanal telefonda taklit motorla sınama ve gerçek dosyaların ilk parçalarının inmesi; tam CI yeşil (77f9e80, çalışma 53021711987).
- [x] Ekran görüntüleri gönderildi, kullanıcı v1.31.0 yayınını onayladı (2026-12-31).
- [ ] Yayından sonra: özet, imza ve izin denetimi; 1.30.0'ın üstüne güncelleme sınaması (önceki turlar 1.27.0 ile yapılmıştı).
- [ ] Telefonda ilk ölçüm: gerçek hız, ısı, bellek ve Türkçe.
- [x] PC'de 26B ve 35B için uzman önbelleği (D170): kod ve testler hazır, yayınlanmadı.
- [ ] Çip beyni kapanırken iki program da beklenir (D172): düzeltildi, tam GitHub sınaması geçti (53043328871); sonraki sürümde.
- [x] Glimmer 1.5 sınavı ve zor sorular (D171) bitti; Rick'e alınmadı. Sıradaki: 1.32.0 (D170 + D172) için kullanıcı onayı.
- [x] 26B telefonda (D173, D174): kullanıcının telefonunda çalıştı (4,84 parça/sn, ilk kelime 8,6 sn, 39,5 derece). Çok düşünerek Türkçe sınav (D171): 26B 32, 35B 29.
- [x] 26B, Rick'in telefonunda isteğe bağlı beyin (D176); kullanıcı onayı: "Evet hazırla ve ver" (2027-01-01). Deneme uygulaması 1.2 sağlam dosyayı Rick'e verir, yeniden indirme yok.
- [x] v1.32.0 yayında (2027-01-01): özetler, imza (1.31.0 ile aynı) ve izinler denetlendi; gerçek 26B denemesi geçti (53139436576). Tam CI 53139436672: sanal telefonun "screens" bölümü dışında hepsi geçti. O bölümde iki kez sanal telefonun kendisi kapandı (uygulama değişmeden 53112358886'da da olmuştu); ekran gezisi ayrı, taze bir sanal telefona ("places") alındı. 53149459094: "screens" ve güncelleme testi geçti; "places" ve "downloads" bölümlerinde sanal telefonun süreci yine kapandı, neden artık kaydediliyor ve bölüm yeni bir sanal telefonda baştan çalışıyor. 53154325928: hepsi geçti ("places" ikinci sanal telefonda; ilkinin süreci çekirdek kaydında iz bırakmadan kapandı, neden bilinmiyor).
- [ ] Yayından sonra: 26B'nin Rick içindeki gerçek hızı ve ısısı kullanıcının telefonunda görülecek.
- [x] Resim sınavı (D175): Z-Image kalıyor. Mage-Flow doğru dosyayla da bozuk çizdi, elendi.
- [x] `anAnswerIsCopied` testi bir kez düştü (eef2f69), aynı kodla 53133900751'de geçti: zamanlama (yazı iki saniye durur, testin kendi saati beklerken ileri gidiyordu). Test artık saati durdurup bakıyor.
- [ ] D170'in kazancı kullanıcının ekran kartında ölçülecek; sonraki sürüm onayı.
- [ ] Onay bekliyor: 26B'nin 96 uzmanlı küçük hâli (önce daha uzun sınav, sonra eldeki dosyadan üretme).
- [ ] Onay bekliyor: beş küçük düzeltme (yerel komutta sohbetin yeniden okunması, "Otomatik"te beynin hemen bırakılması, PC cevabının geç seslendirilmesi,
      telefondan PC'ye giden soruda önceki sohbetin olmaması, takvimin "Cuma"yı anlamaması).

## Bölüm 0 — Hazırlık
- [x] Görev metni `CLAUDE.md` olarak kaydedildi.
- [x] Bu plan dosyası.
- [x] Kütüphane sürümleri resmi kaynaklardan (Maven Central, Google Maven, Gradle Plugin Portal) `tools/probe.py` ile CI'da doğrulandı ve `gradle/libs.versions.toml` dosyasına sabitlendi.
- [x] Model/ikili dosya kaynakları `tools/lock-models.py` ile çözüldü, `models.lock.json` CI'da üretilip commit'lendi.

## v0.1 — İskelet, CI, sahte LLM, sihirbaz ve onay
- [x] Repo yapısı: `:core` (KMP), `:ui` (Compose Multiplatform), `:androidApp` (Kale), `:gate` (Kapı), `:desktopApp` (Windows), `tools/`.
- [x] `:core`: Türkçe normalizasyon, hazır komut yönlendiricisi (saat, tarih, alarm, zamanlayıcı, uygulama açma, sus, hesap, birim), karmaşıklık puanı, sahne JSON modeli + akışlı ayrıştırıcı, doğrulama (TR/EN sayı yazımları, alıntılar, "kaynak yok"), güvenli hesap makinesi, birim çevirici, araç kayıt defteri (en fazla 5 tur, paralel), prompt-injection tarayıcı, sistem prompt'u (sabit kısım başta, tarih/hafıza sonda), hafıza arayüzü (500 kayıt sınırı, tekrar ayıklama), model kayıt defteri, indirme politikası (alan adı + uzantı + boyut + SHA-256), sahte LLM.
- [x] `:core` birim testleri (doğrulama, ayrıştırıcı, yönlendirici, araçlar, politika, asistan akışı).
- [x] `:ui`: HUD çekirdeği (nefes alan / dinlerken mikrofon seviyesine, konuşurken titreşen Canvas animasyonu), sahne kartları, altyazı, kaynak çipleri, Sohbet (yazı + bas-konuş), Kurulum sihirbazı, Onay ekranı, Modeller, Hafıza, Ağ kayıt defteri, Ayarlar.
- [x] Kale: INTERNET izni yok (manifest'te `tools:node="remove"`, CI'da `tools/check-no-internet.sh` APK'yı aapt2 ile denetler). Sistem STT (`createOnDeviceSpeechRecognizer`, tr-TR) ve sistem TTS (yalnızca ağ gerektirmeyen Türkçe ses). Biyometrik/PIN onayı (`BIOMETRIC_STRONG or DEVICE_CREDENTIAL`). Alarm/zamanlayıcı/uygulama açma Intent'leri. "Dosyadan yükle" + SHA-256 kontrolü, kilitte yoksa iki ayrı onay.
- [x] Kapı: imza seviyesinde `GATE` izniyle korunan Messenger servisi, yalnızca kilitli öğeler, HTTPS + alan adı izin listesi (her yönlendirmede), OkHttp sertifika sabitleme, uzantı listesi, kesin boyut sınırı, Range ile devam, SHA-256. Dosya Kale'nin `ParcelFileDescriptor`'ına yazılır; Kale özeti kendisi yeniden hesaplar.
- [x] PC: Compose Desktop, gömülü JRE'li MSI (jpackage), `%LOCALAPPDATA%\Jarvis`, aynı politika ve sabitleme kurallarıyla yerleşik `jarvis-kapi` indiricisi, Windows SAPI (Türkçe ses kuruluysa).
- [x] CI: `ci.yml` (testler, lint, APK + MSI derleme, Kale izin denetimi, `:core` ağ API yasağı, kilit şema kontrolü), `release.yml` (`v*` etiketi → APK'lar + MSI + SHA256SUMS), `lock-models.yml`, `probe.yml`.
- [x] Sertleştirme turu (oturum 1, "max" inceleme): güvenilmeyen veriden sonra yan etkili araç engeli, araç hatalarına dayanıklılık, yazıyla sayılar ve nezaket sözcükleri, uygulama adı düzeltmesi (Spotify'ı), yarıda kesilen tur, JSON sohbet geçmişi, onay reddi sebebi, Kapı bağlantı zaman aşımı, iki ayrı URL ayrıştırıcısıyla host kontrolü, 206/416 işleme, kenardan kenara ekran/klavye boşlukları.
- [x] Testler: çekirdek (60+), Kapı indirme mantığı ve sertifika pinleri (gerçek kök sertifikalarla), PC indiricisi (yerel HTTP sunucusuyla), arayüz denetleyicisi, PC arayüzü baştan sona (ekran görüntülü), Android emülatöründe uçtan uca gerçek indirme.
- [x] CI tamamen yeşil: birim testleri, Android lint, APK'lar, "Kale'de İnternet yok" denetimi, PC arayüz gezintisi, Windows MSI ve Android emülatöründe uçtan uca test (Kapı üzerinden gerçek indirme + iki kez SHA-256).
- [x] `v0.1.0` yayımlandı: https://github.com/ahmetdurmus1218-ctrl/Deneme/releases/tag/v0.1.0 (jarvis.apk, jarvis-kapi.apk, Jarvis-Setup-0.1.0.msi, models.lock.json, SHA256SUMS.txt). Bu oturumdan etiket gönderimi engelli olduğu için sürüm `.github/release-request` dosyasıyla tetiklendi; sonraki sürümlerde bu dosyaya yeni etiketi yazmak yeterli.

## v0.1.1 — Gerçek telefonda bulunan indirme hataları
- [x] Grup başına tek indirme düğmesi, indirmeler sırayla (aynı dosya iki kez indirilmez — ENOENT hatası).
- [x] Bağlantı koptuğunda kaldığı yerden otomatik yeniden deneme (4 deneme).
- [x] Kapı indirme sırasında ön plan servisi (bildirimli), ekran kapansa da sürer.
- [x] `v0.1.1` yayımlandı: https://github.com/ahmetdurmus1218-ctrl/Deneme/releases/tag/v0.1.1

## v0.2 — Gerçek LLM
- [x] Android: LiteRT-LM (`com.google.ai.edge.litertlm:litertlm-android` 0.19.0) + Gemma 4 E4B, RAM < 12 GB ya da yükleme hatasında E2B; GPU → CPU geri dönüşü; akışlı çıktı; düşünme modu (desteklenmezse onsuz yeniden dener).
- [x] PC: llama.cpp `llama-server` (Vulkan, b12038 kilitli) alt süreç, `127.0.0.1` + boş port, OpenAI uyumlu akışlı uç nokta (SSE), pencere kapanınca alt süreç ağacı kapanır; Qwen 3.5 9B Q4_K_M (varsayılan), alternatif Gemma 4 E4B GGUF; düşünme modu (`enable_thinking`).
- [x] Ayarlar'daki model seçimi etkin; kurulu model yoksa sahte modele dönülür ve bu ekranda yazar.
- [x] Testler: motor seçici / akış biçimi (çekirdek), llama-server istemcisi yerel sahte sunucuyla, zip-slip reddi, PC model seçimi.
- [ ] Gerçek cihazda Gemma 4 ve RX 6600'de Qwen ile performans ölçümü (kullanıcı geri bildirimiyle).
- [x] `v0.2.0` yayımlandı: https://github.com/ahmetdurmus1218-ctrl/Deneme/releases/tag/v0.2.0

## v0.2.1 — Mikrofon düzeltmesi (gerçek telefondan geri bildirim)
- [x] Mikrofon düğmesi: dokun-konuş (sessizlikte kendisi durur) + basılı tutarak konuşma.
- [x] Android 13+: Türkçe cihaz içi ses paketi kontrolü, onaylı "Türkçe ses paketini indir" düğmesi (sistem indirir, ağ kaydına yazılır).
- [x] Anlaşılır Türkçe hata mesajları; meşgul/kopan tanıyıcıda otomatik yeniden deneme.
- [x] `v0.2.1` yayımlandı: https://github.com/ahmetdurmus1218-ctrl/Deneme/releases/tag/v0.2.1

## v0.2.2 — Mikrofon: Jarvis'in kendi ses tanıması (Whisper, v0.4'ten öne alındı)
- [x] Emülatörde teşhis: telefonun servisi "var" diyor, Türkçe'yi desteklemiyor, dinleme 30 ms'de hata 11 ile kapanıyor.
- [x] Android: Whisper small (sherpa-onnx 2.0.1, AAR GitHub'dan SHA-256 sabitli), AudioRecord, konuşma sonu algılama (çekirdekte, testli).
- [x] Sohbet ekranında tek dokunuşla "Jarvis'in ses tanımasını indir"; telefon Türkçe'yi desteklemiyorsa açıkça söylenir.
- [x] İndirmeler sekme değişince iptal olmuyor (yükleyicinin kendi kapsamı); onay istemi ana iş parçacığında.
- [x] Emülatör testi: mikrofon → teklif → 3 dosya tek onay → cihazda Türkçe kaydın Whisper ile çözülmesi → Whisper'lı mikrofon.
- [x] `v0.2.2` yayımlandı; jarvis.apk 146 MB çıktığı için `v0.2.3`'te CPU türüne göre ayrı APK + sıkıştırılmış yerel kütüphaneler: 51 MB. https://github.com/ahmetdurmus1218-ctrl/Deneme/releases/tag/v0.2.3
- [ ] PC'de Whisper (sherpa-onnx JNI) — v0.4.
- [ ] Piper (Türkçe ses): sherpa-onnx 2.0 espeak-ng'yi çıkardı; Türkçe fonem dönüştürücü gerekiyor (bkz. D22) — v0.4.

## v0.2.4 — Yeni arayüz, PC mikrofonu, sohbet modu
- [x] Sahne tasarımı: canlı çekirdek, durum, daktilo altyazı, cam kartlar, sayaç sayılar, geçmiş görünümü, durum çubuğu.
- [x] Sohbet modu (eller serbest), testli.
- [x] PC'de Whisper mikrofon (Windows'ta CI testiyle doğrulandı).
- [x] `v0.2.4` yayımlandı: https://github.com/ahmetdurmus1218-ctrl/Deneme/releases/tag/v0.2.4
- [ ] Sıradaki arayüz adımları: kamera ile el/yüz takibi ve efektler (kullanıcı kararı bekleniyor), Mark 1/Mark 2 gibi yoğunluk seçeneği.

## v0.3 — Bilgi
- [x] Android: java-libkiwix 2.7.0 (yalnızca ZIM okuyucu yerel kütüphaneleri paketlenir) ile Wikipedia ZIM araması/okuma (`wiki_ara`, `wiki_oku`); emülatörde gerçek bir Wikipedia ZIM'iyle test.
- [x] PC: `kiwix-serve` (3.8.1 kilitli) 127.0.0.1'de alt süreç; /suggest, /search?format=xml, /raw; PC'de ZIM indirilince kiwix-tools da gelir. Gerçek kiwix-serve ile test (yerelde 3.5.0, CI'da Windows 3.8.1).
- [x] Belge içe aktarma (PDF/TXT/MD), parçalama, Türkçe BM25 (5 harf kök), `belge_ara`; Hafıza ekranında "Belgelerim".
- [x] Aksiyon araçları (`alarm_kur`, `zamanlayici`, `uygulama_ac`) telefonda modele açık; Wikipedia/belge okunduktan sonra reddedilir (testli); arama/mesaj uygulamaları için onay.
- [x] Kaynak çipleri ve doğrulama Wikipedia/belge cevaplarında çalışıyor.

## v0.3.x — Kamera (kullanıcının halilozat/jarvis örneği, internetsiz)
- [x] CameraX + MediaPipe Tasks Vision: el (21 nokta) ve yüz takibi telefonda; modeller kilitli, SHA-256'lı.
- [x] Hareketler (açık el, yumruk, başparmak, zafer, işaret, çimdik), gerçek MediaPipe fotoğraflarıyla test.
- [x] "Bu ne? / Oku / ☕ Fal" görme modeliyle (Gemma 4 görme, PC'de llama-server --mmproj); PC'de ekran ve resim.
- [x] Emülatör testi bir çökmeyi yakaladı: kamerası olmayan cihazda CameraX hata atıyordu; artık ekranda yazıyor.

## v0.4 — Ses ve hafıza
- [x] Whisper small: Android (v0.2.2) ve PC (v0.2.4).
- [x] Piper tr_TR-dfki-medium: kendi Türkçe fonem dönüştürücümüz (espeak-ng kuralları, D29), sayılar yazıyla; telefonda ve PC'de. Doğrulama: Jarvis cümleyi söylüyor, Whisper dinliyor — emülatörde ve Windows'ta "Merhaba efendim, Cervis hazır. Saat 14.35".
- [x] Şifreli, kalıcı hafıza: AES-256-GCM (Android Keystore anahtarı / Windows DPAPI ile korunan anahtar), hafıza, belge dizini, kitaplık, ayarlar ve ağ kaydı şifreli (D30).
- [x] Bilgi çıkarımı: her cevaptan sonra arka planda, yalnızca kullanıcının kendi sözünden (kurallar + yerel model), "HAFIZAYA EKLENDİ" bildirimi.

## v0.5 — Son rötuşlar
- [x] PC güvenlik duvarı: ilk açılışta tek UAC ile Jarvis.exe, jarvis-kapi.exe ve bin altındaki her program için dışarı çıkış engeli; indirmede UAC ile yalnızca kapi kuralı en fazla 10 dakika kalkar, oturum bitince geri gelir ve yeni açılan programları da engeller (D31). Windows CI'da gerçek kuralla curl kopyası engelleniyor, kapı açılıyor, kapanıyor, süre dolunca kendiliğinden kapanıyor.
- [x] Ayrı `jarvis-kapi.exe` başlatıcısı (yalnızca kilit kimliği kabul eder), MSI'da olduğu CI'da denetleniyor.
- [x] HUD: Mark 1 / Mark 2 (yoğun HUD, gerçek sayılar, çevrimdışı gün doğumu/batımı).
- [x] Belgelerin son hali (README, değişiklik notu).
- [x] `v0.5.0` yayımlandı: https://github.com/ahmetdurmus1218-ctrl/Deneme/releases/tag/v0.5.0 (jarvis.apk 80 MB, jarvis-kapi.apk 8 MB, Jarvis-Setup-0.5.0.msi 110 MB — içinde jarvis-kapi.exe, models.lock.json, SHA256SUMS.txt).

## Ek — halilozat/jarvis özellikleri (internetsiz karşılıkları)
- [x] El kontrolü: ateş + kıvılcım, iki elde mühür halkaları, çimdikle gezegen (Satürn, Dünya, Mars, Jüpiter, Ay, Güneş; taşınır, eğilir, bırakınca süzülür/fırlar, iki elle büyür), yumruk→açık el patlatma ve enerji dalgası + ekran sarsıntısı, iki işaret parmağı arasında şimşek, tek parmakla ışık izi; basılı tutma halkalı kontroller (👍 dinle ya da Türk kahvesi, ✌️ bu ne?, ✊ sus); efektler tek tek kapatılabilir; kamerasız demo; "Jarvis, Mars yap".
- [x] Yüz HUD kilidi (algılama, tanıma değil): en yakın yüz KİLİTLENİYOR → AD · TANINDI · YETKİ: TAM, diğerleri KİŞİ · TANIMLANMADI; dakikada en fazla bir selam.
- [x] Kahve falı (fincan fotoğrafı, görme modeli, "bilim değil" uyarısıyla).
- [x] Akıllı ev simülasyonu: iki ışık, Türk kahve makinesi, filtre kahve; sesli komutlar, Ev paneli, bildirim.
- [x] Uyku modu ve iki alkışla uyanma (+ "uyan Jarvis"), gizli ritim, kalibrasyon, sistem kontrollü uyanış sekansı.
- [x] Kitaplık: sesle ekleme/not/alıntı/sayfa/bitirdim, raf fotoğrafından ekleme, Jarvis'in kitap defteri (benzerler yalnızca kullanıcının rafından), öneriler kendi kitaplarından.
- [x] Mark 2 yoğun HUD.
- [x] Temalar (7 palet, açık tema dahil), yazı boyutu, hareketi azalt; ☰ menüsü.
- [x] Yapılacaklar listesi (sesle) ve internetsiz günlük brifing ("aydınlat beni"nin cihaz içi karşılığı).
- [~] İnternet gerektirenler bilinçli olarak yok: haber brifingi, piyasa, hava durumu, YouTube, Home Assistant, ElevenLabs, ikinci cihazı kamera yapma (D32).
- [~] Kamerada kitaplığa uzanıp kitabı "çekme" AR animasyonu yok; raf fotoğraftan okunuyor.

## v1.0 — Rick
- [x] Ad: Jarvis → Rick (R.I.C.K), güncelleme eski uygulamanın üstüne kurulur, veriler kalır (D33).
- [x] Sesli cevap gelmiyorsa nedeni ve tek dokunuşla Piper sesi; model sesinin olduğunu biliyor.
- [x] Dar / büyük yazılı telefon ekranında sohbet çubuğu ve başlık taşmıyor.
- [x] İndirmeden önce cihazda arama (PC: eski klasör, İndirilenler, HF/LM Studio/Ollama, eklenen klasörler; telefon: seçilen klasör), SHA-256 ile (D34).
- [x] Modeli beklemeden cihaz komutları: fener, ses, müzik, ayar panelleri, pil, arama/mesaj hazırlama, yol tarifi; PC'de ses/medya tuşları, ayar sayfaları, Başlat menüsünden program açma, alarm ve zamanlayıcı (D35).
- [x] "Deneme modu" kaldırıldı; dil modeli yoksa sohbette "Rick'in beynini kur" (D36).
- [x] Alkıştan sonra "uyan": ses tanıma uyurken yüklenir, 9 sn yarışı kalktı, ekranda durum, esnek uyanma sözü.
- [x] Kendini geliştirme: düzeltmelerden ve 👍/👎'den öğrenme, boştayken internetsiz Wikipedia'dan kaynaklı not defteri, brifingde "okuduklarım", Hafıza ekranında liste ve anahtar (D37).
- [x] `v1.0.0` yayımlandı: https://github.com/ahmetdurmus1218-ctrl/Deneme/releases/tag/v1.0.0 (rick.apk 80 MB, rick-kapi.apk 8 MB, Rick-Setup-1.0.0.msi 110 MB, models.lock.json, SHA256SUMS.txt).

- [x] `v1.0.1` yayımlandı: Piper medya sesinden çalıyor (USAGE_ASSISTANT bazı telefonlarda duyulmuyordu), sessizlik nedeni sohbette, Ayarlar → 🔊 Sesi dene. https://github.com/ahmetdurmus1218-ctrl/Deneme/releases/tag/v1.0.1

## v1.1 — hızlı, sesli, soran Rick
- [x] Model ve ses tanıma uygulama açılınca yükleniyor; telefonda GPU önceliği, görme yalnızca gerektiğinde (D39).
- [x] Daha kısa istem (geçmiş, hafıza), sohbette detay/kaynak yok, PC'de prompt önbelleği; hafıza için ikinci model çağrısı yalnızca gerektiğinde ve Rick konuşmayı bitirince.
- [x] Ses: yüksek öncelikli ses iş parçacığı, ses odağı, kısık medya sesini açma.
- [x] İnsancıl üslup; sohbetteki ihtiyaçlar için "…ayım mı?" teklifleri, sesle ya da düğmeyle evet/hayır.
- [x] Kütüphanede yoksa internette (tr.wikipedia.org) bakmayı teklif; her arama için ayrı onay, yalnızca arama metni gider, Kapı 1.1 / rick-kapi (D38).
- [x] Testler: canlı tr.wikipedia.org sertifika sabitleme testi (Kapı + rick-kapi); emülatörde teklif + "Hayır", "Evet" → PIN → Kapı → Wikipedia → kaynaklı cevap → Ağ kaydı. CI'nın tamamı yeşil.
- [x] `v1.1.0` yayımlandı: https://github.com/ahmetdurmus1218-ctrl/Deneme/releases/tag/v1.1.0 (rick.apk 80 MB, rick-kapi.apk 8,6 MB, Rick-Setup-1.1.0.msi 110 MB).

## v1.2 — her yoldan yapan Rick
- [x] "YouTube'dan / Spotify'dan … aç / çal", "… şarkısını çal", "Google'da … ara": arama o uygulamaya ya da tarayıcıya aktarılır, Ağ sekmesine yazılır; ne açılacağı söylenmediyse "Hangisini?" (D40).
- [x] "internette … ara", "online ol, onay verdim, bak": doğrudan onaya gider (her aramada parmak izi/PIN); "onay verdim bak" gibi cümleler evet sayılır.
- [x] Kapı yoksa / cevap vermezse nedeni söylenir ve tarayıcıda Google araması teklif edilir; hava, döviz, maç gibi anlık sorularda da.
- [x] "Ahmet'i ara", "Ahmet'e telefon et", "annemi ara": arama gerçekten başlıyor (CALL_PHONE), rehberde ad biçimleri ("annemi" → "Anne") (D41).
- [x] Ayarlar → Rick'in sesi: kadın / erkek, telefonun internetsiz Türkçe sesleri (daha doğal) dinlenip seçiliyor, "Telefona ses ekle" (D41).
- [x] Testler: çekirdek (komut ayrıştırma, evet/hayır, internet komutları, arama ve rehber eşleştirme), denetleyici (onay cümlesi, Kapı yokken tarayıcı, YouTube ve "Hangisini?"), PC tarayıcı adresleri, emülatörde "Online ol onay verdim bak" → PIN → Wikipedia ve "Youtubedan … ac".
- [x] `v1.2.0` yayımlandı: https://github.com/ahmetdurmus1218-ctrl/Deneme/releases/tag/v1.2.0 (rick.apk 81 MB, rick-kapi.apk 8,6 MB, Rick-Setup-1.2.0.msi 111 MB). CI'nın tamamı yeşil; emülatörde YouTube'a aktarma ve "Online ol onay verdim bak" → Wikipedia çalıştı.
- [ ] Sıradaki (kullanıcı onayı bekliyor): Erişilebilirlik hizmetiyle başka uygulamaların ekranlarını kullanma (bankalar engelli listede); gerçek telefonda arama ve ses seçimi geri bildirimi.

## v1.3 — karşısında biri varmış gibi
- [x] Canlı yüz: göz kırpma, bakış, nefes, dinlerken dikkat, düşünürken yukarı bakma, konuşurken ağız, uykuda "zzz" (D42).
- [x] Ekranda Rick (Android): her uygulamanın üstünde yüz; dokun konuş, basılı tut aç, sürükle taşı; uyuyunca iki alkışla uyanır, günaydın der, haberleri sorar.
- [x] PC'de her zaman üstte küçük yüz penceresi.
- [x] Günün haberleri: BBC Türkçe RSS, Kapı / rick-kapi üzerinden, her okumada onay, Ağ kaydı; uyanınca teklif.
- [x] El ile yönetim her yerde: ☰ → El ile yönet (köşede kamera, uygulamada imleç, havada dokunuş, sayfa kaydırma); müzikte şarkı geçirme, durdurma, ses; ekranda Rick ile başka uygulama öndeyken de (D43).
- [x] Asla takılı kalmamak: ✌️ / "geri" / geri tuşu bir adım geri; 👋 / ✋✋ / "ana ekran" her şeyi kapatır; "aşağı/yukarı kaydır"; uzun düşünme ve açık kalan mikrofon kendiliğinden biter.
- [x] Hava kontrolü: ☝️ imleç, 🤏 ya da bekleterek tıkla, 🤏↕ kaydır, 🤏⟲ döndür, ✋⇆ savurarak kart değiştir; kamerada Evet/Hayır ve komut düğmeleri (D43).
- [x] Testler: hava imleci (tıklama, bekletme, kaydırma, döndürme, savurma), havada tıklama kaydı, yüzün her hâlinin ekran görüntüsü; haber ayrıştırma ve tetikleyiciler, denetleyicide haber akışı, Kapı ve PC'de canlı BBC sertifika testi, emülatörde haber (PIN) ve ekranda Rick (pencere, dokunma, basılı tutma).
- [x] `v1.3.0` yayımlandı: https://github.com/ahmetdurmus1218-ctrl/Deneme/releases/tag/v1.3.0 (rick.apk 81 MB, rick-kapi.apk 8,6 MB, Rick-Setup-1.3.0.msi 111 MB). CI'nın tamamı yeşil; emülatörde canlı BBC Türkçe başlıkları, El ile yönet katmanı, ekranda Rick (pencere, dokunma, basılı tutma).
- [x] v1.3.1: yüz yerine tepkilere göre insan gibi hareket eden canlı kıvılcım simgesi, El ile yönet tam ekran (kamera Rick'in arkasında, imleç parmak ucunda), kamera ekranında KONTROL / EFEKTLER kiplerinin ayrılması ve düğmeye yapışan imleç (D44).
- [x] `v1.3.1` yayımlandı: https://github.com/ahmetdurmus1218-ctrl/Deneme/releases/tag/v1.3.1 (CI ve emülatör testi yeşil).
- [x] v1.4.0: diğer uygulamalarda el kontrolü (erişilebilirlik, izin listesi; banka/WhatsApp asla), arama güvenliği, kilit ekranı kuralı, dokunma tuzağı koruması, arka plan kamerasının 10 dk sonra kapanması, 5 seçilebilir görünüm (D45).
- [x] `v1.4.0` yayımlandı: https://github.com/ahmetdurmus1218-ctrl/Deneme/releases/tag/v1.4.0 (CI, Windows ve emülatör yeşil; emülatörde erişilebilirlik servisi bağlandı).
- [x] v1.4.1: bilinçli 🤏 tıklama (üstünde durmak tıklamaz), kamera ekranında fener ve kısayol düğmeleri kaldırıldı, küçük ✨ efekt düğmesi, alkış uyanıkken de, YouTube'da doğrudan oynatma (D46).
- [x] `v1.4.1` yayımlandı: https://github.com/ahmetdurmus1218-ctrl/Deneme/releases/tag/v1.4.1 (CI, Windows ve emülatör yeşil).
- [x] v1.4.2: büyük Wikipedia indirmesi ekran kapanınca kopmuyor (Kapı uyanıklık kilidi), ilerledikçe kaldığı yerden sürekli devam ediyor, Rick indirme boyunca ön planda kalıyor (D47).
- [x] `v1.4.2` yayımlandı: https://github.com/ahmetdurmus1218-ctrl/Deneme/releases/tag/v1.4.2 (CI, Windows ve emülatör yeşil).
- [ ] Kullanıcının yapması gereken: kendi imza anahtarını GitHub secret olarak eklemek (README → İmzalama).
- [x] v1.5.0 (kod): eller serbest dinleme ("Rick, …", iki alkış, Rick'in sorusuna adsız cevap), el kontrolü ekranının toparlanması (D48).
- [x] v1.5.0: CI baştan sona yeşil (Android, Windows, emülatör; koşu 43336992717). Ekran görüntüleri kullanıcıya gösterildi.
- [x] v1.5.0: yayımlandı (6d98c3e).
- [x] v1.5.1: gerçek göz; kullanıcı APK istedi ("APK ver hadi") → `.github/release-request` → `v1.5.1`.
- [x] v1.5.2: göz hızı (göz bebeği önbelleği, görünüş değişmeyince çizim yok); emülatör yeşil (koşu 43574796122).
- [x] v1.5.3: gerçek erkek gözleri (Mixkit video kareleri, tools/rick-eye/video_eyes.py), açılınca hemen dinleme, alkış testi (ClapWakeTest) ve 1,1 sn alkış aralığı; emülatör yeşil (koşu 43635281707). Depo herkese açık (Actions dakikaları); sürüm test anahtarıyla imzalı.
- [x] Yeni ana ekran (kod): kullanıcı A'yı seçti ve hepsinin eklenmesini istedi → cam küre varsayılan, HUD çekirdek / dalga halkası / robot yüz seçenek; çizgi simgeler, dinleme anahtarı, ses çubukları (D49).
- [ ] Yeni ana ekranın CI ekran görüntüleri kullanıcıya gösterilecek.
- [x] Gerçek göz (kod): kullanıcının seçtiği kamu malı göz fotoğrafı, ışığa duyarlı göz bebeği, gerçek kapalı göz fotoğrafından göz kırpma; varsayılan görünüm (D50).
- [x] Gerçek gözün CI ekran görüntüsü (33-gercek-goz) kullanıcıya gösterildi; kapak köşe düzeltmesi, çerçevesiz kenar, çizim hızı (göz yalnızca kıpırdarken çizilir).
- [x] v1.6.0 (kod): HAS_Disk fikirleri telefonda (D51): 📚 kitaplar (MDWiki, iFixit TR, Appropedia, Vikikitap TR) tek
  kütüphanede, 🆘 acil durum ekranı (düğme, ☰, sesli komut), indirmeden önce yer kontrolü ve az yer uyarısı. Kilit
  artık mevcut öğeleri koruyor (`--keep`). Core, UI ve masaüstü testleri yerelde yeşil.
- [x] v1.6.0: `lock-models` yeni kitapları kilide yazdı (Wikipedia 2026-09 korundu); MDWiki'nin resimsiz sürümü yok, resimli seçildi.
- [x] v1.6.0: İngilizce kitaplar için Türkçe → İngilizce arama terimleri (`SearchTerms`, kullanıcı kararı bize bıraktı).
- [x] v1.6.0: emülatör testi CI'da yeşil (koşu 47600644656). GitHub'ın sanal telefonu yavaşladığı için (dokunulmamış v1.5.3 de aynı yerde takıldı, koşu 47583339116) test betiği sağlamlaştırıldı: kelime kelime yazma ve eksik harfi yeniden gönderme, PIN'in kabul edildiğini denetleme, sekme dokunuşunu doğrulama, iki yönlü kaydırma, boşta uyuyan Rick'i geri tuşuyla uyandırma. Uygulama kodu değişmedi.
- [x] v1.6.0 yayımlandı (Release iş akışı 47610416760): rick.apk, rick-kapi.apk, Rick-Setup-1.6.0.msi, SHA256SUMS.txt; v1.5.3 ile aynı test anahtarı.
- [x] v1.6.1 (CI yeşil, koşu 47652017734; yayımlandı): hızlı indirme (4 bağlantı, parçalı) ve indirme kuyruğu (D52). Testler: core 216, ui 50, desktop 71, gate 22; Android derleniyor.
- [x] v1.6.2 (kod): Kiwix aynalarından aynı anda indirme, hata veren parçayı başka bağlantıya verme, biten parçaları saklama, Rick kapanınca Kapı'nın eski aktarımı bırakması, indirirken uyku yok, Ayarlar'da "Rick neden kapandı?" (D53).
- [x] v1.6.2: CI yeşil (koşu 47662174456), kullanıcı onayıyla yayımlandı.
- [x] v1.7.0 (kod): hız (değişen bilgiyi son mesaja taşıma, telefonda canlı konuşmayı koruma, PC'de `-ngl 99` yerine `--fit`, görsel model işlemcide), kişisel soruları sohbete yönlendirme, daha dolu cevaplar, 1,6 sn dinleme, soruyla ilgili hafıza seçimi, Ayarlar'da "Rick ne kadar hızlı?" (D55). Kaynak yoksa modelin kendi bilgisiyle "kaynaksız" rozetli cevap (D56, kullanıcı açtı). Kompi Rick'in içinde: anında hafıza cevabı, kişi bilgilerini modelsiz kaydetme, ruh hâli, model yokken Kompi sohbeti; zor sorularda iç meclis (D57). v1.6.3 ayrıca yayımlanmadı, hepsi v1.7.0'da.
- [x] v1.7.0: testler core 283, ui 50, desktop 73; CI yeşil (koşu 48003521691; emülatör GitHub'ın yavaş sanal telefonu yüzünden bir kez takıldı, yeniden çalıştırınca geçti). Kullanıcının "hepsini gönder" isteğiyle yayımlandı.
- [x] v1.8.0 (kod): telefon ↔ PC bağlantısı — iki yönde de ses modemi (karekod kullanıcı isteğiyle kaldırıldı); eşleşmede ECDH ve 4 haneli kod; AES-GCM; PC'ye sor, hafıza ve yapılacakları kısa turlarla eşitleme, eksik parçayı yeniden isteme, bağlantıyı kesme; iki cihaz konuşmayı Rick'in sesiyle, kendi ruh hâlleriyle ve birbirlerinin moralini fark ederek söylüyor (D58). Gerçek odada denenmedi. Kendini geliştirme: büyümeyen defter (işe yarayan kalır), eksiklerden ve merakla öğrenme, dersler ve okunanlar bağlantıyla paylaşılır, gelişim seviyesi, iç meclis telefonda da açık (D59). Kullanıcı uğraşmadan öğrenme: teşekkürden ve "anlamadım"/tekrar sorudan örtük geri bildirim, konusu bitmeyen genel kültür okuması (D60).
- [x] v1.8.0: testler core 304, ui 50, desktop 73; CI yeşil (koşu 48032981491; emülatör GitHub'ın yavaş sanal telefonu yüzünden bir kez takıldı, yeniden çalıştırınca geçti). Kullanıcının "hepsi birlikte" isteğiyle tek sürüm olarak yayımlandı.
- [x] v1.9.0 (kod): Stüdyo (D61). Sesle, yazıyla ya da fotoğraftan 3D çizim, şema ve grafik. Çizim JSON verisidir,
  modelin yazdığı kod çalıştırılmaz. Hazır çizimler ve sözle düzenleme modelsiz çalışır. Three.js r187 tek bir
  çevrimdışı sayfaya gömülü; CSP ağı yasaklar. PNG ve GLB dışa aktarma; WebView yoksa basit Compose çizimi.
  Rehber (D62): "nerede yaparım?" sorusuna kart, "Aç ve başlat" ve "Yerini göster" (sekmeyi parlatma). Yeni arayüz
  (D63): beş sekme, Araçlar ızgarası, Hafıza'da seviye halkası, Sistem bölümleri, 3D çekirdek, PC'de kenar menüsü
  ve yan panel.
- [x] v1.9.0: testler core 318, ui 56, desktop 76; CI yeşil (koşu 48069873770). Emülatör testi yeni sekmelere
  göre güncellendi (Sistem → Modeller / Ağ kaydı / Ayarlar, Araçlar → El ile yönet). GitHub'ın yavaş sanal telefonu
  bir kez takıldı, yeniden çalıştırınca geçti. Kullanıcının "şimdi dene" onayıyla yayımlandı.
- [x] v1.9.1: 1.9.0'da sekmeli çerçeve (Scaffold'un yerine geçen) rengi verilmemiş yazılara temanın yazı rengini
  vermiyordu; Ayarlar'daki yazılar koyu zeminde siyahtı (kullanıcı ekran görüntüsüyle bildirdi). Düzeltildi, piksel
  kontrolü yapan test eklendi. Kullanıcının isteğiyle hemen yayımlandı.
- [x] v1.10.0 (kod): fotoğraftan modelsiz 3D (D64): kâğıttaki çizimin şekillerini kaldırma (iç içe olanlar öne,
  içteki çizgiler sırt olarak), fotoğrafı renkli kabartmaya çevirme; görebilen model varsa önce o. Three.js sayfasında
  ve Compose yedek çizimde görsel olarak kontrol edildi.
- [x] v1.10.0 (kod): telefonda derinlik modeli (D65): Depth Anything 3 Small (LiteRT, GPU→CPU), Stüdyo'dan tek düğmeyle
  indirilir; fotoğraf dik duran gerçek 3D olur, konu arka plandan ayrılır. Gerçek telefonda denenmedi.
- [x] v1.10.1 (D66): kullanıcının telefonunda Stüdyo tuvali boş kalıyordu; sayfa kendini sınıyor (parlamayı kapatır ya da basit görünüme geçer). Telefonda doğrulanması bekleniyor.
- [x] v1.11.0 (D67): v1.10.1 de siyah ekranı çözmedi (PNG kaydı çalışıyor, ekran siyah). Uygulama kareleri sayfadan isteyip kendisi gösteriyor (WebView'in ekran çıktısına hiç güvenmiyor); çizim kalitesi: kenar yumuşatma, ortam ışığı, sıkı kadraj. Emülatörde ekran pikselleri ve sürükleyince dönme denetleniyor.
  - 2026-12-09: GitHub Actions işleri başlamadı (depo özel; "ödeme başarısız / harcama limiti"). APK'lar oturumda yerel Android SDK ile, depodaki test anahtarıyla derlenip kullanıcıya doğrudan verildi (imza v1.10.1 ile aynı). Release ve emülatör testi, Actions yeniden çalışınca `.github/release-request` ile yapılacak.
- [x] v1.12.0 (D68): kalite kapısı (galeri, otomatik kontroller, hakem, kullanıcı onayı; `docs/QUALITY.md`). İlk çalıştırmada bulunan 5 görsel hata düzeltildi. Kullanıcı onayı bekleniyor.
- [x] v1.13.0 (D69): sözden resim. Stüdyo'da "Resim" bölümü: SD-Turbo ONNX, ONNX Runtime 1.28 ile telefonda ve PC'de, internetsiz. Türkçe istek İngilizce tarife çevriliyor; stil sözcükleri, "başka bir tane", "gece olsun", "3D yap". Kotlin yolu bu ortamda gerçek modelle 5 resim çizdi (galeri kullanıcıya gönderildi). APK yerelde test anahtarıyla derlendi (Actions engeli). Telefonda gerçek süre/bellek kullanıcının denemesini bekliyor.
- [x] v1.13.1: 1.13.0'da ses tanıma kırıldı (sherpa VERS_1.28.2 istiyor, resmi ORT VERS_1.28.0 veriyor). Sherpa'nın kendi kopyası `libonnxruntime-sherpa.so` adıyla patchelf ile ayrıldı. APK'da her kütüphanenin doğru kopyaya bağlandığı readelf ile doğrulandı; telefonda deneme bekleniyor.
- [x] v1.14.0 (D70, D71): llama.cpp v1.1.1 (b12977) ve isteğe bağlı Gemma 4 12B. Resim motoru stable-diffusion.cpp + SD-Turbo q8_0 GGUF: telefonda JNI (NDK r30, arm64) ile TAESD + mmap, PC'de resmi Vulkan sd-cli. Bu ortamda ölçüm: 12,6 sn, uygulama belleği 0,64 GB (ONNX: 4,7–5,5 GB). samoudi q4_0 gürültü çizdiği için reddedildi. `.safetensors` izin listesine eklendi. Telefonda gerçek deneme bekleniyor.
- [x] v1.14.1 (D72): Qwen4 35B-A3B (2 bit, iki parça; n-gram tablosu diskten tembel okunuyor) PC'de isteğe bağlı model. Bu ortamda b12977 ile çalıştığı ve Türkçe cevap verdiği ölçüldü. Kullanıcının PC'sinde hız ölçümü bekleniyor.
- [x] v1.15.0 (D73): Yeni ses Ahenk Cep (8,6 M parametre, 4 ONNX grafiği, 19 MB, CC BY 4.0), telefonda ve PC'de varsayılan; Piper seçilebilir. Duygu tonu sohbetten seçiliyor. Bu ortamda ölçüm: RTF ≈ 0,1–0,2, Whisper hakem testi Piper'dan belirgin şekilde iyi. Telefonda gerçek deneme bekleniyor. Sıradaki: yazgı-tts-1 aktarımı (D73), Z-Image-Turbo telefonda, video üretimi, video/ses anlama, uzun bağlam.
- [x] v1.16.0 (D74–D77): duygulu parçacık küresi (yeni varsayılan görünüm; yüz çizilmeden yalnız biçim, renk ve hareketle duygu); sözden video (Self-Forcing Q8 + umT5 + Wan VAE, telefonda JNI, PC'de Vulkan sd-cli; yayımlanmış GGUF yazarların ağırlıklarıyla birebir doğrulandı); uzun bağlam (belleğe göre pencere, 8 bit KV, `belge_oku` ile parça parça okuma, "geniş bağlam" anahtarı); ANGRY duygusu. Kullanıcı ana ses olarak yazgı-tts-1'i seçti (D74): sıradaki iş onun aktarımı. Galeri (28 Stüdyo çizimi ve parçacık küresi) kullanıcı tarafından onaylandı; depo geçici olarak herkese açıkken CI ve Release çalıştırıldı (test imza anahtarı artık açığa çıkmış sayılır: kullanıcıya kendi anahtarı önerildi). Telefonda video süresi kullanıcının denemesini bekliyor.
- [x] v1.17.0 (kod, D79): yazgı-tts-1 ana ses (telefon ve PC). Cihaza `.pt` pickle değil, yalnız ağırlık baytları iniyor (kilitte `offset`, Range ile indirme, aralık dışına çıkmama testleri). Elle kurulan üç ONNX grafiği uygulamanın içinde. PC'de Kotlin yolu gerçek ağırlıklarla ve Whisper hakemle doğrulandı (RTF ≈ 0,67, ilk ses 0,53 sn). Telefonda gerçek hız ölçümü bekleniyor.
- [x] v1.17.0 (kod, D80): Z-Image-Turbo telefonda (512 px, JNI `nativeOpenDit`) ve PC'de (1024 px, `sd-cli --llm`). Stüdyo hazır olan en iyi modeli kullanıyor. Bu ortamda uygulamanın kod yoluyla resim başına ≈ 3,8 dk; galeri hakemden geçti ve kullanıcıya gönderildi.
- [x] v1.17.0 (kod, D81): video ve sesi anlama. 9 kareli temas sayfası ve dakikalı Whisper dökümü kullanılıyor; telefonda Gemma 4 sesi kendisi de dinliyor. PC'de sabit FFmpeg 9.1 yalnız dosya protokolüyle çalışıyor. Gerçek Gemma ile uçtan uca doğrulandı.
- [x] Kullanıcı Z-Image galerisini onayladı; v1.17.0 sürümü istendi (`.github/release-request`).
- [x] v1.17.1 (D82): uzun resimde adım, kalan süre, ilk bakış ve "Durdur" (telefon JNI ve PC sd-cli); En iyi/Hızlı seçimi.
- [x] v1.17.1 kullanıcının kendi anahtarıyla yeniden imzalandı (D78 notu).
- [x] v1.18.0 (kod, D83): her modelin açıklaması (`about`), Ayarlar'da kurulu/boyut. PC'ye Qwen 3.5 4B ve Gemma 4 26B-A4B eklendi (bu ortamda denendi). Qwen3.8 27B ve telefonda Qwen 3.5 9B denendi, eklenmedi. Yarım indirmelerin parça kaydı Rick'te de tutuluyor; Kapı'nın kaydı kaybolsa da indirme baştan başlamaz (D84).
- [x] v1.19.0 (D85): telefona isteğe bağlı Gemma 4 12B (LiteRT-LM, 6,9 GB, 16 GB RAM). Bu ortamda E4B ile karşılaştırıldı. Bellek yetmeyip Rick kapanırsa model bir sonraki açılışta atlanıyor. Telefondaki hızı kullanıcıda ölçülecek.
- [x] v1.20.0 (D86, D87): sade arayüz (Rick · Stüdyo · Ayarlar; araçlar ＋ altında; Ayarlar gruplu liste; Stüdyo tek kutu). Resim çizilirken uyku yok, uyanınca ses modelleri resim modelinin yanına yüklenmiyor.
- [x] v1.20.1: sohbet küresi ekranı dolduruyor, yazılar küçük ve üstünde; yeni varsayılan renk "gece kırmızı" (D88).
- [x] v1.20.2: yarım indirme asla baştan başlamıyor: tek yazıcı kilidi, Rick kapanınca kapı yardımcısı da duruyor, kısmi dosya hiçbir hatada silinmiyor (D89).
- [ ] v1.21.0 (D90–D98): sade sohbet ekranı (konuşunca büyük küre, yazınca küçük küre ve mesaj listesi; küre parmakla çekilir, yukarı fırlatınca Rick bildirim çubuğunda / simgede sürer); kod atölyesi; SHA-256 tutmayan dosya silinmez, "Hatalı dosyalar"a alınır; resim çizimi ekran kapalıyken sürer, son çizim diske yazılır; ses bağlantısı yeniden tasarlandı (üç frekans kümesi, Reed–Solomon), eşleşmiş sanan telefon PC'nin yeni çağrısını cevaplıyor. Galeri onaylandı. Yayımdan önce tam tur testi (D97: her araç, her ayar sayfası, her çizim türü, telefon ve PC boyutu, emülatörde bildirim çubuğu) ve yazgı seslerinin telefonda denenmesi (D98) CI'da yeşil olmalı.
- [ ] Sıradaki: Gerçek telefonda yazgı, Z-Image ve video hızının ölçülmesi; telefon–PC eşitlik denetimi.
- [ ] Bekleyen: gerçek 3D varlık kütüphanesi (Poly Haven CC0, gezegen dokuları). Telefonda resim modeli belleği yetmezse: 8-bit ağırlıklı UNet (barındırma sorunu çözülmeli). GitHub Actions ödeme engelinde (depo özel): CI, emülatör testi ve MSI bekliyor.
- [x] v1.10.0 yayımlandı (2026-12-08): CI tamamen yeşil (emülatör dahil). Sıradaki aday (kullanıcı henüz seçmedi): EmbeddingGemma ile anlamına göre belge arama, "Rick" sesle uyandırma (sherpa-onnx KWS), Gradle bağımlılık doğrulaması (verification-metadata.xml). MCP / eklenti mağazası önerilmedi (güvenlik).
- [ ] Sıradaki: sesle söz kesme (yankı engelleme, gerçek cihazda denenerek); el takibinin hızı (yüz aramasını gereksiz yerde kapatma, GPU); ana ekran tasarımı (önce resim); PC'de "İndirilenler klasörünü düzenle"; PC'de web kamerasıyla el hareketleri.

## Kaldığım yer
Son durum (2026-12-14): v1.21 (kod atölyesi) ve v1.22 (dosya ver, sağlık/tahlil, konuşurken yalnız küre D102,
ChatGPT gibi kayıtlı sohbetler ve sekmesiz ekran D103) kullanıcı onayıyla v1.22.0 olarak yayınlandı. Sıradaki iş
"v1.23 — sonraki adımlar" listesinde; ilk madde emülatörde Stüdyo 3D tuvalinin boş görünmesi.
Oturum 3 (2026-11-12): v1.0 → v1.4.2 yayımlandı (kıvılcım simgesi ve 5 görünüm, tam ekran el kontrolü, erişilebilirlik
ile diğer uygulamalarda el kontrolü ve güvenlik kuralları, bilinçli tıklama, alkış, YouTube'da oynatma, Wikipedia
indirmesinin sağlamlaştırılması). Kullanıcı kaynak kodu dışarıdan incelettirdi; önerilen "Rick 2.0" (görev motoru,
bağlantılı hafıza, bilgisayar ajanı, proaktif zekâ…) henüz onaylanmadı, kod yazılmadı. Sıradaki: gerçek cihaz geri
bildirimi (🤏 tıklama, alkış, YouTube oynatma, Wikipedia indirmesi) ve kullanıcının Rick 2.0 kararı.
Etkileşim incelemesi ve teşhis yazıldı: `docs/RICK2-INCELEME.md` (kod değişmedi). Önerilen sıra: v1.5.0 eller
serbest ses ("Rick" diye seslenme, cevaptan sonra yeniden dinleme, araya girme), v1.5.1 el takibi güvenilirliği.
Kullanıcı ekran görüntülerini gönderip "sen ayarla" dedi: v1.5.0 kodu yazıldı (D48) ve CI'da baştan sona yeşil.
Yayım kullanıcının onayını bekliyor (`.github/release-request` → `v1.5.0`). Kullanıcı ayrıca arayüzü ve simgeleri
beğenmedi, "ütopik" bir görünüm istedi: üç ana ekran taslağı gönderildi, seçimi bekleniyor. CI notu: GitHub
artifact kotası dolu olduğu için iş akışları dosyaları önbellekle aktarıyor; emülatör ekran görüntüleri günlüğe
küçük resim olarak basılıyor.
Oturum 4 (2026-12-05): Kullanıcı HAS_Disk'e (Raspberry Pi çevrimdışı bilgi kutusu) benzer bir şeyi telefonda istedi ve
üç maddeyi onayladı: kitaplar, acil durum ekranı, yer uyarısı (D51). Pi tarafı yapılmadı (Kale'de internet izni yok).
Oturum 5 (2026-12-07): Kullanıcı 2000'lerin Türk "duyguları olan yapay insan" projesi Compishco'nun (Kompişko,
Ali Murat Erkorkmaz) araştırılmasını ve uyarlanabilecek fikirlerin Rick'e eklenmesini istedi. Araştırma ve
entegrasyon tasarımı: `docs/research/COMPISHCO.md` (13 motor, Rick'teki karşılıkları, öneri: ruh hâli + unutma →
merak + kişi kartları → konu/çevre/alınganlık). Kullanıcı ağ iznini verdi; belge birincil kaynaklarla (2006 resmî tanıtım metni, Vatan 2007 diyaloğu, Türkiye
Gazetesi 2026 röportajı) yeniden yazıldı. Ardından kullanıcı boyut mimarisinin ve doğaçlamanın çözülmesini
istedi: `core/kompi/` araştırma motoru yazıldı (sabit 256 KB holografik bellek, MegaHAL tarzı doğaçlama, ELIZA
yansıtması, ruh hâli; toplam durum ≈ 948 KB), 27 test eklendi, sonuçlar COMPISHCO.md 6A ve D54'te. Motor uygulamaya
bağlı değil. Sıradaki: kullanıcının onayıyla v1.7.0 (ruh hâli + unutan hafıza, `HoloMemory` ve `Duygu` ile) ve
isteğe bağlı modelsiz yedek sohbet. Oturum 6 (2026-12-08): Kullanıcı v1.7.0 önerisini (hafıza + ruh hâli + modelsiz yedek
sohbet) onayladı ve Rick ile karşılaştırma istedi. `KompiVsRickBench` yazıldı (COMPISHCO.md 6B): Rick modele yalnızca
son 30 kaydı veriyor; Kompi düzeltme hatası giderildi. Model tarafı ölçülemedi (Hugging Face izni yok). Sıradaki: v1.7.0
uygulaması — soruyla ilgili eski bilgileri modele verme, aile bilgilerini modelsiz kaydetme, anında hafıza cevabı,
ruh hâli, model yokken Kompi yedek sohbeti. Ardından kullanıcı Rick'in yavaş (15-60 sn), yanlış duyan ve kısa/"bilmiyorum" diyen olduğunu söyledi:
v1.6.3 düzeltmeleri yazıldı (D55). Kullanıcı "kaynaksız" cevabı açtı (D56) ve Kompişko'nun birbiriyle konuşup çözüm üreten robotları için ne
yapılabileceğini sordu ("veri çok düşük kalmalı"), sonra "hepsini birlikte gönder" dedi: v1.7.0 = D55 + D56 + D57
(Kompi entegrasyonu, iç meclis). Ertelenen: telefon ↔ PC'nin internetsiz konuşması (COMPISHCO.md 6C, önce ölçüm). Kullanıcı bunu "karekodla"
istedi (PC'nin kamerası yok, bağlantı her şeyi yapabilmeli), sonra "ikisi de sesle olsun" "konuşmalar sesli de olabilmeli" ve "Kompişko gibi duygulu ve doğal olsun", "PC ve telefon aynı gelişmiş olsun, yer kaplamadan sürekli kendini geliştirsin" (D59), "ben uğraşamam, kendi öğrensin" (D60) dedi: v1.8.0 = D58 (iki
yönde ses modemi, sesle eşleşme + 4 haneli kod, PC'ye sor, eşitleme, bağlantıyı kesme). Sıradaki: kullanıcının gerçek odadaki geri bildirimi (sesin PC'ye ulaşıp ulaşmadığı,
karekodun okunma hızı); gerekirse ses seviyesi ve sembol süresi ayarı. v1.8.0 yayımlandı. Sıradaki: gerçek odada telefon ↔ PC bağlantısının geri bildirimi (sesin ulaşması, hız), kendi kendine öğrenmenin gerçek kullanımdaki etkisi.

## Kod atölyesi ve GitHub (kullanıcının isteği, 2026-12-13)

İstek: "Rick'le kod yazıp program oluşturalım; yapılanın görüntüsü ve nasıl kullanıldığının test yeri olsun; GitHub'a iznimle bağlanıp yalnız oraya özgü iş yapsın; kontrol/test aşamaları olsun; telefonda da PC'de de; yapılanı istersem APK ve MSI olarak alayım."

- [x] **v1.21 — Kod atölyesi** (telefon + PC, internetsiz) — kod yazıldı (D90). Pyodide çekirdeği gömülü, bu sürümde yalnız standart kütüphane (paketler sonra). Aynı sürümde: indirilen dosya asla kendiliğinden silinmez (D91), resim çizimi ekran kapanınca sürer (D92), telefon ↔ PC ses bağlantısı yankılı odada çalışır (D93).
  - Claude gibi çalışır: kullanıcı ne istediğini söyler, Rick **programı verir**. Kod görmek zorunlu değil ("Ayrıntılar" altında durur).
  - **Ajan döngüsü:** plan → dosyaları yaz → çalıştır → hataları ve test sonuçlarını oku → düzelt → tekrar (en çok N tur). Kontrol aşamaları otomatik; sonuç: "Hazır, 12/12 test geçti" ve **Aç** düğmesi.
  - **Diller:** web (HTML/CSS/JavaScript/TypeScript) ve **Python** (Pyodide: WebAssembly'de gerçek CPython; numpy, pandas, matplotlib gibi paketlerle). İkisi de telefonda ve PC'de aynı kapalı kutuda (ağı kapalı WebView) çalışır. Pyodide bir kez, onayla ve SHA-256 kilitli indirilir. Sonra ek diller (SQL: sql.js, Lua, Ruby/PHP wasm) aynı yoldan eklenebilir.
  - **Arka planda sürer:** telefonda ön plan hizmeti (bildirim: "Rick program yazıyor · 3/8"), PC'de pencere kapansa da sistem tepsisinde çalışır. Her adım diske yazılır; Rick ya da telefon kapanırsa kaldığı adımdan devam eder.
  - Konuşarak değiştirme ("skor ekle"), sürüm geçmişi, geri al. Projeler şifreli depoda.
  - Dürüst sınır: yerel beyin Claude kadar güçlü değil; yaz-çalıştır-düzelt döngüsü ve testler kaliteyi yükseltir. En iyi sonuç PC'de 26B-A4B ile.
- [ ] **v1.22 — GitHub, izinle ve tek depoyla sınırlı**
  - Kullanıcı GitHub'da **yalnız bir depoya** yetkili, ince taneli (fine-grained) bir anahtar oluşturur ve Rick'e girer. Anahtar sohbete yazılmaz; Keystore/şifreli depoda durur. Rick o deponun adını kilitler, başka depoya istek yapmaz (hem kodda hem GitHub tarafında sınırlı).
  - Kapı'nın izin listesine `api.github.com` eklenir, yalnız bu iş için ve onayla.
  - Her gönderimde onay ekranı: hangi dosyalar, değişikliğin tamamı (diff), hedef depo → parmak izi/PIN (PC'de UAC).
  - Kontrol aşamaları GitHub Actions'ta: Rick depoya bir iş akışı koyar (testler + derleme). Sonuçlar Rick'te "Kontroller" ekranında görünür.
- [ ] **v1.23 — Projeden APK ve MSI**
  - İş akışı web uygulamasını sarar: Android WebView kabuğu → APK; Windows WebView2 kabuğu + jpackage → MSI. GitHub Release'e yüklenir.
  - Rick .apk/.exe indirmez (Kapı kuralı). İndirme sayfasını tarayıcıda açar, kullanıcı oradan alır.

## Her şeyi yapan tek Rick (kullanıcının isteği ve sırası, 2026-12-14)

İstek: "Bir yapay zekânın yapabileceği her şeyi localde yapabilmeli; tek arayüz; ben söylediğimde modeller ve programlar
devreye girsin; dosya attığımda özetle, sesini çıkar, MP3 / MP4 yap, slayt ya da intro videosu üret; 'bende yok,
yapamıyorum' dememeli." Kullanıcının onayladığı sıra aşağıda (D99). Gece kendini eğitme yalnız isteğe bağlı bir
düğmeyle açılır; güvenlik önce gelir.

Kullanıcı sonra "Sırayla değil hepsini ekle" dedi: hepsi tek sürümde, v1.22'de toplanır. Model ya da yerel derleme
isteyen parçalar (ses klonlama, müzik, dudak senkronu, kendini eğitme) hazır olana kadar Rick onları "yapamıyorum" demeden
anlatır: hangi model, ne boyut, onayla indirme (D99).

- [x] **v1.22 — Hepsi bir arada** (v1.22.0)
  - [x] Dosya ver (telefon ＋ → 📎, PC'de pencereye sürükle-bırak): Rick türüne göre önerir, söyleneni yapar (D100).
  - [x] Özetle (belge, altyazı; ses / video / resim görme modeline), sesini çıkar (MP3 / M4A / WAV), MP4'e çevir.
  - [x] Altyazı çıkar (`.srt`, Whisper), videoya göm; altyazı ya da belge çevir (Türkçe ↔ İngilizce).
  - [x] Dublaj Türkçe ↔ İngilizce (PC ve telefon): dinle, çevir, Rick'in sesiyle oku, zamana sığdır, karıştır, MP4 + SRT.
  - [x] Slayt ve intro videosu (belgeden ya da resimden), anlatım Rick'in sesiyle.
  - [x] Telefonda MP3 (jump3r, LGPL), MP4 / M4A / WAV, yazı yakma ve dublaj MediaCodec ile; çıktılar İndirilenler/Rick.
  - [x] Sağlık (D101): besin, içecek ve ilaçların faydası / zararı kütüphaneden kaynaklı; tahlil sonuçları
    (PDF, fotoğraf ya da yazılan değerler) aralıklarıyla grafikte ve sesle; acil değerde 112.
  - [x] Konuşurken yalnız küre (D102): kartlar ve ayrıntı listede; sohbetten istenen resim / video çizilirken küre
    büyük kalır, bitince sohbette gösterilir; video sohbetten de istenir.
  - [x] Sohbetler ChatGPT / Claude gibi (D103): ☰ menüsünde liste, yeni sohbet, başlık, arama, adlandırma, silme
    (şifreli); uzun sohbet model için özetlenir; alt sekmeler kalktı, Stüdyo ve Ayarlar menüde (PC'de Stüdyo yanda).
  - [x] Galeri ve kullanıcı onayı (bölüm 10): kullanıcı 2026-12-14'te hepsini onayladı; v1.21 ile birlikte v1.22.0 olarak yayınlandı.

- [x] **v1.23 — sonraki adımlar (v1.22'den taşındı)** (v1.23.0; CI baştan sona yeşil: Windows'ta müzik motoru derlendi, emülatörde gerçek indirme doğrulandı)
  - [x] Ses klonlama (Chatterbox çok dilli ONNX, izin kuralıyla; telefonda ve PC'de, D109): ses öğren, belgeyi ya da
    yazılanı öğrenilen sesle WAV yap, unut. ONNX Runtime 1.32'ye geçildi.
  - [x] Dudak senkronu (Wav2Lip ONNX + YuNet, PC, D110): dudaklı dublaj ve konuşan fotoğraf / video, izin kuralıyla.
  - [x] Müzik (ACE-Step 1.5 GGUF + acestep.cpp, PC, D111).
  - [x] Programdan APK (telefonda yapılır, imzalı) ve Windows uygulaması (PC, kısayolla; MSI yerine, D108).
  - [x] Gece kendini sınama (PC, varsayılan kapalı, düğmeyle; düzeltmelerden sınav, kayıtlı sohbetlerden okuma listesi; ağırlık eğitimi bu donanımda mümkün değil, D112).
  - [x] Dersler soru eşleşmesi: konu + sorulan şey (wtable-lm'in eğitimsiz bilgi ekleme fikri), telefonda ve PC'de (D113).
  - [x] Telefon ↔ PC denklik denetimi (`docs/PARITY.md`): telefonda olmayanlar dudak senkronu, şarkı ve gece sınavı; Rick bunları sorulunca "yalnız bilgisayarda" der.
  - [x] Emülatör: Stüdyo'nun 3D çizimi ekranda boş görünüyordu (D105): boyut değişince geç gelen kare yeni çizimin
    yerine geçiyordu; kareler artık numaralı. Emülatör testi Stüdyo'yu internet gerektiren adımlardan önce dener.
    Sonra sürükleme çizimi döndürmüyordu (D106): dokunuşu artık uygulama alıp sayfaya iletir.
    Hızlı biten çizimde "çalışıyor" servisi başlamadan durdurulup Rick'i kapatıyordu (D107): düzeltildi.
    Emülatör testi, `tools/smoke-first.txt` içindeki adımı (son düzeltilen yer) uygulama açılır açılmaz dener.
  - [ ] Telefon ↔ PC özellik denkliği denetimi.
  - [x] Telefon belleği daralınca dil modeli bırakılır (D104): canlı duvar kağıdı Rick yüzünden kapanmasın.

- [ ] **v1.24 — videolardan ve GitHub taramasından gelenler (kullanıcının onayı, 2026-12-15)**
  - [x] PC'de fotoğraf düzenleme: FLUX.2 klein 4B (sd-cli), "arabayı mavi yap"; Türkçe istek yerel modelle kısa İngilizce talimata çevrilir; soyma/cinsel istekler reddedilir (D125).
  - [x] Telefon hızı: Rick ekrandayken dil modeli bellek uyarılarında bırakılmaz, öne gelince hemen yüklenir; v1.23'teki yavaşlık/kasma düzeldi (D126).
  - [x] Word, Excel, PowerPoint, OpenDocument, RTF ve HTML belgeleri okunur; eski hata (docx içi anlamsız yazı) düzeldi (D114).
  - [x] "Ekrana bak": telefonda da (her seferinde Android'in ekran paylaşma izni, tek kare, kaydedilmez); sesle de istenir (D115).
  - [x] Eski sohbetleri hatırlama (claude-mem fikri): her sohbetin kısa notu, "geçen sefer" denince ya da konu açıkça aynıysa getirilir (D116).
  - [x] Türkçe okunuş düzeltici her seste: para, kesir, Roma rakamı, kısaltma, birim (D117).
  - [x] "Yalnız benim sesime cevap ver" (ses izi kilidi), "Gürültüyü temizle" dosya işi, altyazı/dublajda "kim konuştu" (D118).
  - [x] Fotoğraftaki yazıyı birebir okuma (Tesseract, D119).
  - [x] LiteRT-LM 0.20.1, Gemma 4'te çoklu kelime tahmini (MTP) güvenlik ağıyla (D120).
  - [x] Sözün bittiğini sesten anlama (Smart Turn v3.2, D121).
  - [x] Belge aramada Türkçe kelime kökleri (Zemberek, D122).
  - [x] Türkçe ses tanıma balbal-v2, sayılar rakamla (D123).
  - [x] Belgelerde anlamla arama, EmbeddingGemma 2 (D124).
  - [x] GitHub taramasından: balbal (Türkçe STT), EmbeddingGemma 2 (anlamsal arama), Smart Turn v3 (sözün bittiğini
    anlama), Zemberek (deasciifier, kök bulma), LiteRT-LM 0.20, stable-diffusion.cpp yenilikleri (PC'de foto düzenleme).
  - [x] Güvenlik denetimi: yeni yüzeyler tek tek okundu; PowerShell tırnak kaçışı açığı bulundu, testiyle düzeltildi (D127).
  - [x] Emülatör testi yeşil (balbal telefonda ilk kez denetlendi), v1.24.0 sürümü çıktı.
- [x] **v1.24.1 — telefonda bellek ve hız (kullanıcının raporu, 2026-12-15)**
  - [x] Android Rick'i bellek yüzünden kapatıyordu: model görme parçası olmadan yüklenir, kritik bellekte boştaki model bırakılır, iki kapanmadan sonra küçük modele geçilir, asılı kalan motor düzeltildi (D128).
  - [x] Sorular arası bekleme: eski sohbet notu soruyla gider, arka plan model işleri 2 dakika sessizlikten sonra, iç meclis telefonda kapalı (D128).
  - [x] "ending radius must be > 0" çökmesi düzeltildi (D128).
  - [x] CI yeşil (emülatör dahil), v1.24.1 sürümü çıktı.
- [x] **v1.24.3 — ilk cevap hızı ve akıcılık (kullanıcının raporu, 2026-12-16)**
  - [x] ChatGPT'nin v1.24.2 dalı incelendi ve birleştirildi; akan cevabı izlemeyen sohbet kaydırması düzeltildi (D129).
  - [x] Model açılışta talimatları ve sohbeti önceden okur; ilk "merhaba" yalnız kendi kelimelerini okur (D129).
  - [x] "Beyin belleğe yükleniyor…" durumu, model çalışırken küre 30 kare/sn, Zemberek açılıştan 25 sn sonra (D129).
  - [x] CI yeşil (emülatör dahil), v1.24.3 sürümü çıktı.
- [x] **v1.24.4 — ses ve küre (kullanıcının raporu, 2026-12-16)**
  - [x] yazgı sesleri sessizdi: kısa cümle 4 sn'lik tamponu doldurmadığı için hiç çalmıyordu; çalma eşiği düşürüldü, kalan ses çalınıyor (D130).
  - [x] Sürekli dinleme Rick'in kendi sesini soru sanıyordu: Rick konuşurken duyulan söz atılıyor (D130).
  - [x] Küre hep yuvarlak ve tek renk; büyük kürede yazı yok (uzun işlerin "Çiziyorum…" satırı kalır), konuşurken küre hareket ediyor (D130).
  - [x] CI yeşil (emülatör dahil), v1.24.4 sürümü yayınlandı ve dosyalar doğrulandı (versionCode 12404). Telefonda gerçek ses kullanıcıda denenecek.

- [x] **v1.24.5 — PC güncellemesi modelleri silmesin (D131, kullanıcının raporu 2026-12-16)**
  - [x] Neden bulundu: MSI `%LOCALAPPDATA%\Rick`'e kuruluyor, kaldırırken klasörü tamamen siliyor; veriler de oradaydı.
  - [x] Veriler `%LOCALAPPDATA%\RickVeri`'ye taşındı (eski klasörden ilk açılışta taşıma), testler.
  - [x] CI yeşil (emülatör dahil), v1.24.5 yayınlandı; MSI açıldı: kurulum klasörü `LocalAppData\Rick`, program `RickVeri` kullanıyor (versionCode 12405).


- [x] **v1.24.7 — PC: kart belleği dolunca beyin susmasın (D132), Rick kapanınca beyin de kapansın (D134)**
  - v1.24.6 yayımlanmadı: sürüm derlemesinde `JarvisControllerTest` ara sıra düştü (sohbet notlarında yarış);
    `ChatStore` notları artık atomik güncelleniyor, yarışı yakalayan test eklendi.
  - [x] Neden: `--fit` kartta 1 GB bırakıyor, Qwen4-35B-A3B cevapta ErrorOutOfDeviceMemory; akış hatası yutuluyordu.
  - [x] `--fit-target`, dolunca geniş payla (2.560 MiB) yeniden başlatıp bir kez daha sorma, model başına hatırlama, testler.
  - [x] Programları kapatma özelliği denendi, kullanıcı istemedi ("yanlış bir şey kapatabilir"); tamamen geri alındı.
  - Süreç kararı (kullanıcı, 2026-12-16): yalnızca PC'yi ilgilendiren değişikliklerde sürüm emülatör beklenmeden
    çıkar; derleme, testler ve MSI işi yine yeşil olmalı. Telefonu etkileyen her değişiklikte emülatör beklenir.
  - [x] D134 (kullanıcı: "Rick'de RAM'i tutma sorunu var, kapanınca bak"): yardımcı programlar Windows iş nesnesine
    (job object, KILL_ON_JOB_CLOSE) bağlı, Rick nasıl kapanırsa kapansın bitiyor; kapatılmış beyin yeni sunucu
    başlatmıyor; açılışta yalnız Rick'in klasörlerinde kalmış yardımcılar kapatılıyor; tek Rick kilidi; testler.
  - [x] CI yeşil (emülatör önceki commit'te geçti; son düzeltme yalnız PC), v1.24.7 yayınlandı: imza, sürüm (12407),
    internet izni yok, kilit dosyası aynı, MSI `LocalAppData\Rick`, JNA ve ChildProcesses içinde.

- [ ] **v1.25.0 — Telefon ↔ PC hotspot / Wi-Fi üzerinden, Kapı aracılığıyla (D135, kullanıcı 2026-12-16)**
  - Kullanıcı: "bip sesi çok yüksek ve fazla; eşleşiyorlar ama konuşmaları çok zor; bağlantı ekranından çıkınca
    bağlantı duruyor; hotspot açıp bağlansalar?" PC'de Bluetooth yok. Seçim: hotspot, Kapı üzerinden; bip de
    kalsın ve geliştirilsin.
  - [x] core: `LanWire` (kayıtlar, el sıkışma kanıtı, özel adres kuralı), `LinkEndpoint` geniş (wide) boyutlar.
  - [x] ui: `LinkHub` (uygulama boyunca), bağlantı ekranı, sohbetten "PC'ye sor" hotspot ile, bip sesi önce kısık.
  - [x] Kapı: yerel ağ bulma/bağlanma (yalnız özel adres, aynı ağ, tek port), ACCESS_LOCAL_NETWORK izni.
  - [x] Kale: Kapı üzerinden yerel boru (Unix soket çifti; Kale'de ağ soketi yok, internet izni yok).
  - [x] PC: dinleyici (TCP+UDP 47313, yalnız yerel ağ), güvenlik duvarı gelen izin kuralı (UAC).
  - [x] Testler, belgeler. CI (emülatör dahil) ve sürüm: bkz. üst satır.

- [x] **v1.26.0 — Beyin merdiveni, seçiciler, hız yöntemleri, gece cevap bankası (D136, kullanıcı 2026-12-16)**
  - Kullanıcı: "üst ve alt beyinlere geçiş sağlansın, nasıl seçilecek bilmiyorum; bellek boşalabilsin"; "en iyi beyni en
    hızlı çalıştır, çözüm üret"; "altta beyin adları, düşük / orta / yüksek düşünme, varsayılan orta; isimleriyle görüp
    değiştirebileyim"; "hepsini tek sürümde ver, beyinleri tekrar indirmek gerekmesin". 1.25.0 atlanıp 1.26.0'a geçildi.
  - [x] Merdiven (core `BrainLadder`): kurulu ve sığan beyinler güç sırasıyla; aynı beynin MTP'li hali aynı basamak.
  - [x] Seçiciler (`BrainBar`): Otomatik + beyinler adıyla, hız ve güçle; kurulu olmayanlar gri; elle seçim kalıcı;
    Düşünme Düşük / Orta / Yüksek (her beyinde, 12B dahil). Telefonda "PC'nin beyni".
  - [x] Sesli komutlar seçicileri değiştirir; "kendini zorla" son soruyu Yüksek düşünmeyle (Otomatik'te bir üst beyinle).
  - [x] Kendini ölçen merdiven (ilk kelime, parça/sn, yükleme süresi; `brain-speeds.json`).
  - [x] Zor soruda üst beyin (yalnız Otomatik); yazarken / konuşurken erken yükleme; 3 dk boşta normal beyne dönüş.
  - [x] Tek beyin yüklü (PC: eski llama-server çıkana kadar beklenir); PC beyni 10 dk boşta bellekten çıkar.
  - [x] PC: ön okuma (1,09 → 0,23 sn), saklı kopya (7,0 → 0,08 sn), düşünme sınırı (Orta 1024).
  - [x] PC: n-gram / MTP / yardımcı tahminci — burada 0,6–1,2 kat ölçüldü; kullanıcının PC'sinde kendini ölçer, hızlı yol kalır.
  - [x] Kilit dosyasına yalnız eklendi: MTP'li Qwen 9B, Gemma 12B / 26B yardımcıları (isteğe bağlı; eski öğeler aynı).
  - [x] Telefon evde PC'nin beyni (isteğe bağlı, varsayılan açık); bayrak cevabı (telefon ilk cümle, PC devam).
    PC içinde iki beyinle bayrak yapılmadı (tek beyin kuralı ve işlemci yükü; D136).
  - [x] Gece cevap bankası ("Gece kendini sına" açıkken; şifreli, telefona eşitlenir, kaynak sayılmaz).
  - [x] Testler (core, ui, desktop), D136, sürüm notu.
  - [x] CI yeşil (emülatör dahil; Windows adımı GitHub'ın geçici 504 hatası yüzünden bir kez yeniden çalıştırıldı), v1.26.0
    yayınlandı ve doğrulandı: imza, sürüm (12600), Kale'de internet ve yerel ağ izni yok, kilit dosyası aynı, MSI
    `LocalAppData\Rick`, yeni sınıflar içinde. Ekran görüntüleri kullanıcıya gönderildi; kullanıcı onayı bekleniyor.
- [x] **v1.26.1 — Telefonda seçilen beyin düğmede doğru görünsün (kullanıcı ekran görüntüsü, 2026-12-17)**
  - [x] Elle seçilen kurulu beyin her zaman gösterilir ve çalışır; bellek payı Android'in az göstermesine göre (D136 eki).
  - [x] Test (BrainChoiceTest, BrainBarUiTest ekran 40), CI yeşil (emülatör yavaş makinede 45 dk sınırına takıldı, aynı
    adımlarla yeniden geçti; sınır 60 dk yapıldı), v1.26.1 yayınlandı ve doğrulandı (imza, 12601, internet izni yok,
    kilit dosyası aynı, MSI `LocalAppData\Rick`).
- [x] **v1.26.11 — 1.26.4'ten sonraki her şey + denetimde bulunan hatalar (kullanıcı 2026-12-22, D137–D142)**
  - [x] Atölye işleri ve takılan program, yazılı komutlar, Stüdyo komutları, telefon belleği, sayfa işlemi kapanması.
  - [x] Testler (core, ui; emülatör ve Windows'ta takılan program), D142, sürüm notu.
  - [x] CI yeşil: birim testleri, lint, APK, galeri (28/28 onaylı, değişiklik yok), Windows (takılan sayfa çökmesi bulundu ve
    düzeltildi), Android emülatörü baştan sona.
  - [x] v1.26.11 yayınlandı ve indirilen dosyalarda doğrulandı: SHA-256, aynı imza anahtarı, sürüm 12611, izinler 1.26.4 ile
    aynı (Kale'de internet izni yok), kilit dosyası aynı, MSI `LocalAppData\Rick`. `main` dalına dokunulmadı.
  - Bekliyor (kullanıcının isteği): kendini geliştirme önerileri. Yapılmayacak: Play.

## v1.26.12 — Dört kalite adımı (kullanıcı: "Başla", "2 3 4 de yap sonra hemen"; ekranların görünüşü değişmez) — sürüyor
- [x] 1. Atölye: 12 programdan 8 → 11'i bitti; kalan alışveriş listesi son düzeltmeyle ikinci ölçümde 6/6 (D143).
- [x] 2. Cevaplar (Vikipedi'li sınav, v1.26.11 → yeni): 45 soruda 24 → 40, 25'te 14 → 24, 32'de 24 → 32, son yazılan 34'te 19 → 28.
- [x] 3. Belgeler ve hafıza: soruyla ilgili belge kendiliğinden açılır, ilgisiz belge karıştırılmaz.
- [x] 4. Hız ve dayanıklılık: uzun kullanım testi, vazgeçilen soru, ölen beyin, uzun metin, sohbet penceresi, Windows'ta kapanma.
- [x] Tam CI (Windows, emülatör) son kodla yeşil (cad07840).
- [x] Değişiklik notu ve sayılar kullanıcıya gösterildi; yayın onayı alındı ("Evet", 2026-12-22).
- Denenmedi: gerçek telefon, kullanıcının bilgisayarı.

## v1.30.0 — Kolaylıklar ve üç boyutlu hareketler — yayında
- [x] Yedek nokta: `eced3ac` (deneme çalışmasından önceki son hal). Asıl Rick'in yayını değişmedi.
- [x] A1–A5: Geri al, kopyala/paylaş, adımlar, Faturalarım, kaldığı yere dönme (D155–D158, D165).
- [x] B1–B6 ve C1–C4: cevap çekirdekten doğar, cam çark, küplere dağılan yazı, çizilen yol ve 3B şehir, dolan küre, bulmaca kutlaması, fatura cüzdanı (D159–D163).
- [x] "Rick Deneme" (D164): yan yana kurulan deneme uygulaması ve "Yenilikleri dene" ekranı.
- [x] Deneme APK'sı `deneme-4` ön sürüm olarak yayında (9f043b5); sanal telefonda baştan sona geçti, virüs taraması temiz. Sanal telefon şunları buldurdu:
  çark listenin arkasında açılıyordu, hızlı kaydırınca geri yaylanıyordu, geri tuşu bütün listeyi kapatıyordu, harita açılırken dev işaretler. Hepsi düzeltildi.
- [x] 1.29.0 ayrıca yayınlanmayacak; içindekiler 1.30.0'da (kullanıcı, 2026-12-29).
- [x] Kullanıcı denemeyi beğendi: "uygulamaya entegre edilsin". Her yeniliğe sesle ve yazıyla ulaşma (D166).
- [x] Tam CI yeşil (751ba9c, çalışma 52731324095); resimlere bakıldı, küre 1.28.0 ile karşılaştırıldı. İlk çalışmada araç çarkının hiç durmayan saati ekran testini bitirmiyordu; düzeltildi.
- [x] v1.30.0 yayını (da0d9f9, 2026-12-30): özetler, imza (1.28.0 ile aynı) ve izinler denetlendi. Kural: yayın isteğinden sonra "publish" bitene kadar hiçbir şey gönderilmez (yoksa GitHub 403 verir).
- [ ] C5–C10 (ses okyanusu, hafıza takımyıldızı, zaman tüneli, kurulum, belge, ışık kapısı): kullanıcı seçecek.

## v1.29.0 — Yabancı yazıyı çevirme ve Türkçe bulmacalar — 1.30.0 ile birlikte yayında
- [x] Yazı okuma: 14 dil, alfabeyi kendisi bulur, 27 örnek resimde denendi (D152).
- [x] Çeviri: cihazdaki beyin; fotoğrafın üstünde ve altında gösterim; kamera, resim seçme, dosya, ekran yolları.
- [x] Sudoku, mayın tarlası, kare karalamaca: üretici, ipucu, kayıt, ekran (D153).
- [x] Çeviri kalitesi gerçek E4B ile ölçüldü (13 tabela, 11 dil); sık görülen uyarılar için sabit karşılıklar.
- [x] github.com'un yeni sertifika kurumu (D154); Kapı da güncellenmeli.
- [x] Tam CI yeşil (Windows, sanal telefon), resimlere bakıldı, kullanıcıya gönderildi.
- [x] Kullanıcı onayı (2026-12-28).
- [ ] Yayın: GitHub derlemeyi başlatmadı (hesabın ödeme / harcama sınırı). Hesap düzelince yalnız `release` çalışması 52401105114 yeniden başlatılır
  (`rerun-failed-jobs`); yeni commit gerekmez, böylece `ci` boşuna çalışmaz. Aralık'ta depoda yaklaşık 17.700 dakika derleme çalıştı: denemeleri biriktirip az gönder.
- Yapılmayacak (kullanıcı: "bu ikisi yeterli"): PhET, bitchat.

## v1.28.0 — Telefonda eller, harita yolları, dolu cevaplar — yayında
- [x] Yol cümleleri (yazıyla, sesle, arama kutusunda), 1.955 cümlede yanlış okunan yok (D151).
- [x] Cevap kuralları ve cümleye uyan yönergeler; gerçek E4B ile konuşma sınavı.
- [x] Seçilen beyin açılamayınca söylenir, yeniden seçince denenir.
- [x] Telefonun elleri: hizmet, izin sorusu, ayarlar, klasörler, "Rick'i durdur".
- [x] Sanal telefonda baştan sona (bas, yaz, yorumlara in, sor, reddet, boş yer; harita: yol, sürüş, arka plan).
- [x] Tam CI yeşil (69b9aae), resimlere bakıldı, kullanıcıya gönderildi.
- [x] Kullanıcı onayı ("Ver", 2026-12-24).
- [x] v1.28.0 yayını (8e6ec3f).
- [ ] Kullanıcının telefonunda: gerçek uygulamalarda (YouTube, WhatsApp) deneme.

## v1.27.0 — Rick'in bilgisayardaki elleri (D150) — yayında
- [x] Karar çekirdeği: komutlar, adla bulma, risk sözleri, kendi komutlar, günlük, geri alma, çok adımlı iş (`core/pc`).
- [x] Windows yardımcısı (`desktopApp/hands/RickHands.cs`) ve Kotlin tarafı; ekrandaki yazıyı okuyup basma; dosya bulma; oyun kipi.
- [x] Sohbet, onay düğmeleri, ayar satırları, yerel beynin anahtarı.
- [x] GitHub'ın Windows makinesinde Edge, Chrome ve Not Defteri ile deneme yeşil (`WindowsHandsTest`). Çok adımlı işin adım seçimi Gemma 4 E4B ile 10 örnekte 10 doğru.
- [x] Resimler kullanıcıya gösterildi, yayın onayı alındı ("evet", 2026-12-24). Sürüm adayının tam CI'ı yeşil (f337066).
- [ ] Kullanıcının bilgisayarında: YouTube'da "reklamı geç", çok adımlı işin hızı, oyun açılınca belleğin boşalması.

## v1.26.14 — R8 ile daha küçük uygulama (D149) — yayında
- [x] R8 iki uygulamada açık, eksik sınıf yok: Rick 136,4 → 104,8 MB, Kapı 10,8 → 0,8 MB (ölçüldü).
- [x] Yeni denetimler: `libraries`, `brain`, `depth`, `meaning`, yayınlanan sürümün üstüne güncelleme, adıyla aranan sınıflar (`check-shrunk-names.py`).
- [x] Küçültmenin bozduğu el kontrolü bulundu ve düzeltildi (Flogger); bütün sanal telefon adımları küçültülmüş uygulamada geçti (5635a41).
- [x] Sürüm adayının (1.26.14) tam CI'ı yeşil (856a2bb), resimlere bakıldı.
- [x] Kullanıcı onayı ("Evet, yayınla", 2026-12-23), v1.26.14 yayını. Geri dönüş: `v1.26.13` etiketi, `-Pjarvis.shrink=false` ile daha yüksek numaralı sürüm.

## v1.26.13 — Acil durum metni, dosya denetimi, çevrimdışı harita — yayında
- [x] Acil durum metni (D144).
- [x] "Dosyaları denetle" (D145).
- [x] Harita (D146): dosya üretici, yol, arama, sesli tarif, sohbet komutları, telefon ve bilgisayar ekranı, Android konumu.
- [x] Harita ekranının çizimleri kullanıcıya gönderildi (2026-12-22).
- [x] Türkiye denetimi (81 il, uzaklıklar, yerler) yeşil.
- [x] Harita dosyası denetlendi (kaynak özeti, her bayt, ClamAV: temiz), yayınlandı (`harita-2026-12-23`) ve kilit dosyasına yazıldı.
- [x] Emülatör resimlerinde bulunan üç hata düzeltildi: karışan yollar (iki çizim tek kalemle), varış saati (dakika:saniye), onay ekranında koyu zeminde siyah yazı.
- [x] Emülatörde baştan sona (düzeltmelerden sonra yeniden): indirme, konum izni, "neredeyim", eczane, rota, arka planda sürüş.
- [x] Tam CI yeşil (9d1bf13), resimlere bakıldı, kullanıcı onayı ("Ver", 2026-12-23), v1.26.13 yayını.
