package com.steven.nightlybudget.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.steven.nightlybudget.domain.AppState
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
 */
object BackupFolder {
    private const val PREFS = "nightly_budget_backup"
    private const val WEEK_MILLIS = 7L * 24L * 60L * 60L * 1000L
    private const val KEY_TREE = "tree"
    private const val KEY_PASSPHRASE = "passphrase"
    private const val KEY_LAST = "lastWritten"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun folder(context: Context): Uri? =
        prefs(context).getString(KEY_TREE, null)?.let(Uri::parse)

    fun setFolder(context: Context, uri: Uri?) {
        prefs(context).edit().apply {
            if (uri == null) remove(KEY_TREE) else putString(KEY_TREE, uri.toString())
        }.apply()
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
    }

    fun lastWritten(context: Context): Long = prefs(context).getLong(KEY_LAST, 0L)

    fun isSetUp(context: Context): Boolean = folder(context) != null && passphrase(context) != null

    /** Due once a week, and only when there is somewhere to write and a passphrase to seal with. */
    fun isDue(context: Context): Boolean =
        isSetUp(context) && System.currentTimeMillis() - lastWritten(context) >= WEEK_MILLIS

    fun writeIfDue(context: Context, state: AppState): Boolean =
        if (isDue(context)) write(context, state) else false

    /**
     * Writes one sealed copy into the chosen folder. A failed write is not an error the driver has to
     * deal with at startup; the status line in Settings shows when the last copy actually landed.
     */
    fun write(context: Context, state: AppState): Boolean = runCatching {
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
            "nightly-budget-$stamp.json",
        ) ?: return false
        try {
            resolver.openOutputStream(child)?.use { it.write(sealed.toByteArray()) }
                ?: error("backup could not be written")
            val written = resolver.openInputStream(child)?.use {
                it.readBytes().toString(Charsets.UTF_8)
            } ?: error("backup could not be read back")
            val plain = BackupSeal.open(written, pass) ?: error("backup could not be opened")
            BudgetStore.decode(org.json.JSONObject(plain))
        } catch (error: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, child) }
            throw error
        }
        prefs(context).edit().putLong(KEY_LAST, System.currentTimeMillis()).apply()
        true
    }.onFailure { AppLog.record(context, "weekly backup", it) }.getOrDefault(false)

    /** "3 days ago" for the Settings status line, or null when nothing has been written yet. */
    fun lastWrittenLabel(context: Context): String? {
        val last = lastWritten(context)
        if (last <= 0L) return null
        val days = (System.currentTimeMillis() - last) / (24L * 60L * 60L * 1000L)
        return when {
            days <= 0L -> "earlier today"
            days == 1L -> "yesterday"
            else -> "$days days ago"
        }
    }
}
