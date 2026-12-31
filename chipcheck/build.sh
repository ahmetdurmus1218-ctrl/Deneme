#!/usr/bin/env bash
# Builds "Rick Çip Denemesi" (D168) without Gradle: it is two small C++ files and three Java files, and it must not slow
# the build of Rick. Usage: build.sh <out.apk> [--fake]   (--fake: with the stand-in library, for the emulator test only)
# Needs ANDROID_HOME (or BT and PLATFORM) and NDK.
set -euo pipefail
OUT="$(realpath -m "$1")"; FAKE="${2:-}"
cd "$(dirname "$0")"
BT="${BT:-$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)}"
PLATFORM="${PLATFORM:-$(ls -d "$ANDROID_HOME"/platforms/android-3[67]* | sort -V | tail -1)}"
CC="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
jobs=()
FLAGS=(-std=c++20 -Wall -Wextra -Werror -O2 -static-libstdc++ -landroid -Wl,-z,max-page-size=16384 -s)
for abi in arm64-v8a:aarch64 x86_64:x86_64; do
  to="$T/apk/lib/${abi%%:*}"; cxx="$CC/${abi#*:}-linux-android31-clang++"; mkdir -p "$to"
  "$cxx" "${FLAGS[@]}" native/check.cpp -o "$to/libcheck.so" & jobs+=($!)
  "$cxx" "${FLAGS[@]}" -DAS_LIBRARY -shared -fPIC native/check.cpp -o "$to/libcip.so" & jobs+=($!)
  if [[ "$FAKE" = --fake ]]; then "$cxx" "${FLAGS[@]}" -Wno-null-dereference -shared -fPIC test/fake.cpp -o "$to/libneuronusdk_adapter.9.mtk.so" & jobs+=($!); fi
done
javac --release 17 -Xlint:all,-options -cp "$PLATFORM/android.jar" -d "$T/classes" $(find java -name '*.java')
"$BT/aapt2" compile --dir res -o "$T/res.zip"
"$BT/aapt2" link -I "$PLATFORM/android.jar" --manifest AndroidManifest.xml -o "$T/base.apk" "$T/res.zip"
"$BT/d8" --release --min-api 31 --lib "$PLATFORM/android.jar" --output "$T/apk" $(find "$T/classes" -name '*.class')
for j in "${jobs[@]}"; do wait "$j"; done
cp "$T/base.apk" "$T/a.apk"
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
