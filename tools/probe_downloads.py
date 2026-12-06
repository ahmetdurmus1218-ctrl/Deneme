#!/usr/bin/env python3
"""Temporary diagnostic: which Kiwix mirrors carry each locked ZIM, and the SPKI pins of their chains."""
import base64, hashlib, json, re, subprocess, urllib.request

UA = {"User-Agent": "JarvisKapi/1"}
lock = json.load(open("models.lock.json"))
zims = [i for i in lock["items"] if i["kind"] == "zim" or "kiwix" in i["url"]]
hosts = set()
for it in zims:
    path = it["url"].split("mirror.download.kiwix.org/", 1)[1]
    try:
        meta = urllib.request.urlopen(urllib.request.Request(f"https://download.kiwix.org/{path}.meta4", headers=UA), timeout=30).read().decode()
        urls = re.findall(r"<url [^>]*>(https://[^<]+)</url>", meta)
    except Exception as e:
        urls = []; print("meta4 failed", path, e)
    print("==", it["id"], path)
    for u in urls:
        print("   ", u)
        hosts.add(re.match(r"https://([^/]+)/", u).group(1))
hosts |= {"dumps.wikimedia.org", "ftpmirror.your.org"}

def spki(pem):
    der = subprocess.run(["openssl", "x509", "-pubkey", "-noout"], input=pem, capture_output=True, text=True).stdout
    key = subprocess.run(["openssl", "pkey", "-pubin", "-outform", "der"], input=der.encode(), capture_output=True).stdout
    return base64.b64encode(hashlib.sha256(key).digest()).decode()

print("== chains with SPKI pins")
for h in sorted(hosts):
    out = subprocess.run(["bash", "-c", f"echo | openssl s_client -connect {h}:443 -servername {h} -showcerts 2>/dev/null"], capture_output=True, text=True).stdout
    pems = re.findall(r"-----BEGIN CERTIFICATE-----.+?-----END CERTIFICATE-----\n", out, re.S)
    print(h)
    for p in pems:
        subj = subprocess.run(["openssl", "x509", "-noout", "-subject", "-issuer"], input=p, capture_output=True, text=True).stdout.replace("\n", " | ")
        print("   ", spki(p), subj)
# The roots themselves (trust anchors are not always sent): from the runner's trust store.
print("== roots in the trust store")
for name in ["ISRG_Root_X1", "ISRG_Root_X2", "ISRG_Root_YE", "ISRG_Root_YR"]:
    try:
        p = open(f"/etc/ssl/certs/{name}.pem").read()
        print("   ", name, spki(p))
    except Exception as e:
        print("   ", name, "missing", e)
for u in ["https://letsencrypt.org/certs/gen-y/root-ye.pem", "https://letsencrypt.org/certs/gen-y/root-yr.pem",
          "https://letsencrypt.org/certs/gen-y/int-ye1.pem", "https://letsencrypt.org/certs/gen-y/int-ye2.pem", "https://letsencrypt.org/certs/gen-y/int-ye3.pem",
          "https://letsencrypt.org/certs/gen-y/int-yr1.pem", "https://letsencrypt.org/certs/gen-y/int-yr2.pem", "https://letsencrypt.org/certs/gen-y/int-yr3.pem"]:
    try:
        p = urllib.request.urlopen(u, timeout=30).read().decode()
        print("   ", u.rsplit("/", 1)[1], spki(p))
    except Exception as e:
        print("   ", u, "failed", e)
