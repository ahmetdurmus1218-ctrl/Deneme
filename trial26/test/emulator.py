#!/usr/bin/env python3
"""Rick 26B Denemesi on an emulator, with a small stand-in for the 26B: emulator.py <the app> <the app for the stand-in> <stand-in.gguf>"""
import importlib.util, os, subprocess, sys, time

here = os.path.dirname(os.path.abspath(__file__))
spec = importlib.util.spec_from_file_location("smoke", os.path.join(here, "..", "..", "tools", "android-smoke.py"))
S = importlib.util.module_from_spec(spec)
spec.loader.exec_module(S)
APP = "io.github.ahmetdurmus1218.jarvis.deneme26"
NAME = "gemma-4-26B_q4_0-it.gguf"
os.makedirs("smoke-shots", exist_ok=True)
app, stand_in, toy = sys.argv[1:]


def picture(name):
    with open(f"smoke-shots/b26-{name}.png", "wb") as f:
        f.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)


def seen(t, what, timeout=40, exact=False):
    """Scrolls down to it if it is further down."""
    end = time.time() + timeout
    while time.time() < end:
        n = S.find(S.text_is(t))
        if n is None and not exact: n = S.find(S.text_has(t))
        if n is not None: return n
        S.adb("shell", "input", "swipe", "500", "1500", "500", "800", "200")
        time.sleep(1)
    picture("kusur")
    sys.exit(f"not seen: {what}; the screen shows {S.screen_texts()}")


def start():
    S.adb("shell", "am", "force-stop", APP)
    S.adb("shell", "am", "start", "-W", "-n", f"{APP}/.MainActivity")


def choose(name, button="Dosyayı seç"):
    S.tap(seen(button, "the choose button", exact=True))
    S.tap(S.wait_for(S.text_is(name), f"{name} in the chooser", timeout=40))


# The app as people get it: it is for ARM phones, so here only its package is looked at.
out = subprocess.run(["adb", "install", app], capture_output=True, text=True)
print("the phone app on this emulator:", (out.stdout + out.stderr).strip()[-200:])
if "Success" in out.stdout: S.adb("uninstall", APP)

S.adb("install", stand_in)
S.adb("push", toy, f"/sdcard/Download/{NAME}")
with open("yanlis.gguf", "wb") as f: f.write(b"x" * 5000)
# The stand-in with one bit turned in piece 3 and a hole in piece 5, and the file that mends it.
SIZE, good = 8 << 20, open(toy, "rb").read()
hurt = bytearray(good); hurt[3 * SIZE + 77] ^= 1; hurt[5 * SIZE:6 * SIZE] = bytes(SIZE)
with open("bozuk.gguf", "wb") as f: f.write(hurt)
with open("onarma.bin", "wb") as f:
    f.write(b"RICK-ONARMA-1\n")
    for p in (3, 5): f.write(p.to_bytes(4, "big") + good[p * SIZE:(p + 1) * SIZE])
del good, hurt
S.adb("push", "onarma.bin", "/sdcard/Download/onarma.bin")
S.adb("push", "yanlis.gguf", "/sdcard/Download/yanlis.gguf")
S.adb("push", "bozuk.gguf", "/sdcard/Download/bozuk.gguf")

start()
S.wait_for(S.text_has("Dosyayı telefona alın"), "the first screen")
picture("1-ilk")
choose("yanlis.gguf")
S.wait_for(S.text_has("Dosya eksik ya da başka bir dosya"), "the word about a wrong file")
choose("bozuk.gguf")
S.wait_for(S.text_has("2 tanesi bozuk (17 MB)"), "the number of damaged pieces", timeout=240)
S.wait_for(S.text_has("onarma kodu: 3 5 (boş: 1"), "the code")
picture("2-bozuk")
# The damaged copy waits: it is still there when the app is opened again.
start()
S.wait_for(S.text_has("Dosyayı baştan indirmeyin"), "the repair screen after a restart")
choose("yanlis.gguf", "Onarma dosyasını seç")
S.wait_for(S.text_has("Bu, onarma dosyası değil"), "the word about a wrong repair file")
choose("onarma.bin", "Onarma dosyasını seç")
S.wait_for(S.text_has("26B bu telefonda hazır"), "the ready screen after the repair", timeout=240)
S.tap(seen("26B dosyasını bu uygulamadan sil", "the delete button")); S.tap(seen("Silinsin mi", "the second touch"))
choose(NAME)
S.wait_for(S.text_has("26B bu telefonda hazır"), "the ready screen", timeout=240)
picture("3-hazir")
S.adb("shell", "rm", "/sdcard/Download/bozuk.gguf")

