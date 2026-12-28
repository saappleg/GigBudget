#!/bin/bash
# CLOUD ONLY: provisions a headless emulator on a Debian/Ubuntu box with no root.
# Not needed on a machine that already has an Android SDK (see README).
#
#   bash scripts/cloud/android-emulator-setup.sh
#
# Installs JDK 21, Android cmdline-tools, platform-tools, platforms 35/36,
# build-tools, the emulator and an API 36 x86_64 system image, creates the AVD,
# and unpacks the X11 libraries the emulator binary needs.
#
# Everything lands in $HOME (/tmp for the AVD), never in the repo, so a checkout
# stays small. /dev/kvm must be present for usable speed.
set -euo pipefail
cd "$(dirname "$0")/../.."

IMAGE="system-images;android-36;google_apis;x86_64"

# ---------------------------------------------------------------- JDK 21
if ! ls -d "$HOME"/tools/jdk-2* >/dev/null 2>&1; then
  mkdir -p "$HOME/tools"
  curl -fsSL -o /tmp/jdk.tar.gz \
    "https://api.adoptium.net/v3/binary/latest/21/ga/linux/x64/jdk/hotspot/normal/eclipse"
  tar xzf /tmp/jdk.tar.gz -C "$HOME/tools"
  rm -f /tmp/jdk.tar.gz
fi
. scripts/env.sh

# ------------------------------------------------------- Android cmdline-tools
if [ ! -x "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" ]; then
  mkdir -p "$ANDROID_HOME/cmdline-tools"
  CT=$(curl -fsS https://dl.google.com/android/repository/repository2-3.xml \
       | grep -o 'commandlinetools-linux-[0-9]*_latest\.zip' | head -1)
  curl -fsSL -o /tmp/cmdline.zip "https://dl.google.com/android/repository/$CT"
  unzip -q /tmp/cmdline.zip -d /tmp/ct
  mv /tmp/ct/cmdline-tools "$ANDROID_HOME/cmdline-tools/latest"
  rm -rf /tmp/cmdline.zip /tmp/ct
  . scripts/env.sh
fi

# ------------------------------------------------------------ SDK packages
yes | sdkmanager --licenses >/dev/null 2>&1 || true
sdkmanager --install \
  "platform-tools" "platforms;android-36" "platforms;android-35" \
  "build-tools;36.0.0" "build-tools;35.0.0" "emulator" "$IMAGE" >/dev/null

# ----------------------------------------------- emulator's X11 dependencies
bash scripts/cloud/fix-emulator-libs.sh

# ------------------------------------------------------------------ AVD
mkdir -p "$ANDROID_AVD_HOME"
if [ ! -f "$ANDROID_AVD_HOME/$AVD.ini" ]; then
  echo no | avdmanager create avd -n "$AVD" -k "$IMAGE" -d pixel_7 --force
fi
# API 36 wants a 12 GB data partition by default; 4 GB is plenty and fits /tmp.
grep -q disk.dataPartition.size "$ANDROID_AVD_HOME/$AVD.avd/config.ini" 2>/dev/null || \
  echo "disk.dataPartition.size=4096M" >> "$ANDROID_AVD_HOME/$AVD.avd/config.ini"

echo
echo "Ready. Start it with: bash scripts/emulator.sh start && bash scripts/emulator.sh wait"
