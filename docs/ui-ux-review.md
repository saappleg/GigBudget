> Historical review. Current behavior is defined by the app and its tests.

# UI/UX review and feature ideas

A review of Gig Budget 11.66 (December 2026) done by six parallel passes — Tonight, Bills & Plan,
Money & Weeks, Settings & Coach, shell/widget/accessibility, and a product pass. This file is the
record of what was fixed, the open findings (none from this review remain), and the ideas worth
building next.

## 1. Fixed in this pass

Correctness and data safety:

- The launch-time daily restore point now writes on the background thread, so startup no longer
  does disk work before the first frame. Restore-point writes and their prune share one lock.
- Editing a bill kept its part payments and paused state (`ItemDialog` rebuilt the bill from
  scratch, so a part-paid bill asked for the full amount again).
- "Save balances" reports a failed save instead of claiming success, and cleared drafts only after
  the save lands. Unsaved balance drafts now survive sibling actions (spend, transfer, reconcile).
- Paying a bill records the budget night, not the calendar day, so the Pay button and the saved
  date agree between midnight and the cutoff.
- A fill-up defaults to the budget night, not the calendar day.
- The bill card counts only money-out events as payments (set-aside trims were counted too).
- Logging a spend or a fill-up now keeps the document from just before it as the last money move,
  so the Money tab's Undo card and the snackbar right after saving both put it back. The label
  names the move ("Spend · Toll · $5.00", "Fill-up · $40.00"), and a snackbar's Undo is tied to
  its own move: if another money move happened since, it does nothing instead of reversing the
  wrong one.
- A bill closed by skipping its last payment records that (`closedBySkip`, saved with the item), and
  the Settled items list says "skipped" instead of "paid" for it.

Navigation and state:

- System Back returns to Tonight from Coach, Settings, Bills, Plan, Money and Weeks instead of
  closing the app.
- Coach and Settings show a back button in the app bar instead of no-op Coach/Settings buttons.
- "Log shift", "Start shift" and "Log tip" launches switch to Tonight even when the app was left
  on another tab.
- The Gemini second opinion keeps its reply and in-flight request when the driver changes tabs.
- "Not now" on the close-out stays dismissed across tab switches until the night is logged;
  the flag lives in `BudgetApp` because Tonight leaves composition when another tab opens.
- The lock screen paints its own background and respects system bar insets, so it is readable
  when the app theme differs from the phone theme.
- The quick fare/tip pad follows the saved app theme.
- Mounted mode's fare date follows the budget night across the cutoff.
- Onboarding: system Back moves one step back, inputs survive process death, and the welcome step
  offers "Restore a backup" from the restore points kept on the phone. The "Clear all data" text
  points there.
- Tabs keep their place: a `SaveableStateHolder` in `BudgetApp` saves each tab's scroll position
  and open fold-outs while another tab is showing.

Settings and feedback:

- Changing the shift end while a shift runs now opens the "A shift is running" confirmation from
  the time picker too.
- Turning a notification switch on checks the real notification state, so it cannot switch on while
  Android still blocks the app.
- The Pro storefront ("Plan & options") and its "Preview Pro" switch are hidden in release builds
  until the gated features and billing exist. `Entitlements.ProFeature` and `ProGate.kt` stay as
  the seam; debug builds keep the switch for testing.
- The "Instant" payout chip is disabled while weekly money is pending, matching the existing hint.
- The health check re-reads the phone when the driver returns from an Android settings page.
- A Plaid connection error shows inside the dialog instead of in a snackbar behind it.

Copy and layout:

- Tonight excludes paused bills from Upcoming and cost-only nights from Recent nights; the Quick
  log button no longer covers the last card's actions.
- The Quick log menu is now a Material `DropdownMenu` anchored to its button: it opens in its own
  focus window, so a screen reader reads only the menu items, Back closes it, and a tap outside
  dismisses it. The fake full-screen scrim button is gone.
- Cold start no longer flashes the phone's theme on Android 12+: the saved choice is given to
  Android through `UiModeManager.setApplicationNightMode`, so the system splash screen and starting
  window use the app's palette, and the window background is painted from the app's palette in
  `onCreate` as well. On Android 8–11, which has no per-app system switch, only the window colour
  is corrected; the brief system starting window still follows the phone. On Android 12+ the
  choice also reaches the app's notification and widget colours, which read the app's night
  configuration.
- Plan has one nights-off tool: the "Nights off" card takes a single night or a range, prices it
  before it is taken, and can take it off, clear planned days, drive one planned day back on, or
  restore a skipped day. The separate "What if I take a night off" card, the time-off card in Plan
  preferences and the What-if "Skip tonight" toggle are gone. What-if now previews an added bill
  only; the seven-day strip keeps its per-day Skip (with recalculation preview), Restore, Drive and
  Not off actions.
- Weeks' week overview is no longer read-only: a "Missing log", "Planned" or "Tonight" row opens
  the shift dialog already set to that date.
- Copy names the real tabs and controls ("Money", "Bills", the + button) and the privacy text names
  the Plaid bank link. Shift reminder switch label matches its title; "set on Plan" replaces
  "selected above".
