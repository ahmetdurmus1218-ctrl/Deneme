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

## Doğrulanmayan
- Yerelde derleme yapılamıyor (Google Maven kapalı). Sonuçlar GitHub Actions `ci` çalışmasından okunur.

## Sırada
1. CI sonucunu kontrol et.
2. İmzalı deneme APK'sı (1.32.2-test, kod 13202) ve Windows paketi.
3. 1.34: cihaz profili, şarjdayken izinli otomatik ayar, geri dönüş, kapatma.
4. Küçük model eğitimi araştırması.
