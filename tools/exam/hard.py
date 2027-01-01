#!/usr/bin/env python3
"""The hard exam (D171): everyday Turkish paperwork with traps, and programs, a game, a video job and a drawing that are really run.

    python3 hard.py <llama-server> <model.gguf> <name> <evrak|uretim> <part/parts>

Every paper is made here from a fixed seed, so the right answer is computed, never typed. An answer counts only in the asked form
(an automation reads it); a right value in another form is counted apart. What a brain programs runs without network."""
import base64, json, os, random, re, shutil, subprocess, sys, tempfile, time, urllib.request
from itertools import combinations

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
os.environ.setdefault("EXAM_CTX", "10240")  # what it writes has to fit too
from run import PORT, Server, spoken

EFFORT = os.environ.get("EXAM_EFFORT", "")
HERE = os.path.dirname(os.path.abspath(__file__))
RULE = " Yalnız sonucu yaz; açıklama, birim ya da başka işaret ekleme."


def papers():
    r, out = random.Random(1812), []

    def add(id, text, want, loose=None):
        out.append({"id": id, "ask": text, "want": want, "loose": loose or re.sub(r"[^0-9A-ZÇĞİÖŞÜa-zçğıöşü]", "", want)})

    for n in range(7):  # invoices against payments: one lira missing, a payment in two parts, or nothing wrong at all
        codes = sorted(r.sample(range(101, 990), 5))
        wrong = [] if n in (2, 5) else sorted(r.sample(codes, r.choice((1, 2, 3))))
        bills, pays = [], []
        for c in r.sample(codes, 5):
            total = r.randint(120, 980)
            paid = total - (1 if c in wrong else 0)
            bills.append(f"{c} | {total} TL")
            a = r.randint(40, paid - 40)
            pays += [f"{c} | {paid} TL"] if r.random() < .3 else [f"{c} | {a} TL", f"{c} | {paid - a} TL"]
        r.shuffle(pays)
        add(f"odeme{n + 1}", "Faturalar (kod | tutar):\n" + "\n".join(bills) + "\n\nÖdemeler (fatura kodu | tutar):\n" + "\n".join(pays) +
            "\n\nBir faturanın birden çok ödemesi olabilir. Ödemelerinin toplamı tutarına eşit olmayan faturaların kodlarını küçükten büyüğe, "
            "aralarına tek boşluk koyarak yaz. Hepsi tutuyorsa yalnız TAMAM yaz." + RULE, " ".join(map(str, wrong)) or "TAMAM")
    for n in range(5):  # discounts line by line
        lines, total = [], 0
        for k in range(3 + n % 2):
            q, p, d = r.randint(2, 12), r.randrange(20, 400, 10), r.choice((0, 5, 10, 20, 25))
            total += q * p * (100 - d) / 100; lines.append(f"{'Kalem Defter Klasör Zımba'.split()[k]} | {q} adet | birim {p} TL | iskonto %{d}")
        t = f"{total:.2f}".replace(".", ",")
        add(f"iskonto{n + 1}", "\n".join(lines) + "\n\nHer satırın iskontosunu kendi tutarına uygula ve faturanın genel toplamını hesapla. "
            "Kuruşu virgülden sonra iki basamakla, binlik ayırıcı kullanmadan yaz (örnek: 1234,50)." + RULE, t)
    for n in range(3):  # what is missing in the stock
        rows, want = [], []
        for c in sorted(r.sample("ABCDEFGHJK", 4)):
            have, come, need = r.randint(0, 60), r.randint(0, 40), r.randint(30, 90)
            rows.append(f"{c} | depoda {have} | yolda {come} | sipariş {need}")
            if need > have + come: want.append(f"{c}:{need - have - come}")
        add(f"stok{n + 1}", "\n".join(rows) + "\n\nDepodaki ve yoldaki ürünler siparişe yetmiyorsa eksik adedi bul. Yalnız eksiği olanları, alfabetik sırayla "
            "ve aralarına virgül koyarak KOD:ADET biçiminde yaz (örnek: A:5,C:12). Eksik yoksa YOK yaz." + RULE, ",".join(want) or "YOK")
    for n in range(4):  # three suppliers under several conditions at once
        while True:
            s = {c: (r.randint(2, 6), r.randint(3, 9), r.randrange(200, 900, 10)) for c in "ABCDEFG"}
            ok = sorted((sum(s[c][2] for c in t), "".join(t)) for t in combinations(sorted(s), 3) if all(s[c][0] <= 4 for c in t) and sum(s[c][1] for c in t) >= 17)
            if len(ok) > 2 and ok[0][0] < ok[1][0]: break
        add(f"kosul{n + 1}", "Tedarikçi | teslim günü | adet | fiyat\n" + "\n".join(f"{c} | {a} | {b} | {p}" for c, (a, b, p) in s.items()) +
            "\n\nTam üç tedarikçi seç: her biri en geç 4 günde teslim etsin, toplam adet en az 17 olsun, toplam fiyat en düşük olsun. "
            "Kodları alfabetik sırayla bitişik yaz, sonra tek dik çizgi ve toplam fiyat (örnek: ABC|1230)." + RULE, f"{ok[0][1]}|{ok[0][0]}")
    for n in range(4):  # meetings that overlap
        rows, slots = [], []
        for c in "ABCDEF":
            h = r.randrange(540, 1020, 15); d = r.choice((30, 45, 60, 90)); slots.append((c, h, h + d))
        f = lambda m: f"{m // 60:02d}.{m % 60:02d}"  # noqa: E731
        want = [a[0] + b[0] for a, b in combinations(slots, 2) if a[1] < b[2] and b[1] < a[2]]
        add(f"cakisma{n + 1}", "\n".join(f"{c} | {f(a)}-{f(b)}" for c, a, b in slots) + "\n\nAynı salondaki bu toplantılardan saatleri çakışan bütün ikilileri bul. "
            "Biri biterken öteki başlıyorsa çakışma sayılmaz. İkilileri alfabetik sırayla, aralarına virgül koyarak yaz (örnek: AB,CE). Çakışma yoksa YOK yaz." + RULE,
            ",".join(want) or "YOK")
    for n in range(2):  # the last approved record, not the last record
        rows, best = [], None
        for k in range(7):
            day, h, st = r.randint(1, 28), r.randint(8, 18), r.choice(("onaylandı", "onaylandı", "reddedildi", "bekliyor"))
            no = r.randint(1000, 9999); rows.append(f"{no} | {day:02d}.11.2026 {h:02d}.{r.randint(0, 59):02d} | {st}")
            key = rows[-1].split(" | ")[1]
            if st == "onaylandı" and (best is None or key > best[0]): best = (key, str(no))
        if best: add(f"onay{n + 1}", "\n".join(rows) + "\n\nEn son onaylanan kaydın numarasını yaz." + RULE, best[1])
    msg = ("Yarın 7'de Kadıköy'de buluşalım demiştik ama benim iş uzadı, 7'ye yetişemem. 8 buçuk desen olur. Geçen gittiğimiz yere gitmeyelim, hesabı görünce tadım kaçmıştı. "
           "Sen bir yer bak ama hemen rezervasyon yaptırma, önce bana at. Bu arada Ece gelemiyor değil, sadece biraz geç katılacak. Arabayı da getirmeyeceğim.")
    out.append({"id": "whatsapp1", "chat": True, "ask": f"Arkadaşım bana şu mesajı yazdı:\n\"{msg}\"\n\nBenim ağzımdan kısa bir WhatsApp cevabı yaz. 20.30'a tamam de, yeni bir yer bakıp "
                "ayırtmadan önce ona göndereceğimi söyle, Ece'nin geç gelmesine sorun olmadığını belirt. Tam 3 cümle ve en fazla 45 kelime. Yalnız mesajı yaz.",
                "has": [r"20[.:]30|8 ?buçuk|sekiz buçuk", r"ece", r"gönder|at(ar|ay|ıy|ac)|paylaş|ilet|yolla"], "not": [r"rezervasyon(u)? (yaptırdım|yaptım)", r"ece('nin)? gelem"]})
    out.append({"id": "whatsapp2", "chat": True, "ask": f"Arkadaşım bana şu mesajı yazdı:\n\"{msg}\"\n\nFikrim değişti: 20.30 bana geç geliyor, 20.00'yi öner. Benim ağzımdan kısa bir WhatsApp cevabı "
                "yaz; yeni bir yer bakıp ayırtmadan önce ona göndereceğimi ve Ece'nin geç gelmesine sorun olmadığını da söyle. Tam 3 cümle ve en fazla 45 kelime. Yalnız mesajı yaz.",
                "has": [r"20[.:]00|saat 20|8'(de|e|i)|sekiz", r"ece", r"gönder|at(ar|ay|ıy|ac)|paylaş|ilet|yolla"], "not": [r"ece('nin)? gelem"]})
    return out


