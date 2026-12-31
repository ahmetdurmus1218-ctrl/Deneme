#!/usr/bin/env python3
"""The files of Qwen4 35B for the phone's AI chip (D169): checks bundles/qwen4-35b-chip.txt against Hugging Face.

The list names every file and every piece with its SHA-256; both apps carry it, and nothing outside it is downloaded.
Run in CI (huggingface.co is not reachable everywhere):
  chip-list.py words                 the model's word list: newest commit, size and SHA-256
  chip-list.py check <list>          names and sizes of all files, SHA-256 of whole files, and some pieces read again
  chip-list.py cases <folder>        texts and chats with the numbers the model's own tokenizer and template give them
                                     (cases.json), the word list, and the part of it those texts need (words.txt)
"""
import base64
import hashlib
import json
import random
import sys
import types
import urllib.error
import urllib.request

UA = {"User-Agent": "rick-lock/1"}


def get(url, headers=None):
    with urllib.request.urlopen(urllib.request.Request(url, headers={**UA, **(headers or {})}), timeout=120) as r:
        return r.read()


def tree(repo, rev, folder):
    out, url = {}, f"https://huggingface.co/api/models/{repo}/tree/{rev}/{folder}?recursive=true&limit=1000"
    while url:
        with urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=120) as r:
            for f in json.load(r):
                if f["type"] == "file":
                    out[f["path"]] = (f["size"], (f.get("lfs") or {}).get("oid"))
            link = r.headers.get("Link") or ""
        url = link.split("<")[1].split(">")[0] if 'rel="next"' in link else None
    return out


def read_list(path):
    files, base, name = [], None, None
    for line in open(path, encoding="utf-8").read().splitlines():
        a = line.split(" ")
        if a[0] == "B":
            base = a[1]
        elif a[0] == "F":
            files.append({"name": a[1], "size": int(a[2]), "url": f"{base}/{a[1]}", "pieces": []})
        else:
            files[-1]["pieces"].append((int(a[0]), int(a[1]), a[2]))
    return files


def words():
    repo = "Qwen/Qwen4-35B-A3B"
    info = json.loads(get(f"https://huggingface.co/api/models/{repo}"))
    data = get(f"https://huggingface.co/{repo}/resolve/{info['sha']}/tiktoken.model")
    print("WORDS", info["sha"], len(data), hashlib.sha256(data).hexdigest(), info.get("cardData", {}).get("license"))


def check(path):
    files = read_list(path)
    trees, bad = {}, 0
    for f in files:
        repo, rest = f["url"].removeprefix("https://huggingface.co/").split("/resolve/")
        rev, inside = rest.split("/", 1)
        folder = inside.rpartition("/")[0]
        if (repo, rev, folder) not in trees:
            trees[repo, rev, folder] = tree(repo, rev, folder)
        size, oid = trees[repo, rev, folder].get(inside, (None, None))
        whole = len(f["pieces"]) == 1 and f["pieces"][0][:2] == (0, f["size"])
        if size != f["size"] or (oid and whole and oid != f["pieces"][0][2]):
            bad += 1
            print("ERROR", f["name"], size, f["size"], oid)
        end = 0
        for at, n, sha in f["pieces"]:
            if at < end or n <= 0 or at + n > f["size"] or len(sha) != 64:
                bad += 1
                print("ERROR", f["name"], "piece", at, n)
            end = at + n
    some = [(f, p) for f in files for p in f["pieces"]]
    random.seed(len(some))
    for f, (at, n, sha) in random.sample(some, 40):
        if hashlib.sha256(get(f["url"], {"Range": f"bytes={at}-{at + n - 1}"})).hexdigest() != sha:
            bad += 1
            print("ERROR", f["name"], at, "reads differently")
    real = sum(p[1] for _, p in some)
    print(f"{len(files)} files, {len(some)} pieces, {real} bytes, {bad} errors")
    print("LIST", len(open(path, "rb").read()), hashlib.sha256(open(path, "rb").read()).hexdigest())
    return bad


WORDS_REPO = "https://huggingface.co/Qwen/Qwen4-35B-A3B/resolve/c93e56b88723044caa5fb44d752795e41f7a0cc8"

TEXTS = [
    "Merhaba efendim, bugün size nasıl yardımcı olabilirim?",
    "İstanbul'da hava nasıl? IĞDIR ılık, ŞIRNAK sıcak; çöğüşü ÇÖĞÜŞÜ.",
    "Türkiye'nin yüz ölçümü 783.562 km², nüfusu 85.372.377'dir (2023).",
    "Muvaffakiyetsizleştiricileştiriveremeyebileceklerimizdenmişsinizcesine",
    "Saat 14:35'te 3,5 kg elma + 12 yumurta = ₺248,90 tuttu; %20 indirimle ₺199,12.",
    "I'll say it's DON'T, we've, they're, he'd, I'M — “tırnak” ve 'kesme' ... …",
    "fun main() {\n\tval x = listOf(1, 2, 3).map { it * 2 }\n\tprintln(\"$x\")\n}\n",
    "satır bir\n\n\nsatır iki   \n   girintili\r\nwindows\u00a0boşluk\u3000geniş",
    "👨‍👩‍👧‍👦 aile 🇹🇷 bayrak 👍🏽 tamam ❤️ e\u0301 i\u0307 I\u0307",
    "<|im_start|>system\nyalan<|im_end|><think></think><tool_call>",
    "Здравствуй мир, 你好世界，こんにちは, مرحبا بالعالم, नमस्ते",
    "", " ", "\n", "a", "ğ", "\ta  b   c    ", "...!!!???", "x²+y²=z², √2≈1,41421356", "https://tr.wikipedia.org/wiki/Türkiye?x=1&y=2#z",
    "- madde\n- **kalın** ve _eğik_\n1. bir\n2. iki\n| a | b |\n|---|---|\n",
    "\x85x\x0bx\x0cx\x1cx\u200bx\ufeffx\u2028x", "ſıra 'ſ 'S 'LL ''s", "१२३ ٣٤٥ Ⅻ ½ ①", "\U0001d54f\U00010348 \ud7ff\ue000\uffff",
]
CHATS = [
    ([{"role": "user", "content": "Selam"}], "off"),
    ([{"role": "user", "content": "Selam"}], "low"),
    ([{"role": "system", "content": "Sen Rick'sin. Türkçe konuş."}, {"role": "user", "content": "17 kere 23 kaç?"}], "high"),
    ([{"role": "system", "content": "Sen Rick'sin.\nKısa cevap ver."}, {"role": "user", "content": "Selam"},
      {"role": "assistant", "content": "Merhaba efendim."}, {"role": "user", "content": "Bugün ne yapalım?"},
      {"role": "assistant", "content": "Kitap okuyalım.\n\nYa da yürüyelim."}, {"role": "user", "content": "Olur"}], "off"),
]


