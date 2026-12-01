#!/bin/bash
# Build the debug APK, install it on the headless emulator, launch it, screenshot it.
#
#   bash scripts/build-and-install.sh                      # assembleDebug + install + launch
#   bash scripts/build-and-install.sh testDebugUnitTest    # extra Gradle tasks
#
# For the full build + test + install + launch loop with kept evidence, use
# scripts/verify.sh instead.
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
# --no-streaming: the streaming path stalled for minutes on this emulator.
adb install -r --no-streaming "$APK"
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS 2>/dev/null || true
adb shell am force-stop "$PKG" || true
adb shell am start -n "$PKG/.MainActivity" >/dev/null
sleep 8

bash scripts/emulator.sh shot .emu/app.png
adb shell dumpsys window | grep -m1 mCurrentFocus || true
