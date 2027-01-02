package com.steven.nightlybudget.data

import android.content.Context
import android.content.ContextWrapper
import com.steven.nightlybudget.domain.Shift
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ImportSaveTest {
    @Test fun amendmentsAndAdditionsSaveTogether() {
        val repo = BudgetRepository(RuntimeEnvironment.getApplication())
        val original = Shift("first", "2027-01-04", uberCents = 1000L)
        repo.logShift(original)
        val amended = original.copy(uberCents = 1500L)
        val addition = Shift("second", "2027-01-05", lyftCents = 2000L)
        assertTrue(repo.importShifts(listOf(amended), listOf(addition)))
        assertEquals(setOf(amended.id, addition.id), repo.state.value.shifts.map { it.id }.toSet())
        val before = repo.state.value
        assertFalse(repo.importShifts(listOf(amended.copy(id = "missing")), emptyList()))
        assertEquals(before, repo.state.value)
    }

    @Test fun failedImportKeepsThePreviousDocument() {
        val app = RuntimeEnvironment.getApplication()
        val marker = File.createTempFile("invalid-directory", ".tmp", app.cacheDir)
        val context = object : ContextWrapper(app as Context) {
            override fun getFilesDir(): File = File(marker, "files")
        }
        try {
            val repo = BudgetRepository(context)
            val before = repo.state.value
            assertFalse(repo.importShifts(emptyList(), listOf(Shift("new", "2027-01-04", uberCents = 1000L))))
            assertEquals(before, repo.state.value)
            assertNotNull(repo.saveError.value)
        } finally {
            marker.delete()
        }
    }

    @Test fun saveActionReportsFailureAndKeepsTheDraftPossible() {
        val app = RuntimeEnvironment.getApplication()
        val marker = File.createTempFile("invalid-directory", ".tmp", app.cacheDir)
        val context = object : ContextWrapper(app as Context) {
            override fun getFilesDir(): File = File(marker, "files")
        }
        try {
            val repo = BudgetRepository(context)
            val before = repo.state.value
            assertFalse(repo.saveAction { repo.logShift(Shift("new", "2027-01-04", uberCents = 1000L)) })
            assertEquals(before, repo.state.value)
            assertNotNull(repo.saveError.value)
        } finally {
            marker.delete()
        }
    }
}
