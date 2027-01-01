#!/usr/bin/env python3
"""Asks one brain the Turkish exam and prints every answer (D167).

    python3 run.py gguf  <llama-server> <model.gguf> <name> <out.json>
    python3 run.py phone -              <model.litertlm> <name> <out.json>
"""
import json, os, re, subprocess, sys, time, urllib.error, urllib.request

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from questions import ENGLISH, QUESTIONS, SYSTEM, SYSTEM_EN

PORT = 8093
MINUTES = float(os.environ.get("EXAM_MINUTES", "90"))
THINK = os.environ.get("EXAM_THINK") in ("1", "2")
FULL = os.environ.get("EXAM_THINK") == "2"  # every question, with all the thinking a brain wants
# Muse Glimmer always thinks; how much is a word of its own ("low" stands for Rick's "not thinking").
EFFORT = os.environ.get("EXAM_EFFORT", "")
if os.environ.get("EXAM_LANG") == "en":
    QUESTIONS, SYSTEM = ENGLISH, SYSTEM_EN


# Rick's own sampling (0.3), with a fixed seed.


def fold(s):
    if os.environ.get("EXAM_LANG") == "en":
        return s.lower()
    return s.replace("I", "ı").replace("İ", "i").lower().replace("\u0307", "")


def spoken(s):
    s = re.sub(r"<think>.*?</think>", "", s, flags=re.S)
    return s.strip()


def mark(q, said):
    """True / False, or None when a person has to read it."""
    if not q["need"]:
        return None
    t = fold(said).replace("**", "")
    return all(re.search(p, t, re.S) for p in q["need"]) and not any(re.search(p, t, re.S) for p in q["never"])


def strange(said):
    """Letters of other scripts: a sign that the brain leaves Turkish."""
    return sorted(set(re.findall(r"[\u0400-\u04ff\u0600-\u06ff\u0e00-\u0e7f\u3040-\u30ff\u3400-\u9fff\uac00-\ud7af]", said)))


class Server:
    def __init__(self, exe, model):
        self.log = open("server.log", "w")
        args = [exe, "-m", model, "--host", "127.0.0.1", "--port", str(PORT), "-c", os.environ.get("EXAM_CTX", "4096"), "-np", "1", "--jinja", "--cache-ram", "0"]
        self.p = subprocess.Popen(args + os.environ.get("EXAM_ARGS", "").split(), stdout=self.log, stderr=self.log)
        end = time.time() + 1500
        while True:
            try:
                urllib.request.urlopen(f"http://127.0.0.1:{PORT}/health", timeout=5).read()
                return
            except OSError:
                if self.p.poll() is not None or time.time() > end:
                    sys.exit("the server did not start:\n" + open("server.log").read()[-6000:])
                time.sleep(2)

    def ask(self, messages, tokens):
        body = {"messages": messages, "temperature": 0.3, "top_k": 40, "top_p": 0.95, "seed": 7, "max_tokens": tokens + (6000 if FULL else 1500 if THINK else 0), "cache_prompt": True,
                "chat_template_kwargs": {"enable_thinking": THINK}}
        if EFFORT:
            body.update(reasoning_effort=EFFORT, max_tokens=tokens + (3000 if THINK else 900))
            body["chat_template_kwargs"] = {"reasoning_effort": EFFORT}
        r = urllib.request.Request(f"http://127.0.0.1:{PORT}/v1/chat/completions", json.dumps(body).encode(), {"Content-Type": "application/json"})
        d = json.load(urllib.request.urlopen(r, timeout=7200))
        t = d.get("timings", {})
        if EFFORT or FULL:
            c = d["choices"][0]
            print(f"   ({c.get('finish_reason')}, {d['usage']['completion_tokens']} tokens, thought {len(c['message'].get('reasoning_content') or '')} letters, "
                  f"drafted {t.get('draft_n')} kept {t.get('draft_n_accepted')})", flush=True)
        return d["choices"][0]["message"].get("content") or "", t.get("predicted_per_second"), t.get("prompt_per_second")

    def close(self):
        self.p.terminate()


class Phone:
    """The phone's own engine and files, on the runner's processor."""
    def __init__(self, model):
        import litert_lm
        self.m = litert_lm
        os.makedirs("cache", exist_ok=True)
        self.e = litert_lm.Engine(model, backend=litert_lm.Backend.CPU(), max_num_tokens=4096, cache_dir="cache")

    def ask(self, messages, tokens):
        m = self.m
        c = self.e.create_conversation(messages=messages[:-1], sampler_config=m.SamplerConfig(top_k=40, top_p=0.95, temperature=0.3, seed=7),
                                       thinking_config=m.ThinkingConfig(enable_thinking=THINK), max_output_tokens=tokens)
        with c:
            begin = time.time()
            r = c.send_message(messages[-1]["content"])
            text = str(r)
            return text, len(text) / 3.2 / max(0.1, time.time() - begin), None

    def close(self):
        self.e.close()


# Thinking is slow on the runner and Rick uses it for hard questions, so only those are asked with it.
ASKED = [q for q in QUESTIONS if not THINK or FULL or q["group"] in ("mantık", "hesap")]
# "2/3": the second of three machines that share the questions.
part, parts = map(int, os.environ.get("EXAM_PART", "1/1").split("/"))
ASKED = ASKED[part - 1::parts]


def main():
    kind, exe, model, name, out = sys.argv[1:6]
    brain = Phone(model) if kind == "phone" else Server(exe, model)
    end, rows = time.time() + MINUTES * 60, []
    for q in ASKED:
        if time.time() > end:
            print(f"!! time is up, {len(ASKED) - len(rows)} questions not asked", flush=True)
            break
        messages, said, speed, read = [{"role": "system", "content": SYSTEM}], [], None, None
        begin = time.time()
        try:
            for turn in q["turns"]:
                messages.append({"role": "user", "content": turn})
                a, speed, read = brain.ask(messages, q["tokens"])
                said.append(spoken(a))
                messages.append({"role": "assistant", "content": said[-1]})
        except Exception as e:  # noqa: BLE001 - one failed answer is a result too
            said.append(f"!! {type(e).__name__}: {e}")
        ok = mark(q, said[-1])
        rows.append({"id": q["id"], "group": q["group"], "ok": ok, "said": said, "strange": strange(" ".join(said)),
                     "seconds": round(time.time() - begin, 1), "tps": speed, "read": read})
        print(f"## {q['id']} [{'?' if ok is None else 'OK' if ok else 'XX'}] {rows[-1]['seconds']} s {speed and round(speed, 1)} tok/s\n" + "\n--\n".join(said), flush=True)
    brain.close()
    marked = [r for r in rows if r["ok"] is not None]
    groups = {}
    for r in marked:
        g = groups.setdefault(r["group"], [0, 0]); g[0] += bool(r["ok"]); g[1] += 1
    speeds = sorted(r["tps"] for r in rows if r["tps"])
    total = {"name": name, "right": sum(bool(r["ok"]) for r in marked), "of": len(marked), "groups": groups, "strange": sum(bool(r["strange"]) for r in rows),
             "tps": speeds[len(speeds) // 2] if speeds else None, "rows": rows}
    json.dump(total, open(out, "w", encoding="utf-8"), ensure_ascii=False)
    print("##### TOTAL " + json.dumps({k: v for k, v in total.items() if k != "rows"}, ensure_ascii=False), flush=True)


if __name__ == "__main__":
    main()
