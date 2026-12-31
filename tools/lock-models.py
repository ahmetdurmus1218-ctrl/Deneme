#!/usr/bin/env python3
"""Resolve every entry of tools/models.select.json to an exact, verifiable download and write models.lock.json.

For each item the lock records the immutable URL (Hugging Face commit revision, GitHub release asset,
Kiwix master-mirror path), the byte size and the SHA-256. Sources:
  * Hugging Face: /api/models/<repo>?blobs=true  (commit sha + LFS sha256); non-LFS files are hashed locally.
  * GitHub Releases: asset "digest" field; hashed locally when absent.
  * Kiwix ZIM: the official <file>.sha256 published next to each ZIM.
  * Kiwix release binaries: hashed locally (no published checksum).

Usage: python3 tools/lock-models.py [--select tools/models.select.json] [--out models.lock.json] [--keep models.lock.json]
With --keep, items that are already locked stay exactly as they are and only new ids are resolved.
Needs network access to huggingface.co, api.github.com and download.kiwix.org (run it in CI).
"""
import argparse
import datetime as dt
import hashlib
import json
import os
import re
import sys
import urllib.error
import urllib.parse
import urllib.request

UA = {"User-Agent": "jarvis-lock-models/1"}
TOKEN = os.environ.get("GITHUB_TOKEN")
KIWIX_LIST = "https://download.kiwix.org/"
KIWIX_MIRROR = "https://mirror.download.kiwix.org/"


def request(url, method="GET", headers=None):
    req = urllib.request.Request(url, method=method, headers={**UA, **(headers or {})})
    if TOKEN and url.startswith("https://api.github.com/"):
        req.add_header("Authorization", f"Bearer {TOKEN}")
        req.add_header("Accept", "application/vnd.github+json")
    return urllib.request.urlopen(req, timeout=120)


def get_text(url):
    with request(url) as r:
        return r.read().decode("utf-8", "replace")


def get_json(url):
    return json.loads(get_text(url))


def sha256_of_url(url, byte_range=None):
    """SHA-256 and size of the file at url, or of its bytes [start, end) when byte_range is given."""
    h = hashlib.sha256()
    size = 0
    headers = {"Range": f"bytes={byte_range[0]}-{byte_range[1] - 1}"} if byte_range else None
    with request(url, headers=headers) as r:
        if byte_range and r.status != 206:
            raise LookupError(f"{url}: server did not send the requested byte range")
        while True:
            chunk = r.read(1 << 20)
            if not chunk:
                break
            h.update(chunk)
            size += len(chunk)
    return h.hexdigest(), size


def head_no_redirect(url):
    class NoRedirect(urllib.request.HTTPRedirectHandler):
        def redirect_request(self, *a, **k):
            return None

    opener = urllib.request.build_opener(NoRedirect)
    req = urllib.request.Request(url, method="HEAD", headers=dict(UA))
    with opener.open(req, timeout=120) as r:
        return r.status, int(r.headers.get("Content-Length") or 0)


def version_key(v):
    return [int(x) for x in re.findall(r"\d+", v)]


def resolve_hf(src):
    repo = src["repo"]
    # "revision": a pinned commit, for items whose byte range belongs to that exact file
    at = f"/revision/{src['revision']}" if "revision" in src else ""
    info = get_json(f"https://huggingface.co/api/models/{repo}{at}?blobs=true")
    rev = info["sha"]
    siblings = info.get("siblings", [])
    if "fileRegex" in src:
        # e.g. the vision projector of a GGUF repo, whose exact name differs between repos
        rx = re.compile(src["fileRegex"])
        matches = sorted(s["rfilename"] for s in siblings if rx.search(s["rfilename"]))
        if not matches:
            raise LookupError(f"{repo}: no file matches {src['fileRegex']}")
        file = matches[0]
    else:
        file = src["file"]
    sib = next((s for s in siblings if s["rfilename"] == file), None)
    if sib is None:
        raise LookupError(f"{repo}: file {file} not found")
    url = f"https://huggingface.co/{repo}/resolve/{rev}/{urllib.parse.quote(file)}"
    lfs = sib.get("lfs") or {}
    if "byteRange" in src:
        # D79: only bytes [start, end) of the file are the item (the tensors of a PyTorch checkpoint,
        # without its pickled header). Hashed here from exactly those bytes.
        start, end = src["byteRange"]
        sha, size = sha256_of_url(url, (start, end))
        if size != end - start:
            raise LookupError(f"{repo}: range {start}-{end} gave {size} bytes")
        return {"url": url, "fileName": src["saveAs"], "size": size, "sha256": sha, "revision": rev,
                "origin": f"hf:{repo}@{rev}/{file}#bytes={start}-{end - 1}", "offset": start,
                "sourceSha256": lfs.get("sha256")}
    if lfs.get("sha256"):
        sha, size = lfs["sha256"], int(lfs.get("size") or sib.get("size"))
    else:
        sha, size = sha256_of_url(url)
    # "saveAs": a distinct local name when a repo's files share one ("unet/model.onnx", "vae_decoder/model.onnx")
    return {"url": url, "fileName": src.get("saveAs", file.split("/")[-1]), "size": size, "sha256": sha,
            "revision": rev, "origin": f"hf:{repo}@{rev}/{file}"}


