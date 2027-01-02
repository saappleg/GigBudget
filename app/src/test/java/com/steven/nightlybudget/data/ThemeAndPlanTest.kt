package com.steven.nightlybudget.data

import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.ProFeature
import com.steven.nightlybudget.domain.Settings
import com.steven.nightlybudget.domain.ThemeMode
import com.steven.nightlybudget.domain.Tier
import com.steven.nightlybudget.ui.theme.windowBackgroundColor
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ThemeAndPlanTest {

    @Test
    fun `the theme choice survives a save and load`() {
        ThemeMode.entries.forEach { mode ->
            val reloaded = BudgetStore.decode(
                BudgetStore.encode(AppState(settings = Settings(themeMode = mode))),
            )
            assertEquals(mode, reloaded.settings.themeMode)
        }
    }

    @Test
    fun `appearance options survive a save and load`() {
        for (wallpaperColors in listOf(false, true)) {
            for (reduceTransparency in listOf(false, true)) {
                val settings = Settings(
                    wallpaperColors = wallpaperColors,
                    reduceTransparency = reduceTransparency,
                )
                val loaded = BudgetStore.decode(BudgetStore.encode(AppState(settings = settings))).settings
                assertEquals(wallpaperColors, loaded.wallpaperColors)
                assertEquals(reduceTransparency, loaded.reduceTransparency)
            }
        }
    }

    @Test
    fun `the window behind the first frame follows the app palette`() {
        assertEquals(0xFFF5F7F1.toInt(), windowBackgroundColor(dark = false))
        assertEquals(0xFF0A0A14.toInt(), windowBackgroundColor(dark = true))
    }

    @Test
    fun `the plan and a permanent unlock survive a save and load`() {
        val state = AppState(
            settings = Settings(
                tier = Tier.PRO,
                unlockedFeatures = setOf(ProFeature.MILEAGE_DEDUCTION),
                trialEndsAtMillis = 1_800_000_000_000L,
            ),
        )
        val reloaded = BudgetStore.decode(BudgetStore.encode(state)).settings
        assertEquals(Tier.PRO, reloaded.tier)
        assertEquals(setOf(ProFeature.MILEAGE_DEDUCTION), reloaded.unlockedFeatures)
        assertEquals(1_800_000_000_000L, reloaded.trialEndsAtMillis)
    }

    @Test
    fun `a document without these fields follows the phone and is free`() {
        // Exactly what a build before this one wrote: settings with no theme or plan keys.
        val old = JSONObject("""{"schema":1,"settings":{"onboarded":true}}""")
        val settings = BudgetStore.decode(old).settings
        assertEquals(ThemeMode.SYSTEM, settings.themeMode)
        assertFalse(settings.wallpaperColors)
        assertFalse(settings.reduceTransparency)
        assertEquals(Tier.FREE, settings.tier)
        assertTrue(settings.unlockedFeatures.isEmpty())
        assertEquals(0L, settings.trialEndsAtMillis)
    }

    @Test
    fun `an unknown theme name falls back instead of failing the whole document`() {
        val odd = JSONObject(
            """{"schema":1,"settings":{"onboarded":true,"themeMode":"SEPIA","tier":"GOLD"}}""",
        )
        val settings = BudgetStore.decode(odd).settings
        assertEquals(ThemeMode.SYSTEM, settings.themeMode)
        assertEquals(Tier.FREE, settings.tier)
    }
}
