#!/usr/bin/env python3
"""Would a brain made of experts live in a phone's memory (D173)? phone.py <llama-server> <model.gguf> <name> <GB> [<GB> ...]

The file stays on the disk and only what is used comes into memory (mmap), held to so many GB by a control group. What is read from the disk for
each word does not depend on this machine's disk, so a phone's speed can be worked out from it; the speed itself is this machine's."""
import json, os, subprocess, sys, time, urllib.request

PORT = 8097
ASK = ["Merhaba Rick, bugün biraz yorgunum. Akşam için hafif bir yemek önerir misin?",
       "Ev sahibime kira artışının yasal sınırı aştığını anlatan kısa ve nazik bir dilekçe yaz.",
       "Bir işi Ali 6 saatte, Veli 3 saatte bitiriyor. Birlikte kaç saatte bitirirler? Adım adım anlat.",
       "Python ile bir klasördeki fotoğrafları tarihine göre klasörlere ayıran bir betik yaz.",
       "İstanbul'un fethi neden önemliydi? Kısaca anlat.",
       "Yarın sabah 8'de otobüsüm var, evden durağa 25 dakika sürüyor. Kaçta kalkmalıyım, neleri hazırlamalıyım?"]


def call(path, body=None):
    r = urllib.request.Request(f"http://127.0.0.1:{PORT}{path}", body and json.dumps(body).encode(), {"Content-Type": "application/json"})
    return json.load(urllib.request.urlopen(r, timeout=3000))


def read_bytes(pid):
    with open(f"/proc/{pid}/io") as f: return int(next(x for x in f if x.startswith("read_bytes")).split()[1])


def main():
    exe, model, name = sys.argv[1:4]
    for gb in sys.argv[4:]:
        subprocess.run(["sudo", "sh", "-c", "sync; echo 3 > /proc/sys/vm/drop_caches"], check=True)
        args = [exe, "-m", model, "--host", "127.0.0.1", "--port", str(PORT), "-c", "4096", "-np", "1", "--jinja", "--cache-ram", "0", "--no-repack", "--no-warmup", "-fit", "off"]
        log = open("server.log", "w")
        p = subprocess.Popen(["sudo", "systemd-run", "--scope", "-q", "-p", f"MemoryMax={gb}G", "-p", "MemorySwapMax=0", "--uid", str(os.getuid()), "-E", "LD_LIBRARY_PATH=" + os.environ.get("LD_LIBRARY_PATH", "")]
                             + args + os.environ.get("EXAM_ARGS", "").split(), stdout=log, stderr=log)
        end = time.time() + 900
        while True:
            try: call("/health"); break
            except OSError:
                if p.poll() is not None or time.time() > end: print("!! did not start\n" + open("server.log").read()[-3000:]); return
                time.sleep(1)
        pid = subprocess.run(["pgrep", "-nx", "llama-server"], capture_output=True, text=True).stdout.split()[0]
        end, rows = time.time() + 60 * float(os.environ.get("EXAM_MINUTES", "25")), []
        for i, q in enumerate(ASK):
            if time.time() > end: break
            body = {"messages": [{"role": "system", "content": "Sen Rick'sin: Türkçe konuşan kişisel bir asistan."}, {"role": "user", "content": q}], "temperature": 0, "cache_prompt": True,
                    "chat_template_kwargs": {"enable_thinking": False}}
            a = read_bytes(pid); first = call("/v1/chat/completions", body | {"max_tokens": 1}); b = read_bytes(pid)
            d = call("/v1/chat/completions", body | {"max_tokens": 80}); c = read_bytes(pid)
            t, n = d["timings"], max(1, d["usage"]["completion_tokens"])
            rows.append((t["predicted_per_second"], (c - b) / n / 1e6))
            print(f"## {name} {gb} GB, question {i + 1}: {t['predicted_per_second']:.2f} tok/s, {(c - b) / n / 1e6:.0f} MB read for a token; question of {first['usage']['prompt_tokens']} tokens: "
                  f"{first['timings']['prompt_per_second']:.1f} tok/s, {(b - a) / 1e6:.0f} MB\n{d['choices'][0]['message'].get('content', '')[:160]!r}", flush=True)
        warm = rows[1:] or rows
        print("##### PHONE " + json.dumps({"name": name, "gb": gb, "tps": round(sum(x for x, _ in warm) / len(warm), 2), "mb_a_token": round(sum(y for _, y in warm) / len(warm)), "asked": len(rows)}), flush=True)
        subprocess.run(["sudo", "kill", pid]); p.wait(60)


if __name__ == "__main__":
    main()
