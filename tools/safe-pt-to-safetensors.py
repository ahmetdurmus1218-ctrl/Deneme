"""Safe reader for PyTorch zip checkpoints (.pt) without torch and without running pickled code.

Only a fixed set of globals is accepted (OrderedDict, tensor rebuild, storage types). Anything
else raises, so a checkpoint that tries to call os.system or similar is refused, not executed.
Tensors are read from the zip with numpy and written to a .safetensors file.

Usage: python3 -I safe_pt.py IN.pt OUT.safetensors [--prefix KEY_PREFIX_TO_STRIP] [--pick TOP_KEY] [--list]
"""
import collections
import io
import json
import pickle
import struct
import sys
import zipfile

import numpy as np

DTYPES = {
    "FloatStorage": ("F32", np.float32), "HalfStorage": ("F16", np.float16),
    "BFloat16Storage": ("BF16", np.uint16), "DoubleStorage": ("F64", np.float64),
    "LongStorage": ("I64", np.int64), "IntStorage": ("I32", np.int32),
    "ShortStorage": ("I16", np.int16), "CharStorage": ("I8", np.int8),
    "ByteStorage": ("U8", np.uint8), "BoolStorage": ("BOOL", np.bool_),
}


class Storage:
    def __init__(self, kind, key, numel):
        self.kind, self.key, self.numel = kind, key, numel


class Tensor:
    def __init__(self, storage, offset, size, stride):
        self.storage, self.offset, self.size, self.stride = storage, offset, tuple(size), tuple(stride)


def rebuild_tensor_v2(storage, offset, size, stride, *rest):
    return Tensor(storage, offset, size, stride)


def rebuild_parameter(data, *rest):
    return data


class StorageType:
    def __init__(self, name):
        self.name = name


ALLOWED = {
    ("collections", "OrderedDict"): collections.OrderedDict,
    ("torch._utils", "_rebuild_tensor_v2"): rebuild_tensor_v2,
    ("torch._utils", "_rebuild_parameter"): rebuild_parameter,
}
for _n in DTYPES:
    ALLOWED[("torch", _n)] = StorageType(_n)


class SafeUnpickler(pickle.Unpickler):
    def find_class(self, module, name):
        if (module, name) in ALLOWED:
            return ALLOWED[(module, name)]
        raise pickle.UnpicklingError(f"refused global {module}.{name}")

    def persistent_load(self, pid):
        if not (isinstance(pid, tuple) and pid[0] == "storage" and isinstance(pid[1], StorageType)):
            raise pickle.UnpicklingError(f"refused persistent id {pid!r}")
        return Storage(pid[1].name, str(pid[2]), int(pid[4]))


def load(path):
    z = zipfile.ZipFile(path)
    names = z.namelist()
    pkl = [n for n in names if n.endswith("/data.pkl")]
    if len(pkl) != 1:
        raise SystemExit("not a zip-format torch checkpoint")
    root = pkl[0][: -len("data.pkl")]
    obj = SafeUnpickler(io.BytesIO(z.read(pkl[0]))).load()
    return z, root, obj


def flatten(obj, prefix=""):
    if isinstance(obj, Tensor):
        yield prefix.rstrip("."), obj
    elif isinstance(obj, dict):
        for k, v in obj.items():
            yield from flatten(v, f"{prefix}{k}.")


def array(z, root, t):
    st = t.storage
    _, npdt = DTYPES[st.kind]
    with z.open(f"{root}data/{st.key}") as f:
        buf = np.frombuffer(f.read(), dtype=npdt)
    if buf.size != st.numel:
        raise ValueError(f"storage {st.key} size {buf.size} != {st.numel}")
    item = buf.itemsize
    a = np.lib.stride_tricks.as_strided(buf[t.offset:], shape=t.size, strides=[s * item for s in t.stride])
    return np.ascontiguousarray(a)


def write_safetensors(path, tensors):
    header, offset, order = {}, 0, []
    for name, (dt, arr) in tensors.items():
        n = arr.nbytes
        header[name] = {"dtype": dt, "shape": list(arr.shape), "data_offsets": [offset, offset + n]}
        offset += n
        order.append(arr)
    h = json.dumps(header, separators=(",", ":")).encode()
    h += b" " * ((8 - len(h) % 8) % 8)
    with open(path, "wb") as f:
        f.write(struct.pack("<Q", len(h)))
        f.write(h)
        for arr in order:
            f.write(arr.tobytes())


def main():
    args = sys.argv[1:]
    src, dst = args[0], args[1]
    prefix = args[args.index("--prefix") + 1] if "--prefix" in args else ""
    pick = args[args.index("--pick") + 1] if "--pick" in args else None
    z, root, obj = load(src)
    if isinstance(obj, dict):
        print("top keys:", list(obj.keys())[:20])
    if pick is not None:
        obj = obj[pick]
    items = list(flatten(obj))
    if "--list" in args:
        for k, t in items[:40]:
            print(k, t.storage.kind, t.size)
        print(len(items), "tensors")
        return
    out = collections.OrderedDict()
    for k, t in items:
        if prefix and not k.startswith(prefix):
            continue
        a = array(z, root, t)
        kind = DTYPES[t.storage.kind][0]
        if kind == "F32":
            out[k[len(prefix):]] = ("F16", a.astype(np.float16)) if a.ndim >= 2 else ("F32", a)
        elif kind == "BF16":
            f32 = (a.astype(np.uint32) << 16).view(np.float32)
            out[k[len(prefix):]] = ("F16", f32.astype(np.float16)) if a.ndim >= 2 else ("F32", f32)
        else:
            out[k[len(prefix):]] = (kind, a)
    write_safetensors(dst, out)
    print("wrote", len(out), "tensors to", dst)


if __name__ == "__main__":
    main()
