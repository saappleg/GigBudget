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
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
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
import com.steven.nightlybudget.domain.Kept
import com.steven.nightlybudget.domain.KeptReading
import com.steven.nightlybudget.domain.Mileage
import com.steven.nightlybudget.domain.ProFeature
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
    /** Sends the driver to the plans when a locked Pro option asks to be opened. */
    onOpenPro: () -> Unit = {},
    /** Reports a delete with an Undo action instead of stopping to confirm it. */
    onUndo: (String, () -> Unit) -> Unit = { text, _ -> onMessage(text) },
) {
    val insights = remember(state.shifts, state.settings.payoutDay, target.today) {
        Stats.compute(state, target.today)
    }
    // What the accounts kept over the same pay weeks, bills included: the hero must not read as
    // money still available when rent and the rest have already left.
    val kept = remember(state.activity, state.shifts, state.settings.payoutDay, target.today) {
        Kept.read(state, target.today)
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
    val weekStatementSaved = stringResource(R.string.ui_historyscreen_week_statement_saved)
    val weekStatementFailed = stringResource(R.string.ui_historyscreen_week_statement_failed)
    val closingPointSaved = stringResource(R.string.ui_historyscreen_closing_point_saved)
    val closingPointFailed = stringResource(R.string.ui_historyscreen_closing_point_failed)
    val nightDeleted = stringResource(R.string.ui_historyscreen_night_deleted)
    val nightUpdated = stringResource(R.string.ui_historyscreen_night_updated)
    val nightLoggedTemplate = stringResource(R.string.ui_historyscreen_night_logged)
    val nightsStartTemplate = stringResource(R.string.ui_historyscreen_nights_now_start)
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
        onMessage(if (ok) weekStatementSaved else weekStatementFailed)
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
        item(key = "hero") { IncomeHero(insights, kept) }

        item(key = "recent-header") {
            SectionHeader(
                text = stringResource(R.string.ui_historyscreen_nights),
                trailing = if (activePlatform == NightPlatform.ANY) {
                    stringResource(
                        R.string.ui_historyscreen_nights_label,
                        nights.size,
                        if (nights.size == 1) "" else "s",
                    )
                } else {
                    stringResource(
                        R.string.ui_historyscreen_nights_label_platform,
                        nights.size,
                        if (nights.size == 1) "" else "s",
                        activePlatform.label,
                    )
                },
            )
        }

        item(key = "night-filters") {
            PanelCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NightRange.entries.forEach { option ->
                            FilterChip(
                                selected = range == option,
                                onClick = { range = option },
                                label = {
                                    Text(
                                        when (option) {
                                            NightRange.ALL -> stringResource(R.string.ui_historyscreen_range_all)
                                            NightRange.WEEK -> stringResource(R.string.ui_historyscreen_range_week)
                                            NightRange.MONTH -> stringResource(R.string.ui_historyscreen_range_month)
                                        },
                                    )
                                },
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
                                    label = {
                                        Text(
                                            if (option == NightPlatform.ANY) {
                                                stringResource(R.string.ui_historyscreen_platform_any)
                                            } else {
                                                option.label
                                            },
                                        )
                                    },
                                )
                            }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.ui_historyscreen_tap_night),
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
                        stringResource(R.string.ui_historyscreen_no_nights_filtered)
                    } else {
                        stringResource(R.string.ui_historyscreen_no_nights_empty)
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
                    Text(
                        if (showAllNights) {
                            stringResource(R.string.ui_historyscreen_show_fewer)
                        } else {
                            stringResource(R.string.ui_historyscreen_show_all, nights.size)
                        },
                    )
                }
            }
        }
        item(key = "week-tools") {
            ExpandablePanel(
                title = stringResource(R.string.ui_historyscreen_week_overview),
                summary = insights.weeks.lastOrNull()?.let {
                    stringResource(
                        R.string.ui_historyscreen_week_overview_summary,
                        Money.format(it.earnedCents),
                        it.nights,
                    )
                } ?: stringResource(R.string.ui_historyscreen_week_overview_empty),
            ) {
                WeekTimeline(state, target.today) { loggingDate = it }
                Spacer(Modifier.height(10.dp))
                SettleUpCard(
                    close = SettleUp.of(state, target),
                    onSetDrivingDays = onOpenSettings,
                    onSaveClosingPoint = {
                        val saved = actions.saveRestorePoint("week-close")
                        onMessage(if (saved) closingPointSaved else closingPointFailed)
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
                        Text(
                            stringResource(R.string.ui_historyscreen_hand_it_to_someone),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            stringResource(R.string.ui_historyscreen_hand_it_to_someone_intro),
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
                title = stringResource(R.string.ui_historyscreen_pay_weeks_trends),
                summary = if (insights.isEmpty) {
                    stringResource(R.string.ui_historyscreen_pay_weeks_empty)
                } else {
                    stringResource(
                        R.string.ui_historyscreen_pay_weeks_summary,
                        insights.nightsWorked,
                        Money.format(insights.averagePerNightCents),
                    )
                },
            ) {
                SectionHeader(
                    text = stringResource(R.string.ui_historyscreen_pay_weeks),
                    trailing = stringResource(
                        R.string.ui_historyscreen_starting_on,
                        state.settings.payoutDay.name.lowercase().replaceFirstChar { it.uppercase() },
                    ),
                )
                Spacer(Modifier.height(8.dp))
                PanelCard(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        if (insights.isEmpty) {
                            Text(
                                stringResource(R.string.ui_historyscreen_first_shift_fills_in),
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
                title = stringResource(R.string.ui_historyscreen_where_it_came_from),
                summary = stringResource(
                    R.string.ui_historyscreen_where_summary,
                    Money.format(insights.totalEarnedCents),
                    Money.format(insights.gasCents),
                    Money.format(insights.foodCents),
                ),
            ) {
                PanelCard(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        PlatformSplit(insights)
                        Spacer(Modifier.height(14.dp))
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            StatTile(
                                stringResource(R.string.ui_historyscreen_gas),
                                Money.format(insights.gasCents),
                                Modifier.weight(1f),
                            )
                            StatTile(
                                stringResource(R.string.ui_historyscreen_food),
                                Money.format(insights.foodCents),
                                Modifier.weight(1f),
                            )
                            StatTile(
                                stringResource(R.string.ui_historyscreen_tolls),
                                Money.format(insights.otherCents),
                                Modifier.weight(1f),
                            )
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
                title = stringResource(R.string.ui_historyscreen_per_night_results),
                summary = if (insights.isEmpty) {
                    stringResource(R.string.ui_historyscreen_per_night_empty)
                } else {
                    stringResource(
                        R.string.ui_historyscreen_per_night_summary,
                        Money.format(insights.averagePerNightCents),
                        Money.format(insights.netPerNightCents),
                    )
                },
            ) {
                PanelCard(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            StatTile(
                                stringResource(R.string.ui_historyscreen_nights),
                                "${insights.nightsWorked}",
                                Modifier.weight(1f),
                            )
                            StatTile(
                                stringResource(R.string.ui_historyscreen_average),
                                Money.format(insights.averagePerNightCents),
                                Modifier.weight(1f),
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            StatTile(
                                stringResource(R.string.ui_historyscreen_best_night),
                                insights.bestNight?.let { Money.format(it.cents) } ?: "—",
                                Modifier.weight(1f),
                            )
                            StatTile(
                                stringResource(R.string.ui_historyscreen_tip_aim_for),
                                Money.format(target.weekSummary.targetCents / target.weekSummary.nightsLeft.coerceAtLeast(1)),
                                Modifier.weight(1f),
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            StatTile(
                                stringResource(R.string.ui_historyscreen_after_gas_food),
                                Money.format(insights.netPerNightCents),
                                Modifier.weight(1f),
                            )
                            StatTile(
                                stringResource(R.string.ui_historyscreen_gas_took),
                                stringResource(
                                    R.string.ui_historyscreen_percent_of_gross,
                                    (insights.gasShareOfGross * 100).roundToInt(),
                                ),
                                Modifier.weight(1f),
                            )
                        }
                        if (insights.hasWear) {
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                StatTile(
                                    stringResource(R.string.ui_historyscreen_after_the_car),
                                    Money.format(insights.netAfterCarPerNightCents),
                                    Modifier.weight(1f),
                                )
                                StatTile(
                                    stringResource(R.string.ui_historyscreen_car_wear),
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
                                stringResource(
                                    R.string.ui_historyscreen_worst_paid_hour,
                                    Dates.short(weakest.date),
                                    Money.format(weakest.perHourCents),
                                    ShiftClock.short(weakest.minutes.toLong()),
                                ),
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
                    title = stringResource(R.string.ui_historyscreen_by_the_clock),
                    summary = stringResource(R.string.ui_historyscreen_by_the_clock_summary),
                ) {
                    if (!hours.isEmpty) {
                        HoursCard(
                            hours = hours,
                            currentStartHour = state.settings.shiftStartHour,
                            onUseStartHour = { hour ->
                                actions.setShiftStartHour(hour)
                                onMessage(
                                    String.format(
                                        Locale.getDefault(),
                                        nightsStartTemplate,
                                        Hours.label(hour),
                                    ),
                                )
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
                    title = stringResource(R.string.ui_historyscreen_time_paid_nothing),
                    summary = stringResource(
                        R.string.ui_historyscreen_idle_summary,
                        idle.idleLabel ?: stringResource(R.string.ui_historyscreen_no_idle_time),
                        idle.measurableNights,
                    ),
                ) {
                    IdleCard(reading = idle)
                }
            }
        }

        if (allowance.hasReading) {
            item(key = "night-costs") {
                ExpandablePanel(
                    title = stringResource(R.string.ui_historyscreen_gas_food),
                    summary = stringResource(
                        R.string.ui_historyscreen_allowance_summary,
                        Money.format(allowance.actualPerNightCents),
                        Money.format(allowance.plannedPerNightCents),
                    ),
                ) {
                    AllowanceCard(allowance)
                }
            }
        }

        if (miles.loggedTenths > 0) {
            item(key = "car-details") {
                ExpandablePanel(
                    title = stringResource(R.string.ui_historyscreen_the_car),
                    summary = if (miles.hasReading) {
                        stringResource(
                            R.string.ui_historyscreen_car_summary_reading,
                            Coach.tenthsToMiles(miles.loggedTenths),
                            (miles.paidShare * 100).roundToInt(),
                        )
                    } else {
                        stringResource(
                            R.string.ui_historyscreen_car_summary_no_offers,
                            Coach.tenthsToMiles(miles.loggedTenths),
                        )
                    },
                ) {
                    PanelCard(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(16.dp)) {
                            Text(
                                stringResource(R.string.ui_historyscreen_business_miles),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                StatTile(
                                    stringResource(R.string.ui_historyscreen_logged),
                                    "${Coach.tenthsToMiles(miles.loggedTenths)} mi",
                                    Modifier.weight(1f),
                                )
                                StatTile(
                                    stringResource(R.string.ui_historyscreen_nights_with_miles),
                                    "${state.shifts.count { it.milesTenths > 0 }}",
                                    Modifier.weight(1f),
                                )
                            }
                            if (miles.hasReading) {
                                Spacer(Modifier.height(12.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    StatTile(
                                        stringResource(R.string.ui_historyscreen_paid_miles),
                                        "${Coach.tenthsToMiles(miles.paidTenths)} mi",
                                        Modifier.weight(1f),
                                    )
                                    StatTile(
                                        stringResource(R.string.ui_historyscreen_deadhead),
                                        "${Coach.tenthsToMiles(miles.deadheadTenths)} mi",
                                        Modifier.weight(1f),
                                    )
                                }
                                if (mileRevenueCents > 0L && mileCostCents > 0L) {
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        stringResource(
                                            R.string.ui_historyscreen_mile_paid_cost,
                                            Money.format(mileRevenueCents),
                                            Money.format(mileCostCents),
                                            Money.format(
                                                (mileRevenueCents - mileCostCents).coerceAtLeast(0L),
                                            ),
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                Spacer(Modifier.height(10.dp))
                                GaugeBar(
                                    progress = miles.paidShare,
                                    label = stringResource(R.string.ui_historyscreen_paid_share_label),
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    stringResource(
                                        R.string.ui_historyscreen_paid_share_line,
                                        (miles.paidShare * 100).roundToInt(),
                                        miles.acceptedOffers,
                                        if (miles.acceptedOffers == 1) "" else "s",
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                if (miles.offersExceedLog) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        stringResource(R.string.ui_historyscreen_offers_exceed_log),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = if (miles.hasReading) {
                                    stringResource(R.string.ui_historyscreen_paid_miles_explainer)
                                } else {
                                    stringResource(R.string.ui_historyscreen_typed_miles_explainer)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(12.dp))
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                            )
                            Spacer(Modifier.height(12.dp))
                            // The deduction is the Pro option. The driver sets the rate; the app
                            // never guesses a bracket or supplies one.
                            ProGate(
                                entitlements = state.settings.entitlements,
                                feature = ProFeature.MILEAGE_DEDUCTION,
                                onUpgrade = onOpenPro,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        stringResource(R.string.ui_historyscreen_mileage_deduction),
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                    Text(
                                        stringResource(R.string.ui_historyscreen_mileage_deduction_detail),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    val savedRate = state.settings.mileageRateCents
                                    var rateText by remember(savedRate) {
                                        mutableStateOf(if (savedRate > 0L) savedRate.toString() else "")
                                    }
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        listOf(0L, 65L, 67L, 70L).forEach { cents ->
                                            FilterChip(
                                                selected = savedRate == cents,
                                                onClick = { actions.setMileageRate(cents) },
                                                label = {
                                                    Text(
                                                        if (cents == 0L) {
                                                            stringResource(R.string.ui_historyscreen_mileage_off)
                                                        } else {
                                                            "${cents}¢"
                                                        },
                                                    )
                                                },
                                            )
                                        }
                                    }
                                    BudgetField(
                                        value = rateText,
                                        onValueChange = { raw ->
                                            val digits = raw.filter { it.isDigit() }.take(3)
                                            rateText = digits
                                            actions.setMileageRate(
                                                digits.toLongOrNull()?.coerceAtMost(500L) ?: 0L,
                                            )
                                        },
                                        label = {
                                            Text(stringResource(R.string.ui_historyscreen_cents_per_mile))
                                        },
                                        suffix = { Text("¢") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(
                                            keyboardType = KeyboardType.Number,
                                        ),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    val deductionCents = Mileage.deduction(
                                        miles.loggedTenths,
                                        savedRate,
                                    )
                                    if (savedRate > 0L) {
                                        KeyValueRow(
                                            stringResource(
                                                R.string.ui_historyscreen_deduction_at,
                                                savedRate,
                                            ),
                                            Money.format(deductionCents),
                                            MaterialTheme.colorScheme.primary,
                                        )
                                    } else {
                                        Text(
                                            stringResource(R.string.ui_historyscreen_mileage_off_hint),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Text(
                                        stringResource(R.string.ui_historyscreen_mileage_deduction_note),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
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
                onUndo(nightDeleted, { actions.logShift(shift) })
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
                if (!actions.saveAction { actions.updateShift(updated) }) return@ShiftDialog
                editing = null
                onMessage(nightUpdated)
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
                if (!actions.saveAction { actions.logShift(shift) }) return@ShiftDialog
                loggingDate = null
                val logged = Dates.parse(shift.date)?.let { Dates.short(it) } ?: shift.date
                onMessage(String.format(Locale.getDefault(), nightLoggedTemplate, logged))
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
            Text(
                stringResource(R.string.ui_historyscreen_what_changed),
                style = MaterialTheme.typography.titleMedium,
            )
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
                        stringResource(R.string.ui_historyscreen_log_night_compare),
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
                            stringResource(R.string.ui_historyscreen_last_week, change.before),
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
            val platformLine = shift.gigAccountsOn
                .mapNotNull { platform ->
                    shift.earningsFor(platform).takeIf { it > 0L }
                        ?.let { "${platform.label} ${Money.format(it)}" }
                }
                .ifEmpty {
                    listOf(
                        stringResource(
                            R.string.ui_historyscreen_uber_amount,
                            Money.format(shift.uberCents),
                        ),
                    )
                }
                .joinToString(" · ")
            val tipsSuffix = if (shift.tipsCents > 0L) {
                stringResource(
                    R.string.ui_historyscreen_tips_suffix,
                    Money.format(shift.tipsCents),
                )
            } else {
                ""
            }
            val tollsSuffix = if (shift.otherCents > 0L) {
                stringResource(
                    R.string.ui_historyscreen_tolls_suffix,
                    Money.format(shift.otherCents),
                )
            } else {
                ""
            }
            Text(
                text = platformLine + tipsSuffix + tollsSuffix,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (shift.minutes > 0) {
                val grade = NightFloor.grade(shift.earningsCents, shift.minutes, floorCents)
                Text(
                    stringResource(
                        R.string.ui_historyscreen_on_clock,
                        ShiftClock.short(shift.minutes.toLong()),
                        Money.format(shift.perHourCents),
                    ) + if (grade?.below == true) {
                        stringResource(
                            R.string.ui_historyscreen_under_floor,
                            Money.format(grade.floorCents),
                        )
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

private enum class WeekTimelineStatus {
    LOGGED, COSTS_LOGGED, SKIPPED, PLANNED_OFF, OFF, PLANNED, TONIGHT, MISSING_LOG
}

@Composable
private fun WeekTimeline(
    state: AppState,
    today: java.time.LocalDate,
    onLog: (java.time.LocalDate) -> Unit,
) {
    val start = Dates.payWeekStart(today, state.settings.payoutDay)
    val loggedLabel = stringResource(R.string.ui_historyscreen_status_logged)
    val costsLoggedLabel = stringResource(R.string.ui_historyscreen_status_costs_logged)
    val skippedLabel = stringResource(R.string.ui_historyscreen_status_skipped)
    val plannedOffLabel = stringResource(R.string.ui_historyscreen_status_planned_off)
    val offLabel = stringResource(R.string.ui_historyscreen_status_off)
    val plannedLabel = stringResource(R.string.ui_historyscreen_status_planned)
    val tonightLabel = stringResource(R.string.ui_historyscreen_status_tonight)
    val missingLogLabel = stringResource(R.string.ui_historyscreen_status_missing_log)
    val logShiftLabel = stringResource(R.string.ui_tonightscreen_log_shift)
    val rows = (0L..6L).map { offset ->
        val date = start.plusDays(offset)
        val key = Dates.key(date)
        val shift = state.shifts.firstOrNull { it.date == key }
        val scheduled = date.dayOfWeek in state.settings.drivingDays || key in state.drivenAnyway
        val status = when {
            shift != null && !shift.costOnly -> WeekTimelineStatus.LOGGED
            shift?.costOnly == true -> WeekTimelineStatus.COSTS_LOGGED
            key in state.skipped -> WeekTimelineStatus.SKIPPED
            key in state.timeOff -> WeekTimelineStatus.PLANNED_OFF
            !scheduled -> WeekTimelineStatus.OFF
            date.isAfter(today) -> WeekTimelineStatus.PLANNED
            date == today -> WeekTimelineStatus.TONIGHT
            else -> WeekTimelineStatus.MISSING_LOG
        }
        date to status
    }
    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                stringResource(R.string.ui_historyscreen_this_pay_week),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(R.string.ui_historyscreen_week_timeline_intro),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            rows.forEachIndexed { index, (date, status) ->
                // A gap or a planned night opens the shift form for that date, so it can be closed
                // where the driver sees it. Logged and skipped rows stay plain text.
                val canLog = status == WeekTimelineStatus.MISSING_LOG ||
                    status == WeekTimelineStatus.PLANNED || status == WeekTimelineStatus.TONIGHT
                val statusLabel = when (status) {
                    WeekTimelineStatus.LOGGED -> loggedLabel
                    WeekTimelineStatus.COSTS_LOGGED -> costsLoggedLabel
                    WeekTimelineStatus.SKIPPED -> skippedLabel
                    WeekTimelineStatus.PLANNED_OFF -> plannedOffLabel
                    WeekTimelineStatus.OFF -> offLabel
                    WeekTimelineStatus.PLANNED -> plannedLabel
                    WeekTimelineStatus.TONIGHT -> tonightLabel
                    WeekTimelineStatus.MISSING_LOG -> missingLogLabel
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (canLog) {
                                Modifier.clickable(
                                    role = Role.Button,
                                    onClickLabel = logShiftLabel,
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
                        statusLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = when (status) {
                            WeekTimelineStatus.LOGGED -> MaterialTheme.colorScheme.primary
                            WeekTimelineStatus.MISSING_LOG -> MaterialTheme.colorScheme.error
                            WeekTimelineStatus.TONIGHT -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    if (canLog) {
                        Spacer(Modifier.width(10.dp))
                        Text(
                            stringResource(R.string.ui_historyscreen_log),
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
            stringResource(R.string.ui_historyscreen_platform_economics_empty),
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
                    stringResource(
                        R.string.ui_historyscreen_platform_nights,
                        stat.platform.label,
                        stat.nights,
                        if (stat.nights == 1) "" else "s",
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = stringResource(
                        R.string.ui_historyscreen_a_night_amount,
                        Money.format(stat.perNightCents),
                    ) + if (stat.hasHours) {
                        stringResource(
                            R.string.ui_historyscreen_per_hour_suffix,
                            Money.format(stat.perHourCents),
                        )
                    } else {
                        stringResource(R.string.ui_historyscreen_hours_shared)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(Money.format(stat.earnedCents), style = MaterialTheme.typography.titleMedium)
                stat.acceptancePercent?.let { percent ->
                    Text(
                        stringResource(
                            R.string.ui_historyscreen_acceptance,
                            percent,
                            stat.offers,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun IncomeHero(insights: Insights, kept: KeptReading) {
    val hero = LocalHeroColors.current
    PanelCard(container = hero.container, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(24.dp)) {
            Text(
                stringResource(R.string.ui_historyscreen_kept_over_weeks, kept.weeks),
                style = MaterialTheme.typography.labelSmall,
                color = hero.muted,
            )
            Spacer(Modifier.height(10.dp))
            if (kept.historyIncomplete) {
                Text(
                    stringResource(R.string.ui_history_account_history_incomplete),
                    style = MaterialTheme.typography.titleMedium,
                    color = hero.content,
                )
                Text(
                    stringResource(R.string.ui_history_logged_earnings, Money.format(insights.totalEarnedCents)),
                    style = MaterialTheme.typography.bodySmall,
                    color = hero.muted,
                )
            } else {
                MoneyFigure(cents = kept.keptCents, color = hero.accent)
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(
                        R.string.ui_historyscreen_kept_line,
                        Money.format(kept.broughtInCents),
                        Money.format(kept.wentOutCents),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = hero.muted,
                )
            }
            Text(
                stringResource(R.string.ui_history_account_activity_note),
                style = MaterialTheme.typography.bodySmall,
                color = hero.muted,
            )
            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = hero.content.copy(alpha = 0.12f))
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(
                    stringResource(R.string.ui_historyscreen_nights_worked),
                    "${insights.nightsWorked}",
                    Modifier.weight(1f),
                    labelColor = hero.muted,
                    valueColor = hero.content,
                )
                StatTile(
                    stringResource(R.string.ui_historyscreen_average_night),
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
                        stringResource(R.string.ui_historyscreen_on_the_clock_label),
                        hours,
                        Modifier.weight(1f),
                        labelColor = hero.muted,
                        valueColor = hero.content,
                    )
                    StatTile(
                        stringResource(R.string.ui_historyscreen_paid_per_hour),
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
                    stringResource(R.string.ui_historyscreen_settle_up),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = if (close.closing) {
                        stringResource(R.string.ui_historyscreen_week_closing)
                    } else {
                        stringResource(R.string.ui_historyscreen_days_left, close.daysLeft)
                    },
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
                StatTile(
                    stringResource(R.string.ui_historyscreen_earned),
                    Money.format(close.earnedCents),
                    Modifier.weight(1f),
                )
                StatTile(
                    stringResource(R.string.ui_historyscreen_net_after_gas_food),
                    Money.format(close.netCents),
                    Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(12.dp))
            GaugeBar(
                progress = Money.percent(close.netCents.coerceAtLeast(0L), close.targetCents),
                label = stringResource(R.string.ui_historyscreen_week_target_earned),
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
                    stringResource(
                        R.string.ui_historyscreen_carry_riding,
                        Money.format(close.carryCents),
                    ),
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
                stringResource(R.string.ui_historyscreen_next_week_asks, Money.format(close.nextWeekCents)) +
                    if (close.nextWeekNights > 0) {
                        stringResource(
                            R.string.ui_historyscreen_next_week_over,
                            close.nextWeekNights,
                            if (close.nextWeekNights == 1) "" else "s",
                            Money.format(close.perNightNextCents),
                        ) +
                            // The carried gap is only final once the week is over; before then the
                            // nights still left can still close it.
                            stringResource(
                                if (close.closing) R.string.ui_historyscreen_next_week_gap_included
                                else R.string.ui_historyscreen_next_week_closes_as_is,
                            )
                    } else {
                        "."
                    },
                style = MaterialTheme.typography.bodyMedium,
            )
            if (close.nextWeekNights == 0) {
                Text(
                    stringResource(R.string.ui_historyscreen_no_next_week_nights),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(10.dp))
            // The card is where the week is read, so it is also where the next one is set.
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onSetDrivingDays, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.ui_historyscreen_driving_days), maxLines = 1)
                }
                OutlinedButton(onClick = onSaveClosingPoint, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.ui_historyscreen_save_a_point), maxLines = 1)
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
    val locale = LocalConfiguration.current.locales[0] ?: Locale.US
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
                    text = week.start.month.getDisplayName(DateTextStyle.SHORT, locale) + " " + week.start.dayOfMonth,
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
            stringResource(
                R.string.ui_historyscreen_tips_came_from,
                Money.format(insights.tipsCents),
            ),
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
            Text(
                stringResource(R.string.ui_historyscreen_readings_missing),
                style = MaterialTheme.typography.titleMedium,
            )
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
            Text(
                stringResource(R.string.ui_historyscreen_when_night_pays),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(R.string.ui_historyscreen_hours_intro),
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
                            text = stringResource(
                                R.string.ui_historyscreen_hour_starts,
                                Hours.label(band.hour),
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = stringResource(
                                R.string.ui_historyscreen_hours_band,
                                band.nights,
                                if (band.nights == 1) "" else "s",
                                ShiftClock.short(band.minutes.toLong()),
                            ),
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
                        stringResource(
                            R.string.ui_historyscreen_hours_compare,
                            Hours.label(best.hour),
                            Money.format(best.perHourCents - worst.perHourCents),
                            Hours.label(worst.hour),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                // The plan's start hour is what the forecast, the pace card and the reminders all read;
                // once a week's own nights say a different hour paid more, it becomes a setting change.
                if (best != null && best.hour != currentStartHour) {
                    Spacer(Modifier.height(4.dp))
                    OutlinedButton(onClick = { onUseStartHour(best.hour) }) {
                        Text(
                            stringResource(
                                R.string.ui_historyscreen_start_at_instead,
                                Hours.label(best.hour),
                            ),
                        )
                    }
                }
            }
            if (hours.hasFares) {
                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                Spacer(Modifier.height(10.dp))
                Text(
                    stringResource(R.string.ui_historyscreen_where_money_landed),
                    style = MaterialTheme.typography.titleSmall,
                )
                hours.peakFareHour?.let { peak ->
                    Text(
                        stringResource(
                            R.string.ui_historyscreen_peak_fare_hour,
                            Money.format(peak.cents),
                            Hours.label(peak.hour),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                val first = hours.firstFareHour
                val last = hours.lastFareHour
                if (first != null && last != null && first != last) {
                    Text(
                        stringResource(
                            R.string.ui_historyscreen_fares_range,
                            Hours.rangeLabel(first, last),
                            hours.timedFares,
                            if (hours.timedFares == 1) "" else "s",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (hours.bands.isEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.ui_historyscreen_hours_empty),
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
            Text(
                stringResource(R.string.ui_historyscreen_allowance_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(
                    R.string.ui_historyscreen_allowance_intro,
                    reading.weeks,
                    reading.nights,
                    if (reading.nights == 1) "" else "s",
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(
                    stringResource(R.string.ui_historyscreen_planned_a_night),
                    Money.format(reading.plannedPerNightCents),
                    Modifier.weight(1f),
                )
                StatTile(
                    stringResource(R.string.ui_historyscreen_actually_a_night),
                    Money.format(reading.actualPerNightCents),
                    Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = if (reading.over) {
                    stringResource(
                        R.string.ui_historyscreen_allowance_over,
                        Money.format(reading.overPerNightCents),
                        Money.format(reading.overCents),
                    )
                } else {
                    stringResource(
                        R.string.ui_historyscreen_allowance_under,
                        Money.format(-reading.overPerNightCents),
                    )
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (reading.over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(
                    stringResource(R.string.ui_historyscreen_gas),
                    Money.format(reading.actualGasCents),
                    Modifier.weight(1f),
                )
                StatTile(
                    stringResource(R.string.ui_historyscreen_food),
                    Money.format(reading.actualFoodCents),
                    Modifier.weight(1f),
                )
                StatTile(
                    stringResource(R.string.ui_historyscreen_tolls),
                    Money.format(reading.actualOtherCents),
                    Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.ui_historyscreen_tolls_parking_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
