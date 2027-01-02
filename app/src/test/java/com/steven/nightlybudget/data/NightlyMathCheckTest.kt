package com.steven.nightlybudget.data

import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.BudgetItem
import com.steven.nightlybudget.domain.Settings
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NightlyMathCheckTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val state = AppState(
        items = listOf(BudgetItem("bill", "Bill", 10_000L, "2027-01-04")),
        settings = Settings(onboarded = true, nightCutoffHour = 8),
    )

    private fun millis(day: Int, hour: Int) = LocalDateTime.of(2027, 1, day, hour, 0)
        .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Before fun clear() {
        context.getSharedPreferences("nightly_math_check", 0).edit().clear().commit()
    }

    @Test fun checksOncePerBudgetNightAndCanBeForced() {
        assertNull(NightlyMathCheck.run(context, state.copy(settings = Settings()), millis(1, 20)))
        val first = NightlyMathCheck.run(context, state, millis(1, 20))!!
        assertTrue(first.problems.isEmpty())
        assertEquals(first, NightlyMathCheck.run(context, state, millis(2, 2)))
        assertEquals(millis(2, 2), NightlyMathCheck.run(context, state, millis(2, 2), force = true)!!.checkedAtMillis)
        val next = NightlyMathCheck.run(context, state, millis(2, 8))!!
        assertEquals(millis(2, 8), next.checkedAtMillis)
        assertEquals(next, NightlyMathCheck.last(context))
    }
}
