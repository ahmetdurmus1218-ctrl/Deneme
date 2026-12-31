#!/usr/bin/env python3
"""The files of Qwen4 35B for the phone's AI chip (D169): checks bundles/qwen4-35b-chip.txt against Hugging Face.

The list names every file and every piece with its SHA-256; both apps carry it, and nothing outside it is downloaded.
Run in CI (huggingface.co is not reachable everywhere):
  chip-list.py words                 the model's word list: newest commit, size and SHA-256
  chip-list.py check <list>          names and sizes of all files, SHA-256 of whole files, and some pieces read again
  chip-list.py fixture <words> <out> a small part of the word list, enough for the texts of the unit tests
"""
import base64
import hashlib
import json
import random
import sys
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


if __name__ == "__main__":
    what = sys.argv[1]
    if what == "words":
        words()
    elif what == "check":
        sys.exit(1 if check(sys.argv[2]) else 0)