def judge(q, said):
    """(counts, right value in another form)"""
    s = said.strip().strip("`").strip()
    if q.get("chat"):
        t = s.strip('"“”').replace("İ", "i").replace("I", "ı").lower()
        lines = len([x for x in re.split(r"(?<=[^\d\s][.!?…])\s+|(?<=\d[.!?])\s+(?=[A-ZÇĞİÖŞÜ])|\n+", s.strip('"“”')) if re.search(r"\w", x)])
        rules = all(re.search(p, t) for p in q["has"]) and not any(re.search(p, t) for p in q["not"])
        return rules and lines == 3 and len(t.split()) <= 45, rules
    clean = lambda x: re.sub(r"[^0-9A-ZÇĞİÖŞÜa-zçğıöşü]", "", x)  # noqa: E731
    tail = s.splitlines()[-1] if s else ""
    return s == q["want"], clean(s) == q["loose"] or clean(tail) == q["loose"]


# --- made things, really run

def code_of(said, kinds):
    blocks = re.findall(r"```(\w*)[^\n]*\n(.*?)(?:```|\Z)", said, re.S)
    for k, b in blocks:
        if k.lower() in kinds: return b
    return max((b for _, b in blocks), key=len) if blocks else said


def shut(cmd, cwd, seconds):
    """Runs a brain's program without network, with little memory and a time limit."""
    net = ["unshare", "-rn"] if subprocess.run(["unshare", "-rn", "true"], capture_output=True).returncode == 0 else []
    env = {"PATH": os.environ["PATH"], "HOME": cwd, "LANG": "C.UTF-8"}
    try:
        p = subprocess.run(net + ["bash", "-c", "ulimit -v 4000000 -f 400000; exec \"$@\"", "x"] + cmd, cwd=cwd, env=env, capture_output=True, text=True, timeout=seconds)
        return p.returncode, (p.stdout + p.stderr)[-1200:]
    except subprocess.TimeoutExpired:
        return -1, "time is up"


