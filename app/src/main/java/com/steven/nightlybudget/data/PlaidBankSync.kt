package com.steven.nightlybudget.data

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AccountKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class PlaidBankAccountSnapshot(
    val accountId: String,
    val name: String,
    val mask: String?,
    val type: String,
    val subtype: String?,
    val currentCents: Long?,
    val availableCents: Long?,
    val currencyCode: String?,
    val assignedBudgetAccount: Account? = null,
)

data class PlaidLinkedItemSnapshot(
    val itemId: String,
    val institutionName: String,
    val accounts: List<PlaidBankAccountSnapshot>,
    val refreshedAtMillis: Long,
)

data class PlaidBalanceState(
    val workerUrl: String = "",
    val hasGateToken: Boolean = false,
    val items: List<PlaidLinkedItemSnapshot> = emptyList(),
    val isLoading: Boolean = false,
    val isLocked: Boolean = false,
    val errorMessage: String? = null,
    val moneySyncBatchAtMillis: Long? = null,
)

private data class StoredPlaidItem(
    val accessToken: String,
    val snapshot: PlaidLinkedItemSnapshot,
)

private data class PlaidVaultData(
    val workerUrl: String = "",
    val gateToken: String = "",
    val clientUserId: String = java.util.UUID.randomUUID().toString(),
    val items: List<StoredPlaidItem> = emptyList(),
)

/**
 * Talks to the owner's private Plaid Worker. Plaid credentials stay on that server; only the
 * access token for a linked Item comes back to this device, where this class keeps it in an
 * Android Keystore-encrypted file that is outside the budget/export document.
 */
class PlaidBankSync(context: Context) {
    private val vault = PlaidVault(context.applicationContext)
    private val lock = Mutex()
    private var stored = vault.load()
    private var storageError: String? = null
    private val _state = MutableStateFlow(stored.toPublicState())
    val state: StateFlow<PlaidBalanceState> = _state.asStateFlow()

    init {
        storageError = vault.readError
        if (storageError != null) {
            _state.value = PlaidBalanceState(isLocked = true, errorMessage = storageError)
        }
    }

    /** The worker URL and its private gate token are encrypted locally with the Plaid Item tokens. */
    @Synchronized
    fun configure(workerUrl: String, gateToken: String): String? {
        if (storageError != null) return storageError
        val cleanUrl = workerUrl.trim().trimEnd('/')
        val uri = Uri.parse(cleanUrl)
        if (uri.scheme != "https" || uri.host.isNullOrBlank() ||
            uri.userInfo != null || !uri.query.isNullOrBlank() || !uri.fragment.isNullOrBlank()
        ) {
            return "Use the full HTTPS URL for your private Plaid Worker."
        }
        val key = gateToken.trim().ifBlank { stored.gateToken }
        if (key.length < 32) return "Enter the private Worker access key (at least 32 characters)."
        return runCatching {
            stored = stored.copy(workerUrl = cleanUrl, gateToken = key)
            vault.save(stored)
            publish()
            null
        }.getOrElse { "Could not securely save the connection settings on this device." }
    }

    suspend fun createLinkToken(): String = serialized {
        requireConfigured()
        val response = post("/api/link-token", JSONObject().put("client_user_id", stored.clientUserId))
        response.getString("link_token")
    }

    /** Exchanges the one-use Link public token, then reads the first live bank balance. */
    suspend fun finishLink(publicToken: String, institutionName: String) = serialized {
        requireConfigured()
        val exchanged = post("/api/exchange", JSONObject().put("public_token", publicToken))
        val accessToken = exchanged.getString("access_token")
        val itemId = exchanged.getString("item_id")
        val provisional = StoredPlaidItem(
            accessToken = accessToken,
            snapshot = PlaidLinkedItemSnapshot(
                itemId = itemId,
                institutionName = institutionName.trim().take(100).ifBlank { "Bank account" },
                accounts = emptyList(),
                refreshedAtMillis = 0L,
            ),
        )
        stored = stored.copy(items = stored.items.filterNot { it.snapshot.itemId == itemId } + provisional)
        vault.save(stored)
        publish()
        refreshItem(provisional)
    }

