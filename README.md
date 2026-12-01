# Gig Budget

Android budgeting app for rideshare drivers: every bill becomes a per-shift target, split across
the days you actually drive before it is due. Kotlin + Compose + Material 3, minSdk 26,
compileSdk 37 (minor 2), targetSdk 36. Install id `com.steven.nightlybudget`.

## Build and run

```bash
bash scripts/verify.sh          # build, run the unit suite, install on the emulator, launch, screenshot
```

That is the whole loop. Evidence lands in `reports/` (Gradle log, JUnit XML, test count) and the
APK is copied to `dist/GigBudget-<version>-build<code>-debug.apk`, and the intermediates are cleaned
at the end, so the worktree sits at about 38 MB instead of 255 MB.

Individual pieces:

```bash
bash scripts/emulator.sh start | wait | shot FILE | stop
```

`verify.sh` is the only build entry point; it does the build, the suite and the install.

`scripts/env.sh` is sourced by all of them and finds the SDK and a JDK 21 wherever they live
(`~/Library/Android/sdk` on macOS, `~/android-sdk` on Linux).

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
| `app/src/test` | 531 unit tests over the engine, store and rendered screens |
| `CHANGELOG.md` | every release, its versionCode, and what changed |