def resolve_url(src):
    """A fixed, versioned URL (e.g. Google's MediaPipe models): downloaded once to hash it."""
    url = src["url"]
    sha, size = sha256_of_url(url)
    return {"url": url, "fileName": url.rsplit("/", 1)[-1], "size": size, "sha256": sha,
            "revision": src.get("revision", url), "origin": url}


def release_assets(repo, rel):
    assets, page = [], 1
    while True:
        batch = get_json(f"https://api.github.com/repos/{repo}/releases/{rel['id']}/assets?per_page=100&page={page}")
        assets += batch
        if len(batch) < 100:
            break
        page += 1
    return assets


def github_assets(repo, tag, matches):
    """Returns (release, assets). For tag "latest" picks the newest non-draft release that has a
    matching asset (some projects, e.g. llama.cpp, mark every build as a pre-release)."""
    if tag != "latest":
        rel = get_json(f"https://api.github.com/repos/{repo}/releases/tags/{tag}")
        return rel, release_assets(repo, rel)
    for rel in get_json(f"https://api.github.com/repos/{repo}/releases?per_page=10"):
        if rel.get("draft"):
            continue
        assets = release_assets(repo, rel)
        if any(matches(a["name"]) for a in assets):
            return rel, assets
    raise SystemExit(f"{repo}: no recent release with a matching asset")


def resolve_github(src):
    if "asset" in src:
        matches = lambda name: name == src["asset"]  # noqa: E731
    else:
        rx = re.compile(src["assetRegex"])
        matches = lambda name: bool(rx.search(name))  # noqa: E731
    rel, assets = github_assets(src["repo"], src.get("tag", "latest"), matches)
    match = [a for a in assets if matches(a["name"])]
    if len(match) != 1:
        raise SystemExit(f"{src['repo']}@{rel['tag_name']}: expected 1 asset, found {[a['name'] for a in match]}")
    a = match[0]
    url = a["browser_download_url"]
    digest = a.get("digest") or ""
    if digest.startswith("sha256:"):
        sha, size = digest.split(":", 1)[1], a["size"]
    else:
        sha, size = sha256_of_url(url)
    return {"url": url, "fileName": a["name"], "size": size, "sha256": sha,
            "revision": rel["tag_name"], "origin": f"github:{src['repo']}@{rel['tag_name']}/{a['name']}"}


def kiwix_listing(directory):
    html = get_text(KIWIX_LIST + directory)
    return sorted(set(re.findall(r'href="([^"?/][^"]*)"', html)))


def resolve_kiwix_zim(src):
    # "prefixes" lists alternatives in order of preference (e.g. the picture-less edition first).
    prefixes = src.get("prefixes") or [src["prefix"]]
    listing = kiwix_listing(src["dir"])
    names = []
    for prefix in prefixes:
        names = [n for n in listing if n.startswith(prefix) and n.endswith(".zim")]
        if names:
            break
    if not names:
        raise LookupError(f"no ZIM in {src['dir']} with prefix {' / '.join(prefixes)}")
    name = sorted(names)[-1]
    sha_line = get_text(KIWIX_LIST + src["dir"] + name + ".sha256").split()
    sha = sha_line[0].lower()
    url = KIWIX_MIRROR + src["dir"] + name
    status, size = head_no_redirect(url)
    if status != 200 or size <= 0:
        raise SystemExit(f"mirror did not serve {url} directly (status {status})")
    return {"url": url, "fileName": name, "size": size, "sha256": sha,
            "revision": name.rsplit("_", 1)[-1].removesuffix(".zim"), "origin": f"kiwix:{src['dir']}{name}"}


