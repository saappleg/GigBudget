# Material 3 and accessibility review

Review date 2027-01-02. The review covers the Android Compose app, its named dialogs and
its system surfaces. Scores below are provisional source-review estimates. They are not
device certification or measured frame timings.

## Guidance and approach

The review used [Material 3](https://m3.material.io/),
[Android's Material 3 guidance](https://developer.android.com/develop/ui/compose/designsystems/material3),
[adaptive navigation](https://developer.android.com/develop/adaptive-apps/guides/build-adaptive-navigation),
[foldable guidance](https://developer.android.com/develop/adaptive-apps/guides/foldables/make-your-app-fold-aware),
and [Compose accessibility guidance](https://developer.android.com/develop/ui/compose/accessibility/api-defaults).
An independent agent reviewed the app and identified the unwired backdrop effects, fixed
bottom navigation, missing section headings, and undersized controls.
[Material 3 Frosted](https://github.com/marodriguezd/material-3-frosted/tree/39cea435c49a48f285f93046b0c68172a0b7189f)
supplied the audit rubric and glass placement guidance.

Gig Budget uses Material 3 Expressive, a branded light and dark palette, semantic color roles,
shared typography and shapes, and edge-to-edge layouts. Wallpaper colors are optional on
Android 12 and newer. Widgets and notifications retain the branded palette. App bars and the
compact navigation dock use a Haze backdrop when supported. Solid surfaces are used when
reduced transparency is enabled, on older Android versions, and on low-memory devices.
Content cards remain opaque.

## Changes and remaining verification

| Finding | Resolution |
| --- | --- |
| The app bars did not sample the scrolling page | The page is the Haze source and the bars are siblings. Lists retain padding to keep their first and last items reachable. |
| The same bottom dock appeared at every width | A navigation rail appears at 600dp and above. At large font scales on compact windows, a labeled destination menu replaces the crowded dock. |
| Separating folds could cross controls | WindowManager reports folds and hinges. The main activity keeps its content within the largest unobscured pane. |
| Section headings and custom progress needed semantics | Shared section headings, the app title, and the Tonight coverage track expose accessibility information. |
| Some controls and forms were difficult at large text sizes | Shared form headers and refresh controls use 48dp targets. Dialog bodies and time pickers can scroll while actions remain visible. |
| Appearance choices were incomplete | Wallpaper colors and reduced transparency are persisted and searchable under Appearance. |

The app uses the existing centered single-column content layout on wide windows. A true
two-pane list and detail layout remains a possible improvement. The fold fallback currently
leaves the other pane unused.

Before a release, verify TalkBack traversal, keyboard navigation, 200% text, both themes,
wallpaper colors, reduced transparency, and system animation scale zero on real devices.
Test a separating fold in both orientations. Measure scrolling frame timing and inspect
glass contrast on a mid-range Android device. JVM screenshots exercise the opaque fallback,
so they cannot verify GPU blur.

## Reading the matrix

The columns are color, typography, shape, motion, depth, components, layout, navigation,
glass, accessibility, performance, and platform readiness. A score of 8–10 indicates a
strong source implementation, 7 indicates a follow-up check, 4–6 indicates a gap, and 1–3
indicates a broken pattern. Zero means the dimension does not apply. Performance scores
describe code-review risk only. Frame timing has not been measured. Accessibility and
platform scores still require device testing.

## Main screens

| Screen | Color | Type | Shape | Motion | Depth | Components | Layout | Nav | Glass | A11y | Perf | Platform | Review focus |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| [Tonight](../app/src/main/java/com/steven/nightlybudget/ui/Tonightscreen.kt#L110) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 7 | 8 | Coverage now has progress semantics and refresh has a 48dp target. |
| [Bills](../app/src/main/java/com/steven/nightlybudget/ui/ItemsScreen.kt#L51) | 8 | 8 | 8 | 8 | 8 | 8 | 7 | 8 | 8 | 7 | 7 | 8 | Check long bill names, status announcements and edit actions at 200% text. |
| [Plan](../app/src/main/java/com/steven/nightlybudget/ui/PlanScreen.kt#L88) | 8 | 8 | 8 | 8 | 8 | 8 | 7 | 8 | 8 | 7 | 7 | 8 | Check the forecast and its text alternatives on a narrow screen. |
| [Money](../app/src/main/java/com/steven/nightlybudget/ui/BalancesScreen.kt#L85) | 8 | 8 | 8 | 8 | 8 | 8 | 7 | 8 | 8 | 7 | 7 | 8 | Forms scroll. Check account names and the keyboard together. |
| [Weeks](../app/src/main/java/com/steven/nightlybudget/ui/HistoryScreen.kt#L91) | 8 | 8 | 8 | 8 | 8 | 8 | 7 | 8 | 8 | 7 | 7 | 8 | Check chart reading order and the week actions with TalkBack. |
| [Coach](../app/src/main/java/com/steven/nightlybudget/ui/CoachScreen.kt#L89) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 7 | 7 | 8 | Check import and loading feedback with a screen reader. |
| [Settings](../app/src/main/java/com/steven/nightlybudget/ui/SettingsScreen.kt#L171) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 7 | 7 | 8 | Appearance controls are searchable and use labeled switches. Check the search and focus order. |
| [Onboarding](../app/src/main/java/com/steven/nightlybudget/ui/OnboardingScreen.kt#L77) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | The setup flow scrolls and wraps at large text sizes. Check restore and keyboard focus. |
| [Mount mode](../app/src/main/java/com/steven/nightlybudget/ui/MountedScreen.kt#L81) | 8 | 8 | 8 | 8 | 8 | 8 | 7 | 8 | 0 | 7 | 7 | 8 | Check the large-number layout in landscape and with system text enlarged. |
| [Quick entry](../app/src/main/java/com/steven/nightlybudget/QuickEntryActivity.kt#L190) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | The form scrolls. Check keyboard and chip focus on a small display. |
| [Lock screen](../app/src/main/java/com/steven/nightlybudget/MainActivity.kt#L431) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | The screen scrolls when credential help needs more room. |

## Dialog inventory

Each row identifies a dialog call, including dialogs declared inside a screen. Scrollable form bodies keep actions reachable. Short confirmations and picker dialogs still need the large-text and TalkBack checks above.

| Dialog | Color | Type | Shape | Motion | Depth | Components | Layout | Nav | Glass | A11y | Perf | Platform | Review focus |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| [AddAccountDialog · AccountManager.kt:64](../app/src/main/java/com/steven/nightlybudget/ui/AccountManager.kt#L64) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [RenameAccountDialog · AccountManager.kt:186](../app/src/main/java/com/steven/nightlybudget/ui/AccountManager.kt#L186) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [CloseAccountDialog · AccountManager.kt:260](../app/src/main/java/com/steven/nightlybudget/ui/AccountManager.kt#L260) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [AutoTransferDialog · AccountManager.kt:332](../app/src/main/java/com/steven/nightlybudget/ui/AccountManager.kt#L332) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [BackupLimitSelector · BackupBalanceCard.kt:259](../app/src/main/java/com/steven/nightlybudget/ui/BackupBalanceCard.kt#L259) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [BackupAdvanceDialog · BackupBalanceCard.kt:303](../app/src/main/java/com/steven/nightlybudget/ui/BackupBalanceCard.kt#L303) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [BackupRepaymentDialog · BackupBalanceCard.kt:391](../app/src/main/java/com/steven/nightlybudget/ui/BackupBalanceCard.kt#L391) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [TransferDialog · BalancesScreen.kt:1283](../app/src/main/java/com/steven/nightlybudget/ui/BalancesScreen.kt#L1283) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [PendingCard · BalancesScreen.kt:1477](../app/src/main/java/com/steven/nightlybudget/ui/BalancesScreen.kt#L1477) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [ReconcileDialog · BalancesScreen.kt:1617](../app/src/main/java/com/steven/nightlybudget/ui/BalancesScreen.kt#L1617) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [CloseOutDialog · CloseOutDialog.kt:381](../app/src/main/java/com/steven/nightlybudget/ui/CloseOutDialog.kt#L381) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [CoachScreen · CoachScreen.kt:413](../app/src/main/java/com/steven/nightlybudget/ui/CoachScreen.kt#L413) | 8 | 8 | 8 | 8 | 8 | 8 | 7 | 8 | 0 | 7 | 7 | 8 | Verify text and picker fit at 200% |
| [ConfirmDialog · Dialogs.kt:110](../app/src/main/java/com/steven/nightlybudget/ui/Dialogs.kt#L110) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [ShiftDialog · Dialogs.kt:382](../app/src/main/java/com/steven/nightlybudget/ui/Dialogs.kt#L382) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [ShiftDialog · Dialogs.kt:897](../app/src/main/java/com/steven/nightlybudget/ui/Dialogs.kt#L897) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [FillUpDialog · Dialogs.kt:1008](../app/src/main/java/com/steven/nightlybudget/ui/Dialogs.kt#L1008) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [DueTimeDialog · Dialogs.kt:1279](../app/src/main/java/com/steven/nightlybudget/ui/Dialogs.kt#L1279) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [ItemDialog · Dialogs.kt:1364](../app/src/main/java/com/steven/nightlybudget/ui/Dialogs.kt#L1364) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [ReserveDialog · Dialogs.kt:1649](../app/src/main/java/com/steven/nightlybudget/ui/Dialogs.kt#L1649) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [PaymentDialog · Dialogs.kt:1782](../app/src/main/java/com/steven/nightlybudget/ui/Dialogs.kt#L1782) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [OfferDialog · Dialogs.kt:2011](../app/src/main/java/com/steven/nightlybudget/ui/Dialogs.kt#L2011) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [BlockDialog · Dialogs.kt:2285](../app/src/main/java/com/steven/nightlybudget/ui/Dialogs.kt#L2285) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [TipDialog · Dialogs.kt:2481](../app/src/main/java/com/steven/nightlybudget/ui/Dialogs.kt#L2481) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [FoodDialog · Dialogs.kt:2589](../app/src/main/java/com/steven/nightlybudget/ui/Dialogs.kt#L2589) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [SpendDialog · Dialogs.kt:2668](../app/src/main/java/com/steven/nightlybudget/ui/Dialogs.kt#L2668) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [ExpenseDialog · Dialogs.kt:2758](../app/src/main/java/com/steven/nightlybudget/ui/Dialogs.kt#L2758) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [StartShiftDialog · Dialogs.kt:2867](../app/src/main/java/com/steven/nightlybudget/ui/Dialogs.kt#L2867) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [CashRideDialog · Dialogs.kt:2940](../app/src/main/java/com/steven/nightlybudget/ui/Dialogs.kt#L2940) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [NightReceiptDialog · Dialogs.kt:3036](../app/src/main/java/com/steven/nightlybudget/ui/Dialogs.kt#L3036) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [VehicleDialog · Dialogs.kt:3321](../app/src/main/java/com/steven/nightlybudget/ui/Dialogs.kt#L3321) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [GoalDialog · Dialogs.kt:3496](../app/src/main/java/com/steven/nightlybudget/ui/Dialogs.kt#L3496) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [SkipNightDialog · Explanations.kt:76](../app/src/main/java/com/steven/nightlybudget/ui/Explanations.kt#L76) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [GeminiKeyDialog · GeminiCoach.kt:225](../app/src/main/java/com/steven/nightlybudget/ui/GeminiCoach.kt#L225) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [CarCostDialog · IdeaCards.kt:516](../app/src/main/java/com/steven/nightlybudget/ui/IdeaCards.kt#L516) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [PayoutDialog · IdeaCards.kt:771](../app/src/main/java/com/steven/nightlybudget/ui/IdeaCards.kt#L771) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [ImportEarningsDialog · ImportEarnings.kt:92](../app/src/main/java/com/steven/nightlybudget/ui/ImportEarnings.kt#L92) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [FareBlock · MountedScreen.kt:1151](../app/src/main/java/com/steven/nightlybudget/ui/MountedScreen.kt#L1151) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [OnboardingScreen · OnboardingScreen.kt:335](../app/src/main/java/com/steven/nightlybudget/ui/OnboardingScreen.kt#L335) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [OnboardingScreen · OnboardingScreen.kt:359](../app/src/main/java/com/steven/nightlybudget/ui/OnboardingScreen.kt#L359) | 8 | 8 | 8 | 8 | 8 | 8 | 7 | 8 | 0 | 7 | 7 | 8 | Verify text and picker fit at 200% |
| [OnboardingScreen · OnboardingScreen.kt:368](../app/src/main/java/com/steven/nightlybudget/ui/OnboardingScreen.kt#L368) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [PassphraseDialog · PassphraseDialog.kt:43](../app/src/main/java/com/steven/nightlybudget/ui/PassphraseDialog.kt#L43) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [PayoutImportDialog · PayoutImportDialog.kt:131](../app/src/main/java/com/steven/nightlybudget/ui/PayoutImportDialog.kt#L131) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [PlaidBankBalancesCard · PlaidBankBalancesCard.kt:438](../app/src/main/java/com/steven/nightlybudget/ui/PlaidBankBalancesCard.kt#L438) | 8 | 8 | 8 | 8 | 8 | 8 | 7 | 8 | 0 | 7 | 7 | 8 | Verify text and picker fit at 200% |
| [PlaidBankBalancesCard · PlaidBankBalancesCard.kt:473](../app/src/main/java/com/steven/nightlybudget/ui/PlaidBankBalancesCard.kt#L473) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [PlaidConnectionDialog · PlaidBankBalancesCard.kt:656](../app/src/main/java/com/steven/nightlybudget/ui/PlaidBankBalancesCard.kt#L656) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [SkipNightPreviewDialog · PlanScreen.kt:589](../app/src/main/java/com/steven/nightlybudget/ui/PlanScreen.kt#L589) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [QuestDialog · PlanScreen.kt:1306](../app/src/main/java/com/steven/nightlybudget/ui/PlanScreen.kt#L1306) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [ServiceEditDialog · ServiceDueCard.kt:209](../app/src/main/java/com/steven/nightlybudget/ui/ServiceDueCard.kt#L209) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [SettingsScreen · SettingsScreen.kt:2919](../app/src/main/java/com/steven/nightlybudget/ui/SettingsScreen.kt#L2919) | 8 | 8 | 8 | 8 | 8 | 8 | 7 | 8 | 0 | 7 | 7 | 8 | Verify text and picker fit at 200% |
| [SettingsScreen · SettingsScreen.kt:2956](../app/src/main/java/com/steven/nightlybudget/ui/SettingsScreen.kt#L2956) | 8 | 8 | 8 | 8 | 8 | 8 | 7 | 8 | 0 | 7 | 7 | 8 | Verify text and picker fit at 200% |
| [SettingsScreen · SettingsScreen.kt:3035](../app/src/main/java/com/steven/nightlybudget/ui/SettingsScreen.kt#L3035) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [SettingsScreen · SettingsScreen.kt:3067](../app/src/main/java/com/steven/nightlybudget/ui/SettingsScreen.kt#L3067) | 8 | 8 | 8 | 8 | 8 | 8 | 7 | 8 | 0 | 7 | 7 | 8 | Verify text and picker fit at 200% |
| [SettingsScreen · SettingsScreen.kt:3109](../app/src/main/java/com/steven/nightlybudget/ui/SettingsScreen.kt#L3109) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [SettingsScreen · SettingsScreen.kt:3218](../app/src/main/java/com/steven/nightlybudget/ui/SettingsScreen.kt#L3218) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [SettingsScreen · SettingsScreen.kt:3251](../app/src/main/java/com/steven/nightlybudget/ui/SettingsScreen.kt#L3251) | 8 | 8 | 8 | 8 | 8 | 8 | 7 | 8 | 0 | 7 | 7 | 8 | Verify text and picker fit at 200% |
| [SettingsScreen · SettingsScreen.kt:3315](../app/src/main/java/com/steven/nightlybudget/ui/SettingsScreen.kt#L3315) | 8 | 8 | 8 | 8 | 8 | 8 | 7 | 8 | 0 | 7 | 7 | 8 | Verify text and picker fit at 200% |
| [SettingsScreen · SettingsScreen.kt:3363](../app/src/main/java/com/steven/nightlybudget/ui/SettingsScreen.kt#L3363) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [ShiftWindowChangePreviewDialog · SettingsScreen.kt:3639](../app/src/main/java/com/steven/nightlybudget/ui/SettingsScreen.kt#L3639) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [CutoffChangePreviewDialog · SettingsScreen.kt:3750](../app/src/main/java/com/steven/nightlybudget/ui/SettingsScreen.kt#L3750) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |
| [WalkthroughDialog · Walkthrough.kt:35](../app/src/main/java/com/steven/nightlybudget/ui/Walkthrough.kt#L35) | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Scrollable content |

## System surfaces

| Surface | Color | Type | Shape | Motion | Depth | Components | Layout | Nav | Glass | A11y | Perf | Platform | Review focus |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| [Home widget](../app/src/main/java/com/steven/nightlybudget/widget/BudgetWidget.kt#L60) | 8 | 8 | 8 | 0 | 8 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Check launcher sizes and accessibility on a device. |
| [Live notification](../app/src/main/java/com/steven/nightlybudget/reminders/LiveTonight.kt#L51) | 8 | 8 | 0 | 0 | 0 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Check the system shade and its actions. |
| [Tonight tile](../app/src/main/java/com/steven/nightlybudget/reminders/TonightTileService.kt#L27) | 8 | 8 | 0 | 0 | 0 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Check the system tile and its launch behavior. |
| [Quick fare tile](../app/src/main/java/com/steven/nightlybudget/reminders/QuickFareTileService.kt#L20) | 8 | 8 | 0 | 0 | 0 | 8 | 8 | 8 | 0 | 7 | 7 | 8 | Check the quick-entry launch from the shade. |

## Verification order

The debug build and 943 JVM tests passed. Debug lint completed with no errors and
232 warnings. The new large-text instrumentation test compiled. No Android device or
emulator was connected, so instrumentation and live blur were not run.

1. Run the debug unit tests, lint and debug build. The screenshot tests cover compact, wide, dark and large-text layouts with opaque chrome.
2. On Android 12 or newer, scroll with glass enabled and reduced transparency enabled in turn. Check both themes and wallpaper colors.
3. Walk every tab, the destination menu, forms and lock flow with TalkBack and a keyboard. Test a separating fold and the system animation setting.
4. Measure frame timing while scrolling on a mid-range device. Review widget and notification layouts in their system hosts.
