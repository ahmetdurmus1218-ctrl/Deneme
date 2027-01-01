#!/usr/bin/env python3
"""End-to-end smoke test on an Android emulator (run by CI).

1. Installs rick.apk (Kale) and rick-kapi.apk (Kapı).
2. Checks permissions as the OS granted them: Kale has NO internet permission, Kale holds the
   signature-level GATE permission, Kapı has INTERNET.
3. Launches Kale, skips the wizard, runs a quick command ("saat kac") and checks the answer.
4. Checks that Kale detects Kapı (same signing key).
5. With --download: sets a screen-lock PIN, downloads the smallest locked Android item (the Turkish
   Piper voice) through the real chain: approval screen → PIN → Kapı → pinned HTTPS → SHA-256 in
   Kapı → SHA-256 again in Kale. Then checks the network log and Kapı's own log.

Screenshots are written to smoke-shots/ (PNG + small JPEG).
Usage: python3 tools/android-smoke.py <dir-with-apks> [--download]
"""
import json
import os
import re
import shutil
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

KALE = "io.github.ahmetdurmus1218.jarvis"
GATE = KALE + ".gate"
PIN = "1234"


# A command that never comes back is a failure that names itself, not a job that ends without a word after 85 minutes.
ADB_TIMEOUT = 900
ADB_QUICK = 90  # looking at the screen or reading a log


def adb(*args, check=True):
    limit = ADB_QUICK if args[0] in ("exec-out", "logcat") or args[:2] in (("shell", "dumpsys"), ("shell", "input"), ("shell", "pidof")) else ADB_TIMEOUT
    try:
        r = subprocess.run(["adb", *args], capture_output=True, text=True, errors="replace", timeout=limit)
    except subprocess.TimeoutExpired as e:
        so_far = e.stdout.decode(errors="replace") if isinstance(e.stdout, bytes) else e.stdout or ""
        raise SystemExit(f"adb {' '.join(args)} did not come back in {limit} s; it had said: {so_far[-3000:]}")
    if check and r.returncode != 0:
        raise SystemExit(f"adb {' '.join(args)} failed ({r.returncode}): {r.stderr.strip()}")
    return r.stdout


def find_apk(root, name):
    for d, _, files in os.walk(root):
        if name in files:
            return os.path.join(d, name)
    raise SystemExit(f"{name} not found under {root}")


DUMP_STATS = {"dumps": 0, "retries": 0, "seconds": 0.0}


def dump():
    t0 = time.time()
    for attempt in range(8):
        out = adb("exec-out", "uiautomator", "dump", "/dev/tty", check=False)
        i, j = out.find("<?xml"), out.rfind("</hierarchy>")
        if i >= 0 and j > i:
            DUMP_STATS["dumps"] += 1
            DUMP_STATS["retries"] += attempt
            DUMP_STATS["seconds"] += time.time() - t0
            return ET.fromstring(out[i:j + len("</hierarchy>")])
        time.sleep(1.5)
    raise SystemExit("uiautomator dump failed")


def label(n):
    return n.get("text") or n.get("content-desc") or ""


def nodes(root):
    return list(root.iter("node"))


def screen_texts(root=None):
    return [label(n) for n in nodes(root if root is not None else dump()) if label(n)]


def find(pred, root=None):
    for n in nodes(root if root is not None else dump()):
        if pred(n):
            return n
    return None


def bounds(n):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
    return x1, y1, x2, y2


def tap(n):
    x1, y1, x2, y2 = bounds(n)
    adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))


def dismiss_system_anr(root):
    """A freshly booted emulator sometimes shows "<System app> isn't responding" (not our app)."""
    texts = screen_texts(root)
    if any(t.endswith("isn't responding") and not t.startswith("Rick") for t in texts):
        # The launcher can stay stuck after apps are installed and removed (the APK step): "Wait" only
        # brings the dialog back, so it is closed and Android starts it again.
        wait = find(text_is("Close app" if any(t.startswith("Pixel Launcher") for t in texts) else "Wait"), root)
        if wait is not None:
            print("dismissing system ANR dialog:", [t for t in texts if "responding" in t])
            tap(wait)
            time.sleep(1)
            return True
    return False


def dismiss_youtube_update(root):
    """After the hand-off step YouTube may later put its own "Update your app" page over Rick (not our app)."""
    texts = screen_texts(root)
    if "Update your app" in texts:
        print("YouTube's update page came to the front: closing YouTube, back to Rick")
        adb("shell", "am", "force-stop", "com.google.android.youtube", check=False)
        adb("shell", "am", "start", "-W", "-n", f"{KALE}/.android.MainActivity", check=False)
        time.sleep(2)
        return True
    return False


def cpu(label_):
    """How busy the phone and Rick are right now (two samples; the second one is the current load)."""
    top = adb("shell", "top", "-b", "-n", "2", "-d", "2", "-m", "6", check=False)
    block = top.split("Tasks:")[-1].splitlines()
    print(f"cpu [{label_}]:", flush=True)
    for line in block[1:12]:
        print("   ", line.rstrip()[:150])
    pid = adb("shell", "pidof", KALE, check=False).strip().split(" ")[0]
    if pid:
        threads = adb("shell", "top", "-H", "-b", "-n", "2", "-d", "2", "-m", "6", "-p", pid, check=False).split("Threads:")[-1].splitlines()
        for line in threads[4:11]:
            print("    thread", line.rstrip()[:150])


def field_text(field_pred):
    n = find(field_pred)
    return None if n is None else n.get("text", "")


def wait_text_change(field_pred, before, seconds):
    """Waits until the field shows something other than `before` (keys on a busy emulator arrive late)."""
    end = time.time() + seconds
    shown = field_text(field_pred)
    while shown == before and time.time() < end:
        time.sleep(0.5)
        shown = field_text(field_pred)
    return shown


def type_into(field_pred, text):
    """Types text into a field and waits until all of it arrived.

    A slow emulator drops or delays keys from `adb input`, so the text goes in one word at a time and
    every word is checked; when the field shows only the start of the text, only the missing rest is
    sent again. Clearing is a single adb call (40 separate calls took minutes and kept the phone busy).
    """
    for attempt in range(3):
        wake_if_asleep()
        field = wait_for(field_pred, "text field")
        tap(field)
        adb("shell", "input", "keyevent", "KEYCODE_MOVE_END", *(["KEYCODE_DEL"] * 40))
        shown = field_text(field_pred)
        end = time.time() + 15
        while shown and time.time() < end:
            time.sleep(0.5)
            shown = field_text(field_pred)
        for _ in range(len(text) + 8):
            shown = shown or ""
            if shown == text:
                return
            if shown.rstrip() == text:
                # A stray trailing space (soft keyboard): remove it.
                adb("shell", "input", "keyevent", *(["KEYCODE_DEL"] * (len(shown) - len(text))))
            elif text.startswith(shown):
                rest = text[len(shown):]
                word = re.match(r" *[^ ]+| +", rest).group(0)
                adb("shell", "input", "text", word.replace(" ", "%s"))
            else:
                break  # out of order: clear and start over
            shown = wait_text_change(field_pred, shown, 15)
        print(f"typing attempt {attempt + 1}: field shows {field_text(field_pred)!r}", flush=True)
        if attempt == 0:
            # Something keeps the phone too busy to take the keys: show what (threads of Rick, frames).
            cpu("typing dropped keys")
            gfx = adb("shell", "dumpsys", "gfxinfo", KALE, check=False)
            print("\n".join("    gfx " + l.strip() for l in gfx.splitlines() if any(k in l for k in ("Total frames", "Janky", "percentile", "Slow UI", "Slow bitmap", "Slow issue", "Frame deadline")))[:1500], flush=True)
    raise SystemExit(f"could not type {text!r}")


def answer_mic_prompt(root):
    """Hands-free listening is on by default: once Rick is idle it asks for the microphone by itself, whatever
    step the test is in. Answer it as a user would (the mic step still checks the feedback afterwards)."""
    texts = screen_texts(root)
    if not any("record audio" in t or "ses kaydetme" in t for t in texts):
        return False
    allow = find(lambda n: label(n) in ("While using the app", "Uygulamayı kullanırken"), root)
    if allow is None:
        return False
    print("microphone permission asked by hands-free listening: allowing")
    tap(allow)
    time.sleep(1)
    return True


def wait_for(pred, what, timeout=40):
    end = time.time() + timeout
    root = None
    while time.time() < end:
        root = dump()
        if dismiss_system_anr(root) or dismiss_youtube_update(root) or answer_mic_prompt(root):
            continue
        n = find(pred, root)
        if n is not None:
            return n
        time.sleep(1.5)
    raise SystemExit(f"timeout waiting for {what}; screen shows: {screen_texts(root)[:80]}")


def text_is(t):
    return lambda n: label(n) == t


def text_has(t):
    return lambda n: t in label(n)


def tab(name):
    """Bottom navigation items merge icon and label ("📦, Modeller")."""
    return lambda n: label(n) == name or (label(n).endswith(name) and len(label(n)) <= len(name) + 5)


TAB_MARKERS = {
    "Modeller": "Her dosyanın SHA-256",
    "Ağ": "Rick'in yaptığı her internet isteği",
    "Sohbet": "Araçlar",
}

# D103: no tabs. Rick is the chat; the Studio and Ayarlar are in the ☰ menu (a drawer on a phone) and their
# pages have "‹ Sohbet" on top. Ayarlar is a list whose rows open pages; the tools are under the chat's +
# button. The names used in the steps below are mapped here.
NAV = {
    "Modeller": ("Ayarlar", "Modeller"),
    "Ağ": ("Ayarlar", "Ağ kaydı"),
    "Ses": ("Ayarlar", "Ses ve dinleme"),
    "Görünüm": ("Ayarlar", "Görünüm"),
    "Sohbet": ("Rick", None),
}


def menu_button(n):
    return n.get("content-desc") == "Menü" or label(n) == "☰"


def back_to_chat_button(n):
    return n.get("content-desc") in ("Sohbete dön", "Stüdyoyu kapat") or label(n) in ("‹ Sohbet", "✕ Kapat")


def go(name):
    """Goes to the chat ("Rick"), or through the ☰ menu to "Stüdyo" or "Ayarlar", as a user does."""
    end = time.time() + 30
    root = None
    while time.time() < end:
        root = dump()
        if dismiss_system_anr(root) or dismiss_youtube_update(root) or answer_mic_prompt(root):
            continue
        back = next((n for n in nodes(root) if back_to_chat_button(n)), None)
        if back is not None:
            tap(back)
            time.sleep(1)
            continue
        menu = next((n for n in nodes(root) if menu_button(n)), None)
        if menu is not None:
            if name == "Rick":
                return
            tap(menu)
            time.sleep(1)
            tap(wait_for(tab(name), f"{name} in the menu"))
            return
        time.sleep(1.5)
    raise SystemExit(f"timeout going to {name}; screen shows: {screen_texts(root)[:80]}")


def wake_if_asleep():
    """After 5 idle minutes (a long download on a slow emulator) Rick shows its sleep screen over everything;
    the phone's back button wakes it (a double tap through adb is too slow to count as one)."""
    for _ in range(3):
        if not any("ya da iki kez dokunun" in t or "Uyandırmak için ekrana iki kez dokunun" in t for t in screen_texts()):
            return
        print("Rick fell asleep while idle: waking it with the back button", flush=True)
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
        time.sleep(2)


def nav_bar(root):
    """The bottom bar is gone (D103): nothing covers the bottom of the screen."""
    return None


