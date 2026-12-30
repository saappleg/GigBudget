package com.steven.nightlybudget.ui

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.steven.nightlybudget.data.BudgetRepository
import com.steven.nightlybudget.data.BudgetStore
import com.steven.nightlybudget.domain.*
import java.net.URL
import java.security.KeyStore
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/** Only nightly totals, open bills, schedule and floor cross this boundary. */
internal object NightshiftData {
    fun project(state: AppState): JSONObject = JSONObject().apply {
        val settings = state.settings
        put("goal", settings.nightFloorCents.toString())
        DayOfWeek.values().forEach { day ->
            val w = settings.shiftWindowFor(LocalDate.of(2024, 1, day.value))
            put("week/" + day.value % 7, listOf(w.startMinuteOfDay,w.endMinuteOfDay,if (day in settings.drivingDays) 0 else 1).joinToString(","))
        }
        state.timeOff.forEach { put("off/" + it, "1") }
        state.items.filter { it.dueDate != null && !it.closed && !it.paused && it.remainingCents > 0 }.forEach {
            put("bill/" + it.id, JSONArray(listOf(it.name,it.remainingCents,it.dueDate,it.dueTime?.take(5) ?: "23:59",it.recurrence == Recurrence.WEEKLY)).toString())
        }
        val extra = state.gigAccounts().firstOrNull { it.label.equals("Steadlane", true) }
        state.shifts.forEach { s ->
            fun total(k: String, n: Long) { if (n > 0) put(s.date + "/" + k, n.toString()) }
            total("Uber", s.uberCents)
            total("Lyft", s.lyftCents)
            total("UberTip", s.uberTipsCents)
            total("LyftTip", s.lyftTipsCents)
            total("CashTip", s.cashTipsCents)
            total("Gas", s.gasCents)
            total("Food", s.foodCents)
            total("Other", s.otherCents)
            if (extra != null) {
                total("Steadlane", s.gigCents[extra] ?: 0L)
                total("SteadlaneTip", s.gigTipsCents[extra] ?: 0L)
            }
        }
    }

