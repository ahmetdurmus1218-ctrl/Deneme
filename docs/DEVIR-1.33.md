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

## Doğrulanmayan
- 26B denemesinin süresi, ısı ve pil etkisi gerçek telefonda ölçülmeli.
- Yerelde derleme yapılamıyor (Google Maven kapalı). Sonuçlar GitHub Actions `ci` çalışmasından okunur.

## Sırada
1. CI sonucunu kontrol et.
2. `.github/rick-133-sign-request` dosyasını değiştirip imzalı APK'yı al; Windows MSI `ci` çalışmasının `msi` çıktısında.
3. Küçük model eğitimi ve düşük bellek yöntemleri araştırması (`docs/` altında).
