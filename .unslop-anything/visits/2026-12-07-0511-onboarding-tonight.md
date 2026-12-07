Dr. Unslopovich's diagnosis
Verdict: The target and shift-log path are specific to Gig Budget; importing a long earnings history is the one path that can build an oversized preview.
Stack: Native Android · Jetpack Compose · Android phones and wider layouts
Reviewed: First-run onboarding and the returning user's Tonight screen. Top tasks: set up the driving week and balances; check tonight's target and log a shift. Code only; the app was not run.
Score: 20/24 Outpatient · Task path 3 · Truth 4 · Native fit ~3 · States ~3 · Access ~3 · Specificity 4
Performance: Not profiled. Static lead: [ImportEarnings.kt:68,124] renders every parsed night in the vertically scrolling dialog. A long pasted history can create many rows at once. Use a lazy list or bounded preview while keeping the count and total visible, then profile scrolling on a phone.

Noticeable
- [ImportEarnings.kt:68,124] The earnings preview scrolls, but each parsed night is composed in a plain `Column`; long pasted histories can build a large UI tree. Use a lazy list or a bounded preview that retains the total and number of nights.

Minor
- [OnboardingScreen.kt:133-145] The three-part setup progress indicator is drawn as boxes with no progress semantics. A screen reader can hear the changing section heading, but not which step of three is active. Expose a state such as “Step 2 of 3.”
- [TonightScreen.kt:397-404] “Cash ride · the passenger paid you in the hand” is awkward copy for a frequent logging action. “Cash ride · passenger paid in cash” would say the same thing more plainly.

Ask first
- [BudgetApp.kt:288-303] The flexible app bar collapses the product name and next-shift line; the nightly target stays in the page content. Putting the target in the collapsing title would change the header hierarchy, so decide whether keeping the target visible while scrolling is worth that change before moving it.

Worth keeping
- [Theme.kt:18-20,271-280] The warm marigold, olive, teal, and fixed ink hero make the palette specific to the product while retaining dynamic color and the SYSTEM/LIGHT/DARK behavior in code.
- [BudgetApp.kt:288-303] The flexible app bar uses its title and subtitle slots for the app name and next shift. [Components.kt:266-292] The wavy progress indicator is reused for set-aside and pace figures with spoken labels.
- [OnboardingScreen.kt:47-80,151-160] First run collects the inputs the target calculation needs, validates them, and makes the three-step setup clear in the screen content.
- [TonightScreen.kt:363-432] Shift, food, spend, and cash-ride logging have direct actions on Tonight, and screenshot import is labeled as a separate path.

Not checked
- No emulator or phone screenshot was available. ADB could not start its local daemon in this environment (`could not install *smartsocket* listener: Operation not permitted`), so appearance, touch targets, safe areas, large text, and TalkBack order were not visually exercised.
- Performance was not profiled on a device.
- Slider drag commit: not applicable; no `Slider` or `RangeSlider` use was found in app source. Bottom-sheet open, dismiss, and height: not applicable; no bottom-sheet API use was found. Snackbar jump, light/dark/SYSTEM switching, and collapsing app-bar motion were not exercised on a device.
- No standing `.unslop-anything/chart.md` was present. Stack and brand decisions above were inferred from the source.
