package com.steven.nightlybudget.data

import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.Blank
import com.steven.nightlybudget.domain.BudgetItem
import com.steven.nightlybudget.domain.FillUp
import com.steven.nightlybudget.domain.MoneyActivity
import com.steven.nightlybudget.domain.TargetEngine
import com.steven.nightlybudget.domain.Offer
import com.steven.nightlybudget.domain.Policy
import com.steven.nightlybudget.domain.Recurrence
import com.steven.nightlybudget.domain.Settings
import com.steven.nightlybudget.domain.Shift
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BudgetStoreTest {

    private fun freshRepository(): BudgetRepository {
        val context = RuntimeEnvironment.getApplication()
        File(context.filesDir, "nightly_budget.json").delete()
        return BudgetRepository(context)
    }

    /** A repository that already has money in the four accounts, like a set-up phone would. */
    private fun fundedRepository(): BudgetRepository {
        val repository = freshRepository()
        repository.replaceAll(
            AppState(
                balances = mapOf(
                    Account.CASH to 1_600L,
                    Account.BANK to 216L,
                    Account.UBER to 10_019L,
                    Account.LYFT to 2_459L,
                ),
            ),
        )
        return repository
    }

    @Test
    fun `logged night rolls on next plan after local reload and preserves legacy exports`() {
        val repository = freshRepository()
        val night = com.steven.nightlybudget.domain.Dates.nightDate(5)
        val key = night.toString()
        val next = night.plusDays(1)
        repository.replaceAll(AppState(
            items = listOf(BudgetItem("rent", "Rent", 45_000L, night.plusDays(3).toString())),
            settings = Settings(
                drivingDays = DayOfWeek.entries.toSet(), nightCutoffHour = 5,
                gasAllowanceCents = 0L, foodAllowanceCents = 0L, pendingEnabled = false,
            ),
        ))
        repository.logShift(Shift("shift", key, uberCents = 10_000L, minutes = 60))
        val context = RuntimeEnvironment.getApplication()
        val restored = BudgetRepository(context).state.value
        val nextPlan = TargetEngine.compute(restored, next).nextShift!!
        assertEquals(5_000L, nextPlan.rolledCents)
        assertEquals(20_000L, nextPlan.shortfallCents)
        assertEquals(1, restored.shifts.size)
        val backup = BudgetStore.encode(restored)
        assertEquals(restored.nightTargets, BudgetStore.decodeBackup(backup).nightTargets)
        backup.remove("nightTargets")
        backup.remove("completedNightTargets")
        assertTrue(BudgetStore.decodeBackup(backup).nightTargets.isEmpty())
    }

    @Test
    fun `saved state reloads exactly`() {
        val context = RuntimeEnvironment.getApplication()
        val state = Blank.state().copy(
            balances = mapOf(
                Account.CASH to 1_234L,
                Account.BANK to 567L,
                Account.UBER to 89L,
                Account.LYFT to 0L,
            ),
            skipped = setOf("2026-03-03"),
            items = listOf(
                BudgetItem(
                    "a",
                    "Rental",
                    12_000L,
                    "2026-03-05",
                    Recurrence.DAILY,
                    setAsideCents = 2_500L,
                    pinnedNight = "2026-03-04",
                    graceDays = 3,
                ),
                BudgetItem("b", "Cat food", 1_400L, null, Recurrence.ONE_TIME),
            ),
            shifts = listOf(
                Shift(
                    id = "s1",
                    date = "2026-03-02",
                    uberCents = 5_000L,
                    gasCents = 1_000L,
                    foodCents = 500L,
                ),
            ),
            fillUps = listOf(
                FillUp(
                    id = "f1",
                    date = "2026-03-02",
                    odometerTenths = 1_482_305,
                    gallonsThousandths = 10_550,
                    costCents = 3_780L,
                    account = Account.CASH,
                ),
            ),
            settings = Settings(
                gasAllowanceCents = 3_500L,
                foodAllowanceCents = 2_500L,
                shiftMinutes = 360,
                shiftStartHour = 20,
                drivingDays = setOf(DayOfWeek.MONDAY),
                nightCutoffHour = 3,
            ),
        )

        BudgetStore.save(context, state)
        val loaded = BudgetStore.load(context)

        assertEquals(
            Account.entries.associateWith { state.balances[it] ?: 0L },
            loaded.balances,
        )
        assertEquals(2, loaded.items.size)
        assertEquals(2_500L, loaded.items.first().setAsideCents)
        assertEquals(Recurrence.DAILY, loaded.items.first().recurrence)
        assertEquals("2026-03-04", loaded.items.first().pinnedNight)
        assertEquals(3, loaded.items.first().graceDays)
        assertNull(loaded.items[1].dueDate)
        assertEquals(setOf("2026-03-03"), loaded.skipped)
        assertEquals(3_500L, loaded.settings.gasAllowanceCents)
        assertEquals(360, loaded.settings.shiftMinutes)
        assertEquals(20, loaded.settings.shiftStartHour)
        assertEquals(setOf(DayOfWeek.MONDAY), loaded.settings.drivingDays)
        assertEquals(3, loaded.settings.nightCutoffHour)
        assertEquals(state.shifts.first().foodCents, loaded.shifts.first().foodCents)
        assertEquals(1, loaded.fillUps.size)
        assertEquals(1_482_305, loaded.fillUps.first().odometerTenths)
        assertEquals(10_550, loaded.fillUps.first().gallonsThousandths)
        assertEquals(Account.CASH, loaded.fillUps.first().account)
        assertEquals(358L, loaded.fillUps.first().pricePerGallonCents) // $37.80 for 10.55 gal
    }

    @Test
    fun `fill-ups saved in the old hundredths are read as thousandths`() {
        val legacy = org.json.JSONObject().put(
            "fillUps",
            org.json.JSONArray().put(
                org.json.JSONObject()
                    .put("id", "old")
                    .put("date", "2026-03-02")
                    .put("odometerTenths", 1_482_305)
                    .put("gallonsHundredths", 1_055)
                    .put("costCents", 3_780L),
            ),
        )

        val loaded = BudgetStore.decode(legacy)

        assertEquals(10_550, loaded.fillUps.single().gallonsThousandths)
    }

    @Test
    fun `a fill-up leaves the account and deleting it puts the money back`() {
        val repository = fundedRepository()
        val before = repository.state.value.balance(Account.BANK)

        repository.logFillUp(
            FillUp(
                id = "f1",
                date = "2026-03-02",
                odometerTenths = 1_482_300,
                gallonsThousandths = 10_500,
                costCents = 200L,
            ),
        )

        assertEquals(before - 200L, repository.state.value.balance(Account.BANK))
        assertEquals(1, repository.state.value.fillUps.size)

        repository.deleteFillUp("f1")
        assertEquals(before, repository.state.value.balance(Account.BANK))
        assertEquals(0, repository.state.value.fillUps.size)
    }

    @Test
    fun `a fill-up bigger than the account is a real overdraft, not a lost difference`() {
        val repository = freshRepository()
        repository.replaceAll(AppState(balances = mapOf(Account.BANK to 2_000L)))

        repository.logFillUp(
            FillUp(
                id = "f2",
                date = "2026-03-02",
                gallonsThousandths = 10_000,
                costCents = 3_000L,
            ),
        )

        // $20 in the bank and a $30 tank: the account reads $10 short and the pump log reads $30.
        assertEquals(-1_000L, repository.state.value.balance(Account.BANK))
        assertEquals(3_000L, repository.state.value.spentGasOn("2026-03-02"))

        repository.deleteFillUp("f2")
        assertEquals(2_000L, repository.state.value.balance(Account.BANK))
    }

    @Test
    fun `a fresh install starts empty and not yet set up`() {
        val context = RuntimeEnvironment.getApplication()
        File(context.filesDir, "nightly_budget.json").delete()
        val loaded = BudgetStore.load(context)
        assertEquals(0L, loaded.totalBalance())
        assertEquals(0L, loaded.balance(Account.CASH))
        assertTrue(loaded.items.isEmpty())
        assertTrue(loaded.shifts.isEmpty())
        assertTrue(loaded.fillUps.isEmpty())
        assertFalse(loaded.settings.onboarded)
    }

    @Test
    fun `logging a shift moves balances and deleting it reverses them`() {
        val repository = fundedRepository()
        val before = repository.state.value

        repository.logShift(
            Shift(
                id = "t1",
                date = "2026-03-02",
                uberCents = 8_000L,
                lyftCents = 2_000L,
                gasCents = 3_000L,
                foodCents = 200L,
                gasAccount = Account.LYFT,
                foodAccount = Account.BANK,
            ),
        )

        val after = repository.state.value
        assertEquals(before.balance(Account.UBER) + 8_000L, after.balance(Account.UBER))
        assertEquals(before.balance(Account.LYFT) + 2_000L - 3_000L, after.balance(Account.LYFT))
        assertEquals(before.balance(Account.BANK) - 200L, after.balance(Account.BANK))

        repository.deleteShift("t1")
        Account.entries.forEach { account ->
            assertEquals(before.balance(account), repository.state.value.balance(account))
        }
    }

    @Test
    fun `paying a funded recurring item deducts the split and advances the due date`() {
        val repository = fundedRepository()
        repository.addItem(
            BudgetItem("rent", "Rental", 12_000L, "2026-03-05", Recurrence.DAILY, setAsideCents = 12_000L),
        )

        val applied = repository.markPaid(
            itemId = "rent",
            allocations = mapOf(
                Account.CASH to 1_600L,
                Account.BANK to 216L,
                Account.UBER to 10_019L,
                Account.LYFT to 165L,
            ),
            paidOn = LocalDate.of(2026, 3, 2),
        )

        assertTrue(applied)
        val updated = repository.state.value.items.first { it.id == "rent" }
        assertEquals("2026-03-06", updated.dueDate)
        assertEquals(0L, updated.setAsideCents)
        assertEquals(0L, repository.state.value.balance(Account.CASH))
        assertEquals(0L, repository.state.value.balance(Account.UBER))
        assertEquals(2_459L - 165L, repository.state.value.balance(Account.LYFT))
    }

    @Test
    fun `with set-aside off a bill is paid straight from the balances`() {
        val repository = fundedRepository()
        repository.addItem(BudgetItem("ins", "Insurance", 2_000L, "2026-03-05", Recurrence.MONTHLY))
        val before = repository.state.value

        val applied = repository.markPaid(
            itemId = "ins",
            allocations = mapOf(Account.CASH to 1_000L, Account.UBER to 1_000L),
            paidOn = LocalDate.of(2026, 3, 2),
        )

        assertTrue(applied)
        val after = repository.state.value
        assertEquals(before.balance(Account.CASH) - 1_000L, after.balance(Account.CASH))
        assertEquals(before.balance(Account.UBER) - 1_000L, after.balance(Account.UBER))
        assertEquals("2026-04-05", after.items.first { it.id == "ins" }.dueDate)
    }

    @Test
    fun `a repeat limit is saved and the last payment settles the bill`() {
        val repository = fundedRepository()
        repository.addItem(
            BudgetItem(
                "ins",
                "Insurance",
                2_000L,
                "2026-03-05",
                Recurrence.MONTHLY,
                repeatCount = 1,
            ),
        )

        val applied = repository.markPaid(
            itemId = "ins",
            allocations = mapOf(Account.CASH to 1_600L, Account.UBER to 400L),
            paidOn = LocalDate.of(2026, 3, 2),
        )

        assertTrue(applied)
        val after = repository.state.value.items.first { it.id == "ins" }
        assertTrue(after.closed)
        assertEquals("2026-03-05", after.dueDate)
        assertEquals(1, after.repeatPaid)
    }

    @Test
    fun `a repeat in the middle of its run advances and keeps counting`() {
        val repository = fundedRepository()
        repository.addItem(
            BudgetItem(
                "ins",
                "Insurance",
                2_000L,
                "2026-03-05",
                Recurrence.MONTHLY,
                repeatCount = 6,
            ),
        )

        val applied = repository.markPaid(
            itemId = "ins",
            allocations = mapOf(Account.CASH to 1_600L, Account.UBER to 400L),
            paidOn = LocalDate.of(2026, 3, 2),
        )

        assertTrue(applied)
        val after = repository.state.value.items.first { it.id == "ins" }
        assertFalse(after.closed)
        assertEquals("2026-04-05", after.dueDate)
        assertEquals(1, after.repeatPaid)
    }

    @Test
    fun `repeat limits survive a reload`() {
        val context = RuntimeEnvironment.getApplication()
        BudgetStore.save(
            context,
            AppState().copy(
                items = listOf(
                    BudgetItem(
                        "r",
                        "Rental",
                        1_000L,
                        "2026-03-05",
                        Recurrence.WEEKLY,
                        repeatUntil = "2026-06-01",
                        repeatCount = 12,
                        repeatPaid = 3,
                    ),
                ),
            ),
        )

        val loaded = BudgetStore.load(context).items.first()
        assertEquals("2026-06-01", loaded.repeatUntil)
        assertEquals(12, loaded.repeatCount)
        assertEquals(3, loaded.repeatPaid)
    }

    @Test
    fun `skipping a repeat payment advances it and counts against the limit`() {
        val repository = fundedRepository()
        repository.addItem(
            BudgetItem("ins", "Insurance", 2_000L, "2026-03-05", Recurrence.WEEKLY, repeatCount = 3),
        )

        repository.skipOccurrence("ins")

        val after = repository.state.value.items.first { it.id == "ins" }
        assertEquals("2026-03-12", after.dueDate)
        assertEquals(1, after.repeatPaid)
        assertFalse(after.closed)
    }

    @Test
    fun `a bill closed by skipping its last payment remembers how it closed`() {
        val repository = fundedRepository()
        repository.addItem(
            BudgetItem("ins", "Insurance", 2_000L, "2026-03-05", Recurrence.WEEKLY, repeatCount = 1),
        )

        repository.skipOccurrence("ins")

        val stored = repository.state.value.items.first { it.id == "ins" }
        assertTrue(stored.closed)
        assertTrue(stored.closedBySkip)
        val reloaded = BudgetStore.decode(BudgetStore.encode(repository.state.value))
            .items.first { it.id == "ins" }
        assertTrue(reloaded.closedBySkip)
    }

    @Test
    fun `a paused bill stops asking for money and resumes on demand`() {
        val repository = fundedRepository()
        repository.addItem(BudgetItem("ins", "Insurance", 2_000L, "2026-03-05", Recurrence.MONTHLY))
        val day = LocalDate.of(2026, 3, 2)
        val before = TargetEngine.compute(repository.state.value, day)

        repository.setPaused("ins", true)
        val paused = TargetEngine.compute(repository.state.value, day)
        repository.setPaused("ins", false)
        val resumed = TargetEngine.compute(repository.state.value, day)

        assertTrue(before.items.any { it.item.id == "ins" })
        assertTrue(paused.items.none { it.item.id == "ins" })
        assertTrue(resumed.items.any { it.item.id == "ins" })
    }

    @Test
    fun `a logged shift waits in pending until the payout lands`() {
        val repository = fundedRepository()
        repository.setPendingEnabled(true)
        val before = repository.state.value.unassigned()

        repository.logShift(Shift(id = "n1", date = "2026-03-02", uberCents = 5_000L, lyftCents = 1_000L))
        val logged = repository.state.value
        assertEquals(6_000L, logged.pendingTotal())
        assertEquals(before, logged.unassigned())

        repository.markPayoutLanded()
        val landed = repository.state.value
        assertEquals(0L, landed.pendingTotal())
        assertEquals(before + 6_000L, landed.unassigned())
    }

    @Test
    fun `a due time a paused bill and its one-off amount survive a reload`() {
        val context = RuntimeEnvironment.getApplication()
        BudgetStore.save(
            context,
            AppState().copy(
                items = listOf(
                    BudgetItem(
                        "car",
                        "Car payment",
                        30_000L,
                        "2026-03-05",
                        Recurrence.MONTHLY,
                        dueTime = "21:30",
                        paused = true,
                        onceAmountCents = 31_500L,
                    ),
                ),
            ),
        )

        val item = BudgetStore.load(context).items.first()
        assertEquals("21:30", item.dueTime)
        assertTrue(item.paused)
        assertEquals(31_500L, item.onceAmountCents)
        assertEquals(31_500L, item.currentAmountCents)
    }

    @Test
    fun `a bill told to count from tonight survives a reload`() {
        val context = RuntimeEnvironment.getApplication()
        BudgetStore.save(
            context,
            AppState().copy(
                items = listOf(
                    BudgetItem("rent", "Rent", 90_000L, "2026-04-01", countNow = true),
                ),
            ),
        )

        assertTrue(BudgetStore.load(context).items.first().countNow)
    }

    @Test
    fun `pending money and a bill id on a payment survive a reload`() {
        val context = RuntimeEnvironment.getApplication()
        BudgetStore.save(
            context,
            AppState(
                pending = mapOf(Account.UBER to 1_234L),
                activity = listOf(
                    MoneyActivity(
                        id = "a1",
                        recordedAtMillis = 0L,
                        description = "Payment · Rent",
                        changes = mapOf(Account.CASH to -500L),
                        itemId = "rent",
                    ),
                ),
            ),
        )

        val loaded = BudgetStore.load(context)
        assertEquals(1_234L, loaded.pendingBalance(Account.UBER))
        assertEquals("rent", loaded.activity.first().itemId)
    }

    @Test
    fun `payout day reminders and onboarding survive a reload`() {
        val context = RuntimeEnvironment.getApplication()
        val state = AppState().copy(
            settings = Settings(
                payoutDay = DayOfWeek.THURSDAY,
                remindersEnabled = false,
                onboarded = true,
            ),
        )

        BudgetStore.save(context, state)
        val loaded = BudgetStore.load(context)

        assertEquals(DayOfWeek.THURSDAY, loaded.settings.payoutDay)
        assertFalse(loaded.settings.remindersEnabled)
        assertTrue(loaded.settings.onboarded)
    }

    @Test
    fun `offers and the saved floor survive a reload`() {
        val context = RuntimeEnvironment.getApplication()
        val state = AppState().copy(
            offers = listOf(
                Offer(
                    id = "o1",
                    date = "2026-03-02",
                    platform = Account.LYFT,
                    payoutCents = 1_850L,
                    milesTenths = 68,
                    minutes = 26,
                    pickupMinutes = 7,
                    accepted = true,
                ),
            ),
            settings = Settings(
                autoAcceptEnabled = true,
                minPerMileCents = 135L,
                minPerHourCents = 2_400L,
                maxPickupMinutes = 6,
                minAcceptancePercent = 70,
            ),
        )

        BudgetStore.save(context, state)
        val loaded = BudgetStore.load(context)

        assertEquals(1, loaded.offers.size)
        val offer = loaded.offers.first()
        assertEquals(Account.LYFT, offer.platform)
        assertEquals(1_850L, offer.payoutCents)
        assertEquals(68, offer.milesTenths)
        assertEquals(26, offer.minutes)
        assertEquals(7, offer.pickupMinutes)
        assertTrue(offer.accepted)
        assertEquals(1_850L * 60L / 26L, offer.perHourCents)

        assertTrue(loaded.settings.autoAcceptEnabled)
        assertEquals(135L, loaded.settings.minPerMileCents)
        assertEquals(2_400L, loaded.settings.minPerHourCents)
        assertEquals(6, loaded.settings.maxPickupMinutes)
        assertEquals(70, loaded.settings.minAcceptancePercent)
    }

    @Test
    fun `applying a recommended floor stores all three numbers`() {
        val repository = freshRepository()

        repository.applyOfferPolicy(Policy(minPerMileCents = 145L, minPerHourCents = 2_600L, maxPickupMinutes = 5))

        assertEquals(145L, repository.state.value.settings.minPerMileCents)
        assertEquals(2_600L, repository.state.value.settings.minPerHourCents)
        assertEquals(5, repository.state.value.settings.maxPickupMinutes)
    }

    @Test
    fun `logging an offer keeps it newest first`() {
        val repository = freshRepository()

        repository.logOffer(Offer("a", "2026-03-01", payoutCents = 900L, milesTenths = 40, minutes = 20))
        repository.logOffer(Offer("b", "2026-03-02", payoutCents = 1_500L, milesTenths = 70, minutes = 24))

        assertEquals(listOf("b", "a"), repository.state.value.offers.map { it.id })
        assertEquals(1_500L, repository.state.value.offers.first().payoutCents)
    }

    @Test
    fun `restoring a backup replaces the whole document`() {
        val repository = freshRepository()
        val backup = Blank.state().copy(
            balances = mapOf(Account.CASH to 999L),
            items = listOf(BudgetItem("b1", "Insurance", 5_000L, "2026-03-10", Recurrence.MONTHLY)),
        )

        assertTrue(repository.replaceAll(backup))
        assertEquals(999L, repository.state.value.balance(Account.CASH))
        assertEquals(1, repository.state.value.items.size)
        assertTrue(repository.state.value.settings.onboarded)
    }

    @Test
    fun `reserving cannot exceed unassigned money and leaves balances untouched`() {
        val repository = fundedRepository()
        repository.addItem(BudgetItem("goal", "GTA VI Deluxe", 10_700L, null, Recurrence.ONE_TIME))
        val before = repository.state.value.balances

        repository.reserve("goal", 50_000L)

        val item = repository.state.value.items.first { it.id == "goal" }
        assertEquals(repository.state.value.balances, before)
        assertEquals(10_700L, item.setAsideCents) // clamped to what is unassigned and still needed
    }
}
