package com.steven.nightlybudget.data

import android.content.Context
import android.util.AtomicFile
import java.io.FileOutputStream
import com.steven.nightlybudget.domain.MoneyActivity
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AccountKind
import com.steven.nightlybudget.domain.AutoTransfer
import com.steven.nightlybudget.domain.AutoTransfers
import com.steven.nightlybudget.domain.BackupBalancePrograms
import com.steven.nightlybudget.domain.BackupRepayment
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.BudgetItem
import com.steven.nightlybudget.domain.CarCost
import com.steven.nightlybudget.domain.CarCostKind
import com.steven.nightlybudget.domain.CashRide
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.DomainText
import com.steven.nightlybudget.domain.FareEntry
import com.steven.nightlybudget.domain.FillUp
import com.steven.nightlybudget.domain.GigBlock
import com.steven.nightlybudget.domain.Goal
import com.steven.nightlybudget.domain.NightCost
import com.steven.nightlybudget.domain.NightTargetShare
import com.steven.nightlybudget.domain.Offer
import com.steven.nightlybudget.domain.Payout
import com.steven.nightlybudget.domain.PayoutTiming
import com.steven.nightlybudget.domain.MAX_INSTANT_PAYOUT_FEE_CENTS
import com.steven.nightlybudget.domain.Quest
import com.steven.nightlybudget.domain.Recurrence
import com.steven.nightlybudget.domain.Blank
import com.steven.nightlybudget.domain.Settings
import com.steven.nightlybudget.domain.Shift
import com.steven.nightlybudget.domain.ShiftWindow
import com.steven.nightlybudget.domain.ThemeMode
import com.steven.nightlybudget.domain.Tier
import com.steven.nightlybudget.domain.ProFeature
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Local-only persistence. The whole app state is a small JSON document written atomically
 * to internal storage, so it survives process death, restarts and rotation.
 */
object BudgetStore {
    private const val FILE_NAME = "nightly_budget.json"
    /** Kept beside the document when it cannot be read, instead of being overwritten by the next save. */
    const val UNREADABLE_FILE_NAME = "nightly_budget.unreadable.json"
    /** Kept when the document was written by a newer build than this one. */
    const val NEWER_FILE_NAME = "nightly_budget.from-newer-build.json"
    private const val SCHEMA = 1
    private const val SNAPSHOT_DIR = "snapshots"
    /** Two weeks of restore points: enough to undo a bad week, small enough to leave behind. */
    private const val KEEP_SNAPSHOTS = 14
    /** Marker beside a restore point the driver asked to keep; pruning skips it. */
    private const val KEEP_SUFFIX = ".keep"
    private const val PREFS = "nightly_budget_store"

    fun load(context: Context): AppState {
        val file = File(context.filesDir, FILE_NAME)
        if (!file.exists() && !File(context.filesDir, "$FILE_NAME.bak").exists()) return Blank.state()
        return try {
            val json = AtomicFile(file).openRead().bufferedReader().use { JSONObject(it.readText()) }
            // A file from a newer build is read as far as this build understands it. Its unknown
            // fields are no longer lost: [save] puts them back, so moving between builds does not
            // have to cost the driver the newer build's work.
            decode(json)
        } catch (e: Exception) {
            // Never let a damaged file be replaced by an empty document: keep the bytes so the week
            // can still be recovered by hand, and show the app empty rather than crash.
            quarantine(context, file, UNREADABLE_FILE_NAME)
            Blank.state()
        }
    }

    private fun quarantine(context: Context, file: File, name: String) {
        runCatching {
            val copy = File(context.filesDir, name)
            file.copyTo(copy, overwrite = true)
        }
    }

    /**
     * Writes an automatic restore point and prunes the oldest. The document is committed atomically,
     * so a snapshot is always a whole, readable budget rather than a partial write.
     */
    // Launch-time daily snapshots run on a background thread, so every writer and the prune it
    // performs go through this object's one lock instead of racing a restore-point write.
    @Synchronized
    fun snapshot(context: Context, state: AppState, reason: String): String? = runCatching {
        val stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").format(LocalDateTime.now())
        val safeReason = reason.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
        writeSnapshot(context, state, "$stamp-${safeReason.ifBlank { "auto" }}.json")
    }.onFailure { AppLog.record(context, "snapshot", it) }.getOrNull()

    /**
     * One automatic restore point per day. Fourteen copies then means two weeks of history, not
     * fourteen launches: pruning by count alone let a heavy evening push out every older copy.
     */
    @Synchronized
    fun snapshotDaily(context: Context, state: AppState): String? = runCatching {
        val name = "daily-${Dates.key(LocalDate.now())}.json"
        val existing = File(File(context.filesDir, SNAPSHOT_DIR), name)
        if (existing.exists()) name else writeSnapshot(context, state, name)
    }.onFailure { AppLog.record(context, "daily snapshot", it) }.getOrNull()

    /**
     * Writes, reads back, decodes, then prunes. A restore point that cannot be read back is not a
     * restore point, so it never gets to sit beside the live document as a safety net.
     */
    @Synchronized
    private fun writeSnapshot(context: Context, state: AppState, name: String): String {
        val dir = File(context.filesDir, SNAPSHOT_DIR).apply { mkdirs() }
        val file = File(dir, name)
        file.writeText(SnapshotCrypto.protect(encode(state).toString()))
        val body = SnapshotCrypto.reveal(file.readText()) ?: error("restore point did not read back")
        decode(JSONObject(body))
        // A pinned copy is never pruned: the driver said this is the one to keep, so a month of
        // restores cannot push out the only good week.
        dir.listFiles()
            ?.filterNot { it.name.endsWith(KEEP_SUFFIX) }
            ?.filterNot { isPinned(context, it.name) }
            ?.sortedWith(NEWEST_FIRST)
            ?.drop(KEEP_SNAPSHOTS)
            ?.forEach { it.delete() }
        return file.name
    }

    /** What a restore point holds, so restoring is a decision rather than a leap. */
    data class SnapshotInfo(
        val name: String,
        val savedAt: String,
        val balancesCents: Long,
        val bills: Int,
        val shifts: Int,
        val fillUps: Int,
    )

    fun previewSnapshot(context: Context, name: String): SnapshotInfo? {
        val state = readSnapshot(context, name) ?: return null
        return SnapshotInfo(
            name = name,
            savedAt = snapshotLabel(name),
            balancesCents = state.totalBalance(),
            bills = state.items.count { !it.closed },
            shifts = state.shifts.size,
            fillUps = state.fillUps.size,
        )
    }

