#!/usr/bin/env python3
"""Makes a mixture-of-experts GGUF smaller by leaving out the experts Turkish use needs least (D167).

    python3 slim.py <in.gguf> <imatrix.gguf> <experts kept a layer> <out.gguf>

llama-imatrix counts how often each expert is chosen and how strongly it answers. Experts lie one after the other in
the file, so the kept ones are copied byte for byte: no weight is changed, only the router loses the rows of the others.
"""
import re, sys
import gguf
import numpy as np


def scores(path, n_expert):
    """layer -> score of each expert: how often it is used times how strongly it answers (as in REAP, without the gate)."""
    r, got = gguf.GGUFReader(path), {}
    t = {x.name: np.array(x.data, dtype=np.float64) for x in r.tensors}
    for name, sums in t.items():
        m = re.fullmatch(r"blk\.(\d+)\.ffn_down_exps\.weight\.in_sum2", name)
        if not m:
            continue
        counts = t[name[: -len("in_sum2")] + "counts"].reshape(-1)
        sums = sums.reshape(n_expert, -1).sum(axis=1)
        if counts.size == 1:
            counts = np.full(n_expert, counts[0])
        got[int(m[1])] = np.sqrt(np.maximum(counts, 0) * np.maximum(sums, 0))
    return got


def main():
    src, imatrix, keep, out = sys.argv[1], sys.argv[2], int(sys.argv[3]), sys.argv[4]
    r = gguf.GGUFReader(src)
    arch = r.fields["general.architecture"].contents()
    n = int(r.fields[f"{arch}.expert_count"].contents())
    assert 0 < keep <= n, (keep, n)
    s = scores(imatrix, n)
    kept, share = {}, []
    for il, v in sorted(s.items()):
        kept[il] = np.sort(np.argsort(-v, kind="stable")[:keep])
        share.append(v[kept[il]].sum() / max(v.sum(), 1e-9))
        print(f"layer {il}: never used {int((v == 0).sum())}, the {keep} kept do {share[-1]:.1%} of the work")
    print(f"all layers: the kept experts do {np.mean(share):.1%} of the work, least {np.min(share):.1%}")
    w = gguf.GGUFWriter(out, arch, use_temp_file=False)
    for f in r.fields.values():
        if f.name.startswith("GGUF.") or f.name in ("general.architecture", "split.no", "split.count", "split.tensors.count"):
            continue
        kind, sub = f.types[0], f.types[-1] if f.types[0] == gguf.GGUFValueType.ARRAY else None
        w.add_key_value(f.name, keep if f.name == f"{arch}.expert_count" else f.contents(), kind, sub_type=sub)
    parts, cut = [], 0
    for t in r.tensors:
        m = re.match(r"blk\.(\d+)\.(ffn_\w+_exps\.|ffn_gate_inp\.weight|ffn_gate_inp\.bias|exp_probs_b)", t.name)
        data = t.data
        if m and int(m[1]) in kept:
            assert data.shape[0] == n, (t.name, data.shape)
            parts.append((t, kept[int(m[1])])); cut += 1
            shape = (keep,) + data.shape[1:]
        else:
            assert "_exps" not in t.name, f"{t.name}: no use measured"
            parts.append((t, None)); shape = data.shape
        w.add_tensor_info(t.name, shape, data.dtype, int(np.prod(shape)) * data.dtype.itemsize, raw_dtype=t.tensor_type)
    w.write_header_to_file(); w.write_kv_data_to_file(); w.write_ti_data_to_file()
    for t, k in parts:
        w.write_tensor_data(t.data if k is None else t.data[k])
    w.close()
    print(f"{cut} tensors cut from {n} to {keep} experts: {out}")


if __name__ == "__main__":
    main()
