#!/usr/bin/env bash
# The Studio page (Three.js) must stay a self-contained, offline page:
# its CSP forbids every network fetch, and it loads nothing from outside.
set -euo pipefail
page="${1:-assets/studio/studio.html}"
[ -f "$page" ] || { echo "missing $page"; exit 1; }
fail=0
grep -q "connect-src 'none'" "$page" || { echo "CSP connect-src 'none' missing"; fail=1; }
grep -q "default-src 'none'" "$page" || { echo "CSP default-src 'none' missing"; fail=1; }
if grep -Eio '<(script|link|img|iframe)[^>]+(src|href)=["'"'"']?https?:' "$page"; then echo "external resource in $page"; fail=1; fi
[ "$fail" = 0 ] && echo "studio page offline: OK ($(wc -c < "$page") bytes)"
exit $fail
