#!/usr/bin/env python3
"""The chip check (D168) on an emulator, which has no such chip: first the app as people get it, then with a stand-in
library that works, dies, hangs or lacks something. emulator.py <the app> <the app with the stand-in> <0.net>"""
import importlib.util, os, subprocess, sys, time

here = os.path.dirname(os.path.abspath(__file__))
spec = importlib.util.spec_from_file_location("smoke", os.path.join(here, "..", "..", "tools", "android-smoke.py"))
S = importlib.util.module_from_spec(spec)
spec.loader.exec_module(S)
APP = "io.github.ahmetdurmus1218.jarvis.cipkontrol"
os.makedirs("smoke-shots", exist_ok=True)


def picture(name):
    with open(f"smoke-shots/chip-{name}.png", "wb") as f:
        f.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)


def pick(name):
    """The phone's own file chooser, which opens in the downloads."""
    S.tap(S.wait_for(S.text_is("2. İnen dosyayı seç"), "the choose button"))
    S.tap(S.wait_for(S.text_is(name), f"{name} in the chooser", timeout=30))


def case(name, title, *more, mode="", limit=60, file=None):
    S.adb("shell", "setprop", "debug.rick.chip", f"'{mode}'")
    S.adb("shell", "am", "force-stop", APP)
    S.adb("shell", "am", "start", "-W", "-n", f"{APP}/.MainActivity")
    button = S.wait_for(S.text_is("Denemeyi başlat"), "the start button")
    if name == "yok": picture("ilk")
    if file: pick(file)
    else: S.tap(button)
    S.wait_for(S.text_is("Sonucu kopyala"), f"{name}: the result", timeout=limit)
    if S.find(S.text_is(title)) is None: sys.exit(f"{name}: not '{title}' but " + "\n".join(S.screen_texts()))
    picture(name)
    for t in more:
        S.wait_for(S.text_has(t), f"{name}: {t}", timeout=5)
    assert S.adb("shell", "pidof", APP, check=False).strip(), "the app is gone"
    report = ""
    for _ in range(6):
        long = [S.label(n) for n in S.nodes(S.dump()) if "\nyol: " in S.label(n)]
        if long:
            report = long[0]
            break
        S.adb("shell", "input", "swipe", "500", "1700", "500", "600", "200")
        time.sleep(1)
    print(f"=== {name}\n{report}\n", flush=True)
    if file:
        assert "(35B dosyası)" in report and "bellek-hizi" not in report
        return report
    assert "bellek-hizi|OK" in report and "depo-hizi|OK" in report, "memory and storage must be measured"
    return report


app, fake, net = sys.argv[1:]
S.adb("install", app)
failed = []


def check(name, title, *more, says=(), **how):
    """One case. A failed one does not keep the others from being seen."""
    try:
        r = case(name, title, *more, **how)
        for t in says: assert t in r, f"the report lacks '{t}'"
    except (AssertionError, SystemExit) as e:
        picture(name + "-kusur")
        print(f"FAIL {name}: {e}", flush=True)
        failed.append(name)


check("yok", "Çip motoru kullanılamıyor", "Çip kütüphanesi açılmıyor", "Bellek hızı", says=["kutuphane|YOK"])
S.adb("install", "-r", fake)
check("tamam", "Çip motoru çalışıyor", "35B'nin hızlı yolu açık", mode="ok", says=["yol: ayrı program", "bitti|OK|cip"])
check("icerde", "Çip motoru çalışıyor", mode="inside", says=["yol: uygulama içi"])
check("liste-yok", "Çip çalışıyor, hızlı yol kapalı", "35B'nin hızlı yolu kapalı", mode="nolist")
check("yazma-yok", "Çip denemesi tamamlanmadı", "Hazır dosya yüklenemedi", "35B'nin hızlı yolu açık", mode="nostore")
check("cokme", "Çip denemesi tamamlanmadı", "Program burada durdu", mode="crash", says=["çip programı durdu", "öteki yol (durdu)"])
check("takilma", "Çip denemesi tamamlanmadı", "Program burada takıldı", mode="hang", limit=120)

# The file of the 35B: the real one, chosen as people choose it. Then one that is not it.
S.adb("push", net, "/sdcard/Download/0.net")
with open("yanlis.net", "wb") as f: f.write(b"x" * 5000)
S.adb("push", "yanlis.net", "/sdcard/Download/yanlis.net")
check("dosya", "35B dosyası çalışıyor", "Telefon dosyayı kabul etti", "Sonuç tutarlı", mode="ok", file="0.net", says=["yukleme|OK|18808094 bayt", "yol: kütüphane 9"])
check("dosya-red", "Telefon dosyayı kabul etmedi", mode="refusefile", file="0.net", says=["öteki kütüphane:", "yukleme|HATA"])
check("dosya-kaldi", "Dosya açıldı, çalışması eksik", mode="nofile", file="0.net", says=["calisma|HATA"])
try:
    S.adb("shell", "am", "force-stop", APP)
    S.adb("shell", "am", "start", "-W", "-n", f"{APP}/.MainActivity")
    pick("yanlis.net")
    S.wait_for(S.text_has("Dosya eksik ya da başka bir dosya"), "the word about a wrong file")
    picture("dosya-yanlis")
except SystemExit as e:
    picture("dosya-yanlis-kusur")
    print("FAIL dosya-yanlis:", e)
    failed.append("dosya-yanlis")
S.adb("shell", "setprop", "debug.rick.chip", "''")
if failed: sys.exit(f"failed: {failed}")
print("The chip check behaves in all eleven cases.")