# The whole file goes to Downloads for Rick.
S.tap(seen("26B'yi Rick için kaydet", "the save button"))
S.tap(S.wait_for(lambda n: n.get("resource-id") == "android:id/button1" or S.label(n).lower() in ("save", "kaydet"), "the chooser's save button", timeout=40))
S.wait_for(S.text_is("Kaydedildi"), "the word that it is saved", timeout=240)
picture("3b-rick-icin")
import hashlib
assert hashlib.sha256(open(toy, "rb").read()).hexdigest() in S.adb("shell", "sha256sum", "/sdcard/Download/rick-26b.gguf"), "the saved file is another one"
S.adb("shell", "rm", "/sdcard/Download/rick-26b.gguf")
S.tap(seen("Başa dön", "back"))
S.wait_for(S.text_has("26B bu telefonda hazır"), "the ready screen after saving")

S.tap(seen("Hızını ölç", "the measure button"))
S.wait_for(S.text_has("/7 · "), "a step of the measurement", timeout=120)
time.sleep(4)
picture("4-olcum")
S.wait_for(S.text_is("Sonucu kopyala"), "the result", timeout=900)
picture("5-sonuc")
for t in ("Hız", "Hızlı ayarda", "Isındıktan sonra", "Kısa soruda ilk kelime", "Bir sayfalık yazı", "Pil sıcaklığı"): seen(t, t)
S.tap(seen("Sonucu kopyala", "the copy button"))
S.wait_for(S.text_has("Kopyalandı"), "the copied word")
report = S.label(seen("once: ", "the report"))
print(report, flush=True)
for t in ("bitti|OK", "sonuc|hiz8|", "sonuc|hiz6|", "sonuc|uzun|", "secim|cekirdek|", "hazir|"): assert t in report, t
assert "ölçülemedi" not in " ".join(S.screen_texts())

# A talk: a question, an answer, and stopping one.
start()
S.tap(seen("26B ile konuş", "the talk button"))
S.wait_for(S.text_has("Hazır. Sohbet kaydedilmez"), "ready to talk", timeout=90)
field = lambda n: n.get("class", "").endswith("EditText")
S.tap(S.wait_for(field, "the text field")); time.sleep(2)
# Not type_into: an empty field of this kind shows its hint as its text.
for word in ("merhaba", "%srick"):
    S.adb("shell", "input", "text", word); time.sleep(2)
S.wait_for(lambda n: field(n) and "merhaba rick" in n.get("text", "").lower(), "the typed question", timeout=30)
S.adb("shell", "input", "keyevent", "KEYCODE_BACK") if "mInputShown=true" in S.adb("shell", "dumpsys", "input_method", check=False) else None
S.tap(seen("Gönder", "the send button"))
S.wait_for(lambda n: "Yazıyor" in S.label(n) or "Hız: saniyede" in S.label(n), "an answer being written", timeout=90)
picture("6-sohbet")
stop = S.find(S.text_is("Durdur"))
if stop is not None: S.tap(stop)
S.wait_for(S.text_has("Hız: saniyede"), "the speed of the answer", timeout=240)
picture("7-sohbet-bitti")

# Android closes the brain in the middle: the app stays, says so, and can open it again.
S.adb("root"); time.sleep(3); S.adb("wait-for-device")
S.adb("shell", "pkill", "-9", "-f", "libbrain26")
S.wait_for(S.text_has("belleği yetmediği için"), "the word about the closed brain")
picture("8-kapandi")
S.tap(seen("Yeniden aç", "the open-again button"))
S.wait_for(S.text_has("Hazır. Sohbet kaydedilmez"), "ready again", timeout=90)
S.tap(seen("Başa dön", "back"))
S.wait_for(S.text_has("26B bu telefonda hazır"), "the ready screen again")
time.sleep(2)
assert "libbrain26" not in S.adb("shell", "ps", "-A", "-o", "ARGS"), "the brain must leave with its screen"
S.tap(seen("26B dosyasını bu uygulamadan sil", "the delete button")); S.tap(seen("Silinsin mi", "the second touch"))
S.wait_for(S.text_has("Dosyayı telefona alın"), "the first screen after deleting")
assert S.adb("shell", "pidof", APP, check=False).strip(), "the app is gone"
print("The app takes the file, measures, talks, stops, survives a closed brain and deletes its copy.")
