package com.steven.nightlybudget

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.steven.nightlybudget.data.BudgetStore
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.BudgetItem
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Horizon
import com.steven.nightlybudget.domain.Projection
import com.steven.nightlybudget.domain.TargetEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/**
 * The document and the engines on the phone itself. This is the part a JVM test cannot cover: the
 * real files directory, the device's own timezone and clock, and a save file written by this build.
 *
 * Read-only on purpose — it never writes to the driver's document, so running it on a phone with a
 * real budget in it is safe.
 */
@RunWith(AndroidJUnit4::class)
class DocumentSmokeTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun theDocumentOnThisPhoneRoundTripsThroughTheStore() {
        val state = BudgetStore.load(context)
        val decoded = BudgetStore.decodeBackup(BudgetStore.encode(state))
        assertEquals(state.shifts.size, decoded.shifts.size)
        assertEquals(state.items.size, decoded.items.size)
        assertEquals(state.offers.size, decoded.offers.size)
        assertEquals(state.goals.size, decoded.goals.size)
        assertEquals(state.timeOff, decoded.timeOff)
        assertEquals(state.drivenAnyway, decoded.drivenAnyway)
        assertEquals(Account.entries.associateWith(state::balance), Account.entries.associateWith(decoded::balance))
    }

    @Test
    fun theEnginesRunOnTheDevicesClock() {
        val today = LocalDate.now()
        val state = AppState(
            balances = mapOf(com.steven.nightlybudget.domain.Account.BANK to 50_000L),
            items = listOf(
                BudgetItem(
                    id = "rent",
                    name = "Rent",
                    amountCents = 120_000L,
                    dueDate = Dates.key(today.plusDays(5)),
                ),
            ),
        )
        val target = TargetEngine.compute(state, today)
        assertTrue(target.totalCents > 0L)
        val horizon = Horizon.read(state, today)
        val projection = Projection.read(state, horizon)
        assertEquals(state.totalBalance(), projection.startCents)
        assertTrue(projection.days.isNotEmpty())
    }
}