- "Show the math" dates the bill window from the target's real window end.
- The close-out preview is titled "What logging this leaves".
- History keeps "Driving days", "Save a point" and "Save this week as a statement" visible when next
  week asks $0.00, and the empty weeks message no longer blames a filter that is not applied.
- Plan's goals and quests get Undo on removal, and a quest can go down by one. A $0 quest bonus
  is rejected.
- Bills: "Held" replaces the clipped "Held $1,250.00" button label (the amount is on the line
  above), and "Skip next" offers Undo.
- Compare balances and the two backup-funds dialogs scroll at large font sizes; the Move money
  dialog no longer starts with a hidden destination and an error the driver did not cause.
- Offer pad marks out-of-range minutes and pickup minutes as errors and says why.
- Additions: the Quick log menu has "Add a tip"; Recent nights has "Log your first shift";
  Tonight's "Review payouts" opens Money with the pending payouts panel expanded (one visit
  only, and it unfolds the panel even if an earlier visit left it collapsed); the onboarding
  welcome step restores a kept backup; and quests can go down by one.

## 2. Confirmed findings left for later

None from this review remain open. All eight findings above are fixed. Interactive behaviour was
checked by code review, unit tests and rendered screenshots — not yet by a device or emulator pass.

## 3. Feature ideas

Sized roughly: S = a day or two, M = several days, L = a week or more. All of them build on data
the app already stores.

1. **Quarterly tax pack (M).** One file per quarter for a preparer: gross, tips, business miles,
   gas, repairs, tyres, insurance and tax held back. Builds on `Tax.kt`, `Miles.kt` (`Mileage.split`),
   `CarLedger.kt`, `Statement.kt` and the existing `ProFeature.TAX_EXPORT` /
   `MILEAGE_DEDUCTION` seam. Risk: keep the driver's own rate — never guess a mileage rate or
   bracket; keep actual car costs separate from the mileage deduction; record "paid on" so the
   tax envelope stops asking after an early payment.
2. **What if I add a night or an hour? (S).** Extend the existing What-if card beyond adding a
   bill: pick an extra date (via `drivenAnyway`) or add an hour to scheduled shifts and see
   the week's target and hours change. Risk: use observed per-hour evidence only; say "not enough
   history yet" instead of inventing a rate.
3. **Next payout estimate (S–M).** Show what each weekly app is expected to deposit and when,
   beside the existing payout history. Builds on `PayoutCheck.kt`, `pending`, `payoutTiming` and
   `Projection.kt`. Risk: payout cutoffs differ per platform; never count pending money twice;
   show it as an estimate with the last four weeks' gap as context.
4. **Service-due tracker (S–M).** The app already reads odometer figures from fill-ups and
   close-outs (`Odometer.kt`) and logs repairs (`CarCostKind.SERVICE`, `TYRES`, `INSURANCE`). Let
   the driver set an interval and last service reading, then show "oil change in about 400 miles,
   since the Nov 20 fill-up". Risk: readings can be sparse — always date the estimate and let the
   driver set every interval.
5. **Live offer bar (M).** Fold tonight's remaining target into the offer floor while the clock
   runs: remaining ÷ hours left, beside the saved $/mi, $/hr and pickup limits. Builds on
   `Pace.kt`, `TimeToTarget.kt`, `Coach.advice` and the mounted offer panel. Risk: only while the
   target is unmet and the clock runs; explain it as remaining ÷ hours; never imply unsafe driving.
6. **Measured cost per mile (M).** Compare the Settings wear estimate with what the driver's own
   logged repairs, tyres and insurance actually cost per mile driven. Builds on `CarLedger.kt`,
   `Vehicle.wearPerMileCents`, `Fuel.summary` and `BreakEven.kt`. Risk: small samples distort;
   show it as a second reading, never silently change existing stats; do not count fuel twice.
7. **Payout import from pasted text or a screenshot (S).** Landed payouts are typed by hand in
   `PayoutDialog`, while offers, earnings and fuel receipts already read on-device text
   (`ReceiptScanner`, `ShiftScanner`, `EarningsImport`). Add the same review-first import there.
   Risk: statement formats vary — always open prefilled fields for confirmation.
8. **Fill-up and costs on the mounted pad (S).** A collapsed "Fill-up / cost" panel on Mounted
   reusing the Money fill-up dialog, for the pump and tolls without leaving the big-number screen.
   Risk: the pad is dense; keep it collapsed; respect the same-night gas rule so a pump receipt
   never charges twice.

Smaller ideas:

- A second Quick Settings tile, "Log a fare", opening `QuickEntryActivity` directly.
- "Share summary" on the close-out dialog (plain text `ACTION_SEND`).
- Settings search: type "cutoff", "Gemini" or "restore" and open the matching fold-out.
- Coach: a quick offer check that shows the verdict before saving anything ("Log it" optional).

## 4. Simplify or remove

- Put statements, CSV export and the tax pack under one "Reports" entry; keep backup and restore
  separate. (The three night-off tools were merged and the Pro storefront was hidden; both are
  done above.)
