<p align="center">
  <img src="docs/icon.png" width="88" height="88" alt="Gig Budget app icon">
</p>

# Gig Budget

[![CI](https://github.com/saappleg/GigBudget/actions/workflows/ci.yml/badge.svg)](https://github.com/saappleg/GigBudget/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/saappleg/GigBudget?label=release)](https://github.com/saappleg/GigBudget/releases/latest)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue)](LICENSE)

Android budgeting app for rideshare drivers: every bill becomes a per-shift target, split across
the days you actually drive before it is due. Kotlin + Compose + Material 3, minSdk 26,
compileSdk 37 (minor 2), targetSdk 36. Install id `com.steven.nightlybudget`.

## Nightly calculations

The target engine allocates integer cents in date order and uses the configured budget cutoff.
Earnings cover the existing allocation as they arrive. An unfinished bill share carries forward
without adding to the bill. A grace period gives the unpaid amount more scheduled nights to
spread across. Once the due time and any grace period have passed, the full unpaid balance goes
on the next scheduled night until the bill is marked paid. The rolling week covers seven dates,
including nights off.

The boundary alarm checks the dated targets and available balances each budget night. The hourly
worker checks again if Android delays the alarm, and opening the app also checks the current night.
Settings → Health and the diagnostics report show the latest result. Android can delay background
work or stop it after a force-stop, so a missed check is recovered when the app runs again.

## Build and run

```bash
bash scripts/verify.sh          # build, run the unit suite, install on the emulator, launch, screenshot
```

That is the whole loop. Evidence lands in `reports/` (Gradle log, JUnit XML, test count) and the
APK is copied to `dist/GigBudget-<version>-build<code>-debug.apk`, and the intermediates are cleaned
at the end, so the worktree sits at about 56 MB — 37 of them the APK itself — instead of 255 MB.

Individual pieces:

```bash
bash scripts/emulator.sh start | wait | shot FILE | stop
```

`verify.sh` is the only build entry point; it does the build, the suite and the install.

`scripts/env.sh` is sourced by all of them and finds the SDK and a JDK 21 wherever they live
(`~/Library/Android/sdk` on macOS, `~/android-sdk` on Linux).

## Releasing

A release is a signed APK, a signed AAB and a checksum file, built from a tag. Signing needs
`keystore.properties` (copy `keystore.properties.example`), which points at a keystore that is never
committed — `.gitignore` blocks both.

```bash
bash scripts/release.sh                 # signed APK + AAB + SHA256SUMS into dist/
bash scripts/release.sh --publish       # ...and a draft GitHub release for the tag
```

The same thing happens in Actions when a `v*` tag is pushed:
`.github/workflows/release.yml` decodes the keystore from four repository secrets and attaches the
artifacts to a **draft** release.

The keystore is the update path: Android only installs an update signed by the same key. `release.jks`
and its passwords are deliberately outside git, so keep a copy somewhere you will still have it in
five years. Losing it means the next build is a fresh install, with the data backup/restore that
implies.

| Secret | What it is |
| --- | --- |
| `KEYSTORE_BASE64` | the keystore, base64-encoded (`base64 -i release.jks | pbcopy`) |
| `KEYSTORE_PASSWORD` | the keystore password |
| `KEY_ALIAS` | the key alias |
| `KEY_PASSWORD` | the key password |

Losing that key means the app can never be updated over itself again: Android refuses an update
signed with a different key, so the old build has to be uninstalled first — and that takes the saved
nights with it unless a sealed backup was exported.

## Cloud (Linux) provisioning

`scripts/cloud/` holds the scripts that provision a headless emulator on a Debian/Ubuntu box with
no root (JDK, cmdline-tools, SDK packages, the X11 libraries the emulator links against). They are
not needed on a machine with Android Studio or an SDK already installed:

```bash
bash scripts/cloud/android-emulator-setup.sh
```

## Layout

| Path | What it is |
| --- | --- |
| `app/src/main/java/com/steven/nightlybudget/domain` | the money engine: targets, bills, splits, repeat rules |
| `.../data` | JSON store, backups, restore points |
| `.../ui` | Compose screens, dialogs, theme |
| `.../reminders` | notification shade card, widget, tile, alarms |
| `app/src/test` | 857 unit tests over the engine, store and rendered screens |
| `CHANGELOG.md` | every release, its versionCode, and what changed |
| `docs/` | the download page GitHub Pages serves, and the app icon and social preview it uses |

## License

MIT — see [LICENSE](LICENSE). The app is a budgeting aid, not financial advice, and comes with no
warranty.

## Security

[SECURITY.md](SECURITY.md) is the private disclosure route, and says what is deliberately not in
this repository: the release keystore and its passwords are untracked and read from repository
secrets by the release workflow only.
