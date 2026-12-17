# Rick: sohbetten başlayıp sonuca kadar giden işler

## Akış
- Yazı ve ses aynı yönlendirmeden geçer. "Yılan oyunu yap" mevcut Atölye'yi, "Yılan resmi çiz" Stüdyo'yu kullanır. Bir araç yoksa normal sohbet onu yapmış gibi konuşmaz.
- Ekli fotoğraf ya da belge için "oku", "tahlili açıkla" veya desteklenen bir dönüştürme isteği ilgili dosyayı kullanır. Okunabilen kaynak metni ağır modelden önce göster; eksik değerleri doldurma.
- Sohbet bir işin beklediğini, çalıştığını, bittiğini ya da neden durduğunu gösterir. Stüdyo ve Atölye aynı işi gösterir; ekran değiştirmek işi durdurmaz ve biten iş ekrana zorla geçirmez.
- Uygulama çıktısı ancak geçerli dosyalar ve geçen testler varsa açılabilir. HTML önizlemesi, çalışır oyun veya native Android APK ile aynı değildir.
- Telefonda bazı işler tek bir modeli veya aynı kaynakları kullanır. Aynı anda sınırsız üretim vaat etmek yerine gerçek sıra ve durdurma gösterilir. Kalite veya çevrimdışı çalışma sessizce değiştirilmez.

## Doğrulama
1. Normal sohbetten Türkçe yazı ve ses benzeri girişle bir oyun başlat; sohbetten ayrıl, Atölye'de aynı projeyi ve durumu gör. Hazır olunca aç. Dokunmatik yön, skor ve yeniden başlatmayı kontrol et.
2. Bozuk JavaScript ve başarısız test ile hazır düğmesi çıkmadığını, ilk hatanın dosyasıyla gösterildiğini denetle. Native C/APK isteğinin yanlış dil veya çalışır olmayan çıktı olarak sunulmadığını kontrol et.
3. Sentetik tahlil fotoğrafında okunabilen satırları ve birimleri kaynağa göre denetle; okunamayan değer verilmemeli. Resim okuma, PDF dönüştürme, bozuk dosya, zaman aşımı ve aynı anda çalışan başka bir iş için ayrı kontroller yap.
4. Resim üretirken ekran değiştir; aynı işi Stüdyo'da takip et ve sonucu sohbetten aç. İkinci istek beklerken birincinin ilerlemesini göstermemeli.
5. Hız raporunda ham model çıktısı, ilk doğrulanmış yanıt, ses ve kesilme ayrı görünmeli. Gerçek Vivo süresi emülatör veya sahte model testinden çıkarılmaz.
6. Android kurulum kontrolü: aynı paket/imza, daha yüksek sürüm, internet izni eklenmemesi, eski kurulumun üzerine güncellemede örnek indirilen model/veri ve ayarların korunması. APK yalnızca bu kontrollerden sonra paylaşılır.
