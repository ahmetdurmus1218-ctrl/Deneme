"""numpy reference of yazgi-tts-1, written from reading the published source (the authors' code is never run).

Weights are read with tools/safe-pt-to-safetensors.py's restricted unpickler (fp32, no conversion).
"""
import importlib.util
import math
import os
import sys

import numpy as np

spec = importlib.util.spec_from_file_location("safe_pt", os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "safe-pt-to-safetensors.py"))
safe_pt = importlib.util.module_from_spec(spec)
spec.loader.exec_module(safe_pt)

CHARS = " abcçdefgğhıijklmnoöprsştuüvyzwxqâîû.,;:!?'\"-()"
SEP = 1
FSQ = np.array([8, 8, 8, 4])
BASIS = np.array([1, 8, 64, 512])
OFFSET = np.array([0, 8, 16, 24])
N_FFT, HOP, RATE = 960, 240, 24000


def load(path, pick):
    z, root, obj = safe_pt.load(path)
    out = {}
    for k, t in safe_pt.flatten(obj[pick]):
        a = safe_pt.array(z, root, t)
        out[k] = a.astype(np.float32) if a.dtype != np.float32 else a
    return out


def encode_text(text):
    import unicodedata
    text = unicodedata.normalize("NFC", text).translate(str.maketrans({"I": "ı", "İ": "i", "’": "'", "“": '"', "”": '"', "–": "-", "—": "-"}))
    text = " ".join(text.lower().split())
    return [CHARS.index(c) + 2 for c in text if c in CHARS]


def layernorm(x, w, b, eps=1e-5):
    m = x.mean(-1, keepdims=True)
    v = ((x - m) ** 2).mean(-1, keepdims=True)
    return (x - m) / np.sqrt(v + eps) * w + b


def rope(x, pos):  # x [H, T, d], pos [T]
    half = x.shape[-1] // 2
    freqs = 10000.0 ** (-np.arange(half, dtype=np.float32) / half)
    ang = pos[:, None].astype(np.float32) * freqs
    c, s = np.cos(ang), np.sin(ang)
    a, b = x[..., :half], x[..., half:]
    return np.concatenate([a * c - b * s, a * s + b * c], -1)


def silu(x):
    return x / (1 + np.exp(-x))


def erf(x):
    # Abramowitz & Stegun 7.1.26 (|error| < 1.5e-7)
    s = np.sign(x)
    a = np.abs(x)
    t = 1 / (1 + 0.3275911 * a)
    y = 1 - (((((1.061405429 * t - 1.453152027) * t) + 1.421413741) * t - 0.284496736) * t + 0.254829592) * t * np.exp(-a * a)
    return s * y


def gelu(x):
    return (0.5 * x * (1 + erf(x / math.sqrt(2)))).astype(np.float32)


def softmax(x, axis=-1):
    x = x - x.max(axis, keepdims=True)
    e = np.exp(x)
    return e / e.sum(axis, keepdims=True)


def block(W, p, x, pos, heads, mask=None, cache=None):
    """x [T, C]; mask [T, S] bool (True = attend) over keys (cache + new)."""
    t, c = x.shape
    hd = c // heads
    qkv = layernorm(x, W[p + "n1.weight"], W[p + "n1.bias"]) @ W[p + "qkv.weight"].T
    qkv = qkv.reshape(t, 3, heads, hd).transpose(1, 2, 0, 3)  # [3, H, T, hd]
    q, k, v = qkv[0], qkv[1], qkv[2]
    q, k = rope(q, pos), rope(k, pos)
    if cache is not None:
        if "k" in cache:
            k = np.concatenate([cache["k"], k], 1)
            v = np.concatenate([cache["v"], v], 1)
        cache["k"], cache["v"] = k, v
    s = q @ k.transpose(0, 2, 1) / math.sqrt(hd)
    if mask is not None:
        s = np.where(mask[None], s, -np.inf)
    y = softmax(s) @ v  # [H, T, hd]
    x = x + y.transpose(1, 0, 2).reshape(t, c) @ W[p + "out.weight"].T
    g = layernorm(x, W[p + "n2.weight"], W[p + "n2.bias"]) @ W[p + "up.weight"].T
    gate, val = np.split(g, 2, -1)
    return x + (silu(gate) * val) @ W[p + "down.weight"].T


def stack(W, p, x, pos, heads, layers, mask=None, caches=None):
    for i in range(layers):
        x = block(W, f"{p}blocks.{i}.", x, pos, heads, mask, caches[i] if caches is not None else None)
    return layernorm(x, W[p + "norm.weight"], W[p + "norm.bias"])


