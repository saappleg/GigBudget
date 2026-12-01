package com.steven.nightlybudget.data

import android.content.Context
import com.steven.nightlybudget.domain.Blank
import com.steven.nightlybudget.domain.ShiftClock
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * The clock has to stop on disk, not only on screen. Every one of these was a key the encoder left
 * out when it held nothing, which [BudgetStore.save] filled back in from the file already on disk —
 * so the old value survived the write and came back on the next load.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ShiftClockSaveTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val document = File(context.filesDir, "nightly_budget.json")

    @Before
    fun clear() {
        document.delete()
        File(context.filesDir, "nightly_budget.json.bak").delete()
    }

    @Test
    fun `ending a shift stops it on disk`() {
        val startedAt = 1_700_000_000_000L
        assertTrue(BudgetStore.save(context, Blank.state().copy(activeShiftStartedAt = startedAt)))
        assertTrue(
            BudgetStore.save(
                context,
                Blank.state().copy(
                    activeShiftStartedAt = null,
                    lastShiftMinutes = 45,
                    lastShiftStartedAtMillis = startedAt,
                ),
            ),
        )

        val loaded = BudgetStore.load(context)
        assertNull(loaded.activeShiftStartedAt)
        assertEquals(45, loaded.lastShiftMinutes)
        assertEquals(startedAt, loaded.lastShiftStartedAtMillis)
    }

    @Test
    fun `ending a break stops it on disk`() {
        val startedAt = 1_700_000_000_000L
        assertTrue(
            BudgetStore.save(
                context,
                Blank.state().copy(
                    activeShiftStartedAt = startedAt,
                    activeBreakStartedAt = startedAt + 60_000L,
                ),
            ),
        )
        assertTrue(
            BudgetStore.save(
                context,
                Blank.state().copy(
                    activeShiftStartedAt = startedAt,
                    activeBreakStartedAt = null,
                    activeBreakMillis = 600_000L,
                ),
            ),
        )

        val loaded = BudgetStore.load(context)
        assertNull(loaded.activeBreakStartedAt)
        assertEquals(600_000L, loaded.activeBreakMillis)
    }

    @Test
    fun `a night taken off can be dropped again`() {
        assertTrue(BudgetStore.save(context, Blank.state().copy(timeOff = setOf("2026-11-24"))))
        assertTrue(BudgetStore.save(context, Blank.state()))

        assertTrue(BudgetStore.load(context).timeOff.isEmpty())
    }

    @Test
    fun `a night driven anyway can be cleared again`() {
        assertTrue(BudgetStore.save(context, Blank.state().copy(drivenAnyway = setOf("2026-11-24"))))
        assertTrue(BudgetStore.save(context, Blank.state()))

        assertTrue(BudgetStore.load(context).drivenAnyway.isEmpty())
    }

    @Test
    fun `a field this build does not know is still carried through a save`() {
        document.writeText(
            JSONObject()
                .put("schema", 2)
                .put("futureFeature", "keep me")
                .put("balances", JSONObject().put("BANK", 5_000L))
                .toString(),
        )

        assertTrue(BudgetStore.save(context, Blank.state()))

        assertEquals("keep me", JSONObject(document.readText()).optString("futureFeature"))
    }

    // ---- What a stopped clock is allowed to offer ---------------------------------------------

    @Test
    fun `a forgotten clock offers no shift length`() {
        // Three days on the clock is a clock somebody forgot, not a night anyone worked.
        assertEquals(0, ShiftClock.settledMinutes(72 * 60))
        assertEquals(0, ShiftClock.settledMinutes(961))
        assertEquals(0, ShiftClock.settledMinutes(-5))
    }

    @Test
    fun `a real shift keeps its minutes`() {
        assertEquals(360, ShiftClock.settledMinutes(360))
        assertEquals(960, ShiftClock.settledMinutes(960))
    }
}
