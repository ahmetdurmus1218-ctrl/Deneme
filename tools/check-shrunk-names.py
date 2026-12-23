#!/usr/bin/env python3
"""Which classes did R8 (D149) take away although something still names them in a text?
Usage: python3 -I tools/check-shrunk-names.py <whole.apk> <shrunk.apk> [known.txt]
The whole app is v1.26.13, the last one published without R8.

R8 follows code, not texts. A class looked up by its name (Class.forName, JNI's FindClass in a C++ library, a
META-INF/services file) can be removed without a word, and the feature breaks on the phone only when it is used.
This lists every class of the whole app that is gone from the shrunk one while its name is still in the shrunk app's
texts or C++ libraries. Names in known.txt were looked at and may be gone; any other name fails."""
import re
import struct
import sys
import zipfile

NAME = re.compile(rb"(?:[a-z][a-z0-9_]*[./]){2,}[A-Za-z][A-Za-z0-9_$]*")


def uleb(d, p):
    r = s = 0
    while True:
        b = d[p]
        p += 1
        r |= (b & 127) << s
        s += 7
        if b < 128:
            return r, p


def dexes(z):
    return [z.read(n) for n in z.namelist() if n.endswith(".dex") and "/" not in n]


def classes(z):
    out = set()
    for d in dexes(z):
        i32 = lambda o: struct.unpack_from("<I", d, o)[0]
        for c in range(i32(0x60)):
            o = i32(i32(0x3C) + 4 * i32(i32(0x44) + 4 * i32(i32(0x64) + 32 * c)))
            _, o = uleb(d, o)
            out.add(d[o:d.index(0, o)].decode("utf-8", "replace")[1:-1].replace("/", "."))
    return out


def named(z):
    """class name → where it is named"""
    out = {}
    for d in dexes(z):
        i32 = lambda o: struct.unpack_from("<I", d, o)[0]
        types = {i32(i32(0x44) + 4 * i) for i in range(i32(0x40))}
        for i in range(i32(0x38)):
            if i in types:
                continue  # the name of a type in the code itself, which R8 does follow
            _, o = uleb(d, i32(i32(0x3C) + 4 * i))
            text = d[o:d.index(0, o)]
            # The whole text is a name; names inside longer texts are Kotlin's and Compose's notes about the source.
            if NAME.fullmatch(text):
                out.setdefault(text.decode().replace("/", "."), "code")
    for n in z.namelist():
        if n.endswith(".so"):
            for m in set(z.read(n).split(b"\0")):
                m = m[1:-1] if m[:1] == b"L" and m[-1:] == b";" else m
                if NAME.fullmatch(m):
                    out.setdefault(m.decode().replace("/", "."), n.split("/")[-1])
        elif n.startswith("META-INF/services/"):
            for m in [n.split("/")[-1].encode()] + NAME.findall(z.read(n)):
                out.setdefault(m.decode().replace("/", "."), n)
    return out


def main():
    whole, shrunk = zipfile.ZipFile(sys.argv[1]), zipfile.ZipFile(sys.argv[2])
    known = {l.split("#")[0].strip() for l in open(sys.argv[3], encoding="utf-8")} if len(sys.argv) > 3 else set()
    before, now = classes(whole), classes(shrunk)
    names = named(shrunk)
    gone = {c: names[c] for c in before - now if c in names}
    print(f"{len(before)} → {len(now)} classes; {len(gone)} gone ones are still named somewhere")
    new = {c: w for c, w in sorted(gone.items()) if c not in known}
    for c, w in new.items():
        print("named but gone:", c, "in", w)
    if new:
        raise SystemExit("look at each: keep it (androidApp/proguard-rules.pro), or write it down as known")


if __name__ == "__main__":
    main()
