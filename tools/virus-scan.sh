#!/usr/bin/env bash
# Scans files with ClamAV's current signatures (packages are opened and their contents scanned too). Fails on any
# finding, on any error, and when the scanner does not find the harmless standard test virus first.
#
# Usage: tools/virus-scan.sh <file>...        (CLAM_DB=<dir>: use these signatures, download none)
set -euo pipefail
[[ $# -gt 0 ]] || { echo "usage: $0 <file>..."; exit 2; }
for f in "$@"; do [[ -s "$f" ]] || { echo "::error::nothing to scan: $f"; exit 2; }; done

command -v clamscan >/dev/null || { sudo apt-get update -qq; sudo apt-get install -y -qq clamav >/dev/null; }
ARGS=(--max-filesize=2047M --max-scansize=3900M --max-files=2000000 --max-recursion=30 --max-scantime=0 --alert-exceeds-max=yes)
if [[ -n "${CLAM_DB:-}" ]]; then ARGS+=(-d "$CLAM_DB"); else
  sudo systemctl stop clamav-freshclam 2>/dev/null || true
  for i in 1 2 3 4; do sudo freshclam --quiet && break; sleep 30; done
fi
clamscan --version

T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
printf '%s%s' 'X5O!P%@AP[4\PZX54(P^)7CC)7}$EICAR-' 'STANDARD-ANTIVIRUS-TEST-FILE!$H+H*' > "$T/test.txt"
rc=0; clamscan --no-summary "${ARGS[@]}" "$T/test.txt" || rc=$?
[[ $rc = 1 ]] || { echo "::error::the virus scanner does not work ($rc)"; exit 1; }

printf '%s\0' "$@" | xargs -0 -P 3 -n 1 clamscan "${ARGS[@]}"
echo "No virus found in $# files."
