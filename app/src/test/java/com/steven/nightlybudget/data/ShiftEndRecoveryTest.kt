package com.steven.nightlybudget.data

import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.Settings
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ShiftEndRecoveryTest {
    private val context = RuntimeEnvironment.getApplication()
    private val document = File(context.filesDir, "nightly_budget.json")

    @Before
    fun clear() {
        document.delete()
        File(context.filesDir, "nightly_budget.json.bak").delete()
    }

    @Test
    fun `opening after the saved deadline closes once and leaves a recoverable closeout`() {
        val now = System.currentTimeMillis()
        val started = now - 3 * 60 * 60_000L
        val deadline = started + 2 * 60 * 60_000L
        assertTrue(
            BudgetStore.save(
                context,
                AppState(
                    balances = Account.entries.associateWith { 0L },
                    settings = Settings(remindersEnabled = false),
                    activeShiftStartedAt = started,
                    activeShiftSessionId = "expired-session",
                    activeShiftEndAtMillis = deadline,
                    activeShiftMinutes = 180,
                ),
            ),
        )

        val repository = BudgetRepository(context)

        assertNull(repository.state.value.activeShiftStartedAt)
        assertEquals(120, repository.state.value.lastShiftMinutes)
        assertEquals(started, repository.state.value.lastShiftStartedAtMillis)
        assertTrue(repository.state.value.pendingShiftCloseOut)
        repository.startShift()
        assertNull(repository.state.value.activeShiftStartedAt)
        assertTrue(repository.state.value.pendingShiftCloseOut)
    }
}
