#!/usr/bin/env python3
"""Repacks a three-valued GGUF from Prism's own packing (PTQ1_0, type 143: 128 weights in 28 bytes) to the one stock llama.cpp reads
(Q2_0, type 42: 64 weights in 18 bytes). Every weight keeps its value: -1, 0 or +1 times the same scale. repack.py <in> <out>"""
import struct, sys
import numpy as np

OLD, NEW = 143, 42
FIXED = {0: 1, 1: 1, 2: 2, 3: 2, 4: 4, 5: 4, 6: 4, 7: 1, 10: 8, 11: 8, 12: 8}


def blocks(raw):
    """n x 28 bytes -> n x 36 bytes"""
    b = np.frombuffer(raw, np.uint8).reshape(-1, 28)
    qs, qh, d = b[:, :24], b[:, 24:26], b[:, 26:28]
    out = []

    def digits(part, count):  # digit n of every byte of the part, in the order the weights have
        for n in range(count):
            q = part * np.uint8((1, 3, 9, 27, 81)[n])
            out.append(((q.astype(np.uint16) * 3) >> 8).astype(np.uint8))
    digits(qs[:, :16], 5); digits(qs[:, 16:24], 5); digits(qh, 4)
    t = np.concatenate(out, 1).reshape(-1, 2, 16, 4)  # 0, 1, 2 = -1, 0, +1, as Q2_0 writes them
    packed = t[..., 0] | t[..., 1] << 2 | t[..., 2] << 4 | t[..., 3] << 6
    half = np.empty((len(b), 2, 18), np.uint8)
    half[:, :, SCALE] = d[:, None, :]; half[:, :, BITS] = packed
    return half.tobytes()


SCALE, BITS = slice(0, 2), slice(2, 18)


def main(src, dst):
    f = open(src, "rb"); head = bytearray()

    def read(n):
        v = f.read(n); head.extend(v); return v
    num = lambda c: struct.unpack("<" + c, read(struct.calcsize("<" + c)))[0]  # noqa: E731

    def value(t):
        if t in FIXED: return int.from_bytes(read(FIXED[t]), "little")
        if t == 8: return read(num("Q"))
        k, n = num("I"), num("Q")
        if k in FIXED: read(FIXED[k] * n)
        else:
            for _ in range(n): value(k)

    assert read(4) == b"GGUF"; num("I"); count, keys = num("Q"), num("Q"); align = 32
    for _ in range(keys):
        k = read(num("Q")); v = value(num("I"))
        if k == b"general.alignment": align = v
    infos = []
    for _ in range(count):
        name = read(num("Q")); dims = [num("Q") for _ in range(num("I"))]
        at = len(head); infos.append([name, dims, num("I"), num("Q"), at])
    pad = lambda n: (n + align - 1) // align * align  # noqa: E731
    data = pad(len(head)); f.seek(0, 2); end = f.tell() - data
    order = sorted(infos, key=lambda i: i[3]); size = {}
    for i, nxt in zip(order, order[1:] + [None]): size[i[0]] = (nxt[3] if nxt else end) - i[3]
    off, changed = 0, 0
    for i in order:
        n = size[i[0]]
        if i[2] == OLD:
            w = int(np.prod(i[1])); assert i[1][0] % 128 == 0, i; size[i[0]] = w // 128 * 28; n = w // 128 * 36; changed += 1
        struct.pack_into("<IQ", head, i[4], NEW if i[2] == OLD else i[2], off); off += pad(n)
    with open(dst, "wb") as o:
        o.write(head); o.write(bytes(pad(len(head)) - len(head)))
        for i in order:
            f.seek(data + i[3]); left, wrote = size[i[0]], 0
            while left:
                b = f.read(min(left, 28 << 20 if i[2] == OLD else 32 << 20)); left -= len(b)
                b = blocks(b) if i[2] == OLD else b; o.write(b); wrote += len(b)
            o.write(bytes(pad(wrote) - wrote))
    print(f"{changed} of {count} tensors repacked", file=sys.stderr)


if __name__ == "__main__":
    main(*sys.argv[1:3])
