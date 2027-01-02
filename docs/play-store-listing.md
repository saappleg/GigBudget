# Google Play listing and release checklist

A working checklist to put Gig Budget on Google Play. Facts here come from this repository
(`app/build.gradle.kts`, the manifest, `domain/Billing.kt`, `SECURITY.md`, `docs/`). Items marked
**verify** need a check in Play Console or against current Play policy at submission time.

## 1. Store listing draft

- **App name:** Gig Budget
- **Application ID:** `com.steven.nightlybudget` (ask before first upload: it can never change)
- **Category:** Finance
- **Contact email:** Owner must supply a monitored support email before submission.
- **Privacy policy URL:** `https://saappleg.github.io/GigBudget/privacy.html` — the page is
  `docs/privacy.html` in this repo, which GitHub Pages serves from `docs/`. **verify** that Pages is
  enabled for `main` → `/docs` before submission.

**Short description** (80 characters max, 70 used):

> Shift budget for rideshare drivers: bills, targets, hours and payouts.

**Full description** (4000 characters max):

> Gig Budget turns the bills you owe into a target for each shift you drive.
>
> Bills are planned across eligible driving days before their deadlines. Overdue bills without an
> active grace period stay due until paid. Open the app
> and Tonight shows what is still needed, what is covered, what is left and what one hour of the
> shift has to pay. Start the shift clock and the same figure stays in the notification shade, on
> the home-screen widget and on a Quick Settings tile.
>
> **What the app does**
> - Tonight: tonight's target, covered and remaining, the per-hour pace, a quick log for fares,
>   tips, spends and fill-ups, a home-screen widget, a live notification and an app lock.
> - Money: cash, bank, Uber, Lyft and added gig-app balances; pending payouts; a payout check
>   with each app on its own payout day, a next-payout estimate and payout import from pasted
>   text or a screenshot; auto-transfer rules on landed payouts; fill-ups, the car ledger and
>   savings goals.
> - Plan: the driving week, nights off, bills, goals and quests, and a What-if preview for an
>   added bill, an extra night or an extra hour.
> - Weeks and History: a week timeline that opens the shift log for any date, missing-log
>   checks, weekly and period statements, per-hour and per-platform rates, measured cost per mile
>   and a service-due tracker.
> - Coach: the offer floor (minimum $/mile, $/hour and pickup minutes), offer checks from typed
>   numbers or a screenshot, and an optional second opinion from Gemini using your own API key.
> - Tax: a hold-back envelope at your own rate, a quarterly tax pack with CSV export, a mileage
>   log, a driver-set-rate mileage deduction and a 1099-K check for every gig app.
> - Reminders: shift, missing-log, payout-day and tax-deadline reminders; the app is available
>   in English and Spanish.
> - Car: fuel and mileage, wear cost, repairs, tyres and insurance.
>
> **Your data stays on the phone**
> There is no Gig Budget account, no ad network and no analytics. Budget data is stored on the
> phone and is not collected by us. Android's own backup is off instead; you can save an encrypted
> copy to a folder you choose, on a weekly schedule or on demand, and test that the copy opens.
> The optional Gemini coach sends data only when you set it up and ask for it. A private Plaid
> bank connection, when already configured on the phone, sends data only when you refresh it. The
> privacy policy explains what each one sends.
>
> **Pro plans**
> Optional Pro plans are sold through Google Play and unlock three working options: a quarterly
> tax export CSV, a scheduled encrypted backup copy to a folder you choose, and a mileage
> deduction at the cents per mile you set. Settings shows the plans and the price Google Play
> gives for your account before you buy.
>
> Gig Budget is a budgeting aid, not financial, tax or legal advice.

## 2. Graphics checklist

