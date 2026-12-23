#!/usr/bin/env python3
"""Every class, method and field that the probe APK borrows from the shrunk app must still be in it (D149).
Usage: python3 -I tools/check-probe-refs.py <app.apk> <androidTest.apk>
Without this a missing one shows up only on the emulator, one at a time."""
import struct
import sys
import zipfile

PLATFORM = ("Landroid/", "Ljava/", "Ljavax/", "Ldalvik/", "Lorg/json/", "Lorg/xml/", "Lorg/w3c/", "Lsun/", "Llibcore/", "Lorg/xmlpull/")


def uleb(d, p):
    r = s = 0
    while True:
        b = d[p]
        p += 1
        r |= (b & 127) << s
        s += 7
        if b < 128:
            return r, p


def read(apk):
    """(class → its supertypes, class → names of its members with their types, used types, used members)"""
    supers, members, types, uses = {}, {}, set(), set()
    z = zipfile.ZipFile(apk)
    for n in z.namelist():
        if not n.endswith(".dex") or "/" in n:
            continue
        d = z.read(n)
        i32 = lambda o: struct.unpack_from("<I", d, o)[0]
        i16 = lambda o: struct.unpack_from("<H", d, o)[0]
        so, to, po, fo, mo, co = i32(0x3C), i32(0x44), i32(0x4C), i32(0x54), i32(0x5C), i32(0x64)

        def text(i):
            _, o = uleb(d, i32(so + 4 * i))
            return d[o:d.index(0, o)].decode("utf-8", "replace")

        ty = [text(i32(to + 4 * i)) for i in range(i32(0x40))]

        def listed(o):
            return [ty[i16(o + 4 + 2 * k)] for k in range(i32(o))] if o else []

        protos = ["(" + "".join(listed(i32(po + 12 * i + 8))) + ")" + ty[i32(po + 12 * i + 4)] for i in range(i32(0x48))]
        fields = [(ty[i16(fo + 8 * i)], text(i32(fo + 8 * i + 4)) + ":" + ty[i16(fo + 8 * i + 2)]) for i in range(i32(0x50))]
        methods = [(ty[i16(mo + 8 * i)], text(i32(mo + 8 * i + 4)) + protos[i16(mo + 8 * i + 2)]) for i in range(i32(0x58))]
        types.update(t.lstrip("[") for t in ty)
        uses.update(fields)
        uses.update(methods)
        for c in range(i32(0x60)):
            b = co + 32 * c
            name = ty[i32(b)]
            up = i32(b + 8)
            supers[name] = ([ty[up]] if up != 0xFFFFFFFF else []) + listed(i32(b + 12))
            own = members.setdefault(name, set())
            p = i32(b + 24)
            if not p:
                continue
            count = []
            for _ in range(4):
                v, p = uleb(d, p)
                count.append(v)
            for part in count[:2]:
                at = 0
                for _ in range(part):
                    v, p = uleb(d, p)
                    _, p = uleb(d, p)
                    at += v
                    own.add(fields[at][1])
            for part in count[2:]:
                at = 0
                for _ in range(part):
                    v, p = uleb(d, p)
                    _, p = uleb(d, p)
                    _, p = uleb(d, p)
                    at += v
                    own.add(methods[at][1])
    return supers, members, types, uses


def main():
    a_supers, a_members, _, _ = read(sys.argv[1])
    t_supers, t_members, t_types, t_uses = read(sys.argv[2])
    supers, members = {**a_supers, **t_supers}, {**a_members, **t_members}

    def there(cls, member, seen=()):
        """True also when a supertype outside the app (the platform) may have it."""
        if cls.startswith(PLATFORM):
            return True
        if cls not in supers:
            return False
        return member in members[cls] or any(there(s, member) for s in supers[cls] if s != "Ljava/lang/Object;")

    lost = {t for t in t_types if t.startswith("L") and not t.startswith(PLATFORM) and t not in supers}
    gone = {(c, m) for c, m in t_uses if c.startswith("L") and c not in lost and not there(c, m)
            and m.split("(")[0] not in ("equals", "hashCode", "toString", "getClass")}
    for t in sorted(lost):
        print("class gone:", t[1:-1].replace("/", "."))
    for c, m in sorted(gone):
        print("member gone:", c[1:-1].replace("/", "."), m)
    if lost or gone:
        raise SystemExit("the shrunk app no longer has what the probes borrow: keep it in androidApp/proguard-rules.pro")
    print(f"OK: the probes find all they borrow ({len(t_uses)} members)")


if __name__ == "__main__":
    main()
