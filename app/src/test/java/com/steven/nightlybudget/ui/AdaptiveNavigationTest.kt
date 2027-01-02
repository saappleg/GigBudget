package com.steven.nightlybudget.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveNavigationTest {
    @Test
    fun `compact windows use the bottom dock`() {
        assertFalse(useNavigationRail(320.dp))
        assertFalse(useNavigationRail(599.dp))
    }

    @Test
    fun `medium and expanded windows use the rail`() {
        assertTrue(useNavigationRail(600.dp))
        assertTrue(useNavigationRail(840.dp))
        assertTrue(useNavigationRail(1200.dp))
    }
}
