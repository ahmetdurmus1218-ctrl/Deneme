#!/usr/bin/env python3
"""Writes a repair file with some pieces of the 26B (D174): repair.py <out> <piece or from-to> ...   Only those bytes are downloaded, and each
piece is checked against assets/pieces.bin. The same layout as Pieces.java reads."""
import hashlib, json, os, sys, time, urllib.request

here = os.path.dirname(os.path.abspath(__file__))
SIZE = 8 << 20


def main():
    out, *what = sys.argv[1:]
    table = open(os.path.join(here, "assets", "pieces.bin"), "rb").read()
    i = next(x for x in json.load(open(os.path.join(here, "..", "models.lock.json"), encoding="utf-8"))["items"] if x["id"] == "llm-gemma4-26b-a4b-qat")
    pieces = sorted({p for w in what for p in range(int(w.split("-")[0]), int(w.split("-")[-1]) + 1)})
    assert pieces and 0 <= pieces[0] and pieces[-1] < len(table) // 8, "no such piece"
    with open(out, "wb") as o:
        o.write(b"RICK-ONARMA-1\n")
        for p in pieces:
            end = min(i["size"], (p + 1) * SIZE) - 1
            for n in range(6):
                try:
                    q = urllib.request.Request(i["url"], headers={"User-Agent": "rick-ci", "Range": f"bytes={p * SIZE}-{end}"})
                    b = urllib.request.urlopen(q, timeout=120).read()
                    if hashlib.sha256(b).digest()[:8] == table[p * 8:p * 8 + 8]: break
                    print("piece", p, "came wrong", len(b), flush=True)
                except OSError as e:
                    print("again:", e, flush=True)
                time.sleep(5 * (n + 1))
            else:
                sys.exit(f"piece {p} could not be had")
            o.write(p.to_bytes(4, "big") + b)
    print(len(pieces), "pieces,", os.path.getsize(out), "bytes")


if __name__ == "__main__":
    main()