| Asset | Requirement | Status |
| --- | --- | --- |
| App icon | 512 × 512 PNG, 32-bit | `docs/icon.png` exists and is 512 × 512 |
| Feature graphic | 1024 × 500 PNG or JPEG, no transparency | `docs/feature-graphic.png` — 1024 × 500, 24-bit RGB, drawn by `tools/make_feature_graphic.py` |
| Phone screenshots | 2–8 images, 16:9 or 9:16, min 320 px | `docs/screenshots/01-tonight.png` … `05-coach.png` — 1080 × 1920 (9:16) PNGs composed by `tools/make_listing_screenshots.py` from the real Compose screens rendered by `ScreenshotRenderTest` on the JVM test host. They are renders, not device captures: **replace them with captures from a phone or emulator before submission** (`adb exec-out screencap -p`), keeping the same five screens and order |
| Tablet screenshots | optional | skip unless a tablet layout is checked |
| 7-inch / 10-inch | optional | skip |

## 3. Data safety form answers

Play asks what data the app collects or shares. Answer from the code, not from intent:

- **Budget data** (balances, bills, shifts, earnings, fill-ups, notes): stays on the phone in one
  local file. Not collected, not shared. Android backup is off (`allowBackup="false"`).
- **Plaid bank link** (optional, off until the driver sets up a Worker URL and gate token):
  Plaid Link collects the bank login and account data from the driver. The app sends a link-token
  request, the public token and the encrypted-on-device Item access token to the Worker URL the
  driver configured (HTTPS). The Worker forwards them to Plaid and keeps no access tokens.
  Account names, masks and balances are stored in an Android Keystore-encrypted file on the
  phone, apart from the budget document and exports. No transaction history is requested; the
  Worker calls only `/accounts/balance/get`. The Plaid SDK's own data collection must be declared
  — **verify** against Plaid's current Play Data Safety guidance (likely "Financial info: bank
  account info", collected by Plaid for app functionality, not by the developer).
- **Gemini coach** (optional, off until the driver pastes their own Gemini API key): tapping the
  second-opinion button sends one HTTPS request to `generativelanguage.googleapis.com` with the
  prompt built by `CoachPrompt.build` — tonight's minimum, gas and food allowance, bills due in
  the funding window, nights left this week, the week's target and per-night figure, typical shift
  length and start time, and the offer floor. No balances, bill names, notes or account details.
  Offer screenshots are read on the phone by ML Kit; the text is not sent to Gemini unless the
  driver taps the coach button. The API key is stored encrypted on the phone. Declare as
  "App activity / other" or the closest category — **verify** the wording Play expects for a
  user-supplied third-party API.
- **Crash and problem logs**: `AppLog` and `Diagnostics` write local files and clipboard text
  only. Nothing is uploaded automatically. Not collected.
- **Backups**: sealed with AES-GCM and a PBKDF2 key from the driver's passphrase, written to a
  folder the driver picks through Android's folder picker (`BackupFolder`). Not sent to the
  developer. Not collected.
- **Purchases**: Pro purchases are processed by Google Play Billing; the app stores only the
  tier, unlocked features and trial end, not payment details. Play handles the purchase data.
- **Data deletion:** there is no account. Settings → Backup & data offers a reversible budget
  reset and a separate permanent local erase. External backups and Play purchases remain.
  Verify the account-deletion declaration in Play Console.
- **Ads:** no ad SDK. Declare "No ads".
- **Security practices:** data is encrypted in transit (HTTPS for Plaid Worker and Gemini) and
  at rest only where described above. The developer cannot access budget data.

## 4. Permissions declaration

| Permission | Why the app asks | Notes |
| --- | --- | --- |
| `INTERNET` | Optional Gemini request, optional Plaid Worker request, Play Billing | No developer server; not used otherwise |
| `POST_NOTIFICATIONS` | Shift reminder, missing-log nudge, live "tonight's floor" card, pace alert | Runtime permission on Android 13+; the app checks real state before switching a reminder on |
| `POST_PROMOTED_NOTIFICATIONS` | Lets Android 16 promote the ongoing live card | Ordinary permission, not runtime |
| `RECEIVE_BOOT_COMPLETED` | Re-arm reminders, alarms and backups after a reboot | No user data leaves the phone |
| `SCHEDULE_EXACT_ALARM` | Exact wake-up for the nightly reminder | Special app access; falls back to an inexact alarm when denied. Explain this in the Play declaration for exact alarms |

