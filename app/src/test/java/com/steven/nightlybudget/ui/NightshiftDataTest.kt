package com.steven.nightlybudget.ui

import com.steven.nightlybudget.domain.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NightshiftDataTest {
    @Test fun editsApplyOnlyOnceAndPreserveSeparateTips() {
        val initial = AppState()
        val before = NightshiftData.project(initial)
        val incoming = JSONObject(before.toString()).put("2026-12-31/Uber","3000")
            .put("2026-12-31/LyftTip","990").put("2026-12-31/Steadlane","800")
            .put("2026-12-31/CashTip","500").put("2026-12-31/Gas","150")
        val result = NightshiftData.applyChanges(initial,before,incoming)
        assertEquals(3000L,result.balances[Account.UBER])
        assertEquals(500L,result.balances[Account.CASH])
        assertEquals(990L,result.shifts.single().lyftTipsCents)
        assertEquals(800L,result.shifts.single().gigCents.values.single())
        assertEquals(result,NightshiftData.applyChanges(result,NightshiftData.project(result),incoming))
    }
    @Test fun billUpdateProtectsPriorPayments() {
        val state = AppState(items=listOf(BudgetItem("abc","Rent",10000L,"2027-01-01",paidTowardCents=3000L)))
        val before = NightshiftData.project(state)
        val after = JSONObject(before.toString()).put("bill/abc","[\"Rent\",8000,\"2027-01-03\",\"12:00\",false]")
        val result = NightshiftData.applyChanges(state,before,after)
        assertEquals(11000L,result.items.single().amountCents)
        assertEquals(3000L,result.items.single().paidTowardCents)
    }
}
