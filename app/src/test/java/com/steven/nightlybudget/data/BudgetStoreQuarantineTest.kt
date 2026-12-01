package com.steven.nightlybudget.data

import com.steven.nightlybudget.domain.Account
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * A damaged or forward-versioned document must never be silently replaced by an empty one: the
 * driver's week is only ever in this file, and the next save would overwrite what is left of it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BudgetStoreQuarantineTest {

    private fun writeDocument(text: String): Pair<File, File> {
        val context = RuntimeEnvironment.getApplication()
        val file = File(context.filesDir, "nightly_budget.json")
        val kept = File(context.filesDir, BudgetStore.UNREADABLE_FILE_NAME)
        val newer = File(context.filesDir, BudgetStore.NEWER_FILE_NAME)
        kept.delete()
        newer.delete()
        file.writeText(text)
        return file to kept
    }

    @Test
    fun aDamagedFileIsKeptBesideTheEmptyApp() {
        val (file, kept) = writeDocument("{ this is not the document")
        val loaded = BudgetStore.load(RuntimeEnvironment.getApplication())
        assertEquals(0L, loaded.totalBalance())
        assertTrue(kept.exists())
        assertEquals("{ this is not the document", kept.readText())
        file.delete()
        kept.delete()
    }

    @Test
    fun aFileFromANewerBuildIsReadAndItsOwnFieldsSurviveASave() {
        val (file, _) = writeDocument(
            """{"schema":2,"balances":{"BANK":5000},"settings":{"onboarded":true},"futureFeature":"keep me"}""",
        )
        val context = RuntimeEnvironment.getApplication()
        val loaded = BudgetStore.load(context)
        assertEquals(5_000L, loaded.balance(Account.BANK))

        // Nothing is lost by opening it, so there is no copy to quarantine; the fields this build
        // does not understand are carried through the next save instead of being dropped.
        val newer = File(context.filesDir, BudgetStore.NEWER_FILE_NAME)
        assertFalse(newer.exists())

        assertTrue(BudgetStore.save(context, loaded))
        assertTrue(file.readText().contains("keep me"))
        file.delete()
    }
}
