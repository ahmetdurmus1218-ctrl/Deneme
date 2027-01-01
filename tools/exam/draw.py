#!/usr/bin/env python3
"""One picture of the picture exam, drawn as Rick's PC draws it (D175): draw.py <sd-cli> <dir> <draw|edit> <model> <number>
A number of 0 draws all six at 512, the phone's size. Models: "zimage" and "klein" are Rick's own (models.lock.json), "qwen" is Qwen-Image 2.1 Turbo, "mage" Microsoft's
Mage-Flow Turbo (4B, 4 steps), "flux3" FLUX.3 Image Klein. Prints the picture into the log."""
import base64, io, json, os, re, subprocess, sys, time, urllib.request

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from get import fetch

LOCK = {"zimage": ("picture-zimage-turbo-q4k", "picture-zimage-qwen3-4b", "picture-flux-vae"),
        "klein": ("picture-klein-4b-q4", "picture-klein-qwen3-4b", "picture-klein-vae")}
VL4 = ("Qwen/Qwen3-VL-4B-Instruct-GGUF", r"Qwen3VL-4B-Instruct-Q4_K_M\.gguf$")
THEIRS = {
    "qwen": [("unsloth/Qwen-Image-2.1-Turbo-GGUF", r"qwen-image-2\.1-turbo-Q4_K_M\.gguf$"), ("Qwen/Qwen3-VL-8B-Instruct-GGUF", r"Qwen3VL-8B-Instruct-Q4_K_M\.gguf$"),
             ("Comfy-Org/Qwen-Image-2.1", r"qwen_image_2\.1_vae_bf16\.safetensors$")],
    "mage": [("Comfy-Org/Mage-Flow", r"diffusion_models/(?!.*edit).*turbo.*\.safetensors$"), VL4, ("Comfy-Org/Mage-Flow", r"vae/.*\.safetensors$")],
    "flux3": [("leejet/flux-3-image-klein-GGUF", r"Q4_(0|K).*\.gguf$"), VL4],
}
EYES = ("Qwen/Qwen3-VL-8B-Instruct-GGUF", r"mmproj-Qwen3VL-8B-Instruct-F16\.gguf$")
TURBO = {"qwen": ("--sigmas", "qwen-image-2.1-turbo"), "mage": ("--type", "q4_K")}
STEPS = {"zimage": 8, "qwen": 8, "klein": 4, "mage": 4, "flux3": 16}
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
    repo, name = what
    info = json.load(urllib.request.urlopen(f"https://huggingface.co/api/models/{repo}?blobs=true", timeout=60))
    found = sorted((s for s in info["siblings"] if re.search(name, s["rfilename"], re.I)), key=lambda s: s["size"])
    print(repo, (info.get("cardData") or {}).get("license"), [(s["rfilename"], s["size"]) for s in found], flush=True)
    f = found[0]
    return fetch(f"https://huggingface.co/{repo}/resolve/{info['sha']}/{f['rfilename']}", os.path.join(d, os.path.basename(f["rfilename"])), f["lfs"]["sha256"])


def files_of(model, d):
    if model in LOCK: return own(model, d)
    got = [theirs(x, d) for x in THEIRS[model]]
    return got if len(got) == 3 else got + [own("klein", d)[2]]  # FLUX.3 uses the decoder of FLUX.2


def run(exe, files, prompt, out, steps, size, more=()):
    begin = time.time()
    a = ["/usr/bin/time", "-v", exe, "--mmap", "--diffusion-model", files[0], "--llm", files[1], "--vae", files[2], "-p", prompt, "-o", out,
         "-W", str(size), "-H", str(size), "--steps", str(steps), "--cfg-scale", "1.0", "--sampling-method", "euler", "-s", "7", "--vae-tiling", *more]
    p = subprocess.run(a, capture_output=True, text=True, errors="replace")
    peak = next((int(x.split()[-1]) for x in p.stderr.splitlines() if "Maximum resident" in x), 0)
    print(f"{os.path.basename(files[0])} {size}x{size} {steps} steps: {time.time() - begin:.0f} s, peak {peak / 1048576:.1f} GB, exit {p.returncode}", flush=True)
    for x in (p.stdout + p.stderr).splitlines():  # where the time goes: reading the words, the steps, the decoder
        if re.search(r"taking|completed|generated in|s/it", x) and "|" not in x: print("   ", x.strip()[-150:], flush=True)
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
    if what == "speed":  # every model on one machine, so that the times can be compared
        for m in ("zimage", "klein", "mage", "qwen", "flux3"):
            got = files_of(m, d)
            run(exe, got, DRAW[3], f"{m}.png", STEPS[m], 512, TURBO.get(m, ()))
            os.remove(got[0])
        return
    turbo = TURBO.get(model, ())
    files = files_of(model, d)
    if what == "draw":
        for k in [n] if n else range(1, 7):
            prompt, size = DRAW[k - 1], 1024 if n else 512
            if model == "qwen" and k == 6: prompt = GLASS.format(prompt.replace(", plain light grey background", "."))
            run(exe, files, prompt, f"out{k}.png", STEPS[model], size, turbo)
            show(f"out{k}.png", f"draw-{k}-{model}{'' if n else '-512'}")
        return
    run(exe, own("zimage", d), FISHER, "in.png", 8, 768)
    more = ("-r", "in.png") + (("--llm_vision", theirs(EYES, d)) + turbo if model == "qwen" else ())
    run(exe, files, EDIT[n - 1], "out.png", STEPS[model], 768, more)
    show("in.png", "edit-before"); show("out.png", f"edit-{n}-{model}")


if __name__ == "__main__":
    main()
