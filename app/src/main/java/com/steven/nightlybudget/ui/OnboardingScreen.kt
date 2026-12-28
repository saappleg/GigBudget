package com.steven.nightlybudget.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.steven.nightlybudget.data.BudgetStore
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.ui.theme.LocalHeroColors
import java.time.DayOfWeek as Weekday
import java.time.format.TextStyle as DateTextStyle
import java.util.Locale
import androidx.compose.ui.res.stringResource
import com.steven.nightlybudget.R

private const val STEPS = 3

/**
 * First run: the three things the engine cannot guess — which nights you drive, what a shift costs
 * you in gas and food, and what is in the accounts right now.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingScreen(
    state: AppState,
    actions: AppActions,
    modifier: Modifier = Modifier,
) {
    var step by rememberSaveable { mutableStateOf(0) }
    var showingWalkthrough by rememberSaveable { mutableStateOf(false) }
    // Inputs are saveable too: process death on step 2 must not restore the step with empty fields.
    var dayNames by rememberSaveable { mutableStateOf(state.settings.drivingDays.map { it.name }) }
    val days = remember(dayNames) { dayNames.map { Weekday.valueOf(it) }.toSet() }
    var gasText by rememberSaveable { mutableStateOf(Money.plain(state.settings.gasAllowanceCents)) }
    var foodText by rememberSaveable { mutableStateOf(Money.plain(state.settings.foodAllowanceCents)) }
    var payoutDayName by rememberSaveable { mutableStateOf(state.settings.payoutDay.name) }
    val payoutDay = Weekday.valueOf(payoutDayName)
    // Balances typed so far, keyed by account id: accounts added during setup slot straight in.
    var draftValues by rememberSaveable {
        mutableStateOf(Account.entries.associate { it.id to Money.plain(state.balance(it)) })
    }
    val setupAccounts = remember(state.settings.customAccounts) {
        listOf(Account.CASH, Account.BANK) +
            state.settings.customAccounts.filter { !it.gig } +
            listOf(Account.UBER, Account.LYFT) +
            state.settings.customAccounts.filter { it.gig }
    }
    val drafts = remember(draftValues, setupAccounts) {
        setupAccounts.associateWith { account ->
            draftValues[account.id] ?: Money.plain(state.balance(account))
        }
    }
    var addingAccount by rememberSaveable { mutableStateOf(false) }
    // "Clear all data" returns here, so the restore points kept on this phone must be reachable
    // from the first screen instead of only after setting the app up again.
    val context = LocalContext.current
    val restorePoints = remember {
        runCatching { BudgetStore.snapshots(context).take(5) }.getOrDefault(emptyList())
    }
    var showingRestore by remember { mutableStateOf(false) }
    var restoreError by remember { mutableStateOf<String?>(null) }

    val gas = gasText.toCentsOrZero()
    val food = foodText.toCentsOrZero()
    val parsedBalances = setupAccounts.associateWith { drafts[it]?.toCentsOrZero() }
    val balancesValid = parsedBalances.values.all { it != null }

    BackHandler(enabled = step > 0) { step -= 1 }

    fun finish() {
        actions.setDrivingDays(days)
        actions.setAllowances(gas ?: 0L, food ?: 0L)
        actions.setPayoutDay(payoutDay)
        actions.setBalances(parsedBalances.mapValues { (_, cents) -> cents ?: 0L })
        actions.markOnboarded()
    }

    val hero = LocalHeroColors.current

    // enableEdgeToEdge() draws under the status bar and the gesture bar, so this
    // screen has to claim its own insets: without them the product name sat on
    // top of the clock. Spotted on an Android 16 emulator, not in a render.
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(28.dp))
            // ai-design-check-ignore-next-line sentence-case -- the product name is Gig Budget
            Text(
                "Gig Budget",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )

            when (step) {
                0 -> WelcomeStep(
                    hero,
                    onWalkthrough = { showingWalkthrough = true },
                    restoreCount = restorePoints.size,
                    onRestore = {
                        restoreError = null
                        showingRestore = true
                    },
                )
                1 -> WeekStep(
                    days = days,
                    onToggleDay = { day ->
                        dayNames = if (day.name in dayNames) dayNames - day.name else dayNames + day.name
                    },
                    payoutDay = payoutDay,
                    onPayoutDay = { payoutDayName = it.name },
                    gasText = gasText,
                    onGas = { gasText = it },
                    foodText = foodText,
                    onFood = { foodText = it },
                )
                else -> BalancesStep(
                    accounts = setupAccounts,
                    drafts = drafts,
                    onDraft = { account, value -> draftValues = draftValues + (account.id to value) },
                    balancesValid = balancesValid,
                    onAddAccount = { addingAccount = true },
                )
            }
            Spacer(Modifier.height(24.dp))
        }

        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f))
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f).semantics(mergeDescendants = true) {
                        contentDescription = "Step ${step + 1} of $STEPS"
                    },
                ) {
                    repeat(STEPS) { index ->
                        Box(
                            Modifier
                                .size(width = if (index == step) 22.dp else 8.dp, height = 8.dp)
                                .clip(CircleShape)
                                .background(
                                    if (index == step) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant,
                                ),
                        )
                    }
                }
                if (step > 0) {
                    TextButton(onClick = { step -= 1 }) { Text(stringResource(R.string.ui_onboardingscreen_back)) }
                }
                Spacer(Modifier.size(4.dp))
                Button(
                    onClick = { if (step < STEPS - 1) step += 1 else finish() },
                    enabled = when (step) {
                        1 -> days.isNotEmpty() && gas != null && food != null
                        2 -> balancesValid
                        else -> true
                    },
                ) {
                    Text(if (step < STEPS - 1) "Continue" else "Start driving")
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }

    if (addingAccount) {
        val labels = (state.allAccounts() + state.settings.retiredAccounts).map { it.label }
        AddAccountDialog(
            existingLabels = labels,
            suggestions = gigSuggestions(labels),
            onDismiss = { addingAccount = false },
            onAdd = { label, kind -> actions.addAccount(label, kind) },
        )
    }

    if (showingWalkthrough) {
        WalkthroughDialog(onDismiss = { showingWalkthrough = false })
    }

    if (showingRestore) {
        AlertDialog(
            onDismissRequest = {
                showingRestore = false
                restoreError = null
            },
            title = { Text(stringResource(R.string.ui_onboardingscreen_restore_a_backup)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Copies kept on this phone, newest first. Restoring one brings its bills, " +
                            "nights and balances back.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    restorePoints.forEach { file ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = BudgetStore.snapshotLabel(file.name),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = {
                                if (actions.restoreSnapshot(file.name)) {
                                    showingRestore = false
                                    restoreError = null
                                } else {
                                    restoreError = "That copy could not be restored. Nothing was changed."
                                }
                            }) { Text(stringResource(R.string.ui_ideacards_restore)) }
                        }
                    }
                    restoreError?.let { message ->
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showingRestore = false
                    restoreError = null
                }) { Text(stringResource(R.string.ui_dialogs_close)) }
            },
        )
    }
}

@Composable
private fun WelcomeStep(
    hero: com.steven.nightlybudget.ui.theme.HeroColors,
    onWalkthrough: () -> Unit,
    restoreCount: Int,
    onRestore: () -> Unit,
) {
    Spacer(Modifier.height(10.dp))
    Text(
        "Know your number\nbefore you start the car.",
        style = MaterialTheme.typography.headlineLarge,
        color = MaterialTheme.colorScheme.onBackground,
    )
    Spacer(Modifier.height(10.dp))
    Text(
        "Gig Budget turns every bill into a target for each shift, split across the days you actually drive before it is due.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(22.dp))
    PanelCard(container = hero.container, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(20.dp)) {
            Text("Example · tonight's minimum", style = MaterialTheme.typography.labelSmall, color = hero.accent)
            Spacer(Modifier.height(8.dp))
            MoneyFigure(cents = 131_78L, color = hero.accent)
            Spacer(Modifier.height(4.dp))
            Text(
                "gas & food, plus each bill's share for tonight",
                style = MaterialTheme.typography.bodySmall,
                color = hero.muted,
            )
        }
    }
    Spacer(Modifier.height(20.dp))
    OnboardingRow("Bills divide by their own due date", "Only the driving days before the payment date count.")
    OnboardingRow("Skip a day, nothing is lost", "Its share moves onto the days that remain.")
    OnboardingRow(
        "Your data stays on this phone",
        "No account and no automatic sync. Optional Gemini on Coach and the Plaid bank link on " +
            "Money are the only things that leave, and only after you set them up.",
    )
    Spacer(Modifier.height(8.dp))
    TextButton(onClick = onWalkthrough) {
        Text(stringResource(R.string.ui_onboardingscreen_see_the_setup_walkthrough))
    }
    if (restoreCount > 0) {
        TextButton(onClick = onRestore) {
            Text("Restore a backup · $restoreCount saved")
        }
    }
}

@Composable
private fun OnboardingRow(title: String, body: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Box(
            Modifier
                .padding(top = 8.dp)
                .size(6.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary),
        )
        Spacer(Modifier.size(10.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WeekStep(
    days: Set<Weekday>,
    onToggleDay: (Weekday) -> Unit,
    payoutDay: Weekday,
    onPayoutDay: (Weekday) -> Unit,
    gasText: String,
    onGas: (String) -> Unit,
    foodText: String,
    onFood: (String) -> Unit,
) {
    Spacer(Modifier.height(10.dp))
    Text("Your driving week", style = MaterialTheme.typography.headlineSmall)
    Spacer(Modifier.height(6.dp))
    Text(
        "Pick the nights you normally drive. Bills are spread over these nights only.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(14.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Weekday.entries.forEach { day ->
            FilterChip(
                selected = day in days,
                onClick = { onToggleDay(day) },
                label = { Text(day.getDisplayName(DateTextStyle.SHORT, Locale.US).take(3)) },
            )
        }
    }
    if (days.isEmpty()) {
        Spacer(Modifier.height(6.dp))
        Text(
            "Keep at least one night selected.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }

    Spacer(Modifier.height(24.dp))
    Text("Pay-week starts", style = MaterialTheme.typography.titleMedium)
    Text(
        "Choose the first day of your reporting week. Each app's instant or weekly payout timing " +
            "is set in Settings.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(10.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Weekday.entries.forEach { day ->
            FilterChip(
                selected = day == payoutDay,
                onClick = { onPayoutDay(day) },
                label = { Text(day.getDisplayName(DateTextStyle.SHORT, Locale.US).take(3)) },
            )
        }
    }

    Spacer(Modifier.height(24.dp))
    Text("Cost of a shift", style = MaterialTheme.typography.titleMedium)
    Text(
        "Gas and food come out of every night before anything is left for bills.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(10.dp))
    AdaptiveMoneyFields(
        first = { fieldModifier -> DraftMoneyField("Gas per shift", gasText, onGas, fieldModifier) },
        second = { fieldModifier -> DraftMoneyField("Food per shift", foodText, onFood, fieldModifier) },
    )
}

@Composable
private fun BalancesStep(
    accounts: List<Account>,
    drafts: Map<Account, String>,
    onDraft: (Account, String) -> Unit,
    balancesValid: Boolean,
    onAddAccount: () -> Unit,
) {
    Spacer(Modifier.height(10.dp))
    Text("What you have right now", style = MaterialTheme.typography.headlineSmall)
    Spacer(Modifier.height(6.dp))
    Text(
        "Enter the current balance of each account. You can change these any time from the Money tab.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(14.dp))
    AccountFields(listOf(Account.CASH, Account.BANK), drafts, onDraft)
    Spacer(Modifier.height(8.dp))
    val addedMoney = accounts.filter { !it.builtIn && !it.gig }
    if (addedMoney.isNotEmpty()) {
        AccountFields(addedMoney, drafts, onDraft)
        Spacer(Modifier.height(8.dp))
    }
    AccountFields(listOf(Account.UBER, Account.LYFT), drafts, onDraft)
    val addedGigs = accounts.filter { !it.builtIn && it.gig }
    if (addedGigs.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        AccountFields(addedGigs, drafts, onDraft)
    }
    Spacer(Modifier.height(10.dp))
    OutlinedButton(onClick = onAddAccount, modifier = Modifier.fillMaxWidth()) {
        Text("Add another bank account or gig app")
    }
    if (!balancesValid) {
        Spacer(Modifier.height(8.dp))
        Text(
            "Every account needs an amount, for example 24.59.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
    Spacer(Modifier.height(20.dp))
    PanelCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                "Next, add the bills you have to pay",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Each bill takes a due date and is then divided across your nights. Nothing here connects to Uber or Lyft.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AccountFields(
    accounts: List<Account>,
    drafts: Map<Account, String>,
    onDraft: (Account, String) -> Unit,
) {
    accounts.chunked(2).forEach { pair ->
        val first = pair[0]
        val second = pair.getOrNull(1)
        if (second != null) {
            AdaptiveMoneyFields(
                first = { fieldModifier ->
                    DraftMoneyField(first.label, drafts[first].orEmpty(), { onDraft(first, it) }, fieldModifier)
                },
                second = { fieldModifier ->
                    DraftMoneyField(second.label, drafts[second].orEmpty(), { onDraft(second, it) }, fieldModifier)
                },
            )
        } else {
            DraftMoneyField(first.label, drafts[first].orEmpty(), { onDraft(first, it) }, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun AdaptiveMoneyFields(
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 380.dp || LocalDensity.current.fontScale >= 1.2f) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                first(Modifier.fillMaxWidth())
                second(Modifier.fillMaxWidth())
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                first(Modifier.weight(1f))
                second(Modifier.weight(1f))
            }
        }
    }
}
