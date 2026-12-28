package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupHealthTest {

    private val now = 1_800_000_000_000L
    private val day = BackupHealth.DAY_MILLIS

    private fun read(
        folderSet: Boolean = true,
        passphraseSet: Boolean = true,
        lastWrittenMillis: Long = now - day,
        lastCheckMillis: Long = 0L,
        lastCheckOk: Boolean? = null,
        lastWriteFailedMillis: Long = 0L,
    ) = BackupHealth.read(
        folderSet = folderSet,
        passphraseSet = passphraseSet,
        lastWrittenMillis = lastWrittenMillis,
        lastCheckMillis = lastCheckMillis,
        lastCheckOk = lastCheckOk,
        nowMillis = now,
        lastWriteFailedMillis = lastWriteFailedMillis,
    )

    @Test
    fun `no folder is off and names the folder`() {
        val status = read(folderSet = false)
        assertEquals(BackupState.OFF, status.state)
        assertTrue(status.detail.contains("folder", ignoreCase = true))
        assertNull(status.daysSinceWrite)
    }

    @Test
    fun `a folder without a passphrase is off and names the passphrase`() {
        val status = read(passphraseSet = false)
        assertEquals(BackupState.OFF, status.state)
        assertTrue(status.detail.contains("passphrase", ignoreCase = true))
    }

    @Test
    fun `setup with no copy yet is due soon and not zero days old`() {
        val status = read(lastWrittenMillis = 0L)
        assertEquals(BackupState.DUE_SOON, status.state)
        assertEquals("No copy yet", status.headline)
        assertNull(status.daysSinceWrite)
    }

    @Test
    fun `a fresh copy with no test is ok and says it is untested`() {
        val status = read(lastWrittenMillis = now - day)
        assertEquals(BackupState.OK, status.state)
        assertTrue(status.detail.contains("Not tested yet"))
        assertEquals(1L, status.daysSinceWrite)
    }

    @Test
    fun `a fresh copy that opened when tested is healthy`() {
        val status = read(
            lastWrittenMillis = now - 2 * day,
            lastCheckMillis = now - day,
            lastCheckOk = true,
        )
        assertEquals(BackupState.OK, status.state)
        assertEquals("Backup is healthy", status.headline)
        assertEquals(2L, status.daysSinceWrite)
    }

    @Test
    fun `an old passing test does not vouch for a newer copy`() {
        val status = read(
            lastWrittenMillis = now - day,
            lastCheckMillis = now - 3 * day,
            lastCheckOk = true,
        )
        assertEquals(BackupState.OK, status.state)
        assertTrue(status.detail.contains("Not tested yet"))
    }

    @Test
    fun `a copy six days old is due soon`() {
        val status = read(lastWrittenMillis = now - 6 * day)
        assertEquals(BackupState.DUE_SOON, status.state)
        assertEquals("Backup due soon", status.headline)
        assertEquals(6L, status.daysSinceWrite)
    }

    @Test
    fun `a copy exactly one week old is not late yet`() {
        val status = read(lastWrittenMillis = now - BackupHealth.WEEK_MILLIS)
        assertEquals(BackupState.DUE_SOON, status.state)
    }

    @Test
    fun `a copy more than one week old is late`() {
        val status = read(lastWrittenMillis = now - 8 * day)
        assertEquals(BackupState.LATE, status.state)
        assertTrue(status.detail.contains("8 days ago"))
        assertEquals(8L, status.daysSinceWrite)
    }

    @Test
    fun `a failed test wins even when a copy exists`() {
        val status = read(
            lastWrittenMillis = now - day,
            lastCheckMillis = now,
            lastCheckOk = false,
        )
        assertEquals(BackupState.FAILED, status.state)
        assertTrue(status.detail.contains("passphrase", ignoreCase = true))
    }

    @Test
    fun `a failed test before a newer good write is stale`() {
        val status = read(
            lastWrittenMillis = now - day,
            lastCheckMillis = now - 2 * day,
            lastCheckOk = false,
        )
        assertEquals(BackupState.OK, status.state)
    }

    @Test
    fun `a failed write after the last good copy fails the status`() {
        val status = read(
            lastWrittenMillis = now - 3 * day,
            lastWriteFailedMillis = now - day,
        )
        assertEquals(BackupState.FAILED, status.state)
        assertEquals("Last backup failed", status.headline)
    }

    @Test
    fun `a failed write before a later good copy is stale`() {
        val status = read(
            lastWrittenMillis = now - day,
            lastWriteFailedMillis = now - 2 * day,
        )
        assertEquals(BackupState.OK, status.state)
    }

    @Test
    fun `the failed write message stays ahead of the late message`() {
        val status = read(
            lastWrittenMillis = now - 9 * day,
            lastWriteFailedMillis = now - day,
        )
        assertEquals(BackupState.FAILED, status.state)
    }

    @Test
    fun `a failed test with no copy yet still reports the failure`() {
        val status = read(
            lastWrittenMillis = 0L,
            lastCheckMillis = now,
            lastCheckOk = false,
        )
        assertEquals(BackupState.FAILED, status.state)
    }

    @Test
    fun `relative labels read in days`() {
        assertNull(BackupHealth.agoLabel(0L, now))
        assertEquals("earlier today", BackupHealth.agoLabel(now - 60_000L, now))
        assertEquals("yesterday", BackupHealth.agoLabel(now - day, now))
        assertEquals("3 days ago", BackupHealth.agoLabel(now - 3 * day - 60_000L, now))
    }

    @Test
    fun `a future timestamp reads as earlier today instead of a negative age`() {
        assertEquals("earlier today", BackupHealth.agoLabel(now + 5 * day, now))
        val status = read(lastWrittenMillis = now + 5 * day)
        assertEquals(BackupState.OK, status.state)
        assertEquals(0L, status.daysSinceWrite)
    }

    @Test
    fun `verify labels say what to do next`() {
        assertEquals(
            "Newest copy opened: 2 bills, 1 night.",
            BackupHealth.verifyLabel(BackupVerifyResult.Ok("Newest copy opened: 2 bills, 1 night.")),
        )
        assertTrue(BackupHealth.verifyLabel(BackupVerifyResult.NotSetUp).contains("folder"))
        assertTrue(BackupHealth.verifyLabel(BackupVerifyResult.NoFile).contains("No sealed copy"))
        assertTrue(BackupHealth.verifyLabel(BackupVerifyResult.WrongPassphrase).contains("passphrase"))
        assertEquals(
            "The newest copy could not be opened: the copy is damaged.",
            BackupHealth.verifyLabel(BackupVerifyResult.Damaged("the copy is damaged")),
        )
    }
}
