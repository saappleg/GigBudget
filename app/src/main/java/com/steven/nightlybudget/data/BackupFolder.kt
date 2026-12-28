package com.steven.nightlybudget.data

import com.steven.nightlybudget.domain.DomainText

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.BackupHealth
import com.steven.nightlybudget.domain.BackupStatus
import com.steven.nightlybudget.domain.BackupVerifyResult
import com.steven.nightlybudget.domain.ProFeature
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * A weekly sealed copy written into a folder the driver picks, so a lost phone does not take the
 * month with it. The file is sealed with the driver's passphrase, which is why the folder can be a
 * cloud drive: what lands there is unreadable without it.
 *
 * The passphrase itself is kept on this phone behind the Keystore, and only so the weekly copy can be
 * written without asking every time. That is a deliberate trade — a copy nobody can open is not a
 * backup — and Settings says so where the folder is chosen.
 *
 * A copy is only worth as much as the last test that opened it, so the prefs also remember when the
 * newest copy was last tested and whether it opened. Testing reads the folder and the sealed file;
 * it never touches the live document.
 */
object BackupFolder {
    private const val PREFS = "nightly_budget_backup"
    private const val KEY_TREE = "tree"
    private const val KEY_PASSPHRASE = "passphrase"
    private const val KEY_LAST = "lastWritten"
    private const val KEY_CHECK_AT = "lastCheckAt"
    private const val KEY_CHECK_OK = "lastCheckOk"
    private const val KEY_WRITE_FAILED = "lastWriteFailed"
    private const val BACKUP_PREFIX = "nightly-budget-"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun folder(context: Context): Uri? =
        prefs(context).getString(KEY_TREE, null)?.let(Uri::parse)

    fun setFolder(context: Context, uri: Uri?) {
        prefs(context).edit().apply {
            if (uri == null) remove(KEY_TREE) else putString(KEY_TREE, uri.toString())
        }.apply()
        BackupScheduler.sync(context)
    }

    fun passphrase(context: Context): String? =
        prefs(context).getString(KEY_PASSPHRASE, null)
            ?.let { SnapshotCrypto.reveal(it) }
            ?.takeIf { it.isNotBlank() }

    fun setPassphrase(context: Context, passphrase: String?) {
        prefs(context).edit().apply {
            if (passphrase.isNullOrBlank()) {
                remove(KEY_PASSPHRASE)
            } else {
                putString(KEY_PASSPHRASE, SnapshotCrypto.protect(passphrase))
            }
        }.apply()
        BackupScheduler.sync(context)
    }

    fun lastWritten(context: Context): Long = prefs(context).getLong(KEY_LAST, 0L)

    fun lastCheck(context: Context): Long = prefs(context).getLong(KEY_CHECK_AT, 0L)

    fun isSetUp(context: Context): Boolean = folder(context) != null && passphrase(context) != null

    /** Due once a week, and only when there is somewhere to write and a passphrase to seal with. */
    fun isDue(context: Context): Boolean =
        isSetUp(context) && System.currentTimeMillis() - lastWritten(context) >= BackupHealth.WEEK_MILLIS

    fun writeIfDue(context: Context, state: AppState): Boolean {
        // An app open is also the cheap moment to make sure the daily worker still exists, so a
        // phone that set up the folder before the worker existed starts getting scheduled copies.
        BackupScheduler.sync(context)
        return if (isDue(context)) write(context, state) else false
    }

