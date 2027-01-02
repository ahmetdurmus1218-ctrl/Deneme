# Rick 1.33 devir notu

Bu dosya, işi devralacak kişi ya da araç içindir. Her anlamlı adımdan sonra güncellenir.

- **Dal:** `claude/rick-133` (`rick/next-13202` @ 35e4e89 üzerine).
- **Kural:** Onay olmadan sürüm yayımlanmaz. `main`'e birleştirme yok, `.github/release-request` ve `v*` etiketi yok.

## Yapılan
- `rick/next-13202` incelendi. İki iş akışı da tek bir testten kırmızıydı: `AdaptiveTest.completeTurnsAndVerbatimInstructions`.
- Sebep: `compactForExpert` içindeki `(?i)` her iki sözcüğü "ad soyad" sayıyordu, geçmiş hiç kısalmıyordu. Düzeltildi.
- `followUp`: PC'de "aynı", "İkincisi" tanınmıyordu. Düzeltildi.
- Kısaltmalar tek yerde: `core/.../text/Abbreviations.kt` (26B cümle bölme, PC seslendirme, altyazı, özet).

## Doğrulanmayan
- Yerelde derleme yapılamıyor (Google Maven kapalı). Sonuçlar GitHub Actions `ci` çalışmasından okunur.

## Sırada
1. CI sonucunu kontrol et.
2. PC'de ilk cümle hazır olur olmaz seslendirme.
3. Performans ve doğruluk merkezi (karşılaştırma tablosu, ilk ses, yükleme süreleri, pil).
4. İmzalı deneme APK'sı (1.32.2-test, kod 13202) ve Windows paketi.
5. 1.34: cihaz profili, şarjdayken izinli otomatik ayar, geri dönüş, kapatma.
6. Küçük model eğitimi araştırması.
