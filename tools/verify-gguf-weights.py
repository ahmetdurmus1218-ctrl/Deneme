"""D76: proves a published GGUF holds the same weights as the authors' checkpoint (converted with
tools/safe-pt-to-safetensors.py). Usage: python3 -I tools/verify-gguf-weights.py MODEL.gguf AUTHORS.safetensors
Compare every tensor of a GGUF (F32/F16/Q8_0) with a reference safetensors file (F16/F32).
Own reader, numpy only: nothing from the downloaded file is executed."""
import json, struct, sys
import numpy as np

def read_gguf(path):
    f = open(path, 'rb'); data = f.read(64 << 20); f.close()
    o = 0
    def u(fmt):
        nonlocal o
        v = struct.unpack_from('<' + fmt, data, o); o += struct.calcsize('<' + fmt); return v[0]
    def s():
        nonlocal o
        n = u('Q'); v = data[o:o + n].decode('utf-8', 'replace'); o += n; return v
    sizes = {0: 'B', 1: 'b', 2: 'H', 3: 'h', 4: 'I', 5: 'i', 6: 'f', 7: '?', 10: 'Q', 11: 'q', 12: 'd'}
    def val(t):
        if t == 8: return s()
        if t == 9:
            et = u('I'); n = u('Q'); return [val(et) for _ in range(n)]
        return u(sizes[t])
    assert data[:4] == b'GGUF'; o = 4
    ver = u('I'); nt = u('Q'); nkv = u('Q')
    meta = {}
    for _ in range(nkv):
        k = s(); t = u('I'); meta[k] = val(t)
    align = meta.get('general.alignment', 32)
    infos = []
    for _ in range(nt):
        name = s(); nd = u('I'); dims = [u('Q') for _ in range(nd)]; typ = u('I'); off = u('Q')
        infos.append((name, dims, typ, off))
    base = (o + align - 1) // align * align
    return meta, infos, base

def load_tensor(mm, base, dims, typ, off):
    n = int(np.prod(dims))
    shape = list(reversed(dims))
    if typ == 0: return np.frombuffer(mm, np.float32, n, base + off).reshape(shape)
    if typ == 1: return np.frombuffer(mm, np.float16, n, base + off).astype(np.float32).reshape(shape)
    if typ == 30: # BF16
        raw = np.frombuffer(mm, np.uint16, n, base + off).astype(np.uint32) << 16
        return raw.view(np.float32).reshape(shape)
    if typ == 8:  # Q8_0: blocks of (f16 scale, 32 x int8)
        nb = n // 32
        blk = np.frombuffer(mm, np.dtype([('d', '<f2'), ('q', 'i1', 32)]), nb, base + off)
        return (blk['q'].astype(np.float32) * blk['d'].astype(np.float32)[:, None]).reshape(shape)
    raise ValueError(f'type {typ}')

def read_st(path):
    f = open(path, 'rb'); n = struct.unpack('<Q', f.read(8))[0]; hdr = json.loads(f.read(n)); f.close()
    return hdr, 8 + n

def main(gguf, st):
    meta, infos, base = read_gguf(gguf)
    print('arch', meta.get('general.architecture'), 'tensors', len(infos))
    mm = np.memmap(gguf, np.uint8, 'r')
    hdr, sbase = read_st(st)
    smm = np.memmap(st, np.uint8, 'r')
    ref = {k: v for k, v in hdr.items() if k != '__metadata__'}
    worst = 0.0; missing = []; extra = set(ref)
    for name, dims, typ, off in infos:
        if name not in ref: missing.append(name); continue
        extra.discard(name)
        r = ref[name]; a, b = r['data_offsets']
        dt = {'F16': np.float16, 'F32': np.float32}[r['dtype']]
        R = np.frombuffer(smm, dt, (b - a) // np.dtype(dt).itemsize, sbase + a).astype(np.float32).reshape(r['shape'])
        G = load_tensor(mm, base, dims, typ, off)
        if list(G.shape) != list(R.shape):
            G = G.reshape(R.shape) if G.size == R.size else None
            if G is None: print('SHAPE', name, dims, r['shape']); worst = 9; continue
        rel = float(np.abs(G - R).max() / (np.abs(R).max() + 1e-12))
        worst = max(worst, rel)
        if rel > 0.02: print('DIFF', name, typ, rel)
    print('missing in reference:', missing[:10], len(missing))
    print('reference tensors not in gguf:', sorted(extra)[:10], len(extra))
    print('worst relative error', worst)
    sys.exit(0 if not missing and not extra and worst < 0.02 else 1)

if __name__ == '__main__':
    main(sys.argv[1], sys.argv[2])
