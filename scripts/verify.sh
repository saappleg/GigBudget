#!/bin/bash
# The whole loop in one command: build, test, install on the emulator, launch, screenshot.
#
#   bash scripts/verify.sh
#
# Evidence is kept under reports/ (gradle log, JUnit XML, a one-line test count)
# so a later `./gradlew clean` cannot erase the proof that the suite passed.
set -euo pipefail
cd "$(dirname "$0")/.."
. scripts/env.sh
PKG=${PKG:-com.steven.nightlybudget}
mkdir -p reports dist

echo "== build + test =="
./gradlew --no-daemon --console=plain assembleDebug testDebugUnitTest 2>&1 | tee reports/gradle.log | tail -3

rm -rf reports/test-results
if [ -d app/build/test-results ]; then
  cp -R app/build/test-results reports/test-results
  python3 - <<'PY' | tee reports/tests.txt
import glob, xml.etree.ElementTree as ET
tests = failures = errors = skipped = 0
for path in glob.glob('reports/test-results/**/*.xml', recursive=True):
    root = ET.parse(path).getroot()
    tests += int(root.get('tests', 0))
    failures += int(root.get('failures', 0))
    errors += int(root.get('errors', 0))
    skipped += int(root.get('skipped', 0))
print(f"{tests} tests, {failures} failures, {errors} errors, {skipped} skipped")
raise SystemExit(1 if (failures or errors) else 0)
PY
fi

APK=$(find app/build/outputs -type f -name '*.apk' -print -quit)
[ -z "$APK" ] && { echo "no APK built" >&2; exit 1; }
# Name the copy after the build so the right file is obvious in a folder full of APKs.
VERSION=$(grep -m1 'versionName = ' app/build.gradle.kts | sed 's/.*"\(.*\)".*/\1/')
CODE=$(grep -m1 'versionCode = ' app/build.gradle.kts | tr -dc '0-9')
OUT=dist/GigBudget-$VERSION-build$CODE-debug.apk
cp "$APK" "$OUT"
echo "== apk $(du -h "$APK" | cut -f1) -> $OUT =="

echo "== emulator =="
bash scripts/emulator.sh start
bash scripts/emulator.sh wait

echo "== install + launch =="
# --no-streaming: the streaming path stalled for minutes on this emulator.
adb install -r --no-streaming "$APK"
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS 2>/dev/null || true
adb shell am force-stop "$PKG" || true
adb shell am start -n "$PKG/.MainActivity" >/dev/null
sleep 8
bash scripts/emulator.sh shot .emu/app.png
adb shell dumpsys window | grep -m1 mCurrentFocus || true
echo "== crashes =="
adb logcat -d -b crash | tail -3 || true
