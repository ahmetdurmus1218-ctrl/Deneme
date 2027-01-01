#!/usr/bin/env bash
# fetch.sh <folder>: the source of llama.cpp b12977 (the version Rick's PC uses), checked, with one line changed: the
# whole 14 GB must not be read into memory at the start, only what a word needs.
set -euo pipefail
TO="$1"; SHA=1c4ba891dd2411e1f09cf1b3c914439a272a0aaffd13f7314a1e1aea1b1e2f8d
[ -f "$TO/.rick" ] && exit 0
mkdir -p "$TO"; T="$(mktemp)"
curl -fsSL --retry 5 -o "$T" https://github.com/ggml-org/llama.cpp/archive/refs/tags/b12977.tar.gz
echo "$SHA  $T" | sha256sum -c --quiet
tar xzf "$T" -C "$TO" --strip-components=1; rm "$T"
[ "$(grep -c 'ml.init_mappings(true, ' "$TO/src/llama-model.cpp")" = 1 ]
sed -i 's/ml.init_mappings(true, /ml.init_mappings(false, /' "$TO/src/llama-model.cpp"
touch "$TO/.rick"