No location, contacts, camera, microphone or storage permissions. Photos (offer or payout
screenshots) use Android's picker; backups use the system folder picker.

## 5. Pro products to create in Play Console

Create these product IDs exactly; they must match `domain/Billing.kt`:

| Product ID | Type | Notes |
| --- | --- | --- |
| `pro_monthly` | Subscription | One auto-renewing base plan, active |
| `pro_yearly` | Subscription | One auto-renewing base plan, active |
| `pro_lifetime` | In-app product (one-time) | Non-consumable; grants Pro plus every `ProFeature` outright |

Testing notes:

- Create an **internal testing** release first, install from Play on a licensed test account
  (or use a test card), then open Settings → Plan & options.
- The storefront shows "Not configured" when Play answers with no matching products, and
  "Unavailable" when Play Store is missing or outdated. The stored entitlement is left untouched
  in both cases.
- Pending purchases (for example cash payment in a store) grant nothing until Play reports them
  purchased. "Restore purchases" re-queries Play.
- Play purchase records do not report a trial-end timestamp. The app does not infer one and
  keeps an existing trial end only while a subscription is active.

## 6. Release steps

1. Bump `versionCode` (must go up for every Play upload) and `versionName` in
   `app/build.gradle.kts`; add the `CHANGELOG.md` row.
2. Push a `v*` tag (or run the Release workflow with `release_tag = v<versionName>`). The workflow
   checks the signing certificate, builds the signed APK and AAB and attaches them to a draft
   GitHub release.
3. Download `GigBudget-<version>-build<code>.aab` from the draft release.
4. In Play Console: create the app (Finance), enroll in Play App Signing (keep the upload key in
   `KEYSTORE_*` repository secrets), upload the AAB to an **internal testing** track, add testers.
5. Fill the main store listing (section 1), graphics (section 2), data safety (section 3),
   permissions and exact-alarm declarations (section 4), content rating, target audience and the
   financial-features declaration (**verify** current Play rules for budgeting apps).
6. Promote internal → closed → open testing → production once the checks pass.

Current build in this tree: versionName `11.81`, versionCode `150`.

## 7. Open gaps

- **In the repository:** the privacy policy page (`docs/privacy.html`), the feature
  graphic (`docs/feature-graphic.png`), the listing screenshots (`docs/screenshots/`, composed from
  rendered app screens — replace with device captures when one is available) and the updated
  download page (`docs/index.html`).
- **Play Console setup** is the one part that cannot be done from this repository: app entry,
  the three products, data safety, content rating, testing track and a licensed test account.
  Publish `docs/` with GitHub Pages first, then paste the privacy policy URL above.
- **Phone pass and Play internal test:** install the signed AAB on a real phone, check the
  payout/tax reminders, Spanish locale, Pro gates and the five main tabs, then upload to the
  internal testing track. Neither can be done from this repository.
- **Emulator check:** the local audit passed 16 instrumented tests on an API 36 arm64 emulator.
  Check Spanish and the remaining device flows on a real phone before submission.
- **Public Plaid launch path:** the bank-link card is hidden in release builds unless a phone
  already saved the private connection. Per-user auth, server-side token ownership, consent
  revocation, Plaid Production approval and monitoring are listed in `docs/bank-balance-sync.md`
  and remain open before a public launch.
- **Verify** the Plaid SDK and Play Billing data-safety declarations and the exact-alarm
  declaration wording against current Play policy.
- **Verify** the `targetSdk = 36` requirement at submission time (the repo's Settings card warns
  that Play requires a target within one year of the latest Android release).
- **Verify** the app name "Gig Budget" is free on Play before purchase of any listing art.
