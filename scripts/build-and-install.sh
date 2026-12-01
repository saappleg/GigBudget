#!/bin/bash
# Build the debug APK, install it on the headless emulator, launch it, screenshot it.
#
#   bash scripts/build-and-install.sh                      # assembleDebug + install + launch
#   bash scripts/build-and-install.sh testDebugUnitTest    # extra Gradle tasks
#
# Assumes scripts/android-emulator-setup.sh has run and the AVD is booted
# (bash scripts/emulator.sh start && bash scripts/emulator.sh wait).
set -euo pipefail
cd "$(dirname "$0")/.."
. scripts/env.sh
PKG=${PKG:-com.steven.nightlybudget}

./gradlew --no-daemon assembleDebug "$@"

# find, not a fixed glob: a flavor or a renamed output dir would break the glob.
APK=$(find app/build/outputs -type f -name '*.apk' -print -quit 2>/dev/null || true)
if [ -z "$APK" ]; then
  echo "assembleDebug produced no APK under app/build/outputs" >&2
  find app/build/outputs -maxdepth 3 -type d 2>/dev/null | head -10 >&2 || true
  exit 1
fi
echo "built: $APK ($(du -h "$APK" | cut -f1))"

adb wait-for-device
adb install -r "$APK"
adb shell am force-stop "$PKG" || true
adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null
sleep 4

bash scripts/emulator.sh shot .emu/app.png
adb shell dumpsys window | grep -m1 mCurrentFocus || true
