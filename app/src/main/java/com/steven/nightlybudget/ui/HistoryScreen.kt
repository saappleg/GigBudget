package com.steven.nightlybudget.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.steven.nightlybudget.domain.AllowanceReading
import com.steven.nightlybudget.domain.Allowances
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Fuel
import com.steven.nightlybudget.domain.HourReading
import com.steven.nightlybudget.domain.Hours
import com.steven.nightlybudget.domain.Coach
import com.steven.nightlybudget.domain.Idle
import com.steven.nightlybudget.domain.Insights
import com.steven.nightlybudget.domain.Mileage
import com.steven.nightlybudget.domain.RateTrend
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.NightCurve
import com.steven.nightlybudget.domain.NightPlatform
import com.steven.nightlybudget.domain.NightRange
import com.steven.nightlybudget.domain.Nights
import com.steven.nightlybudget.domain.PlatformStat
import com.steven.nightlybudget.domain.SettleUp
import com.steven.nightlybudget.domain.ShiftClock
import com.steven.nightlybudget.domain.Statement
import com.steven.nightlybudget.domain.Shift
import com.steven.nightlybudget.domain.Stats
import com.steven.nightlybudget.domain.Compare
import com.steven.nightlybudget.domain.Coverage
import com.steven.nightlybudget.domain.CoverageReading
import com.steven.nightlybudget.domain.NightFloor
import com.steven.nightlybudget.domain.Vehicle
import com.steven.nightlybudget.domain.WeekClose
import com.steven.nightlybudget.domain.Weekdays
import com.steven.nightlybudget.domain.WeekCompare
import com.steven.nightlybudget.domain.TargetResult
import com.steven.nightlybudget.ui.theme.LocalHeroColors
import java.time.format.TextStyle as DateTextStyle
import java.util.Locale
import kotlin.math.roundToInt
import androidx.compose.ui.res.stringResource
import com.steven.nightlybudget.R

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HistoryScreen(
    state: AppState,
    target: TargetResult,
    modifier: Modifier = Modifier,
    /** What the chrome (app bar above, nav capsule below) covers, so the list can run under it. */
    chromePadding: PaddingValues = PaddingValues(),
    actions: AppActions = NoopActions,
    onMessage: (String) -> Unit = {},
    /** Sends the driver to Settings from the settle-up card. */
    onOpenSettings: () -> Unit = {},
    /** Reports a delete with an Undo action instead of stopping to confirm it. */
    onUndo: (String, () -> Unit) -> Unit = { text, _ -> onMessage(text) },
) {
    val insights = remember(state.shifts, state.settings.payoutDay, target.today) {
        Stats.compute(state, target.today)
    }
    // Show a short recent list before the reports; older rows stay available on demand.
    var range by remember { mutableStateOf(NightRange.ALL) }
    var platform by remember { mutableStateOf(NightPlatform.ANY) }
    var showAllNights by rememberSaveable { mutableStateOf(false) }
    var receipt by remember { mutableStateOf<Shift?>(null) }
    var editing by remember { mutableStateOf<Shift?>(null) }
    // A date chosen from the week overview, to log a missing or planned night where the gap shows.
    var loggingDate by remember { mutableStateOf<java.time.LocalDate?>(null) }
    // A filter for an app that has just been switched off falls back to "any app" rather than
    // leaving the list filtered by something the driver can no longer see or change.
    val activePlatform = platform.takeIf { option ->
        option.account == null || option.account in state.settings.enabledPlatforms
    } ?: NightPlatform.ANY
    val nights = remember(state.shifts, range, activePlatform, target.today, state.settings.payoutDay) {
        Nights.filter(
            shifts = state.shifts.filter { it.earningsCents > 0L || it.expensesCents > 0L },
            range = range,
            platform = activePlatform,
            today = target.today,
            payoutDay = state.settings.payoutDay,
        )
    }
    val visibleNights = if (showAllNights) nights else nights.take(10)
    val miles = remember(state.shifts, state.offers) { Mileage.split(state) }
    val hours = remember(state.shifts) { Hours.read(state.shifts) }
    val fuel = remember(state.fillUps) { Fuel.summary(state.fillUps) }
    // What a mile pays against what it costs: the one line that puts the takings and the car in the
    // same unit. Cost is energy plus wear, so a gas car needs a measured pump figure to say anything.
    val mileCostCents = remember(state.settings, fuel) {
        Vehicle.allInPerMileCents(state, fuel.costPerMileCents)
    }
    val mileRevenueCents = if (miles.loggedTenths > 0) {
        insights.totalEarnedCents * 10 / miles.loggedTenths
    } else {
        0L
    }
    val compare = remember(state, target.today) { Compare.weeks(state, target.today) }
    val wearPerMile = remember(state.settings) {
        Vehicle.wearPerMileCents(
            state.settings.carYearlyCents,
            state.settings.carYearlyMilesTenths,
        )
    }
    val allowance = remember(state.shifts, state.fillUps, state.settings, target.today) {
        Allowances.read(state, target.today)
    }
    // Every card below is downstream of the same few inputs. When one is missing, this says which
    // number on the page is a floor rather than a fact.
    val coverage = remember(state, target.today) { Coverage.read(state, target.today) }
    // Two readings the offer log makes possible: how much of the clock paid nothing, and whether the
    // rate a mile pays is sliding. Both use the same pay-week window as everything else on the page.
    val idle = remember(state.shifts, state.offers, state.settings.payoutDay, target.today) {
        Idle.read(state, target.today)
    }
    val rateTrend = remember(state.shifts, state.settings.payoutDay, target.today) {
        RateTrend.read(state, target.today)
    }
    // The same nights by weekday: which night of the week is worth driving in the units it is sold in.
    val weekday = remember(state.shifts, state.settings.payoutDay, target.today) {
        Weekdays.read(state, target.today)
    }
    // A week statement is the settle-up arithmetic written down, so it is generated from the same
    // engine rather than from a second set of sums.
    val context = LocalContext.current
    var statementText by remember { mutableStateOf<String?>(null) }
    val statementLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        val text = statementText
        statementText = null
        if (uri == null || text == null) return@rememberLauncherForActivityResult
        val ok = runCatching {
            context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
                ?: error("no stream")
        }.isSuccess
        onMessage(if (ok) "Week statement saved" else "Could not save that statement")
    }
    // Both ranges save the same way: the text is built, then the picker is asked where it goes.
    fun saveStatement(text: String, name: String) {
        statementText = text
        statementLauncher.launch(name)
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
        item(key = "hero") { IncomeHero(insights) }

        item(key = "recent-header") {
            SectionHeader(text = "Nights", trailing = Nights.label(activePlatform, nights.size))
        }

        item(key = "night-filters") {
            PanelCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NightRange.entries.forEach { option ->
                            FilterChip(
                                selected = range == option,
                                onClick = { range = option },
                                label = { Text(option.label) },
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NightPlatform.entries
                            .filter { option ->
                                option.account == null ||
                                    option.account in state.settings.enabledPlatforms
                            }
                            .forEach { option ->
                                FilterChip(
                                    selected = activePlatform == option,
                                    onClick = { platform = option },
                                    label = { Text(option.label) },
                                )
                            }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Tap a night to see its whole receipt, or to fix it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (nights.isEmpty()) {
            item(key = "nights-empty") {
                val filtered = range != NightRange.ALL || activePlatform != NightPlatform.ANY
                Text(
                    if (filtered) {
                        "No nights match this filter. Widen it, or log a shift on Tonight."
                    } else {
                        "No nights logged yet. Log a shift on Tonight."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        items(items = visibleNights, key = { it.id }) { shift ->
            NightRow(
                shift = shift,
                floorCents = state.settings.nightFloorCents,
                onOpen = { receipt = shift },
            )
        }
        if (nights.size > 10) {
            item(key = "night-list-toggle") {
                TextButton(
                    onClick = { showAllNights = !showAllNights },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (showAllNights) "Show fewer nights" else "Show all ${nights.size} nights")
                }
            }
        }
        item(key = "week-tools") {
            ExpandablePanel(
                title = "Week overview",
                summary = insights.weeks.lastOrNull()?.let {
                    "${Money.format(it.earnedCents)} earned this pay week · ${it.nights} nights"
                } ?: "Weekly timeline, settle-up and statement exports",
            ) {
                WeekTimeline(state, target.today) { loggingDate = it }
                Spacer(Modifier.height(10.dp))
                SettleUpCard(
                    close = SettleUp.of(state, target),
                    onSetDrivingDays = onOpenSettings,
                    onSaveClosingPoint = {
                        val saved = actions.saveRestorePoint("week-close")
                        onMessage(if (saved) "Closing point saved" else "Could not save that point")
                    },
                    onSaveStatement = {
                        saveStatement(
                            Statement.week(state, SettleUp.of(state, target)),
                            "nightly-budget-week.txt",
                        )
                    },
                )
                Spacer(Modifier.height(10.dp))
                CompareCard(compare)
                if (!coverage.complete) {
                    Spacer(Modifier.height(10.dp))
                    CoverageCard(coverage)
                }
                Spacer(Modifier.height(10.dp))
                PanelCard(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text("Hand it to someone", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "The nights as logged, over a month or a quarter — for a rental company, a " +
                                "landlord or a lender. Takings, tips, costs and miles as recorded, nothing more.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    saveStatement(
                                        Statement.period(
                                            state,
                                            target.today.minusDays(29),
                                            target.today,
                                        ),
                                        "nightly-budget-30-nights.txt",
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            ) { Text(stringResource(R.string.ui_historyscreen_last_30_nights)) }
                            OutlinedButton(
                                onClick = {
                                    saveStatement(
                                        Statement.period(
                                            state,
                                            target.today.withDayOfMonth(1).minusMonths(2),
                                            target.today,
                                        ),
                                        "nightly-budget-quarter.txt",
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            ) { Text(stringResource(R.string.ui_historyscreen_this_quarter)) }
                        }
                    }
                }
            }
        }

        item(key = "earnings-trends") {
            ExpandablePanel(
                title = "Pay weeks & trends",
                summary = if (insights.isEmpty) {
                    "Log a night to see weekly totals and earning patterns"
                } else {
                    "${insights.nightsWorked} nights · avg ${Money.format(insights.averagePerNightCents)}/night"
                },
            ) {
                SectionHeader(
                    text = "Pay weeks",
                    trailing = "starting ${state.settings.payoutDay.name.lowercase().replaceFirstChar { it.uppercase() }}",
                )
                Spacer(Modifier.height(8.dp))
                PanelCard(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        if (insights.isEmpty) {
                            Text(
                                "Log your first shift and this fills in: takings per pay week, your average night and where the money came from.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            WeekBars(insights)
                        }
                    }
                }
                if (rateTrend.hasReading) {
                    Spacer(Modifier.height(10.dp))
                    RateTrendCard(reading = rateTrend)
                }
                if (weekday.hasReading) {
                    Spacer(Modifier.height(10.dp))
                    WeekdayCard(reading = weekday)
                }
            }
        }

        item(key = "platform-breakdown") {
            ExpandablePanel(
                title = "Where it came from",
                summary = "${Money.format(insights.totalEarnedCents)} earned · " +
                    "gas ${Money.format(insights.gasCents)} · food ${Money.format(insights.foodCents)}",
            ) {
                PanelCard(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        PlatformSplit(insights)
                        Spacer(Modifier.height(14.dp))
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            StatTile("Gas", Money.format(insights.gasCents), Modifier.weight(1f))
                            StatTile("Food", Money.format(insights.foodCents), Modifier.weight(1f))
                            StatTile("Tolls", Money.format(insights.otherCents), Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(14.dp))
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                        Spacer(Modifier.height(12.dp))
                        PlatformEconomics(insights.platforms)
                    }
                }
            }
        }

        item(key = "night-performance") {
            ExpandablePanel(
                title = "Per-night results",
                summary = if (insights.isEmpty) {
                    "Averages and best night appear after you log shifts"
                } else {
                    "Avg ${Money.format(insights.averagePerNightCents)} gross · " +
                        "${Money.format(insights.netPerNightCents)} after gas & food"
                },
            ) {
                PanelCard(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            StatTile("Nights", "${insights.nightsWorked}", Modifier.weight(1f))
                            StatTile("Average", Money.format(insights.averagePerNightCents), Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            StatTile(
                                "Best night",
                                insights.bestNight?.let { Money.format(it.cents) } ?: "—",
                                Modifier.weight(1f),
                            )
                            StatTile(
                                "Tip: aim for",
                                Money.format(target.weekSummary.targetCents / target.weekSummary.nightsLeft.coerceAtLeast(1)),
                                Modifier.weight(1f),
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            StatTile(
                                "After gas & food",
                                Money.format(insights.netPerNightCents),
                                Modifier.weight(1f),
                            )
                            StatTile(
                                "Gas took",
                                "${(insights.gasShareOfGross * 100).roundToInt()}% of gross",
                                Modifier.weight(1f),
                            )
                        }
                        if (insights.hasWear) {
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                StatTile(
                                    "After the car",
                                    Money.format(insights.netAfterCarPerNightCents),
                                    Modifier.weight(1f),
                                )
                                StatTile(
                                    "Car wear",
                                    Money.format(insights.wearCents),
                                    Modifier.weight(1f),
                                )
                            }
                        }
                        val weakest = insights.weakestRate
                        if (weakest != null) {
                            Spacer(Modifier.height(12.dp))
                            // A long night with an ordinary gross hides here: fine on dollars, worst of
                            // the week per hour.
                            Text(
                                "Worst paid hour · ${Dates.short(weakest.date)} at " +
                                    "${Money.format(weakest.perHourCents)}/hr over ${ShiftClock.short(weakest.minutes.toLong())}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        // The curve needs timed fares, not hours: a night logged fare by fare has an hour-by-hour
        // reading even when nobody ran the clock.
        if (!hours.isEmpty || state.shifts.any { it.timedFares.isNotEmpty() }) {
            item(key = "clock-analysis") {
                ExpandablePanel(
                    title = "By the clock",
                    summary = "Hourly earnings and the point the night slowed down",
                ) {
                    if (!hours.isEmpty) {
                        HoursCard(
                            hours = hours,
                            currentStartHour = state.settings.shiftStartHour,
                            onUseStartHour = { hour ->
                                actions.setShiftStartHour(hour)
                                onMessage("Nights now start at ${Hours.label(hour)}")
                            },
                        )
                    }
                    val curve = remember(state) { NightCurve.read(state) }
                    if (curve.hasReading) {
                        if (!hours.isEmpty) Spacer(Modifier.height(8.dp))
                        NightCurveCard(reading = curve)
                    }
                }
            }
        }

        if (idle.hasReading) {
            item(key = "idle-analysis") {
                ExpandablePanel(
                    title = "Time that paid nothing",
                    summary = "${idle.idleLabel ?: "No idle time"} idle · " +
                        "${idle.measurableNights} nights measured",
                ) {
                    IdleCard(reading = idle)
                }
            }
        }

        if (allowance.hasReading) {
            item(key = "night-costs") {
                ExpandablePanel(
                    title = "Gas & food",
                    summary = "Actual ${Money.format(allowance.actualPerNightCents)}/night · " +
                        "planned ${Money.format(allowance.plannedPerNightCents)}",
                ) {
                    AllowanceCard(allowance)
                }
            }
        }

        if (miles.loggedTenths > 0) {
            item(key = "car-details") {
                ExpandablePanel(
                    title = "The car",
                    summary = if (miles.hasReading) {
                        "${Coach.tenthsToMiles(miles.loggedTenths)} mi logged · " +
                            "${(miles.paidShare * 100).roundToInt()}% offer-paid"
                    } else {
                        "${Coach.tenthsToMiles(miles.loggedTenths)} mi logged · log offers for paid-mile share"
                    },
                ) {
                    PanelCard(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(16.dp)) {
                            Text("Business miles", style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                StatTile(
                                    "Logged",
                                    "${Coach.tenthsToMiles(miles.loggedTenths)} mi",
                                    Modifier.weight(1f),
                                )
                                StatTile(
                                    "Nights with miles",
                                    "${state.shifts.count { it.milesTenths > 0 }}",
                                    Modifier.weight(1f),
                                )
                            }
                            if (miles.hasReading) {
                                Spacer(Modifier.height(12.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    StatTile(
                                        "Paid miles",
                                        "${Coach.tenthsToMiles(miles.paidTenths)} mi",
                                        Modifier.weight(1f),
                                    )
                                    StatTile(
                                        "Deadhead",
                                        "${Coach.tenthsToMiles(miles.deadheadTenths)} mi",
                                        Modifier.weight(1f),
                                    )
                                }
                                if (mileRevenueCents > 0L && mileCostCents > 0L) {
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        "A mile paid ${Money.format(mileRevenueCents)} and cost " +
                                            "${Money.format(mileCostCents)} — " +
                                            "${Money.format((mileRevenueCents - mileCostCents).coerceAtLeast(0L))} " +
                                            "kept.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                Spacer(Modifier.height(10.dp))
                                GaugeBar(
                                    progress = miles.paidShare,
                                    label = "Share of miles an accepted offer paid for",
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "${(miles.paidShare * 100).roundToInt()}% of your miles were on an " +
                                        "accepted offer, from ${miles.acceptedOffers} " +
                                        "offer${if (miles.acceptedOffers == 1) "" else "s"} you logged.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                if (miles.offersExceedLog) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "The accepted offers add up to more miles than the nights record, so " +
                                            "some nights are missing their miles and the share is a floor.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = if (miles.hasReading) {
                                    "Paid miles are the trips the offers show; the rest is the pickup leg " +
                                        "and the drive home. Fuel money stays on the fill-up log."
                                } else {
                                    "These are the miles you typed on a night. Log an offer you accepted and " +
                                        "the paid share fills in. Fuel money stays on the fill-up log."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }


    }

    receipt?.let { shift ->
        NightReceiptDialog(
            shift = shift,
            onDismiss = { receipt = null },
            onEdit = {
                receipt = null
                editing = shift
            },
            onDelete = {
                receipt = null
                actions.deleteShift(shift.id)
                onUndo("Night deleted", { actions.logShift(shift) })
            },
            wearPerMileCents = wearPerMile,
        )
    }

    editing?.let { shift ->
        ShiftDialog(
            initial = shift,
            defaultDate = Dates.parse(shift.date) ?: target.today,
            state = state,
            onDismiss = { editing = null },
            onSubmit = { updated ->
                actions.updateShift(updated)
                editing = null
                onMessage("Night updated")
            },
        )
    }

    loggingDate?.let { date ->
        ShiftDialog(
            initial = null,
            defaultDate = date,
            state = state,
            onDismiss = { loggingDate = null },
            onSubmit = { shift ->
                actions.logShift(shift)
                loggingDate = null
                val logged = Dates.parse(shift.date)?.let { Dates.short(it) } ?: shift.date
                onMessage("Night logged · $logged")
            },
        )
    }
}

/**
 * This pay week read against the one before. Every other card describes the present; this is the
 * only one that says whether the present is getting better.
 */
@Composable
private fun CompareCard(compare: WeekCompare) {
    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("What changed", style = MaterialTheme.typography.titleMedium)
            Text(
                compare.headline,
                style = MaterialTheme.typography.bodySmall,
                color = when {
                    compare.improved > compare.worsened -> MaterialTheme.colorScheme.primary
                    compare.worsened > compare.improved -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            // One empty week is not a trend, and rows of zeroes read as a bad week rather than as
            // a week with nothing logged yet.
            if (!compare.comparable) {
                if (!compare.previous.isEmpty) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Log a night this week and the comparison fills in.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                return@Column
            }
            Spacer(Modifier.height(8.dp))
            compare.changes.forEach { change ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(change.label, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "last week ${change.before}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(change.now, style = MaterialTheme.typography.titleSmall)
                        Text(
                            change.delta,
                            style = MaterialTheme.typography.bodySmall,
                            color = when (change.better) {
                                true -> MaterialTheme.colorScheme.primary
                                false -> MaterialTheme.colorScheme.error
                                null -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }
        }
    }
}

/** One night in the log: the headline figures, tappable for the whole receipt. */
@Composable
private fun NightRow(shift: Shift, floorCents: Long, onOpen: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                Dates.parse(shift.date)?.let { Dates.short(it) } ?: shift.date,
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = buildString {
                    append(
                        shift.gigAccountsOn
                            .mapNotNull { platform ->
                                shift.earningsFor(platform).takeIf { it > 0L }
                                    ?.let { "${platform.label} ${Money.format(it)}" }
                            }
                            .ifEmpty { listOf("Uber ${Money.format(shift.uberCents)}") }
                            .joinToString(" · "),
                    )
                    if (shift.tipsCents > 0L) append(" · tips ${Money.format(shift.tipsCents)}")
                    if (shift.otherCents > 0L) append(" · tolls ${Money.format(shift.otherCents)}")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (shift.minutes > 0) {
                val grade = NightFloor.grade(shift.earningsCents, shift.minutes, floorCents)
                Text(
                    "${ShiftClock.short(shift.minutes.toLong())} on the clock · " +
                        "${Money.format(shift.perHourCents)}/hr" +
                        if (grade?.below == true) {
                            " · under your ${Money.format(grade.floorCents)} floor"
                        } else {
                            ""
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (grade?.below == true) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.primary,
                )
            }
        }
        Text(
            Money.format(shift.earningsCents),
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

@Composable
private fun WeekTimeline(
    state: AppState,
    today: java.time.LocalDate,
    onLog: (java.time.LocalDate) -> Unit,
) {
    val start = Dates.payWeekStart(today, state.settings.payoutDay)
    val rows = (0L..6L).map { offset ->
        val date = start.plusDays(offset)
        val key = Dates.key(date)
        val shift = state.shifts.firstOrNull { it.date == key }
        val scheduled = date.dayOfWeek in state.settings.drivingDays || key in state.drivenAnyway
        val status = when {
            shift != null && !shift.costOnly -> "Logged"
            shift?.costOnly == true -> "Costs logged"
            key in state.skipped -> "Skipped"
            key in state.timeOff -> "Planned off"
            !scheduled -> "Off"
            date.isAfter(today) -> "Planned"
            date == today -> "Tonight"
            else -> "Missing log"
        }
        date to status
    }
    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("This pay week", style = MaterialTheme.typography.titleMedium)
            Text(
                "Logged, skipped, planned-off, and nights that still need a log. Tap a missing, " +
                    "planned or tonight row to log that night.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            rows.forEachIndexed { index, (date, status) ->
                // A gap or a planned night opens the shift form for that date, so it can be closed
                // where the driver sees it. Logged and skipped rows stay plain text.
                val canLog = status == "Missing log" || status == "Planned" || status == "Tonight"
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (canLog) {
                                Modifier.clickable(
                                    role = Role.Button,
                                    onClickLabel = "Log shift",
                                ) { onLog(date) }
                            } else {
                                Modifier
                            },
                        )
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        Dates.short(date),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        status,
                        style = MaterialTheme.typography.bodySmall,
                        color = when (status) {
                            "Logged" -> MaterialTheme.colorScheme.primary
                            "Missing log" -> MaterialTheme.colorScheme.error
                            "Tonight" -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    if (canLog) {
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "Log",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                if (index < rows.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                }
            }
        }
    }
}

/**
 * Each platform read on its own: what it paid, what a night of it is worth, and — only when the
 * hours can be attributed to it — what an hour of it is worth. A night split between both apps has
 * no honest hourly split, so that line is left out rather than divided down the middle.
 */
@Composable
private fun PlatformEconomics(platforms: List<PlatformStat>) {
    val shown = platforms.filter { !it.isEmpty }
    if (shown.isEmpty()) {
        Text(
            "Log a shift and each platform's own numbers appear here.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    shown.forEach { stat ->
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "${stat.platform.label} · ${stat.nights} " +
                        "night${if (stat.nights == 1) "" else "s"}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = buildString {
                        append("${Money.format(stat.perNightCents)} a night")
                        if (stat.hasHours) {
                            append(" · ${Money.format(stat.perHourCents)}/hr")
                        } else {
                            append(" · hours shared with the other app")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(Money.format(stat.earnedCents), style = MaterialTheme.typography.titleMedium)
                stat.acceptancePercent?.let { percent ->
                    Text(
                        "$percent% of ${stat.offers} offers",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun IncomeHero(insights: Insights) {
    val hero = LocalHeroColors.current
    PanelCard(container = hero.container, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(24.dp)) {
            Text(
                "Net over ${insights.weeks.size} pay weeks",
                style = MaterialTheme.typography.labelSmall,
                color = hero.muted,
            )
            Spacer(Modifier.height(10.dp))
            MoneyFigure(cents = insights.netCents, color = hero.accent)
            Spacer(Modifier.height(4.dp))
            Text(
                "${Money.format(insights.totalEarnedCents)} earned · ${Money.format(insights.totalSpentCents)} gas & food",
                style = MaterialTheme.typography.bodySmall,
                color = hero.muted,
            )
            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = hero.content.copy(alpha = 0.12f))
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(
                    "Nights worked",
                    "${insights.nightsWorked}",
                    Modifier.weight(1f),
                    labelColor = hero.muted,
                    valueColor = hero.content,
                )
                StatTile(
                    "Average night",
                    Money.format(insights.averagePerNightCents),
                    Modifier.weight(1f),
                    labelColor = hero.muted,
                    valueColor = hero.content,
                )
            }
            val hours = insights.hoursLabel
            if (hours != null) {
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatTile(
                        "On the clock",
                        hours,
                        Modifier.weight(1f),
                        labelColor = hero.muted,
                        valueColor = hero.content,
                    )
                    StatTile(
                        "Paid per hour",
                        Money.format(insights.realisedPerHourCents),
                        Modifier.weight(1f),
                        labelColor = hero.muted,
                        valueColor = hero.accent,
                    )
                }
            }
        }
    }
}

/**
 * The week read as a closing statement. The engine already carries a short week into the next one;
 * this shows the arithmetic so the carry-over is a number on screen instead of a surprise.
 */
@Composable
private fun SettleUpCard(
    close: WeekClose,
    onSetDrivingDays: () -> Unit,
    onSaveClosingPoint: () -> Unit,
    onSaveStatement: () -> Unit,
) {
    PanelCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Settle up",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = if (close.closing) "Week closing" else "${close.daysLeft} days left",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                "${Dates.short(close.start)} – ${Dates.short(close.end)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile("Earned", Money.format(close.earnedCents), Modifier.weight(1f))
                StatTile("Net after gas & food", Money.format(close.netCents), Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
            GaugeBar(
                progress = Money.percent(close.netCents.coerceAtLeast(0L), close.targetCents),
                label = "How much of this week's target is earned",
            )
            Spacer(Modifier.height(8.dp))
            Text(close.headline, style = MaterialTheme.typography.titleSmall)
            Text(
                close.detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (close.carryCents > 0L) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "${Money.format(close.carryCents)} of an earlier week is riding on this one, " +
                        "spread over the nights that are left.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
            Spacer(Modifier.height(12.dp))
            // Shown even at $0.00: a week with no driving nights set asks nothing, and the
            // hint and the buttons below are exactly what the driver needs to fix that.
            Text(
                "Next week asks ${Money.format(close.nextWeekCents)}" +
                    if (close.nextWeekNights > 0) {
                        " over ${close.nextWeekNights} night${if (close.nextWeekNights == 1) "" else "s"} " +
                            "· ${Money.format(close.perNightNextCents)} a night" +
                            // The carried gap is only final once the week is over; before then the
                            // nights still left can still close it.
                            if (close.closing) ", gap included."
                            else " if the week closes as it stands."
                    } else {
                        "."
                    },
                style = MaterialTheme.typography.bodyMedium,
            )
            if (close.nextWeekNights == 0) {
                Text(
                    "No driving nights are set for next week yet. Set them in Settings → Shift & alerts.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(10.dp))
            // The card is where the week is read, so it is also where the next one is set.
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onSetDrivingDays, modifier = Modifier.weight(1f)) {
                    Text("Driving days", maxLines = 1)
                }
                OutlinedButton(onClick = onSaveClosingPoint, modifier = Modifier.weight(1f)) {
                    Text("Save a point", maxLines = 1)
                }
            }
            TextButton(onClick = onSaveStatement, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.ui_historyscreen_save_this_week_as_a))
            }
        }
    }
}

@Composable
private fun WeekBars(insights: Insights) {
    val primary = MaterialTheme.colorScheme.primary
    val faded = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
    val max = insights.weeks.maxOfOrNull { it.earnedCents }?.coerceAtLeast(1L) ?: 1L
    val current = insights.weeks.lastOrNull()?.start

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        insights.weeks.forEach { week ->
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = if (week.earnedCents == 0L) "—" else compactMoney(week.earnedCents),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier.fillMaxWidth().height(96.dp),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    val fraction = (week.earnedCents.toFloat() / max.toFloat()).coerceIn(0f, 1f)
                    if (fraction > 0f) {
                        Box(
                            Modifier
                                .fillMaxWidth(0.72f)
                                .fillMaxHeight(fraction)
                                .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 4.dp, bottomEnd = 4.dp))
                                .background(if (week.start == current) primary else faded),
                        )
                    } else {
                        Box(
                            Modifier
                                .fillMaxWidth(0.72f)
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(MaterialTheme.colorScheme.outlineVariant),
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = week.start.month.getDisplayName(DateTextStyle.SHORT, Locale.US) + " " + week.start.dayOfMonth,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (week.start == current) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outline
                    },
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun PlatformSplit(insights: Insights) {
    // The split follows the apps still switched on, not a fixed Uber/Lyft pair: a driver who only
    // runs delivery should not read two zero rows for apps they never open.
    val rows = insights.platforms.filter { it.earnedCents > 0L }.ifEmpty { insights.platforms }
    val total = rows.sumOf { it.earnedCents }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    row.platform.label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Text(Money.format(row.earnedCents), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    if (total <= 0L) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        )
    } else {
        Row(
            Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp)),
        ) {
            rows.forEachIndexed { index, row ->
                Box(
                    Modifier
                        .weight(row.earnedCents.toFloat().coerceAtLeast(0.001f))
                        .fillMaxHeight()
                        .background(
                            when (index) {
                                0 -> MaterialTheme.colorScheme.primary
                                1 -> MaterialTheme.colorScheme.secondary
                                2 -> MaterialTheme.colorScheme.tertiary
                                else -> MaterialTheme.colorScheme.outline
                            },
                        ),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            rows.joinToString(" · ") { row ->
                "${(row.earnedCents * 100 / total).toInt()}% ${row.platform.label}"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (insights.tipsCents > 0L) {
        Spacer(Modifier.height(8.dp))
        Text(
            "${Money.format(insights.tipsCents)} of that came from tips",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

/**
 * What the log is missing, and what each missing figure costs the readings that use it. Shown only
 * when something is missing: the card exists to flag a floor, not to congratulate.
 */
@Composable
private fun CoverageCard(reading: CoverageReading) {
    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("What the readings are missing", style = MaterialTheme.typography.titleMedium)
            Text(
                reading.headline,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            reading.gaps.forEach { gap ->
                Spacer(Modifier.height(10.dp))
                Text(
                    gap.title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.tertiary,
                )
                Text(gap.detail, style = MaterialTheme.typography.bodyMedium)
                Text(
                    gap.effect,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** $1,234.56 -> "$1.2k" so bar labels stay readable at six columns. */
private fun compactMoney(cents: Long): String {
    val dollars = cents / 100
    return when {
        dollars >= 100_000L -> "$${dollars / 100_000L}.${(dollars % 100_000L) / 10_000L}k"
        dollars >= 1_000L -> "$${dollars / 1_000L}.${(dollars % 1_000L) / 100L}k"
        else -> "$$dollars"
    }
}

/**
 * The night read by the clock: what the hours it started paid, and where in the night the money
 * actually landed. Both halves need the driver's own times — the start on a night, the time on a
 * fare — so the card says what is missing instead of guessing at a rate.
 */
@Composable
private fun HoursCard(
    hours: HourReading,
    currentStartHour: Int,
    onUseStartHour: (Int) -> Unit = {},
) {
    val best = hours.bestBand
    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("When the night pays", style = MaterialTheme.typography.titleMedium)
            Text(
                "Each start hour at what the nights that began then actually paid.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (hours.bands.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                hours.bands.forEach { band ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${Hours.label(band.hour)} starts",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "${band.nights} night${if (band.nights == 1) "" else "s"} · " +
                                ShiftClock.short(band.minutes.toLong()),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "${Money.format(band.perHourCents)}/hr",
                            style = MaterialTheme.typography.titleSmall,
                            color = if (band == best && hours.hasBands) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        )
                    }
                }
                val worst = hours.worstBand
                if (worst != null && best != null && worst.hour != best.hour) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${Hours.label(best.hour)} starts paid " +
                            "${Money.format(best.perHourCents - worst.perHourCents)}/hr more than " +
                            "${Hours.label(worst.hour)} starts.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                // The plan's start hour is what the forecast, the pace card and the reminders all read;
                // once a week's own nights say a different hour paid more, it becomes a setting change.
                if (best != null && best.hour != currentStartHour) {
                    Spacer(Modifier.height(4.dp))
                    OutlinedButton(onClick = { onUseStartHour(best.hour) }) {
                        Text("Start at ${Hours.label(best.hour)} instead")
                    }
                }
            }
            if (hours.hasFares) {
                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                Spacer(Modifier.height(10.dp))
                Text("Where the money landed", style = MaterialTheme.typography.titleSmall)
                hours.peakFareHour?.let { peak ->
                    Text(
                        "${Money.format(peak.cents)} of the timed fares came in the " +
                            "${Hours.label(peak.hour)} hour.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                val first = hours.firstFareHour
                val last = hours.lastFareHour
                if (first != null && last != null && first != last) {
                    Text(
                        "Fares ran from ${Hours.rangeLabel(first, last)} across " +
                            "${hours.timedFares} timed fare${if (hours.timedFares == 1) "" else "s"}.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (hours.bands.isEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Open a night and set its start time with the hours on the clock, and the hours " +
                        "that pay best appear here. A fare logged from the mount screen carries its " +
                        "own time and fills the second half.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * The plan against the habit. The allowance is what the target asks for each night; this is what
 * the nights actually cost, so a plan that has drifted is visible rather than silently absorbed.
 */
@Composable
private fun AllowanceCard(reading: AllowanceReading) {
    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("Allowance vs actual", style = MaterialTheme.typography.titleMedium)
            Text(
                "Your plan against the last ${reading.weeks} pay weeks, over ${reading.nights} " +
                    "worked night${if (reading.nights == 1) "" else "s"}.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(
                    "Planned a night",
                    Money.format(reading.plannedPerNightCents),
                    Modifier.weight(1f),
                )
                StatTile(
                    "Actually a night",
                    Money.format(reading.actualPerNightCents),
                    Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = if (reading.over) {
                    "${Money.format(reading.overPerNightCents)} a night over the plan — " +
                        "${Money.format(reading.overCents)} more than the allowance across those nights."
                } else {
                    "${Money.format(-reading.overPerNightCents)} a night under the plan, so the " +
                        "allowance is holding."
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (reading.over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile("Gas", Money.format(reading.actualGasCents), Modifier.weight(1f))
                StatTile("Food", Money.format(reading.actualFoodCents), Modifier.weight(1f))
                StatTile("Tolls", Money.format(reading.actualOtherCents), Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Tolls and parking count on the actual side only — they were never in the plan.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
