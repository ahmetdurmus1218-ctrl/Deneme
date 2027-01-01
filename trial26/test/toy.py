#!/usr/bin/env python3
"""A small stand-in for the emulator (D174): the 26B's own file with its first layers only (six: the sixth is the first that sees the whole chat) and a few of its experts. It
writes nonsense, but it is opened, chosen from and run exactly like the whole one. toy.py <26b.gguf> <out.gguf> [layers] [experts]"""
import re, sys
import gguf
import numpy as np

src, out = sys.argv[1:3]
layers, keep = (int(x) for x in (sys.argv[3:5] or ("6", "8")))
r = gguf.GGUFReader(src)
arch = r.fields["general.architecture"].contents()
many = int(r.fields[f"{arch}.block_count"].contents())
w = gguf.GGUFWriter(out, arch, use_temp_file=False)
for f in r.fields.values():
    if f.name.startswith("GGUF.") or f.name == "general.architecture": continue
    v, kind, sub = f.contents(), f.types[0], f.types[-1] if f.types[0] == gguf.GGUFValueType.ARRAY else None
    if f.name == f"{arch}.block_count": v = layers
    elif f.name == f"{arch}.expert_count": v = keep
    elif f.name.startswith(arch) and isinstance(v, list) and len(v) == many: v = v[:layers]
    w.add_key_value(f.name, v, kind, sub_type=sub)
parts = []
for t in r.tensors:
    m = re.match(r"blk\.(\d+)\.", t.name)
    if m and int(m[1]) >= layers: continue
    d = t.data
    if re.search(r"_exps\.|ffn_gate_inp\.", t.name) and d.shape[0] == 128: d = d[:keep]
    parts.append(d)
    w.add_tensor_info(t.name, d.shape, d.dtype, int(np.prod(d.shape)) * d.dtype.itemsize, raw_dtype=t.tensor_type)
w.write_header_to_file(); w.write_kv_data_to_file(); w.write_ti_data_to_file()
for d in parts: w.write_tensor_data(d)
w.close()
print(len(parts), "tensors:", out)
