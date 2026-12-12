"""Builds Rick's three yazgi-tts-1 graphs by hand (no torch, no authors' code).

The weights are not copied into the graphs: every initializer is ONNX external data that points into a byte range
of the published model.pt / codec.pt (zip entries are stored uncompressed). The device downloads only that range
(never the pickle at the start of the file), saved as yazgi-tts-1-model.tensors / yazgi-tts-1-codec.tensors.

Usage: python -I build_onnx.py MODEL_PT CODEC_PT OUT_DIR
Writes yazgi-talker.onnx, yazgi-levels.onnx, yazgi-decoder.onnx and ranges.json.
"""
import importlib.util
import json
import math
import os
import struct
import sys

import numpy as np
import onnx
from onnx import TensorProto, helper as H

spec = importlib.util.spec_from_file_location("safe_pt", os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "safe-pt-to-safetensors.py"))
safe_pt = importlib.util.module_from_spec(spec)
spec.loader.exec_module(safe_pt)

OPSET = 17
F32 = TensorProto.FLOAT
I64 = TensorProto.INT64


class Weights:
    """Tensor name -> (shape, absolute byte offset in the .pt file, byte length)."""

    def __init__(self, path, pick, blob):
        z, root, obj = safe_pt.load(path)
        self.blob = blob
        info = {i.filename: i for i in z.infolist()}
        raw = open(path, "rb")
        self.t = {}
        for k, t in safe_pt.flatten(obj[pick]):
            zi = info[f"{root}data/{t.storage.key}"]
            raw.seek(zi.header_offset)
            hdr = raw.read(30)
            assert hdr[:4] == b"PK\x03\x04" and struct.unpack("<H", hdr[8:10])[0] == 0
            n, e = struct.unpack("<HH", hdr[26:30])
            start = zi.header_offset + 30 + n + e
            numel = math.prod(t.size)
            assert t.offset == 0 and numel == t.storage.numel and t.storage.kind == "FloatStorage"
            assert zi.file_size == numel * 4
            self.t[k] = (tuple(t.size), start, numel * 4)
        self.used = set()

    def range(self):
        lo = min(self.t[k][1] for k in self.used)
        hi = max(self.t[k][1] + self.t[k][2] for k in self.used)
        return lo, hi


class G:
    """Tiny graph builder."""

    def __init__(self, name, weights):
        self.name, self.W = name, weights
        self.nodes, self.inits, self.inputs, self.outputs = [], [], [], []
        self.n = 0
        self.have = set()
        self.base = None  # set before save

    def tmp(self, hint="t"):
        self.n += 1
        return f"{hint}_{self.n}"

    def op(self, kind, ins, n_out=1, **attrs):
        outs = [self.tmp(kind.lower()) for _ in range(n_out)]
        self.nodes.append(H.make_node(kind, ins, outs, **attrs))
        return outs[0] if n_out == 1 else outs

    def const(self, value, dtype=np.float32):
        a = np.asarray(value, dtype=dtype)
        name = self.tmp("c")
        self.inits.append(onnx.numpy_helper.from_array(a, name))
        return name

    def w(self, key):
        """An external initializer from the checkpoint."""
        if key not in self.have:
            shape, start, length = self.W.t[key]
            self.W.used.add(key)
            t = TensorProto()
            t.name = key
            t.data_type = F32
            t.dims.extend(shape)
            t.data_location = TensorProto.EXTERNAL
            self.inits.append(t)
            self.have.add(key)
        return key

    def finish(self, path, lo):
        for t in self.inits:
            if t.data_location == TensorProto.EXTERNAL:
                shape, start, length = self.W.t[t.name]
                del t.external_data[:]
                for k, v in (("location", self.W.blob), ("offset", str(start - lo)), ("length", str(length))):
                    e = t.external_data.add()
                    e.key, e.value = k, v
        g = H.make_graph(self.nodes, self.name, self.inputs, self.outputs, self.inits)
        m = H.make_model(g, opset_imports=[H.make_opsetid("", OPSET)], producer_name="rick-yazgi-port")
        m.ir_version = 8
        onnx.save(m, path)
        onnx.checker.check_model(path)


