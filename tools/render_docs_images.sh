#!/usr/bin/env bash
# Render the repository's images from their SVG sources.
#
#   bash tools/render_docs_images.sh
#
# The app icon is vector-only (an adaptive icon), so the SVG in docs/ is the icon redrawn from
# app/src/main/res/drawable/ic_launcher_*.xml — same paths, same colours. If the launcher icon
# changes, change docs/icon.svg with it and run this again.
#
# Chrome is used because it is the one renderer guaranteed on this machine; there is no ImageMagick,
# Inkscape or rsvg here.
set -euo pipefail
cd "$(dirname "$0")/.."

CHROME="${CHROME:-/Applications/Google Chrome.app/Contents/MacOS/Google Chrome}"
if [ ! -x "$CHROME" ]; then
  echo "No Chrome at $CHROME. Set CHROME=/path/to/chrome and run again." >&2
  exit 1
fi

render() {
  local svg=$1 out=$2 w=$3 h=$4
  "$CHROME" --headless=new --disable-gpu --hide-scrollbars --no-first-run \
    --virtual-time-budget=1500 --force-device-scale-factor=1 \
    --default-background-color=00000000 --window-size="$w,$h" \
    --screenshot="$out" "file://$PWD/$svg" >/dev/null 2>&1
  printf '%s  %s\n' "$(sips -g pixelWidth -g pixelHeight "$out" | awk '/pixel/ {printf "%s ", $2}')" "$out"
}

# 512 square: the README header and the favicon on the download page.
render docs/icon.svg docs/icon.png 512 512
# 1280x640: GitHub Settings → Social preview. GitHub has no API for that upload, so the file is
# committed here and uploaded by hand.
render docs/social-preview.svg docs/social-preview.png 1280 640