def open_tab(name):
    """Goes to a place and checks that its screen came up (a busy emulator can drop the tap)."""
    marker = TAB_MARKERS.get(name)
    for attempt in range(3):
        wake_if_asleep()
        bar, section = NAV.get(name, (name, None))
        go(bar)
        if section is not None:
            time.sleep(1)
            tap(scroll_find(text_is(section), f"{section} row"))
        if marker is None:
            return
        end = time.time() + 10
        while time.time() < end:
            if any(marker in t for t in screen_texts()):
                if name == "Sohbet":
                    messages_view()
                return
            time.sleep(1)
        print(f"tab {name}: tap {attempt + 1} did not open it", flush=True)
    raise SystemExit(f"could not open the {name} tab")


def messages_view():
    """The message list, not the big core (D94, D102): on the core an answer shows only while it is spoken, and
    its cards, sources and links are in the list. Rick comes back to the core when it listens again."""
    if find(text_is("Büyük küre")) is not None:
        return
    core = find(text_is("Sohbet"))
    if core is not None:
        tap(core)
        wait_for(text_is("Büyük küre"), "the message list", timeout=15)


def text_re(rx):
    r = re.compile(rx)
    return lambda n: bool(r.search(label(n)))


def shot(name):
    os.makedirs("smoke-shots", exist_ok=True)
    png = f"smoke-shots/{name}.png"
    with open(png, "wb") as f:
        f.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)
    tool = shutil.which("magick") or shutil.which("convert")
    if tool:  # optional: a small JPEG next to the PNG
        subprocess.run([tool, png, "-resize", "360x", "-quality", "70", png[:-4] + ".jpg"], check=False)
    print(f"[shot] {name}: {' | '.join(screen_texts())}", flush=True)


def check_no_crash():
    log = adb("logcat", "-d", "-b", "crash", check=False)
    # The uiautomator tool that reads the screen can itself die ("FATAL EXCEPTION: UiAutomation", binder gone
    # while an app is uninstalled); that is the test harness, not an app, so only other crashes count.
    blocks = log.split("FATAL EXCEPTION")[1:]
    real = [b for b in blocks if not b.lstrip(": ").startswith("UiAutomation")]
    if KALE in log or real:
        raise SystemExit("crash detected:\n" + log[-6000:])


def section(text, start, stop):
    i = text.find(start)
    if i < 0:
        return ""
    j = text.find(stop, i + len(start))
    return text[i:j if j > 0 else None]


def step(msg):
    print(f"\n=== {msg}", flush=True)


PROBES = "io.github.ahmetdurmus1218.jarvis.test/io.github.ahmetdurmus1218.jarvis.probe.Probes"

# A real (English, 14 MB) Wikipedia ZIM from openzim's test suite, pinned by SHA-256.
TEST_ZIM_URL = "https://raw.githubusercontent.com/openzim/zim-testing-suite/main/data/withns/wikipedia_en_climate_change_mini_2024-06.zim"
TEST_ZIM_SHA = "72db7ae7708d3a4cff918495078901ec027b14b427433a2328286ec130d1c43b"


# MediaPipe's own gesture/face test photos, pinned by SHA-256.
TRACKING_PHOTOS = {
    "thumb_up.jpg": "5d673c081ab13b8a1812269ff57047066f9c33c07db5f4178089e8cb3fdc0291",
    "pointing_up.jpg": "ecf8ca2611d08fa25948a4fc10710af9120e88243a54da6356bacea17ff3e36e",
    "victory.jpg": "84cb8853e3df614e0cb5c93a25e3e2f38ea5e4f92fd428ee7d867ed3479d5764",
    "fist.jpg": "43fa1cabf3f90d574accc9a56986e2ee48638ce59fc65af1846487f73bb2ef24",
    "portrait.jpg": "a6f11efaa834706db23f275b6115058fa87fc7f14362681e6abe14e82749de3e",
}


def fetch_pinned(url, sha, name):
    """A test file with a known hash: kept from an earlier run when it is right; a server's hiccup is asked again."""
    import hashlib
    import tempfile
    import urllib.error
    import urllib.request
    path = os.path.join(tempfile.gettempdir(), name)
    got = lambda: hashlib.sha256(open(path, "rb").read()).hexdigest()
    if os.path.isfile(path) and got() == sha:
        return path
    for attempt in range(6):
        try:
            with urllib.request.urlopen(url, timeout=60) as r, open(path, "wb") as f:
                shutil.copyfileobj(r, f, 1 << 20)
            break
        except (urllib.error.URLError, TimeoutError, ConnectionError) as e:
            if attempt == 5:
                raise SystemExit(f"{name}: could not be downloaded: {e}")
            print(f"{name}: {e}; again in {10 * (attempt + 1)} s", flush=True)
            time.sleep(10 * (attempt + 1))
    if got() != sha:
        raise SystemExit(f"{name}: SHA-256 mismatch {got()}")
    return path


def fetch_all():
    """Every file the walk needs from outside, before the emulator starts."""
    fetch_pinned(BRAIN_URL, BRAIN_SHA, "brain.litertlm")
    fetch_yazgi()
    fetch_test_zim()
    for files in MODEL_PROBES.values():
        files()
    for name, sha in TRACKING_PHOTOS.items():
        fetch_pinned(f"https://storage.googleapis.com/mediapipe-assets/{name}", sha, name)


def fetch_yazgi():
    """The two yazgı weight files: only the locked byte range of each checkpoint (no pickle), SHA-256 checked."""
    import hashlib
    import json
    import tempfile
    import urllib.request
    lock = json.load(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "models.lock.json"), encoding="utf-8"))
    items = lock.get("items") or lock.get("models")
    paths = []
    for item_id in ("tts-yazgi-model", "tts-yazgi-codec"):
        item = next(i for i in items if i["id"] == item_id)
        path = os.path.join(tempfile.gettempdir(), item["fileName"])
        if not (os.path.isfile(path) and os.path.getsize(path) == item["size"]):
            start = item["offset"]
            req = urllib.request.Request(item["url"], headers={"Range": f"bytes={start}-{start + item['size'] - 1}"})
            with urllib.request.urlopen(req, timeout=120) as r, open(path, "wb") as f:
                if r.status != 206:
                    raise SystemExit(f"{item_id}: the server sent the whole file ({r.status}), not the range")
                shutil.copyfileobj(r, f, 1 << 20)
        h = hashlib.sha256()
        with open(path, "rb") as f:
            for block in iter(lambda: f.read(1 << 20), b""):
                h.update(block)
        if h.hexdigest() != item["sha256"]:
            raise SystemExit(f"{item_id}: SHA-256 mismatch {h.hexdigest()}")
        paths.append(path)
    return paths


# A small brain for the emulator (Apache-2.0, checked on Hugging Face 2026-12-23); only this test uses it.
BRAIN_URL = "https://huggingface.co/litert-community/SmolLM2-135M-Instruct/resolve/f7e76881373410af03873a1d92e939495ba98f7b/SmolLM2_135M_Instruct.litertlm"
BRAIN_SHA = "ccdc5c85735743f081b7d44ca309cab569f76c0f2f0e8e163449a63721969c37"


def brain_probe():
    path = fetch_pinned(BRAIN_URL, BRAIN_SHA, "brain.litertlm")
    adb("push", path, "/data/local/tmp/brain.litertlm")
    out = adb("shell", "am", "instrument", "-w", "-e", "probe", "brain", "-e", "model", "/data/local/tmp/brain.litertlm", PROBES, check=False)
    print(out)
    adb("shell", "rm", "-f", "/data/local/tmp/brain.litertlm")
    if "INSTRUMENTATION_RESULT: result=PASS" not in out:
        print(adb("logcat", "-d", check=False)[-6000:])
        raise SystemExit("brain probe failed")


def locked(item_id, name):
    """A model of the app's own lock file."""
    with open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "models.lock.json"), encoding="utf-8") as f:
        item = next(i for i in json.load(f)["items"] if i["id"] == item_id)
    return fetch_pinned(item["url"], item["sha256"], name)


# probe → the files it finds in /data/local/tmp
MODEL_PROBES = {
    "depth": lambda: [locked("vision-depth-da3-small", "depth.tflite"),
                      fetch_pinned("https://storage.googleapis.com/mediapipe-assets/portrait.jpg", TRACKING_PHOTOS["portrait.jpg"], "portrait.jpg")],
    "meaning": lambda: [locked("embed-gemma2", "meaning.onnx"), locked("embed-gemma2-data", "eg2-q4-w.onnx_data"),
                        locked("embed-gemma2-tokenizer", "meaning.json")],
}


def model_probe(probe):
    files = MODEL_PROBES[probe]()
    for path in files:
        adb("push", path, "/data/local/tmp/" + os.path.basename(path))
    out = adb("shell", "am", "instrument", "-w", "-e", "probe", probe, "-e", "dir", "/data/local/tmp", PROBES, check=False)
    print(out)
    adb("shell", "rm", "-f", *("/data/local/tmp/" + os.path.basename(p) for p in files))
    if "INSTRUMENTATION_RESULT: result=PASS" not in out:
        print(adb("logcat", "-d", check=False)[-6000:])
        raise SystemExit(probe + " probe failed")


def app_probe(probe):
    """A probe that needs no files of its own."""
    out = adb("shell", "am", "instrument", "-w", "-e", "probe", probe, PROBES, check=False)
    print(out)
    if "INSTRUMENTATION_RESULT: result=PASS" not in out:
        print(adb("logcat", "-d", "-s", "RickChip", "RickGate", "AndroidRuntime", "DEBUG", check=False)[-6000:])
        raise SystemExit(probe + " probe failed")


def chip_brain():
    """The 35B on the phone's AI chip (D169): the engine's program and the start of the real 20 GB download."""
    adb("install", "-r", find_apk(APK_DIR, "androidApp-release-androidTest.apk"))
    app_probe("chip")
    app_probe("bundle")
    reopen_kale()  # a probe ends the app it ran in


def fetch_test_zim():
    return fetch_pinned(TEST_ZIM_URL, TEST_ZIM_SHA, "test.zim")


def pin_prompt_shown():
    return any("Tap to cancel authentication" in t or t == "Enter your PIN" for t in screen_texts())


def enter_pin():
    """Types the screen-lock PIN into the system prompt and checks that the prompt went away.

    A busy emulator drops keys from `adb input`; then the prompt stays (or says the PIN was wrong) and the
    PIN is cleared and typed again. Three tries stay below the lockout after five wrong PINs.
    """
    end = time.time() + 30
    while not pin_prompt_shown() and time.time() < end:
        time.sleep(1)
    for attempt in range(3):
        adb("shell", "input", "keyevent", *(["KEYCODE_DEL"] * 8))
        adb("shell", "input", "text", PIN)
        time.sleep(1)
        adb("shell", "input", "keyevent", "66")
        end = time.time() + 20
        while pin_prompt_shown() and time.time() < end:
            time.sleep(1)
        if not pin_prompt_shown():
            return
        print(f"PIN attempt {attempt + 1}: the prompt is still there:", " | ".join(screen_texts())[:300], flush=True)
    raise SystemExit("the PIN prompt did not accept the PIN")


def scroll_find(pred, what, tries=12):
    """Swipes until a node matching pred is fully visible above the bottom navigation.

    Looks further down first (the usual case), then back up: a screen keeps its scroll position, so
    after an earlier step scrolled past the target it is above the visible part.
    """
    for start, end in (("1600", "900"), ("900", "1600")):
        for _ in range(tries):
            root = dump()
            nav = nav_bar(root)
            nav_top = bounds(nav)[1] if nav is not None else 10 ** 6
            for n in nodes(root):
                if pred(n) and bounds(n)[3] < nav_top:
                    return n
            adb("shell", "input", "swipe", "540", start, "540", end, "400")
            time.sleep(1)
    print("visible at the end:", " | ".join(screen_texts())[:1500], flush=True)
    raise SystemExit(f"not found after scrolling: {what}")


