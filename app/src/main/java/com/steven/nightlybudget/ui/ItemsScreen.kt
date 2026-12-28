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
import com.steven.nightlybudget.domain.BillDrift
import com.steven.nightlybudget.domain.BudgetItem
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.PriceDrift
import com.steven.nightlybudget.domain.Repeat
import com.steven.nightlybudget.domain.TargetResult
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
                            StatTile("Set aside", Money.format(state.reservedForItems()), Modifier.weight(1f))
                            StatTile("Unassigned", Money.format(state.unassigned()), Modifier.weight(1f))
                        } else {
                            StatTile("Unassigned", Money.format(state.unassigned()), Modifier.weight(1f))
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    // The whole need in one number: every open bill and expense, after what has been
                    // paid toward it and what is already reserved. A paid cost is not in here.
                    Text(
                        "Everything still to earn · ${Money.format(state.neededForEverything())}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item(key = "header") { SectionHeader(text = "Open bills", trailing = "${open.size} open") }

        item(key = "hint") {
            Text(
                if (state.settings.setAsideEnabled) {
                    "Pay unlocks once an item is fully funded."
                } else {
                    "Pay takes money straight from your balances — the whole bill, or part of it."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (open.isEmpty()) {
            item(key = "empty") {
                PanelCard(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text("Start with one bill", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Add a payment date and amount. Gig Budget will split it across the driving nights before it is due.",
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
                    onMessage("${item.name} now reads ${Money.format(cents)}")
                },
                onReserve = { reserving = item },
                onPay = { paying = item },
                onPause = {
                    val held = item.setAsideCents
                    actions.setPaused(item.id, !item.paused)
                    onMessage(
                        when {
                            item.paused -> "${item.name} resumed"
                            held > 0L -> "${item.name} paused · ${Money.format(held)} released"
                            else -> "${item.name} paused"
                        },
                    )
                },
                onSkip = {
                    actions.skipOccurrence(item.id)
                    onUndo("Skipped this ${item.name} payment") { actions.updateItem(item) }
                },
                onEdit = { editing = item },
                onDelete = {
                    actions.deleteItem(item.id)
                    onUndo("Deleted ${item.name}", { actions.addItem(item) })
                },
            )
        }

        if (closed.isNotEmpty()) {
            item(key = "settled-items") {
                ExpandablePanel(
                    title = "Settled items",
                    summary = "${closed.size} paid, skipped or closed · excluded from what is left to earn",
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
                                text = if (item.closedBySkip) "skipped" else "paid",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (item.closedBySkip) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                            )
                            IconButton(onClick = {
                                actions.deleteItem(item.id)
                                onUndo("Deleted ${item.name}", { actions.addItem(item) })
                            }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Delete ${item.name}")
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
                actions.addExpense(name, cents, due, paidFrom)
                addingExpense = false
                onMessage(
                    if (paidFrom == null) {
                        "${Money.format(cents)} · $name added to what you need"
                    } else {
                        "${Money.format(cents)} · $name marked paid from ${paidFrom.label}"
                    },
                )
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
                onMessage("Added ${item.name}")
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
                onMessage("Saved ${updated.name}")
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
                onMessage("Held ${Money.format(cents)} for ${item.name}")
            },
            onRelease = { cents ->
                actions.releaseReservation(item.id, cents)
                reserving = null
                onMessage("Released ${Money.format(cents)} from ${item.name}")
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
                paying = null
                onMessage(
                    when {
                        !ok -> "Payment could not be applied"
                        // A part payment is not a settled bill, and the message must not say it is.
                        left > 0L -> "${Money.format(paid)} paid · ${Money.format(left)} still owed on ${item.name}"
                        else -> "${item.name} marked paid"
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
                    Text(
                        text = buildString {
                            append(item.recurrence.label)
                            append(" · ")
                            append(if (item.due != null) "due ${item.dueLabel}" else "no due date")
                            if (item.paused) append(" · paused")
                            if (item.countNow) append(" · counts from tonight")
                            // A time on the due date is what decides this: a 9:30 PM payment is not
                            // overdue at one in the morning, which the date alone would claim.
                            if (item.lateSince(java.time.LocalDateTime.now()) != null) append(" · overdue")
                            if (item.graceDays > 0) {
                                append(" · ")
                                append(item.graceDays)
                                append(if (item.graceDays == 1) " day grace" else " days grace")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    Money.format(item.currentAmountCents),
                    style = MaterialTheme.typography.titleMedium,
                )
            }

            // A bill paid in parts says so on its own card: what has gone out, and what is left.
            if (item.partPaid) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${Money.format(item.paidTowardCents)} of " +
                        "${Money.format(item.currentAmountCents)} paid · " +
                        "${Money.format(item.amountDueCents)} left",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            if (item.onceAmountCents != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "This payment only · usually ${Money.format(item.amountCents)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            if (paidCount > 0) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "$paidCount payment${if (paidCount == 1) "" else "s"} · " +
                        "${Money.format(paidTotalCents)} paid so far",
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
                        "Carried by $names — the only night before it"
                    } else {
                        "Carried by $names$more"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (droppedNights.isNotEmpty() && item.due != null) {
                Spacer(Modifier.height(2.dp))
                val names = droppedNights.take(3).joinToString(" · ") { Dates.short(it) }
                Text(
                    text = "$names ${if (droppedNights.size == 1) "is" else "are"} not a night " +
                        "(skipped or planned off), so ${if (droppedNights.size == 1) "it is" else "they are"} " +
                        "not carrying any of this.",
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
                            "Paid at a different price",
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
                        Text("Use ${Money.format(reading.paidCents)}", maxLines = 1)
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
                                    "last",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                    if (occurrences.size == Repeat.VISIBLE && occurrences.none { it.last }) {
                        val more = Repeat.remaining(item)?.minus(occurrences.size)?.takeIf { it > 0 }
                        Text(
                            text = more?.let { "… and $it more" } ?: "… and more",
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
                GaugeBar(item.progress, label = "${item.name} set aside")
                Spacer(Modifier.height(6.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (setAsideEnabled) {
                    Text(
                        text = "${Money.format(item.setAsideCents)} set aside · ${(item.progress * 100).toInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                if (urgent) {
                    Text(
                        "at risk",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                } else if (pinnedOn != null) {
                    Text(
                        "one night · ${Dates.short(pinnedOn)}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else if (perNight > 0L) {
                    // The nights it is divided over, so a payment due after tomorrow reads as the
                    // two nights it really has rather than one night carrying the lot.
                    Text(
                        if (nightsBeforeDue == 1) {
                            "1 night · ${Money.format(perNight)}"
                        } else {
                            "$nightsBeforeDue nights · ${Money.format(perNight)}/night"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else if (startsOn != null) {
                    Text(
                        "from ${Dates.short(startsOn)}",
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
                            if (item.setAsideCents > 0L) "Held" else "Reserve",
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
                ) { Text("Pay", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, contentDescription = "Edit ${item.name}") }
                IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, contentDescription = "Delete ${item.name}") }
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
                    Text(if (item.paused) "Resume" else "Pause")
                }
            }
        }
    }
}

fun newItemId(): String = UUID.randomUUID().toString()
