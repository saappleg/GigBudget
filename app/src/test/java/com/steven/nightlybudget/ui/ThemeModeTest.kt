package com.steven.nightlybudget.ui

import com.steven.nightlybudget.domain.ThemeMode
import com.steven.nightlybudget.ui.theme.resolveDark
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeModeTest {

    @Test
    fun `system follows the phone in both directions`() {
        assertTrue(resolveDark(ThemeMode.SYSTEM, systemDark = true))
        assertFalse(resolveDark(ThemeMode.SYSTEM, systemDark = false))
    }

    @Test
    fun `light stays light even on a dark phone`() {
        assertFalse(resolveDark(ThemeMode.LIGHT, systemDark = true))
        assertFalse(resolveDark(ThemeMode.LIGHT, systemDark = false))
    }

    @Test
    fun `dark stays dark even on a light phone`() {
        assertTrue(resolveDark(ThemeMode.DARK, systemDark = true))
        assertTrue(resolveDark(ThemeMode.DARK, systemDark = false))
    }
}
