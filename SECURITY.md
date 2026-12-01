# Security

Gig Budget keeps a driver's income, bills and balances in one JSON document on the phone. There is
no account, no server and no telemetry. The things worth protecting are therefore the document
itself, the optional encrypted backups, and the key the APK is signed with.

## Reporting a vulnerability

Please use GitHub's private reporting: **Security → Report a vulnerability** on this repository.
That opens a private advisory only the maintainer can see, instead of a public issue that describes
how to read someone's budget.

Include the app version (Settings → bottom of the screen), the Android version and device, and the
shortest steps that reproduce it. A proof of concept helps; a real budget file never does — please
do not attach one.

There is no bounty. Reports are read and answered as time allows, and a fix ships in the next
`versionCode`.

## In scope

- Reading or modifying the stored document without the app or the device's permission.
- Bypassing the app lock (`securityLockEnabled`).
- Weaknesses in the sealed backup format (`BackupSeal`), which is AES-GCM with a PBKDF2-derived key.
- A notification, widget, tile or recents thumbnail that shows budget figures while the app lock is
  on, or after the phone is locked.
- A dependency or build setting that would let a third party replace the signed APK.

## Out of scope

- Anyone with an unlocked phone and developer access reading the app's private storage. The app is
  local-first by design; the OS is the boundary.
- The Gemini coach sending the text or picture you explicitly ask it to send. That request is the
  only thing that leaves the device, and it goes to Google's API with the key you supplied.
- Losing the keystore. That is a release-management problem, documented in the README, not a
  vulnerability.

## What is deliberately not in this repository

The release keystore, its passwords and the generated `keystore.properties` are untracked and
ignored by `.gitignore`. The CI release job reads them from repository secrets. If you fork this and
build your own APK, generate your own key — an APK signed with a different key cannot update this
one.
