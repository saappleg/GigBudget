package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSearchTest {
    @Test
    fun `appearance accessibility options are searchable`() {
        assertEquals("look", SettingsSearch.find("wallpaper").first().sectionKey)
        assertEquals("look", SettingsSearch.find("reduce transparency").first().sectionKey)
    }

    @Test
    fun blankAndWhitespaceQueriesMatchNothing() {
        assertTrue(SettingsSearch.find("").isEmpty())
        assertTrue(SettingsSearch.find("   ").isEmpty())
        assertTrue(SettingsSearch.find("\t\n").isEmpty())
    }

    @Test
    fun unknownQueryMatchesNothing() {
        assertTrue(SettingsSearch.find("zzzz-not-a-setting").isEmpty())
    }

    @Test
    fun titlesMatchAndNameTheirSection() {
        val result = SettingsSearch.find("Gemini").first()
        assertEquals("Gemini key", result.title)
        assertEquals("security", result.sectionKey)
        assertEquals("Privacy & security", result.sectionTitle)

        val service = SettingsSearch.find("Service due").single()
        assertEquals("car", service.sectionKey)
    }

    @Test
    fun synonymsOpenTheRightFoldOut() {
        assertEquals("shift", SettingsSearch.find("cutoff").first().sectionKey)
        assertEquals("security", SettingsSearch.find("gemini").first().sectionKey)
        assertEquals("data", SettingsSearch.find("restore").first().sectionKey)
        assertEquals("car", SettingsSearch.find("service").first().sectionKey)
        assertEquals("reports", SettingsSearch.find("tax").first().sectionKey)
        assertEquals("alerts", SettingsSearch.find("nudge").first().sectionKey)
        assertEquals("look", SettingsSearch.find("theme").first().sectionKey)
        assertEquals("data", SettingsSearch.find("backup").first().sectionKey)
        assertEquals("security", SettingsSearch.find("plaid").first().sectionKey)
        assertEquals("widget", SettingsSearch.find("tile").first().sectionKey)
    }

    @Test
    fun queryIsCaseInsensitive() {
        val upper = SettingsSearch.find("BACKUP")
        val lower = SettingsSearch.find("backup")
        assertTrue(upper.isNotEmpty())
        assertEquals(lower, upper)
        assertEquals("reports", SettingsSearch.find("TAX EXPORT").first().sectionKey)
    }

    @Test
    fun everyWordMustMatch() {
        val results = SettingsSearch.find("tax pack")
        assertEquals(listOf("Quarterly tax pack"), results.map { it.title })
        assertEquals("reports", results.single().sectionKey)

        val folder = SettingsSearch.find("backup folder")
        assertTrue(folder.isNotEmpty())
        assertTrue(folder.all { it.sectionKey == "data" })
    }

    @Test
    fun everyResultCarriesARealSectionKey() {
        for (word in listOf("shift", "tax", "restore", "service", "lock", "widget", "pro", "appearance")) {
            val results = SettingsSearch.find(word)
            assertTrue("no result for $word", results.isNotEmpty())
            results.forEach { result ->
                assertTrue(
                    "unknown section ${result.sectionKey} for ${result.title}",
                    SettingsSearch.sections.containsKey(result.sectionKey),
                )
                assertEquals(SettingsSearch.sections[result.sectionKey], result.sectionTitle)
            }
        }
    }

    @Test
    fun accountManagerHasItsOwnSearchEntry() {
        val result = SettingsSearch.find("add account").first()
        assertEquals("Add or remove accounts", result.title)
        assertEquals("gigs", result.sectionKey)
        assertEquals("Accounts & apps", result.sectionTitle)
        assertEquals("gigs", SettingsSearch.find("second bank").first().sectionKey)
        // Plaid still belongs to Privacy & security, not to the accounts panel.
        assertEquals("security", SettingsSearch.find("plaid").first().sectionKey)
    }

    @Test
    fun resultsKeepTheScreenOrder() {
        val results = SettingsSearch.find("export")
        val keys = results.map { it.sectionKey }
        assertTrue(keys.indexOf("reports") in 0..keys.indexOf("data"))
    }
}
