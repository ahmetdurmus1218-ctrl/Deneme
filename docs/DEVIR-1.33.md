# Rick 1.33 devir notu

Bu dosya, işi devralacak kişi ya da araç içindir. Her anlamlı adımdan sonra güncellenir.

- **Dal:** `claude/rick-133` (`rick/next-13202` @ 35e4e89 üzerine).
- **Kural:** Onay olmadan sürüm yayımlanmaz. `main`'e birleştirme yok, `.github/release-request` ve `v*` etiketi yok.

## Yapılan
- `rick/next-13202` incelendi. İki iş akışı da tek bir testten kırmızıydı: `AdaptiveTest.completeTurnsAndVerbatimInstructions`.
- Sebep: `compactForExpert` içindeki `(?i)` her iki sözcüğü "ad soyad" sayıyordu, geçmiş hiç kısalmıyordu. Düzeltildi.
- `followUp`: PC'de "aynı", "İkincisi" tanınmıyordu. Düzeltildi.
- Kısaltmalar tek yerde: `core/.../text/Abbreviations.kt` (26B cümle bölme, PC seslendirme, altyazı, özet).
- PC'de ilk cümle, sahnesi bitmeden seslendirilir (`AssistantEvent.Opening`).
- Performans ekranı: kurulu modellerin karşılaştırma tablosu (12 soru: hesap, Türkçe, mantık, komut), son cevapların ilk kelime / ilk ses / toplam orta değerleri, sohbetsiz dışa aktarma.

- İmzalı deneme derlemesi: `.github/workflows/rick-133-test.yml` (yalnız `.github/rick-133-sign-request` değişince). Çıktı `tools/rick-133-public.pem` ile şifreli; devralan kendi açık anahtarını koymalı.
- 1.34 (kod hazır, telefonda denenmedi): izinle, şarjda, serinken ve boştayken 26B'nin çekirdek sayısı / önden okuma denemesi (`ExpertTuning`, `ExpertBrain.trial`, `SelfTune`). Uzman sayısı değişmez. Yavaş kalırsa geri alınır; kapatılabilir. PC'de uzman önbelleği denemeleri kapatılabilir (`pcTrials`).

## Doğrulanan (2027-01-02, c4b061f)
- `ci` bütünüyle yeşil: birim testleri, lint, Windows MSI, virüs taraması, emülatörde güncelleme / ekran / harita / indirme.
- İmzalı deneme APK'sı (8d26715, kod 13202) derlendi; imza, paket, ABI ve izinler 1.32.1 ile eşleşti. Çıktı şifreli artifact'te; henüz kimseye teslim edilmedi.

## Doğrulanmayan
- Gerçek telefonda hiçbir şey denenmedi. 26B denemesinin süresi, ısı ve pil etkisi ölçülmeli.
- 1.32.1 ile yeni derlemenin hız karşılaştırması yapılmadı.

## Sırada
1. Teslim bekliyor: APK/MSI'yi taslak sürüme koyma adımını güvenlik denetimi durdurdu; Claude yeniden denemeyecek. Açık, şifresiz artifact kullanma: depo herkese açık.
2. Araştırma: `docs/ARASTIRMA-1.33.md` (eğitim yapılmadı; 26B düşük bellek yöntemi denenmedi).