    /** Refresh is explicit: each successful Balance request may be billable outside Plaid Trial. */
    suspend fun refreshBalances(): Pair<Int, Int> = serialized {
        requireConfigured()
        val items = stored.items.toList()
        _state.value = _state.value.copy(moneySyncBatchAtMillis = null)
        val batchAtMillis = maxOf(System.currentTimeMillis(), (items.maxOfOrNull {
            it.snapshot.refreshedAtMillis
        } ?: 0L) + 1L)
        var updated = 0
        var failed = 0
        items.forEach { item ->
            try {
                refreshItem(item, batchAtMillis)
                updated++
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: Exception) {
                failed++
            }
        }
        if (updated > 0) _state.value = _state.value.copy(moneySyncBatchAtMillis = batchAtMillis)
        if (failed > 0) throw IOException(
            if (updated == 0) "Could not refresh bank balances. Check the connection and try again."
            else "Updated $updated bank connection${if (updated == 1) "" else "s"}; $failed could not refresh.",
        )
        updated to failed
    }

    /** Revokes access at Plaid first; local credentials remain available if that request fails. */
    suspend fun disconnect(itemId: String) = serialized {
        requireConfigured()
        val item = stored.items.firstOrNull { it.snapshot.itemId == itemId }
            ?: throw IOException("That bank connection is no longer saved.")
        post("/api/remove", JSONObject().put("access_token", item.accessToken))
        stored = stored.copy(items = stored.items.filterNot { it.snapshot.itemId == itemId })
        vault.save(stored)
        publish()
    }

    private suspend fun refreshItem(item: StoredPlaidItem, refreshedAtMillis: Long = System.currentTimeMillis()) {
        val response = post("/api/balance", JSONObject().put("access_token", item.accessToken))
        val previousAssignments = item.snapshot.accounts.associate { it.accountId to it.assignedBudgetAccount }
        val accounts = response.optJSONArray("accounts").toSnapshots().map { account ->
            account.copy(assignedBudgetAccount = previousAssignments[account.accountId])
        }
        // A missing or reclassified assigned account must not silently drop cash from Money.
        if (hasMissingAssignedAccount(previousAssignments, accounts)) {
            throw IOException("An assigned bank account is missing or no longer eligible. Review its Money assignment.")
        }
        val updatedItem = item.copy(
            snapshot = item.snapshot.copy(
                accounts = accounts,
                refreshedAtMillis = refreshedAtMillis,
            ),
        )
        val nextStored = stored.copy(
            items = stored.items.map { saved ->
                if (saved.snapshot.itemId == item.snapshot.itemId) updatedItem else saved
            },
        )
        vault.save(nextStored)
        stored = nextStored
        publish()
    }

    /** Assigns an eligible USD cash account to a budget balance, or leaves it Plaid-only with null. */
    @Synchronized
    fun setAccountAssignment(itemId: String, accountId: String, target: Account?): String? {
        if (storageError != null) return storageError
        val item = stored.items.firstOrNull { it.snapshot.itemId == itemId }
            ?: return "That bank connection is no longer saved."
        val account = item.snapshot.accounts.firstOrNull { it.accountId == accountId }
            ?: return "That bank account is no longer available. Refresh balances and try again."
        if (!account.type.equals("depository", ignoreCase = true) ||
            !account.currencyCode.equals("USD", ignoreCase = true)
        ) return "Only USD cash accounts can be assigned to a budget balance."
        return runCatching {
            val updatedItem = item.copy(
                snapshot = item.snapshot.copy(
                    accounts = item.snapshot.accounts.map { existing ->
                        if (existing.accountId == accountId) existing.copy(assignedBudgetAccount = target) else existing
                    },
                ),
            )
            val nextStored = stored.copy(items = stored.items.map { if (it.snapshot.itemId == itemId) updatedItem else it })
            vault.save(nextStored)
            stored = nextStored
            publish()
            null
        }.getOrElse { "Could not securely save the account assignment on this device." }
    }

