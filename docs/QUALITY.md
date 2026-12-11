# Kalite kapısı (D68)

Hiçbir sürüm, aşağıdaki dört adımdan geçmeden kullanıcıya gitmez. Amaç, hataları kullanıcının telefonunda
değil, bizde yakalamak.

## 1. Otomatik çizim
- `tools/studio-gallery.sh`, Stüdyo'nun gerçek koduyla sabit bir istek listesini çizer
  (`StudioGalleryTest`). Listede şablonlar, düzenlemeler, şemalar, grafikler, dil modeli örnekleri ve fotoğraftan 3D var.
- Her sahne telefonun gösterdiği yoldan çizilir: uygulama kareyi ister, sayfa JPEG verir (D67).
  Aynı sahne bir de masaüstü gibi doğrudan çizilir.

## 2. Otomatik kontroller (birini geçemeyen sürüm çıkmaz)
| Kontrol | Sınır |
|---|---|
| Sayfa hatası | hiç olmamalı |
| Boş ekran | 3D'de karenin en az %3'ü, şema ve grafikte en az %1'i çizim olmalı |
| Kadraj | çizim, karenin eninin ya da boyunun en az %40'ını kaplamalı |
| Telefon = masaüstü | iki çizim arasındaki ortalama gri fark en çok 14 (0–255) |
| Onaylı hali | onaylı resimden ortalama gri fark en çok 4; fazlası "değişti, onay bekliyor" sayılır |

## 3. Hakem
- Claude galeriyi (`build/studio-gallery/out/gallery.png`) kendisi açıp her resme bakar. Ölçütler:
  - Etiketler okunuyor mu, kesiliyor mu, üst üste biniyor mu?
  - Çizim kadraja oturuyor mu?
  - Telefonda yazılar yeterince büyük mü?
  - Işık doğal mı, yüzeylerde "plastik" görüntü ya da yanık beyaz var mı?
  - Havada duran ya da iç içe geçen parça var mı?
- Bulunan her sorun düzeltilir ve galeri yeniden çalıştırılır.
- Otomatik kontrolün kaçırdığı türden bir sorun bulunursa, mümkünse kontrol listesine eklenir.

## 4. Kullanıcı onayı
- Galeri kullanıcıya gönderilir. Kullanıcı "onay" derse:
  - `tools/studio-gallery.sh --approve all` çalıştırılır;
  - resimler `tools/studio-gallery/approved/` klasörüne commit'lenir.
- Onaylanmamış ya da değişmiş resim varken `--check` 2 ile çıkar. `release.yml` bu durumda sürüm çıkarmaz.
  CI (`ci.yml`) aynı durumda yalnızca uyarı verir.

## Ayrıca
- Emülatör testinde Stüdyo adımı (D67) var:
  - ekranda gerçekten çizim olmalı;
  - parmakla sürükleyince çizim dönmeli.
- Gerçek telefonda denenemeyen her şey sürüm notunda "telefonda denenmedi" diye yazılır.