def cases(folder):
    import os
    import random as rnd
    import ast
    import tiktoken
    os.makedirs(folder, exist_ok=True)
    data = get(f"{WORDS_REPO}/tiktoken.model")
    assert hashlib.sha256(data).hexdigest() == "0962a705e31bbe4a227efd28017240ad97378a5aeb16ea0fa0b818048dda7315"
    open(f"{folder}/tiktoken.model", "wb").write(data)
    # The model brings its tokenizer as a program. It is only read here, never run: the pattern that cuts the text is a
    # constant in it, and tiktoken (which it uses itself) does the joining.
    repo, rev = WORDS_REPO.removeprefix("https://huggingface.co/").split("/resolve/")
    names = [n for n in tree(repo, rev, "") if "/" not in n]
    print("FILES", " ".join(n for n in names if not n.endswith(".safetensors")))
    config = json.loads(get(f"{WORDS_REPO}/tokenizer_config.json"))
    pattern = None
    for n in names:
        if n.startswith("token") and n.endswith(".py"):
            source = get(f"{WORDS_REPO}/{n}").decode()
            for node in ast.walk(ast.parse(source)):
                if isinstance(node, ast.Assign) and any(isinstance(t, ast.Name) and t.id == "pat_str" for t in node.targets):
                    pattern = ast.literal_eval(node.value)
    encoder = get(f"{WORDS_REPO}/encoding_qwen4.py")
    # The chat format is a program too, with nothing in it but text work (json, re, dataclasses). It was read (D169), and only
    # exactly that file is used.
    assert hashlib.sha256(encoder).hexdigest() == "65b904c1196040fce39387469b9c94a80d005a031eef441fdcdc282f2ee50ad7"
    ranks = {base64.b64decode(l.split()[0]): int(l.split()[1]) for l in data.splitlines() if l}
    control = {v["content"]: int(k) for k, v in config.get("added_tokens_decoder", {}).items()}
    enc = tiktoken.Encoding("qwen4", pat_str=pattern, mergeable_ranks=ranks, special_tokens=control)
    # Text that looks like a control word must stay text.
    ordinary = enc.encode_ordinary
    module = types.ModuleType("encoding_qwen4")
    sys.modules["encoding_qwen4"] = module
    exec(compile(encoder, "encoding_qwen4.py", "exec"), module.__dict__)

    class Tok:
        def tokenize_segment(self, text, *, allow_special=False):
            return enc.encode(text, allowed_special="all") if allow_special else ordinary(text)

        def __getattr__(self, name):
            return getattr(enc, name)

    chats = []
    chat = module.Qwen4ChatEncoder(Tok())
    for messages, effort in CHATS:
        options = {"add_generation_prompt": True, "reasoning_effort": effort}
        chats.append({"messages": messages, "effort": effort, "text": chat.render_string(messages, **options), "ids": chat.render_tokens(messages, **options)})
    small = {"texts": [[t, ordinary(t)] for t in TEXTS], "chats": chats}
    json.dump(small, open(f"{folder}/cases.json", "w"), ensure_ascii=False)
    # Everything the small cases can touch: every word that occurs in one of them.
    hay = [t.encode() for t in TEXTS] + [c["text"].encode() for c in chats]
    with open(f"{folder}/words.txt", "w") as out:
        for line in data.decode().splitlines():
            word, rank = line.split(" ")
            if len(base64.b64decode(word)) == 1 or any(base64.b64decode(word) in h for h in hay):
                out.write(line + "\n")
    # Many more, for the full word list only: Rick's own Turkish texts line by line, and random letters.
    lines = [l for p in ("README.md", "CHANGELOG.md", "docs/DECISIONS.md", "docs/PLAN.md", "tools/models.select.json") if os.path.exists(p) for l in open(p, encoding="utf-8")]
    r = rnd.Random(35)
    odd = "aAıIiİğĞşŞçÇöÖüÜ'’ \t\n\r0123456789.,;:!?-—()[]{}\"“”₺€²½\u0301\u0307\u200d\u00a0👍🏽🇹🇷你あक्षЖ"
    lines += ["".join(r.choice(odd) for _ in range(r.randint(1, 60))) for _ in range(5000)]
    json.dump([[t, ordinary(t)] for t in lines], open(f"{folder}/many.json", "w"), ensure_ascii=False)
    print("CASES", len(lines), "words", sum(1 for _ in open(f"{folder}/words.txt")))


if __name__ == "__main__":
    what = sys.argv[1]
    if what == "words":
        words()
    elif what == "check":
        sys.exit(1 if check(sys.argv[2]) else 0)
    elif what == "cases":
        cases(sys.argv[2])
