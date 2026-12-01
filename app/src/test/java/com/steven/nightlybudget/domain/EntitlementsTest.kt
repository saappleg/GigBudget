package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EntitlementsTest {

    private val feature = ProFeature.TAX_EXPORT
    private val other = ProFeature.ENCRYPTED_SYNC
    private val now = 1_700_000_000_000L

    @Test
    fun `a free account grants nothing`() {
        val free = Entitlements()
        assertFalse(free.grants(feature, now))
        assertFalse(free.grants(other, now))
    }

    @Test
    fun `pro grants every feature`() {
        val pro = Entitlements(tier = Tier.PRO)
        ProFeature.entries.forEach { assertTrue(pro.grants(it, now)) }
    }

    @Test
    fun `a permanent unlock covers only its own feature`() {
        val unlocked = Entitlements(permanent = setOf(feature))
        assertTrue(unlocked.grants(feature, now))
        assertFalse(unlocked.grants(other, now))
    }

    @Test
    fun `a trial grants until the moment it ends`() {
        val trial = Entitlements(trialEndsAtMillis = now)
        assertFalse("the trial is over at its own end", trial.grants(feature, now))
        assertTrue(trial.grants(feature, now - 1))
    }

    @Test
    fun `the settings carry the entitlement the screens read`() {
        val settings = Settings(tier = Tier.PRO)
        assertTrue(settings.entitlements.grants(feature, now))
        assertEquals(Tier.PRO, settings.entitlements.tier)
    }

    @Test
    fun `a new budget follows the phone and is free`() {
        val settings = Settings()
        assertEquals(ThemeMode.SYSTEM, settings.themeMode)
        assertEquals(Tier.FREE, settings.tier)
        assertTrue(settings.unlockedFeatures.isEmpty())
    }
}