def digit_embed(table, codes, level0=0):  # codes [..., L] -> [..., dim]
    n = codes.shape[-1]
    idx = (codes[..., None] // BASIS) % FSQ + OFFSET  # [..., L, 4]
    rows = table[level0:level0 + n]  # [L, 28, dim]
    lvl = np.broadcast_to(np.arange(n)[:, None], idx.shape)
    return rows[lvl, idx].sum((-2, -3))


def linear(W, p, x):
    y = x @ W[p + ".weight"].T
    return y + W[p + ".bias"] if p + ".bias" in W else y


class Model:
    def __init__(self, W):
        self.W = W

    def voice(self, ref, spk):
        W = self.W
        x = digit_embed(W["voice.embed.table"], ref.astype(np.int64))
        pos = np.arange(len(ref))
        x = stack(W, "voice.stack.", x, pos, 4, 2, mask=np.ones((len(ref), len(ref)), bool))
        sc = W["voice.queries"] @ x.T / math.sqrt(x.shape[-1])
        v = linear(W, "voice.proj", softmax(sc) @ x)  # [4, 512]
        return v + linear(W, "spk", spk).reshape(4, 512)

    def prefix(self, ids, voice):
        return np.concatenate([voice, self.W["text.weight"][ids + [SEP]]], 0)

    def talker(self, x, pos0, caches):
        t = len(x)
        pos = np.arange(pos0, pos0 + t)
        past = caches[0]["k"].shape[1] if "k" in caches[0] else 0
        mask = np.arange(past + t)[None, :] <= (past + np.arange(t))[:, None]
        return stack(self.W, "talker.", x, pos, 8, 12, mask=mask, caches=caches)[-1]

    def levels(self, h, first, rng, temp=0.3):
        W = self.W
        caches = [{} for _ in range(4)]

        def step(x, j):
            past = caches[0]["k"].shape[1] if "k" in caches[0] else 0
            return stack(W, "predictor.", x[None], np.array([j]), 4, 4, mask=np.ones((1, past + 1), bool), caches=caches)[-1]

        step(linear(W, "handoff", h), 0)
        codes = [first]
        for j in range(15):
            e = digit_embed(W["pred_embed.table"], np.array([codes[-1]]), level0=j)
            out = step(e, j + 1)
            codes.append(sample(linear(W, f"heads.{j}", out), temp, 0, rng))
        return np.array(codes)

    def generate(self, ids, voice, rng, temp=0.8, top_k=50, pred_temp=0.3, max_frames=None, trace=None):
        W = self.W
        max_frames = max_frames or 40 + 2 * len(ids)
        caches = [{} for _ in range(12)]
        x = np.concatenate([self.prefix(ids, voice), W["bos"][None]], 0)
        h = self.talker(x, 0, caches)
        pos = len(x)
        frames = []
        for _ in range(max_frames):
            logits = linear(W, "first", h)
            if trace is not None:
                trace.append(("first", h.copy(), logits.copy()))
            first = sample(logits, temp, top_k, rng)
            if first == 2048:
                break
            f = self.levels(h, first, rng, pred_temp)
            frames.append(f)
            h = self.talker(digit_embed(W["frame.table"], f)[None], pos, caches)
            pos += 1
        return np.array(frames, np.int64).reshape(-1, 16)


def sample(logits, temp, top_k, rng):
    if temp <= 0:
        return int(logits.argmax())
    l = logits.astype(np.float64) / temp
    if top_k:
        cut = np.sort(l)[-top_k]
        l = np.where(l < cut, -np.inf, l)
    p = np.exp(l - l.max())
    p /= p.sum()
    return int(rng.choice(len(p), p=p))


# ---------------- codec ----------------

def conv1d(x, w, b=None, stride=1, pad=0, groups=1):  # x [C, T], w [O, C/g, K]
    if pad:
        x = np.pad(x, ((0, 0), (pad, pad)))
    o, cg, k = w.shape
    t = (x.shape[1] - k) // stride + 1
    cols = np.stack([x[:, i:i + stride * (t - 1) + 1:stride] for i in range(k)], -1)  # [C, T, K]
    if groups == 1:
        y = np.einsum("ctk,ock->ot", cols, w)
    else:
        assert groups == x.shape[0] == o and cg == 1
        y = np.einsum("ctk,ck->ct", cols, w[:, 0])
    return y + b[:, None] if b is not None else y


def conv_transpose1d(x, w, b, stride, pad):  # x [C, T], w [C, O, K]
    c, t = x.shape
    _, o, k = w.shape
    full = (t - 1) * stride + k
    y = np.zeros((o, full), np.float32)
    contrib = np.einsum("ct,cok->tok", x, w)
    for i in range(t):
        y[:, i * stride:i * stride + k] += contrib[i]
    y = y[:, pad:full - pad]
    return y + b[:, None]


def convnext(W, p, x):  # [C, T]
    y = conv1d(x, W[p + "dw.weight"], W[p + "dw.bias"], pad=3, groups=x.shape[0]).T
    y = layernorm(y, W[p + "norm.weight"], W[p + "norm.bias"])
    y = linear(W, p + "down", gelu(linear(W, p + "up", y)))
    return x + (W[p + "scale"] * y).T


def window_transformer(W, p, x, layers, heads=8, window=64):  # [C, T]
    x = x.T
    t = len(x)
    pos = np.arange(t)
    mask = np.abs(pos[:, None] - pos[None, :]) <= window
    for i in range(layers):
        x = block(W, f"{p}blocks.{i}.", x, pos, heads, mask)
    return layernorm(x, W[p + "norm.weight"], W[p + "norm.bias"]).T


def hann(n):
    return (0.5 - 0.5 * np.cos(2 * np.pi * np.arange(n) / n)).astype(np.float32)


class Codec:
    def __init__(self, W):
        self.W = W

    def dequant(self, codes):  # [16, T] -> [512, T]
        W = self.W
        out = 0
        for i in range(codes.shape[0]):
            d = (codes[i][None, :] // BASIS[:, None]) % FSQ[:, None]
            grid = (d - FSQ[:, None] // 2).astype(np.float32) / (FSQ[:, None] // 2)
            out = out + conv1d(grid, W[f"quantizer.out.{i}.weight"], W[f"quantizer.out.{i}.bias"])
        return out

    def decode(self, codes):
        W = self.W
        z = self.dequant(codes)
        x = conv1d(z, W["decoder.inp.weight"], W["decoder.inp.bias"], pad=1)
        x = window_transformer(W, "decoder.transformer.", x, 4)
        x = conv_transpose1d(x, W["decoder.up.weight"], W["decoder.up.bias"], 8, 4)
        for i in range(8):
            x = convnext(W, f"decoder.convnext.{i}.", x)
        y = linear(W, "decoder.head", layernorm(x.T, W["decoder.norm.weight"], W["decoder.norm.bias"])).T
        mag, phase = y[:481], y[481:]
        spec = np.exp(np.minimum(mag, 12)) * np.exp(1j * phase)
        return istft(spec)

    def encode(self, audio):
        W = self.W
        x = conv1d(stft_features(audio), W["encoder.inp.weight"], W["encoder.inp.bias"])
        for i in range(8):
            x = convnext(W, f"encoder.convnext.{i}.", x)
        for i in range(3):
            x = conv1d(x, W[f"encoder.down.{2 * i}.weight"], W[f"encoder.down.{2 * i}.bias"], stride=2, pad=1)
            x = convnext(W, f"encoder.down.{2 * i + 1}.", x)
        x = window_transformer(W, "encoder.transformer.", x, 6)
        z = conv1d(x, W["encoder.out.weight"], W["encoder.out.bias"])
        codes = []
        res = z
        lv = FSQ.astype(np.float32)[:, None]
        half = (lv - 1) * (1 + 1e-3) / 2
        off = 0.5
        for i in range(16):
            g = conv1d(res, W[f"quantizer.inp.{i}.weight"], W[f"quantizer.inp.{i}.bias"])
            bounded = np.tanh(g + np.arctanh(off / half)) * half - off
            grid = np.round(bounded)
            step = conv1d(grid / (FSQ[:, None] // 2), W[f"quantizer.out.{i}.weight"], W[f"quantizer.out.{i}.bias"])
            res = res - step
            codes.append(((grid.astype(np.int64) + FSQ[:, None] // 2) * BASIS[:, None]).sum(0))
        return np.stack(codes)  # [16, T]


def stft_features(audio):
    pad = (N_FFT - HOP) // 2
    x = np.pad(audio.astype(np.float32), (pad, pad))
    n = (len(x) - N_FFT) // HOP + 1
    frames = np.stack([x[i * HOP:i * HOP + N_FFT] for i in range(n)], 1) * hann(N_FFT)[:, None]
    spec = np.fft.rfft(frames, axis=0)
    mag = np.maximum(np.abs(spec), 1e-7)
    spec = spec * mag ** 0.3 / mag
    return np.concatenate([np.log(mag), spec.real, spec.imag], 0).astype(np.float32)


def istft(spec):  # complex [481, F]
    f = spec.shape[1]
    w = hann(N_FFT)
    fr = np.fft.irfft(spec, N_FFT, axis=0) * w[:, None]
    length = (f - 1) * HOP + N_FFT
    y = np.zeros(length)
    env = np.zeros(length)
    for i in range(f):
        y[i * HOP:i * HOP + N_FFT] += fr[:, i]
        env[i * HOP:i * HOP + N_FFT] += w ** 2
    pad = (N_FFT - HOP) // 2
    return (y / np.maximum(env, 1e-8))[pad:pad + f * HOP].astype(np.float32)


def fade(a, fin=0.01, fout=0.03):
    a = a.copy()
    ni, no = min(int(fin * RATE), len(a) // 2), min(int(fout * RATE), len(a) // 2)
    if ni:
        a[:ni] *= np.linspace(0, 1, ni)
    if no:
        a[-no:] *= np.linspace(1, 0, no)
    return a


def write_wav(path, a, sr=RATE):
    import wave
    pcm = (np.clip(a, -1, 1) * 32767).astype("<i2")
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(sr)
        w.writeframes(pcm.tobytes())