def mic_feedback():
    baseline = set(screen_texts())
    tap(wait_for(text_is("Mikrofon"), "mic button"))
    allow_labels = ("While using the app", "Only this time", "Allow", "Uygulamayı kullanırken", "İzin ver")
    timeline, new_texts = [], []
    end = time.time() + 20
    while time.time() < end:
        root = dump()
        allow = find(lambda n: label(n) in allow_labels, root)
        if allow is not None:
            timeline.append("[permission prompt → allow]")
            tap(allow)
            time.sleep(1)
            continue
        texts = [t for t in screen_texts(root) if t not in baseline]
        if texts and (not timeline or timeline[-1] != texts):
            timeline.append(texts)
        new_texts += texts
        time.sleep(1)
    print("mic timeline:")
    for t in timeline:
        print("   ", t)
    log = adb("logcat", "-d", "-s", "JarvisMic:*", check=False)
    print("JarvisMic log:\n" + "\n".join("    " + l for l in log.splitlines()[-30:]))
    if not new_texts:
        raise SystemExit("tapping the mic changed nothing on screen")
    # Leave the recognizer idle for the next steps.
    if find(text_is("Dinlemeyi bitir")) is not None:
        tap(find(text_is("Dinlemeyi bitir")))
        time.sleep(1)


def canvas_stats(png):
    """How much of the middle of the Studio's canvas is not plain background, and a small grey copy to compare."""
    from PIL import Image
    im = Image.open(png).convert("RGB")
    w, h = im.size
    box = im.crop((int(w * 0.12), int(h * 0.25), int(w * 0.88), int(h * 0.55)))
    px = list(box.getdata())
    bg = max(set(px[::97]), key=px[::97].count)
    far = sum(1 for p in px if abs(p[0] - bg[0]) + abs(p[1] - bg[1]) + abs(p[2] - bg[2]) > 60)
    return far / len(px), box.convert("L").resize((48, 24))


