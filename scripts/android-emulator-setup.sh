#!/bin/bash
# Provision a headless Android emulator on a Debian/Ubuntu cloud box with no root.
#
#   bash scripts/android-emulator-setup.sh
#
# Installs JDK 21, Android cmdline-tools, platform-tools, platforms 35/36,
# build-tools, the emulator, an API 36 x86_64 system image and an AVD,
# then verifies the emulator binary can actually load.
#
# Everything lands in $HOME (tools/, android-sdk/, .android/), never in the repo,
# so a checkout stays small. KVM (/dev/kvm) is required for usable speed.
set -euo pipefail

ARCH=$(uname -m)                    # x86_64 on the cloud VM
SDK=$HOME/android-sdk
AVD=${AVD:-gigbudget_36}
IMAGE="system-images;android-36;google_apis;x86_64"

# ---------------------------------------------------------------- JDK 21
if [ ! -d "$HOME/tools/jdk-21"* ]; then
  mkdir -p "$HOME/tools"
  curl -fsSL -o /tmp/jdk.tar.gz \
    "https://api.adoptium.net/v3/binary/latest/21/ga/linux/x64/jdk/hotspot/normal/eclipse"
  tar xzf /tmp/jdk.tar.gz -C "$HOME/tools"
fi
export JAVA_HOME=$(ls -d "$HOME"/tools/jdk-2* | head -1)
export PATH=$JAVA_HOME/bin:$PATH

# ------------------------------------------------------- Android cmdline-tools
if [ ! -x "$SDK/cmdline-tools/latest/bin/sdkmanager" ]; then
  mkdir -p "$SDK/cmdline-tools"
  CT=$(curl -fsS https://dl.google.com/android/repository/repository2-3.xml \
       | grep -o 'commandlinetools-linux-[0-9]*_latest\.zip' | head -1)
  curl -fsSL -o /tmp/cmdline.zip "https://dl.google.com/android/repository/$CT"
  unzip -q /tmp/cmdline.zip -d /tmp/ct
  mv /tmp/ct/cmdline-tools "$SDK/cmdline-tools/latest"
fi
export ANDROID_HOME=$SDK
export PATH=$SDK/cmdline-tools/latest/bin:$SDK/platform-tools:$SDK/emulator:$PATH

# ------------------------------------------------------------ SDK packages
yes | sdkmanager --licenses >/dev/null 2>&1 || true
sdkmanager --install \
  "platform-tools" "platforms;android-36" "platforms;android-35" \
  "build-tools;36.0.0" "build-tools;35.0.0" "emulator" "$IMAGE" >/dev/null

# ----------------------------------------------- emulator's X11 dependencies
# The emulator binary links against X11 even with -no-window, and there is no
# root here, so pull the .deb files and unpack them into $HOME/tools/libs.
bash scripts/fix-emulator-libs.sh

# ------------------------------------------------------------------ AVD
# /tmp, not ~: the AVD's disk images run to a couple of gigabytes and the
# checkpointed home directory has a hard size ceiling.
export ANDROID_AVD_HOME=${ANDROID_AVD_HOME:-/tmp/avd}
mkdir -p "$ANDROID_AVD_HOME"
if [ ! -f "$ANDROID_AVD_HOME/$AVD.ini" ]; then
  echo no | avdmanager create avd -n "$AVD" -k "$IMAGE" -d pixel_7 --force
fi
# API 36 wants a 12 GB data partition by default; 4 GB is plenty and fits /tmp.
grep -q disk.dataPartition.size "$ANDROID_AVD_HOME/$AVD.avd/config.ini" 2>/dev/null || \
  echo "disk.dataPartition.size=4096M" >> "$ANDROID_AVD_HOME/$AVD.avd/config.ini"

echo
echo "Ready. Start it with: bash scripts/emulator.sh start"
