#!/usr/bin/env python3
"""Writes the lesson from which slim.py learns what Turkish use needs: the full brain's own answers to everyday requests (none of
them in the exam), Turkish Wikipedia articles and any Turkish texts named. teach.py <llama-server> <model> <out.txt> [text ...]"""
import json, os, sys, time, urllib.parse, urllib.request

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from questions import SYSTEM
from run import PORT, Server

ASKED = """'Hiç birşey söylemedimki' cümlesinin yazım yanlışlarını düzelt.
'Göze girmek' ve 'gözden kaçmak' deyimlerini birer cümleyle açıkla.
'Çocuk topu attı.' cümlesindeki özneyi, nesneyi ve yüklemi göster.
'Kitap' kelimesinin -i, -e, -de, -den hallerini yaz.
Şu cümleyi kibarca yeniden yaz: 'Sesini kıs, uyuyamıyorum.'
Türkçeye çevir: 'I would rather stay at home tonight, since it might snow.'
Türkçeye çevir: 'He turned a blind eye to the mistakes of his staff.'
İngilizceye çevir: 'Geçen yaz dedemin köyünde iki hafta kaldık, çok eğlendik.'
Bir çiftlikte tavuk ve koyun var: 20 baş, 56 ayak. Kaç koyun var? Adım adım çöz.
Maaşım 42.000 lira, kira maaşımın yüzde 30'u. Kiradan sonra ne kalır?
Uçak 09.50'de kalkıyor, havaalanı 1 saat 20 dakika uzakta, 2 saat önce orada olmalıyım. Evden en geç kaçta çıkmalıyım?
Pazartesi günü başlayan 10 günlük izin hangi gün biter?
Şu isteği JSON yap (eylem, saat, kisi, metin): 'Akşam sekizde Zeynep'i aramayı unutturma.'
Şu isteği JSON yap (eylem, sure): 'On beş dakikalık zamanlayıcı kur.'
Alışveriş listesi yap: menemen ve pilav için gerekenler.
Mercimek çorbası tarifini kısa adımlarla yaz.
Atatürk'ün hayatını beş cümleyle anlat.
Osmanlı Devleti ne zaman ve nasıl kuruldu?
Kapadokya'daki peri bacaları nasıl oluştu?
Deprem anında evde ne yapmalıyım?
Başım ağrıyor ve biraz ateşim var, ne yapayım?
Telefonumun şarjı çabuk bitiyor. Neden olabilir, ne yapabilirim?
Yeni başlayan biri için haftada üç günlük spor planı hazırla.
Patronumdan bir gün izin istemek için kısa bir mesaj yaz.
Ev sahibime kombinin bozulduğunu bildiren resmî bir yazı yaz.
Fotosentezi lise öğrencisine anlat.
Enflasyon nedir, maaşımı nasıl etkiler?
Bir çocuk için uyku öncesi kısa bir masal anlat.
Deniz üstüne dört dizelik bir şiir yaz.
Bugün kendimi yalnız hissediyorum.
Python'da bir listedeki çift sayıların toplamını bulan kod yaz ve açıkla.
Basit bir HTML sayfasında tıklanınca sayan bir düğme yap.
Elektrikli araba mı benzinli araba mı almalıyım? Artılarını ve eksilerini karşılaştır.
Ankara'dan Antalya'ya arabayla giderken nerelerde mola verebilirim?
Bir işi sürekli erteliyorum. Bana bugün uygulayabileceğim üç şey söyle.
Kara delik nedir? Kısa anlat.""".split("\n")
PAGES = """Türkiye|İstanbul|Ankara|Türkçe|Mustafa Kemal Atatürk|Osmanlı İmparatorluğu|Su|Güneş|Kalp|Matematik|Bilgisayar|Futbol|Ekmek|Deprem|Orman|
Müzik|Edebiyat|Ekonomi|Anayasa|Sağlık|Karadeniz Bölgesi|Zeytin|Kedi|Uçak|İnternet""".replace("\n", "").split("|")


def post(path, body):
    r = urllib.request.Request(f"http://127.0.0.1:{PORT}{path}", json.dumps(body).encode(), {"Content-Type": "application/json"})
    return json.load(urllib.request.urlopen(r, timeout=2400))


def main():
    exe, model, out = sys.argv[1:4]
    texts = []
    for i in range(0, len(PAGES), 5):
        for title in PAGES[i:i + 5]:
            url = "https://tr.wikipedia.org/w/api.php?" + urllib.parse.urlencode({"action": "query", "prop": "extracts", "explaintext": 1, "format": "json", "redirects": 1, "titles": title})
            try:
                d = json.load(urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "rick-ci"}), timeout=60))
                texts.append(next(iter(d["query"]["pages"].values())).get("extract", "")[:2200])
            except Exception as e:  # noqa: BLE001 - a page less
                print("no page:", title, e)
        time.sleep(1)
    for f in sys.argv[4:]:
        texts.append(open(f, encoding="utf-8").read()[:9000])
    s, begin = Server(exe, model), time.time()
    for a in ASKED[:int(os.environ.get("TEACH_ASK", "99"))]:
        m = [{"role": "system", "content": SYSTEM}, {"role": "user", "content": a}]
        said, _, _ = s.ask(m, 260)
        prompt = post("/apply-template", {"messages": m, "chat_template_kwargs": {"enable_thinking": False}})["prompt"]
        texts.append(prompt + said)
        if time.time() - begin > 75 * 60: break
    s.close()
    open(out, "w", encoding="utf-8").write("\n\n".join(texts))
    print(f"{len(texts)} texts, {sum(map(len, texts))} letters")


if __name__ == "__main__":
    main()
