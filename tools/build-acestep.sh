#!/usr/bin/env bash
# Builds the PC music engine (D111): acestep.cpp (MIT) at a pinned commit, with its ggml submodule at a
# pinned commit, into <out>/ace-lm[.exe] and <out>/ace-synth[.exe]. The project publishes no binaries,
# so CI builds them from source; the app image then carries them in its acestep folder.
#
# CPU build on purpose: the chat model already holds the 8 GB graphics card, and a CPU build needs
# nothing but the compiler (no Vulkan SDK download). Static (no ggml DLLs), static MSVC runtime and no
# OpenMP, so the two programs run on a PC without the Visual C++ redistributable. AVX2 is the floor
# (every x86-64 CPU since about 2015).
#
# Usage: tools/build-acestep.sh <out-dir> [work-dir]
set -euo pipefail

ACE_REPO=https://github.com/ServeurpersoCom/acestep.cpp.git
ACE_COMMIT=dea01b490beb0a58dfd6d4b8d37bfb8392236176
GGML_COMMIT=9b044a1dabb929ba14444fab3fdff5ddebe067ee

out=${1:?out dir}
work=${2:-${RUNNER_TEMP:-/tmp}/acestep-build}
mkdir -p "$out"
out=$(cd "$out" && pwd)
src="$work/src"

if [ ! -d "$src/.git" ]; then
  mkdir -p "$src"
  git -C "$src" init -q
  git -C "$src" remote add origin "$ACE_REPO"
fi
git -C "$src" fetch -q --depth 1 origin "$ACE_COMMIT"
git -C "$src" checkout -q --force FETCH_HEAD
test "$(git -C "$src" rev-parse HEAD)" = "$ACE_COMMIT"
# The submodule commit is recorded in the pinned tree; check it is the one this script names.
test "$(git -C "$src" ls-tree HEAD ggml | awk '{print $3}')" = "$GGML_COMMIT"
git -C "$src" submodule update --init --recursive -q
test "$(git -C "$src/ggml" rev-parse HEAD)" = "$GGML_COMMIT"

build="$work/build"
cmake -S "$src" -B "$build" \
  -DCMAKE_BUILD_TYPE=Release \
  -DBUILD_SHARED_LIBS=OFF \
  -DCMAKE_MSVC_RUNTIME_LIBRARY=MultiThreaded \
  -DGGML_NATIVE=OFF -DGGML_AVX=ON -DGGML_AVX2=ON -DGGML_FMA=ON -DGGML_F16C=ON \
  -DGGML_OPENMP=OFF
cmake --build "$build" --config Release --parallel 4 --target ace-lm ace-synth

for name in ace-lm ace-synth; do
  f=$(find "$build" -type f \( -name "$name.exe" -o -name "$name" \) -perm -u+x | head -1)
  [ -z "$f" ] && f=$(find "$build" -type f -name "$name.exe" | head -1)
  [ -n "$f" ] || { echo "$name not built" >&2; exit 1; }
  cp "$f" "$out/"
done
cp "$src/LICENSE" "$out/LICENSE-acestep.cpp.txt"
printf 'acestep.cpp %s\nggml %s\n' "$ACE_COMMIT" "$GGML_COMMIT" > "$out/VERSION.txt"
ls -la "$out"
