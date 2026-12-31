#!/usr/bin/env python3
"""The chip check (D168) on an emulator, which has no such chip: first the app as people get it, then with a stand-in
library that works, dies, hangs or lacks something. emulator.py <the app> <the app with the stand-in>"""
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


def case(name, title, *more, mode="", limit=60):
    S.adb("shell", "setprop", "debug.rick.chip", f"'{mode}'")
    S.adb("shell", "am", "force-stop", APP)
    S.adb("shell", "am", "start", "-W", "-n", f"{APP}/.MainActivity")
    button = S.wait_for(S.text_is("Denemeyi başlat"), "the start button")
    if name == "yok": picture("ilk")
    S.tap(button)
    S.wait_for(S.text_is(title), f"{name}: {title}", timeout=limit)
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
    assert "bellek-hizi|OK" in report and "depo-hizi|OK" in report, "memory and storage must be measured"
    return report


app, fake = sys.argv[1:]
S.adb("install", app)
r = case("yok", "Çip motoru kullanılamıyor", "Çip kütüphanesi açılmıyor", "Bellek hızı")
assert "kutuphane|YOK" in r
S.tap(S.wait_for(S.text_is("Sonucu kopyala"), "the copy button")) if S.find(S.text_is("Sonucu kopyala")) is not None else None
S.adb("install", "-r", fake)
r = case("tamam", "Çip motoru çalışıyor", "35B'nin hızlı yolu açık", mode="ok")
assert "yol: ayrı program" in r and "bitti|OK|cip" in r
r = case("icerde", "Çip motoru çalışıyor", mode="inside")
assert "yol: uygulama içi" in r
r = case("liste-yok", "Çip çalışıyor, hızlı yol kapalı", "35B'nin hızlı yolu kapalı", mode="nolist")
r = case("cokme", "Çip denemesi tamamlanmadı", "Program burada durdu", mode="crash")
assert "çip programı durdu" in r and "öteki yol (durdu)" in r
r = case("takilma", "Çip denemesi tamamlanmadı", "Program burada takıldı", mode="hang", limit=120)
S.adb("shell", "setprop", "debug.rick.chip", "''")
print("The chip check behaves in all six cases.")