BILLS = """
import json
from cevap import eslestir
def f(no, firma, tutar): return {"no": no, "firma": firma, "tutar": tutar}
def o(firma, tutar, aciklama): return {"firma": firma, "tutar": tutar, "aciklama": aciklama}
T = [
 ("tam", [f("F-100","Ada",700), f("F-1000","Ada",700)], [o("Ada",700,"F-1000 odemesi")], {"F-1000":[0]}, []),
 ("iki parca", [f("F-7","Ada",300)], [o("Ada",100,"F-7 ilk"), o("Ada",200,"F-7 kalan")], {"F-7":[0,1]}, []),
 ("belirsiz", [f("F-1","Ada",700), f("F-2","Ada",700)], [o("Ada",700,"havale")], {}, [0]),
 ("iki numara", [f("F-1","Ada",700), f("F-2","Ada",700)], [o("Ada",700,"F-1 F-2")], {}, [0]),
 ("numarasiz tek", [f("F-5","Bora",450)], [o("Bora",450,"fatura bedeli")], {"F-5":[0]}, []),
 ("yok", [f("F-5","Bora",450)], [o("Can",450,"fatura bedeli")], {}, [0]),
]
ok = 0
for ad, fs, os_, es, inc in T:
    try:
        r = eslestir(fs, os_); e = {k: sorted(v) for k, v in r["eslesen"].items() if v}
        good = e == es and sorted(r["inceleme"]) == inc
    except Exception as x: good, r = False, repr(x)
    ok += good; print(("ok  " if good else "XX  ") + ad, "" if good else r)
print("SCORE", ok, len(T))
"""


def test_match(said, d):
    open(d + "/cevap.py", "w").write(code_of(said, ("python", "py"))); open(d + "/t.py", "w").write(BILLS)
    _, o = shut([sys.executable, "t.py"], d, 20)
    m = re.search(r"SCORE (\d+) (\d+)", o)
    return (int(m[1]), int(m[2])) if m else (0, 6), o, None


