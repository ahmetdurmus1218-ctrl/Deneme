#!/usr/bin/env python3
"""The real 26B with the phone's own program, in as little memory as a phone has: brain.py <brain26> <26b.gguf> <GB>
Checks that the chat is wrapped as the brain's own template does, that the answers are right, and runs the measurement."""
import os, re, subprocess, sys

exe, model, gb = sys.argv[1:4]
import gguf, jinja2

said = gguf.GGUFReader(model).fields["tokenizer.chat_template"].contents()
env = jinja2.Environment(trim_blocks=True, lstrip_blocks=True, extensions=["jinja2.ext.loopcontrols"])
env.globals["raise_exception"] = lambda m: sys.exit(m)
source = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "native", "brain.cpp"), encoding="utf-8").read()
SYSTEM = re.search(r'SYSTEM = "([^"]+)"', source)[1]
for think in (False, True):
    want = env.from_string(said).render(messages=[{"role": "system", "content": SYSTEM}, {"role": "user", "content": "Soru"}], bos_token="", add_generation_prompt=True, enable_thinking=think)
    mine = "<|turn>system\n" + ("<|think|>\n" if think else "") + SYSTEM + "<turn|>\n<|turn>user\nSoru<turn|>\n<|turn>model\n" + ("" if think else "<|channel>thought\n<channel|>")
    assert want == mine, f"the template says {want!r}, the program {mine!r}"
print("the chat is wrapped as the brain wants it", flush=True)

subprocess.run(["sudo", "sh", "-c", "sync; echo 3 > /proc/sys/vm/drop_caches"], check=True)
p = subprocess.Popen(["sudo", "systemd-run", "--scope", "-q", "-p", f"MemoryMax={gb}G", "-p", "MemorySwapMax=0", "--uid", str(os.getuid()), exe, model],
                     stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True, bufsize=1)


def until(*ends):
    parts, end = {}, None
    for l in p.stdout:
        k, _, r = l.rstrip("\n").partition("|")
        if k in ("parca", "dusunce"): parts[k] = parts.get(k, "") + r
        else: print("  ", l.rstrip("\n")[:330], flush=True)
        if k in ends: return parts, r
    sys.exit(f"the program left: {p.wait()}")


def say(s, *ends):
    p.stdin.write(s + "\n"); p.stdin.flush()
    return until(*ends)


def ask(q, *need, tokens=300):
    parts, r = say(f"sor {tokens} {q}", "son")
    print(f"? {q}\n= {parts.get('parca')}\n", flush=True)
    assert r.startswith("tamam|"), r
    for n in need: assert n in parts["parca"].lower(), f"'{n}' is not in the answer"
    return parts


until("hazir")
say("ayar 8 4 1", "ayarlandi"); say("yeni 0", "yenilendi")
a = ask("Türkiye'nin başkenti neresi? Tek cümle yaz.", "ankara")
assert "dusunce" not in a or not a["dusunce"].strip(), a
ask("Peki oradan İstanbul'a trenle mi otobüsle mi gitmek daha rahat?\\nİki cümle yaz.", "tren")
say("ayar 6 4 1", "ayarlandi"); say("yeni 1", "yenilendi")
a = ask("3 kilo elma 135 lira. 5 kilosu kaç lira?", "225", tokens=900)
assert len(a.get("dusunce", "")) > 40, "it was asked to think"
p.stdin.write("sor 600 Uzun bir masal anlat.\n"); p.stdin.flush()
import time; time.sleep(25)
parts, r = say("dur", "son")
assert int(r.split("|")[1]) < 500, "it did not stop"
say("yeni 0", "yenilendi")
p.stdin.write("olcum\n"); p.stdin.flush()
told = {8: [], 6: []}
for l in p.stdout:
    print("  ", l.rstrip("\n")[:330], flush=True)
    for n in told:
        if l.startswith(f"olcu|{n} uzman, "): told[n].append(l.rstrip("\n").split("|")[-1])
    if l.startswith("bitti|"): break
assert l.startswith("bitti|OK"), l
assert len(told[8]) == len(told[6]) == 4 and told[8] != told[6], "with fewer experts at least one answer must differ"
p.stdin.write("cik\n"); p.stdin.flush(); p.wait(30)
print("the 26B answers, thinks, stops and is measured")