# ---------------- shared pieces ----------------

def layernorm(g, x, p):
    return g.op("LayerNormalization", [x, g.w(p + ".weight"), g.w(p + ".bias")], axis=-1, epsilon=1e-5)


def linear(g, x, p, bias=True):
    ins = [x, g.w(p + ".weight")] + ([g.w(p + ".bias")] if bias else [])
    return g.op("Gemm", ins, transB=1)


def silu(g, x):
    return g.op("Mul", [x, g.op("Sigmoid", [x])])


def gelu(g, x):
    e = g.op("Erf", [g.op("Mul", [x, g.const(1 / math.sqrt(2))])])
    return g.op("Mul", [g.op("Mul", [x, g.const(0.5)]), g.op("Add", [e, g.const(1.0)])])


def rope_tables(g, positions_f, half):
    """positions [T] float -> cos, sin [T, half]."""
    freqs = g.const(10000.0 ** (-np.arange(half, dtype=np.float32) / half))
    ang = g.op("Mul", [g.op("Unsqueeze", [positions_f, g.const([1], np.int64)]), freqs])
    return g.op("Cos", [ang]), g.op("Sin", [ang])


def rope(g, x, cos, sin, half):  # x [H, T, 2*half]
    a = g.op("Slice", [x, g.const([0], np.int64), g.const([half], np.int64), g.const([2], np.int64)])
    b = g.op("Slice", [x, g.const([half], np.int64), g.const([2 * half], np.int64), g.const([2], np.int64)])
    return g.op("Concat", [g.op("Sub", [g.op("Mul", [a, cos]), g.op("Mul", [b, sin])]),
                           g.op("Add", [g.op("Mul", [a, sin]), g.op("Mul", [b, cos])])], axis=2)


