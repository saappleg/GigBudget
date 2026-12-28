package com.steven.nightlybudget.domain

/** How the weekly sealed copy is doing, read from what the phone last wrote and tested. */
enum class BackupState { OFF, OK, DUE_SOON, LATE, FAILED }

/**
 * What testing the newest sealed copy in the folder found. It is a plain result rather than a
 * thrown error, because every outcome here is something the driver can act on.
 */
sealed class BackupVerifyResult {
    /** The newest copy was read, opened with the kept passphrase and decoded. */
    data class Ok(val summary: String) : BackupVerifyResult()
    /** No folder or no passphrase is set up yet. */
    data object NotSetUp : BackupVerifyResult()
    /** The folder is set up but holds no copy written by this app. */
    data object NoFile : BackupVerifyResult()
    /** The newest copy could not be opened with the passphrase kept on this phone. */
    data object WrongPassphrase : BackupVerifyResult()
    /** The newest copy or the folder could not be read or decoded. */
    data class Damaged(val reason: String) : BackupVerifyResult()
}

/**
 * The status line for the weekly sealed copy. [daysSinceWrite] is null until a copy has landed, so
 * "never backed up" can never read as "zero days ago".
 */
data class BackupStatus(
    val state: BackupState,
    val headline: String,
    val detail: String,
    val daysSinceWrite: Long? = null,
)

/**
 * The rules behind "is my backup healthy?". Kept free of Android types so every state — missing
 * setup, a fresh copy, a copy nobody tested, a late copy and a failed write or test — is pinned by
 * plain unit tests instead of by a real cloud folder.
 */
object BackupHealth {
    const val DAY_MILLIS = 24L * 60L * 60L * 1000L
    const val WEEK_MILLIS = 7L * DAY_MILLIS

    /** From here on the copy is due, so the card warns before the week runs out. */
    const val DUE_SOON_MILLIS = WEEK_MILLIS - DAY_MILLIS

    fun read(
        folderSet: Boolean,
        passphraseSet: Boolean,
        lastWrittenMillis: Long,
        lastCheckMillis: Long,
        lastCheckOk: Boolean?,
        nowMillis: Long,
        /** When the last write attempt failed, or 0. A later good write makes it stale. */
        lastWriteFailedMillis: Long = 0L,
    ): BackupStatus {
        if (!folderSet) {
            return BackupStatus(
                BackupState.OFF,
                "No backup folder",
                "Choose a folder to keep a sealed copy in. A cloud drive works, because the copy is unreadable without the passphrase.",
            )
        }
        if (!passphraseSet) {
            return BackupStatus(
                BackupState.OFF,
                "Passphrase needed",
                "Folder set. Add a passphrase to start the weekly copy.",
            )
        }
        val days = if (lastWrittenMillis > 0L) {
            ((nowMillis - lastWrittenMillis).coerceAtLeast(0L) / DAY_MILLIS)
        } else {
            null
        }
        val checkApplies = lastCheckMillis > 0L && lastCheckMillis >= lastWrittenMillis
        if (checkApplies && lastCheckOk == false) {
            return BackupStatus(
                BackupState.FAILED,
                "Backup failed its test",
                "The newest copy could not be opened with the passphrase kept on this phone. Check the folder and passphrase, then test again or write a new copy.",
                days,
            )
        }
        if (lastWriteFailedMillis > 0L && lastWriteFailedMillis > lastWrittenMillis) {
            return BackupStatus(
                BackupState.FAILED,
                "Last backup failed",
                "The last attempt to write a copy failed. Check the folder, then press Back up now.",
                days,
            )
        }
        if (lastWrittenMillis <= 0L) {
            return BackupStatus(
                BackupState.DUE_SOON,
                "No copy yet",
                "The first sealed copy is written the next time the app opens, or press Back up now.",
                null,
            )
        }
        val age = (nowMillis - lastWrittenMillis).coerceAtLeast(0L)
        val verified = checkApplies && lastCheckOk == true
        return when {
            age > WEEK_MILLIS -> BackupStatus(
                BackupState.LATE,
                "Backup is late",
                "The last copy was $days days ago. The weekly copy should have run by now. Press Back up now to write one.",
                days,
            )
            age >= DUE_SOON_MILLIS -> BackupStatus(
                BackupState.DUE_SOON,
                "Backup due soon",
                if (verified) "The newest copy opened when tested. The weekly copy is due within a day."
                else "The weekly copy is due within a day. Press Test backup to open the newest copy.",
                days,
            )
            verified -> BackupStatus(
                BackupState.OK,
                "Backup is healthy",
                "The newest copy in the folder opened with your passphrase.",
                days,
            )
            else -> BackupStatus(
                BackupState.OK,
                "Backup written",
                "Not tested yet. Press Test backup to open the newest copy.",
                days,
            )
        }
    }

    /** "earlier today", "yesterday" or "N days ago"; null when [fromMillis] is not a real time. */
    fun agoLabel(fromMillis: Long, nowMillis: Long): String? {
        if (fromMillis <= 0L) return null
        val days = (nowMillis - fromMillis).coerceAtLeast(0L) / DAY_MILLIS
        return when {
            days <= 0L -> "earlier today"
            days == 1L -> "yesterday"
            else -> "$days days ago"
        }
    }

    /** One plain sentence for the result of testing the newest copy. */
    fun verifyLabel(result: BackupVerifyResult): String = when (result) {
        is BackupVerifyResult.Ok -> result.summary
        BackupVerifyResult.NotSetUp -> "Choose a folder and a passphrase first."
        BackupVerifyResult.NoFile -> "No sealed copy is in the folder yet. Press Back up now to write the first one."
        BackupVerifyResult.WrongPassphrase ->
            "The passphrase kept on this phone cannot open the newest copy. Check the passphrase, then test again."
        is BackupVerifyResult.Damaged -> "The newest copy could not be opened: ${result.reason}."
    }
}
