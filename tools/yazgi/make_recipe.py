"""Writes voice-graphs/yazgi/yazgi-tts-1.json: the eight built-in voices as talker tokens and the codec's silence frame.

Both are computed once here with the numpy reference (ref.py) from the published, hash-checked files; the device
then needs neither the voice encoder nor the codec's encoder. Voices come from voices/*.npz (numpy, read with
allow_pickle=False), the weights from model.pt / codec.pt through the restricted reader.

Usage: python -I make_recipe.py DOWNLOAD_DIR OUT_JSON
"""
import json
import os
import sys

import numpy as np

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import ref  # noqa: E402

REVISION = "87c89ad84556fb3f1c171f7f88a37ddc0f806b04"
VOICES = ["male-01", "male-02", "male-03", "male-04", "female-01", "female-02", "female-03", "female-04"]


def main():
    d, out = sys.argv[1:3]
    model = ref.Model(ref.load(f"{d}/model.pt", "model"))
    codec = ref.Codec(ref.load(f"{d}/codec.pt", "codec"))
    silence = codec.encode(np.zeros(ref.RATE, np.float32))
    voices = []
    for v in VOICES:
        z = np.load(f"{d}/voices/{v}.npz", allow_pickle=False)
        tokens = model.voice(z["codes"].astype(np.int64), z["spk"].astype(np.float32)).astype(np.float32)
        voices.append({"id": v, "gender": "erkek" if v.startswith("male") else "kadin",
                       "tokens": [float(f"{x:.9g}") for x in tokens.reshape(-1)]})
    recipe = {
        "name": "yazgi-tts-1", "revision": REVISION, "license": "apache-2.0",
        "sample_rate": ref.RATE, "frame_samples": 1920, "chars": ref.CHARS, "sep": ref.SEP,
        "silence": silence[:, silence.shape[1] // 2].tolist(),
        "sampling": {"temperature": 0.8, "top_k": 50, "pred_temperature": 0.3},
        "graphs": {"talker": "yazgi-talker.onnx", "levels": "yazgi-levels.onnx", "decoder": "yazgi-decoder.onnx"},
        "weights": {"model": "tts-yazgi-model", "codec": "tts-yazgi-codec"},
        "voices": voices,
    }
    with open(out, "w", encoding="utf-8") as f:
        json.dump(recipe, f, ensure_ascii=False, separators=(",", ":"))
        f.write("\n")


if __name__ == "__main__":
    main()
