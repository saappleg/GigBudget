#!/bin/bash
# Build the debug APK, install it on the headless emulator, launch it, screenshot it.
#
#   bash scripts/build-and-install.sh              # assembleDebug + install + launch
#   bash scripts/build-and-install.sh testDebugUnitTest   # extra Gradle tasks
#
# Assumes scripts/android-emulator-setup.sh has run and scripts/emulator.sh start
# has booted the AVD.
set -euo pipefail

export JAVA_HOME=$(ls -d "$HOME"/tools/jdk-2* | head -1)
export ANDROID_HOME=$HOME/android-sdk
export LD_LIBRARY_PATH=$ANDROID_HOME/emulator/lib64:$HOME/tools/libs/usr/lib/x86_64-linux-gnu:${LD_LIBRARY_PATH:-}
export PATH=$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH
PKG=${PKG:-com.steven.nightlybudget}

./gradlew --no-daemon assembleDebug "$@"

APK=$(ls -t app/build/outputs/apk/debug/*.apk | head -1)
echo "built: $APK ($(du -h "$APK" | cut -f1))"

adb wait-for-device
adb install -r "$APK"
adb shell am force-stop "$PKG" || true
adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null
sleep 4

mkdir -p .emu
adb exec-out screencap -p > .emu/app.png
echo "launched $PKG -> .emu/app.png"
adb shell dumpsys window | grep -m1 mCurrentFocus || true
