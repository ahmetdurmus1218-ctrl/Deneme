#!/usr/bin/env python3
"""Reads model pages for the research (D167): cards, licences, files, and the expert layout of Rick's own MoE brains."""
import json, os, re, struct, sys, urllib.parse, urllib.request


def get(url, head=None):
    h = {"User-Agent": "rick-ci"}
    if head: h["Range"] = head
    return urllib.request.urlopen(urllib.request.Request(url, headers=h), timeout=120).read()


def card(repo, chars):
    try:
        d = json.loads(get(f"https://huggingface.co/api/models/{repo}?blobs=true"))
        c = d.get("cardData") or {}
        print(f"\n===== {repo} sha={d['sha']} licence={c.get('license')} languages={c.get('language')} base={c.get('base_model')} gated={d.get('gated')} downloads={d.get('downloads')}")
        for s in d["siblings"]:
            if (s.get("size") or 0) > 5_000_000 or s["rfilename"].endswith((".patch", ".txt")):
                print("  ", s["rfilename"], s.get("size"), (s.get("lfs") or {}).get("sha256"))
        print(get(f"https://huggingface.co/{repo}/raw/main/README.md").decode("utf-8", "replace")[:chars])
    except Exception as e:  # noqa: BLE001
        print(f"\n===== {repo}: {e}")


def search(words, **more):
    try:
        url = "https://huggingface.co/api/models?" + urllib.parse.urlencode({"search": words, "limit": 25, "sort": "downloads", **more})
        print(f"\n===== search {words} {more or ''}")
        for m in json.loads(get(url)):
            print("  ", m["id"], m.get("downloads"), m.get("createdAt", "")[:10])
    except Exception as e:  # noqa: BLE001
        print("  ", e)


def layout(url, mb=48):
    """The head of a GGUF: its numbers and the tensors of one expert layer, without downloading the file."""
    b, at = get(url, f"bytes=0-{mb * 1024 * 1024 - 1}"), 8
    fixed = {0: "B", 1: "b", 2: "H", 3: "h", 4: "I", 5: "i", 6: "f", 7: "?", 10: "Q", 11: "q", 12: "d"}

    def num(f):
        nonlocal at
        v = struct.unpack_from("<" + f, b, at)[0]; at += struct.calcsize("<" + f); return v

    def text():
        nonlocal at
        n = num("Q"); v = b[at:at + n]; at += n; return v.decode("utf-8", "replace")

    def value(t):
        if t in fixed: return num(fixed[t])
        if t == 8: return text()
        k, n = num("I"), num("Q")
        v = [value(k) for _ in range(n)]
        return v if n < 9 else f"[{n}]"

    tensors, keys = num("Q"), num("Q")
    print("\n===== layout", url.rsplit("/", 1)[-1], tensors, "tensors")
    for _ in range(keys):
        k, v = text(), value(num("I"))
        if not k.startswith("tokenizer.") and len(str(v)) < 200: print("  ", k, "=", v)
    total, rows = {}, []
    for _ in range(tensors):
        n = text(); dims = [num("Q") for _ in range(num("I"))]; t, off = num("I"), num("Q")
        rows.append((off, n, dims, t))
    rows.sort()
    for (off, n, dims, t), nxt in zip(rows, rows[1:] + [None]):
        size = nxt[0] - off if nxt else 0
        kind = re.sub(r"blk\.\d+\.", "blk.N.", n)
        x = total.setdefault((kind, str(dims), t), [0, 0]); x[0] += 1; x[1] += size
    for (kind, dims, t), (n, size) in sorted(total.items(), key=lambda x: -x[1][1])[:45]:
        print(f"   {size / 1e9:7.3f} GB  {n:3d} x {kind} {dims} type {t}")


def newest(author):
    """What an author put on Hugging Face last."""
    try:
        print(f"\n===== newest of {author}")
        for m in json.loads(get("https://huggingface.co/api/models?" + urllib.parse.urlencode({"author": author, "limit": 30, "sort": "createdAt", "direction": -1}))):
            print("  ", m.get("createdAt", "")[:10], m["id"], m.get("pipeline_tag"), m.get("downloads"))
    except Exception as e:  # noqa: BLE001
        print("  ", e)


def files(repo):
    """Only the sizes: the card was read already, or is not needed."""
    try:
        d = json.loads(get(f"https://huggingface.co/api/models/{repo}?blobs=true"))
        print(f"\n===== files {repo} sha={d['sha']} licence={(d.get('cardData') or {}).get('license')} downloads={d.get('downloads')}")
        for x in d["siblings"]:
            if (x.get("size") or 0) > 5_000_000: print("  ", x["rfilename"], x["size"], (x.get("lfs") or {}).get("sha256"))
    except Exception as e:  # noqa: BLE001
        print(f"\n===== files {repo}: {e}")


def pieces(item, size=8 << 20):
    """A file of Rick's in pieces of 8 MB: the first 8 bytes of each piece's SHA-256, so that the trial app can name a damaged piece (D174)."""
    import base64, hashlib
    i = next(x for x in json.load(open("models.lock.json", encoding="utf-8"))["items"] if x["id"] == item)
    whole, out, got = hashlib.sha256(), b"", 0
    with urllib.request.urlopen(urllib.request.Request(i["url"], headers={"User-Agent": "rick-ci"}), timeout=120) as r:
        while True:
            b = r.read(size)
            while b and len(b) < size and (more := r.read(size - len(b))): b += more
            if not b: break
            whole.update(b); out += hashlib.sha256(b).digest()[:8]; got += len(b)
    assert whole.hexdigest() == i["sha256"] and got == i["size"], "not the file of the lock"
    print("=== PIECES", item, len(out) // 8, i.get("license")); print(base64.b64encode(out).decode()); print("=== END")


pieces("llm-gemma4-26b-a4b-qat")