    /**
     * "Nov 21, 6:30 PM · before restore" for a timestamped copy, "Nov 24 · daily" for a daily one,
     * and the file name itself when it is not a name this build wrote. One formatter, because the
     * list and the restore dialog must not describe the same file two ways.
     */
    fun snapshotLabel(name: String): String = runCatching {
        if (name.startsWith("daily-")) {
            val date = LocalDate.parse(name.removePrefix("daily-").removeSuffix(".json"))
            return@runCatching date.format(DomainText.formatter("MMM d")) +
                DomainText.t(" · daily", " · diaria")
        }
        val parsed = LocalDateTime.parse(name.take(15), DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
        val reason = name.removeSuffix(".json").split('-').drop(2).joinToString(" ")
        DomainText.formatter("MMM d, h:mm a").format(parsed) +
            if (reason.isBlank()) "" else " · $reason"
    }.getOrDefault(name)

    private fun snapshotDir(context: Context) = File(context.filesDir, SNAPSHOT_DIR)

    /** A pinned copy survives pruning, so a good week can outlive a month of restoring. */
    fun isPinned(context: Context, name: String): Boolean =
        File(snapshotDir(context), "$name$KEEP_SUFFIX").exists()

    fun setPinned(context: Context, name: String, pinned: Boolean) {
        val marker = File(snapshotDir(context), "$name$KEEP_SUFFIX")
        if (pinned) {
            marker.parentFile?.mkdirs()
            marker.writeText("")
        } else {
            marker.delete()
        }
    }

    /**
     * The copy written just before a restore or an import, so it can be put back with one tap. The
     * safety net already existed; this is what lets the driver see it.
     */
    fun rememberUndo(context: Context, name: String?): Boolean =
        prefs(context).edit().apply {
            if (name == null) remove("undoName") else putString("undoName", name)
            putLong("undoAt", System.currentTimeMillis())
        }.commit()

    fun undoPoint(context: Context): Pair<String, Long>? =
        prefs(context).getString("undoName", null)?.let { it to prefs(context).getLong("undoAt", 0L) }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** A copy of the document that could not be read, offered at startup instead of buried. */
    data class Recovery(val name: String, val state: AppState, val bills: Int, val nights: Int)

    fun recoveryCandidate(context: Context): Recovery? =
        quarantined(context).firstNotNullOfOrNull { file ->
            readQuarantined(file)?.let { state ->
                Recovery(file.name, state, state.items.count { !it.closed }, state.shifts.size)
            }
        }

    /** Copies of a document that could not be read, kept for a manual recovery. */
    fun quarantined(context: Context): List<File> = listOf(UNREADABLE_FILE_NAME, NEWER_FILE_NAME)
        .map { File(context.filesDir, it) }
        .filter { it.exists() }

    fun readQuarantined(file: File): AppState? = runCatching {
        decode(JSONObject(file.readText()))
    }.getOrNull()

    fun discardQuarantined(file: File): Boolean = runCatching { file.delete() }.getOrDefault(false)

    /** Newest first, by when each copy was saved rather than by its name. */
    fun snapshots(context: Context): List<File> =
        File(context.filesDir, SNAPSHOT_DIR)
            .listFiles()
            ?.filter { it.isFile && it.name.endsWith(".json") }
            ?.sortedWith(NEWEST_FIRST)
            .orEmpty()

    /**
     * Sorting these by name put every `daily-…` copy above every timestamped one — `d` beats a digit
     * — so the list read out of order and pruning deleted the wrong fourteen.
     */
    private val NEWEST_FIRST = compareByDescending<File> { savedAt(it) }.thenByDescending { it.name }

    /**
     * When a copy was saved. A timestamped name carries its exact minute, so it wins over the file
     * clock (a copy carried over from another phone keeps its own time); a daily copy is named only
     * by its date, so its file clock is the only thing that says when it was written.
     */
    private fun savedAt(file: File): Long {
        val name = file.name
        if (name.startsWith("daily-")) {
            val onDisk = file.lastModified()
            if (onDisk > 0L) return onDisk
            return runCatching {
                LocalDate.parse(name.removePrefix("daily-").removeSuffix(".json"))
                    .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            }.getOrDefault(0L)
        }
        val stamped = runCatching {
            LocalDateTime.parse(name.take(15), DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
                .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }.getOrNull()
        return stamped ?: file.lastModified()
    }

    fun readSnapshot(context: Context, name: String): AppState? = runCatching {
        val raw = File(File(context.filesDir, SNAPSHOT_DIR), name).readText()
        val body = SnapshotCrypto.reveal(raw) ?: error("restore point cannot be opened")
        decode(JSONObject(body))
    }.onFailure { AppLog.record(context, "snapshot read", it) }.getOrNull()

    /** Keep the last committed file if a write fails; callers publish only committed state. */
    fun save(context: Context, state: AppState): Boolean {
        val target = File(context.filesDir, FILE_NAME)
        val fresh = encode(state)
        // Keys this build does not understand are carried through rather than dropped, so a file
        // written by a newer version survives a visit to this one.
        runCatching { mergeUnknown(fresh, JSONObject(target.readText())) }
        val file = AtomicFile(target)
        var stream: FileOutputStream? = null
        return try {
            stream = file.startWrite()
            stream.write(fresh.toString().toByteArray(Charsets.UTF_8))
            file.finishWrite(stream)
            true
        } catch (e: Exception) {
            file.failWrite(stream)
            false
        }
    }

    /** Copies every key of [previous] that [fresh] does not write, recursing into nested objects. */
    private fun mergeUnknown(fresh: JSONObject, previous: JSONObject) {
        val keys = previous.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val old = previous.opt(key)
            val now = fresh.opt(key)
            if (now == null) {
                fresh.put(key, old ?: JSONObject.NULL)
            } else if (old is JSONObject && now is JSONObject) {
                // payoutDays is a keyed map where a missing app means "follow the budget day".
                // Merging old keys back would undo a cleared per-app day on the next write.
                if (key != "payoutDays") mergeUnknown(now, old)
            } else if (old is JSONArray && now is JSONArray) {
                mergeRows(now, old)
            }
        }
    }

    /**
     * Rows are matched by their `id`, which every bill, night, offer and fill-up carries, so a field
     * this build does not know survives inside the row it belongs to as well as at the top level.
     */
    private fun mergeRows(fresh: JSONArray, previous: JSONArray) {
        val byId = (0 until previous.length()).mapNotNull { index ->
            previous.optJSONObject(index)?.let { row ->
                row.optString("id").takeIf { it.isNotBlank() }?.let { id -> id to row }
            }
        }.toMap()
        if (byId.isEmpty()) return
        for (index in 0 until fresh.length()) {
            val row = fresh.optJSONObject(index) ?: continue
            byId[row.optString("id")]?.let { mergeUnknown(row, it) }
        }
    }

    /** Size of the live document in bytes, or -1 when nothing has been saved on this phone yet. */
    fun documentBytes(context: Context): Long {
        val file = File(context.filesDir, FILE_NAME)
        return if (file.exists()) file.length() else -1L
    }

    /**
     * Added and removed account rows from the settings JSON. Rows with an id this app did not
     * generate, a blank label or an unknown kind are dropped rather than trusted.
     */
    private fun readStoredAccounts(settingsJson: JSONObject): Pair<List<Account>, List<Account>> {
        fun read(array: JSONArray?, limit: Int): List<Account> {
            if (array == null) return emptyList()
            val out = mutableListOf<Account>()
            for (index in 0 until array.length()) {
                val row = array.optJSONObject(index) ?: continue
                val id = row.optString("id", "")
                if (!Account.isCustomId(id) || Account.builtIn(id) != null) continue
                val label = Account.cleanLabel(row.optString("label", "")) ?: continue
                val kind = runCatching { AccountKind.valueOf(row.optString("kind", "")) }.getOrNull() ?: continue
                if (out.any { it.id == id }) continue
                val institution = Account.cleanInstitution(row.optString("institution", ""))
                val mask = Account.cleanMask(row.optString("mask", ""))
                out += Account(id = id, label = label, kind = kind, institution = institution, mask = mask)
            }
            return out.take(limit)
        }
        val active = read(settingsJson.optJSONArray("customAccounts"), Account.MAX_CUSTOM_ACCOUNTS)
        val retired = read(settingsJson.optJSONArray("retiredAccounts"), Account.MAX_CUSTOM_ACCOUNTS + 20)
            .filter { old -> active.none { it.id == old.id } }
        return active to retired
    }

    /** The gig apps a pending split must walk: the built-ins, then any gig app the driver added. */
    private fun gigAccountsOf(settings: Settings): List<Account> =
        Account.GIGS + settings.customAccounts.filter { it.gig }

    /** Imports must be actual budget exports, never an arbitrary JSON document or a newer schema. */
    fun decodeBackup(json: JSONObject): AppState {
        require(!json.has("schema") || (json.opt("schema") is Number && json.getInt("schema") in 0..SCHEMA)) {
            "This backup needs a newer version of Gig Budget."
        }
        val balances = json.optJSONObject("balances") ?: error("Missing account balances")
        val settingsJson = json.optJSONObject("settings") ?: error("Missing settings")
        val (importedCustom, importedRetired) = readStoredAccounts(settingsJson)
        val storedAccounts = Account.BUILT_INS + importedCustom + importedRetired
        settingsJson.optJSONArray("enabledPlatforms")?.let { array ->
            for (index in 0 until array.length()) {
                require(array.optString(index, "").let { name ->
                    storedAccounts.any { it.name == name && it.gig }
                }) { "Invalid gig app" }
            }
        }
        val items = json.optJSONArray("items") ?: error("Missing bills")
        val shifts = json.optJSONArray("shifts") ?: error("Missing shifts")
        fun validCents(value: Any?): Boolean = value is Number && value.toDouble().isFinite() &&
            value.toDouble() >= 0.0 && value.toDouble() == value.toLong().toDouble()
        // A backup written before an app existed simply has no key for it; that is a zero, not a
        // malformed file. A key that is present still has to be a valid amount.
        require(storedAccounts.all { account ->
            !balances.has(account.name) || validCents(balances.opt(account.name))
        }) { "Invalid account balances" }
        for (index in 0 until items.length()) {
            val item = items.optJSONObject(index) ?: error("Invalid bill")
            require(item.optString("id").isNotBlank() && item.optString("name").isNotBlank() &&
                validCents(item.opt("amountCents"))) { "Invalid bill" }
        }
        for (index in 0 until shifts.length()) {
            val shift = shifts.optJSONObject(index) ?: error("Invalid shift")
            require(shift.optString("id").isNotBlank() && com.steven.nightlybudget.domain.Dates.parse(shift.optString("date")) != null &&
                validCents(shift.opt("uberCents")) && validCents(shift.opt("lyftCents")) &&
                validCents(shift.opt("uberTipsCents")) && validCents(shift.opt("lyftTipsCents"))) { "Invalid shift" }
            listOf("gigCents", "gigTipsCents").forEach { key ->
                shift.optJSONObject(key)?.let { map ->
                    val keys = map.keys()
                    while (keys.hasNext()) {
                        val name = keys.next()
                        require(storedAccounts.any { it.name == name && it.gig }) {
                            "Invalid gig app balance"
                        }
                        require(validCents(map.opt(name))) { "Invalid gig app amount" }
                    }
                }
            }
            shift.optJSONObject("pendingEarnings")?.let { map ->
                val keys = map.keys()
                while (keys.hasNext()) {
                    val name = keys.next()
                    require(storedAccounts.any { it.name == name && it.gig }) {
                        "Invalid pending platform"
                    }
                    require(validCents(map.opt(name))) { "Invalid pending earnings" }
                }
            }
            // Fares and itemised costs sit behind the night's totals, so a malformed row would not
            // change the money but could put a fare at an impossible hour or a cost at a negative
            // amount. They are checked here because this is the one path that replaces everything.
            shift.optJSONArray("fares")?.let { fares ->
                for (index2 in 0 until fares.length()) {
                    val fare = fares.optJSONObject(index2) ?: error("Invalid fare")
                    require(validCents(fare.opt("cents")) && validCents(fare.opt("tipCents"))) {
                        "Invalid fare"
                    }
                    require(fare.optInt("atMinute", -1) in -1..1_439) { "Invalid fare time" }
                }
            }
            shift.optJSONArray("otherItems")?.let { costs ->
                for (index2 in 0 until costs.length()) {
                    val cost = costs.optJSONObject(index2) ?: error("Invalid night cost")
                    require(validCents(cost.opt("cents"))) { "Invalid night cost" }
                    val paid = cost.optString("account", "")
                    require(paid.isEmpty() || storedAccounts.any { it.name == paid }) {
                        "Invalid night cost account"
                    }
                }
            }
            shift.optJSONArray("cashRides")?.let { rides ->
                for (index2 in 0 until rides.length()) {
                    val ride = rides.optJSONObject(index2) ?: error("Invalid cash ride")
                    require(validCents(ride.opt("uberCents")) && validCents(ride.opt("cashCents"))) {
                        "Invalid cash ride"
                    }
                    require(validCents(ride.opt("fareCents") ?: 0L)) { "Invalid cash ride fare" }
                }
            }
            require(shift.optInt("minutes", 0) in 0..1_440) { "Invalid shift hours" }
            require(shift.optInt("milesTenths", 0) in 0..100_000) { "Invalid miles" }
            require(shift.optInt("startMinute", -1) in -1..1_439) { "Invalid shift start" }
        }
        json.optJSONArray("blocks")?.let { blocks ->
            for (index in 0 until blocks.length()) {
                val block = blocks.optJSONObject(index) ?: error("Invalid block")
                require(block.optString("id").isNotBlank()) { "Invalid block" }
                require(com.steven.nightlybudget.domain.Dates.parse(block.optString("date")) != null) {
                    "Invalid block date"
                }
                val platform = storedAccounts.firstOrNull { it.name == block.optString("platform", "") }
                require(platform != null && GigBlock.supports(platform)) {
                    "Invalid block app"
                }
                require(validCents(block.opt("originalOfferCents") ?: 0L)) { "Invalid block offer" }
                require(validCents(block.opt("payoutCents")) && block.optLong("payoutCents") > 0L) {
                    "Invalid block pay"
                }
                require(block.optInt("estimatedMinutes", 0) in 1..1_440) { "Invalid block estimate" }
                require(block.optInt("actualMinutes", 0) in 0..1_440) { "Invalid block time" }
            }
        }
        json.optJSONArray("goals")?.let { goals ->
            for (index in 0 until goals.length()) {
                val goal = goals.optJSONObject(index) ?: error("Invalid goal")
                require(validCents(goal.opt("targetCents")) && goal.optLong("targetCents") > 0L) {
                    "Invalid goal"
                }
                val byDate = goal.optString("byDate", "").takeIf { it.isNotBlank() && it != "null" }
                require(byDate == null || com.steven.nightlybudget.domain.Dates.parse(byDate) != null) {
                    "Invalid goal date"
                }
            }
        }
        return decode(json)
    }

    /**
     * Older documents saved balance edits as ordinary activity and carry no flag. Their labels,
     * in the language the app was in, are what tells them apart from money brought in.
     */
    private fun wasBalanceEdit(description: String): Boolean = description in setOf(
        "Balances saved",
        "Saldos guardados",
        "Reconciled to real balances",
        "Conciliado con los saldos reales",
        "Balance adjustment",
        "Ajuste de saldo",
    )

    private fun normalizePendingMarkers(
        shifts: List<Shift>,
        pending: Map<Account, Long>,
        settings: Settings,
    ): List<Shift> {
        val markers = shifts.map { it.pendingEarnings?.toMutableMap() ?: mutableMapOf() }
        val unmarked = shifts.indices.filter { shifts[it].pendingEarnings == null }
            .sortedByDescending { shifts[it].date }
        gigAccountsOf(settings).forEach { platform ->
            val timing = settings.payoutTimings[platform]
                ?: if (settings.pendingEnabled) PayoutTiming.WEEKLY else PayoutTiming.INSTANT
            if (timing != PayoutTiming.WEEKLY) return@forEach
            val explicit = shifts.sumOf { it.pendingEarnings?.get(platform) ?: 0L }
            var remaining = ((pending[platform] ?: 0L) - explicit).coerceAtLeast(0L)
            for (index in unmarked) {
                if (remaining <= 0L) break
                val shift = shifts[index]
                val capacity = (shift.earningsFor(platform) + shift.tipsFor(platform)).coerceAtLeast(0L)
                val amount = minOf(capacity, remaining)
                if (amount > 0L) markers[index][platform] = amount
                remaining -= amount
            }
        }
        return shifts.mapIndexed { index, shift ->
            shift.copy(pendingEarnings = markers[index].filterValues { it > 0L })
        }
    }

    fun encode(state: AppState): JSONObject = JSONObject().apply {
        val shiftsWithPendingMarkers = normalizePendingMarkers(state.shifts, state.pending, state.settings)
        put("schema", SCHEMA)
        put("activity", JSONArray().apply {
            state.activity.forEach { event ->
                put(JSONObject().apply {
                    put("id", event.id)
                    put("recordedAtMillis", event.recordedAtMillis)
                    put("description", event.description)
                    put("itemId", event.itemId ?: JSONObject.NULL)
                    put("recordWithoutBalanceChanges", event.recordWithoutBalanceChanges)
                    put("adjustment", event.adjustment)
                    put("changes", JSONObject().apply {
                        event.changes.forEach { (account, cents) -> put(account.name, cents) }
                    })
                })
            }
        })
        put("balances", JSONObject().apply {
            state.allAccounts().forEach { put(it.name, state.balance(it)) }
        })
        put("pending", JSONObject().apply {
            state.allAccounts().forEach { put(it.name, state.pendingBalance(it)) }
        })
        put("backupBalanceOwed", JSONObject().apply {
            state.gigAccounts().forEach { account ->
                val cents = state.backupBalanceOwed(account)
                if (cents > 0L) put(account.name, cents)
            }
        })
        put("settings", JSONObject().apply {
            put("gasAllowanceCents", state.settings.gasAllowanceCents)
            put("foodAllowanceCents", state.settings.foodAllowanceCents)
            put("shiftMinutes", state.settings.shiftMinutes)
            put("shiftStartHour", state.settings.shiftStartHour)
            put("shiftStartMinuteOfDay", state.settings.shiftStartMinuteOfDay)
            put("shiftEndTimeMinuteOfDay", state.settings.shiftEndMinuteOfDay)
            put("nightShiftWindows", JSONObject().apply {
                state.settings.nightShiftWindows.forEach { (day, window) ->
                    put(day.name, JSONObject().apply {
                        put("startMinuteOfDay", window.startMinuteOfDay)
                        put("endMinuteOfDay", window.endMinuteOfDay)
                    })
                }
            })
            put("nightCutoffHour", state.settings.nightCutoffHour)
            put("nightCutoffMinuteOfDay", state.settings.cutoffMinuteOfDay)
            put("nightCutoffFollowsShiftEnd", state.settings.nightCutoffFollowsShiftEnd)
            put("drivingDays", JSONArray(state.settings.drivingDays.map { it.value }))
            put("payoutDay", state.settings.payoutDay.name)
            put("payoutDays", JSONObject().apply {
                state.settings.payoutDays.forEach { (account, day) ->
                    if (account.gig) put(account.name, day.name)
                }
            })
            put("remindersEnabled", state.settings.remindersEnabled)
            put("onboarded", state.settings.onboarded)
            put("autoAcceptEnabled", state.settings.autoAcceptEnabled)
            put("minPerMileCents", state.settings.minPerMileCents)
            put("minPerHourCents", state.settings.minPerHourCents)
            put("maxPickupMinutes", state.settings.maxPickupMinutes)
            put("minAcceptancePercent", state.settings.minAcceptancePercent)
            put("paceAlertEnabled", state.settings.paceAlertEnabled)
            put("paceAlertHour", state.settings.paceAlertHour)
            put("liveNotificationEnabled", state.settings.liveNotificationEnabled)
            put("lastReconciledMillis", state.settings.lastReconciledMillis)
            put("lastBalancesEditedMillis", state.settings.lastBalancesEditedMillis)
            put("securityLockEnabled", state.settings.securityLockEnabled)
            put("setAsideEnabled", state.settings.setAsideEnabled)
            put("pendingEnabled", state.settings.pendingEnabled)
            put("payoutTimings", JSONObject().apply {
                state.settings.payoutTimings.forEach { (account, timing) ->
                    if (account.gig) put(account.name, timing.name)
                }
            })
            put("instantPayoutFeeCents", JSONObject().apply {
                state.settings.instantPayoutFeeCents.forEach { (account, cents) ->
                    if (account.gig && cents > 0L) put(account.name, cents)
                }
            })
            put("backupBalanceLimits", JSONObject().apply {
                state.gigAccounts().forEach { account ->
                    if (!BackupBalancePrograms.supports(account)) return@forEach
                    val cents = state.settings.backupBalanceLimits[account] ?: 0L
                    if (cents > 0L) put(account.name, cents)
                }
            })
            put("autoLockMinutes", state.settings.autoLockMinutes)
            put("electricVehicle", state.settings.electricVehicle)
            put("kwhRateCents", state.settings.kwhRateCents)
            put("milesPerKwhTenths", state.settings.milesPerKwhTenths)
            put("rentalMilesTenths", state.settings.rentalMilesTenths)
            put("rentalOverageCents", state.settings.rentalOverageCents)
            put("carYearlyCents", state.settings.carYearlyCents)
            put("carYearlyMilesTenths", state.settings.carYearlyMilesTenths)
            put("nightFloorCents", state.settings.nightFloorCents)
            put("taxPercent", state.settings.taxPercent)
            put("taxPaidThrough", state.settings.taxPaidThrough)
            put("mileageRateCents", state.settings.mileageRateCents)
            put("serviceIntervalMiles", state.settings.serviceIntervalMiles)
            put("lastServiceMiles", state.settings.lastServiceMiles)
            put("lastServiceDate", state.settings.lastServiceDate)
            put("logNudgeEnabled", state.settings.logNudgeEnabled)
            put("payoutReminderEnabled", state.settings.payoutReminderEnabled)
            put("taxReminderEnabled", state.settings.taxReminderEnabled)
            put("billReminderEnabled", state.settings.billReminderEnabled)
            put("weeklyRecapEnabled", state.settings.weeklyRecapEnabled)
            put("enabledPlatforms", JSONArray(state.settings.enabledPlatforms.map { it.name }))
            put("customAccounts", JSONArray().apply {
                state.settings.customAccounts.forEach { account ->
                    put(JSONObject().apply {
                        put("id", account.id)
                        put("label", account.label)
                        put("kind", account.kind.name)
                        account.institution?.let { put("institution", it) }
                        account.mask?.let { put("mask", it) }
                    })
                }
            })
            put("retiredAccounts", JSONArray().apply {
                state.settings.retiredAccounts.forEach { account ->
                    put(JSONObject().apply {
                        put("id", account.id)
                        put("label", account.label)
                        put("kind", account.kind.name)
                        account.institution?.let { put("institution", it) }
                        account.mask?.let { put("mask", it) }
                    })
                }
            })
            put("autoTransfers", JSONArray().apply {
                state.settings.autoTransfers.forEach { rule ->
                    if (!rule.valid || rule.from !in state.allAccounts() || rule.to !in state.allAccounts()) {
                        return@forEach
                    }
                    put(JSONObject().apply {
                        put("from", rule.from.name)
                        put("to", rule.to.name)
                        put("percent", rule.percent)
                    })
                }
            })
            put("themeMode", state.settings.themeMode.name)
            put("wallpaperColors", state.settings.wallpaperColors)
            put("reduceTransparency", state.settings.reduceTransparency)
            put("tier", state.settings.tier.name)
            put("unlockedFeatures", JSONArray(state.settings.unlockedFeatures.map { it.name }))
            put("trialEndsAtMillis", state.settings.trialEndsAtMillis)
        })
        put("goals", JSONArray().apply {
            state.goals.forEach { goal ->
                put(JSONObject().apply {
                    put("id", goal.id)
                    put("name", goal.name)
                    put("targetCents", goal.targetCents)
                    put("byDate", goal.byDate ?: JSONObject.NULL)
                    put("startedOn", goal.startedOn)
                    put("countInTarget", goal.countInTarget)
                    put("closedOn", goal.closedOn ?: JSONObject.NULL)
                })
            }
        })
        put("quests", JSONArray().apply {
            state.quests.forEach { quest ->
                put(JSONObject().apply {
                    put("id", quest.id)
                    put("title", quest.title)
                    put("platform", quest.platform.name)
                    put("ridesTarget", quest.ridesTarget)
                    put("ridesDone", quest.ridesDone)
                    put("bonusCents", quest.bonusCents)
                    put("expires", quest.expires ?: JSONObject.NULL)
                })
            }
        })
        put("carCosts", JSONArray().apply {
            state.carCosts.forEach { cost ->
                put(JSONObject().apply {
                    put("id", cost.id)
                    put("date", cost.date)
                    put("label", cost.label)
                    put("cents", cost.cents)
                    put("kind", cost.kind.name)
                })
            }
        })
        put("payouts", JSONArray().apply {
            state.payouts.forEach { payout ->
                put(JSONObject().apply {
                    put("id", payout.id)
                    put("date", payout.date)
                    put("platform", payout.platform.name)
                    put("cents", payout.cents)
                })
            }
        })
        put("backupRepayments", JSONArray().apply {
            state.backupRepayments.forEach { repayment ->
                put(JSONObject().apply {
                    put("id", repayment.id)
                    put("date", repayment.date)
                    put("platform", repayment.platform.name)
                    put("cents", repayment.cents)
                })
            }
        })
        // Every key this build knows is written even when it holds nothing. [save] fills in a key
        // this document leaves out from the file already on disk, because a missing key is how a
        // newer build's field arrives here; so an empty clock has to be written as an empty clock.
        // Omitting it instead put the old start time back on every save, and a stopped shift
        // restarted itself the next time the document was loaded.
        put("activeShiftStartedAt", state.activeShiftStartedAt ?: JSONObject.NULL)
        put("activeShiftSessionId", state.activeShiftSessionId ?: JSONObject.NULL)
        put("activeShiftEndAtMillis", state.activeShiftEndAtMillis)
        put("activeBreakStartedAt", state.activeBreakStartedAt ?: JSONObject.NULL)
        put("activeShiftMinutes", state.activeShiftMinutes)
        put("activeBreakMillis", state.activeBreakMillis)
        put("lastShiftMinutes", state.lastShiftMinutes)
        put("lastShiftStartedAtMillis", state.lastShiftStartedAtMillis)
        put("lastShiftEndedAtMillis", state.lastShiftEndedAtMillis)
        put("pendingShiftCloseOut", state.pendingShiftCloseOut)
        put("drivenAnyway", JSONArray(state.drivenAnyway.toList()))
        put("timeOff", JSONArray(state.timeOff.toList()))
        put("completedNightTargets", JSONArray(state.completedNightTargets.sorted()))
        put("nightTargets", JSONArray().apply {
            state.nightTargets.forEach { (date, shares) ->
                put(JSONObject().apply {
                    put("id", date)
                    put("shares", JSONArray().apply {
                        shares.forEach { share ->
                            put(JSONObject().apply {
                                put("id", share.itemId)
                                put("dueDate", share.dueDate ?: JSONObject.NULL)
                                put("repeatPaid", share.repeatPaid)
                                put("lastPaidDate", share.lastPaidDate ?: JSONObject.NULL)
                                put("targetCents", share.targetCents)
                                put("outstandingCents", share.outstandingCents)
                                put("nextDate", share.nextDate ?: JSONObject.NULL)
                                put("nextUncoveredCents", share.nextUncoveredCents ?: JSONObject.NULL)
                                put("targetGrossCents", share.targetGrossCents ?: JSONObject.NULL)
                                put("nextTargetCents", share.nextTargetCents ?: JSONObject.NULL)
                                put("availableBeforeCents", share.availableBeforeCents ?: JSONObject.NULL)
                            })
                        }
                    })
                })
            }
        })
        put("offers", JSONArray().apply {
            state.offers.forEach { offer ->
                put(JSONObject().apply {
                    put("id", offer.id)
                    put("date", offer.date)
                    put("platform", offer.platform.name)
                    put("payoutCents", offer.payoutCents)
                    put("milesTenths", offer.milesTenths)
                    put("minutes", offer.minutes)
                    put("pickupMinutes", offer.pickupMinutes)
                    put("accepted", offer.accepted)
                    put("returnMilesTenths", offer.returnMilesTenths)
                    put("returnMinutes", offer.returnMinutes)
                })
            }
        })
        put("blocks", JSONArray().apply {
            state.blocks.forEach { block ->
                put(JSONObject().apply {
                    put("id", block.id)
                    put("date", block.date)
                    put("platform", block.platform.name)
                    put("originalOfferCents", block.originalOfferCents)
                    put("payoutCents", block.payoutCents)
                    put("estimatedMinutes", block.estimatedMinutes)
                    put("actualMinutes", block.actualMinutes)
                })
            }
        })
        put("skipped", JSONArray(state.skipped.toList()))
        put("fillUps", JSONArray().apply {
            state.fillUps.forEach { fill ->
                put(JSONObject().apply {
                    put("id", fill.id)
                    put("date", fill.date)
                    put("odometerTenths", fill.odometerTenths)
                    put("gallonsThousandths", fill.gallonsThousandths)
                    put("costCents", fill.costCents)
                    put("account", fill.account.name)
                    put("fullTank", fill.fullTank)
                })
            }
        })
        put("items", JSONArray().apply {
            state.items.forEach { item ->
                put(JSONObject().apply {
                    put("id", item.id)
                    put("name", item.name)
                    put("amountCents", item.amountCents)
                    put("dueDate", item.dueDate ?: JSONObject.NULL)
                    put("recurrence", item.recurrence.name)
                    put("setAsideCents", item.setAsideCents)
                    put("paidTowardCents", item.paidTowardCents)
                    put("closed", item.closed)
                    put("closedBySkip", item.closedBySkip)
                    put("lastPaidDate", item.lastPaidDate ?: JSONObject.NULL)
                    put("pinnedNight", item.pinnedNight ?: JSONObject.NULL)
                    put("graceDays", item.graceDays)
                    put("repeatUntil", item.repeatUntil ?: JSONObject.NULL)
                    put("repeatCount", item.repeatCount ?: JSONObject.NULL)
                    put("repeatPaid", item.repeatPaid)
                    put("dueTime", item.dueTime ?: JSONObject.NULL)
                    put("paused", item.paused)
                    put("onceAmountCents", item.onceAmountCents ?: JSONObject.NULL)
                    put("countNow", item.countNow)
                    put("payingAccount", item.payingAccount?.name ?: JSONObject.NULL)
                })
            }
        })
        put("shifts", JSONArray().apply {
            shiftsWithPendingMarkers.forEach { shift ->
                put(JSONObject().apply {
                    put("id", shift.id)
                    put("date", shift.date)
                    put("uberCents", shift.uberCents)
                    put("lyftCents", shift.lyftCents)
                    put("uberTipsCents", shift.uberTipsCents)
                    put("lyftTipsCents", shift.lyftTipsCents)
                    // The apps beyond Uber and Lyft are one map each instead of two fields an app.
                    put("gigCents", JSONObject().apply {
                        shift.gigCents.forEach { (account, cents) -> put(account.name, cents) }
                    })
                    put("gigTipsCents", JSONObject().apply {
                        shift.gigTipsCents.forEach { (account, cents) -> put(account.name, cents) }
                    })
                    put("cashTipsCents", shift.cashTipsCents)
                    put("adjustmentCents", shift.adjustmentCents)
                    put("adjustmentNote", shift.adjustmentNote)
                    put("pendingEarnings", JSONObject().apply {
                        shift.pendingEarnings.orEmpty().forEach { (account, cents) ->
                            if (account.gig && cents > 0L) put(account.name, cents)
                        }
                    })
                    put("gasCents", shift.gasCents)
                    put("foodCents", shift.foodCents)
                    put("otherCents", shift.otherCents)
                    put("gasAccount", shift.gasAccount.name)
                    put("foodAccount", shift.foodAccount.name)
                    put("foodItems", JSONArray().apply {
                        shift.foodItems.forEach { cost ->
                            put(JSONObject().apply {
                                put("label", cost.label)
                                put("cents", cost.cents)
                                cost.account?.let { put("account", it.name) }
                            })
                        }
                    })
                    put("otherAccount", shift.otherAccount.name)
                    put("note", shift.note)
                    put("milesTenths", shift.milesTenths)
                    put("minutes", shift.minutes)
                    put("startMinute", shift.startMinute)
                    put("odometerTenths", shift.odometerTenths)
                    put("fares", JSONArray().apply {
                        shift.fares.forEach { fare ->
                            put(JSONObject().apply {
                                put("id", fare.id)
                                put("atMinute", fare.atMinute)
                                put("platform", fare.platform.name)
                                put("cents", fare.cents)
                                put("tipCents", fare.tipCents)
                                put("tipInCash", fare.tipInCash)
                            })
                        }
                    })
                    put("cashRides", JSONArray().apply {
                        shift.cashRides.forEach { ride ->
                            put(JSONObject().apply {
                                put("id", ride.id)
                                put("fareCents", ride.fareCents)
                                put("uberCents", ride.uberCents)
                                put("cashCents", ride.cashCents)
                            })
                        }
                    })
                    put("otherItems", JSONArray().apply {
                        shift.otherItems.forEach { cost ->
                            put(JSONObject().apply {
                                put("label", cost.label)
                                put("cents", cost.cents)
                                cost.account?.let { put("account", it.name) }
                            })
                        }
                    })
                })
            }
        })
    }

    fun decode(json: JSONObject): AppState {
        val settingsJson = json.optJSONObject("settings") ?: JSONObject()
        // Added accounts are read first: every saved balance, night and history row is keyed by an
        // account name, so those names can only be resolved once the driver's own accounts exist.
        val (customAccounts, retiredAccounts) = readStoredAccounts(settingsJson)
        val accounts = Account.BUILT_INS + customAccounts
        val knownAccounts = accounts + retiredAccounts
        fun accountOf(name: String): Account? = knownAccounts.firstOrNull { it.name == name }

        val balancesJson = json.optJSONObject("balances") ?: JSONObject()
        val balances = accounts.associateWith { balancesJson.optLong(it.name, 0L) }
        val pendingJson = json.optJSONObject("pending") ?: JSONObject()
        val pending = accounts.associateWith { pendingJson.optLong(it.name, 0L).coerceAtLeast(0L) }
            .filterValues { it > 0L }
        val backupOwedJson = json.optJSONObject("backupBalanceOwed") ?: JSONObject()
        val backupBalanceOwed = accounts.filter { it.gig && BackupBalancePrograms.supports(it) }.associateWith {
            backupOwedJson.optLong(it.name, 0L).coerceIn(0L, BackupBalancePrograms.maximumLimit(it))
        }.filterValues { it > 0L }

        val shiftWindowsJson = settingsJson.optJSONObject("nightShiftWindows") ?: JSONObject()
        val nightShiftWindows = DayOfWeek.entries.mapNotNull { day ->
            val row = shiftWindowsJson.optJSONObject(day.name) ?: return@mapNotNull null
            val window = ShiftWindow(
                startMinuteOfDay = row.optInt("startMinuteOfDay", -1),
                endMinuteOfDay = row.optInt("endMinuteOfDay", -1),
            )
            (day to window).takeIf { window.valid }
        }.toMap()
        val daysJson = settingsJson.optJSONArray("drivingDays")
        val days = if (daysJson == null || daysJson.length() == 0) {
            Settings().drivingDays
        } else {
            (0 until daysJson.length()).mapNotNull { index ->
                runCatching { DayOfWeek.of(daysJson.optInt(index, 1)) }.getOrNull()
            }.toSet()
        }
        fun readAutoRule(rule: JSONObject?): AutoTransfer? {
            rule ?: return null
            val from = accountOf(rule.optString("from", ""))?.takeIf { it in accounts && it.gig }
                ?: return null
            val to = accountOf(rule.optString("to", ""))?.takeIf { it in accounts }
                ?: return null
            return AutoTransfer(from, to, rule.optInt("percent", 0)).takeIf { it.valid }
        }
        // A budget saved before several rules existed has one autoTransfer object; it is read as
        // the first rule of the list so nothing changes for it.
        val storedRules = settingsJson.optJSONArray("autoTransfers")?.let { array ->
            (0 until array.length()).mapNotNull { index -> readAutoRule(array.optJSONObject(index)) }
        } ?: listOfNotNull(readAutoRule(settingsJson.optJSONObject("autoTransfer")))
        val settings = Settings(
            gasAllowanceCents = settingsJson.optLong("gasAllowanceCents", 3000L),
            foodAllowanceCents = settingsJson.optLong("foodAllowanceCents", 3000L),
            shiftMinutes = settingsJson.optInt("shiftMinutes", 300).coerceIn(60, 720),
            shiftStartHour = settingsJson.optInt("shiftStartHour", 18).coerceIn(0, 23),
            shiftStartMinuteOfDay = settingsJson.optInt("shiftStartMinuteOfDay", -1)
                .coerceIn(-1, 1_439),
            shiftEndTimeMinuteOfDay = settingsJson.optInt("shiftEndTimeMinuteOfDay", -1)
                .coerceIn(-1, 1_439),
            nightShiftWindows = nightShiftWindows,
            drivingDays = if (days.isEmpty()) Settings().drivingDays else days,
            nightCutoffHour = settingsJson.optInt("nightCutoffHour", 4).coerceIn(0, 23),
            nightCutoffMinuteOfDay = settingsJson.optInt("nightCutoffMinuteOfDay", -1)
                .coerceIn(-1, 1_439),
            nightCutoffFollowsShiftEnd = settingsJson.optBoolean("nightCutoffFollowsShiftEnd", false),
            payoutDay = runCatching { DayOfWeek.valueOf(settingsJson.optString("payoutDay", DayOfWeek.MONDAY.name)) }
                .getOrDefault(DayOfWeek.MONDAY),
            payoutDays = settingsJson.optJSONObject("payoutDays")?.let { days ->
                accounts.filter { it.gig }.mapNotNull { account ->
                    val day = runCatching { DayOfWeek.valueOf(days.optString(account.name)) }
                        .getOrNull() ?: return@mapNotNull null
                    account to day
                }.toMap()
            }.orEmpty(),
            remindersEnabled = settingsJson.optBoolean("remindersEnabled", true),
            onboarded = settingsJson.optBoolean("onboarded", false),
            autoAcceptEnabled = settingsJson.optBoolean("autoAcceptEnabled", false),
            minPerMileCents = settingsJson.optLong("minPerMileCents", 120L).coerceAtLeast(0L),
            minPerHourCents = settingsJson.optLong("minPerHourCents", 2200L).coerceAtLeast(0L),
            maxPickupMinutes = settingsJson.optInt("maxPickupMinutes", 8).coerceIn(0, 60),
            minAcceptancePercent = settingsJson.optInt("minAcceptancePercent", 60).coerceIn(10, 100),
            paceAlertEnabled = settingsJson.optBoolean("paceAlertEnabled", false),
            paceAlertHour = settingsJson.optInt("paceAlertHour", 21).coerceIn(0, 23),
            liveNotificationEnabled = settingsJson.optBoolean("liveNotificationEnabled", true),
            lastReconciledMillis = settingsJson.optLong("lastReconciledMillis", 0L),
            lastBalancesEditedMillis = settingsJson.optLong("lastBalancesEditedMillis", 0L),
            securityLockEnabled = settingsJson.optBoolean("securityLockEnabled", false),
            setAsideEnabled = settingsJson.optBoolean("setAsideEnabled", false),
            pendingEnabled = settingsJson.optBoolean("pendingEnabled", false),
            payoutTimings = settingsJson.optJSONObject("payoutTimings")?.let { timings ->
                accounts.filter { it.gig }.mapNotNull { account ->
                    val timing = runCatching {
                        PayoutTiming.valueOf(timings.optString(account.name))
                    }.getOrNull() ?: return@mapNotNull null
                    account to timing
                }.toMap()
            }.orEmpty(),
            instantPayoutFeeCents = settingsJson.optJSONObject("instantPayoutFeeCents")?.let { fees ->
                accounts.filter { it.gig }.mapNotNull { account ->
                    val cents = fees.optLong(account.name, 0L).coerceIn(0L, MAX_INSTANT_PAYOUT_FEE_CENTS)
                    if (cents > 0L) account to cents else null
                }.toMap()
            }.orEmpty(),
            backupBalanceLimits = settingsJson.optJSONObject("backupBalanceLimits")?.let { limits ->
                accounts.filter { it.gig && BackupBalancePrograms.supports(it) }.mapNotNull { account ->
                    val cents = limits.optLong(account.name, 0L)
                    if (cents > 0L && BackupBalancePrograms.validLimit(account, cents)) account to cents else null
                }.toMap()
            }.orEmpty(),
            autoLockMinutes = settingsJson.optInt("autoLockMinutes", 0).coerceIn(0, 60),
            electricVehicle = settingsJson.optBoolean("electricVehicle", false),
            kwhRateCents = settingsJson.optLong("kwhRateCents", 0L).coerceIn(0L, 10_000L),
            milesPerKwhTenths = settingsJson.optInt("milesPerKwhTenths", 30).coerceIn(1, 200),
            rentalMilesTenths = settingsJson.optInt("rentalMilesTenths", 0).coerceIn(0, 200_000),
            rentalOverageCents = settingsJson.optLong("rentalOverageCents", 0L).coerceIn(0L, 10_000L),
            carYearlyCents = settingsJson.optLong("carYearlyCents", 0L).coerceIn(0L, 10_000_000L),
            carYearlyMilesTenths = settingsJson.optInt("carYearlyMilesTenths", 0).coerceIn(0, 2_000_000),
            nightFloorCents = settingsJson.optLong("nightFloorCents", 0L).coerceIn(0L, 50_000L),
            taxPercent = settingsJson.optInt("taxPercent", 0).coerceIn(0, 40),
            taxPaidThrough = settingsJson.optString("taxPaidThrough", "").takeIf { Dates.parse(it) != null }.orEmpty(),
            mileageRateCents = settingsJson.optLong("mileageRateCents", 0L).coerceIn(0L, 500L),
            serviceIntervalMiles = settingsJson.optInt("serviceIntervalMiles", 0).coerceIn(0, 100_000),
            lastServiceMiles = settingsJson.optInt("lastServiceMiles", 0).coerceIn(0, 2_000_000),
            lastServiceDate = settingsJson.optString("lastServiceDate", "").takeIf { Dates.parse(it) != null }.orEmpty(),
            logNudgeEnabled = settingsJson.optBoolean("logNudgeEnabled", false),
            payoutReminderEnabled = settingsJson.optBoolean("payoutReminderEnabled", false),
            taxReminderEnabled = settingsJson.optBoolean("taxReminderEnabled", false),
            billReminderEnabled = settingsJson.optBoolean("billReminderEnabled", false),
            weeklyRecapEnabled = settingsJson.optBoolean("weeklyRecapEnabled", false),
            // A file saved before this setting existed has no list, so every app stays on, which
            // is how those budgets read when they were written.
            enabledPlatforms = settingsJson.optJSONArray("enabledPlatforms")?.let { array ->
                (0 until array.length()).mapNotNull { index ->
                    val name = array.optString(index, "")
                    Account.builtIn(name)?.takeIf { it.gig }
                        ?: customAccounts.firstOrNull { it.name == name && it.gig }
                }.toSet()
            } ?: Account.GIGS.toSet(),
            customAccounts = customAccounts,
            retiredAccounts = retiredAccounts,
            autoTransfers = AutoTransfers.clean(storedRules, accounts),
            // A file saved before these existed follows the phone and is on the free tier, which is
            // how every budget read when it was written.
            themeMode = runCatching {
                ThemeMode.valueOf(settingsJson.optString("themeMode", ThemeMode.SYSTEM.name))
            }.getOrDefault(ThemeMode.SYSTEM),
            wallpaperColors = settingsJson.optBoolean("wallpaperColors", false),
            reduceTransparency = settingsJson.optBoolean("reduceTransparency", false),
            tier = runCatching {
                Tier.valueOf(settingsJson.optString("tier", Tier.FREE.name))
            }.getOrDefault(Tier.FREE),
            unlockedFeatures = settingsJson.optJSONArray("unlockedFeatures")?.let { array ->
                (0 until array.length()).mapNotNull { index ->
                    runCatching { ProFeature.valueOf(array.optString(index, "")) }.getOrNull()
                }.toSet()
            } ?: emptySet(),
            trialEndsAtMillis = settingsJson.optLong("trialEndsAtMillis", 0L).coerceAtLeast(0L),
        )

        val skippedJson = json.optJSONArray("skipped") ?: JSONArray()
        val skipped = (0 until skippedJson.length()).mapNotNull { skippedJson.optString(it, null) }.toSet()

        val itemsJson = json.optJSONArray("items") ?: JSONArray()
        val items = (0 until itemsJson.length()).mapNotNull { index ->
            val o = itemsJson.optJSONObject(index) ?: return@mapNotNull null
            BudgetItem(
                id = o.optString("id", "item-$index"),
                name = o.optString("name", "Item"),
                amountCents = o.optLong("amountCents", 0L).coerceAtLeast(0L),
                dueDate = o.optString("dueDate", "").takeIf { it.isNotBlank() && it != "null" },
                recurrence = runCatching { Recurrence.valueOf(o.optString("recurrence", Recurrence.ONE_TIME.name)) }
                    .getOrDefault(Recurrence.ONE_TIME),
                setAsideCents = o.optLong("setAsideCents", 0L).coerceAtLeast(0L),
                paidTowardCents = o.optLong("paidTowardCents", 0L).coerceAtLeast(0L),
                closed = o.optBoolean("closed", false),
                lastPaidDate = o.optString("lastPaidDate", "").takeIf { it.isNotBlank() && it != "null" },
                closedBySkip = o.optBoolean("closedBySkip", false),
                pinnedNight = o.optString("pinnedNight", "").takeIf { it.isNotBlank() && it != "null" },
                graceDays = o.optInt("graceDays", 0).coerceIn(0, 30),
                repeatUntil = o.optString("repeatUntil", "").takeIf { it.isNotBlank() && it != "null" },
                repeatCount = o.optInt("repeatCount", 0).takeIf { it > 0 },
                repeatPaid = o.optInt("repeatPaid", 0).coerceAtLeast(0),
                dueTime = o.optString("dueTime", "").takeIf { it.isNotBlank() && it != "null" },
                paused = o.optBoolean("paused", false),
                onceAmountCents = o.optLong("onceAmountCents", 0L).takeIf { it > 0L },
                countNow = o.optBoolean("countNow", false),
                payingAccount = o.optString("payingAccount", "")
                    .takeIf { it.isNotBlank() && it != "null" }
                    ?.let { name -> accountOf(name) },
            )
        }

        fun faresOf(o: JSONObject, shiftIndex: Int): List<FareEntry> {
            val array = o.optJSONArray("fares") ?: return emptyList()
            return (0 until array.length()).mapNotNull { i ->
                val fare = array.optJSONObject(i) ?: return@mapNotNull null
                FareEntry(
                    id = fare.optString("id", "fare-$shiftIndex-$i"),
                    atMinute = fare.optInt("atMinute", -1).coerceIn(-1, 1_439),
                    platform = accountOf(fare.optString("platform", Account.UBER.name)) ?: Account.UBER,
                    cents = fare.optLong("cents", 0L).coerceAtLeast(0L),
                    tipCents = fare.optLong("tipCents", 0L).coerceAtLeast(0L),
                    tipInCash = fare.optBoolean("tipInCash", false),
                )
            }.filter { it.cents > 0L || it.tipCents > 0L }
        }

        fun costsOf(o: JSONObject, key: String = "otherItems"): List<NightCost> {
            val array = o.optJSONArray(key) ?: return emptyList()
            return (0 until array.length()).mapNotNull { i ->
                val cost = array.optJSONObject(i) ?: return@mapNotNull null
                val cents = cost.optLong("cents", 0L)
                if (cents <= 0L) return@mapNotNull null
                val paid = cost.optString("account", "")
                NightCost(
                    label = cost.optString("label", "Other").ifBlank { "Other" },
                    cents = cents,
                    account = accountOf(paid),
                )
            }
        }

        /** One night's earnings or tips for the apps beyond Uber and Lyft, added apps included. */
        fun gigMapOf(o: JSONObject, key: String): Map<Account, Long> {
            val map = o.optJSONObject(key) ?: return emptyMap()
            val out = linkedMapOf<Account, Long>()
            val names = map.keys()
            while (names.hasNext()) {
                val name = names.next()
                val account = knownAccounts.firstOrNull { it.name == name && it.gig } ?: continue
                val cents = map.optLong(name, 0L).coerceAtLeast(0L)
                if (cents > 0L) out[account] = cents
            }
            return out
        }

        fun ridesOf(o: JSONObject): List<CashRide> {
            val array = o.optJSONArray("cashRides") ?: return emptyList()
            return (0 until array.length()).mapNotNull { i ->
                val ride = array.optJSONObject(i) ?: return@mapNotNull null
                // Uber's side may be absent: a ride logged as the cash alone has nothing to owe.
                val uber = ride.optLong("uberCents", 0L).coerceAtLeast(0L)
                val cash = ride.optLong("cashCents", 0L)
                if (cash <= 0L) return@mapNotNull null
                CashRide(
                    id = ride.optString("id", "ride-$i"),
                    fareCents = ride.optLong("fareCents", 0L).coerceAtLeast(0L),
                    cashCents = cash,
                    uberCents = uber,
                )
            }
        }

        val shiftsJson = json.optJSONArray("shifts") ?: JSONArray()
        val parsedShifts = (0 until shiftsJson.length()).mapNotNull { index ->
            val o = shiftsJson.optJSONObject(index) ?: return@mapNotNull null
            Shift(
                id = o.optString("id", "shift-$index"),
                date = o.optString("date", ""),
                uberCents = o.optLong("uberCents", 0L).coerceAtLeast(0L),
                lyftCents = o.optLong("lyftCents", 0L).coerceAtLeast(0L),
                uberTipsCents = o.optLong("uberTipsCents", 0L).coerceAtLeast(0L),
                lyftTipsCents = o.optLong("lyftTipsCents", 0L).coerceAtLeast(0L),
                gigCents = gigMapOf(o, "gigCents"),
                gigTipsCents = gigMapOf(o, "gigTipsCents"),
                cashTipsCents = o.optLong("cashTipsCents", 0L).coerceAtLeast(0L),
                adjustmentCents = o.optLong("adjustmentCents", 0L),
                adjustmentNote = o.optString("adjustmentNote", ""),
                gasCents = o.optLong("gasCents", 0L).coerceAtLeast(0L),
                foodCents = o.optLong("foodCents", 0L).coerceAtLeast(0L),
                otherCents = o.optLong("otherCents", 0L).coerceAtLeast(0L),
                gasAccount = accountOf(o.optString("gasAccount", Account.LYFT.name)) ?: Account.LYFT,
                foodAccount = accountOf(o.optString("foodAccount", Account.BANK.name)) ?: Account.BANK,
                otherAccount = accountOf(o.optString("otherAccount", Account.BANK.name)) ?: Account.BANK,
                note = o.optString("note", ""),
                milesTenths = o.optInt("milesTenths", 0).coerceAtLeast(0),
                minutes = o.optInt("minutes", 0).coerceIn(0, 1_440),
                startMinute = o.optInt("startMinute", -1).coerceIn(-1, 1_439),
                fares = faresOf(o, index),
                otherItems = costsOf(o),
                foodItems = costsOf(o, "foodItems"),
                cashRides = ridesOf(o),
                odometerTenths = o.optInt("odometerTenths", 0).coerceAtLeast(0),
                pendingEarnings = o.optJSONObject("pendingEarnings")?.let { gigMapOf(o, "pendingEarnings") },
            )
        }.filter { it.date.isNotBlank() }
        val shifts = normalizePendingMarkers(parsedShifts, pending, settings)

        val offersJson = json.optJSONArray("offers") ?: JSONArray()
        val offers = (0 until offersJson.length()).mapNotNull { index ->
            val o = offersJson.optJSONObject(index) ?: return@mapNotNull null
            Offer(
                id = o.optString("id", "offer-$index"),
                date = o.optString("date", ""),
                platform = accountOf(o.optString("platform", Account.UBER.name)) ?: Account.UBER,
                payoutCents = o.optLong("payoutCents", 0L).coerceAtLeast(0L),
                milesTenths = o.optInt("milesTenths", 0).coerceAtLeast(0),
                minutes = o.optInt("minutes", 0).coerceAtLeast(0),
                pickupMinutes = o.optInt("pickupMinutes", 0).coerceAtLeast(0),
                accepted = o.optBoolean("accepted", false),
                // Capped so a mistyped leg cannot turn every rate on the screen into nonsense.
                returnMilesTenths = o.optInt("returnMilesTenths", 0).coerceIn(0, 20_000),
                returnMinutes = o.optInt("returnMinutes", 0).coerceIn(0, 600),
            )
        }.filter { it.date.isNotBlank() && it.payoutCents > 0L && it.milesTenths > 0 }

        val blocksJson = json.optJSONArray("blocks") ?: JSONArray()
        val blocks = (0 until blocksJson.length()).mapNotNull { index ->
            val o = blocksJson.optJSONObject(index) ?: return@mapNotNull null
            GigBlock(
                id = o.optString("id", "block-$index"),
                date = o.optString("date", ""),
                platform = accountOf(o.optString("platform", Account.SPARK.name)) ?: Account.SPARK,
                originalOfferCents = o.optLong("originalOfferCents", 0L).coerceAtLeast(0L),
                payoutCents = o.optLong("payoutCents", 0L).coerceAtLeast(0L),
                estimatedMinutes = o.optInt("estimatedMinutes", 0).coerceIn(0, 1_440),
                actualMinutes = o.optInt("actualMinutes", 0).coerceIn(0, 1_440),
            )
        }.filter { it.date.isNotBlank() && it.valid }

        val fillUpsJson = json.optJSONArray("fillUps") ?: JSONArray()
        val fillUps = (0 until fillUpsJson.length()).mapNotNull { index ->
            val o = fillUpsJson.optJSONObject(index) ?: return@mapNotNull null
            FillUp(
                id = o.optString("id", "fill-$index"),
                date = o.optString("date", ""),
                odometerTenths = o.optInt("odometerTenths", 0).coerceAtLeast(0),
                // Older saves stored hundredths; scale them so past logs stay comparable.
                gallonsThousandths = (
                    if (o.has("gallonsThousandths")) o.optInt("gallonsThousandths", 0)
                    else o.optInt("gallonsHundredths", 0) * 10
                    ).coerceAtLeast(0),
                costCents = o.optLong("costCents", 0L).coerceAtLeast(0L),
                account = accountOf(o.optString("account", Account.BANK.name)) ?: Account.BANK,
                fullTank = o.optBoolean("fullTank", false),
            )
        }.filter { it.date.isNotBlank() && it.gallonsThousandths > 0 }

        val activityJson = json.optJSONArray("activity") ?: JSONArray()
        val activity = (0 until activityJson.length()).mapNotNull { index ->
            val event = activityJson.optJSONObject(index) ?: return@mapNotNull null
            val deltas = event.optJSONObject("changes") ?: return@mapNotNull null
            val changes = buildMap {
                val names = deltas.keys()
                while (names.hasNext()) {
                    val name = names.next()
                    val account = accountOf(name) ?: continue
                    val cents = deltas.optLong(name, 0L)
                    if (cents != 0L) put(account, cents)
                }
            }
            // A trim of a bill's envelope moves no account, so it is kept on the bill id alone.
            val itemId = event.optString("itemId", "").takeIf { it.isNotBlank() && it != "null" }
            val recordWithoutBalanceChanges = event.optBoolean("recordWithoutBalanceChanges", false)
            if (changes.isEmpty() && itemId == null && !recordWithoutBalanceChanges) return@mapNotNull null
            val description = event.optString("description", "Balance adjustment")
            MoneyActivity(
                id = event.optString("id", "activity-$index"),
                recordedAtMillis = event.optLong("recordedAtMillis", 0L),
                description = description,
                changes = changes,
                itemId = itemId,
                recordWithoutBalanceChanges = recordWithoutBalanceChanges,
                adjustment = if (event.has("adjustment")) {
                    event.optBoolean("adjustment", false)
                } else {
                    wasBalanceEdit(description)
                },
            )
        }

        val questsJson = json.optJSONArray("quests") ?: JSONArray()
        val quests = (0 until questsJson.length()).mapNotNull { index ->
            val o = questsJson.optJSONObject(index) ?: return@mapNotNull null
            val target = o.optInt("ridesTarget", 0)
            if (target <= 0) return@mapNotNull null
            Quest(
                id = o.optString("id", "quest-$index"),
                title = o.optString("title", "Quest"),
                platform = accountOf(o.optString("platform", Account.UBER.name)) ?: Account.UBER,
                ridesTarget = target,
                ridesDone = o.optInt("ridesDone", 0).coerceIn(0, target),
                bonusCents = o.optLong("bonusCents", 0L).coerceAtLeast(0L),
                expires = o.optString("expires", "").takeIf { it.isNotBlank() && it != "null" },
            )
        }

        val carCostsJson = json.optJSONArray("carCosts") ?: JSONArray()
        val carCosts = (0 until carCostsJson.length()).mapNotNull { index ->
            val o = carCostsJson.optJSONObject(index) ?: return@mapNotNull null
            val cents = o.optLong("cents", 0L)
            val date = o.optString("date", "")
            if (cents <= 0L || Dates.parse(date) == null) return@mapNotNull null
            CarCost(
                id = o.optString("id", "car-$index"),
                date = date,
                label = o.optString("label", "Car cost").ifBlank { "Car cost" },
                cents = cents,
                kind = runCatching {
                    CarCostKind.valueOf(o.optString("kind", CarCostKind.OTHER.name))
                }.getOrDefault(CarCostKind.OTHER),
            )
        }.sortedByDescending { it.date }

        val payoutsJson = json.optJSONArray("payouts") ?: JSONArray()
        val payouts = (0 until payoutsJson.length()).mapNotNull { index ->
            val o = payoutsJson.optJSONObject(index) ?: return@mapNotNull null
            val platform = accountOf(o.optString("platform", Account.UBER.name)) ?: Account.UBER
            if (!platform.gig) return@mapNotNull null
            val payout = Payout(
                id = o.optString("id", "payout-$index"),
                date = o.optString("date", ""),
                platform = platform,
                cents = o.optLong("cents", 0L),
            )
            payout.takeIf { it.valid && Dates.parse(it.date) != null }
        }

        val backupRepaymentsJson = json.optJSONArray("backupRepayments") ?: JSONArray()
        val backupRepayments = (0 until backupRepaymentsJson.length()).mapNotNull { index ->
            val o = backupRepaymentsJson.optJSONObject(index) ?: return@mapNotNull null
            val platform = accountOf(o.optString("platform", Account.UBER.name)) ?: return@mapNotNull null
            if (!platform.gig) return@mapNotNull null
            val repayment = BackupRepayment(
                id = o.optString("id", "repayment-$index"),
                date = o.optString("date", ""),
                platform = platform,
                cents = o.optLong("cents", 0L),
            )
            repayment.takeIf { it.valid && Dates.parse(it.date) != null }
        }

        val drivenJson = json.optJSONArray("drivenAnyway") ?: JSONArray()
        val drivenAnyway = (0 until drivenJson.length()).mapNotNull { index ->
            drivenJson.optString(index, "").takeIf { it.isNotBlank() }
        }.toSet()

        val timeOffJson = json.optJSONArray("timeOff") ?: JSONArray()
        val timeOff = (0 until timeOffJson.length()).mapNotNull { index ->
            timeOffJson.optString(index, "")
                .takeIf { it.isNotBlank() && Dates.parse(it) != null }
        }.toSet()

        val goalsJson = json.optJSONArray("goals") ?: JSONArray()
        val goals = (0 until goalsJson.length()).mapNotNull { index ->
            val o = goalsJson.optJSONObject(index) ?: return@mapNotNull null
            val target = o.optLong("targetCents", 0L)
            if (target <= 0L) return@mapNotNull null
            Goal(
                id = o.optString("id", "goal-$index"),
                name = o.optString("name", "Goal").ifBlank { "Goal" },
                targetCents = target,
                byDate = o.optString("byDate", "").takeIf { it.isNotBlank() && it != "null" },
                startedOn = o.optString("startedOn", ""),
                countInTarget = o.optBoolean("countInTarget", false),
                closedOn = o.optString("closedOn", "").takeIf { it.isNotBlank() && it != "null" },
            )
        }

        val nightTargets = json.optJSONArray("nightTargets")?.let { targets ->
            (0 until targets.length()).asSequence()
                .mapNotNull { targets.optJSONObject(it) }
                .map { it.optString("id", "") to it.optJSONArray("shares") }
                .filter { (date, _) -> Dates.parse(date) != null }
                .sortedByDescending { it.first }.take(60).mapNotNull { (date, array) ->
                    val shares = array ?: return@mapNotNull null
                    date to (0 until shares.length()).mapNotNull share@{ index ->
                        val row = shares.optJSONObject(index) ?: return@share null
                        val id = row.optString("id", "")
                        val cents = row.optLong("targetCents", 0L)
                        val outstanding = row.optLong("outstandingCents", 0L)
                        if (id.isBlank() || cents <= 0L || outstanding < cents) return@share null
                        NightTargetShare(
                            id,
                            row.optString("dueDate", "").takeIf { !row.isNull("dueDate") && it.isNotBlank() },
                            row.optInt("repeatPaid", 0).coerceAtLeast(0),
                            row.optString("lastPaidDate", "").takeIf { !row.isNull("lastPaidDate") && it.isNotBlank() },
                            cents,
                            outstanding,
                            row.optString("nextDate", "").takeIf { !row.isNull("nextDate") && Dates.parse(it) != null },
                            row.optLong("nextUncoveredCents", -1L).takeIf { it >= 0L && !row.isNull("nextUncoveredCents") },
                            row.optLong("targetGrossCents", -1L).takeIf { it >= cents && !row.isNull("targetGrossCents") },
                            row.optLong("nextTargetCents", -1L).takeIf { it >= 0L && !row.isNull("nextTargetCents") },
                            row.optLong("availableBeforeCents", -1L).takeIf { it >= 0L && !row.isNull("availableBeforeCents") },
                        )
                    }.distinctBy { it.itemId }
                }.toMap()
        }.orEmpty()

        val completedTargetsJson = json.optJSONArray("completedNightTargets")
        val completedNightTargets = if (completedTargetsJson == null) emptySet() else {
            (0 until completedTargetsJson.length()).map { completedTargetsJson.optString(it, "") }
                .filter { it in nightTargets }.toSet()
        }

        return AppState(
            nightTargets = nightTargets,
            completedNightTargets = completedNightTargets,
            activity = activity,
            quests = quests,
            goals = goals,
            carCosts = carCosts,
            payouts = payouts,
            backupRepayments = backupRepayments,
            activeShiftStartedAt = json.optLong("activeShiftStartedAt", 0L).takeIf { it > 0L },
            activeShiftSessionId = json.optString("activeShiftSessionId", "")
                .takeIf { it.isNotBlank() && it != "null" },
            activeShiftEndAtMillis = json.optLong("activeShiftEndAtMillis", 0L).coerceAtLeast(0L),
            activeBreakStartedAt = json.optLong("activeBreakStartedAt", 0L).takeIf { it > 0L },
            activeShiftMinutes = json.optInt("activeShiftMinutes", 0).coerceIn(0, 1_440),
            activeBreakMillis = json.optLong("activeBreakMillis", 0L).coerceAtLeast(0L),
            lastShiftMinutes = json.optInt("lastShiftMinutes", 0).coerceIn(0, 1_440),
            lastShiftStartedAtMillis = json.optLong("lastShiftStartedAtMillis", 0L)
                .takeIf { it > 0L } ?: 0L,
            lastShiftEndedAtMillis = json.optLong("lastShiftEndedAtMillis", 0L)
                .takeIf { it > 0L } ?: 0L,
            pendingShiftCloseOut = json.optBoolean("pendingShiftCloseOut", false),
            drivenAnyway = drivenAnyway,
            timeOff = timeOff,
            balances = balances,
            pending = pending,
            backupBalanceOwed = backupBalanceOwed,
            items = items,
            shifts = shifts.sortedByDescending { it.date },
            blocks = blocks,
            offers = offers.sortedByDescending { it.date },
            fillUps = fillUps.sortedByDescending { it.date },
            skipped = skipped,
            settings = settings,
        )
    }
}
