# Rick 26B Denemesi

Bilgisayardaki 26B beynin (Gemma 4 26B) telefonda çalışıp çalışmadığını ve hızını ölçen küçük, ayrı bir uygulama. Rick'in yanına kurulur, Rick'e ve dosyalarına dokunmaz.

1. `rick-26b-denemesi.apk` dosyasını indirip kurun.
2. 26B dosyasını (`gemma-4-26B_q4_0-it.gguf`, 14,4 GB) telefonun **İndirilenler** klasörüne alın:
   - Bilgisayarınızdaki Rick'te 26B varsa indirmeyin. Telefonu kabloyla bağlayın ve dosyayı `%LOCALAPPDATA%\Jarvis\models` klasöründen kopyalayın.
   - Yoksa uygulamadaki **İndir** düğmesine basın; indirmeyi tarayıcınız yapar.
3. **Dosyayı seç**'e basın. Uygulama dosyayı denetler ve kendine bir kopya çıkarır (15 GB boş yer gerekir).
4. **Hızını ölç**'e basın, yaklaşık 5 dakika bekleyin. **Sonucu kopyala**'ya basıp sohbete yapıştırın.
5. İsterseniz **26B ile konuş**'a basıp kendiniz deneyin.
6. **26B'yi Rick için kaydet**'e basın: sağlam dosya İndirilenler'e kopyalanır. Rick'te (1.32.0 ve sonrası) Ayarlar → Modeller → **Dosyadan yükle** ile seçin. Yeniden indirme gerekmez.

- Uygulamanın hiçbir izni yoktur; internete çıkamaz. Sohbet kaydedilmez.
- 2022 ve sonrasının güçlü telefonları içindir (ARM, i8mm). Uygulamayı kaldırınca çıkardığı kopya da silinir.
- Motor: [llama.cpp](https://github.com/ggml-org/llama.cpp) b12977 (MIT). Beyin: Google Gemma 4 26B-A4B (Apache 2.0); APK'nın içinde değildir.
- Test anahtarıyla imzalıdır.
