package com.steven.nightlybudget.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Robolectric supplies the real `org.json`, which the envelope is written with. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupSealTest {

    private val document = """{"schema":1,"balances":{"CASH":1200}}"""

    @Test
    fun `a sealed backup opens with its own passphrase`() {
        val sealed = BackupSeal.seal(document, "night-owl-42")
        assertTrue(sealed != null)
        assertTrue(BackupSeal.isSealed(sealed!!))
        assertEquals(document, BackupSeal.open(sealed, "night-owl-42"))
    }

    @Test
    fun `the wrong passphrase leaves the file closed`() {
        val sealed = BackupSeal.seal(document, "night-owl-42")!!
        assertNull(BackupSeal.open(sealed, "night-owl-43"))
    }

    @Test
    fun `a plain backup is not mistaken for a sealed one`() {
        assertFalse(BackupSeal.isSealed(document))
        assertNull(BackupSeal.open(document, "night-owl-42"))
    }

    @Test
    fun `a blank passphrase never produces a sealed file`() {
        assertNull(BackupSeal.seal(document, "   "))
    }

    @Test
    fun `the envelope carries no readable figures`() {
        val sealed = BackupSeal.seal(document, "night-owl-42")!!
        // The document's own keys and shape must not survive into the file; the ciphertext is base64,
        // so a bare digit run could occur by chance and is not worth asserting on.
        assertFalse(sealed.contains("\"balances\""))
        assertFalse(sealed.contains(document))
    }
}
