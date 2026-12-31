package com.steven.nightlybudget.data

import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.BudgetItem
import com.steven.nightlybudget.domain.MoneyActivity
import com.steven.nightlybudget.domain.Settings
import com.steven.nightlybudget.domain.ShiftWindow
import com.steven.nightlybudget.domain.Shift
import java.time.DayOfWeek
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The document is hand-written JSON: a new field is only real once it survives encode and decode. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BudgetStoreFieldsTest {

    @Test
    fun milesOnAShiftSurviveARoundTrip() {
        val state = AppState(
            shifts = listOf(
                Shift(id = "s1", date = "2026-03-02", uberCents = 5_000L, milesTenths = 423),
                Shift(id = "s2", date = "2026-03-03", lyftCents = 4_000L),
            ),
        )
        val reloaded = BudgetStore.decode(BudgetStore.encode(state))
        assertEquals(423, reloaded.shifts.first { it.id == "s1" }.milesTenths)
        assertEquals(0, reloaded.shifts.first { it.id == "s2" }.milesTenths)
    }

    @Test
    fun theOdometerThePayingAccountAndTheFloorSurviveARoundTrip() {
        val state = AppState(
            shifts = listOf(
                Shift(
                    id = "s1",
                    date = "2026-03-02",
                    milesTenths = 42,
                    odometerTenths = 148_230,
                ),
            ),
            items = listOf(
                BudgetItem(
                    id = "b1",
                    name = "Rent",
                    amountCents = 120_000L,
                    payingAccount = Account.BANK,
                ),
                BudgetItem(id = "b2", name = "Phone", amountCents = 5_000L),
            ),
            settings = Settings(nightFloorCents = 2_500L),
        )
        val reloaded = BudgetStore.decode(BudgetStore.encode(state))
        assertEquals(148_230, reloaded.shifts.single().odometerTenths)
        assertEquals(Account.BANK, reloaded.items.first { it.id == "b1" }.payingAccount)
        assertEquals(2_500L, reloaded.settings.nightFloorCents)
        // A bill that never named an account stays unnamed rather than being given one.
        assertEquals(null, reloaded.items.first { it.id == "b2" }.payingAccount)
    }

    @Test
    fun setAsideStaysOffUnlessItWasTurnedOn() {
        val on = AppState(settings = Settings(setAsideEnabled = true))
        assertTrue(BudgetStore.decode(BudgetStore.encode(on)).settings.setAsideEnabled)

        // Off is the documented default, so an older document must not switch envelopes on.
        assertFalse(BudgetStore.decode(BudgetStore.encode(AppState())).settings.setAsideEnabled)
    }

    @Test
    fun thePaceAlertSurvivesARoundTripAndDefaultsToOff() {
        val on = AppState(settings = Settings(paceAlertEnabled = true, paceAlertHour = 22))
        val reloaded = BudgetStore.decode(BudgetStore.encode(on))
        assertTrue(reloaded.settings.paceAlertEnabled)
        assertEquals(22, reloaded.settings.paceAlertHour)

        // An older document has neither key: the alert must stay off rather than start nagging.
        val old = BudgetStore.decode(BudgetStore.encode(AppState()))
        assertFalse(old.settings.paceAlertEnabled)
        assertEquals(21, old.settings.paceAlertHour)
    }

    @Test
    fun shiftEndCutoffAndActiveDeadlineSurviveARoundTrip() {
        val original = AppState(
            settings = Settings(
                shiftStartMinuteOfDay = 22 * 60,
                shiftEndTimeMinuteOfDay = 4 * 60 + 15,
                nightCutoffHour = 4,
                nightCutoffMinuteOfDay = 4 * 60 + 15,
                nightCutoffFollowsShiftEnd = true,
            ),
            activeShiftStartedAt = 1_800_000_000_000L,
            activeShiftSessionId = "night-session",
            activeShiftEndAtMillis = 1_800_021_300_000L,
            activeShiftMinutes = 355,
            lastShiftStartedAtMillis = 1_800_000_000_000L,
            lastShiftEndedAtMillis = 1_800_021_300_000L,
            pendingShiftCloseOut = true,
        )

        val restored = BudgetStore.decode(BudgetStore.encode(original))

        assertEquals(4 * 60 + 15, restored.settings.shiftEndMinuteOfDay)
        assertEquals(4 * 60 + 15, restored.settings.cutoffMinuteOfDay)
        assertTrue(restored.settings.nightCutoffFollowsShiftEnd)
        assertEquals(original.activeShiftStartedAt, restored.activeShiftStartedAt)
        assertEquals(original.activeShiftSessionId, restored.activeShiftSessionId)
        assertEquals(original.activeShiftEndAtMillis, restored.activeShiftEndAtMillis)
        assertEquals(original.activeShiftMinutes, restored.activeShiftMinutes)
        assertEquals(original.lastShiftStartedAtMillis, restored.lastShiftStartedAtMillis)
        assertEquals(original.lastShiftEndedAtMillis, restored.lastShiftEndedAtMillis)
        assertTrue(restored.pendingShiftCloseOut)
    }

    @Test
    fun taxPaidThroughServiceTrackingAndTheLogNudgeSurviveARoundTrip() {
        val original = AppState(
            settings = Settings(
                taxPaidThrough = "2026-04-15",
                serviceIntervalMiles = 6_000,
                lastServiceMiles = 152_400,
                lastServiceDate = "2026-11-20",
                logNudgeEnabled = true,
                billReminderEnabled = true,
                weeklyRecapEnabled = true,
            ),
        )

        val restored = BudgetStore.decode(BudgetStore.encode(original))

        assertEquals("2026-04-15", restored.settings.taxPaidThrough)
        assertEquals(6_000, restored.settings.serviceIntervalMiles)
        assertEquals(152_400, restored.settings.lastServiceMiles)
        assertEquals("2026-11-20", restored.settings.lastServiceDate)
        assertTrue(restored.settings.logNudgeEnabled)
        assertTrue(restored.settings.billReminderEnabled)
        assertTrue(restored.settings.weeklyRecapEnabled)

        // An older document keeps the nudge off and the tracker off, and a damaged paid-through date
        // is dropped instead of being trusted as a start date.
        val defaults = BudgetStore.decode(BudgetStore.encode(AppState()))
        assertEquals("", defaults.settings.taxPaidThrough)
        assertEquals(0, defaults.settings.serviceIntervalMiles)
        assertFalse(defaults.settings.logNudgeEnabled)
        assertFalse(defaults.settings.billReminderEnabled)
        assertFalse(defaults.settings.weeklyRecapEnabled)
        val damaged = BudgetStore.decode(
            BudgetStore.encode(AppState(settings = Settings(taxPaidThrough = "not-a-date"))),
        )
        assertEquals("", damaged.settings.taxPaidThrough)
    }

    @Test
    fun perWeekdayShiftWindowsSurviveARoundTrip() {
        val windows = mapOf(
            DayOfWeek.MONDAY to ShiftWindow(18 * 60, 2 * 60),
            DayOfWeek.WEDNESDAY to ShiftWindow(20 * 60, 3 * 60),
            DayOfWeek.SUNDAY to ShiftWindow(10 * 60, 16 * 60),
        )
        val original = AppState(settings = Settings(nightShiftWindows = windows))

        val restored = BudgetStore.decode(BudgetStore.encode(original))

        assertEquals(windows, restored.settings.nightShiftWindows)
        assertEquals(windows.getValue(DayOfWeek.MONDAY), restored.settings.shiftWindowFor(java.time.LocalDate.of(2026, 3, 2)))
    }

    @Test
    fun balanceAdjustmentsStayMarkedAsAdjustments() {
        val original = AppState(
            activity = listOf(
                MoneyActivity(
                    id = "a",
                    recordedAtMillis = 1_000L,
                    description = "Balances saved",
                    changes = mapOf(Account.BANK to 5_000L),
                    adjustment = true,
                ),
                MoneyActivity(
                    id = "b",
                    recordedAtMillis = 2_000L,
                    description = "Shift logged",
                    changes = mapOf(Account.UBER to 3_000L),
                ),
            ),
        )

        val restored = BudgetStore.decode(BudgetStore.encode(original))

        assertTrue(restored.activity.first { it.id == "a" }.adjustment)
        assertFalse(restored.activity.first { it.id == "b" }.adjustment)
    }

    @Test
    fun olderBalanceEditsAreReadAsEditsWithoutTheFlag() {
        val original = AppState(
            activity = listOf(
                MoneyActivity(
                    id = "old-edit",
                    recordedAtMillis = 1_000L,
                    description = "Balances saved",
                    changes = mapOf(Account.BANK to 5_000L),
                ),
                MoneyActivity(
                    id = "old-shift",
                    recordedAtMillis = 2_000L,
                    description = "Shift logged · 2026-03-02",
                    changes = mapOf(Account.UBER to 3_000L),
                ),
            ),
        )
        val json = BudgetStore.encode(original)
        // An older document wrote no flag at all: the load has to recognise the edit by its label.
        val events = json.getJSONArray("activity")
        for (index in 0 until events.length()) {
            events.getJSONObject(index).remove("adjustment")
        }

        val restored = BudgetStore.decode(json)

        assertTrue(restored.activity.first { it.id == "old-edit" }.adjustment)
        assertFalse(restored.activity.first { it.id == "old-shift" }.adjustment)
    }
}