def block(g, p, x, dim, heads, cos, sin, mask_add=None, past_k=None, past_v=None):
    """x [T, dim]. Returns (x, k_all, v_all) with k_all/v_all [H, S, hd] (S = past + T)."""
    hd = dim // heads
    qkv = g.op("Gemm", [layernorm(g, x, p + "n1"), g.w(p + "qkv.weight")], transB=1)
    qkv = g.op("Transpose", [g.op("Reshape", [qkv, g.const([-1, 3, heads, hd], np.int64)])], perm=[1, 2, 0, 3])
    q, k, v = (g.op("Gather", [qkv, g.const(i, np.int64)], axis=0) for i in range(3))
    q, k = rope(g, q, cos, sin, hd // 2), rope(g, k, cos, sin, hd // 2)
    if past_k is not None:
        k = g.op("Concat", [past_k, k], axis=1)
        v = g.op("Concat", [past_v, v], axis=1)
    s = g.op("Mul", [g.op("MatMul", [q, g.op("Transpose", [k], perm=[0, 2, 1])]), g.const(1 / math.sqrt(hd))])
    if mask_add is not None:
        s = g.op("Add", [s, mask_add])
    y = g.op("MatMul", [g.op("Softmax", [s], axis=-1), v])
    y = g.op("Reshape", [g.op("Transpose", [y], perm=[1, 0, 2]), g.const([-1, dim], np.int64)])
    x = g.op("Add", [x, g.op("Gemm", [y, g.w(p + "out.weight")], transB=1)])
    up = g.op("Gemm", [layernorm(g, x, p + "n2"), g.w(p + "up.weight")], transB=1)
    gate, val = g.op("Split", [up], n_out=2, axis=1)
    x = g.op("Add", [x, g.op("Gemm", [g.op("Mul", [silu(g, gate), val]), g.w(p + "down.weight")], transB=1)])
    return x, k, v


def digit_rows(g, codes, levels_first):
    """codes int64 [..., L] with a level index per code (levels_first [L] int64) -> flat row ids [..., L, 4]."""
    c = g.op("Unsqueeze", [codes, g.const([-1], np.int64)])
    d = g.op("Mod", [g.op("Div", [c, g.const([1, 8, 64, 512], np.int64)]), g.const([8, 8, 8, 4], np.int64)])
    d = g.op("Add", [d, g.const([0, 8, 16, 24], np.int64)])
    lv = g.op("Mul", [g.op("Unsqueeze", [levels_first, g.const([-1], np.int64)]), g.const(28, np.int64)])
    return g.op("Add", [d, lv])


def shape_dim(g, x, i):
    return g.op("Gather", [g.op("Shape", [x]), g.const([i], np.int64)])  # [1] int64


# ---------------- talker ----------------

def build_talker(W, out):
    g = G("yazgi_talker", W)
    g.inputs = [H.make_tensor_value_info("voice", F32, ["V", 512]), H.make_tensor_value_info("text", I64, ["L"]),
                H.make_tensor_value_info("start", F32, ["B", 1]), H.make_tensor_value_info("frame", I64, ["F", 16]),
                H.make_tensor_value_info("past_k", F32, [12, 8, "P", 64]), H.make_tensor_value_info("past_v", F32, [12, 8, "P", 64])]
    g.outputs = [H.make_tensor_value_info("logits", F32, [1, 2049]), H.make_tensor_value_info("h", F32, [1, 512]),
                 H.make_tensor_value_info("k", F32, [12, 8, "S", 64]), H.make_tensor_value_info("v", F32, [12, 8, "S", 64])]
    text = g.op("Gather", [g.w("text.weight"), "text"], axis=0)
    bos = g.op("Mul", ["start", g.op("Unsqueeze", [g.w("bos"), g.const([0], np.int64)])])
    table = g.op("Reshape", [g.w("frame.table"), g.const([16 * 28, 512], np.int64)])
    rows = digit_rows(g, "frame", g.const(np.arange(16), np.int64))  # [F, 16, 4]
    fe = g.op("ReduceSum", [g.op("Gather", [table, rows], axis=0), g.const([1, 2], np.int64)], keepdims=0)
    x = g.op("Concat", ["voice", text, bos, fe], axis=0)  # [T, 512]
    t = shape_dim(g, x, 0)
    p = shape_dim(g, "past_k", 2)
    s = g.op("Add", [p, t])
    rel = g.op("Range", [g.const(0, np.int64), g.op("Squeeze", [t]), g.const(1, np.int64)])
    pos = g.op("Add", [rel, p])  # [T]
    cos, sin = rope_tables(g, g.op("Cast", [pos], to=F32), 32)
    keys = g.op("Range", [g.const(0, np.int64), g.op("Squeeze", [s]), g.const(1, np.int64)])
    allowed = g.op("LessOrEqual", [g.op("Unsqueeze", [keys, g.const([0], np.int64)]), g.op("Unsqueeze", [pos, g.const([1], np.int64)])])
    mask = g.op("Where", [allowed, g.const(0.0), g.const(-1e9)])
    ks, vs = [], []
    for i in range(12):
        pk = g.op("Gather", ["past_k", g.const(i, np.int64)], axis=0)
        pv = g.op("Gather", ["past_v", g.const(i, np.int64)], axis=0)
        x, k, v = block(g, f"talker.blocks.{i}.", x, 512, 8, cos, sin, mask, pk, pv)
        ks.append(g.op("Unsqueeze", [k, g.const([0], np.int64)]))
        vs.append(g.op("Unsqueeze", [v, g.const([0], np.int64)]))
    xn = layernorm(g, x, "talker.norm")
    last = g.op("Slice", [xn, g.const([-1], np.int64), g.const([2 ** 62], np.int64), g.const([0], np.int64)])
    g.nodes.append(H.make_node("Identity", [last], ["h"]))
    g.nodes.append(H.make_node("Gemm", [last, g.w("first.weight"), g.w("first.bias")], ["logits"], transB=1))
    g.nodes.append(H.make_node("Concat", ks, ["k"], axis=0))
    g.nodes.append(H.make_node("Concat", vs, ["v"], axis=0))
    return g


# ---------------- predictor, all 15 levels in one call ----------------

def build_levels(W, out):
    """Levels 2-16 of one frame in one call: the predictor steps are unrolled and each code is drawn inside the graph
    by inverse-CDF sampling (softmax at `temperature`, then the first code whose cumulative probability reaches
    u * total). With u uniform in [0, 1) this is the same distribution as the reference's multinomial draw; the
    uniforms come from the app, so a seed gives the same speech on every device."""
    g = G("yazgi_levels", W)
    g.inputs = [H.make_tensor_value_info("h", F32, [1, 512]), H.make_tensor_value_info("first", I64, [1]),
                H.make_tensor_value_info("u", F32, [15]), H.make_tensor_value_info("temperature", F32, [1])]
    g.outputs = [H.make_tensor_value_info("codes", I64, [16])]
    table = g.op("Reshape", [g.w("pred_embed.table"), g.const([15 * 28, 256], np.int64)])
    x = linear(g, "h", "handoff")  # position 0
    pks = [None] * 4
    pvs = [None] * 4
    codes = [g.op("Reshape", ["first", g.const([1], np.int64)])]
    for step in range(16):
        cos, sin = rope_tables(g, g.const([float(step)]), 32)
        for i in range(4):
            x, k, v = block(g, f"predictor.blocks.{i}.", x, 256, 4, cos, sin, None, pks[i], pvs[i])
            pks[i], pvs[i] = k, v
        if step == 0:
            pass  # the talker state only fills the cache
        else:
            j = step - 1
            out_j = layernorm(g, x, "predictor.norm")
            logits = g.op("Gemm", [out_j, g.w(f"heads.{j}.weight"), g.w(f"heads.{j}.bias")], transB=1)  # [1, 2048]
            p = g.op("Softmax", [g.op("Div", [logits, "temperature"])], axis=-1)
            c = g.op("CumSum", [p, g.const(1, np.int64)])
            total = g.op("Slice", [c, g.const([-1], np.int64), g.const([2 ** 62], np.int64), g.const([1], np.int64)])
            uj = g.op("Gather", ["u", g.const([j], np.int64)], axis=0)
            hit = g.op("Cast", [g.op("GreaterOrEqual", [c, g.op("Mul", [uj, total])])], to=TensorProto.INT32)
            code = g.op("Reshape", [g.op("ArgMax", [hit], axis=1, keepdims=0), g.const([1], np.int64)])
            codes.append(code)
        if step < 15:
            # next input: the embedding of the code just chosen (level `step`), table rows of level `step`
            rows = digit_rows(g, g.op("Unsqueeze", [codes[-1], g.const([0], np.int64)]), g.const([step], np.int64))
            x = g.op("ReduceSum", [g.op("Gather", [table, rows], axis=0), g.const([1, 2], np.int64)], keepdims=0)
    g.nodes.append(H.make_node("Concat", codes, ["codes"], axis=0))
    return g


# ---------------- codec decoder ----------------

def build_decoder(W, out):
    g = G("yazgi_decoder", W)
    g.inputs = [H.make_tensor_value_info("codes", I64, [16, "T"])]
    g.outputs = [H.make_tensor_value_info("audio", F32, ["N"])]
    c = g.op("Unsqueeze", ["codes", g.const([1], np.int64)])  # [16, 1, T]
    d = g.op("Mod", [g.op("Div", [c, g.const(np.array([1, 8, 64, 512]).reshape(1, 4, 1), np.int64)]),
                     g.const(np.array([8, 8, 8, 4]).reshape(1, 4, 1), np.int64)])
    half = np.array([4, 4, 4, 2]).reshape(1, 4, 1)
    grid = g.op("Div", [g.op("Cast", [g.op("Sub", [d, g.const(half, np.int64)])], to=F32), g.const(half.astype(np.float32))])
    grid = g.op("Reshape", [grid, g.const([64, -1], np.int64)])
    wq = g.op("Concat", [g.op("Reshape", [g.w(f"quantizer.out.{i}.weight"), g.const([512, 4], np.int64)]) for i in range(16)], axis=1)
    bq = g.op("Sum", [g.w(f"quantizer.out.{i}.bias") for i in range(16)])
    z = g.op("Add", [g.op("MatMul", [wq, grid]), g.op("Unsqueeze", [bq, g.const([1], np.int64)])])  # [512, T]
    x = g.op("Conv", [g.op("Unsqueeze", [z, g.const([0], np.int64)]), g.w("decoder.inp.weight"), g.w("decoder.inp.bias")],
             pads=[1, 1], kernel_shape=[3])
    # windowed transformer at 12.5 Hz
    xt = g.op("Transpose", [g.op("Squeeze", [x, g.const([0], np.int64)])], perm=[1, 0])  # [T, 512]
    t = g.op("Squeeze", [shape_dim(g, xt, 0)])
    pos = g.op("Range", [g.const(0, np.int64), t, g.const(1, np.int64)])
    cos, sin = rope_tables(g, g.op("Cast", [pos], to=F32), 32)
    dist = g.op("Abs", [g.op("Sub", [g.op("Unsqueeze", [pos, g.const([1], np.int64)]), g.op("Unsqueeze", [pos, g.const([0], np.int64)])])])
    mask = g.op("Where", [g.op("LessOrEqual", [dist, g.const(64, np.int64)]), g.const(0.0), g.const(-1e9)])
    for i in range(4):
        xt, _, _ = block(g, f"decoder.transformer.blocks.{i}.", xt, 512, 8, cos, sin, mask)
    xt = layernorm(g, xt, "decoder.transformer.norm")
    x = g.op("Unsqueeze", [g.op("Transpose", [xt], perm=[1, 0]), g.const([0], np.int64)])  # [1, 512, T]
    x = g.op("ConvTranspose", [x, g.w("decoder.up.weight"), g.w("decoder.up.bias")], strides=[8], pads=[4, 4], kernel_shape=[16])
    for i in range(8):
        p = f"decoder.convnext.{i}."
        y = g.op("Conv", [x, g.w(p + "dw.weight"), g.w(p + "dw.bias")], pads=[3, 3], kernel_shape=[7], group=384)
        y = g.op("Transpose", [g.op("Squeeze", [y, g.const([0], np.int64)])], perm=[1, 0])  # [L, 384]
        y = linear(g, gelu(g, linear(g, layernorm(g, y, p + "norm"), p + "up")), p + "down")
        y = g.op("Mul", [y, g.w(p + "scale")])
        x = g.op("Add", [x, g.op("Unsqueeze", [g.op("Transpose", [y], perm=[1, 0]), g.const([0], np.int64)])])
    y = g.op("Transpose", [g.op("Squeeze", [x, g.const([0], np.int64)])], perm=[1, 0])
    y = linear(g, layernorm(g, y, "decoder.norm"), "decoder.head")  # [L, 962]
    mag, phase = g.op("Split", [y], n_out=2, axis=1)
    e = g.op("Exp", [g.op("Min", [mag, g.const(12.0)])])
    re = g.op("Transpose", [g.op("Mul", [e, g.op("Cos", [phase])])], perm=[1, 0])  # [481, L]
    im = g.op("Transpose", [g.op("Mul", [e, g.op("Sin", [phase])])], perm=[1, 0])
    # inverse real FFT as two matrix products; the bases are computed in the graph (folded once at load)
    n = g.op("Cast", [g.op("Range", [g.const(0, np.int64), g.const(960, np.int64), g.const(1, np.int64)])], to=F32)
    k = g.op("Cast", [g.op("Range", [g.const(0, np.int64), g.const(481, np.int64), g.const(1, np.int64)])], to=F32)
    kn = g.op("Mod", [g.op("Mul", [g.op("Unsqueeze", [n, g.const([1], np.int64)]), g.op("Unsqueeze", [k, g.const([0], np.int64)])]),
                      g.const(960.0)], fmod=1)
    ang = g.op("Mul", [kn, g.const(2 * math.pi / 960)])
    wk = np.full(481, 2.0, np.float32)
    wk[0] = wk[480] = 1.0
    wk = g.const(wk / 960)
    cb = g.op("Mul", [g.op("Cos", [ang]), wk])
    sb = g.op("Mul", [g.op("Sin", [ang]), wk])
    window = g.op("Sub", [g.const(0.5), g.op("Mul", [g.const(0.5), g.op("Cos", [g.op("Mul", [n, g.const(2 * math.pi / 960)])])])])
    frames = g.op("Sub", [g.op("MatMul", [cb, re]), g.op("MatMul", [sb, im])])  # [960, L]
    frames = g.op("Mul", [frames, g.op("Unsqueeze", [window, g.const([1], np.int64)])])
    eye = g.op("Reshape", [g.op("EyeLike", [g.op("ConstantOfShape", [g.const([960, 960], np.int64)], value=H.make_tensor("z", F32, [1], [0.0]))]),
                           g.const([960, 1, 960], np.int64)])
    ola = g.op("ConvTranspose", [g.op("Unsqueeze", [frames, g.const([0], np.int64)]), eye], strides=[240], kernel_shape=[960])
    nl = shape_dim(g, frames, 1)
    ones = g.op("ConstantOfShape", [g.op("Concat", [g.const([1, 1], np.int64), nl], axis=0)], value=H.make_tensor("o", F32, [1], [1.0]))
    w2 = g.op("Reshape", [g.op("Mul", [window, window]), g.const([1, 1, 960], np.int64)])
    env = g.op("ConvTranspose", [ones, w2], strides=[240], kernel_shape=[960])
    yy = g.op("Div", [ola, g.op("Max", [env, g.const(1e-8)])])
    yy = g.op("Reshape", [yy, g.const([-1], np.int64)])
    end = g.op("Add", [g.op("Mul", [nl, g.const([240], np.int64)]), g.const([360], np.int64)])
    g.nodes.append(H.make_node("Slice", [yy, g.const([360], np.int64), end, g.const([0], np.int64)], ["audio"]))
    return g


def main():
    model_pt, codec_pt, out = sys.argv[1:4]
    mw = Weights(model_pt, "model", "yazgi-tts-1-model.tensors")
    cw = Weights(codec_pt, "codec", "yazgi-tts-1-codec.tensors")
    graphs = [(build_talker(mw, out), "yazgi-talker.onnx", mw), (build_levels(mw, out), "yazgi-levels.onnx", mw),
              (build_decoder(cw, out), "yazgi-decoder.onnx", cw)]
    ranges = {}
    for w, key in ((mw, "model"), (cw, "codec")):
        lo, hi = w.range()
        ranges[key] = {"blob": w.blob, "start": lo, "end": hi}
        src = open(model_pt if w is mw else codec_pt, "rb")
        src.seek(lo)
        open(f"{out}/{w.blob}", "wb").write(src.read(hi - lo))
    for g, name, w in graphs:
        lo = ranges["model" if w is mw else "codec"]["start"]
        g.finish(f"{out}/{name}", lo)
    json.dump(ranges, open(f"{out}/ranges.json", "w"), indent=1)
    print(json.dumps(ranges))


if __name__ == "__main__":
    main()
