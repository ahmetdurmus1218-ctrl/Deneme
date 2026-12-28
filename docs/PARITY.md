# Telefon ↔ PC denkliği (v1.23 denetimi, 2026-12-15)

İlke (bölüm 1): iki parça birbirinden bağımsız, ikisi de tam çalışır. Ortak beyin (`:core`) ve ortak arayüz (`:ui`)
iki tarafta aynıdır; farklar yalnız cihazın donanımından ve işletim sisteminden gelir. Bir iş bir cihazda yoksa Rick
"yapamıyorum" demez, nerede yapılabildiğini söyler (D99).

Denetim yöntemi: `PlatformBridge`'in her üyesinin Android (`AndroidBridge`) ve PC (`DesktopBridge`) tarafında
karşılığı karşılaştırıldı; `FileWorks` ve `FileDesk` işleri tek tek sayıldı.

| Yetenek | Telefon | PC | Not |
|---|---|---|---|
| Sohbet, araçlar, doğrulama, hafıza, kayıtlı sohbetler | ✅ | ✅ | `:core` + `:ui` ortak |
| Dil modeli | ✅ LiteRT-LM (Gemma) | ✅ llama-server (Vulkan) | |
| Konuşma ↔ yazı (Whisper, Piper, yazgı) | ✅ | ✅ | aynı model dosyaları |
| İnternetsiz Wikipedia, belgeler (PDF, Word, Excel, PowerPoint…) | ✅ | ✅ | D114 |
| "Ekrana bak" (ekrandakini sorma) | ✅ her seferinde Android izni | ✅ ekran görüntüsü | D115 |
| "Yalnız benim sesime cevap ver" | ✅ | ✅ | D118 |
| "Gürültüyü temizle" (ses/video) | ✅ | ✅ | D118 |
| Altyazı ve dublajda "kim konuştu" | ✅ | ✅ | D118 |
| Fotoğraftaki yazıyı birebir okuma (Tesseract) | ✅ | ✅ | D119 |
| Fotoğraftaki yabancı yazıyı çevirme (14 dil) | ✅ | ✅ | D152; PC'de canlı kamera yerine resim ya da web kamerası |
| Bulmacalar (sudoku, mayın tarlası, kare karalamaca) | ✅ | ✅ | D153 |
| Sözün bittiğini sesten anlama (Smart Turn) | ✅ | ✅ | D121 |
| Belge aramada Türkçe kelime kökleri (Zemberek) | ✅ | ✅ | D122 |
| Türkçe ses tanıma (balbal-v2) | ✅ | ✅ | D123 |
| Belgelerde anlamla arama (EmbeddingGemma 2) | ✅ | ✅ | D124 |
| Stüdyo 3D, resim, video | ✅ | ✅ | büyük modeller telefonda RAM'e göre |
| Dosya işleri (özet, ses çıkarma, MP3/MP4, altyazı, dublaj, slayt) | ✅ MediaCodec | ✅ FFmpeg | D100 |
| Ses öğrenme ve öğrenilen sesle okuma | ✅ | ✅ | D109 |
| Programdan uygulama | ✅ APK | ✅ Windows uygulaması | D108 |
| Telefon ↔ PC ses bağlantısı | ✅ | ✅ | D58 |
| Kendini geliştirme (düzeltmeler, boşta okuma) | ✅ | ✅ | D37 / D60 |
| **Dudak senkronu** | ❌ | ✅ | D110: motor düz JVM, telefona taşınabilir (kare okuma/yazma MediaCodec işi); sonraki sürüm |
| **Fotoğraf düzenleme** ("arabayı mavi yap") | ❌ | ✅ | D125: FLUX.2 klein 4B, sd-cli ile ekran kartında; telefonda 4B model + 4B metin kodlayıcı birlikte belleğe sığmıyor (Z-Image gibi dakikalar sürer); sonraki sürümde denenecek |
| **Şarkı yapma** | ❌ | ✅ | D111: 5,6 GB model ve dakikalarca işlemci; telefonda pil ve ısı için yok |
| **Gece kendini sınama** | ❌ | ✅ | D112: telefonda gece pil ve ısı için yok |
| Güvenlik duvarı otomasyonu | — | ✅ | telefonda karşılığı: Kale'de INTERNET izni hiç yok |
| Kamera, derinlik, ışık sensörü, el ile yönetim (sistem çapında) | ✅ | kısmen | PC'de web kamerası; sensörler telefonda |
| Hatırlatıcı / alarm | ✅ AlarmManager | ✅ uygulama içi | |

Telefonda olmayan üç iş için Rick, isteği duyunca "şimdilik yalnızca bilgisayarda (Rick PC) var" der
(`LIPS_PC_ONLY`, `MUSIC_PC_ONLY`, gece sınavı düğmesi telefonda görünmez). Sıradaki denklik işi: dudak senkronunun
telefona taşınması.