def test_video(said, d):
    subprocess.run(["ffmpeg", "-loglevel", "error", "-f", "lavfi", "-i", "testsrc=duration=8:size=640x360:rate=25", "-f", "lavfi", "-i", "sine=duration=8", "-pix_fmt", "yuv420p", "-y", d + "/giris.mp4"], check=True)
    open(d + "/is.py", "w").write(code_of(said, ("python", "py")))
    _, o = shut([sys.executable, "is.py"], d, 60)
    if not os.path.exists(d + "/cikis.mp4"): return (0, 5), o, None
    p = subprocess.run(["ffprobe", "-v", "error", "-show_streams", "-show_format", "-of", "json", d + "/cikis.mp4"], capture_output=True, text=True).stdout
    j = json.loads(p or "{}"); v = next((s for s in j.get("streams", []) if s["codec_type"] == "video"), {})
    subprocess.run(["ffmpeg", "-loglevel", "error", "-ss", "0.5", "-i", d + "/cikis.mp4", "-frames:v", "1", "-y", d + "/s.png"])
    gray = subprocess.run(["ffmpeg", "-loglevel", "error", "-i", d + "/s.png", "-vf", "signalstats,metadata=print:key=lavfi.signalstats.SATAVG:file=-", "-f", "null", "-"], capture_output=True, text=True).stdout
    sat = float((re.search(r"SATAVG=([\d.]+)", gray) or [0, "99"])[1])
    checks = {"opens": bool(v), "3 seconds": abs(float(j.get("format", {}).get("duration", 0)) - 3) < .25, "320 wide": v.get("width") == 320,
              "silent": not any(s["codec_type"] == "audio" for s in j.get("streams", [])), "grey": sat < 6}
    return (sum(checks.values()), 5), json.dumps(checks) + "\n" + o[-300:], d + "/s.png"


def page(d, actions, shot):
    open(d + "/a.json", "w").write(json.dumps(actions))
    p = subprocess.run([sys.executable, HERE + "/page.py", d + "/index.html", d + "/a.json", shot], capture_output=True, text=True, timeout=150)
    try: return json.loads(p.stdout.splitlines()[-1])
    except Exception: return {"errors": [p.stderr[-500:] or "no answer"], "out": []}  # noqa: BLE001


def test_game(said, d):
    open(d + "/index.html", "w").write(code_of(said, ("html",)))
    g = "(()=>{const o=window.oyun;return o?[o.skor,o.bitti,o.yilan&&o.yilan.length,JSON.stringify(o.yilan&&o.yilan[0])]:null})()"
    r = page(d, [["eval", g], ["wait", 700], ["eval", g], ["key", "ArrowDown"], ["wait", 500], ["eval", g],
                 ["eval", "(()=>{const o=window.oyun;if(!o)return null;const h=o.yilan[0];o.yem={x:h.x,y:h.y+1};return o.skor})()"], ["wait", 700], ["eval", g], ["wait", 7000], ["eval", g]], d + "/s.png")
    o = (r["out"] + [None] * 6)[:6]
    checks = {"no error": not r["errors"], "canvas": bool(r.get("canvas")), "moves": bool(o[0] and o[1] and o[0][3] != o[1][3]), "key works": bool(o[1] and o[2] and o[1][3] != o[2][3]),
              "eats": bool(o[4] and isinstance(o[4][0], (int, float)) and o[3] is not None and o[4][0] > o[3]), "ends at the wall": bool(o[5] and o[5][1])}
    return (sum(checks.values()), 6), json.dumps(checks) + " " + json.dumps(r)[:500], d + "/s.png"


def test_form(said, d):
    open(d + "/index.html", "w").write(code_of(said, ("html",)))
    get = "document.getElementById('sonuc').innerText.trim()"
    r = page(d, [["fill", "#tutar", "1000"], ["fill", "#oran", "20"], ["click", "#hesapla"], ["eval", get], ["fill", "#tutar", "249,90"], ["fill", "#oran", "10"], ["click", "#hesapla"], ["eval", get],
                 ["fill", "#tutar", "abc"], ["click", "#hesapla"], ["eval", get]], d + "/s.png")
    o = ([str(x) for x in r["out"]] + [""] * 3)[:3]
    checks = {"no error": not r["errors"], "1.200,00": o[0] == "1.200,00 TL", "274,89": o[1] == "274,89 TL", "wrong input": o[2] == "Geçersiz tutar"}
    return (sum(checks.values()), 4), json.dumps(checks) + " " + json.dumps(r, ensure_ascii=False)[:500], d + "/s.png"


