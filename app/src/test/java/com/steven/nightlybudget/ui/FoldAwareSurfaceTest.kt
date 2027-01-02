package com.steven.nightlybudget.ui

import androidx.compose.ui.unit.IntRect
import org.junit.Assert.assertEquals
import org.junit.Test

class FoldAwareSurfaceTest {
    private val window = IntRect(0, 0, 1200, 900)

    @Test
    fun `normal windows and folds outside the window use the full area`() {
        assertEquals(window, safePane(window, emptyList()))
        assertEquals(window, safePane(window, listOf(SeparatingFold(IntRect(1300, 0, 1320, 900), true))))
    }

    @Test
    fun `a vertical hinge leaves the larger pane clear`() {
        val fold = SeparatingFold(IntRect(560, 0, 600, 900), true)
        assertEquals(IntRect(600, 0, 1200, 900), safePane(window, listOf(fold)))
    }

    @Test
    fun `a zero width separating crease still divides the window`() {
        val fold = SeparatingFold(IntRect(600, 0, 600, 900), true)
        assertEquals(IntRect(0, 0, 600, 900), safePane(window, listOf(fold)))
    }

    @Test
    fun `a horizontal hinge leaves the larger pane clear in window coordinates`() {
        val offsetWindow = IntRect(20, 40, 1220, 940)
        val fold = SeparatingFold(IntRect(20, 400, 1220, 420), false)
        assertEquals(IntRect(20, 420, 1220, 940), safePane(offsetWindow, listOf(fold)))
    }
}
