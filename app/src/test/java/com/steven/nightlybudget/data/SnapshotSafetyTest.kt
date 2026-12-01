package com.steven.nightlybudget.data

import android.content.Context
import com.steven.nightlybudget.domain.Blank
import com.steven.nightlybudget.domain.BudgetItem
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId

/** Pinning, the undo point, and keeping a newer build's fields through a save. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SnapshotSafetyTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val dir = File(context.filesDir, "snapshots")

    @Before
    fun clear() {
        dir.deleteRecursively()
        dir.mkdirs()
        BudgetStore.rememberUndo(context, null)
    }

    private fun write(name: String, savedAt: LocalDateTime): File {
        val file = File(dir, name)
        file.writeText("{}")
        file.setLastModified(savedAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
        return file
    }

    @Test
    fun `a pinned copy survives pruning while its neighbour does not`() {
        write("daily-2001-01-01.json", LocalDateTime.of(2001, 1, 1, 9, 0))
        for (day in 2..15) {
            write("daily-2001-01-%02d.json".format(day), LocalDateTime.of(2001, 1, day, 9, 0))
        }
        BudgetStore.setPinned(context, "daily-2001-01-01.json", true)
        assertTrue(BudgetStore.isPinned(context, "daily-2001-01-01.json"))

        BudgetStore.snapshot(context, Blank.state(), "test")

        val names = BudgetStore.snapshots(context).map { it.name }
        assertTrue("the pinned copy must survive", names.contains("daily-2001-01-01.json"))
        assertFalse("the next oldest is the one pruned", names.contains("daily-2001-01-02.json"))

        BudgetStore.setPinned(context, "daily-2001-01-01.json", false)
        assertFalse(BudgetStore.isPinned(context, "daily-2001-01-01.json"))
    }

    @Test
    fun `the undo point is remembered until it is used`() {
        assertNull(BudgetStore.undoPoint(context))

        BudgetStore.rememberUndo(context, "20261124-183000-before-import.json")
        val point = BudgetStore.undoPoint(context)
        assertEquals("20261124-183000-before-import.json", point?.first)
        assertTrue((point?.second ?: 0L) > 0L)

        BudgetStore.rememberUndo(context, null)
        assertNull(BudgetStore.undoPoint(context))
    }

    @Test
    fun `a newer build's fields are kept when this build saves`() {
        val document = File(context.filesDir, "nightly_budget.json")
        document.writeText(
            JSONObject()
                .put("schema", 2)
                .put("futureFeature", "keep me")
                .put("settings", JSONObject().put("futureSetting", 7).put("shiftMinutes", 300))
                .put("balances", JSONObject().put("BANK", 5_000L))
                .put(
                    "items",
                    org.json.JSONArray().put(
                        JSONObject()
                            .put("id", "rent")
                            .put("name", "Rent")
                            .put("amountCents", 12_000L)
                            .put("futureBillField", "keep me too"),
                    ),
                )
                .toString(),
        )

        val state = Blank.state().copy(
            items = listOf(BudgetItem(id = "rent", name = "Rent", amountCents = 12_000L)),
        )
        assertTrue(BudgetStore.save(context, state))

        val saved = JSONObject(document.readText())
        assertEquals("keep me", saved.optString("futureFeature"))
        assertEquals(7, saved.optJSONObject("settings")?.optInt("futureSetting"))
        // A newer build's field inside a row survives too, matched by the row's own id.
        assertEquals(
            "keep me too",
            saved.optJSONArray("items")?.optJSONObject(0)?.optString("futureBillField"),
        )
    }
}