    private suspend fun post(path: String, body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val connection = (URL(stored.workerUrl + path).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 45_000
            doOutput = true
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Authorization", "Bearer ${stored.gateToken}")
        }
        try {
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val response = runCatching { JSONObject(text) }.getOrNull()
            if (code !in 200..299) {
                val detail = response?.optString("error")?.takeIf { it.isNotBlank() }
                throw IOException(detail?.take(180) ?: "Plaid Worker request failed ($code).")
            }
            response ?: throw IOException("Plaid Worker returned an unreadable response.")
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun <T> serialized(block: suspend () -> T): T {
        lock.lock()
        _state.value = _state.value.copy(isLoading = true, errorMessage = null)
        try {
            if (storageError != null) throw IOException(storageError)
            return block()
        } catch (error: Exception) {
            if (error !is kotlinx.coroutines.CancellationException) {
                _state.value = _state.value.copy(errorMessage = error.message ?: "Bank balance request failed.")
            }
            throw error
        } finally {
            _state.value = _state.value.copy(isLoading = false)
            lock.unlock()
        }
    }

    private fun requireConfigured() {
        if (stored.workerUrl.isBlank() || stored.gateToken.isBlank()) {
            throw IOException("Set up the private Plaid Worker first.")
        }
    }

    @Synchronized
    private fun publish() {
        val previous = _state.value
        _state.value = stored.toPublicState().copy(
            isLoading = previous.isLoading,
            moneySyncBatchAtMillis = previous.moneySyncBatchAtMillis,
        )
    }

    private fun PlaidVaultData.toPublicState() = PlaidBalanceState(
        workerUrl = workerUrl,
        hasGateToken = gateToken.isNotBlank(),
        items = items.map { it.snapshot }.sortedBy { it.institutionName.lowercase() },
    )

    private fun JSONArray?.toSnapshots(): List<PlaidBankAccountSnapshot> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { index ->
            val account = optJSONObject(index) ?: return@mapNotNull null
            val balances = account.optJSONObject("balances") ?: JSONObject()
            val accountId = account.optString("account_id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            PlaidBankAccountSnapshot(
                accountId = accountId,
                name = account.optString("name", "Account").take(100),
                mask = account.optString("mask").takeIf { it.isNotBlank() && it != "null" },
                type = account.optString("type", "unknown").take(40),
                subtype = account.optString("subtype").takeIf { it.isNotBlank() && it != "null" }?.take(40),
                currentCents = balances.optCents("current"),
                availableCents = balances.optCents("available"),
                currencyCode = balances.optString("iso_currency_code")
                    .takeIf { it.isNotBlank() && it != "null" }
                    ?: balances.optString("unofficial_currency_code")
                        .takeIf { it.isNotBlank() && it != "null" },
            )
        }
    }

    private fun JSONObject.optCents(field: String): Long? {
        if (isNull(field) || !has(field)) return null
        return runCatching {
            BigDecimal(get(field).toString())
                .multiply(BigDecimal(100))
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact()
        }.getOrNull()
    }
}

/** Keystore-only encrypted storage. A cipher or Keystore failure is closed, never plaintext. */
private class PlaidVault(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "plaid-bank-vault.enc"))
    var readError: String? = null
        private set

    fun load(): PlaidVaultData {
        if (!file.baseFile.exists()) return PlaidVaultData()
        return runCatching {
            val raw = file.openRead().bufferedReader(Charsets.UTF_8).use { it.readText() }
            val plain = decrypt(raw) ?: error("Bank connection data could not be unlocked.")
            decode(JSONObject(plain))
        }.onFailure { readError = "Bank connection data could not be unlocked. Keep this app on this phone and do not clear app storage." }
            .getOrDefault(PlaidVaultData())
    }

    fun save(data: PlaidVaultData) {
        check(readError == null) { "Bank connection data could not be unlocked." }
        val encrypted = encrypt(encode(data))
        var stream = file.startWrite()
        try {
            stream.write(encrypted.toByteArray(Charsets.UTF_8))
            file.finishWrite(stream)
        } catch (error: Exception) {
            file.failWrite(stream)
            throw error
        }
    }

    private fun encode(data: PlaidVaultData): String = JSONObject().apply {
        put("schema", 1)
        put("workerUrl", data.workerUrl)
        put("gateToken", data.gateToken)
        put("clientUserId", data.clientUserId)
        put("items", JSONArray().apply {
            data.items.forEach { stored ->
                val snapshot = stored.snapshot
                put(JSONObject().apply {
                    put("accessToken", stored.accessToken)
                    put("itemId", snapshot.itemId)
                    put("institutionName", snapshot.institutionName)
                    put("refreshedAtMillis", snapshot.refreshedAtMillis)
                    put("accounts", JSONArray().apply {
                        snapshot.accounts.forEach { account ->
                            put(JSONObject().apply {
                                put("accountId", account.accountId)
                                put("name", account.name)
                                put("mask", account.mask ?: JSONObject.NULL)
                                put("type", account.type)
                                put("subtype", account.subtype ?: JSONObject.NULL)
                                put("currentCents", account.currentCents ?: JSONObject.NULL)
                                put("availableCents", account.availableCents ?: JSONObject.NULL)
                                put("currencyCode", account.currencyCode ?: JSONObject.NULL)
                                put("assignedBudgetAccount", account.assignedBudgetAccount?.let { target ->
                                    JSONObject().apply {
                                        put("id", target.id)
                                        put("label", target.label)
                                        put("kind", target.kind.name)
                                    }
                                } ?: JSONObject.NULL)
                            })
                        }
                    })
                })
            }
        })
    }.toString()

    private fun decode(json: JSONObject): PlaidVaultData {
        check(json.optInt("schema") == 1) { "Unsupported bank vault format." }
        val items = json.optJSONArray("items") ?: JSONArray()
        return PlaidVaultData(
            workerUrl = json.optString("workerUrl"),
            gateToken = json.optString("gateToken"),
            clientUserId = json.optString("clientUserId").ifBlank { java.util.UUID.randomUUID().toString() },
            items = (0 until items.length()).mapNotNull { index ->
                val item = items.optJSONObject(index) ?: return@mapNotNull null
                val itemId = item.optString("itemId").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val accounts = item.optJSONArray("accounts") ?: JSONArray()
                StoredPlaidItem(
                    accessToken = item.optString("accessToken"),
                    snapshot = PlaidLinkedItemSnapshot(
                        itemId = itemId,
                        institutionName = item.optString("institutionName", "Bank account").take(100),
                        refreshedAtMillis = item.optLong("refreshedAtMillis", 0L).coerceAtLeast(0L),
                        accounts = (0 until accounts.length()).mapNotNull { accountIndex ->
                            val account = accounts.optJSONObject(accountIndex) ?: return@mapNotNull null
                            PlaidBankAccountSnapshot(
                                accountId = account.optString("accountId"),
                                name = account.optString("name", "Account").take(100),
                                mask = account.optNullableString("mask"),
                                type = account.optString("type", "unknown").take(40),
                                subtype = account.optNullableString("subtype"),
                                currentCents = account.optNullableLong("currentCents"),
                                availableCents = account.optNullableLong("availableCents"),
                                currencyCode = account.optNullableString("currencyCode"),
                                assignedBudgetAccount = readAssignedAccount(account.opt("assignedBudgetAccount")),
                            )
                        },
                    ),
                )
            }.filter { it.accessToken.isNotBlank() },
        )
    }

    /**
     * The Money account a Plaid balance is assigned to. New vaults keep the whole account row, so a
     * bank or gig account the driver added survives a reload; vaults written before added accounts
     * existed stored only the name, which is always a built-in one.
     */
    private fun readAssignedAccount(value: Any?): Account? = when (value) {
        is JSONObject -> {
            val id = value.optString("id", "")
            val kind = runCatching { AccountKind.valueOf(value.optString("kind", "")) }.getOrNull()
            Account.builtIn(id) ?: if (Account.isCustomId(id) && kind != null) {
                Account(
                    id = id,
                    label = value.optString("label", "").let { Account.cleanLabel(it) } ?: id,
                    kind = kind,
                )
            } else null
        }
        is String -> Account.builtIn(value)
        else -> null
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return "plaid-v1:" + Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(encrypted, Base64.NO_WRAP)
    }

    private fun decrypt(value: String): String? = runCatching {
        val parts = value.split(":")
        require(parts.size == 3 && parts[0] == "plaid-v1")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            secretKey(),
            GCMParameterSpec(128, Base64.decode(parts[1], Base64.NO_WRAP)),
        )
        String(cipher.doFinal(Base64.decode(parts[2], Base64.NO_WRAP)), Charsets.UTF_8)
    }.getOrNull()

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    private fun JSONObject.optNullableString(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() && it != "null" }

    private fun JSONObject.optNullableLong(key: String): Long? =
        if (isNull(key)) null else runCatching { getLong(key) }.getOrNull()

    companion object {
        private const val KEY_ALIAS = "gig_budget_plaid_vault_key"
    }
}
