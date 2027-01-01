#!/usr/bin/env python3
"""Downloads one brain for the exam into <dir> and prints the path of its (first) file: get.py <name> <dir>.
Rick's own brains come from models.lock.json; the others are named here and checked against the hash Hugging Face lists."""
import hashlib, json, os, re, subprocess, sys, time, urllib.request

LOCK = {"tel-e2b": "llm-gemma4-e2b-litertlm", "tel-e4b": "llm-gemma4-e4b-litertlm", "tel-12b": "llm-gemma4-12b-litertlm",
        "qwen-4b": "llm-qwen35-4b-q4km", "qwen-9b": "llm-qwen35-9b-q4km", "gemma-e4b": "llm-gemma4-e4b-gguf", "gemma-12b": "llm-gemma4-12b-qat",
        "gemma-26b": "llm-gemma4-26b-a4b-qat", "gemma-26b-e6": "llm-gemma4-26b-a4b-qat", "qwen-35b": "llm-qwen4-35b-a3b"}
PARTS = {"qwen-35b": ["llm-qwen4-35b-a3b-ngram"]}
HF = {
    # The revision and hash that baremetal.llm and SolemnLlama both name.
    "loyal-27b": ("LoyalAI/loyal-6gb", "5a1e0aadca6e25468146e0ef18e1f191102de693", r"loyal-6gb\.gguf$"),
    # The packing that llama.cpp itself reads.
    "bonsai-27b": ("prism-ml/Ternary-Bonsai-2.5-27B-GGUF", "main", r"(Q2_0(-g64)?|g64)\.gguf$"),
    # The same ternary form of Rick's own Qwen3.5 brains (Bonsai 2 white paper: "built on Qwen3.5-2B, 4B, and 9B").
    "bonsai-9b": ("prism-ml/Ternary-Bonsai-2-9B-gguf", "main", r"(Q2_0(-g64)?|g64)\.gguf$"),
    "bonsai-4b": ("prism-ml/Ternary-Bonsai-2-4B-gguf", "main", r"(Q2_0(-g64)?|g64)\.gguf$"),
    # Brains that others trained in Turkish (community files; only read by llama.cpp on the exam's throw-away machine).
    "tr-9b": ("veripazari/Mergen-TR-Qwen3.5-9B-GGUF-TURKISH", "main", r"q4_k_m\.gguf$"),
    "bilge-9b": ("DenizDius/Bilge-9B-Talimat-GGUF", "main", r"compat-q4_k_m\.gguf$"),
    "bilge-sohbet": ("AlperKTS/KTS-Bilge-9B-Sohbet-GGUF", "main", r"q4_k_m\.gguf$"),
    "tr-26b": ("webbrain-one/gemma4-turkish-26b-a4b-pruned-gguf", "main", r"q4_k_m\.gguf$"),
    # Too big for 16 GB as they are: both are pressed the same way, from Q4_K_M to Q3_K_M (exam.yml).
    "tr-27b": ("UgurI/Qwen3.8-27B-Turkish-CPT-GGUF", "main", r"q4_k_m\.gguf$"),
    # The 35B pressed as far as the phone engine for the Dimensity 9500 presses it (its experts: 1.82 and 2.13 bits a weight).
    "qwen-35b-1s": ("unsloth/Qwen4-35B-A3B-GGUF", "main", r"UD-IQ1_S-00001-of-00002\.gguf$"),
    # 125B with 6B working at a time; its smallest good packing (the lab's own) is 39 GB and a word table of 29 GB.
    "qwen-flash": ("ISTA-DASLab/Qwen3.8-Flash-Next-GSQ-RCO-GGUF", "main", r"IQ2_XS-00001-of-00002\.gguf$"),
    "qwen-35b-1m": ("unsloth/Qwen4-35B-A3B-GGUF", "main", r"UD-IQ1_M-00001-of-00002\.gguf$"),
    "qwen-35b-2xxs": ("unsloth/Qwen4-35B-A3B-GGUF", "main", r"UD-IQ2_XXS-00001-of-00002\.gguf$"),
    # Muse Glimmer 1.5 (30B, every part works for every word): ready-made sizes, its drafter, and the file the exam presses itself.
    "glimmer-2xxs": ("unsloth/Muse-Glimmer-1.5-30B-GGUF", "main", r"UD-IQ2_XXS\.gguf$"),
    "glimmer-b2": ("bartowski/Muse-Glimmer-1.5-30B-GGUF", "main", r"30B-IQ2_XXS\.gguf$"),
    "glimmer-ora": ("oracomputing/Muse-Glimmer-1.5-30B-Ora-GGUF", "main", r"Ora-2\.5bpw\.gguf$"),
    "glimmer-3": ("unsloth/Muse-Glimmer-1.5-30B-GGUF", "main", r"UD-IQ3_XXS\.gguf$"),
    # Made smaller by others: half of the middle layers' width cut away, and only three values a weight. The biggest file that fits.
    "glimmer-pruned": ("mkurman/muse-glimmer-1.5-pruned-9984-GGUF", "main", None),
    "glimmer-ternary": ("lavendercomputing/Muse-Glimmer-1.5-30B-Ternary-GGUF", "main", None),
    "glimmer-src": ("ggml-org/Muse-Glimmer-1.5-30B-GGUF", "main", r"Q8_0\.gguf$"),
    "glimmer-drafter": ("unsloth/Muse-Glimmer-1.5-30B-GGUF", "main", r"^dflash.*Q4_K_M\.gguf$"),
    "base-27b": ("unsloth/Qwen3.8-27B-GGUF", "main", r"q4_k_m\.gguf$"),
}


