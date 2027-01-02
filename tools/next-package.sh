#!/usr/bin/env bash
# Only CI artifacts, no release or tag. Decryption key stays with the tester.
set -euo pipefail
umask 077
[[ -s "$1" ]]
mkdir -p sealed
passfile="$(mktemp)"
trap 'rm -f "$passfile"' EXIT
openssl rand -hex 48 > "$passfile"
openssl enc -aes-256-cbc -salt -pbkdf2 -iter 250000 -pass "file:$passfile" -in "$1" -out "sealed/$2.enc"
openssl pkeyutl -encrypt -pubin -inkey "${SEAL_KEY:-tools/rick-next-public.pem}" -pkeyopt rsa_padding_mode:oaep -pkeyopt rsa_oaep_md:sha256 -in "$passfile" -out sealed/recipient.key
sha256sum "$1" | cut -d' ' -f1 > sealed/SHA256
