package com.steven.nightlybudget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.steven.nightlybudget.data.BudgetStore
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.BudgetItem
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.FillUp
import com.steven.nightlybudget.domain.Goal
import com.steven.nightlybudget.domain.MoneyActivity
import com.steven.nightlybudget.domain.Offer
import com.steven.nightlybudget.domain.Policy
import com.steven.nightlybudget.domain.Recurrence
import com.steven.nightlybudget.domain.ScannedShift
import com.steven.nightlybudget.domain.Blank
import com.steven.nightlybudget.domain.Shift
import com.steven.nightlybudget.domain.ShiftWindow
import com.steven.nightlybudget.domain.TargetEngine
import com.steven.nightlybudget.ui.BudgetApp
import com.steven.nightlybudget.ui.MountedScreen
import com.steven.nightlybudget.ui.NoopActions
import com.steven.nightlybudget.ui.Tab
import com.steven.nightlybudget.ui.theme.NightlyBudgetTheme
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Renders the real screens at phone size with simulated status-bar / navigation-bar insets so the
 * inset handling can be inspected without a device (this VM has no KVM, so no emulator).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ScreenshotRenderTest {

    private val today = LocalDate.of(2026, 3, 2) // Monday

    private fun sampleState(): AppState {
        val base = Blank.state()
        val items = listOf(
            BudgetItem(
                id = "rent",
                name = "Rent",
                amountCents = 12000L,
                dueDate = Dates.key(today.plusDays(3)),
                recurrence = Recurrence.DAILY,
            ),
            BudgetItem(
                id = "phone",
                name = "Phone bill",
                amountCents = 6500L,
                dueDate = Dates.key(today.plusDays(10)),
                recurrence = Recurrence.MONTHLY,
                setAsideCents = 4000L,
            ),
            BudgetItem(
                id = "laundry",
                name = "Laundry",
                amountCents = 1400L,
                dueDate = Dates.key(today.plusDays(1)),
                recurrence = Recurrence.ONE_TIME,
            ),
            BudgetItem(
                id = "insurance",
                name = "Insurance",
                amountCents = 5000L,
                dueDate = Dates.key(today.plusDays(5)),
                recurrence = Recurrence.ONE_TIME,
                setAsideCents = 5000L,
            ),
            BudgetItem(
                id = "savings",
                name = "Savings goal",
                amountCents = 10700L,
                dueDate = null,
                recurrence = Recurrence.ONE_TIME,
            ),
        )
        val shifts = listOf(
            Shift("last-night", Dates.key(today.minusDays(1)), uberCents = 8400L, lyftCents = 3125L,
                gasCents = 3000L, foodCents = 1044L, note = "Late run, ended 2:40am"),
            Shift("friday", Dates.key(today.minusDays(3)), uberCents = 9800L, lyftCents = 2400L, gasCents = 2600L),
            Shift("saturday", Dates.key(today.minusDays(2)), uberCents = 12100L, lyftCents = 1850L, gasCents = 2400L),
            Shift("tuesday", Dates.key(today.minusDays(6)), uberCents = 5600L, lyftCents = 1900L, gasCents = 3100L),
        )
        val activity = shifts.map { shift ->
            val date = requireNotNull(Dates.parse(shift.date))
            MoneyActivity(
                id = "activity-${shift.id}",
                recordedAtMillis = date.atTime(22, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
                description = "Sample shift",
                changes = mapOf(Account.UBER to shift.uberCents, Account.LYFT to shift.lyftCents) +
                    mapOf(Account.CASH to -(shift.gasCents + shift.foodCents)),
            )
        }
        return base.copy(
            settings = base.settings.copy(onboarded = true),
            items = items,
            balances = mapOf(
                Account.CASH to 2_000L,
                Account.BANK to 4_550L,
                Account.UBER to 6_200L,
                Account.LYFT to 1_875L,
            ),
            shifts = shifts,
            activity = activity,
            offers = sampleOffers(),
        )
    }

    private fun sampleOffers(): List<Offer> {
        val tonight = Dates.key(today)
        val lastNight = Dates.key(today.minusDays(1))
        return listOf(
            Offer("of-1", tonight, Account.UBER, 1_850L, 68, 26, 7, accepted = true),
            Offer("of-2", tonight, Account.LYFT, 1_200L, 95, 32, 9, accepted = true),
            Offer("of-3", tonight, Account.UBER, 700L, 38, 14, 6, accepted = false),
            Offer("of-4", lastNight, Account.UBER, 2_650L, 120, 41, 10, accepted = true),
            Offer("of-5", lastNight, Account.LYFT, 950L, 88, 29, 12, accepted = false),
            Offer("of-6", lastNight, Account.UBER, 1_500L, 72, 26, 4, accepted = true),
            Offer("of-7", lastNight, Account.LYFT, 600L, 55, 22, 8, accepted = false),
            Offer("of-8", lastNight, Account.UBER, 2_100L, 105, 33, 6, accepted = true),
            Offer("of-9", lastNight, Account.LYFT, 1_100L, 60, 24, 14, accepted = false),
            Offer("of-10", lastNight, Account.UBER, 1_750L, 80, 30, 5, accepted = true),
        )
    }

    @Test
    @Config(qualifiers = "w840dp-h1000dp-xhdpi")
    fun renderTabletNavigation() {
        render("tonight-tablet", Tab.TONIGHT, dark = false, statusBarDp = 24, navBarDp = 24)
    }

    @Test
    fun renderMaximumFontScaleNavigation() {
        render(
            "tonight-max-font", Tab.TONIGHT, dark = true,
            statusBarDp = 24, navBarDp = 24, fontScale = 2f,
        )
    }

    @Test
    @Config(qualifiers = "w411dp-h2100dp-xxhdpi")
    fun renderCoachTall() {
        render("coach-tall", Tab.COACH, dark = false, statusBarDp = 24, navBarDp = 24)
    }

    @Test
    @Config(qualifiers = "w411dp-h2900dp-xxhdpi")
    fun renderCoachDark() {
        render("coach-dark", Tab.COACH, dark = true, statusBarDp = 24, navBarDp = 24)
    }

    @Test
    @Config(qualifiers = "w411dp-h1200dp-xxhdpi")
    fun renderCoachEmpty() {
        val state = sampleState().copy(offers = emptyList(), shifts = emptyList())
        render("coach-empty", Tab.COACH, dark = false, statusBarDp = 24, navBarDp = 24, state = state)
    }

    @Test
    fun renderOfferDialog() {
        captureDialog("offer-dialog") {
            com.steven.nightlybudget.ui.OfferDialog(
                initial = null,
                defaultDate = today,
                policy = Policy(120L, 2_200L, 8),
                platforms = Account.GIGS,
                onDismiss = {},
                onSubmit = {},
            )
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h1400dp-xxhdpi")
    fun renderPlanTall() {
        render("plan-tall", Tab.PLAN, dark = false, statusBarDp = 24, navBarDp = 24)
    }

    @Test
    @Config(qualifiers = "w411dp-h1100dp-xxhdpi")
    fun renderNightsOffCard() {
        captureScreen("plan-nights-off") {
            Box(Modifier.fillMaxSize().padding(16.dp)) {
                com.steven.nightlybudget.ui.NightsOffCard(
                    state = sampleState(),
                    today = today,
                    actions = NoopActions,
                )
            }
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h1400dp-xxhdpi")
    fun renderItemsTall() {
        render("items-tall", Tab.ITEMS, dark = false, statusBarDp = 24, navBarDp = 24)
    }

    @Test
    @Config(qualifiers = "w411dp-h1400dp-xxhdpi")
    fun renderLateBillCatchUp() {
        // Rent was due two days ago: the six coming nights carry it, not one $600 night.
        val base = sampleState()
        val late = BudgetItem(
            id = "late-rent",
            name = "Rent",
            amountCents = 60_000L,
            dueDate = Dates.key(today.minusDays(2)),
            recurrence = Recurrence.MONTHLY,
        )
        render(
            name = "tonight-catch-up",
            tab = Tab.TONIGHT,
            dark = false,
            statusBarDp = 24,
            navBarDp = 24,
            state = base.copy(items = base.items + late),
        )
    }

    @Test
    @Config(qualifiers = "w411dp-h2900dp-xxhdpi")
    fun renderPinnedAndGrace() {
        // A renewal is earned whole on one night, and the insurance bill is inside its grace period.
        val base = sampleState()
        val renewal = BudgetItem(
            id = "renewal",
            name = "Registration renewal",
            amountCents = 48_000L,
            dueDate = Dates.key(today.plusDays(12)),
            recurrence = Recurrence.ONE_TIME,
            pinnedNight = Dates.key(today.plusDays(5)),
            graceDays = 7,
        )
        val insurance = BudgetItem(
            id = "car-insurance",
            name = "Car insurance",
            amountCents = 9_000L,
            dueDate = Dates.key(today.minusDays(1)),
            recurrence = Recurrence.MONTHLY,
            graceDays = 5,
        )
        render(
            name = "items-pinned",
            tab = Tab.ITEMS,
            dark = false,
            statusBarDp = 24,
            navBarDp = 24,
            state = base.copy(items = base.items + renewal + insurance),
        )
    }

    @Test
    fun renderShiftDialog() {
        captureDialog("shift-dialog") {
            com.steven.nightlybudget.ui.ShiftDialog(
                initial = null,
                defaultDate = today,
                state = sampleState(),
                onDismiss = {},
                onSubmit = {},
            )
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h1400dp-xxhdpi")
    fun renderRecoveryOffer() {
        val empty = Blank.state().copy(
            settings = Blank.state().settings.copy(onboarded = true),
        )
        render(
            name = "tonight-recovery",
            tab = Tab.TONIGHT,
            dark = false,
            statusBarDp = 24,
            navBarDp = 24,
            state = empty,
            recovery = BudgetStore.Recovery(
                name = "nightly_budget.unreadable.json",
                state = sampleState(),
                bills = 3,
                nights = 4,
            ),
        )
    }

    @Test
    @Config(qualifiers = "w411dp-h1400dp-xxhdpi")
    fun renderTonightPace() {
        val base = sampleState()
        val tonightShift = Shift(
            id = "tonight",
            date = Dates.key(today),
            uberCents = 4_800L,
            lyftCents = 1_900L,
            gasCents = 300L,
        )
        render(
            name = "tonight-pace",
            tab = Tab.TONIGHT,
            dark = false,
            statusBarDp = 24,
            navBarDp = 24,
            state = base.copy(shifts = base.shifts + tonightShift),
            now = LocalTime.of(20, 30),
        )
    }

    @Test
    @Config(qualifiers = "w411dp-h2900dp-xxhdpi")
    fun renderCarryOver() {
        // Last week brought in 4,000 against 36,000 of allowances, so the gap joins this week.
        val base = sampleState()
        val quiet = listOf(
            Shift("w1", Dates.key(today.minusDays(6)), uberCents = 2_000L),
            Shift("w2", Dates.key(today.minusDays(4)), uberCents = 2_000L),
        )
        render(
            name = "tonight-carry",
            tab = Tab.TONIGHT,
            dark = false,
            statusBarDp = 24,
            navBarDp = 24,
            state = base.copy(shifts = quiet),
        )
    }

    @Test
    fun renderImportEarningsDialog() {
        val sampleText = listOf(today.minusDays(2), today.minusDays(1))
            .joinToString("\n") { "${Dates.short(it)}   \$131.40" }
        captureDialog("import-earnings-dialog") {
            com.steven.nightlybudget.ui.ImportEarningsDialog(
                today = today,
                platforms = Account.GIGS,
                initialText = sampleText,
                existing = listOf(
                    Shift(Dates.key(today.minusDays(1)), Dates.key(today.minusDays(1)), uberCents = 9_000L),
                ),
                onDismiss = {},
                onImport = {},
            )
        }
    }

    @Test
    fun renderOfferFromScreenshot() {
        captureDialog("offer-from-screenshot") {
            com.steven.nightlybudget.ui.OfferDialog(
                initial = null,
                defaultDate = today,
                policy = Policy(120L, 2_200L, 8),
                platforms = Account.GIGS,
                onDismiss = {},
                onSubmit = {},
                draft = Offer(
                    id = "",
                    date = Dates.key(today),
                    platform = Account.LYFT,
                    payoutCents = 1_423L,
                    milesTenths = 42,
                    minutes = 16,
                    pickupMinutes = 5,
                    accepted = true,
                ),
            )
        }
    }

    private fun sampleFillUps(): List<FillUp> = listOf(
        FillUp("f4", Dates.key(today.minusDays(1)), 1_491_330, 980, 3_626L),
        FillUp("f3", Dates.key(today.minusDays(5)), 1_488_410, 1_105, 3_978L),
        FillUp("f2", Dates.key(today.minusDays(11)), 1_485_280, 1_050, 3_780L),
        FillUp("f1", Dates.key(today.minusDays(15)), 1_482_300, 1_210, 3_630L),
    )

    @Test
    @Config(qualifiers = "w411dp-h2900dp-xxhdpi")
    fun renderGasTracker() {
        render(
            name = "money-gas",
            tab = Tab.BALANCES,
            dark = false,
            statusBarDp = 24,
            navBarDp = 24,
            state = sampleState().copy(fillUps = sampleFillUps()),
        )
    }

    @Test
    fun renderWalkthroughDialog() {
        captureDialog("walkthrough-dialog") {
            com.steven.nightlybudget.ui.WalkthroughDialog(onDismiss = {})
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h2400dp-xxhdpi")
    fun renderMoneyTall() {
        render(
            name = "money-tall",
            tab = Tab.BALANCES,
            dark = false,
            statusBarDp = 24,
            navBarDp = 24,
            state = sampleState().copy(fillUps = sampleFillUps()),
        )
    }

    @Test
    @Config(qualifiers = "w411dp-h1400dp-xxhdpi")
    fun renderEmptyFirstNight() {
        // A brand new install, past setup: nothing logged, nothing owed yet.
        val blank = Blank.state().copy(settings = Blank.state().settings.copy(onboarded = true))
        render("tonight-empty", Tab.TONIGHT, dark = false, statusBarDp = 24, navBarDp = 24, state = blank)
    }

    @Test
    fun renderFillUpDialog() {
        captureDialog("fill-up-dialog") {
            com.steven.nightlybudget.ui.FillUpDialog(
                defaultDate = today,
                state = sampleState().copy(fillUps = sampleFillUps()),
                onDismiss = {},
                onSubmit = {},
            )
        }
    }

    @Test
    fun renderLauncherIcon() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val icon = activity.getDrawable(R.mipmap.ic_launcher) ?: return
        val size = 432
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        icon.setBounds(0, 0, size, size)
        icon.draw(canvas)
        val outDir = File("build/screenshots").apply { mkdirs() }
        FileOutputStream(File(outDir, "icon.png")).use { stream ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
        }
        controller.pause().stop().destroy()
    }

    @Test
    fun renderDueTimeDialog() {
        captureDialog("due-time-dialog") {
            com.steven.nightlybudget.ui.DueTimeDialog(
                date = java.time.LocalDate.of(2026, 11, 24),
                time = java.time.LocalTime.of(21, 30),
                onSet = {},
                onDismiss = {},
            )
        }
    }

    /**
     * The passphrase prompt draws through SecureBudgetField now that Compose deprecated masking via
     * VisualTransformation. Typed text has to render as dots, so the state starts with a passphrase
     * already in it rather than empty.
     */
    @Test
    fun renderSecureField() {
        captureScreen("secure-field") {
            val state = androidx.compose.runtime.remember {
                androidx.compose.foundation.text.input.TextFieldState("hunter2 correct horse")
            }
            androidx.compose.foundation.layout.Column(
                modifier = androidx.compose.ui.Modifier.padding(24.dp),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
            ) {
                com.steven.nightlybudget.ui.SecureBudgetField(
                    state = state,
                    label = { androidx.compose.material3.Text("Passphrase") },
                )
                com.steven.nightlybudget.ui.SecureBudgetField(
                    state = androidx.compose.runtime.remember {
                        androidx.compose.foundation.text.input.TextFieldState("short")
                    },
                    label = { androidx.compose.material3.Text("Again") },
                    isError = true,
                    supportingText = { androidx.compose.material3.Text("The two do not match.") },
                )
            }
        }
    }

    @Test
    fun renderPassphraseDialog() {
        captureDialog("passphrase-dialog") {
            com.steven.nightlybudget.ui.PassphraseDialog(
                title = "Seal the backup",
                confirmLabel = "Seal",
                hint = "Choose a passphrase. There is no way to recover it.",
                onDismiss = {},
                onSubmit = {},
            )
        }
    }

    @Test
    fun renderItemDialog() {
        captureDialog("item-dialog") {
            com.steven.nightlybudget.ui.ItemDialog(
                initial = null,
                accounts = Account.entries,
                onDismiss = {},
                onSubmit = {},
            )
        }
    }

    /** The mounted screen has no Scaffold of its own, so it is measured the same way directly. */
    @Test
    @Config(qualifiers = "w891dp-h411dp-xxhdpi")
    fun renderMountedLandscape() {
        val state = sampleState()
        captureScreen("mounted-landscape") {
            MountedScreen(
                state = state,
                target = TargetEngine.compute(state, today),
                actions = NoopActions,
                onMessage = {},
                onExit = {},
                onOpenShift = {},
            )
        }
    }

    /** The cradle case with the clock actually running: hours, rate and a real "on the clock" line. */
    @Test
    @Config(qualifiers = "w891dp-h411dp-xxhdpi")
    fun renderMountedMidShift() {
        val state = sampleState().copy(
            activeShiftStartedAt = System.currentTimeMillis() - 2 * 60 * 60 * 1000L,
        )
        captureScreen("mounted-mid-shift") {
            MountedScreen(
                state = state,
                target = TargetEngine.compute(state, today),
                actions = NoopActions,
                onMessage = {},
                onExit = {},
                onOpenShift = {},
            )
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h1800dp-xxhdpi")
    fun renderMountedPortrait() {
        val state = sampleState()
        captureScreen("mounted-portrait") {
            MountedScreen(
                state = state,
                target = TargetEngine.compute(state, today),
                actions = NoopActions,
                onMessage = {},
                onExit = {},
                onOpenShift = {},
            )
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h1800dp-xxhdpi")
    fun renderHistoryLargeText() {
        render(
            "history-large-text",
            Tab.HISTORY,
            dark = false,
            statusBarDp = 24,
            navBarDp = 24,
            fontScale = 1.3f,
        )
    }

    @Test
    @Config(qualifiers = "w411dp-h1800dp-xxhdpi")
    fun renderTonightLargeText() {
        render(
            "tonight-large-text-13",
            Tab.TONIGHT,
            dark = false,
            statusBarDp = 24,
            navBarDp = 24,
            fontScale = 1.3f,
        )
    }

    /** Plan with the three new cards: ranked nights, the month ahead and a goal. */
    @Test
    @Config(qualifiers = "w411dp-h2000dp-xxhdpi")
    fun renderPlanWithGoalsAndHorizon() {
        val base = sampleState()
        // A single monthly bill keeps the horizon card short, so the goal card below it is on screen
        // in the same capture.
        val state = base.copy(
            items = base.items.filter { it.id == "phone" },
            goals = listOf(
                Goal(
                    id = "g1",
                    name = "Transmission",
                    targetCents = 240_000L,
                    byDate = Dates.key(today.plusDays(40)),
                    startedOn = Dates.key(today.minusDays(30)),
                ),
            ),
            settings = base.settings.copy(
                carYearlyCents = 240_000L,
                carYearlyMilesTenths = 300_000,
            ),
        )
        render(
            "plan-goals-horizon",
            Tab.PLAN,
            dark = false,
            statusBarDp = 24,
            navBarDp = 24,
            state = state,
        )
    }

    /** Weeks with start times and hours, so the clock cards have something to read. */
    @Test
    @Config(qualifiers = "w411dp-h2000dp-xxhdpi")
    fun renderWeeksWithClock() {
        val base = sampleState()
        val state = base.copy(
            shifts = base.shifts.mapIndexed { index, shift ->
                shift.copy(
                    startMinute = (18 + index % 5) * 60,
                    minutes = if (shift.minutes > 0) shift.minutes else 300,
                )
            },
        )
        render(
            "weeks-clock",
            Tab.HISTORY,
            dark = false,
            statusBarDp = 24,
            navBarDp = 24,
            state = state,
        )
    }

    private fun captureScreen(name: String, content: @androidx.compose.runtime.Composable () -> Unit) {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val metrics = activity.resources.displayMetrics
        val widthPx = metrics.widthPixels
        val heightPx = metrics.heightPixels

        val composeView = ComposeView(activity)
        activity.setContentView(composeView)
        composeView.setContent {
            CompositionLocalProvider(LocalDensity provides Density(metrics.density, 1f)) {
                NightlyBudgetTheme(darkTheme = false, dynamicColor = false) {
                    CompositionLocalProvider(
                        LocalContentColor provides MaterialTheme.colorScheme.onBackground,
                    ) { content() }
                }
            }
        }
        shadowOf(Looper.getMainLooper()).idle()
        val decor = activity.window.decorView
        decor.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
        )
        decor.layout(0, 0, widthPx, heightPx)
        shadowOf(Looper.getMainLooper()).idle()

        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        decor.draw(Canvas(bitmap))
        val outDir = File("build/screenshots").apply { mkdirs() }
        FileOutputStream(File(outDir, "$name.png")).use { stream ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
        }
        controller.pause().stop().destroy()
    }

    private fun captureDialog(name: String, content: @androidx.compose.runtime.Composable () -> Unit) {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val metrics = activity.resources.displayMetrics
        val widthPx = metrics.widthPixels
        val heightPx = metrics.heightPixels

        val composeView = ComposeView(activity)
        activity.setContentView(composeView)
        composeView.setContent {
            CompositionLocalProvider(LocalDensity provides Density(metrics.density, 1f)) {
                NightlyBudgetTheme(darkTheme = false, dynamicColor = false) {
                    CompositionLocalProvider(
                        LocalContentColor provides MaterialTheme.colorScheme.onBackground,
                    ) { content() }
                }
            }
        }
        shadowOf(Looper.getMainLooper()).idle()

        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog() ?: return
        val decor = dialog.window!!.decorView
        decor.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.AT_MOST),
        )
        val w = decor.measuredWidth.coerceAtLeast(1)
        val h = decor.measuredHeight.coerceAtLeast(1)
        decor.layout(0, 0, w, h)
        shadowOf(Looper.getMainLooper()).idle()

        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        decor.draw(Canvas(bitmap))
        val outDir = File("build/screenshots").apply { mkdirs() }
        FileOutputStream(File(outDir, "$name.png")).use { stream ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
        }
        controller.pause().stop().destroy()
    }

    @Test
    fun renderAll() {
        val heightFraction = 1.0
        render("tonight-light", Tab.TONIGHT, dark = false, statusBarDp = 24, navBarDp = 24)
        render("tonight-dark-cutout", Tab.TONIGHT, dark = true, statusBarDp = 44, navBarDp = 24)
        render("tonight-large-text", Tab.TONIGHT, dark = false, statusBarDp = 24, navBarDp = 24, fontScale = 1.3f)
        render("items-light", Tab.ITEMS, dark = false, statusBarDp = 24, navBarDp = 24)
        render("plan-light", Tab.PLAN, dark = false, statusBarDp = 24, navBarDp = 24)
        render("balances-dark", Tab.BALANCES, dark = true, statusBarDp = 24, navBarDp = 24)
        render("history-light", Tab.HISTORY, dark = false, statusBarDp = 24, navBarDp = 24)
        render(
            name = "onboarding",
            tab = Tab.TONIGHT,
            dark = false,
            statusBarDp = 24,
            navBarDp = 24,
            state = sampleState().let { s -> s.copy(settings = s.settings.copy(onboarded = false)) },
        )
        require(heightFraction > 0)
    }

    /** A tall window, only to see the lower half of Plan in one picture (the strip, alerts). */
    @org.junit.Test
    @org.robolectric.annotation.Config(qualifiers = "w411dp-h2900dp-xxhdpi")
    fun renderPlanHorizon() {
        render("plan-horizon", Tab.PLAN, dark = false, statusBarDp = 24, navBarDp = 0)
    }

    @org.junit.Test
    @org.robolectric.annotation.Config(qualifiers = "w411dp-h1800dp-xxhdpi")
    fun renderShiftSettings() {
        val base = sampleState()
        val windows = mapOf(
            DayOfWeek.MONDAY to ShiftWindow(18 * 60, 4 * 60),
            DayOfWeek.TUESDAY to ShiftWindow(19 * 60, 3 * 60),
            DayOfWeek.WEDNESDAY to ShiftWindow(20 * 60, 2 * 60),
            DayOfWeek.THURSDAY to ShiftWindow(17 * 60, 1 * 60),
            DayOfWeek.FRIDAY to ShiftWindow(18 * 60, 23 * 60),
            DayOfWeek.SATURDAY to ShiftWindow(16 * 60, 22 * 60),
            DayOfWeek.SUNDAY to ShiftWindow(15 * 60, 21 * 60),
        )
        render(
            name = "settings-shift-schedule",
            tab = Tab.SETTINGS,
            dark = false,
            statusBarDp = 24,
            navBarDp = 24,
            state = base.copy(settings = base.settings.copy(nightShiftWindows = windows)),
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w320dp-h640dp-xhdpi")
    fun renderSmallPhone() {
        render("tonight-small", Tab.TONIGHT, dark = false, statusBarDp = 24, navBarDp = 24, fontScale = 1.3f)
    }

    @Test
    @Config(sdk = [34], qualifiers = "es-rUS-w360dp-h740dp-xhdpi")
    fun renderSpanishPhone() {
        val previous = com.steven.nightlybudget.domain.DomainText.locale
        com.steven.nightlybudget.domain.DomainText.setLocale(java.util.Locale.forLanguageTag("es-US"))
        try {
            render("tonight-spanish", Tab.TONIGHT, dark = true, statusBarDp = 24, navBarDp = 24)
            render("items-spanish", Tab.ITEMS, dark = false, statusBarDp = 24, navBarDp = 24)
        } finally {
            com.steven.nightlybudget.domain.DomainText.setLocale(previous)
        }
    }

    private fun render(
        name: String,
        tab: Tab,
        dark: Boolean,
        statusBarDp: Int,
        navBarDp: Int,
        fontScale: Float = 1f,
        state: AppState = sampleState(),
        now: LocalTime = LocalTime.of(17, 0),
        recovery: BudgetStore.Recovery? = null,
    ) {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val metrics = activity.resources.displayMetrics
        val widthPx = metrics.widthPixels
        val heightPx = metrics.heightPixels

        val composeView = ComposeView(activity)
        activity.setContentView(composeView)

        val density = metrics.density
        val topPx = (statusBarDp * density).toInt()
        val bottomPx = (navBarDp * density).toInt()

        composeView.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale)) {
                NightlyBudgetTheme(darkTheme = dark, dynamicColor = false) {
                    CompositionLocalProvider(
                        LocalContentColor provides MaterialTheme.colorScheme.onBackground,
                    ) {
                        BudgetApp(
                            state = state,
                            actions = NoopActions,
                            appInsets = WindowInsets(0, topPx, 0, bottomPx),
                            initialTab = tab,
                            todayOverride = today,
                            nowOverride = now,
                            recovery = recovery,
                        )
                    }
                }
            }
        }

        shadowOf(Looper.getMainLooper()).idle()
        val decor = activity.window.decorView
        decor.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
        )
        decor.layout(0, 0, widthPx, heightPx)
        shadowOf(Looper.getMainLooper()).idle()

        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        decor.draw(Canvas(bitmap))

        val outDir = File("build/screenshots").apply { mkdirs() }
        FileOutputStream(File(outDir, "$name.png")).use { stream ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
        }
        controller.pause().stop().destroy()
    }
}