def fetch(url, path, sha):
    for n in range(5):
        try:
            h = hashlib.sha256()
            with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "rick-ci"}), timeout=600) as r, open(path, "wb") as o:
                while b := r.read(1 << 20):
                    h.update(b); o.write(b)
            if h.hexdigest() == sha:
                print("ok", os.path.basename(path), os.path.getsize(path), sha, file=sys.stderr)
                return path
            print("hash mismatch, again", file=sys.stderr)
        except OSError as e:
            print("again:", e, file=sys.stderr)
        time.sleep(15 * (n + 1))
    sys.exit("not downloaded: " + url)


def main():
    name, dest = sys.argv[1:3]
    os.makedirs(dest, exist_ok=True)
    if name in LOCK:
        items = {i["id"]: i for i in json.load(open("models.lock.json", encoding="utf-8"))["items"]}
        got = [fetch(i["url"], os.path.join(dest, i["fileName"]), i["sha256"]) for i in (items[x] for x in [LOCK[name]] + PARTS.get(name, []))]
        print(got[0])
        return
    repo, rev, file = HF[name]
    info = json.load(urllib.request.urlopen(f"https://huggingface.co/api/models/{repo}/revision/{rev}?blobs=true", timeout=60))
    if file is None:
        fits = [s for s in info["siblings"] if s["rfilename"].endswith(".gguf") and 4e9 < s.get("size", 0) < 13.3e9]
        file = re.escape(max(fits, key=lambda s: s["size"])["rfilename"]) + "$" if fits else r"\.gguf$"
    found = [s for s in info["siblings"] if re.search(r"(^|[-./])" + file, s["rfilename"], re.I) and not re.search("mtp|dflash|mmproj|draft", s["rfilename"], re.I)]
    if name == "glimmer-drafter":
        found = [s for s in info["siblings"] if re.search(file, s["rfilename"], re.I)]
    found.sort(key=lambda s: "g64" not in s["rfilename"])  # older repos call the packing that upstream reads "g64"
    print("files:", [(s["rfilename"], s.get("size")) for s in info["siblings"] if s["rfilename"].endswith(".gguf")], file=sys.stderr)
    file, sha = found[0]["rfilename"], found[0]["lfs"]["sha256"]
    if "-00001-of-00002" in file:
        second = next(s for s in info["siblings"] if s["rfilename"] == file.replace("-00001-of-", "-00002-of-"))
        fetch(f"https://huggingface.co/{repo}/resolve/{info['sha']}/{second['rfilename']}", os.path.join(dest, os.path.basename(second["rfilename"])), second["lfs"]["sha256"])
    got = fetch(f"https://huggingface.co/{repo}/resolve/{info['sha']}/{file}", os.path.join(dest, os.path.basename(file)), sha)
    if name == "glimmer-ternary":  # its packing is Prism's own; the same three values in the packing stock llama.cpp reads
        subprocess.run([sys.executable, "-m", "pip", "-q", "install", "--break-system-packages", "numpy"], check=True, stdout=sys.stderr)
        subprocess.run([sys.executable, os.path.join(os.path.dirname(os.path.abspath(__file__)), "repack.py"), got, got + ".q2_0.gguf"], check=True, stdout=sys.stderr)
        os.remove(got); got += ".q2_0.gguf"
        print("repacked", os.path.getsize(got), file=sys.stderr)
    print(got)


if __name__ == "__main__":
    main()
