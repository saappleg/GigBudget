package com.steven.nightlybudget.ui

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import com.steven.nightlybudget.ui.icons.AppIcons as Icons
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.BillPhase
import com.steven.nightlybudget.domain.statusAt
import com.steven.nightlybudget.domain.BillDrift
import com.steven.nightlybudget.domain.BudgetItem
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.PriceDrift
import com.steven.nightlybudget.domain.Repeat
import com.steven.nightlybudget.domain.TargetResult
import java.util.Locale
import java.util.UUID
import androidx.compose.ui.res.stringResource
import com.steven.nightlybudget.R

@Composable
fun ItemsScreen(
    state: AppState,
    target: TargetResult,
    actions: AppActions,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** What the chrome (app bar above, nav capsule below) covers, so the list can run under it. */
    chromePadding: PaddingValues = PaddingValues(),
    /** Reports a delete with an Undo action instead of stopping to confirm it. */
    onUndo: (String, () -> Unit) -> Unit = { text, _ -> onMessage(text) },
) {
    var creating by remember { mutableStateOf(false) }
    /** A cost that is not a bill: a name and an amount, nothing else to fill in. */
    var addingExpense by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<BudgetItem?>(null) }
    var reserving by remember { mutableStateOf<BudgetItem?>(null) }
    var paying by remember { mutableStateOf<BudgetItem?>(null) }

    val open = remember(state.items) { state.items.filter { !it.closed }.sortedWith(compareBy({ it.dueDate == null }, { it.dueDate ?: "" }, { it.name })) }
    val closed = remember(state.items) { state.items.filter { it.closed } }
    // The payment history says what a bill has actually been costing, which is not always what the
    // bill says it costs. Read once for the list rather than per card.
    val drifts = remember(state.activity, state.items) {
        BillDrift.read(state).associateBy { it.itemId }
    }

    // Templates read in composition for callbacks, so the UI never queries LocalContext there.
    val nowReadsTemplate = stringResource(R.string.ui_itemsscreen_now_reads)
    val resumedTemplate = stringResource(R.string.ui_itemsscreen_resumed)
    val pausedReleasedTemplate = stringResource(R.string.ui_itemsscreen_paused_released)
    val pausedTemplate = stringResource(R.string.ui_itemsscreen_paused)
    val skippedPaymentTemplate = stringResource(R.string.ui_itemsscreen_skipped_payment)
    val deletedTemplate = stringResource(R.string.ui_itemsscreen_deleted)
    val addedToNeedTemplate = stringResource(R.string.ui_itemsscreen_added_to_need)
    val markedPaidFromTemplate = stringResource(R.string.ui_itemsscreen_marked_paid_from)
    val addedTemplate = stringResource(R.string.ui_itemsscreen_added)
    val savedTemplate = stringResource(R.string.ui_itemsscreen_saved)
    val heldForTemplate = stringResource(R.string.ui_itemsscreen_held_for)
    val releasedFromTemplate = stringResource(R.string.ui_itemsscreen_released_from)
    val paymentFailedLabel = stringResource(R.string.ui_itemsscreen_payment_failed)
    val partiallyPaidTemplate = stringResource(R.string.ui_itemsscreen_partially_paid)
    val markedPaidTemplate = stringResource(R.string.ui_itemsscreen_marked_paid)

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            // The page runs under the glass chrome, so the bars' height is content padding here
            // rather than a band the list cannot reach: items scroll beneath the blur instead of
            // stopping short of it.
            top = 4.dp + chromePadding.calculateTopPadding(),
            bottom = 28.dp + chromePadding.calculateBottomPadding(),
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "add") {
            val addPress = remember { MutableInteractionSource() }
            Button(
                onClick = { creating = true },
                interactionSource = addPress,
                modifier = Modifier.fillMaxWidth().pressScale(addPress),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.ui_itemsscreen_add_bill_or_goal))
            }
            Spacer(Modifier.height(8.dp))
            // Not everything is a bill with a date, a repeat and an envelope. This is the one-line
            // way in for a cost: what it was and what it cost, nothing else.
            val expensePress = remember { MutableInteractionSource() }
            OutlinedButton(
                onClick = { addingExpense = true },
                interactionSource = expensePress,
                modifier = Modifier.fillMaxWidth().pressScale(expensePress),
            ) { Text(stringResource(R.string.ui_itemsscreen_add_an_expense_no_date)) }
        }

        item(key = "summary") {
            PanelCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (state.settings.setAsideEnabled) {
                            StatTile(
                                stringResource(R.string.ui_itemsscreen_set_aside),
                                Money.format(state.reservedForItems()),
                                Modifier.weight(1f),
                            )
                            StatTile(
                                stringResource(R.string.ui_itemsscreen_unassigned),
                                Money.format(state.unassigned()),
                                Modifier.weight(1f),
                            )
                        } else {
                            StatTile(
                                stringResource(R.string.ui_itemsscreen_unassigned),
                                Money.format(state.unassigned()),
                                Modifier.weight(1f),
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    // The whole need in one number: every open bill and expense, after what has been
                    // paid toward it and what is already reserved. A paid cost is not in here.
                    Text(
                        stringResource(
                            R.string.ui_itemsscreen_still_to_earn,
                            Money.format(state.neededForEverything(target.today)),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item(key = "header") {
            SectionHeader(
                text = stringResource(R.string.ui_itemsscreen_open_bills),
                trailing = stringResource(R.string.ui_itemsscreen_open_count, open.size),
            )
        }

        item(key = "hint") {
            Text(
                if (state.settings.setAsideEnabled) {
                    stringResource(R.string.ui_itemsscreen_pay_hint_set_aside)
                } else {
                    stringResource(R.string.ui_itemsscreen_pay_hint_balances)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (open.isEmpty()) {
            item(key = "empty") {
                PanelCard(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text(
                            stringResource(R.string.ui_itemsscreen_start_one_bill),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.ui_itemsscreen_start_bill_detail),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        items(items = open, key = { it.id }) { item ->
            val pressure = target.items.firstOrNull { it.item.id == item.id }
            // Payments are recorded with their bill's id, so the card can say what this bill has
            // actually cost instead of only what it still wants.
            // Only money-out events count as payments: trimming an envelope also logs an activity
            // row against the bill, and that is not a payment.
            val payments = remember(state.activity, item.id) {
                state.activity.filter { event ->
                    event.itemId == item.id && event.changes.values.any { it < 0L }
                }
            }
            ItemCard(
                item = item,
                perNight = pressure?.perNightCents ?: 0L,
                nightsBeforeDue = pressure?.nightsBeforeDue ?: 0,
                fundingNights = pressure?.fundingNights ?: emptyList(),
                additionalInstallments = pressure?.additionalInstallments ?: 0,
                additionalCents = pressure?.additionalCents ?: 0L,
                droppedNights = pressure?.droppedNights ?: emptyList(),
                urgent = pressure?.urgent == true,
                startsOn = pressure?.startsOn,
                pinnedOn = pressure?.pinnedDate,
                paidCount = payments.size,
                paidTotalCents = payments.sumOf { event ->
                    (-event.changes.values.sum()).coerceAtLeast(0L)
                },
                setAsideEnabled = state.settings.setAsideEnabled,
                today = target.today,
                drift = drifts[item.id],
                onAdoptPrice = { cents ->
                    actions.adoptPaidAmount(item.id, cents)
                    onMessage(
                        String.format(
                            Locale.getDefault(),
                            nowReadsTemplate,
                            item.name,
                            Money.format(cents),
                        ),
                    )
                },
                onReserve = { reserving = item },
                onPay = { paying = item },
                onPause = {
                    val held = item.setAsideCents
                    actions.setPaused(item.id, !item.paused)
                    onMessage(
                        when {
                            item.paused -> String.format(
                                Locale.getDefault(),
                                resumedTemplate,
                                item.name,
                            )
                            held > 0L -> String.format(
                                Locale.getDefault(),
                                pausedReleasedTemplate,
                                item.name,
                                Money.format(held),
                            )
                            else -> String.format(
                                Locale.getDefault(),
                                pausedTemplate,
                                item.name,
                            )
                        },
                    )
                },
                onSkip = {
                    actions.skipOccurrence(item.id)
                    onUndo(
                        String.format(Locale.getDefault(), skippedPaymentTemplate, item.name),
                    ) { actions.updateItem(item) }
                },
                onEdit = { editing = item },
                onDelete = {
                    actions.deleteItem(item.id)
                    onUndo(
                        String.format(Locale.getDefault(), deletedTemplate, item.name),
                        { actions.addItem(item) },
                    )
                },
            )
        }

        if (closed.isNotEmpty()) {
            item(key = "settled-items") {
                ExpandablePanel(
                    title = stringResource(R.string.ui_itemsscreen_settled_items),
                    summary = stringResource(R.string.ui_itemsscreen_settled_summary, closed.size),
                ) {
                    closed.forEachIndexed { index, item ->
                        if (index > 0) Spacer(Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = item.name,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = if (item.closedBySkip) {
                                    stringResource(R.string.ui_itemsscreen_status_skipped)
                                } else {
                                    stringResource(R.string.ui_itemsscreen_status_paid)
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (item.closedBySkip) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                            )
                            val deleteAria = stringResource(
                                R.string.ui_itemsscreen_delete_aria,
                                item.name,
                            )
                            IconButton(onClick = {
                                actions.deleteItem(item.id)
                                onUndo(
                                    String.format(Locale.getDefault(), deletedTemplate, item.name),
                                    { actions.addItem(item) },
                                )
                            }) {
                                Icon(Icons.Filled.Delete, contentDescription = deleteAria)
                            }
                        }
                    }
                }
            }
        }
    }

    if (addingExpense) {
        ExpenseDialog(
            state = state,
            today = target.today,
            onDismiss = { addingExpense = false },
            onSubmit = { name, cents, due, paidFrom ->
                if (!actions.saveAction { actions.addExpense(name, cents, due, paidFrom) }) return@ExpenseDialog false
                addingExpense = false
                onMessage(
                    if (paidFrom == null) {
                        String.format(
                            Locale.getDefault(),
                            addedToNeedTemplate,
                            Money.format(cents),
                            name,
                        )
                    } else {
                        String.format(
                            Locale.getDefault(),
                            markedPaidFromTemplate,
                            Money.format(cents),
                            name,
                            paidFrom.label,
                        )
                    },
                )
                true
            },
        )
    }

    if (creating) {
        ItemDialog(
            initial = null,
            accounts = state.visibleAccounts(),
            onDismiss = { creating = false },
            onSubmit = { item ->
                actions.addItem(item)
                creating = false
                onMessage(String.format(Locale.getDefault(), addedTemplate, item.name))
            },
        )
    }

    editing?.let { item ->
        ItemDialog(
            initial = item,
            accounts = state.visibleAccounts(),
            onDismiss = { editing = null },
            onSubmit = { updated ->
                actions.updateItem(updated)
                editing = null
                onMessage(String.format(Locale.getDefault(), savedTemplate, updated.name))
            },
        )
    }

    reserving?.let { item ->
        ReserveDialog(
            item = item,
            state = state,
            onDismiss = { reserving = null },
            onHold = { cents ->
                actions.reserve(item.id, cents)
                reserving = null
                onMessage(
                    String.format(
                        Locale.getDefault(),
                        heldForTemplate,
                        Money.format(cents),
                        item.name,
                    ),
                )
            },
            onRelease = { cents ->
                actions.releaseReservation(item.id, cents)
                reserving = null
                onMessage(
                    String.format(
                        Locale.getDefault(),
                        releasedFromTemplate,
                        Money.format(cents),
                        item.name,
                    ),
                )
            },
        )
    }

    paying?.let { item ->
        PaymentDialog(
            item = item,
            state = state,
            onDismiss = { paying = null },
            onSubmit = { allocations ->
                val paid = allocations.values.sum()
                val left = (item.amountDueCents - paid).coerceAtLeast(0L)
                // The budget night, not the calendar day: between midnight and the cutoff the
                // pay button and the recorded date have to agree.
                val ok = actions.markPaid(item.id, allocations, target.today)
                if (ok) paying = null
                onMessage(
                    when {
                        !ok -> paymentFailedLabel
                        // A part payment is not a settled bill, and the message must not say it is.
                        left > 0L -> String.format(
                            Locale.getDefault(),
                            partiallyPaidTemplate,
                            Money.format(paid),
                            Money.format(left),
                            item.name,
                        )
                        else -> String.format(
                            Locale.getDefault(),
                            markedPaidTemplate,
                            item.name,
                        )
                    },
                )
            },
        )
    }
}

@Composable
private fun ItemCard(
    item: BudgetItem,
    perNight: Long,
    /** How many driving nights carry the payment; 1 means the whole amount lands on one night. */
    nightsBeforeDue: Int,
    /** The nights themselves, so the card can say which ones instead of only how many. */
    fundingNights: List<java.time.LocalDate>,
    additionalInstallments: Int,
    additionalCents: Long,
    /** Usual nights before the due date that a skip or a night off has removed. */
    droppedNights: List<java.time.LocalDate>,
    urgent: Boolean,
    startsOn: java.time.LocalDate?,
    pinnedOn: java.time.LocalDate?,
    paidCount: Int,
    paidTotalCents: Long,
    setAsideEnabled: Boolean,
    today: java.time.LocalDate,
    drift: PriceDrift?,
    onAdoptPrice: (Long) -> Unit,
    onReserve: () -> Unit,
    onPay: () -> Unit,
    onPause: () -> Unit,
    onSkip: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val reservePress = remember { MutableInteractionSource() }
    val payPress = remember { MutableInteractionSource() }
    PanelCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(item.name, style = MaterialTheme.typography.titleMedium)
                    val metaParts = mutableListOf(item.recurrence.label)
                    metaParts += if (item.due != null) {
                        stringResource(R.string.ui_itemsscreen_due_label, item.dueLabel)
                    } else {
                        stringResource(R.string.ui_itemsscreen_no_due_date)
                    }
                    if (item.paused) {
                        metaParts += stringResource(R.string.ui_itemsscreen_paused_suffix)
                    }
                    if (item.countNow) {
                        metaParts += stringResource(R.string.ui_itemsscreen_counts_from_tonight)
                    }
                    // A time on the due date is what decides this: a 9:30 PM payment is not
                    // overdue at one in the morning, which the date alone would claim.
                    val status = item.statusAt(System.currentTimeMillis(), setAsideEnabled)
                    if (status.phase == BillPhase.OVERDUE) {
                        metaParts += stringResource(R.string.ui_itemsscreen_overdue)
                    } else if (status.phase == BillPhase.GRACE) {
                        metaParts += com.steven.nightlybudget.domain.DomainText.t("In grace period", "En período de gracia")
                    }
                    if (item.graceDays > 0) {
                        metaParts += stringResource(
                            if (item.graceDays == 1) R.string.ui_itemsscreen_grace_one
                            else R.string.ui_itemsscreen_grace_many,
                            item.graceDays,
                        )
                    }
                    Text(
                        text = metaParts.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    Money.format(item.currentAmountCents),
                    style = MaterialTheme.typography.titleMedium,
                )
            }

            if (additionalInstallments > 0) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.ui_bill_later_installments, additionalInstallments, Money.format(additionalCents)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            // A bill paid in parts says so on its own card: what has gone out, and what is left.
            if (item.partPaid) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(
                        R.string.ui_itemsscreen_part_paid_line,
                        Money.format(item.paidTowardCents),
                        Money.format(item.currentAmountCents),
                        Money.format(item.amountDueCents),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            if (item.onceAmountCents != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(
                        R.string.ui_itemsscreen_once_amount,
                        Money.format(item.amountCents),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            if (paidCount > 0) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(
                        if (paidCount == 1) R.string.ui_itemsscreen_payments_so_far_one
                        else R.string.ui_itemsscreen_payments_so_far_many,
                        paidCount,
                        Money.format(paidTotalCents),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Which nights actually pay for this, by name. "$400.00/night" on its own left the
            // driver guessing whether one night had taken the lot when two were still ahead.
            if (!urgent && fundingNights.isNotEmpty() && item.due != null) {
                Spacer(Modifier.height(4.dp))
                val names = fundingNights.take(4).joinToString(" · ") { Dates.short(it) }
                val more = if (fundingNights.size > 4) " +${fundingNights.size - 4}" else ""
                Text(
                    text = if (fundingNights.size == 1) {
                        stringResource(R.string.ui_itemsscreen_carried_only_night, names)
                    } else {
                        stringResource(R.string.ui_itemsscreen_carried_by, names, more)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (droppedNights.isNotEmpty() && item.due != null) {
                Spacer(Modifier.height(2.dp))
                val names = droppedNights.take(3).joinToString(" · ") { Dates.short(it) }
                Text(
                    text = if (droppedNights.size == 1) {
                        stringResource(R.string.ui_itemsscreen_dropped_one, names)
                    } else {
                        stringResource(R.string.ui_itemsscreen_dropped_many, names)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // A price that changed for good is still described by the old amount, so every target
            // built on it is short by the difference. Three payments at the same new price is a
            // reading, and this is the one-tap way to make the bill agree with it.
            drift?.let { reading ->
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.ui_itemsscreen_paid_different_price),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                        Text(
                            reading.line,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { onAdoptPrice(reading.paidCents) }) {
                        Text(
                            stringResource(
                                R.string.ui_itemsscreen_use_amount,
                                Money.format(reading.paidCents),
                            ),
                            maxLines = 1,
                        )
                    }
                }
            }

            // A repeating bill is one bill, but its dates are shown as the run they are: the payment
            // due now first, then every date the bill will land on until its own limit is spent.
            val occurrences = remember(item) { Repeat.schedule(item) }
            if (occurrences.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    occurrences.forEach { occurrence ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "${occurrence.number}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(20.dp),
                            )
                            Text(
                                text = Dates.short(occurrence.date),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (occurrence.number == item.repeatPaid + 1) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                            Spacer(Modifier.weight(1f))
                            if (occurrence.last) {
                                Text(
                                    stringResource(R.string.ui_itemsscreen_last),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                    if (occurrences.size == Repeat.VISIBLE && occurrences.none { it.last }) {
                        val more = Repeat.remaining(item)?.minus(occurrences.size)?.takeIf { it > 0 }
                        Text(
                            text = if (more != null) {
                                stringResource(R.string.ui_itemsscreen_and_more_count, more)
                            } else {
                                stringResource(R.string.ui_itemsscreen_and_more)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Repeat.limitText(item)?.let { text ->
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = text,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (setAsideEnabled) {
                Spacer(Modifier.height(10.dp))
                GaugeBar(
                    item.progress,
                    label = stringResource(R.string.ui_itemsscreen_set_aside_gauge, item.name),
                )
                Spacer(Modifier.height(6.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (setAsideEnabled) {
                    Text(
                        text = stringResource(
                            R.string.ui_itemsscreen_set_aside_percent,
                            Money.format(item.setAsideCents),
                            (item.progress * 100).toInt(),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                if (urgent) {
                    Text(
                        stringResource(R.string.ui_itemsscreen_at_risk),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                } else if (pinnedOn != null) {
                    Text(
                        stringResource(
                            R.string.ui_itemsscreen_one_night_date,
                            Dates.short(pinnedOn),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else if (perNight > 0L) {
                    // The nights it is divided over, so a payment due after tomorrow reads as the
                    // two nights it really has rather than one night carrying the lot.
                    Text(
                        if (nightsBeforeDue == 1) {
                            stringResource(
                                R.string.ui_itemsscreen_one_night_amount,
                                Money.format(perNight),
                            )
                        } else {
                            stringResource(
                                R.string.ui_itemsscreen_nights_per_night,
                                nightsBeforeDue,
                                Money.format(perNight),
                            )
                        },
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else if (startsOn != null) {
                    Text(
                        stringResource(R.string.ui_itemsscreen_from_date, Dates.short(startsOn)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                // Open whether the bill is still short or the envelope already has money in it:
                // the same dialog holds more and gives it back, so a hold can always be rebalanced.
                if (setAsideEnabled && (item.remainingCents > 0L || item.setAsideCents > 0L)) {
                    OutlinedButton(
                        onClick = onReserve,
                        interactionSource = reservePress,
                        // Compact padding keeps the label inside a 360dp row; the held amount is
                        // already printed on the line above.
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f).pressScale(reservePress),
                    ) {
                        Text(
                            if (item.setAsideCents > 0L) stringResource(R.string.ui_itemsscreen_held)
                            else stringResource(R.string.ui_itemsscreen_reserve),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Button(
                    onClick = onPay,
                    // A bill can be paid once its envelope covers it — or from today, when the money
                    // has to leave whatever the envelope says.
                    enabled = !setAsideEnabled || item.funded ||
                        item.due?.let { !it.isAfter(today) } == true,
                    interactionSource = payPress,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f).pressScale(payPress),
                ) {
                    Text(
                        stringResource(R.string.ui_itemsscreen_pay),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val editAria = stringResource(R.string.ui_itemsscreen_edit_aria, item.name)
                val deleteAria = stringResource(R.string.ui_itemsscreen_delete_aria, item.name)
                IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, contentDescription = editAria) }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Filled.Delete, contentDescription = deleteAria)
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Skipping a part-paid bill would strand the money already handed over.
                if (Repeat.isRepeat(item) && !item.partPaid) {
                    TextButton(onClick = onSkip) { Text(stringResource(R.string.ui_itemsscreen_skip_next)) }
                }
                TextButton(onClick = onPause) {
                    Text(
                        if (item.paused) stringResource(R.string.ui_itemsscreen_resume)
                        else stringResource(R.string.ui_itemsscreen_pause),
                    )
                }
            }
        }
    }
}

fun newItemId(): String = UUID.randomUUID().toString()