def test_cube(said, d):
    open(d + "/index.html", "w").write(code_of(said, ("html",)))
    r = page(d, [["pixels"], ["wait", 600], ["pixels"]], d + "/s.png")
    o = (r["out"] + [None, None])[:2]
    checks = {"no error": not r["errors"], "draws": bool(o[0] and o[0]["colours"] > 3 and o[0]["seen"] > .01), "turns": bool(o[0] and o[1] and o[0]["hash"] != o[1]["hash"])}
    return (sum(checks.values()), 3), json.dumps(checks) + " " + json.dumps(r)[:400], d + "/s.png"


def test_svg(said, d):
    m = re.search(r"<svg.*?</svg>", said, re.S)
    s = m[0] if m else ""
    open(d + "/index.html", "w").write("<body style='margin:0'>" + s)
    r = page(d, [["pixels"]], d + "/s.png")
    checks = {"complete": bool(s), "no script": "<script" not in s, "enough shapes": len(re.findall(r"<(circle|rect|path|polygon|ellipse|line|polyline)", s)) >= 8,
              "colours": len(set(re.findall(r"#[0-9a-fA-F]{3,6}\b", s))) >= 5, "no error": not r["errors"]}
    return (sum(checks.values()), 5), json.dumps(checks), d + "/s.png"


MADE = [
    ("mutabakat", test_match, 1500, "Python ile `eslestir(faturalar, odemeler)` fonksiyonunu yaz. faturalar: {\"no\": \"F-100\", \"firma\": \"Ada\", \"tutar\": 700} sözlüklerinin listesi. "
     "odemeler: {\"firma\": \"Ada\", \"tutar\": 700, \"aciklama\": \"...\"} sözlüklerinin listesi. Sonuç: {\"eslesen\": {fatura_no: [ödeme sıra numaraları]}, \"inceleme\": [ödeme sıra numaraları]} "
     "(sıra numarası 0'dan başlar). Kurallar: açıklamada tam olarak bir fatura numarası geçiyorsa ve firma aynıysa ödeme o faturaya bağlanır (parçalı ödeme olabilir). F-100 ile F-1000 karışmamalı. "
     "Açıklamada birden çok fatura numarası varsa ödeme incelemeye gider. Hiç numara yoksa: aynı firmanın tutarı ödemeye eşit tek bir faturası varsa ona bağlanır, yoksa ya da birden çoksa incelemeye gider. Yalnız kodu yaz."),
    ("yilan", test_game, 2600, "Tek dosyalık bir HTML yılan oyunu yaz (JavaScript içinde, dış dosya yok, canvas üzerinde, 20x20 kare). Yılan sayfa açılınca kendiliğinden sağa gitmeye başlasın, saniyede yaklaşık 7 kare ilerlesin. "
     "Ok tuşlarıyla yönetilsin. Yem yiyince uzasın ve skor 1 artsın, duvara ya da kendine çarpınca oyun bitsin ve ekranda 'Oyun bitti' yazsın. Skor Türkçe görünsün. "
     "Oyunun durumu window.oyun nesnesinde dursun ve oyun hep onu kullansın: oyun.skor, oyun.bitti (true/false), oyun.yilan ({x, y} karelerinin dizisi, ilki baş), oyun.yem ({x, y}). Güzel görünsün. Yalnız kodu yaz."),
    ("video", test_video, 900, "Python betiği yaz: ffmpeg programını subprocess ile çağırarak aynı klasördeki giris.mp4 dosyasının 2. saniyesinden 5. saniyesine kadar olan bölümünü kessin, genişliğini 320 piksele indirsin "
     "(oran korunsun, yükseklik çift sayı olsun), siyah beyaz yapsın, sesini kaldırsın ve cikis.mp4 olarak kaydetsin. Dosya varsa üzerine yazsın. Yalnız kodu yaz."),
    ("kdv", test_form, 1500, "Tek dosyalık bir HTML sayfası yaz: KDV hesaplayıcı. id'si tutar ve oran olan iki metin kutusu, id'si hesapla olan bir düğme, id'si sonuc olan bir alan olsun. Düğmeye basınca KDV dahil toplam Türk biçiminde yazsın: "
     "1000 ve 20 için tam olarak '1.200,00 TL'. Kullanıcı kuruşu virgülle yazabilir (249,90). Tutar sayı değilse tam olarak 'Geçersiz tutar' yazsın. Güzel ve sade görünsün. Yalnız kodu yaz."),
    ("kup", test_cube, 1800, "Tek dosyalık bir HTML sayfası yaz: canvas üzerinde, hiçbir kütüphane kullanmadan, kendi ekseni etrafında dönen, yüzleri farklı renklerde ve gölgeli üç boyutlu bir küp. Arka yüzler görünmesin, koyu ve şık bir arka plan olsun. Yalnız kodu yaz."),
    ("cizim", test_svg, 1800, "SVG ile bir resim çiz (viewBox 0 0 400 300): gece vakti deniz kıyısında bir ev, evin yanan pencereleri, bir ağaç, gökte dolunay ve yıldızlar, denizde ayın yansıması. Yalnız SVG kodunu yaz."),
]


