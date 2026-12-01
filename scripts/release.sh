#!/bin/bash
# Build the signed release artifacts, prove they are signed, and publish them to GitHub.
#
#   bash scripts/release.sh              # build + verify + checksums into dist/
#   bash scripts/release.sh --publish    # ...and create/update the GitHub release for this tag
#
# Needs keystore.properties (see keystore.properties.example) and the key it points at. The build
# refuses to sign without them rather than shipping an unsigned APK nobody can install over the
# app they already have.
set -euo pipefail
cd "$(dirname "$0")/.."
. scripts/env.sh

PKG=${PKG:-com.steven.nightlybudget}
VERSION=$(grep -m1 'versionName = ' app/build.gradle.kts | sed 's/.*"\(.*\)".*/\1/')
CODE=$(grep -m1 'versionCode = ' app/build.gradle.kts | tr -dc '0-9')
TAG="v$VERSION"

if [ ! -f keystore.properties ]; then
  cat >&2 <<'EOF'
No keystore.properties, so there is nothing to sign with.

Copy keystore.properties.example to keystore.properties and fill in storeFile, storePassword,
keyAlias and keyPassword. The keystore itself is never committed; .gitignore blocks both it and
the properties file.
EOF
  exit 1
fi

echo "== release $VERSION (build $CODE) =="
./gradlew --no-daemon --console=plain assembleRelease bundleRelease testDebugUnitTest

APK=$(ls app/build/outputs/apk/release/*.apk | head -1)
AAB=$(ls app/build/outputs/bundle/release/*.aab | head -1)
BT=$(ls -d "$ANDROID_HOME"/build-tools/* | tail -1)

echo "== signature =="
"$BT/apksigner" verify --print-certs "$APK" | grep -E 'Signer #1 certificate (DN|SHA-256)'

mkdir -p dist
OUT_APK=dist/GigBudget-$VERSION-build$CODE.apk
OUT_AAB=dist/GigBudget-$VERSION-build$CODE.aab
cp "$APK" "$OUT_APK"
cp "$AAB" "$OUT_AAB"
rm -f dist/SHA256SUMS.txt
( cd dist && shasum -a 256 "$(basename "$OUT_APK")" "$(basename "$OUT_AAB")" >> SHA256SUMS.txt )

ls -lh "$OUT_APK" "$OUT_AAB"
cat dist/SHA256SUMS.txt

# The release body is the changelog row for this version, so the notes cannot drift from the code.
mkdir -p dist
python3 tools/release_notes.py "$VERSION" > dist/release-notes.md

if [ "${1:-}" = "--publish" ]; then
  echo "== github release $TAG =="
  gh release view "$TAG" >/dev/null 2>&1 || \
    gh release create "$TAG" --title "Gig Budget $VERSION" --draft --notes-file dist/release-notes.md
  gh release upload "$TAG" "$OUT_APK" "$OUT_AAB" dist/SHA256SUMS.txt --clobber
  gh release view "$TAG" --json url,isDraft --jq '"draft=\(.isDraft) \(.url)"'
fi