def resolve_kiwix_release(src):
    rx = re.compile(src["regex"])
    names = [n for n in kiwix_listing(src["dir"]) if rx.search(n)]
    if not names:
        raise SystemExit(f"no release matches {src['regex']}")
    name = max(names, key=lambda n: version_key(rx.search(n).group(1)))
    url = KIWIX_MIRROR + src["dir"] + name
    status, _ = head_no_redirect(url)
    if status != 200:
        raise SystemExit(f"mirror did not serve {url} directly (status {status})")
    sha, size = sha256_of_url(url)
    return {"url": url, "fileName": name, "size": size, "sha256": sha,
            "revision": rx.search(name).group(1), "origin": f"kiwix:{src['dir']}{name}"}


# Fields of a select entry that describe an item without changing what is downloaded.
DESCRIPTIVE = ("title", "about", "minRamGb", "minVramGb")

def resolve_bundle(src):
    """A model that is a folder of many files (D169). Its list lies in the repo and is part of both apps; the item's
    SHA-256 is that of the list, which in turn has the SHA-256 of every piece (tools/chip-list.py checks it)."""
    text = open(src["list"], "rb").read()
    lines = text.decode().splitlines()
    size = sum(int(a[1]) for a in (l.split(" ") for l in lines) if a[0].isdigit())
    base = lines[0].removeprefix("B ")
    rev = base.split("/resolve/")[1].split("/")[0]
    return {"url": base, "fileName": src["saveAs"], "size": size, "sha256": hashlib.sha256(text).hexdigest(),
            "revision": rev, "origin": f"list:{src['list']}"}


RESOLVERS = {"bundle": resolve_bundle, "hf": resolve_hf, "github": resolve_github, "kiwix": resolve_kiwix_zim, "kiwix-release": resolve_kiwix_release, "url": resolve_url}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--select", default="tools/models.select.json")
    ap.add_argument("--out", default="models.lock.json")
    ap.add_argument("--keep", metavar="OLD_LOCK",
                    help="keep every item already locked in OLD_LOCK unchanged and only resolve new ids "
                         "(adding a book must not move the Wikipedia users already downloaded to a new edition)")
    args = ap.parse_args()
    select = json.load(open(args.select, encoding="utf-8"))
    kept = {}
    if args.keep and os.path.exists(args.keep):
        kept = {it["id"]: it for it in json.load(open(args.keep, encoding="utf-8")).get("items", [])}
    items = []
    for entry in select["items"]:
        if entry["id"] in kept:
            # The download (url, size, sha256, revision) stays as locked; only the words shown to the user
            # and the device needs follow the select file, so a description can change without a new download.
            item = dict(kept[entry["id"]])
            for key in DESCRIPTIVE:
                if key in entry:
                    item[key] = entry[key]
                else:
                    item.pop(key, None)
            items.append(item)
            print(f"kept {entry['id']}: {item['fileName']}", file=sys.stderr)
            continue
        src = entry["source"]
        try:
            resolved = RESOLVERS[src["type"]](src)
        except (LookupError, urllib.error.HTTPError) as e:
            if entry.get("optional"):
                print(f"skipped optional {entry['id']}: {e}", file=sys.stderr)
                continue
            raise SystemExit(f"{entry['id']}: {e}")
        item = {k: v for k, v in entry.items() if k not in ("source", "optional")}
        item.update(resolved)
        item["host"] = urllib.parse.urlparse(item["url"]).hostname
        items.append(item)
        print(f"locked {item['id']}: {item['fileName']} {item['size']} B sha256={item['sha256']}", file=sys.stderr)
    lock = {
        "schemaVersion": 1,
        "generatedAt": dt.datetime.now(dt.timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z"),
        "generator": "tools/lock-models.py",
        "items": items,
    }
    with open(args.out, "w", encoding="utf-8") as f:
        json.dump(lock, f, indent=2, ensure_ascii=False)
        f.write("\n")


if __name__ == "__main__":
    main()
