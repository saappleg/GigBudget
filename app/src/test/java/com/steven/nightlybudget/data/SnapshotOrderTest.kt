package com.steven.nightlybudget.data

import android.content.Context
import com.steven.nightlybudget.domain.Blank
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/**
 * Daily copies are named `daily-YYYY-MM-DD` and timestamped ones `YYYYMMDD-HHmmss-reason`, so a
 * plain name sort put every daily copy above every timestamped one. That read out of order and made
 * pruning delete the newest copy instead of the oldest.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SnapshotOrderTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val dir = File(context.filesDir, "snapshots")

    @Before
    fun clear() {
        dir.deleteRecursively()
        dir.mkdirs()
    }

    private fun write(name: String, savedAt: LocalDateTime): File {
        val file = File(dir, name)
        file.writeText("{}")
        val millis = savedAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertTrue("could not set the clock on $name", file.setLastModified(millis))
        return file
    }

    @Test
    fun `daily and timestamped copies interleave by when they were saved`() {
        write("daily-2026-11-01.json", LocalDateTime.of(2026, 11, 1, 9, 0))
        write("20261120-183000-week-close.json", LocalDateTime.of(2026, 11, 20, 18, 30))
        write("daily-2026-11-24.json", LocalDateTime.of(2026, 11, 24, 8, 0))

        assertEquals(
            listOf(
                "daily-2026-11-24.json",
                "20261120-183000-week-close.json",
                "daily-2026-11-01.json",
            ),
            BudgetStore.snapshots(context).map { it.name },
        )
    }

    @Test
    fun `a timestamped copy keeps the time in its own name`() {
        // The file clock can be rewritten by a copy; the stamp in the name cannot.
        write("20261120-183000-week-close.json", LocalDateTime.of(2026, 11, 1, 9, 0))
        write("20261110-070000-before-restore.json", LocalDateTime.of(2026, 11, 24, 8, 0))

        assertEquals(
            listOf("20261120-183000-week-close.json", "20261110-070000-before-restore.json"),
            BudgetStore.snapshots(context).map { it.name },
        )
    }

    @Test
    fun `pruning drops the oldest copy, not the newest`() {
        // Thirteen stale dailies whose names sort above every timestamped copy.
        for (day in 1..13) {
            write(
                "daily-2001-01-%02d.json".format(day),
                LocalDateTime.of(2001, 1, day, 9, 0),
            )
        }
        write("daily-2026-11-24.json", LocalDateTime.of(2026, 11, 24, 8, 0))

        val fresh = BudgetStore.snapshot(context, Blank.state(), "test")

        assertTrue("the fresh copy must survive pruning", fresh != null)
        val names = BudgetStore.snapshots(context).map { it.name }
        assertEquals(14, names.size)
        assertEquals(fresh, names.first())
        assertFalse("the oldest daily copy should have been pruned", names.contains("daily-2001-01-01.json"))
        assertTrue("the newest daily copy should still be here", names.contains("daily-2026-11-24.json"))
    }
}