    /**
     * Writes one sealed copy into the chosen folder. A failed write is not an error the driver has to
     * deal with at startup; the status line in Settings shows when the last copy actually landed.
     */
    fun write(context: Context, state: AppState): Boolean = runCatching {
        if (!state.settings.entitlements.grants(ProFeature.ENCRYPTED_SYNC)) return false
        val tree = folder(context) ?: return false
        val pass = passphrase(context) ?: return false
        val sealed = BackupSeal.seal(BudgetStore.encode(state).toString(), pass) ?: return false
        val resolver = context.contentResolver
        val parent = DocumentsContract.buildDocumentUriUsingTree(
            tree,
            DocumentsContract.getTreeDocumentId(tree),
        )
        val stamp = DateTimeFormatter.ofPattern("yyyyMMdd").format(LocalDateTime.now())
        val child = DocumentsContract.createDocument(
            resolver,
            parent,
            "application/json",
            "$BACKUP_PREFIX$stamp.json",
        ) ?: error(DomainText.t("backup file could not be created", "no se pudo crear el archivo de copia"))
        try {
            resolver.openOutputStream(child)?.use { it.write(sealed.toByteArray()) }
                ?: error(DomainText.t("backup could not be written", "no se pudo escribir la copia"))
            val written = resolver.openInputStream(child)?.use {
                it.readBytes().toString(Charsets.UTF_8)
            } ?: error(DomainText.t("backup could not be read back", "no se pudo volver a leer la copia"))
            val plain = BackupSeal.open(written, pass)
                ?: error(DomainText.t("backup could not be opened", "no se pudo abrir la copia"))
            BudgetStore.decode(org.json.JSONObject(plain))
        } catch (error: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, child) }
            throw error
        }
        prefs(context).edit()
            .putLong(KEY_LAST, System.currentTimeMillis())
            .remove(KEY_WRITE_FAILED)
            .apply()
        true
    }.onFailure {
        prefs(context).edit().putLong(KEY_WRITE_FAILED, System.currentTimeMillis()).apply()
        AppLog.record(context, "weekly backup", it)
    }.getOrDefault(false)

    /**
     * The newest sealed copy in the folder, read back and opened end to end with the kept
     * passphrase, then decoded with the same validation a restore uses. The live document is never
     * touched. The result and its time are remembered so the status line can say when it last ran.
     */
    fun verifyLatest(context: Context): BackupVerifyResult {
        val result = runCatching { verifyLatestInFolder(context) }
            .onFailure { AppLog.record(context, "backup test", it) }
            .getOrElse {
                BackupVerifyResult.Damaged(
                    DomainText.t("the folder could not be read", "no se pudo leer la carpeta"),
                )
            }
        if (result != BackupVerifyResult.NotSetUp) {
            prefs(context).edit()
                .putLong(KEY_CHECK_AT, System.currentTimeMillis())
                .putBoolean(KEY_CHECK_OK, result is BackupVerifyResult.Ok)
                .apply()
        }
        return result
    }

    private fun verifyLatestInFolder(context: Context): BackupVerifyResult {
        val tree = folder(context) ?: return BackupVerifyResult.NotSetUp
        val pass = passphrase(context) ?: return BackupVerifyResult.NotSetUp
        val resolver = context.contentResolver
        val treeId = DocumentsContract.getTreeDocumentId(tree)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, treeId)
        var newestId: String? = null
        var newestName: String? = null
        var newestStamp = Long.MIN_VALUE
        var newestAnyId: String? = null
        var newestAnyName: String? = null
        var newestAnyStamp = Long.MIN_VALUE
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        resolver.query(children, projection, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(1) ?: continue
                val id = cursor.getString(0) ?: continue
                val stamp = if (cursor.isNull(2)) 0L else cursor.getLong(2)
                if (!name.endsWith(".json", ignoreCase = true)) continue
                if (stamp > newestAnyStamp || (stamp == newestAnyStamp && name > (newestAnyName ?: ""))) {
                    newestAnyStamp = stamp
                    newestAnyId = id
                    newestAnyName = name
                }
                if (!name.startsWith(BACKUP_PREFIX)) continue
                if (stamp > newestStamp || (stamp == newestStamp && name > (newestName ?: ""))) {
                    newestStamp = stamp
                    newestId = id
                    newestName = name
                }
            }
        }
        // Prefer a file this app wrote; fall back to any JSON file so a renamed copy can still be
        // tested and is then reported as "not a sealed copy" instead of silently ignored.
        val docId = newestId ?: newestAnyId ?: return BackupVerifyResult.NoFile
        val docUri = DocumentsContract.buildDocumentUriUsingTree(tree, docId)
        val text = resolver.openInputStream(docUri)?.use {
            it.readBytes().toString(Charsets.UTF_8)
        } ?: return BackupVerifyResult.Damaged(
            DomainText.t("the newest copy could not be read", "no se pudo leer la copia más reciente"),
        )
        if (!BackupSeal.isSealed(text)) {
            return BackupVerifyResult.Damaged(
                DomainText.t(
                    "the newest JSON file in the folder is not a sealed copy",
                    "el archivo JSON más reciente de la carpeta no es una copia sellada",
                ),
            )
        }
        val plain = BackupSeal.open(text, pass) ?: return BackupVerifyResult.WrongPassphrase
        val state = try {
            BudgetStore.decodeBackup(org.json.JSONObject(plain))
        } catch (error: Exception) {
            return BackupVerifyResult.Damaged(
                error.message?.takeIf { it.isNotBlank() }
                    ?: DomainText.t("the copy is damaged", "la copia está dañada"),
            )
        }
        val bills = state.items.size
        val nights = state.shifts.size
        return BackupVerifyResult.Ok(
            DomainText.t(
                "Newest copy opened: $bills ${if (bills == 1) "bill" else "bills"}, " +
                    "$nights ${if (nights == 1) "night" else "nights"}.",
                "Copia más reciente abierta: $bills ${if (bills == 1) "factura" else "facturas"}, " +
                    "$nights ${if (nights == 1) "noche" else "noches"}.",
            ),
        )
    }

    /** The status line for the weekly copy, from the last write, last test and last failure. */
    fun readStatus(context: Context, nowMillis: Long = System.currentTimeMillis()): BackupStatus {
        val p = prefs(context)
        val checkOk: Boolean? = if (p.contains(KEY_CHECK_OK)) p.getBoolean(KEY_CHECK_OK, false) else null
        return BackupHealth.read(
            folderSet = folder(context) != null,
            passphraseSet = passphrase(context) != null,
            lastWrittenMillis = p.getLong(KEY_LAST, 0L),
            lastCheckMillis = p.getLong(KEY_CHECK_AT, 0L),
            lastCheckOk = checkOk,
            nowMillis = nowMillis,
            lastWriteFailedMillis = p.getLong(KEY_WRITE_FAILED, 0L),
        )
    }

    /** "3 days ago" for the Settings status line, or null when nothing has been written yet. */
    fun lastWrittenLabel(context: Context): String? =
        BackupHealth.agoLabel(lastWritten(context), System.currentTimeMillis())

    /** "yesterday" for the last test, or null when the newest copy has never been tested. */
    fun lastCheckLabel(context: Context): String? =
        BackupHealth.agoLabel(lastCheck(context), System.currentTimeMillis())
}
