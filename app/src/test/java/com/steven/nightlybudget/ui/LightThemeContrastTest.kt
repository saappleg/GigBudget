package com.steven.nightlybudget.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.steven.nightlybudget.ui.theme.LightScheme
import org.junit.Assert.assertTrue
import org.junit.Test

class LightThemeContrastTest {
    private fun contrast(a: Color, b: Color): Float {
        val x = a.luminance()
        val y = b.luminance()
        return (maxOf(x, y) + 0.05f) / (minOf(x, y) + 0.05f)
    }

    @Test fun lightActionTextHasReadableContrast() {
        listOf(LightScheme.background, LightScheme.surface, LightScheme.surfaceContainerHigh).forEach {
            assertTrue("Primary text on $it", contrast(LightScheme.primary, it) >= 4.5f)
        }
        assertTrue(contrast(LightScheme.onPrimary, LightScheme.primary) >= 4.5f)
    }
}