    fun applyChanges(state: AppState, before: JSONObject, after: JSONObject): AppState {
        val changed = (before.keys().asSequence().toSet() + after.keys().asSequence().toSet())
            .filter { before.optString(it, "") != after.optString(it, "") }
        var settings = state.settings
        var off = state.timeOff
        var items = state.items
        if ("goal" in changed) settings = settings.copy(nightFloorCents = after.getLong("goal"))
        changed.filter { it.startsWith("week/") }.forEach { k ->
            val i = k.substringAfter('/').toInt()
            val d = DayOfWeek.of(if (i == 0) 7 else i)
            val v = after.getString(k).split(',')
            val w = ShiftWindow(v[0].toInt(),v[1].toInt())
            require(w.valid)
            settings = settings.copy(nightShiftWindows = settings.nightShiftWindows + (d to w),
                drivingDays = if (v[2] == "1") settings.drivingDays - d else settings.drivingDays + d)
        }
        changed.filter { it.startsWith("off/") }.forEach { k ->
            val d = LocalDate.parse(k.substringAfter('/')).toString()
            off = if (after.has(k)) off + d else off - d
        }
        changed.filter { it.startsWith("bill/") }.forEach { k ->
            val id = k.substringAfter('/')
            val old = items.firstOrNull { it.id == id }
            if (!after.has(k)) {
                items = items.map { if (it.id == id) it.copy(paused = true) else it }
            } else {
                val b = JSONArray(after.getString(k))
                val amount = b.getLong(1) + (old?.setAsideCents ?: 0L) + (old?.paidTowardCents ?: 0L)
                val item = old ?: BudgetItem(id,b.getString(0),amount)
                val repeat = if (b.getBoolean(4)) Recurrence.WEEKLY else if (item.recurrence == Recurrence.WEEKLY) Recurrence.ONE_TIME else item.recurrence
                val edited = item.copy(name = b.getString(0),
                    amountCents = if (item.onceAmountCents == null) amount else item.amountCents,
                    onceAmountCents = if (item.onceAmountCents != null) amount else null,
                    paused = false, closed = false, recurrence = repeat,
                    dueDate = LocalDate.parse(b.getString(2)).toString(),
                    dueTime = b.getString(3).takeUnless { it == "23:59" && item.dueTime == null })
                items = if (old == null) items + edited else items.map { if (it.id == id) edited else it }
            }
        }
        var extra = state.gigAccounts().firstOrNull { it.label.equals("Steadlane", true) }
        if (extra == null && changed.any { it.substringAfter('/').startsWith("Steadlane") }) {
            require(settings.customAccounts.size < Account.MAX_CUSTOM_ACCOUNTS)
            extra = Account(Account.nextCustomId(state.allAccounts()+settings.retiredAccounts),"Steadlane",AccountKind.GIG)
            settings = settings.copy(customAccounts = settings.customAccounts + extra)
        }
        var result = state.copy(settings = settings, items = items, timeOff = off)
        val dates = changed.map { it.substringBefore('/') }.distinct().filter { it.first().isDigit() }
        for (date in dates) {
            LocalDate.parse(date)
            val row = result.shifts.firstOrNull { it.date == date } ?: Shift(UUID.randomUUID().toString(),date)
            fun n(field: String) = after.optLong(date + "/" + field, 0L).also { require(it in 0L..999999999L) }
            fun map(old: Map<Account,Long>, field: String): Map<Account,Long> {
                val account = extra ?: return old
                return if (n(field) == 0L) old - account else old + (account to n(field))
            }
            // An itemized expense must be corrected where its split accounts are available.
            require(row.foodItems.isEmpty() || n("Food") >= row.foodItems.sumOf { it.cents })
            require(row.otherItems.isEmpty() || n("Other") >= row.otherItems.sumOf { it.cents })
            val next = row.copy(uberCents=n("Uber"), lyftCents=n("Lyft"), uberTipsCents=n("UberTip"),
                lyftTipsCents=n("LyftTip"), cashTipsCents=n("CashTip"), gasCents=n("Gas"),
                foodCents=n("Food"), otherCents=n("Other"), gigCents=map(row.gigCents,"Steadlane"),
                gigTipsCents=map(row.gigTipsCents,"SteadlaneTip"))
            val projected = ShiftProjection.log(result,next)
            result = result.copy(shifts=projected.shifts,balances=projected.balances,pending=projected.pending)
        }
        return result
    }
}