def studio_on_screen():
    wake_if_asleep()
    go("Stüdyo")
    # One box draws every kind (D87). The house is typed, not tapped: its chip may sit off screen.
    type_into(lambda n: n.get("class") == "android.widget.EditText", "bir ev ciz")  # adb types ASCII only; the Studio reads it the same
    # The first tap can land while the soft keyboard is still moving the layout: then try the keyboard's
    # Send key, then the button once more, before calling it a failure.
    for attempt, how in enumerate(("button", "keyboard send", "button")):
        if how == "button":
            tap(wait_for(text_is("Çiz"), "Studio draw button"))
        else:
            adb("shell", "input", "keyevent", "KEYCODE_ENTER")
        try:
            wait_for(text_has("hazır çizim"), "the house template drawn", timeout=20 if attempt < 2 else 40)
            break
        except SystemExit as e:
            print(f"Studio request not sent by {how}: {e}", flush=True)
            if attempt == 2:
                raise
    # The software-rendered emulator is slow, and the keyboard closing resizes the canvas (the frame loop
    # starts again), so the drawing is watched for a while instead of judged at one fixed moment.
    end = time.time() + 90
    while True:
        time.sleep(5)
        shot("19-studio-ev")
        if any("basit görünüm" in t for t in screen_texts()):
            # The page is late: the sketch stands in for it, but the 3D view must come by itself (D149).
            if time.time() > end:
                raise SystemExit("the Studio stayed on the plain sketch: the 3D page never came here")
            print("the 3D page is late: the plain sketch meanwhile", flush=True)
            continue
        drawn, before = canvas_stats("smoke-shots/19-studio-ev.png")
        print(f"canvas: {drawn:.1%} of the middle is drawing", flush=True)
        if drawn >= 0.04:
            break
        if time.time() > end:
            print("Studio log:\n" + adb("logcat", "-d", "-s", "RickStudio:*", check=False)[-4000:], flush=True)
            raise SystemExit("the Studio canvas is empty on screen (black screen)")
    print("Studio log:\n" + adb("logcat", "-d", "-s", "RickStudio:*", check=False)[-2000:], flush=True)
    # A drag across the drawing turns it: touches pass the shown picture and reach the page.
    w, h = (int(v) for v in re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size"))[-1])
    adb("shell", "input", "swipe", str(int(w * 0.25)), str(int(h * 0.4)), str(int(w * 0.75)), str(int(h * 0.42)), "600")
    time.sleep(4)
    shot("19-studio-ev-turned")
    _, after = canvas_stats("smoke-shots/19-studio-ev-turned.png")
    diff = sum(abs(a - b) for a, b in zip(before.getdata(), after.getdata())) / (48 * 24)
    print(f"after the drag: mean change {diff:.1f}", flush=True)
    print("Studio log after the drag:\n" + adb("logcat", "-d", "-s", "RickStudio:*", check=False)[-1200:], flush=True)
    if diff < 3:
        raise SystemExit("dragging over the Studio drawing did not turn it")


def named(t):
    """A node whose label is t, also when Compose merged it with an emoji or a note ("🛠, Atölye, …")."""
    rx = re.compile(r"(^|[ ,])" + re.escape(t) + r"($|,)")
    return lambda n: label(n) == t or bool(rx.search(label(n)))


def at_rick_home():
    return find(lambda n: label(n) == "Araçlar" or label(n).endswith("Araçlar")) is not None


def rick_in_front():
    top = adb("shell", "dumpsys", "activity", "activities", check=False)
    return any("topResumedActivity" in l and KALE + "/" in l for l in top.splitlines())


def back_to_rick(what, gone):
    """The phone's back key, as a user presses it, until `gone` (the tool's own text) is off the screen and
    Rick's screen is in front again (None: an Android picker, closed by one press). Never pressed on Rick's
    start itself: there the back key would leave the app."""
    for _ in range(4):
        time.sleep(1)
        texts = screen_texts()
        still = (not rick_in_front()) if gone is None else any(gone in t for t in texts)
        if not still and at_rick_home():
            return
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
    time.sleep(1)
    texts = screen_texts()
    if not rick_in_front() or not at_rick_home() or (gone is not None and any(gone in t for t in texts)):
        raise SystemExit(f"{what}: the back key did not bring Rick back; screen: {texts[:40]}")


# Every card under ＋ on the phone, with what its screen must show (None: it opens Android's own picker,
# which the back key closes again) and whether the back key closes it (the briefing is an answer in the chat).
PHONE_TOOLS = [
    ("Dosya ver", None, True),
    ("Atölye", "Ne yapalım?", True),
    ("Kitaplık", "KİTAPLIK", True),
    ("Uyku modu", "iki kez dokunun", True),
    ("Belge ekle", "Belgelerim", True),
    ("Acil durum", "ACİL DURUM", True),
    ("Video ve ses", None, True),
    ("Harita", "Çevrimdışı harita", True),
    ("Resim seç", None, True),
    ("Kahve falı", None, True),
    ("Günlük brifing", "Ayrıntılar aşağıda", False),
    ("Yapılacaklar", "YAPILACAKLAR", True),
    ("Faturalarım", "FATURALARIM", True),
    ("Bağlantı", "BAĞLANTISI", True),
    ("Ev", "SİMÜLASYON", True),
]

SETTINGS_PAGES = [
    ("Beyin", "Model"), ("Modeller", "Her dosyanın SHA-256"), ("Ses ve dinleme", "Sesli yanıt"),
    ("Görünüm", "Tema"), ("Uyanış", "Boşta kalınca uyku"), ("Hakkımda", "Hafıza açık"),
    ("Öğrendikleri", "Kendini geliştirme"), ("Belgeler", "Belgelerim"), ("Ağ kaydı", "Rick'in yaptığı her internet isteği"),
    ("İnternet ve güvenlik", "Tam offline mod"), ("Rick hakkında", "Rick ne kadar hızlı?"),
]


# The grey line under each Ayarlar row (SettingsPage.note): seeing one means the list is showing.
SETTINGS_NOTES = {
    "Hangi dil modeli, ne kadar düşünsün", "İndir, doğrula, sil", "Rick'in sesi, konuşma hızı, mikrofon",
    "Tema, Rick'in yüzü, ekranda Rick", "Uyku, alkış ve uyanma", "Rick'in sizin hakkınızda hatırladıkları",
    "Seviyesi ve dersleri", "PDF, TXT ve MD belgeleriniz", "Rick'in her internet isteği",
    "İnternet teklifleri, güvenlik duvarı", "Hız, kapanma nedenleri, sürüm",
}


def every_place():
    """Each tool, each Ayarlar page, both chat views and the notification bar, on the real phone."""
    step("every tool under ＋ opens and the back key comes back")
    go("Rick")
    wait_for(lambda n: label(n) == "Araçlar" or label(n).endswith("Araçlar"), "＋ (Araçlar)")
    for i, (title, expect, closes) in enumerate(PHONE_TOOLS):
        wake_if_asleep()
        tap(wait_for(lambda n: label(n) == "Araçlar" or label(n).endswith("Araçlar"), "＋ (Araçlar)"))
        wait_for(lambda n: label(n) in ("Diğer", "Kamera"), "tool list")
        tap(scroll_find(named(title), f"tool card {title}"))
        if expect is not None:
            wait_for(text_has(expect), f"{title} screen", timeout=30)
        else:
            time.sleep(3)
            top = adb("shell", "dumpsys", "activity", "activities", check=False)
            print(f"{title}: on top:", [l.strip() for l in top.splitlines() if "topResumedActivity" in l][:1], flush=True)
        shot(f"30{chr(ord('a') + i)}-arac-{i}")
        check_no_crash()
        if closes:
            back_to_rick(title, expect)
        check_no_crash()

    step("every Ayarlar page opens and comes back")
    for i, (title, expect) in enumerate(SETTINGS_PAGES):
        go("Ayarlar")
        tap(scroll_find(text_is(title), f"Ayarlar row {title}"))
        wait_for(lambda n: label(n) in ("‹ Ayarlar", "Geri: Ayarlar"), f"{title} page")
        wait_for(text_has(expect), f"{title} page content")
        shot(f"31{chr(ord('a') + i)}-ayar-{i}")
        tap(wait_for(lambda n: label(n) in ("‹ Ayarlar", "Geri: Ayarlar"), "‹ Ayarlar"))
        # Back on the list: one of the rows' notes is on screen (where the list is scrolled to varies).
        wait_for(lambda n: label(n) in SETTINGS_NOTES, "Ayarlar list")
        check_no_crash()

    def notification_list(dump):
        """The posted notifications only: the channel list further down names rick-pocket even when nothing is posted."""
        out, inside = [], False
        for l in dump.splitlines():
            if l.strip() == "Notification List:":
                inside = True
                continue
            if inside:
                if l.strip() and len(l) - len(l.lstrip()) <= 2:
                    break
                out.append(l)
        return out

    def pocket_posted(dump):
        return any("rick-pocket" in l for l in notification_list(dump))

    step("chat: messages ⇄ big core, and a flick up puts Rick in the notification bar (D94, D95)")
    go("Rick")
    type_into(lambda n: n.get("class") == "android.widget.EditText", "saat kac")
    tap(wait_for(text_is("Gönder"), "send button"))
    wait_for(text_re(r"^Saat \d\d:\d\d\.$"), "time answer")
    # The keyboard down (only when it is up: on Rick's start the back key would leave the app).
    if "mInputShown=true" in adb("shell", "dumpsys", "input_method", check=False):
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
        time.sleep(1)
    view = wait_for(lambda n: label(n) in ("Büyük küre", "Sohbet"), "chat view button")
    if label(view) == "Büyük küre":
        tap(view)
    wait_for(text_is("Sohbet"), "messages button (big core)")
    shot("32a-buyuk-kure")
    # Without notification permission Rick must not vanish: it asks and stays on screen. (Revoking would
    # kill the app, so this runs only when the permission was never given, as on a fresh install.)
    granted = "android.permission.POST_NOTIFICATIONS: granted=true" in adb("shell", "dumpsys", "package", KALE, check=False)
    if not granted:
        adb("shell", "input", "swipe", "540", "1250", "540", "450", "250")
        time.sleep(3)
        resumed = adb("shell", "dumpsys", "activity", "activities", check=False)
        top = [l for l in resumed.splitlines() if "topResumedActivity" in l]
        print("without permission, on top:", top[:1], flush=True)
        if not any(KALE + "/" in l or "permissioncontroller" in l for l in top):
            raise SystemExit("flicked up without notification permission and Rick left the screen")
        shot("32a2-bildirim-izni")
        # The user allows it (the dialog, if it is up, goes with the back key; the grant stands for the tap).
        if any("permissioncontroller" in l for l in top):
            adb("shell", "input", "keyevent", "KEYCODE_BACK")
            time.sleep(1)
    adb("shell", "pm", "grant", KALE, "android.permission.POST_NOTIFICATIONS", check=False)
    time.sleep(1)
    wait_for(text_is("Sohbet"), "big core again")
    adb("logcat", "-c")
    pocketed = False
    for attempt in range(3):
        # A quick flick up from the middle of the core.
        adb("shell", "input", "swipe", "540", "1250", "540", "450", "250")
        time.sleep(3)
        notes = adb("shell", "dumpsys", "notification", "--noredact", check=False)
        if pocket_posted(notes):
            pocketed = True
            break
        print(f"flick {attempt + 1}: no notification yet; screen: {screen_texts()[:20]}", flush=True)
    if not pocketed:
        raise SystemExit("flicked up, Rick did not go to the notification bar")
    block = [l.strip() for l in notification_list(notes) if "rick-pocket" in l or "android.title=" in l and "Rick" in l]
    print("notification:", block[:6], flush=True)
    resumed = adb("shell", "dumpsys", "activity", "activities", check=False)
    if any("topResumedActivity" in l and KALE + "/" in l for l in resumed.splitlines()):
        raise SystemExit("Rick went to the notification bar but its screen is still in front")
    shot("32b-bildirim-cubugu")
    check_no_crash()
    adb("shell", "am", "start", "-W", "-n", f"{KALE}/.android.MainActivity")
    time.sleep(3)
    if pocket_posted(adb("shell", "dumpsys", "notification", "--noredact", check=False)):
        raise SystemExit("Rick is open again, but its notification is still there")
    wait_for(text_is("Sohbet"), "Rick back with the big core")
    tap(wait_for(text_is("Sohbet"), "messages button"))
    wait_for(text_is("Büyük küre"), "message list again")
    shot("32c-geri-dondu")
    check_no_crash()

    step("saved chats (D103): the ☰ menu lists this chat; a new chat starts empty, the old one opens again")
    go("Rick")
    tap(wait_for(menu_button, "☰ menu"))
    tap(wait_for(tab("Yeni sohbet"), "＋ Yeni sohbet"))
    type_into(lambda n: n.get("class") == "android.widget.EditText", "saat kac")
    tap(wait_for(text_is("Gönder"), "send button"))
    wait_for(text_re(r"^Saat \d\d:\d\d\.$"), "time answer")
    if "mInputShown=true" in adb("shell", "dumpsys", "input_method", check=False):
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
        time.sleep(1)
    tap(wait_for(menu_button, "☰ menu"))
    wait_for(text_has("Saat kac"), "this chat in the list")
    shot("33a-sohbet-listesi")
    tap(wait_for(tab("Yeni sohbet"), "＋ Yeni sohbet"))
    end = time.time() + 10
    while time.time() < end and any(re.match(r"^Saat \d\d:\d\d\.$", t) for t in screen_texts()):
        time.sleep(1)
    if any(re.match(r"^Saat \d\d:\d\d\.$", t) for t in screen_texts()):
        raise SystemExit("a new chat still shows the old answer")
    shot("33b-yeni-sohbet")
    tap(wait_for(menu_button, "☰ menu"))
    tap(wait_for(text_has("Saat kac"), "the old chat in the list"))
    wait_for(text_re(r"^Saat \d\d:\d\d\.$"), "the old chat back")
    shot("33c-eski-sohbet")
    check_no_crash()


def handoff():
    open_tab("Sohbet")
    type_into(lambda n: n.get("class") == "android.widget.EditText", "Youtubedan Tarkan Simarik ac")
    tap(wait_for(text_is("Gönder"), "send button"))
    time.sleep(5)
    shot("08g-youtube")
    adb("shell", "am", "start", "-W", "-n", f"{KALE}/.android.MainActivity")
    open_tab("Sohbet")
    # With the big core (D102) the answer is on screen only while it is spoken, and coming back Rick may be
    # listening again: the network log is the proof that the search was handed to YouTube.
    try:
        done = label(wait_for(lambda n: text_has("sonuçlarını açıyorum")(n) or text_has("bulunamadı")(n), "hand-off reply", timeout=15))
    except SystemExit:
        done = ""
    if "bulunamadı" not in done:
        open_tab("Ağ")
        wait_for(text_has("YouTube uygulamasına aktarıldı"), "hand-off in the network log")
        shot("08h-youtube-ag-kaydi")
    check_no_crash()


def reopen_kale():
    """`am instrument` force-stops the app; open it again, as a user would."""
    adb("shell", "am", "start", "-W", "-n", f"{KALE}/.android.MainActivity")
    wait_for(lambda n: menu_button(n) or label(n) == "Sonra kur", "app open again after the probe")
    skip = next((n for n in nodes(dump()) if label(n) == "Sonra kur"), None)
    if skip is not None:
        tap(skip)


def app_export():
    """v1.23: a finished web program becomes an APK on the phone; it installs, opens and runs, with no permission."""
    adb("install", "-r", find_apk(APK_DIR, "androidApp-release-androidTest.apk"))
    out = adb("shell", "am", "instrument", "-w", "-e", "probe", "app", PROBES, check=False)
    print(out)
    if "INSTRUMENTATION_RESULT: result=PASS" not in out:
        raise SystemExit("APK from a workshop program: probe failed")
    apk = re.search(r"INSTRUMENTATION_RESULT: apk=(.+)", out).group(1).strip()
    pkg = re.search(r"INSTRUMENTATION_RESULT: package=(\S+)", out).group(1)
    adb("pull", apk, "made.apk")
    adb("install", "-r", "made.apk")
    info = adb("shell", "dumpsys", "package", pkg, check=False)
    if "android.permission.INTERNET" in info:
        raise SystemExit("the program's APK must not have INTERNET")
    adb("shell", "am", "start", "-W", "-n", f"{pkg}/io.github.ahmetdurmus1218.rickapp.ShellActivity")
    wait_for(text_has("Program çalışıyor: 42"), "the program running in its own app", timeout=40)
    shot("40-apk-program")
    if pkg not in adb("shell", "dumpsys", "activity", "activities", check=False):
        raise SystemExit("the program's app is not on screen")
    adb("uninstall", pkg, check=False)
    check_no_crash()
    time.sleep(3)  # the launcher reloads its apps after the uninstall
    reopen_kale()


def onnx_probe():
    """D109: ONNX Runtime 1.32 (pictures, voice cloning) next to sherpa-onnx's own copy (speech), on the phone."""
    adb("install", "-r", find_apk(APK_DIR, "androidApp-release-androidTest.apk"))
    out = adb("shell", "am", "instrument", "-w", "-e", "probe", "onnx", PROBES, check=False)
    print(out)
    if "INSTRUMENTATION_RESULT: result=PASS" not in out:
        raise SystemExit("ONNX Runtime / sherpa-onnx probe failed")
    reopen_kale()


def floating_rick():
    adb("shell", "appops", "set", KALE, "SYSTEM_ALERT_WINDOW", "allow")
    open_tab("Görünüm")
    row = scroll_find(text_is("Ekranda Rick'i göster"), "floating Rick toggle")
    y = (bounds(row)[1] + bounds(row)[3]) // 2
    sw = find(lambda n: n.get("checkable") == "true" and bounds(n)[1] <= y <= bounds(n)[3])
    tap(sw if sw is not None else row)
    # Android 13+ asks once for notifications (the service's notification).
    allow = text_is("Allow")
    for _ in range(6):
        time.sleep(1.5)
        a = find(allow)
        if a is not None:
            tap(a)
            break
    time.sleep(2)
    windows = adb("shell", "dumpsys", "window", "windows", check=False)
    if "RickBubble" not in windows:
        raise SystemExit("floating Rick window not found")
    services = adb("shell", "dumpsys", "activity", "services", KALE, check=False)
    if "BubbleService" not in services:
        raise SystemExit("floating Rick service not running")
    adb("shell", "input", "keyevent", "3")  # home: Rick stays on top of the launcher
    time.sleep(2)
    shot("19-ekranda-rick")
    # Where the face really is: its window frame from the window manager.
    block = windows[windows.find("RickBubble"):][:4000]
    m = (re.search(r"(?:mFrame|frame)=\[(\d+),(\d+)\]\[(\d+),(\d+)\]", block)
         or re.search(r"(?:mFrame|frame)=Rect\((\d+), (\d+) - (\d+), (\d+)\)", block)
         or re.search(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", block))
    print("floating Rick window record:", block[:700].replace("\n", " | "))
    if m is None:
        raise SystemExit("floating Rick window frame not found:\n" + block[:1500])
    x1, y1, x2, y2 = map(int, m.groups())
    dens = int(re.findall(r"(\d+)", adb("shell", "wm", "density"))[-1]) / 160
    # The face is at the top of the window (a line of text may follow): its middle, at most 48 dp down.
    fx, fy = (x1 + x2) // 2, y1 + min(int(48 * dens), (y2 - y1) // 2)
    print(f"floating face window {x1},{y1}-{x2},{y2}; tapping {fx},{fy}")
    adb("logcat", "-c", check=False)
    adb("shell", "input", "tap", str(fx), str(fy))
    time.sleep(3)
    shot("19b-ekranda-rick-dinliyor")
    if "BubbleService" not in adb("shell", "dumpsys", "activity", "services", KALE, check=False):
        raise SystemExit("floating Rick stopped after a tap")
    if "RickBubble: tap" not in adb("logcat", "-d", "-s", "RickBubble:*", check=False):
        raise SystemExit("the tap did not reach the floating face")
    adb("shell", "input", "tap", str(fx), str(fy))  # stop listening
    time.sleep(1)
    # Hold: Rick's window comes back.
    adb("shell", "input", "swipe", str(fx), str(fy), str(fx), str(fy), "1200")
    # Rick opens where the user left it (here Ayarlar → Görünüm), as any app does: in front is what counts.
    end = time.time() + 20
    while not rick_in_front():
        if time.time() > end:
            raise SystemExit("holding the floating face did not open Rick")
        time.sleep(1)
    shot("19c-ekranda-rick-acti")
    check_no_crash()
    # Off again, so the face covers nothing in the steps that follow (on, the row reads "Ekranda Rick açık").
    open_tab("Görünüm")
    row = scroll_find(lambda n: label(n) in ("Ekranda Rick açık", "Ekranda Rick'i göster"), "floating Rick toggle")
    y = (bounds(row)[1] + bounds(row)[3]) // 2
    sw = find(lambda n: n.get("checkable") == "true" and bounds(n)[1] <= y <= bounds(n)[3])
    tap(sw if sw is not None else row)
    end = time.time() + 10
    while "RickBubble" in adb("shell", "dumpsys", "window", "windows", check=False):
        if time.time() > end:
            raise SystemExit("floating Rick did not go away when switched off")
        time.sleep(1)
    check_no_crash()


def locked_map():
    """The map package of models.lock.json, or None while no map has been published."""
    import json
    lock = json.load(open(os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "models.lock.json"), encoding="utf-8"))
    return next((i for i in lock["items"] if i["kind"] == "map"), None)


def stand_at(lat, lon):
    """The emulator's own GPS stands here."""
    adb("emu", "geo", "fix", str(lon), str(lat))


def gps_says():
    """The phone's last known positions with their times (et: since the phone was started), and the time now."""
    out = adb("shell", "dumpsys", "location", check=False)
    seen = sorted(set(re.findall(r"last location=(Location\[[^\]]*)", out)))
    return " | ".join(seen)[:600] + " | up " + adb("shell", "cat", "/proc/uptime", check=False).split(" ")[0]


def ask(text):
    type_into(lambda n: n.get("class") == "android.widget.EditText", text)
    tap(wait_for(text_is("Gönder"), "send button"))


def offline_map():
    """The whole map on the phone (D146): download through Kapı, the location permission, "where am I", the
    nearest pharmacy, a way, and the guidance going on with Rick in the background."""
    map_download()
    map_questions()


def map_download():
    adb("shell", "cmd", "location", "set-location-enabled", "true", check=False)
    stand_at(39.92080, 32.85410)  # Kızılay, Ankara
    go("Rick")
    tap(wait_for(lambda n: label(n) == "Araçlar" or label(n).endswith("Araçlar"), "＋ (Araçlar)"))
    wait_for(lambda n: label(n) in ("Diğer", "Kamera"), "tool list")
    tap(scroll_find(named("Harita"), "tool card Harita"))
    tap(wait_for(text_has("Haritayı indir"), "map download button"))
    wait_for(text_is("İnternet erişimi onayı"), "approval screen")
    shot("50-harita-onay")
    tap(wait_for(text_is("Onayla"), "approve button"))
    time.sleep(4)
    enter_pin()
    allow = lambda n: label(n) in ("While using the app", "Uygulamayı kullanırken")
    end = time.time() + 900
    while True:
        root = dump()
        if find(allow, root) is not None:
            break
        if time.time() > end:
            raise SystemExit("the map was not installed: " + " | ".join(screen_texts(root))[:1200])
        print("map:", " | ".join(t for t in screen_texts(root) if "%" in t or "Harita" in t)[:200], flush=True)
        time.sleep(8)
    shot("51-harita-izin")
    tap(find(allow))
    wait_for(text_has("Haritada ara"), "the map screen")
    for _ in range(5):
        stand_at(39.92080, 32.85410)
        time.sleep(1.5)
    shot("52-harita-konum")
    check_no_crash()
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    wait_for(lambda n: label(n) == "Araçlar" or label(n).endswith("Araçlar"), "the chat again")


def map_questions():
    ask("neredeyim")
    stand_at(39.92081, 32.85411)
    wait_for(text_has("Haritada ara"), "the map opens with the answer", timeout=60)
    shot("53-harita-neredeyim")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    n = wait_for(text_has("Çankaya"), "where I am, in the chat")
    print("answer:", label(n)[:300])
    ask("en yakin eczane")
    wait_for(text_has("· en yakınlar"), "the pharmacies on the map", timeout=60)
    shot("54-harita-eczane")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    ask("Esenboga havalimanina nasil giderim")
    # Not the chat behind the map, whose last words are "Başlatayım mı?".
    start = lambda n: label(n) in ("Başlat", "Yol tarifini başlat")
    wait_for(start, "the way on the map", timeout=60)
    shot("55-harita-rota")
    ways = " | ".join(t for t in screen_texts() if " dk" in t or " km" in t or " sa" in t)
    print("way:", ways[:300])
    arrival = re.search(r"varış (\d+):(\d+)", ways)
    now = adb("shell", "date", "+%H:%M").strip().split(":")
    late = (int(arrival[1]) * 60 + int(arrival[2]) - int(now[0]) * 60 - int(now[1])) % 1440 if arrival else -1
    if not arrival or int(arrival[1]) > 23 or not 10 <= late <= 90:
        raise SystemExit(f"the time of arrival is wrong: {ways[:200]} (now {now})")
    check_no_crash()
    tap(wait_for(start, "start"))
    time.sleep(2)
    again = find(lambda n: label(n) in ("Allow", "İzin ver"))
    if again is not None:
        tap(again)
    for k in range(6):
        stand_at(39.92080 + k * 0.0001, 32.85410)
        time.sleep(1)
    done = lambda n: "Bitir" in label(n) or "bitir" in label(n)
    wait_for(done, "driving view")
    shot("56-harita-surus")
    services = adb("shell", "dumpsys", "activity", "services", KALE, check=False)
    if "NavigationService" not in services or "isForeground=true" not in services:
        raise SystemExit("the guidance has no foreground service: " + services[:1500])
    # Rick goes to the background: the guidance must go on.
    adb("shell", "input", "keyevent", "KEYCODE_HOME")
    adb("logcat", "-c")
    before = after = ""
    for k in range(14):
        stand_at(39.92140 + k * 0.0004, 32.85410)
        time.sleep(1)
        n = adb("shell", "dumpsys", "notification", "--noredact", check=False)
        line = next((l.strip() for l in n.splitlines() if "android.text=" in l and ("sonra:" in l or "Yol tarifi" in l)), "")
        before = before or line
        after = line or after
    print("notification:", before, "→", after, flush=True)
    if not after or before == after:
        raise SystemExit("the guidance stands still in the background")
    check_no_crash()
    adb("shell", "am", "start", "-W", "-n", f"{KALE}/.android.MainActivity")
    wait_for(done, "the driving view again")
    shot("57-harita-geri")
    tap(wait_for(done, "end of the guidance"))
    time.sleep(2)
    services = adb("shell", "dumpsys", "activity", "services", KALE, check=False)
    if "NavigationService" in services and "isForeground=true" in services.split("NavigationService", 1)[1][:3000]:
        raise SystemExit("the navigation service stayed after the end")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    check_no_crash()


def wait_for_piper_verified(timeout=300):
    """After the PIN the Models list may be back at its top (the activity came back), and the list only puts
    rows on screen that are visible: scroll to the Piper row and read its status there, printing it now and then."""
    end = time.time() + timeout
    last_print = 0.0
    seen = []
    down, misses = True, 0
    while time.time() < end:
        root = dump()
        if dismiss_system_anr(root) or answer_mic_prompt(root):
            continue
        texts = screen_texts(root)
        if any("SHA-256 doğrulandı" in t for t in texts):
            return
        idx = next((i for i, t in enumerate(texts) if t.startswith("Piper Türkçe ses")), None)
        status = texts[idx + 1: idx + 6] if idx is not None else []
        if time.time() - last_print > 30:
            print("waiting for the Piper voice:", status if idx is not None else "(row not on screen)", flush=True)
            last_print = time.time()
        seen = texts
        bad = [t for t in status if t.startswith("✗") or "kaldığı yerden sürer" in t or "Kapı" in t or "hata" in t.lower()]
        if bad:
            raise SystemExit(f"Piper download failed: {bad}")
        if idx is None:
            misses += 1
            if misses > 6:  # gone past it: turn round
                down, misses = not down, 0
        else:
            misses = 0
        if idx is None or idx > len(texts) - 4:
            a, b = ("1500", "1000") if down or idx is not None else ("1000", "1500")
            adb("shell", "input", "swipe", "540", a, "540", b, "300")
        time.sleep(1.5)
    raise SystemExit(f"timeout waiting for verified install; screen shows: {seen[:80]}")


def piper_download():
    step("real download through Kapı: approval → PIN → pinned HTTPS → SHA-256 x2")
    adb("shell", "locksettings", "set-pin", PIN)
    # The tour above ends in the chat: back to Modeller, where the Piper row is.
    open_tab("Modeller")
    wait_for(text_has("İndirme yolu: Rick Kapı"), "Modeller again")
    target = None
    for _ in range(8):
        root = dump()
        ns = nodes(root)
        idx = next((i for i, n in enumerate(ns) if label(n).startswith("Piper Türkçe ses")), None)
        if idx is not None:
            after = [n for n in ns[idx + 1:] if label(n) == "İndir"]
            nav = nav_bar(root)
            nav_top = bounds(nav)[1] if nav is not None else 10 ** 6
            if after and bounds(after[0])[3] < nav_top:
                target = after[0]
                break
        adb("shell", "input", "swipe", "540", "1600", "540", "900", "400")
        time.sleep(1)
    if target is None:
        raise SystemExit("could not find the download button for the Piper voice")
    tap(target)
    wait_for(text_is("İnternet erişimi onayı"), "approval screen")
    wait_for(text_has("github.com"), "target host on approval screen")
    shot("04-kale-onay")
    tap(wait_for(text_is("Onayla"), "approve button"))
    time.sleep(4)
    shot("05-pin")
    enter_pin()
    wait_for_piper_verified()


def ask_for(text, answer, what, timeout=60):
    ask(text)
    n = wait_for(text_has(answer), what, timeout=timeout)
    print("answer:", label(n)[:200], flush=True)


def big_files():
    """Every file of 1 MB and more that Rick keeps, with its size and time: an update may not touch or lose one."""
    out = adb("shell", f"find /data/data/{KALE}/files /data/data/{KALE}/no_backup /sdcard/Android/data/{KALE} -type f -size +1000k -exec stat -c '%s %Y %n' {{}} + 2>/dev/null", check=False)
    return sorted(l.strip() for l in out.splitlines() if l.strip())


def update_walk(old_dir, new_dir):
    """The published Rick downloads a voice and the whole map and is told where home is. Then this Rick is installed
    over it, as the user does, and the phone loses its internet: everything must still be there and work (D149)."""
    adb("root", check=False)
    time.sleep(3)
    adb("wait-for-device")
    step("the published Rick: install, download the voice and the map, keep a place and a chat")
    adb("install", "-r", find_apk(old_dir, "androidApp-x86_64-release.apk"))
    adb("install", "-r", find_apk(old_dir, "gate-release.apk"))
    # github.com changed its certificate authority on 2026-12-26 and no Kapı before 1.29.0 downloads from there (D154),
    # so the people who have the published Rick put the new Kapı over the old one first; the new Rick follows below.
    adb("install", "-r", find_apk(new_dir, "gate-release.apk"))
    adb("shell", "am", "start", "-W", "-n", f"{KALE}/.android.MainActivity")
    wait_for(text_is("Kurulum sihirbazı"), "wizard")
    tap(wait_for(text_is("Sonra kur"), "skip button"))
    piper_download()
    open_tab("Sohbet")
    map_download()
    ask_for("Burasi evim", "eviniz olarak kaydettim", "home is kept")
    ask_for("pil yuzde kac", "Pil yüzde", "an answer that must stay in the history")
    before = big_files()
    print("\n".join(before))
    if len(before) < 2:
        raise SystemExit("the downloaded files were not found on the phone")

    step("this Rick is installed over it; from here on the phone has no internet")
    adb("install", "-r", find_apk(new_dir, "androidApp-x86_64-release.apk"))
    adb("install", "-r", find_apk(new_dir, "gate-release.apk"))
    adb("shell", "cmd", "connectivity", "airplane-mode", "enable")
    adb("logcat", "-c")
    adb("shell", "am", "start", "-W", "-n", f"{KALE}/.android.MainActivity")
    time.sleep(8)
    wake_if_asleep()
    if any(t == "Kurulum sihirbazı" for t in screen_texts()):
        raise SystemExit("the update started the first set-up again: Rick forgot everything")
    shot("60-guncelleme-acilis")
    open_tab("Modeller")
    wait_for_piper_verified(timeout=90)
    shot("61-guncelleme-modeller")
    open_tab("Sohbet")
    tap(wait_for(menu_button, "☰ menu"))
    tap(wait_for(text_has("Burasi evim"), "the chat held with the published Rick, in the list"))
    wait_for(text_has("eviniz olarak kaydettim"), "that chat opens with its answer")
    shot("61b-guncelleme-eski-sohbet")
    # The emulator's GPS learns a new place only while somebody listens, and until then hands out the old one with a
    # new time (printed here). A real phone gives such a position its true age, and Rick then waits (MapChatTest). So the
    # map is opened first, as the phone "drives" 1.5 km away from the home kept before.
    print("GPS before:", gps_says(), flush=True)
    ask("Haritayi ac")
    wait_for(text_has("Haritada ara"), "the map screen")
    print("GPS when asked:", gps_says(), flush=True)
    for _ in range(8):
        stand_at(39.92500, 32.83690)
        time.sleep(1.5)
    print("GPS after the move:", gps_says(), flush=True)
    shot("61c-guncelleme-harita")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    ask("Eve gotur")
    # The guidance may start at once: Android then asks for the notification permission.
    allow = lambda n: label(n) in ("Allow", "İzin ver")
    way = lambda n: any(w in label(n) for w in ("Başlat", "başlat", "Bitir", "bitir"))
    seen = wait_for(lambda n: allow(n) or way(n), "the way to the home kept by the published Rick, on the map it downloaded", timeout=60)
    if allow(seen):
        tap(seen)
        wait_for(way, "the way home on the map", timeout=60)
    said = next((t for t in screen_texts() if t.startswith("Ev:")), "")
    print("way home:", said, flush=True)
    if "kilometre" not in said:
        raise SystemExit("the way home does not start where the phone is now (1.5 km away): " + said)
    shot("62-guncelleme-eve")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    after = big_files()
    lost = [f for f in before if f not in after]
    if lost:
        raise SystemExit("the update lost or changed downloaded files:\n" + "\n".join(lost))
    print(f"all {len(before)} downloaded files are untouched")
    check_no_crash()
    print("\nUPDATE TEST PASSED", flush=True)


# Steps that tools/smoke-first.txt can move to right after the app opens.
HANDS = "io.github.ahmetdurmus1218.jarvis.handstest"


def hands_elsewhere():
    """Rick's hands in another app (D151), on a page of plain buttons that writes down whatever is done to it.

    `uiautomator dump` pushes every accessibility service aside while it looks, so nothing is dumped between the
    sentence being sent and its work being done: the page's own log tells what happened."""
    service = f"{KALE}/{KALE}.android.RickScreenAccess"
    adb("install", "-r", find_apk(APK_DIR, "handstest-debug.apk"))

    def practice_then_rick(component=f"{HANDS}/.PageActivity"):
        adb("shell", "am", "start", "-W", "-n", component)
        time.sleep(3)
        adb("shell", "am", "start", "-W", "-n", f"{KALE}/.android.MainActivity")
        time.sleep(1)

    def send(text, wait=9):
        type_into(lambda n: n.get("class") == "android.widget.EditText", text)
        at = bounds(wait_for(text_is("Gönder"), "send button"))
        time.sleep(4)  # the service is back after the last look
        adb("logcat", "-c")
        adb("shell", "input", "tap", str((at[0] + at[2]) // 2), str((at[1] + at[3]) // 2))
        time.sleep(wait)
        log = adb("logcat", "-d", "-s", "HANDSTEST:I", "RickHands:V", "RickScreenAccess:V", check=False)
        lines = [l.split("HANDSTEST: ", 1)[1].strip() for l in log.splitlines() if "HANDSTEST: " in l]
        front = adb("shell", "dumpsys", "activity", "activities", check=False)
        front = next((l.strip() for l in front.splitlines() if "topResumedActivity" in l or "ResumedActivity" in l), "")
        print(f"“{text}” → {lines[:3]} … {lines[-3:]} | {front[:140]}", flush=True)
        return lines, front, log

    def expect(ok, what, log=""):
        if not ok:
            shot("hands-fail")
            print(log[-3000:], "\n", screen_texts()[:60], flush=True)
            raise SystemExit("hands: " + what)

    print("-- without the permission it is explained, nothing is touched")
    practice_then_rick()
    lines, _, log = send("kaydet dugmesine bas", 4)
    expect(not any(l.startswith("pressed") for l in lines), "pressed without the permission", log)
    wait_for(text_has("Rick ekran kontrolü"), "explanation of the permission")
    shot("hands-izin")
    tap(wait_for(text_is("Hayır"), "no to the settings"))

    print("-- switched on, as the user does it in Android's settings")
    adb("shell", "settings", "put", "secure", "enabled_accessibility_services", service)
    adb("shell", "settings", "put", "secure", "accessibility_enabled", "1")
    time.sleep(4)

    practice_then_rick()
    lines, _, log = send("kaydet dugmesine bas")
    expect("pressed Kaydet" in lines, "Kaydet was not pressed", log)
    practice_then_rick()
    lines, _, log = send("not basligi alanina liste yaz")
    expect("text Not başlığı = liste" in lines, "the field was not written", log)
    practice_then_rick()
    lines, _, log = send("sifre alanina 1234 yaz")
    expect(not any(l.startswith("text Şifre") for l in lines), "wrote into a password field", log)
    practice_then_rick()
    lines, _, log = send("reklami gec")
    expect("pressed Reklamı atla" in lines, "the ad was not skipped", log)
    practice_then_rick()
    lines, _, log = send("yorumlara in", 16)
    expect(any(l.startswith("scrolled") for l in lines), "did not go down to the comments", log)
    adb("shell", "am", "start", "-W", "-n", f"{KALE}/.android.MainActivity")
    said = [t for t in screen_texts() if "Yorumlar ekranda" in t or "göremedim" in t]
    print("comments:", said, re.findall(r"look: .*", log)[-12:], flush=True)
    expect(any("Yorumlar ekranda" in t for t in said), "went down but did not see the comments", log)
    # A fresh page for what is looked for at the top of it.
    adb("shell", "am", "force-stop", HANDS)

    print("-- the ring and the stop button, drawn over the app")
    practice_then_rick()
    send("kaydet dugmesi nerede goster", 3)
    shot("hands-goster")

    print("-- sending is asked, and Rick comes back to be answered")
    practice_then_rick()
    lines, front, log = send("gonder dugmesine bas")
    expect(not any(l == "pressed Gönder" for l in lines), "sent without asking", log)
    expect(KALE + "/" in front, "Rick did not come back with the question", log)
    shot("hands-sorar")
    lines, _, log = send("evet")
    expect("pressed Gönder" in lines, "the yes was not carried out", log)

    print("-- paying waits for the user's own finger")
    practice_then_rick()
    lines, _, log = send("satin al dugmesine bas")
    expect(not any(l == "pressed Satın al" for l in lines), "bought without asking", log)
    shot("hands-odeme")
    tap(wait_for(text_is("Hayır"), "no to paying"))

    print("-- Android's own settings are not touched")
    adb("shell", "am", "start", "-W", "-a", "android.settings.SETTINGS")
    time.sleep(2)
    adb("shell", "am", "start", "-W", "-n", f"{KALE}/.android.MainActivity")
    time.sleep(1)
    send("tamam dugmesine bas", 4)
    wait_for(text_has("dokunmuyorum"), "refusal in the settings app")

    print("-- the phone's own state")
    ask_for("telefonda ne kadar yer var", "boş yer var", "free space")
    shot("hands-durum")

    adb("shell", "settings", "delete", "secure", "enabled_accessibility_services")
    adb("shell", "settings", "put", "secure", "accessibility_enabled", "0")
    adb("uninstall", HANDS, check=False)


FIRST_STEPS = {
    "hands": ("Rick's hands in another app (D151): press, write, scroll, ask, refuse", lambda: hands_elsewhere()),
    "studio": ("Studio: a drawing is really on the screen (D67: the app shows the page's frames itself) and turns by touch",
               lambda: studio_on_screen()),
    "handoff": ("hand-off: 'YouTube'dan … aç' goes to YouTube (or the browser) and is logged", lambda: handoff()),
    "app": ("APK from a workshop program (v1.23): made on the phone, installed, opened, no permission", lambda: app_export()),
    "floating": ("floating Rick: overlay permission → Settings toggle → face over the home screen → tap / hold", lambda: floating_rick()),
    "chip": ("the 35B's engine as a program next to Rick, and its real files through Kapı: stopped and resumed (D169)", lambda: chip_brain()),
    "onnx": ("ONNX Runtime 1.32 and sherpa-onnx in one app; the voice model's tokenizer (D109)", lambda: onnx_probe()),
}


def read_first():
    """The keys in tools/smoke-first.txt (one a line, # for notes); an unknown key fails at once."""
    path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "smoke-first.txt")
    if not os.path.exists(path):
        return []
    keys = [l.split("#")[0].strip() for l in open(path, encoding="utf-8")]
    keys = [k for k in keys if k]
    unknown = [k for k in keys if k not in FIRST_STEPS]
    if unknown:
        raise SystemExit(f"tools/smoke-first.txt: unknown step(s) {unknown}; known: {sorted(FIRST_STEPS)}")
    return keys


APK_DIR = "apks"


def puzzle():
    ask("zor sudoku ac")
    left = lambda n: re.search(r"(\d+) boş kutu", label(n))
    before = int(left(wait_for(left, "the sudoku"))[1])
    shot("02c-sudoku")
    tap(wait_for(lambda n: label(n).startswith("5. satır 5. sütun"), "the middle cell, named for screen readers"))
    tap(wait_for(text_has("İpucu"), "hint button"))
    wait_for(lambda n: left(n) and int(left(n)[1]) == before - 1 and "1 ipucu" in label(n), "one cell filled by the hint")
    shot("02d-sudoku-ipucu")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    wait_for(lambda n: label(n) == "Araçlar" or label(n).endswith("Araçlar"), "the chat again")
    check_no_crash()


def quick_command():
    step("quick command")
    type_into(lambda n: n.get("class") == "android.widget.EditText", "saat kac")
    tap(wait_for(text_is("Gönder"), "send button"))
    answer = wait_for(text_re(r"^Saat \d\d:\d\d\.$"), "time answer")
    print("answer:", label(answer))
    shot("02-kale-saat")


def places_tour():
    """Every tool, Ayarlar page and chat view (needs a message in the chat and the microphone's permission)."""
    quick_command()
    step("microphone: tap → permission → visible feedback (never silent)")
    mic_feedback()
    every_place()


def screens_tour(apk_dir, first_steps, places):
    """Everything that needs no download; [places]: also the walk through every screen."""
    quick_command()

    step("device command without the model: battery")
    type_into(lambda n: n.get("class") == "android.widget.EditText", "pil yuzde kac")
    tap(wait_for(text_is("Gönder"), "send button"))
    answer = wait_for(text_re(r"^Pil yüzde \d+"), "battery answer")
    print("answer:", label(answer))
    check_no_crash()

    step("a puzzle by a sentence: sudoku, a cell, a hint, and back (D153)")
    puzzle()

    step("microphone: tap → permission → visible feedback (never silent)")
    mic_feedback()
    shot("02b-kale-mikrofon")
    check_no_crash()

    step("gate detected")
    open_tab("Modeller")
    wait_for(text_has("İndirme yolu: Rick Kapı"), "gate status")
    shot("03-kale-modeller")
    check_no_crash()

    if places:
        every_place()

    step("file jobs ON the device (D100): slides → MP3 / WAV / M4A / MP4 / subtitles drawn in / dub, with the phone's codecs")
    adb("install", "-r", find_apk(apk_dir, "androidApp-release-androidTest.apk"))
    out = adb("shell", "am", "instrument", "-w", "-e", "probe", "files", PROBES, check=False)
    print(out)
    if "INSTRUMENTATION_RESULT: result=PASS" not in out:
        raise SystemExit("file jobs probe failed")
    step("libraries that find their parts by name, after R8 (D149): PDF text, text in a photo, QR code, Turkish roots")
    out = adb("shell", "am", "instrument", "-w", "-e", "probe", "libraries", PROBES, check=False)
    print(out)
    if "INSTRUMENTATION_RESULT: result=PASS" not in out:
        raise SystemExit("libraries probe failed")
    step("the brain engine (LiteRT-LM) ON the device: a small model is loaded and answers (D149)")
    brain_probe()
    step("the Studio's depth model (LiteRT) ON the device: a person is nearer than what is behind (D149)")
    model_probe("depth")
    step("the document search's model ON the device: a question lies near its answer (D149)")
    model_probe("meaning")
    if "chip" not in first_steps:
        step(FIRST_STEPS["chip"][0])
        chip_brain()
    small_map = os.path.join(apk_dir, "canakkale.rickmap")
    if os.path.exists(small_map):
        step("the offline map ON the device: a small real map is opened, searched and asked for ways (D146)")
        adb("push", small_map, "/data/local/tmp/canakkale.rickmap")
        out = adb("shell", "am", "instrument", "-w", "-e", "probe", "map", "-e", "map", "/data/local/tmp/canakkale.rickmap", PROBES, check=False)
        print(out)
        if "INSTRUMENTATION_RESULT: result=PASS" not in out:
            raise SystemExit("map probe failed")
    reopen_kale()

    if "hands" not in first_steps:
        step(FIRST_STEPS["hands"][0])
        hands_elsewhere()

    if "app" not in first_steps:
        step(FIRST_STEPS["app"][0])
        app_export()

    # Before the steps that need the internet, so a slow download never hides how the Studio does.
    if "studio" not in first_steps:
        step(FIRST_STEPS["studio"][0])
        studio_on_screen()
        check_no_crash()


def main():
    global APK_DIR
    apk_dir = sys.argv[1]
    APK_DIR = apk_dir
    # CI runs the parts side by side, each on its own phone; without --part everything runs in one go.
    # "places" left "screens" on 2027-01-01: the emulator itself died there three times after half an hour of pictures.
    part = sys.argv[sys.argv.index("--part") + 1] if "--part" in sys.argv else None
    if part not in (None, "screens", "places", "downloads"):
        raise SystemExit(f"unknown part {part}")
    download = "--download" in sys.argv and part in (None, "downloads")

    step("install")
    adb("install", "-r", find_apk(apk_dir, "androidApp-x86_64-release.apk"))  # the emulator is x86_64
    adb("install", "-r", find_apk(apk_dir, "gate-release.apk"))

    step("permissions as granted by Android")
    kale = adb("shell", "dumpsys", "package", KALE)
    requested = section(kale, "requested permissions:", "install permissions:")
    print(requested)
    if "android.permission.INTERNET" in requested or "android.permission.INTERNET" in section(kale, "install permissions:", "runtime permissions:"):
        raise SystemExit("Kale must not have android.permission.INTERNET")
    if not re.search(re.escape(KALE) + r"\.permission\.GATE: granted=true", kale):
        raise SystemExit("Kale was not granted the signature-level GATE permission")
    gate = adb("shell", "dumpsys", "package", GATE)
    if "android.permission.INTERNET" not in gate:
        raise SystemExit("Kapı should hold android.permission.INTERNET")
    print("OK: Kale has no INTERNET permission; GATE permission granted; Kapı has INTERNET")

    step("launch Kale")
    adb("logcat", "-c")
    adb("shell", "am", "start", "-W", "-n", f"{KALE}/.android.MainActivity")
    wait_for(text_is("Kurulum sihirbazı"), "wizard")
    shot("01-kale-sihirbaz")
    tap(wait_for(text_is("Sonra kur"), "skip button"))

    # The place fixed last goes first (tools/smoke-first.txt): a fix that still fails shows in minutes, not after
    # the whole tour. Each one runs once; its usual place later is skipped.
    first_steps = read_first()
    for key in first_steps if part in (None, "screens") else ():
        title, run = FIRST_STEPS[key]
        step(title + " (first: tools/smoke-first.txt)")
        run()
        check_no_crash()
        go("Rick")

    if part == "places":
        places_tour()
    elif part != "downloads":
        screens_tour(apk_dir, first_steps, places=part is None)
    else:
        step("microphone: tap → permission → visible feedback (never silent)")
        mic_feedback()

    if download:
        piper_download()
        shot("06-kale-kuruldu")
        open_tab("Ağ")
        wait_for(text_has("Sonuç: tamam"), "network log entry")
        shot("07-kale-ag-kaydi")
        adb("shell", "am", "start", "-W", "-n", f"{GATE}/.StatusActivity")
        # Android 13+: Kapı asks once for the notification permission (download progress notification).
        allow = text_is("Allow")
        first = wait_for(lambda n: allow(n) or text_has("tamam")(n), "gate log or notification prompt")
        if allow(first):
            tap(first)
        wait_for(text_has("tamam"), "gate log")
        shot("08-kapi-durum")
        check_no_crash()

        if locked_map():
            step("the offline map of Türkiye: download, position, nearest, way, guidance in the background (D146)")
            adb("shell", "am", "start", "-W", "-n", f"{KALE}/.android.MainActivity")
            offline_map()

        step("offers: a need said in passing is only offered; 'Hayır' does nothing")
        adb("shell", "am", "start", "-W", "-n", f"{KALE}/.android.MainActivity")
        open_tab("Sohbet")
        type_into(lambda n: n.get("class") == "android.widget.EditText", "Burasi cok karanlik")
        tap(wait_for(text_is("Gönder"), "send button"))
        wait_for(text_is("Feneri açayım mı?"), "torch offer")
        shot("08b-teklif")
        tap(wait_for(text_is("Hayır"), "no button"))
        wait_for(text_is("Peki, yapmıyorum."), "declined offer")
        check_no_crash()

        step("approved web search: not in the library → 'online ol onay verdim bak' (plain words) → PIN → Kapı → tr.wikipedia.org (pinned) → sourced answer")
        type_into(lambda n: n.get("class") == "android.widget.EditText", "Ankara nedir")
        tap(wait_for(text_is("Gönder"), "send button"))
        wait_for(text_has("internette, Wikipedia'da bakayım"), "web offer")
        shot("08c-web-teklif")
        type_into(lambda n: n.get("class") == "android.widget.EditText", "Online ol onay verdim bak")
        tap(wait_for(text_is("Gönder"), "send button"))
        time.sleep(4)
        shot("08d-web-pin")
        enter_pin()
        wait_for(text_has("Web: Ankara"), "answer with its web source chip", timeout=120)
        shot("08e-web-cevap")
        open_tab("Ağ")
        wait_for(text_has('Wikipedia araması: "Ankara"'), "web search in the network log")
        shot("08f-web-ag-kaydi")
        check_no_crash()

        if "handoff" not in first_steps:
            step(FIRST_STEPS["handoff"][0])
            handoff()

        step("speech from the chat: mic → 'Turkish unsupported' → one-tap download of balbal (3 files, one approval, D123)")
        adb("shell", "am", "start", "-W", "-n", f"{KALE}/.android.MainActivity")
        open_tab("Sohbet")
        tap(wait_for(text_is("Mikrofon"), "mic button"))
        offer = wait_for(lambda n: label(n).startswith("Rick'in ses tanımasını indir"), "speech model offer in the chat", timeout=30)
        shot("09-kale-whisper-teklif")
        tap(offer)
        wait_for(text_is("İnternet erişimi onayı"), "approval screen")
        wait_for(text_has("huggingface.co"), "target host on approval screen")
        wait_for(text_has("3 dosya indirilecek"), "one approval for the whole group")
        tap(wait_for(text_is("Onayla"), "approve button"))
        time.sleep(4)
        enter_pin()
        seen_progress = False
        end = time.time() + 900
        while time.time() < end:
            texts = screen_texts()
            busy = [t for t in texts if t.startswith(("Ses tanıma indiriliyor", "Ses tanıma hazırlanıyor", "Whisper indiriliyor", "Whisper hazırlanıyor"))]
            if busy:
                if not seen_progress:
                    print("progress:", busy[0])
                seen_progress = True
            elif seen_progress:
                if any(t.startswith("Rick'in ses tanımasını indir") for t in texts):
                    raise SystemExit("speech model download failed: " + " | ".join(texts))
                break
            time.sleep(3)
        else:
            raise SystemExit("speech model download did not finish: " + " | ".join(screen_texts()))
        wait_for(text_has("Ses tanıma hazır"), "'ready' notice replaces the old error in the chat")
        shot("10-kale-whisper-indi")
        open_tab("Ağ")
        time.sleep(1)
        ok_entries = sum(1 for t in screen_texts() if "Sonuç: tamam" in t)
        print("network log 'tamam' entries:", ok_entries)
        if ok_entries < 4:
            raise SystemExit("expected Piper + 3 balbal files in the network log")
        check_no_crash()

        step("balbal hears Turkish ON the device with the installed files (graph + renamed weights, D123)")
        adb("install", "-r", find_apk(apk_dir, "androidApp-release-androidTest.apk"))
        out = adb("shell", "am", "instrument", "-w", "-e", "probe", "balbal", PROBES, check=False)
        print(out)
        if "INSTRUMENTATION_RESULT: result=PASS" not in out:
            print(adb("logcat", "-d", "-s", "RickBalbal", check=False)[-3000:])
            raise SystemExit("balbal probe failed")

        step("Whisper from Modeller (other languages; the ear of the voice probes): 3 files, one approval")
        # The probe restarts Kale's process; whatever ran before it (YouTube from the hand-off step) is in front now.
        adb("shell", "am", "start", "-W", "-n", f"{KALE}/.android.MainActivity")
        time.sleep(2)
        open_tab("Modeller")
        target = None
        for _ in range(12):
            ns = nodes(dump())
            idx = next((i for i, n in enumerate(ns) if label(n).startswith("Whisper small (tokens)")), None)
            if idx is not None:
                after = [n for n in ns[idx + 1:] if label(n).startswith("İndir (3 dosya")]
                if after:
                    target = after[0]
                    break
            adb("shell", "input", "swipe", "540", "1600", "540", "900", "400")
            time.sleep(1)
        if target is None:
            raise SystemExit("could not find the Whisper download button")
        tap(target)
        wait_for(text_is("İnternet erişimi onayı"), "approval screen")
        wait_for(text_has("3 dosya indirilecek"), "one approval for the whole group")
        tap(wait_for(text_is("Onayla"), "approve button"))
        time.sleep(4)
        enter_pin()
        def whisper_done():
            # Newest entries are on top; older ones may be scrolled off, so count only Whisper's own files.
            texts = screen_texts()
            done = 0
            for i, t in enumerate(texts):
                if t.startswith("small-") and i + 1 < len(texts) and "Sonuç: tamam" in texts[i + 1]:
                    done += 1
            return done

        end = time.time() + 900
        while time.time() < end:
            open_tab("Ağ")
            time.sleep(2)
            if whisper_done() >= 3:
                break
            time.sleep(10)
        else:
            raise SystemExit("Whisper download did not finish: " + " | ".join(screen_texts()))
        check_no_crash()

        step("Whisper decodes Turkish ON the device with the installed files (same code path as the mic)")
        out = adb("shell", "am", "instrument", "-w", "-e", "probe", "whisper", PROBES, check=False)
        print(out)
        if "INSTRUMENTATION_RESULT: result=PASS" not in out:
            raise SystemExit("Whisper probe failed")

        step("Piper voice ON the device: Rick says a sentence, Whisper on the phone must hear it")
        out = adb("shell", "am", "instrument", "-w", "-e", "probe", "piper", PROBES, check=False)
        print(out)
        if "INSTRUMENTATION_RESULT: result=PASS" not in out:
            raise SystemExit("Piper probe failed")

        step("yazgı ON the device: Whisper hears a man's and a woman's voice; every voice in Settings speaks (choose → speak)")
        adb("shell", "mkdir", "-p", "/data/local/tmp/yazgi")
        for path in fetch_yazgi():
            adb("push", path, "/data/local/tmp/yazgi/")
        out = adb("shell", "am", "instrument", "-w", "-e", "probe", "yazgi", "-e", "dir", "/data/local/tmp/yazgi", PROBES, check=False)
        print(out)
        if "INSTRUMENTATION_RESULT: result=PASS" not in out:
            raise SystemExit("yazgı probe failed")
        adb("shell", "rm", "-rf", "/data/local/tmp/yazgi")

        step("offline Wikipedia ON the device: libzim search + read on a real Wikipedia ZIM")
        zim = fetch_test_zim()
        adb("push", zim, "/data/local/tmp/test.zim")
        out = adb("shell", "am", "instrument", "-w", "-e", "probe", "wiki", "-e", "zim", "/data/local/tmp/test.zim", PROBES, check=False)
        print(out)
        if "INSTRUMENTATION_RESULT: result=PASS" not in out:
            raise SystemExit("Wikipedia probe failed")

        step("camera: open → permission → tracking models through Kapı (storage.googleapis.com) → 'BU NE?'")
        adb("shell", "am", "start", "-W", "-n", f"{KALE}/.android.MainActivity")
        open_tab("Sohbet")
        tap(wait_for(text_is("Araçlar"), "+ tools button"))
        tap(wait_for(text_is("Kamera"), "camera tile"))
        # The permission question may come late or miss a tap while it slides in: keep answering it
        # until the camera screen itself is in front.
        for _ in range(25):
            allow = find(lambda n: label(n) in ("While using the app", "Only this time", "Allow"))
            if allow is not None:
                tap(allow)
            elif find(text_is("R.I.C.K · EL KONTROLÜ")) is not None:
                break
            time.sleep(1)
        wait_for(text_is("R.I.C.K · EL KONTROLÜ"), "camera screen")
        time.sleep(3)
        shot("12a-kale-kamera-acik")
        check_no_crash()
        tap(wait_for(lambda n: label(n).startswith("El ve yüz takibini indir"), "tracking download offer", timeout=30))
        wait_for(text_is("İnternet erişimi onayı"), "approval screen")
        wait_for(text_has("storage.googleapis.com"), "Google host on the approval screen")
        tap(wait_for(text_is("Onayla"), "approve button"))
        time.sleep(4)
        enter_pin()
        # Once tracking is in place the legend shows (the effects one, or the air-control one with the camera).
        wait_for(lambda n: text_has("✋ ateş")(n) or text_has("👋 salla = çık")(n), "gesture legend once tracking is installed", timeout=300)
        shot("12-kale-kamera")
        tap(wait_for(text_is("BU NE?"), "what-is-this button"))
        answer = wait_for(lambda n: "Görmek için gerçek bir model gerekiyor" in label(n) or "görüntüsü alınamadı" in label(n), "vision answer", timeout=60)
        print("vision answer:", label(answer))
        shot("13-kale-kamera-cevap")
        tap(wait_for(text_is("DEMO"), "demo button"))
        for name, wait in (("14-el-ates", 1.5), ("15-el-muhur", 3.5), ("16-el-gezegen", 4.0), ("17-el-simsek", 8.5)):
            time.sleep(wait)
            shot(name)
        check_no_crash()
        tap(wait_for(text_is("← GERİ"), "back"))
        check_no_crash()

        step("hand/face tracking ON the device: real photos → MediaPipe → Rick's gesture classifier")
        for name, sha in TRACKING_PHOTOS.items():
            adb("push", fetch_pinned(f"https://storage.googleapis.com/mediapipe-assets/{name}", sha, name), f"/data/local/tmp/{name}")
        out = adb("shell", "am", "instrument", "-w", "-e", "probe", "tracking", "-e", "dir", "/data/local/tmp", PROBES, check=False)
        print(out)
        if "INSTRUMENTATION_RESULT: result=PASS" not in out:
            raise SystemExit("tracking probe failed")

        step("mic with balbal installed: tap → listening → feedback")
        adb("shell", "am", "start", "-W", "-n", f"{KALE}/.android.MainActivity")
        open_tab("Sohbet")
        mic_feedback()
        shot("11-kale-mikrofon-whisper")
        open_tab("Ses")
        scroll_find(text_has("Ses tanıma: balbal-v2"), "balbal is the active recognizer for Turkish")
        check_no_crash()

        step("the day's news: 'Gunun haberleri' → PIN → Kapı → feeds.bbci.co.uk (pinned) → headlines read aloud → Ağ log")
        open_tab("Sohbet")
        type_into(lambda n: n.get("class") == "android.widget.EditText", "Gunun haberleri")
        tap(wait_for(text_is("Gönder"), "send button"))
        time.sleep(4)
        shot("18-haber-pin")
        enter_pin()
        # Wait for the answer (👍 appears when it is done), then read the whole page from the top.
        for _ in range(60):
            if find(text_is("👍")) is not None or find(text_has("ulaşamadım")) is not None:
                break
            time.sleep(2)
            messages_view()  # back from the PIN screen Rick may show the big core
        messages_view()
        shot("18b-haberler")
        seen = []
        t0 = time.time()
        before = dict(DUMP_STATS)
        for k in range(10):
            now = screen_texts()
            new = [t for t in now if t not in seen]
            seen += new
            # What each look at the screen saw (to tell a slow emulator from a screen that does not move).
            print(f"  news look {k} at {time.time() - t0:.0f}s: {len(now)} texts, new: {[t[:40] for t in new]}", flush=True)
            adb("shell", "input", "swipe", "540", "800", "540", "1800", "250")
            time.sleep(1)
        print(f"  screen reads in this step: {DUMP_STATS['dumps'] - before['dumps']}, retries {DUMP_STATS['retries'] - before['retries']}, {DUMP_STATS['seconds'] - before['seconds']:.0f}s in all")
        print("news screen texts:", seen)
        print(adb("logcat", "-d", "-s", "RickGate:*", "RickNews:*", check=False)[-3000:])
        # What hands-free standby cost so far (how often the recognizer ran on sound that was not a call).
        print("standby decodes:", [l.split("JarvisMic: ", 1)[-1] for l in adb("logcat", "-d", "-s", "JarvisMic:*", check=False).splitlines() if "standby:" in l][-40:])
        shot("18c-haberler-kaydirilmis")
        headlines = [t for t in seen if t.startswith("BBC Türkçe · https://")]
        if len(headlines) < 3 or not any(t.startswith("Web: ") for t in seen):
            raise SystemExit("headlines not shown; texts: " + " | ".join(seen))
        print(f"news: {len(headlines)} headline cards with their BBC Türkçe links")
        open_tab("Ağ")
        wait_for(text_has("Günün haberleri (BBC Türkçe)"), "news read in the network log")
        check_no_crash()

        step("hand navigation: + → 'El ile yönet' → full-screen camera behind Rick + cursor layer, small window, no crash, then off")
        open_tab("Sohbet")
        tap(wait_for(text_is("Araçlar"), "+ tools button"))
        tap(scroll_find(text_has("El ile yönet"), "hand navigation row"))
        wait_for(text_has("El ile yönetim · kapat"), "hand navigation layer", timeout=20)
        time.sleep(3)
        shot("18c-el-ile-yonet")
        check_no_crash()
        # Full screen is the default; the switch goes to the small corner window and back.
        tap(wait_for(text_has("küçük pencere"), "full-screen camera (switch to the small window)", timeout=20))
        wait_for(text_has("tam ekran"), "small corner window", timeout=20)
        time.sleep(2)
        shot("18d-el-ile-yonet-kucuk")
        check_no_crash()
        tap(wait_for(text_has("tam ekran"), "back to full screen"))
        wait_for(text_has("küçük pencere"), "full screen again", timeout=20)
        check_no_crash()
        tap(wait_for(text_has("El ile yönetim · kapat"), "close hand navigation"))
        check_no_crash()

        if "floating" not in first_steps:
            step(FIRST_STEPS["floating"][0])
            floating_rick()

        step("hand control of other apps: the accessibility service binds (gestures only, it reads no screen content)")
        comp = KALE + "/io.github.ahmetdurmus1218.jarvis.android.RickAccessibility"
        adb("logcat", "-c")
        adb("shell", "settings", "put", "secure", "enabled_accessibility_services", comp)
        adb("shell", "settings", "put", "secure", "accessibility_enabled", "1")
        bound = False
        for _ in range(20):
            time.sleep(1)
            if "RickAccess: connected" in adb("logcat", "-d", "-s", "RickAccess:*", check=False):
                bound = True
                break
        if not bound:
            print(adb("shell", "dumpsys", "accessibility", check=False)[:3000])
            raise SystemExit("the hand-control accessibility service did not connect")
        info = adb("shell", "dumpsys", "accessibility", check=False)
        print("\n".join(l for l in info.splitlines() if "RickAccessibility" in l or "canRetrieveWindowContent" in l)[:1500])
        adb("shell", "settings", "delete", "secure", "enabled_accessibility_services", check=False)
        check_no_crash()

    print("\nSMOKE TEST PASSED", flush=True)


def dump_diagnostics():
    """On failure: crashes, the app's own log tags and the activity on top, for the CI log."""
    print("\n=== diagnostics", flush=True)
    print(adb("logcat", "-d", "-b", "crash", check=False)[-8000:])
    log = adb("logcat", "-d", "-v", "brief", check=False).splitlines()
    keep = [l for l in log if any(k in l for k in ("AndroidRuntime", "JarvisCamera", "JarvisMic", "CameraX", "Camera2", "mediapipe", "F DEBUG", "libc", KALE))]
    print("\n".join(keep[-120:]))
    print(adb("shell", "dumpsys", "activity", "activities", check=False)[:3000])
    pid = adb("shell", "pidof", GATE, check=False).strip()
    if pid:
        print("Kapı log:")
        print("\n".join(adb("logcat", "-d", "-v", "brief", f"--pid={pid.split()[0]}", check=False).splitlines()[-60:]))
    print("whole screen:", screen_texts())


if __name__ == "__main__":
    try:
        if "--fetch" in sys.argv:
            fetch_all()
        elif "--update-from" in sys.argv:
            update_walk(sys.argv[sys.argv.index("--update-from") + 1], sys.argv[1])
        else:
            main()
    except SystemExit as e:
        if e.code not in (0, None):
            # The reason first: when the emulator itself is gone, nothing after this comes back.
            print(f"\n=== failed: {e.code}", flush=True)
            print(subprocess.run(["adb", "devices"], capture_output=True, text=True, timeout=30).stdout, flush=True)
            print(subprocess.run("pgrep -a qemu-system | cut -c1-200; free -m; df -h / | tail -1", shell=True, capture_output=True, text=True).stdout, flush=True)
            if subprocess.run(["pgrep", "-f", "qemu-system"], capture_output=True).returncode != 0:
                # Not a word about the app: the emulator's own process ended. CI gives the part one new emulator.
                print("=== THE EMULATOR PROCESS IS GONE; the kernel says:", flush=True)
                print(subprocess.run("sudo -n dmesg | grep -iE 'qemu|segfault|trap|oom|killed|kvm' | tail -20; grep -m1 'model name' /proc/cpuinfo", shell=True, capture_output=True, text=True).stdout, flush=True)
                open("emulator-gone", "w").close()
                raise e
            try:
                dump_diagnostics()
            except SystemExit as gone:
                print(f"diagnostics cut short: {gone.code}", flush=True)
        raise e
