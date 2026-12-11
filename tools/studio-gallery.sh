#!/usr/bin/env bash
# Studio quality gallery (D68): scenes from the real Studio code → pictures the way the phone shows them →
# checks + comparison with the approved pictures → build/studio-gallery/out/gallery.html (and .png).
#   tools/studio-gallery.sh            report only (fails on a broken picture)
#   tools/studio-gallery.sh --check    also exit 2 when a picture changed and is not approved yet
#   tools/studio-gallery.sh --approve all|id,id   record the current pictures as approved (owner said yes)
# Needs Node and Playwright with Chromium (PLAYWRIGHT_DIR: a folder holding node_modules/playwright).
set -euo pipefail
cd "$(dirname "$0")/.."
OUT=build/studio-gallery
rm -rf "$OUT/scenes"
RICK_GALLERY_OUT="$PWD/$OUT/scenes" ./gradlew -q ${GRADLE_ARGS:-} :core:jvmTest --tests '*StudioGalleryTest*' --rerun
export NODE_PATH="${PLAYWRIGHT_DIR:+$PLAYWRIGHT_DIR/node_modules:}$(npm root -g)"
node tools/studio-gallery.cjs "$OUT/scenes" "$OUT/out" "$@"
