#!/usr/bin/env python3
"""One picture of the picture exam, drawn as Rick's PC draws it (D175): draw.py <sd-cli> <dir> <draw|edit> <model> <number>
Models: "zimage" and "klein" are Rick's own (models.lock.json), "qwen" is Qwen-Image 2.1 Turbo. Prints the picture into the log."""
import base64, io, json, os, subprocess, sys, time, urllib.request

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from get import fetch

LOCK = {"zimage": ("picture-zimage-turbo-q4k", "picture-zimage-qwen3-4b", "picture-flux-vae"),
        "klein": ("picture-klein-4b-q4", "picture-klein-qwen3-4b", "picture-klein-vae")}
QWEN = {"model": ("unsloth/Qwen-Image-2.1-Turbo-GGUF", "qwen-image-2.1-turbo-Q4_K_M.gguf"),
        "llm": ("Qwen/Qwen3-VL-8B-Instruct-GGUF", "Qwen3VL-8B-Instruct-Q4_K_M.gguf"),
        "vae": ("Comfy-Org/Qwen-Image-2.1", "qwen_image_2.1_vae_bf16.safetensors"),
        "eyes": ("Qwen/Qwen3-VL-8B-Instruct-GGUF", "mmproj-Qwen3VL-8B-Instruct-F16.gguf")}
FISHER = ("A candid photo of an elderly fisherman mending a net on a wooden pier at sunrise, both hands clearly visible, weathered face, "
          "wool sweater, soft warm light, shallow depth of field")
DRAW = [
    FISHER,
    'A photo of a small Turkish bakery shop front on a narrow street. The large wooden sign above the window reads "GÜNEŞ FIRINI", '
    'and a chalkboard next to the door reads "Sıcak simit 15 TL". Morning light, realistic',
    'A cheerful birthday invitation poster with balloons and a chocolate cake. Big title "DOĞUM GÜNÜ DAVETİ", under it "Cumartesi saat 14.30", '
    'and at the bottom "Hepiniz bekleniyorsunuz". Flat illustration, clean layout, correct Turkish letters',
    "Exactly three red apples on the left and exactly two green pears on the right, on a white marble table, a blue glass vase with one yellow tulip "
    "behind them in the middle, studio photo",
    "Kar yağan bir akşam İstiklal Caddesi'nde kırmızı nostaljik tramvay, ıslak taşlarda yansıyan ışıklar, şemsiyeli insanlar, gerçekçi fotoğraf",
    "A cute robot cat mascot waving with its right paw, glossy white body with orange details, full body, 3D render, plain light grey background",
]
EDIT = ["Change the sweater to a bright red raincoat. Keep the face, the hands, the net and the background exactly the same.",
        "Make it a snowy winter day: snow on the pier and falling snowflakes. Keep the man, his face, his pose and his clothes exactly the same."]
GLASS = "This is an RGBA image with transparency. {} The image has alpha channel and the background is transparent."


def own(name, d):
    items = {i["id"]: i for i in json.load(open("models.lock.json", encoding="utf-8"))["items"]}
    return [fetch(i["url"], os.path.join(d, i["fileName"]), i["sha256"]) for i in (items[x] for x in LOCK[name])]


def theirs(what, d):
    repo, name = QWEN[what]
    info = json.load(urllib.request.urlopen(f"https://huggingface.co/api/models/{repo}?blobs=true", timeout=60))
    f = next(s for s in info["siblings"] if s["rfilename"].split("/")[-1] == name)
    return fetch(f"https://huggingface.co/{repo}/resolve/{info['sha']}/{f['rfilename']}", os.path.join(d, name), f["lfs"]["sha256"])


def run(exe, files, prompt, out, steps, size, more=()):
    begin = time.time()
    a = ["/usr/bin/time", "-v", exe, "--mmap", "--diffusion-model", files[0], "--llm", files[1], "--vae", files[2], "-p", prompt, "-o", out,
         "-W", str(size), "-H", str(size), "--steps", str(steps), "--cfg-scale", "1.0", "--sampling-method", "euler", "-s", "7", "--vae-tiling", *more]
    p = subprocess.run(a, capture_output=True, text=True, errors="replace")
    peak = next((int(x.split()[-1]) for x in p.stderr.splitlines() if "Maximum resident" in x), 0)
    print(f"{os.path.basename(files[0])} {size}x{size} {steps} steps: {time.time() - begin:.0f} s, peak {peak / 1048576:.1f} GB, exit {p.returncode}", flush=True)
    if p.returncode or not os.path.exists(out):
        sys.exit((p.stdout + p.stderr)[-5000:])


def show(path, name):
    from PIL import Image
    i = Image.open(path)
    if i.mode == "RGBA" and i.getextrema()[3][0] < 250:  # see-through: shown on squares
        clear = sum(i.getchannel("A").histogram()[:26]) / (i.width * i.height)
        print(f"{name}: {clear:.0%} of it is clear")
        back = Image.new("RGBA", i.size, (255, 255, 255, 255)); dark = Image.new("RGBA", (32, 32), (205, 205, 205, 255))
        for y in range(0, i.height, 64):
            for x in range(0, i.width, 64): back.paste(dark, (x, y)); back.paste(dark, (x + 32, y + 32))
        i = Image.alpha_composite(back, i)
    b = io.BytesIO(); i.convert("RGB").save(b, "JPEG", quality=88)
    print("=== IMG", name); print(base64.b64encode(b.getvalue()).decode()); print("=== END", flush=True)


def main():
    exe, d, what, model, n = sys.argv[1:]
    os.makedirs(d, exist_ok=True); n = int(n)
    turbo = ("--sigmas", "qwen-image-2.1-turbo")
    files = [theirs(x, d) for x in ("model", "llm", "vae")] if model == "qwen" else own(model, d)
    if what == "draw":
        prompt = DRAW[n - 1]
        if model == "qwen" and n == 6: prompt = GLASS.format(prompt.replace(", plain light grey background", "."))
        run(exe, files, prompt, "out.png", 8, 1024, turbo if model == "qwen" else ())
        show("out.png", f"draw-{n}-{model}")
        return
    run(exe, own("zimage", d), FISHER, "in.png", 8, 768)
    more = ("-r", "in.png") + (("--llm_vision", theirs("eyes", d)) + turbo if model == "qwen" else ())
    run(exe, files, EDIT[n - 1], "out.png", 8 if model == "qwen" else 4, 768, more)
    show("in.png", "edit-before"); show("out.png", f"edit-{n}-{model}")


if __name__ == "__main__":
    main()
