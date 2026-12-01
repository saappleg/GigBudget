#!/bin/bash
# The Android emulator links against libX11/libxcb even in -no-window mode.
# This box has no root, so resolve the exact package paths from Ubuntu's
# Packages index and unpack the .deb files into $HOME/tools/libs.
set -uo pipefail

REL=${UBUNTU_RELEASE:-noble}
LIBS=$HOME/tools/libs
IDX=$HOME/tools
mkdir -p "$LIBS" "$IDX"

for comp in main universe; do
  [ -f "$IDX/P-$comp.gz" ] || curl -fsSL -o "$IDX/P-$comp.gz" \
    "http://archive.ubuntu.com/ubuntu/dists/$REL/$comp/binary-amd64/Packages.gz"
done

WANT="libx11-6 libx11-data libx11-xcb1 libxcb1 libxcb-icccm4 libxcb-image0
libxcb-keysyms1 libxcb-randr0 libxcb-render0 libxcb-render-util0 libxcb-shape0
libxcb-shm0 libxcb-sync1 libxcb-xfixes0 libxcb-xkb1 libxau6 libxdmcp6 libbsd0
libmd0 libxkbcommon0 libxkbcommon-x11-0 libxext6 libxrender1 libxfixes3 libxi6
libxcursor1 libxrandr2 libsm6 libice6 libpulse0 libasound2t64 libnss3 libnspr4
libdbus-1-3 libfontconfig1 libfreetype6 libgl1 libegl1 libglx0 libglvnd0
libpng16-16t64 libexpat1 libbrotli1 libb2-1 libgraphite2-3 libharfbuzz0b
libpixman-1-0 libwayland-client0 libwayland-server0"

for p in $WANT; do
  path=$(zcat "$IDX"/P-*.gz 2>/dev/null | awk -v pkg="$p" '
    BEGIN{RS="";FS="\n"}
    $0 ~ "^Package: "pkg"\n" { for (i=1;i<=NF;i++) if ($i ~ /^Filename: /) print substr($i,11) }' | head -1)
  [ -z "$path" ] && { echo "MISS $p"; continue; }
  fn=$(basename "$path")
  [ -f "$LIBS/.done-$fn" ] && continue
  ( cd "$LIBS" && curl -fsSL -o "$fn" "http://archive.ubuntu.com/ubuntu/$path" \
    && dpkg-deb -x "$fn" "$LIBS" && rm -f "$fn" && touch ".done-$fn" ) \
    && echo "OK   $p"
done

export LD_LIBRARY_PATH=$HOME/android-sdk/emulator/lib64:$LIBS/usr/lib/x86_64-linux-gnu:$LD_LIBRARY_PATH
"$HOME"/android-sdk/emulator/emulator -version 2>&1 | head -3
