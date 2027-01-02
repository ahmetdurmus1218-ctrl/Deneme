# Rick 1.33 / 1.34 araştırma notu (2027-01-02)

## 1. E4B ve 12B sınavı

Depodaki Türkçe sınav (`tools/exam/questions.py`, D167), otomatik işaretlenen 33 soru. Bulutta, 4 işlemci çekirdeğinde,
PC'nin GGUF dosyalarıyla (llama.cpp). **Telefonun LiteRT modeli ve hızı değildir.**

| Grup | E4B Q4_0 | 12B QAT Q4_0 |
|---|---|---|
| Dil | 6/10 | 6/10 |
| Mantık | 2/4 | 2/4 |
| Hesap | 4/5 | 4/5 |
| Komut | 3/4 | 4/4 |
| Metin | 2/3 | 2/3 |
| Bilgi | 3/4 | 3/4 |
| Çeviri | 3/3 | 2/3 |
| **Toplam** | **23/33** | **23/33** |
| Soru başı orta süre | 2,4 sn | 6,6 sn |
| Yazma hızı | 9,2 token/sn | 3,4 token/sn |

Bu küçük sınavda 12B, E4B'den daha doğru çıkmadı ve yaklaşık 2,7 kat yavaştı. 33 soru, küçük farkları ayırmaya yetmez.

## 2. Küçük model eğitimi (26B öğretmen)

Henüz hiçbir eğitim yapılmadı.

- Gemma 4, Apache 2.0 ile yayımlandı (Google açık kaynak blogu). Değiştirmeye izin var. Çıktılarla damıtma için ayrı bir
  yasak görmedim; bu benim çıkarımım, hukuki görüş değil.
- Ücretsiz GPU: Kaggle haftada 30 saat, iki T4 (SMS doğrulaması ister). Colab'ın ücretsiz sınırı yayımlanmıyor.
- Unsloth belgesi E4B LoRA için iki farklı bellek rakamı veriyor (10 GB ve 17 GB); 12B için rakam vermiyor.
  Tahminim: E4B tek T4'te denenebilir, 12B zor.
- Asıl risk telefona geri koymak: LiteRT-LM'e çeviren bir geliştirici int4 dosyada tekrar döngüsü gördü, çalışan int8
  dosya 8,35 GB oldu (bugünkü E4B 3,66 GB). Bir başkasında sohbet şablonu cihazda hata verdi.
- Yol: (1) eğitimde hiç kullanılmayacak, daha büyük bir sınav; (2) 26B ile, özel sohbet kullanmadan örnek veri;
  (3) Kaggle'da E4B LoRA; (4) aynı sınav ve hız ölçümü; (5) her alanda daha iyi ve daha yavaş değilse, mevcut modelin
  yanına ayrı dosya olarak ekleme. Gerekli olan: kullanıcının Kaggle hesabı.

## 3. Düşük bellek yöntemleri (26B)

- **Janas** (github.com/prabanta-dev/janas): uzmanları diskten akıtma, RAM'de uzman önbelleği, `O_DIRECT`, ölçüme göre
  iş parçacığı, taslak modelle hızlandırma. Yalnız Linux ve Windows (x86-64); Android yok. Lisans GPL-3.0: kodunu almak
  Rick'in lisansını etkiler. Rick'e alınmadı.
- **gemma-phone-moe-stream** (github.com/lighteningAB/gemma-phone-moe-stream, MIT): tek telefonda (Nothing Phone 3)
  `O_DIRECT` + sabit uzman havuzu ile 4,54 → 14,11 token/sn ve 11,4 → 6,9 GB bellek; ısınınca yaklaşık %30 yavaşlıyor.
  Yazarı, aynı ayarlarla çıktının değişmediğini söylüyor. Rick'in `brain.cpp` dosyası bugün mmap + önden okuma kullanıyor;
  en umut veren sonraki adım bu yöntemi **deneme olarak** eklemek ve gerçek telefonda ölçmek. Varsayılana alınmadı.
- Uzman sayısını 8'den 6'ya indirmek hız verir ama cevabı değiştirir; 26B kalite ayarı değiştirilmedi.

## 4. Gerçek telefonda ölçülmesi gerekenler

İlk kelime, ilk ses, model geçişi, RAM, sıcaklık, pil; şarjdaki 26B denemesinin süresi ve kazancı.

## Kaynaklar
- https://opensource.googleblog.com/2026/03/gemma-4-expanding-the-gemmaverse-with-apache-20.html
- https://aiagentskit.com/blog/google-colab-vs-kaggle-notebooks-free-gpu/
- https://unsloth.ai/docs/models/gemma-4/train
- https://johnoreilly.dev/posts/formai-gemma4-lora/
- https://dev.to/jdshah/my-fine-tuned-gemma-4-loaded-fine-then-broke-on-the-first-message-1nef
- https://explainx.ai/blog/janas-run-moe-llms-larger-than-ram-stream-experts-ssd-october-2026
- https://github.com/lighteningAB/gemma-phone-moe-stream