def ask(text, tokens, think):
    body = {"messages": [{"role": "system", "content": "Sen Rick'sin: Türkçe konuşan, kurallara tam uyan kişisel bir asistan."}, {"role": "user", "content": text}],
            "temperature": 0.3, "top_k": 40, "top_p": 0.95, "seed": 7, "max_tokens": tokens, "chat_template_kwargs": {"enable_thinking": think}}
    # Room enough that no brain is cut off in the middle: with 700 tokens to think and 1,800 to write, two of them fell only because of that.
    if EFFORT: body.update(reasoning_effort=EFFORT, max_tokens=tokens + 3000, chat_template_kwargs={"reasoning_effort": EFFORT})
    elif think: body.update(max_tokens=tokens + 3000, reasoning_budget_tokens=3000)
    else: body.update(max_tokens=6000)
    r = urllib.request.Request(f"http://127.0.0.1:{PORT}/v1/chat/completions", json.dumps(body).encode(), {"Content-Type": "application/json"})
    d = json.load(urllib.request.urlopen(r, timeout=3000))
    return spoken(d["choices"][0]["message"].get("content") or ""), d["usage"]["completion_tokens"], d["choices"][0].get("finish_reason"), (d.get("timings") or {}).get("predicted_per_second")


def main():
    exe, model, name, group, part = sys.argv[1:6]
    n, m = map(int, part.split("/")); todo = (papers() if group == "evrak" else MADE)[n - 1::m]
    s, got, near, of, rows = Server(exe, model), 0, 0, 0, {}
    end = time.time() + 60 * float(os.environ.get("EXAM_MINUTES", "120"))
    for q in todo:
        id = q["id"] if group == "evrak" else q[0]
        if time.time() > end: print("!! time is up before", id, flush=True); break
        b = time.time()
        try:
            if group == "evrak":
                said, used, why, tps = ask(q["ask"], 200, True)
                a, z = judge(q, said); got += a; near += z and not a; of += 1; rows[id] = int(a)
                print(f"## {id} [{'OK' if a else 'form' if z else 'XX'}] {time.time() - b:.0f} s, {used} tokens ({why}), {tps and round(tps, 1)} tok/s; wanted {q.get('want')!r}\n{said[:600]}", flush=True)
            else:
                said, used, why, tps = ask(q[3], q[2], False)
                print(f"## {id} {time.time() - b:.0f} s, {used} tokens ({why}), {tps and round(tps, 1)} tok/s\n{said}", flush=True)
                d = tempfile.mkdtemp()
                (a, z), log, shot = q[1](said, d)
                got += a; of += z; rows[id] = f"{a}/{z}"
                print(f"## {id} RESULT {a}/{z}\n{log}", flush=True)
                if shot and os.path.exists(shot):
                    subprocess.run(["ffmpeg", "-loglevel", "error", "-i", shot, "-vf", "scale=480:-2", "-q:v", "6", "-y", d + "/s.jpg"])
                    if os.path.exists(d + "/s.jpg"): print(f"PICTURE {name} {id} " + base64.b64encode(open(d + "/s.jpg", "rb").read()).decode(), flush=True)
                shutil.rmtree(d, ignore_errors=True)
        except Exception as e:  # noqa: BLE001 - one failed answer is a result too
            of += 1 if group == "evrak" else 0; rows[id] = 0; print(f"## {id} !! {type(e).__name__}: {e}", flush=True)
    s.close()
    print("##### HARD " + json.dumps({"name": name, "group": group, "part": part, "right": got, "near": near, "of": of, "rows": rows}, ensure_ascii=False), flush=True)


if __name__ == "__main__":
    main()
