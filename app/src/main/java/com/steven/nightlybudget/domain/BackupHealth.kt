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
                DomainText.t("No backup folder", "Sin carpeta de copia de seguridad"),
                DomainText.t(
                    "Choose a folder to keep a sealed copy in. A cloud drive works, because the copy is unreadable without the passphrase.",
                    "Elige una carpeta para guardar una copia sellada. Sirve una unidad en la nube, porque la copia no se puede leer sin la frase de contraseña.",
                ),
            )
        }
        if (!passphraseSet) {
            return BackupStatus(
                BackupState.OFF,
                DomainText.t("Passphrase needed", "Falta la frase de contraseña"),
                DomainText.t(
                    "Folder set. Add a passphrase to start the weekly copy.",
                    "Carpeta configurada. Agrega una frase de contraseña para iniciar la copia semanal.",
                ),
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
                DomainText.t("Backup failed its test", "La copia de seguridad falló su prueba"),
                DomainText.t(
                    "The newest copy could not be opened with the passphrase kept on this phone. Check the folder and passphrase, then test again or write a new copy.",
                    "La copia más reciente no se pudo abrir con la frase de contraseña guardada en este teléfono. Revisa la carpeta y la frase de contraseña, luego prueba de nuevo o escribe una copia nueva.",
                ),
                days,
            )
        }
        if (lastWriteFailedMillis > 0L && lastWriteFailedMillis > lastWrittenMillis) {
            return BackupStatus(
                BackupState.FAILED,
                DomainText.t("Last backup failed", "Falló la última copia de seguridad"),
                DomainText.t(
                    "The last attempt to write a copy failed. Check the folder, then press Back up now.",
                    "Falló el último intento de escribir una copia. Revisa la carpeta, luego pulsa Respaldar ahora.",
                ),
                days,
            )
        }
        if (lastWrittenMillis <= 0L) {
            return BackupStatus(
                BackupState.DUE_SOON,
                DomainText.t("No copy yet", "Aún no hay copia"),
                DomainText.t(
                    "The first sealed copy is written the next time the app opens, or press Back up now.",
                    "La primera copia sellada se escribe la próxima vez que se abre la app, o pulsa Respaldar ahora.",
                ),
                null,
            )
        }
        val age = (nowMillis - lastWrittenMillis).coerceAtLeast(0L)
        val verified = checkApplies && lastCheckOk == true
        return when {
            age > WEEK_MILLIS -> BackupStatus(
                BackupState.LATE,
                DomainText.t("Backup is late", "La copia de seguridad está atrasada"),
                DomainText.t(
                    "The last copy was $days days ago. The weekly copy should have run by now. Press Back up now to write one.",
                    "La última copia fue hace $days ${if (days == 1L) "día" else "días"}. La copia semanal ya debería haberse ejecutado. Pulsa Respaldar ahora para escribir una.",
                ),
                days,
            )
            age >= DUE_SOON_MILLIS -> BackupStatus(
                BackupState.DUE_SOON,
                DomainText.t("Backup due soon", "La copia de seguridad vence pronto"),
                if (verified) DomainText.t(
                    "The newest copy opened when tested. The weekly copy is due within a day.",
                    "La copia más reciente se abrió al probarla. La copia semanal vence dentro de un día.",
                ) else DomainText.t(
                    "The weekly copy is due within a day. Press Test backup to open the newest copy.",
                    "La copia semanal vence dentro de un día. Pulsa Probar respaldo para abrir la copia más reciente.",
                ),
                days,
            )
            verified -> BackupStatus(
                BackupState.OK,
                DomainText.t("Backup is healthy", "La copia de seguridad está bien"),
                DomainText.t(
                    "The newest copy in the folder opened with your passphrase.",
                    "La copia más reciente de la carpeta se abrió con tu frase de contraseña.",
                ),
                days,
            )
            else -> BackupStatus(
                BackupState.OK,
                DomainText.t("Backup written", "Copia de seguridad escrita"),
                DomainText.t(
                    "Not tested yet. Press Test backup to open the newest copy.",
                    "Aún sin probar. Pulsa Probar respaldo para abrir la copia más reciente.",
                ),
                days,
            )
        }
    }

    /** "earlier today", "yesterday" or "N days ago"; null when [fromMillis] is not a real time. */
    fun agoLabel(fromMillis: Long, nowMillis: Long): String? {
        if (fromMillis <= 0L) return null
        val days = (nowMillis - fromMillis).coerceAtLeast(0L) / DAY_MILLIS
        return when {
            days <= 0L -> DomainText.t("earlier today", "hoy más temprano")
            days == 1L -> DomainText.t("yesterday", "ayer")
            else -> DomainText.t(
                "$days days ago",
                "hace $days ${if (days == 1L) "día" else "días"}",
            )
        }
    }

    /** One plain sentence for the result of testing the newest copy. */
    fun verifyLabel(result: BackupVerifyResult): String = when (result) {
        is BackupVerifyResult.Ok -> result.summary
        BackupVerifyResult.NotSetUp -> DomainText.t(
            "Choose a folder and a passphrase first.",
            "Elige primero una carpeta y una frase de contraseña.",
        )
        BackupVerifyResult.NoFile -> DomainText.t(
            "No sealed copy is in the folder yet. Press Back up now to write the first one.",
            "Aún no hay ninguna copia sellada en la carpeta. Pulsa Respaldar ahora para escribir la primera.",
        )
        BackupVerifyResult.WrongPassphrase -> DomainText.t(
            "The passphrase kept on this phone cannot open the newest copy. Check the passphrase, then test again.",
            "La frase de contraseña guardada en este teléfono no puede abrir la copia más reciente. Revisa la frase de contraseña y prueba de nuevo.",
        )
        is BackupVerifyResult.Damaged -> DomainText.t(
            "The newest copy could not be opened: ${result.reason}.",
            "La copia más reciente no se pudo abrir: ${result.reason}.",
        )
    }
}