private object NightshiftLink {
    private const val ALIAS = "nightshift-link-v1"
    private val mutex = Mutex()
    val refresh = MutableStateFlow(0)
    val status = MutableStateFlow("")
    var conflict by mutableStateOf("")
    private var choice = ""
    fun prefs(c: Context) = c.getSharedPreferences(ALIAS, Context.MODE_PRIVATE)
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance("AES", "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        return gen.generateKey()
    }
    fun connect(c: Context, raw: String) {
        val data = JSONObject(String(Base64.decode(raw.trim(), Base64.DEFAULT), Charsets.UTF_8))
        require(data.getString("host") == "https://nightshift-driver-desk.gvtt8d5x6b.chatgpt.site")
        require(data.getString("token").isNotBlank() && data.getString("device").length == 36)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val sealedData = Base64.encodeToString(cipher.iv + cipher.doFinal(data.toString().toByteArray()), Base64.NO_WRAP)
        prefs(c).edit().clear().putString("link",sealedData).apply()
        request()
    }
    fun request(resolve: String = "") {
        conflict = ""
        choice = resolve
        refresh.value++
    }
    private fun exchange(link: String, body: JSONObject): JSONObject {
        val bytes = Base64.decode(link, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,bytes.copyOfRange(0,12)))
        val data = JSONObject(String(cipher.doFinal(bytes.copyOfRange(12,bytes.size)),Charsets.UTF_8))
        val http = URL(data.getString("host") + "/api/phone").openConnection() as HttpsURLConnection
        try {
            http.requestMethod = "POST"
            http.instanceFollowRedirects = false
            http.connectTimeout = 12000
            http.readTimeout = 18000
            http.setRequestProperty("Content-Type","application/json")
            http.setRequestProperty("OAI-Sites-Authorization","Bearer " + data.getString("token"))
            http.setRequestProperty("X-Nightshift-Device",data.getString("device"))
            http.doOutput = true
            http.outputStream.use { it.write(body.toString().toByteArray()) }
            if (http.responseCode !in 200..299) return JSONObject().put("error","Sync unavailable (HTTP " + http.responseCode + "). Check your pairing.")
            return JSONObject(http.inputStream.bufferedReader().use { it.readText() })
        } finally { http.disconnect() }
    }
    suspend fun sync(c: Context) = mutex.withLock {
        val prefs = prefs(c)
        val link = prefs.getString("link",null) ?: return@withLock
        if (conflict.isNotEmpty()) return@withLock
        val repo = BudgetRepository.get(c)
        val state = repo.state.value
        val resolve = choice
        choice = ""
        try {
            status.value = "Syncing…"
            val current = NightshiftData.project(state)
            val body = JSONObject().put("current",current).put("base",JSONObject(prefs.getString("base","{}") ?: "{}"))
                .put("resolve",resolve).put("version",prefs.getInt("version",-1))
            val response = withContext(Dispatchers.IO) { exchange(link,body) }
            if (prefs.getString("link",null) != link || repo.state.value !== state) {
                status.value = "Changes pending. Retrying shortly."
                return@withLock
            }
            if (response.has("error")) { status.value = response.getString("error"); return@withLock }
            if (response.has("conflict")) {
                prefs.edit().putInt("version",response.getInt("version")).apply()
                conflict = response.getString("conflict")
                status.value = "Review changes before syncing."
                return@withLock
            }
            val merged = response.getJSONObject("values")
            val next = NightshiftData.applyChanges(state,current,merged)
            if (next != state) {
                check(BudgetStore.snapshot(c,state,"Nightshift") != null)
                repo.update("Nightshift sync") { old -> check(old === state); next }
                check(repo.saveError.value == null)
            }
            prefs.edit().putString("base",merged.toString()).putInt("version",response.getInt("version")).apply()
            status.value = "Synced at " + java.time.LocalTime.now().withNano(0)
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { status.value = "Sync paused. Check your network, pairing and itemized expenses." }
    }
}

@Composable
fun NightshiftLoop() {
    val context = LocalContext.current.applicationContext
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            NightshiftLink.refresh.collectLatest {
                if (NightshiftLink.prefs(context).contains("link")) {
                    while (isActive) {
                        NightshiftLink.sync(context)
                        delay(20000)
                    }
                }
            }
        }
    }
}

@Composable
fun NightshiftSettings() {
    val c = LocalContext.current
    val link = NightshiftLink
    val status by link.status.collectAsState()
    var paired by remember { mutableStateOf(link.prefs(c).contains("link")) }
    var code by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Nightshift", style = MaterialTheme.typography.titleMedium)
        if (paired) {
            Text(status.ifBlank { "Connected • Syncs every 20 seconds while open" })
            if (link.conflict.isNotEmpty()) {
                Text(link.conflict)
                Button(onClick={ link.request("phone") }) { Text("Use phone for conflicts") }
                OutlinedButton(onClick={ link.request("site") }) { Text("Use site for conflicts") }
            } else {
                OutlinedButton(onClick={ link.request() }) { Text("Sync now") }
            }
            TextButton(onClick={
                link.prefs(c).edit().clear().apply()
                link.status.value = ""
                link.request()
                paired = false
            }) { Text("Disconnect phone") }
        } else if (show) {
            Text("Pair only with your own Nightshift site. This shares nightly totals, open bills, days off, weekly hours and the nightly floor in both directions. Synced shifts affect your balances. Removing a linked bill on the site pauses it here.")
            OutlinedTextField(value=code,onValueChange={ code=it },singleLine=true,visualTransformation=PasswordVisualTransformation(),label={Text("Private pairing code")})
            if (status.isNotEmpty()) Text(status)
            Button(enabled=code.isNotBlank(),onClick={
                runCatching { link.connect(c,code) }.onSuccess { code=""; paired=true }
                    .onFailure { link.status.value="Check your Nightshift code." }
            }) { Text("Pair and sync") }
        } else {
            OutlinedButton(onClick={show=true}) { Text("Pair Nightshift") }
        }
    }
}
