#!/usr/bin/env python3
"""The trial app ("Rick Deneme", D164) on an emulator, beside what people already have.

The published Rick Kapı is installed first (it declares the same kind of permission), then the trial app: both must
stay. Then every sample is opened, and the screen is pictured while things move (smoke-shots/trial-*.png).
"""
import importlib.util
import os
import sys
import time

spec = importlib.util.spec_from_file_location("smoke", os.path.join(os.path.dirname(os.path.abspath(__file__)), "android-smoke.py"))
S = importlib.util.module_from_spec(spec)
spec.loader.exec_module(S)

TRIAL = "io.github.ahmetdurmus1218.jarvis.deneme"
GATE = "io.github.ahmetdurmus1218.jarvis.gate"


def picture(name):
    """Only the picture: reading the texts takes a second, and the movement would be over."""
    os.makedirs("smoke-shots", exist_ok=True)
    import subprocess
    with open(f"smoke-shots/trial-{name}.png", "wb") as f:
        f.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)


def front(name):
    """What the card in front shows, roughly: the colours of 6 × 6 spots."""
    from PIL import Image
    im = Image.open(f"smoke-shots/trial-{name}.png").convert("RGB")
    w, h = im.size
    small = im.crop((int(w * .38), int(h * .13), int(w * .62), int(h * .24))).resize((6, 6))
    return list(small.tobytes())


def unlike(a, b):
    """Mean colour distance: 4 to 5 for the same card with its running light, about 19 for another card."""
    return sum(abs(x - y) for x, y in zip(a, b)) / len(a)


def alive(what):
    if not S.adb("shell", "pidof", TRIAL, check=False).strip():
        raise SystemExit(f"the trial app is gone after: {what}")
    S.check_no_crash()
    print("OK:", what, flush=True)


def press(text, what):
    S.scroll_find(S.text_is(text), what)
    # The cards above may still be folding away: tapped only when the button has come to rest.
    last = None
    for _ in range(8):
        n = S.find(S.text_is(text))
        if n is not None and S.bounds(n) == last:
            break
        last = S.bounds(n) if n is not None else None
        time.sleep(0.5)
    S.tap(n)


def main(trial_apk, gate_apk):
    S.adb("install", gate_apk)
    S.adb("install", trial_apk)
    packages = S.adb("shell", "pm", "list", "packages", "io.github.ahmetdurmus1218")
    print(packages)
    assert f"package:{TRIAL}\n" in packages and f"package:{GATE}\n" in packages, "both must be installed"
    S.adb("logcat", "-c")
    S.adb("shell", "am", "start", "-W", "-n", f"{TRIAL}/io.github.ahmetdurmus1218.jarvis.android.MainActivity")
    S.wait_for(S.text_is("Yenilikleri dene"), "the list of what is new", timeout=120)
    picture("00-liste")

    S.tap(S.wait_for(S.text_is("Mars"), "a sample question"))
    for i in range(8):
        picture(f"10-cevap-{i}")
    S.wait_for(S.text_has("Phobos ve Deimos"), "the sample answer", timeout=60)
    alive("an answer is born from the core")

    press("Çarkı aç", "the tool wheel")
    S.wait_for(lambda n: S.label(n).startswith("Araç çarkı"), "the glass wheel")
    picture("20-cark")
    S.adb("shell", "input", "swipe", "850", "700", "250", "700", "300")
    for i in range(3):
        picture(f"21-cark-{i}")
    time.sleep(2)
    picture("22-cark-durdu")
    turned = unlike(front("20-cark"), front("22-cark-durdu"))
    print(f"the card in front changed by {turned:.1f}", flush=True)
    if turned < 9:
        raise SystemExit("the wheel did not turn")
    alive("the tools turn on the glass wheel")
    S.adb("shell", "input", "keyevent", "BACK")

    S.wait_for(S.text_is("Çarkı aç"), "the list again")
    press("Haritada göster", "the map sample")
    for i in range(4):
        picture(f"30-yol-{i}")
    try:  # Android asks for the position once.
        S.tap(S.wait_for(lambda n: S.label(n) in ("While using the app", "Only this time"), "the position question", timeout=8))
    except SystemExit:
        pass
    S.tap(S.wait_for(S.text_is("3B uçuş"), "the way on the map", timeout=90))
    for i in range(8):
        time.sleep(0.6)
        picture(f"31-sehir-{i}")
    S.wait_for(S.text_is("Haritaya dön"), "the city", timeout=60)
    alive("the way is drawn and flown")
    S.adb("shell", "input", "keyevent", "BACK")
    S.wait_for(S.text_is("3B uçuş"), "the map after the flight")
    S.adb("shell", "input", "keyevent", "BACK")
    S.wait_for(S.text_is("Haritada göster"), "the list after the map")

    press("Cüzdanı aç", "the bills")
    time.sleep(2)
    picture("40-fatura")
    S.tap(S.wait_for(S.text_is("✓ Ödedim"), "the bill on top"))
    for i in range(4):
        picture(f"41-fatura-{i}")
    alive("a sample bill is paid")
    S.adb("shell", "input", "keyevent", "BACK")

    # A tool chosen in the sheet opens before the list: a real tap shows that the sheet lies on top.
    S.wait_for(S.text_is("Cüzdanı aç"), "the list after the bills")
    press("Çarkı aç", "the tool wheel again")
    S.tap(S.wait_for(S.text_is("Kitaplık"), "a tile of the sheet"))
    S.wait_for(S.text_has("KİTAPLIK"), "the chosen tool")
    alive("a tool is chosen from the wheel's sheet")

    print("\n".join(l for l in S.adb("shell", "dumpsys", "gfxinfo", TRIAL).splitlines() if "frames" in l or "percentile" in l))
    print("PASSED: the trial app stands beside the others and shows every new thing")


if __name__ == "__main__":
    try:
        main(sys.argv[1], sys.argv[2])
    except BaseException:
        S.dump_diagnostics()
        raise
