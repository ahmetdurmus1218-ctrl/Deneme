#!/usr/bin/env bash
# Builds "Rick 26B Denemesi" (D174) without Gradle, so that it does not slow the build of Rick.
# build.sh <out.apk> <folder for the engine's source and build> [<stand-in.gguf>]
#   with a stand-in: for the emulator's test only (x86_64, and the app then takes that small file as "the 26B").
# Needs ANDROID_HOME (or BT and PLATFORM) and NDK.
set -euo pipefail
OUT="$(realpath -m "$1")"; WORK="$(realpath -m "$2")"; TOY="${3:+$(realpath "$3")}"
cd "$(dirname "$0")"
BT="${BT:-$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)}"
PLATFORM="${PLATFORM:-$(ls -d "$ANDROID_HOME"/platforms/android-3[67]* | sort -V | tail -1)}"
ABI=arm64-v8a; FLAGS=(-DGGML_CPU_ARM_ARCH=armv8.2-a+dotprod+i8mm+fp16)
if [ -n "$TOY" ]; then ABI=x86_64; FLAGS=(-DGGML_SSE42=ON -DGGML_AVX=OFF -DGGML_AVX2=OFF -DGGML_FMA=OFF -DGGML_F16C=OFF -DGGML_BMI2=OFF); fi
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
../androidApp/src/main/expert/fetch.sh "$WORK/src"
cmake -S ../androidApp/src/main/expert -B "$WORK/$ABI" -G Ninja -DLLAMA="$WORK/src" -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" -DANDROID_ABI="$ABI" -DANDROID_PLATFORM=android-31 \
  -DANDROID_STL=c++_static -DCMAKE_EXE_LINKER_FLAGS="-Wl,-z,max-page-size=16384" "${FLAGS[@]}" > "$WORK/cmake.log" || { tail -30 "$WORK/cmake.log"; exit 1; }
cmake --build "$WORK/$ABI" --target brain26 > "$WORK/ninja.log" || { grep -iE "error|FAILED" -A5 "$WORK/ninja.log" | head -60; exit 1; }
mkdir -p "$T/apk/lib/$ABI" "$T/java"
"$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" -o "$T/apk/lib/$ABI/libbrain26.so" "$WORK/$ABI/brain26"
cp -r java/. "$T/java"
cp -r assets "$T/assets"
if [ -n "$TOY" ]; then
  sed -i -E "s/SHA256 = \"[0-9a-f]+\"/SHA256 = \"$(sha256sum "$TOY" | cut -d' ' -f1)\"/; s/BYTES = [0-9]+L/BYTES = $(stat -c %s "$TOY")L/" "$T/java/io/github/ahmetdurmus1218/jarvis/deneme26/Which.java"
  python3 -I -c '
import hashlib, sys
with open(sys.argv[1], "rb") as f, open(sys.argv[2], "wb") as o:
    while b := f.read(8 << 20): o.write(hashlib.sha256(b).digest()[:8])' "$TOY" "$T/assets/pieces.bin"
fi
javac --release 17 -Xlint:all,-options -Werror -cp "$PLATFORM/android.jar" -d "$T/classes" $(find "$T/java" -name '*.java')
"$BT/aapt2" compile --dir res -o "$T/res.zip"
"$BT/aapt2" link -I "$PLATFORM/android.jar" --manifest AndroidManifest.xml -A "$T/assets" -o "$T/a.apk" "$T/res.zip"
"$BT/d8" --release --min-api 31 --lib "$PLATFORM/android.jar" --output "$T/apk" $(find "$T/classes" -name '*.class')
(cd "$T/apk" && zip -qr -X ../a.apk classes.dex lib)
"$BT/zipalign" -P 16 4 "$T/a.apk" "$T/b.apk"
mkdir -p "$(dirname "$OUT")"
# Always the public test key: this can never be mistaken for Rick, nor be installed over it.
"$BT/apksigner" sign --ks ../ci-test.keystore --ks-pass pass:jarvis-ci-test --ks-key-alias jarvis-ci-test --key-pass pass:jarvis-ci-test --out "$OUT" "$T/b.apk"
rm -f "$OUT.idsig"
"$BT/apksigner" verify "$OUT"
if "$BT/aapt2" dump permissions "$OUT" | grep -q uses-permission; then echo "a permission got in"; exit 1; fi
"$BT/aapt2" dump badging "$OUT" | grep -E "^package|^application-label:|native-code"
ls -l "$OUT"
