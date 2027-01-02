# Gig Budget 11.80 audit

This review covers changes against main at d23ecd9, build 149. The application ID, signing identity and existing budget format remain unchanged. All examples and verification fixtures use synthetic data. The fixes are prepared for version 11.81, build 150.

## Corrections and regression coverage

| Area | Before and after | Main files | Tests |
| --- | --- | --- | --- |
| Dated funding | A $100 bill with $50 available previously asked for $100 on the next assigned night. It now asks for $50. With $100 available, the next night previously asked for $50 and now asks for $0. | `TargetEngine.kt`, `Tonight.kt`, `TargetAudit.kt` | `AuditRegressionTest`, `DeepAuditTest`, existing target and clock tests |
| Weekly totals and rates | The forward total now sums dated cash shortfalls. A $90 minimum over 11 hours rounds up from $8.18 to $8.19 per hour. Logged earnings remain a separate measure. | `TargetEngine.kt`, `Pace.kt`, `CoachPrompt.kt`, `Tonight.kt` | `AuditRegressionTest`, `ShiftLengthTest`, `TonightClockTest` |
| Payouts and spending | A $100 pending payout previously projected $200 on arrival. It now moves from $0 available to $100 once. Seven $20 daily charges protect all $140, leaving $0 safe to spend instead of $120. Pending funds cannot be used for payments or transfers. | `Projection.kt`, `Model.kt`, `BudgetRepository.kt`, `BalancesScreen.kt` | `AuditRegressionTest`, `DeepAuditTest`, `ShiftProjectionTest`, `PaceProjectionTest` |
| Bill dates and grace | An unpaid overdue bill remains visible. Zero or expired grace makes the unfunded remainder due on the next eligible shift. Active grace allows spreading. A $60 override with $20 paid leaves $40 on the current occurrence and $100 on the next. | `BillOccurrences.kt`, `BillStatus.kt`, `Horizon.kt`, `BillCalendar.kt`, `ItemsScreen.kt` | `AuditRegressionTest`, `DeepAuditTest`, existing calendar and target tests |
| Money entry | Input `12,50` previously became $1,250 and is now rejected. Valid grouped input such as `1,234.56` remains $1,234.56. Money editors keep drafts until save. | `Money.kt`, `Components.kt`, `Dialogs.kt` | `AuditRegressionTest`, `MoneyUndoTest`, existing money tests |
| Billing | Subscription and one-time products are queried separately. Purchase terms use the selected offer. Ownership is checked on foreground and after changes. Incomplete queries preserve existing access. | `PlayBilling.kt`, `Billing.kt`, `BillingTerms.kt`, `BudgetApp.kt`, `ProStorefront.kt` | `BillingTest`, `BillingTermsTest`, `EntitlementsTest` |
| Recovery and privacy | Setup saves together, failed money operations retain the prior state, undo is bound to a move, and imported data cannot change device access or lock settings. Reset keeps a recovery point. Permanent local erase requires typed confirmation. Locked widgets and notifications redact details. | `BudgetRepository.kt`, `DeviceAccess.kt`, `MainActivity.kt`, `QuickEntryActivity.kt`, `PrivateNotifications.kt`, `BudgetWidget.kt` | `SetupAuditTest`, `MoneyUndoTest`, `DeepAuditTest`, `LiveUpdateTest` |
| Alerts and checks | Multiple bill reminders retain handled occurrence keys. Nightly checks verify source balances, pending funds, grace and displayed targets. Scheduled and requested checks retain separate times. Diagnostic export is redacted. | `BillReminder.kt`, `BillReminderAlarm.kt`, `NightlyMathCheck.kt`, `TargetAudit.kt`, `Diagnostics.kt`, `Reminders.kt` | `DeepAuditTest`, `TargetAuditTest`, `NightlyMathCheckTest`, `ShadeTextTest` |
| Navigation and first run | Settings has nine task destinations and searchable controls. Pro requests are consumed once. Setup offers sealed-file restore and an optional first bill. Tonight labels the next target and current coverage separately, and exposes unpaid funded bills. | `SettingsNavigation.kt`, `SettingsSearch.kt`, `SettingsScreen.kt`, `OnboardingScreen.kt`, `SetupBillEditor.kt`, `TonightScreen.kt` | `DeepAuditTest`, `SetupAuditTest`, `SettingsNavigationFlowTest`, `ScreenshotRenderTest` |
| Save feedback | Failed imports, shift close-outs, tips, food, cash rides, expenses, payouts and reconciliation keep the previous document and retain the form where applicable. | `BudgetRepository.kt`, `AppActions.kt`, `BudgetViewModel.kt`, `Dialogs.kt`, screen callbacks | `ImportSaveTest`, `SetupAuditTest`, `MoneyUndoTest` |
| Release materials | Updated listing and privacy copy, screenshot generation, release tag checks and published-release protection. | `docs/`, `tools/make_listing_screenshots.py`, `.github/workflows/release.yml` | `ScreenshotRenderTest`, release build and manifest inspection |

