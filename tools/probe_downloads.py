#!/usr/bin/env python3
"""Temporary diagnostic: mirror list, parallel Range throughput and status codes, certificate chains."""
import re, ssl, socket, subprocess, threading, time, urllib.request

UA = {"User-Agent": "JarvisKapi/1"}
PATHS = {
    "ifixit": "zim/ifixit/ifixit_tr_all_2026-03.zim",
    "wiki": "zim/wikipedia/wikipedia_tr_all_nopic_2026-09.zim",
}

def get(url, rng=None, timeout=30):
    h = dict(UA)
    if rng: h["Range"] = rng
    return urllib.request.urlopen(urllib.request.Request(url, headers=h), timeout=timeout)

mirrors = {}
for name, p in PATHS.items():
    try:
        meta = get(f"https://download.kiwix.org/{p}.meta4").read().decode()
        urls = re.findall(r'<url[^>]*?(?:location="(\w+)")?[^>]*priority="(\d+)"[^>]*>([^<]+)</url>', meta)
        print(f"== meta4 {name}: {len(urls)} mirrors")
        for loc, prio, u in urls: print("  ", prio, loc, u)
        mirrors[name] = [u for _, _, u in urls]
    except Exception as e:
        print("meta4 failed", name, e)
    # mirrorbrain redirect from the CI runner's location
    try:
        r = urllib.request.urlopen(urllib.request.Request(f"https://download.kiwix.org/{p}", headers=UA, method="HEAD"), timeout=30)
        print("redirect ->", r.geturl())
    except Exception as e:
        print("redirect failed", e)

def bench(url, conns, seconds=20, chunk=16 << 20):
    stats = {"bytes": 0, "codes": {}, "errors": {}}
    lock = threading.Lock()
    nxt = [0]
    end = time.time() + seconds
    def worker():
        while time.time() < end:
            with lock:
                a = nxt[0]; nxt[0] += chunk
            try:
                r = get(url, f"bytes={a}-{a + chunk - 1}", timeout=20)
                with lock: stats["codes"][r.status] = stats["codes"].get(r.status, 0) + 1
                while time.time() < end:
                    b = r.read(1 << 16)
                    if not b: break
                    with lock: stats["bytes"] += len(b)
            except urllib.error.HTTPError as e:
                with lock: stats["codes"][e.code] = stats["codes"].get(e.code, 0) + 1
                time.sleep(1)
            except Exception as e:
                k = type(e).__name__ + ":" + str(e)[:60]
                with lock: stats["errors"][k] = stats["errors"].get(k, 0) + 1
                time.sleep(1)
    ts = [threading.Thread(target=worker) for _ in range(conns)]
    t0 = time.time()
    [t.start() for t in ts]; [t.join() for t in ts]
    dt = time.time() - t0
    print(f"  {conns} conn: {stats['bytes'] / dt / 1e6:6.1f} MB/s  codes={stats['codes']} errors={stats['errors']}", flush=True)

cands = ["https://mirror.download.kiwix.org/" + PATHS["ifixit"]] + [u for u in mirrors.get("ifixit", []) if "mirror.download.kiwix.org" not in u][:6]
for u in cands:
    print("==", u, flush=True)
    for c in (1, 4, 8):
        bench(u, c)

print("== huggingface (whisper encoder)")
hf = "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-small/resolve/8f3c18b358db4d1f2fc1eae49d75cd20989e4309/small-encoder.int8.onnx"
for c in (1, 4):
    bench(hf, c, seconds=10)

print("== certificate chains")
hosts = sorted({re.match(r"https://([^/]+)/", u).group(1) for u in cands})
for h in hosts:
    out = subprocess.run(["bash", "-c", f"echo | openssl s_client -connect {h}:443 -servername {h} -showcerts 2>/dev/null | grep -E '^ *[0-9] s:|^ *i:'"], capture_output=True, text=True).stdout
    print(h); print(out)
