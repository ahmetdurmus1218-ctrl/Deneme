#!/usr/bin/env bash
# The native checks on a PC, against the stand-in library, in every way it can go wrong.
set -euo pipefail
cd "$(dirname "$0")/.."
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
F=(-std=c++20 -Wall -Wextra -g -Itest/host)
g++ "${F[@]}" -O2 -shared -fPIC test/fake.cpp -o "$T/libneuronusdk_adapter.9.mtk.so" &
g++ "${F[@]}" -O2 native/check.cpp -ldl -pthread -o "$T/check" &
g++ "${F[@]}" -O1 -fsanitize=address,undefined native/check.cpp -ldl -pthread -o "$T/careful" &
wait
export ASAN_OPTIONS=detect_leaks=0
want() { # <mode> <the line that must be there> [program]
  FAKE="$1" LD_LIBRARY_PATH="$T" timeout "${LIMIT:-20}" "$T/${3:-check}" "${WHAT:-cip}" "${GIVE:-$T}" > "$T/out" 2> "$T/err" || true
  grep -qE "$2" "$T/out" || { echo "FAIL $1: no '$2' in:"; cat "$T/out" "$T/err"; exit 1; }
  echo "ok   $1: $(grep -E "$2" "$T/out" | head -1)"
}
for p in check careful; do
  want ok '^hesap\|OK' $p; want ok '^geri-yukleme\|OK' $p; want ok '^hiz\|OK' $p
  want ok '^yer-degistirme\|OK\|8 adres' $p; want ok '^bitti\|OK' $p
done
want wrong '^hesap\|HATA'
want nostore '^geri-yukleme\|HATA'; grep -q '^yer-degistirme|OK' "$T/out"
want refuse '^hesap\|HATA\|.*NeuronModel_finish'
want nolist '^yer-degistirme\|YOK\|0 liste, adres bulunamadi, 0 soz degisti, bellekler: yok'
want fixed '^yer-degistirme\|HATA'
want crash '^geri-yukleme\|OK'; ! grep -q '^hiz\|^bitti' "$T/out"
LIMIT=3 want hang '^geri-yukleme\|OK'; ! grep -q "^hiz\|^bitti" "$T/out"
# The file of the 35B; here any 2 MB will do.
head -c 2000000 /dev/urandom > "$T/net"; export GIVE="$T/net" WHAT=dosya
for p in check careful; do want ok '^yukleme\|OK\|2000000' $p; want ok '^calisma\|OK' $p; want ok '^tekrar\|OK' $p; done
want refusefile '^yukleme\|HATA\|.*restoreFromCompiledNetwork.*: 4'
want nofile '^calisma\|HATA\|.*compute.*: 5'
want drift '^tekrar\|HATA'
want crash '^yukleme\|OK'; ! grep -q '^calisma\|^bitti' "$T/out"
GIVE=/none want ok '^yukleme\|HATA\|dosya okunamadi'
unset GIVE WHAT
LD_LIBRARY_PATH= "$T/check" cip "$T" | tee "$T/out"; grep -q '^kutuphane|YOK' "$T/out"
"$T/careful" islemci "$T" | tee "$T/out"; grep -q '^bellek-hizi|OK' "$T/out"; grep -q '^depo-hizi|' "$T/out"; [ ! -e "$T/hiz.bin" ]
echo "All native checks behave."