## How to read the amounts

The nightly target is the gross amount assigned to a work night. The amount left to earn is the uncovered portion after applying available cash once. A bill can be fully funded and still be unpaid. Only recording a payment settles it. Grace extends the funding deadline, while an expired grace period puts the whole unfunded remainder on the next scheduled shift.

Calendar projections show the dates payments recur. The nightly plan assigns daily charges to scheduled driving nights, beginning with the last scheduled shift before the first due date. A skipped shift creates no additional driving-night charge. A repeat limit caps the number of payments. Safe to spend protects open bills, calendar renewals and scheduled gas and food allowances. Optional goals and estimated taxes are shown separately and are not automatically protected.

The app records scheduled and on-demand checks separately. Android can delay background work during power restrictions or when the app is stopped. The boundary alarm and hourly fallback recheck when the system permits, and Diagnostics shows the last recorded times.

Individual bill shares alone cannot establish a discrepancy. Compare the original and override amounts, payments, reserves, grace deadline and eligible dates in the local diagnostic before deciding whether a share is wrong. Keep that diagnostic private.

## Verification

The JVM suite passed 923 tests with no failures, errors or skips. Debug assembly, Android test assembly, debug lint and the release bundle build passed. Debug lint reported 231 warnings and 18 hints, with no errors. The largest groups were plural formatting, Kotlin extensions and state boxing. The connected suite passed all 16 tests on a disposable API 36 arm64 emulator, including every Settings search result and the real Pro navigation path. A fresh install and setup were also opened on the emulator at 360 dp.

The final build also includes a subsequent wording and date-input correction on the Bills and Money screens. The full JVM suite and build were rerun after that change. The connected suite was run immediately before it and remains to be rerun on the final build.

An in-place debug upgrade was rehearsed from d23ecd9 on the same emulator. A synthetic baseline budget and encrypted restore point were created through the original store. The updated app retained the live budget, opened the old restore point, restored its balance and bill, and created a before-restore copy. This covers one representative snapshot and the debug signing identity.

The listing screenshots use synthetic Compose renders from the JVM test host. The earlier Tonight image mixed the current night's headline with the next target's amount. The new screen labels the next target and its coverage separately. The Weeks screenshot now shows the account activity total and warns when older history may be incomplete. These renders do not establish physical-device accessibility or Play Store behavior.

The audit bundle was built locally and is unsigned. The resolved Billing library is 8.3.0. The merged release manifest includes the Billing permission and targets API 36 for `com.steven.nightlybudget`. No Play Console settings, production products or signing material were changed. The GitHub release workflow builds and verifies the signed 11.81 bundle.

On this workspace, the unsigned bundle and its checksum are in `app/build/local-audit-11.80/`. Local test XML, lint, the merged manifest, dependency resolution and upgrade evidence are in `reports/gig-budget-11.80-local-audit/`. These generated outputs are ignored by Git.

## Manual checks still required

Follow [Play and device verification](play-internal-testing.md) with a disposable budget and a licensed test account. Verify purchase, cancellation, pending, refund, expiry, restore and acknowledgement on Play. Run the connected suite on a phone. Check TalkBack, large text, keyboard overlap, notification permission, lock behavior, landscape and both languages on a device. Verify live support and privacy URLs and the current Play declarations. The owner must supply a monitored support address.
