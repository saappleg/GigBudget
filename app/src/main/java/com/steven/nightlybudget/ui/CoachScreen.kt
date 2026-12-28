package com.steven.nightlybudget.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import com.steven.nightlybudget.ui.icons.AppIcons as Icons
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.steven.nightlybudget.data.ScreenshotTextReader
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.Backhaul
import com.steven.nightlybudget.domain.Coach
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Forecast
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.Offer
import com.steven.nightlybudget.domain.OfferScanner
import com.steven.nightlybudget.domain.toShift
import com.steven.nightlybudget.domain.OfferStats
import com.steven.nightlybudget.domain.Policy
import com.steven.nightlybudget.domain.PolicyAdvice
import com.steven.nightlybudget.domain.QuickOfferCheck
import com.steven.nightlybudget.domain.QuickOfferVerdict
import com.steven.nightlybudget.domain.RateGap
import com.steven.nightlybudget.domain.TargetResult
import com.steven.nightlybudget.domain.TripMix
import com.steven.nightlybudget.ui.theme.HeroColors
import com.steven.nightlybudget.ui.theme.LocalHeroColors
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import com.steven.nightlybudget.R

/**
 * The coach: an on-device model that projects the rest of the pay week from logged nights and
 * searches the driver's own offers for the offer floor that paid best.
 */
@Composable
fun CoachScreen(
    state: AppState,
    target: TargetResult,
    actions: AppActions,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** What the chrome (app bar above, nav capsule below) covers, so the list can run under it. */
    chromePadding: PaddingValues = PaddingValues(),
    /** Reports a delete with an Undo action instead of stopping to confirm it. */
    onUndo: (String, () -> Unit) -> Unit = { text, _ -> onMessage(text) },
    /** An image shared into the app from Uber or Lyft's share sheet. */
    sharedImage: Uri? = null,
    onSharedImageHandled: () -> Unit = {},
    /** The second opinion's state, held above the tab so it survives a tab change. */
    geminiState: GeminiCoachState = remember { GeminiCoachState() },
    /** The scope a Gemini request runs in; null falls back to this screen's own scope. */
    geminiScope: CoroutineScope? = null,
) {
    val forecast = remember(state.shifts, state.settings.drivingDays, state.settings.payoutDay, target) {
        Coach.forecast(state, target)
    }
    val advice = remember(state.offers, state.settings, target) { Coach.advise(state, target) }
    val stats = remember(state.offers) { Coach.offerStats(state.offers) }
    val current = Policy(
        minPerMileCents = state.settings.minPerMileCents,
        minPerHourCents = state.settings.minPerHourCents,
        maxPickupMinutes = state.settings.maxPickupMinutes,
    )
    val backhaul = remember(state.offers, current) { Backhaul.read(state.offers, current) }
    val tripMix = remember(state.offers) { TripMix.read(state.offers) }
    // What the accepted offers promised against what the nights actually paid: the app's own advice
    // measured against the week it produced.
    val rateGap = remember(state.shifts, state.offers, target) { Coach.rateGap(state, target.today) }
    var logging by rememberSaveable { mutableStateOf(false) }
    var draft by remember { mutableStateOf<Offer?>(null) }
    // Where the offer draft came from: the screenshot wording stays the default, and the quick
    // check names itself instead of claiming a screenshot that was never read.
    var draftNote by remember { mutableStateOf<String?>(null) }
    var scanning by remember { mutableStateOf(false) }
    // A shared picture has no label on it: an offer card and an earnings summary are read the same
    // way and filed in different places, so the driver says which it is before anything is saved.
    var sharedText by remember { mutableStateOf<String?>(null) }
    var earningsText by remember { mutableStateOf<String?>(null) }
    // Quick check: typed numbers only, never saved until the driver opens the offer form.
    var checkPayout by rememberSaveable { mutableStateOf("") }
    var checkMiles by rememberSaveable { mutableStateOf("") }
    var checkMinutes by rememberSaveable { mutableStateOf("") }
    var checkPickup by rememberSaveable { mutableStateOf("") }

    val checkPayoutCents = if (checkPayout.isBlank()) null else Money.parseToCents(checkPayout)
    val checkMilesTenths = if (checkMiles.isBlank()) null else Coach.parseMilesToTenths(checkMiles)
    val checkMinutesValue = checkMinutes.trim().toIntOrNull()
    val checkPickupValue = checkPickup.trim().toIntOrNull() ?: 0
    val checkStarted = checkPayout.isNotBlank() || checkMiles.isNotBlank() || checkMinutes.isNotBlank()
    val checkVerdict = if (!checkStarted) null else QuickOfferCheck.evaluate(
        payoutCents = checkPayoutCents ?: 0L,
        milesTenths = checkMilesTenths ?: 0,
        minutes = checkMinutesValue ?: 0,
        pickupMinutes = checkPickupValue,
        policy = current,
    )
    val checkOffer = if (
        checkVerdict?.valid == true && checkPayoutCents != null && checkMilesTenths != null &&
        checkMinutesValue != null
    ) {
        Offer(
            id = "",
            date = Dates.key(defaultShiftDate(state)),
            platform = state.platforms().firstOrNull() ?: Account.UBER,
            payoutCents = checkPayoutCents,
            milesTenths = checkMilesTenths,
            minutes = checkMinutesValue,
            pickupMinutes = checkPickupValue,
            accepted = true,
        )
    } else null

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // An offer, read once and filed once: the picker and a share both land here instead of each
    // having its own copy of what to say about the screenshot.
    fun fileOffer(text: String) {
        val scanned = OfferScanner.parse(text)
        draft = scanned.toOffer(Dates.key(defaultShiftDate(state)))
        draftNote = null
        logging = true
        onMessage(
            if (scanned.complete) {
                "Offer read from the screenshot — check it"
            } else {
                "Read part of the offer — add ${scanned.missing.joinToString(" and ")}"
            },
        )
    }

    suspend fun scanOffer(uri: Uri) {
        scanning = true
        val text = ScreenshotTextReader.read(context, uri)
        scanning = false
        if (text.isNullOrBlank()) {
            onMessage("Could not read that screenshot")
            return
        }
        fileOffer(text)
    }

    val screenshotPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) scope.launch { scanOffer(uri) }
    }
    val scanScreenshot: () -> Unit = {
        screenshotPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    val logManually: () -> Unit = {
        draft = null
        logging = true
    }

    // Sharing from Uber or Lyft lands here with the image already in hand. The text is read once,
    // then the driver picks the path it belongs to.
    LaunchedEffect(sharedImage) {
        if (sharedImage != null) {
            scanning = true
            val text = ScreenshotTextReader.read(context, sharedImage)
            scanning = false
            onSharedImageHandled()
            if (text.isNullOrBlank()) {
                onMessage("Could not read that screenshot")
            } else {
                sharedText = text
            }
        }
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
        item(key = "gemini") {
            GeminiCoachCard(
                state = state,
                target = target,
                coachState = geminiState,
                requestScope = geminiScope,
            )
        }

        item(key = "hero") { ForecastHero(forecast, target, rateGap) }

        item(key = "policy-header") {
            SectionHeader(
                text = "Offer floor",
                trailing = if (advice.learning) "rule of thumb" else "${advice.offersAnalysed} offers",
            )
        }

        item(key = "policy") { PolicyPanel(advice, state, current, actions, onMessage) }
        // The floor judged against what a mile costs, rather than only against other offers.
        item(key = "policy-breakeven") {
            BreakEvenCard(state = state, policy = current, today = target.today)
        }

        // A verdict before anything is saved: the driver types the ping's numbers and sees whether
        // it clears the floor, with the reason for each threshold. Logging stays optional.
        item(key = "offer-check") {
            OfferCheckCard(
                payout = checkPayout,
                miles = checkMiles,
                minutes = checkMinutes,
                pickup = checkPickup,
                onPayout = { value -> checkPayout = value.filter { it.isDigit() || it == '.' } },
                onMiles = { value -> checkMiles = value.filter { it.isDigit() || it == '.' } },
                onMinutes = { value -> checkMinutes = value.filter(Char::isDigit).take(3) },
                onPickup = { value -> checkPickup = value.filter(Char::isDigit).take(3) },
                policy = current,
                verdict = checkVerdict,
                canLog = checkOffer != null,
                onLog = {
                    checkOffer?.let { offer ->
                        draft = offer
                        draftNote = "Filled from the offer check. Check the payout, miles and time before saving."
                        logging = true
                    }
                },
            )
        }

        item(key = "model-details") {
            ExpandablePanel(
                title = "Forecast details",
                summary = forecastDetailsSummary(forecast),
            ) {
                ModelPanel(forecast)
            }
        }

        item(key = "offers-header") {
            SectionHeader(
                text = "Offers logged",
                trailing = if (scanning) "reading screenshot" else "${stats.total}",
            )
        }

        if (scanning) {
            item(key = "offers-scanning") {
                InlineLoading("Reading the screenshot on this phone. Nothing is uploaded.")
            }
        }

        if (stats.total == 0) {
            item(key = "offers-empty") { EmptyOffers(onLog = logManually, onScan = scanScreenshot) }
        } else {
            item(key = "offers-stats") { OfferStatsPanel(stats, onLog = logManually, onScan = scanScreenshot) }
            if (backhaul.hasReading || tripMix.hasReading) {
                item(key = "offers-trip-patterns") {
                    ExpandablePanel(
                        title = "Trip length and empty miles",
                        summary = tripPatternSummary(backhaul, tripMix),
                    ) {
                        if (backhaul.hasReading) BackhaulCard(reading = backhaul)
                        if (tripMix.hasReading) TripMixCard(reading = tripMix)
                    }
                }
            }
            val recentOffers = state.offers.take(3)
            val olderOffers = state.offers.drop(3).take(7)
            items(items = recentOffers, key = { it.id }) { offer ->
                OfferRow(
                    offer = offer,
                    policy = current,
                    onDelete = {
                        actions.deleteOffer(offer.id)
                        onUndo("Offer deleted", { actions.logOffer(offer) })
                    },
                )
            }
            if (olderOffers.isNotEmpty()) {
                item(key = "offers-older") {
                    ExpandablePanel(
                        title = "Older offers",
                        summary = "${olderOffers.size} more saved offer${if (olderOffers.size == 1) "" else "s"}",
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            olderOffers.forEach { offer ->
                                OfferRow(
                                    offer = offer,
                                    policy = current,
                                    onDelete = {
                                        actions.deleteOffer(offer.id)
                                        onUndo("Offer deleted", { actions.logOffer(offer) })
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (logging) {
        OfferDialog(
            initial = null,
            draft = draft,
            draftNote = draftNote,
            defaultDate = defaultShiftDate(state),
            policy = current,
            platforms = state.platforms(),
            onDismiss = {
                logging = false
                draft = null
                draftNote = null
            },
            onSubmit = { offer ->
                actions.logOffer(offer)
                logging = false
                draft = null
                draftNote = null
                onMessage("Offer logged")
            },
        )
    }

    sharedText?.let { text ->
        AlertDialog(
            onDismissRequest = { sharedText = null },
            title = { Text(stringResource(R.string.ui_coachscreen_what_was_shared)) },
            text = {
                Text(
                    "An offer card and an earnings summary arrive the same way. Say which this is, " +
                        "so nothing is filed under the wrong app.",
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    fileOffer(text)
                    sharedText = null
                }) { Text(stringResource(R.string.ui_coachscreen_offer_card)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    earningsText = text
                    sharedText = null
                }) { Text(stringResource(R.string.ui_coachscreen_earnings)) }
            },
        )
    }

    earningsText?.let { text ->
        ImportEarningsDialog(
            today = target.today,
            platforms = state.platforms(),
            initialText = text,
            existing = state.shifts,
            onDismiss = { earningsText = null },
            onImport = { plan ->
                plan.amends.forEach(actions::updateShift)
                if (plan.additions.isNotEmpty()) {
                    actions.logShifts(plan.additions.map { it.toShift(newShiftId()) })
                }
                earningsText = null
                onMessage(
                    "Imported ${plan.nights} night${if (plan.nights == 1) "" else "s"}" +
                        if (plan.amends.isEmpty()) "" else " · ${plan.amends.size} replaced",
                )
            },
        )
    }

}

@Composable
private fun ForecastHero(
    forecast: Forecast,
    target: TargetResult,
    rateGap: RateGap? = null,
) {
    val hero = LocalHeroColors.current
    PanelCard(container = hero.container, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(hero.accent))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Week forecast · on-device model",
                    style = MaterialTheme.typography.labelSmall,
                    color = hero.accent,
                )
            }
            Spacer(Modifier.height(12.dp))
            MoneyFigure(cents = forecast.expectedWeekCents, color = hero.accent)
            Spacer(Modifier.height(4.dp))
            Text(
                text = when {
                    forecast.nightsLearned == 0 ->
                        "no nights logged yet · ${forecast.remainingNights} nights left to make the target"
                    forecast.remainingNights > 0 ->
                        "projected by ${Dates.short(target.weekSummary.end)} · ${forecast.remainingNights} " +
                            (if (forecast.remainingNights == 1) "night left" else "nights left")
                    else -> "logged so far this pay week · no nights left"
                },
                style = MaterialTheme.typography.bodySmall,
                color = hero.muted,
            )
            if (forecast.nightsLearned > 0) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Likely ${Money.format(forecast.lowCents)} – ${Money.format(forecast.highCents)} · " +
                        "${(forecast.confidence * 100).roundToInt()}% confidence",
                    style = MaterialTheme.typography.bodySmall,
                    color = hero.content,
                )
            }

            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = hero.content.copy(alpha = 0.12f))
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                HeroFigure("Target", Money.format(target.weekSummary.targetCents), hero, Modifier.weight(1f))
                HeroFigure("Per night needed", Money.format(forecast.perNightNeededCents), hero, Modifier.weight(1f))
            }
            if (forecast.neededPerHourCents > 0L) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "≈ ${Money.format(forecast.neededPerHourCents)}/hr over a " +
                        "${Coach.shiftHoursLabel(forecast.shiftMinutes)}-hour shift",
                    style = MaterialTheme.typography.bodySmall,
                    color = hero.muted,
                )
            }
            if (rateGap != null && rateGap.useful) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Accepted offers promised ${Money.format(rateGap.promisedPerHourCents)}/hr; " +
                        "the nights paid ${Money.format(rateGap.deliveredPerHourCents)}/hr" +
                        if (rateGap.gapCents > 0L) {
                            " · ${Money.format(rateGap.gapCents)} an hour short"
                        } else {
                            " · the offers held up"
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = hero.muted,
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = when {
                    forecast.nightsLearned == 0 ->
                        "Nothing to project yet, so this is your plan rather than a forecast."
                    target.weekSummary.targetCents == 0L -> "Nothing dated this week, so this is pure tracking."
                    forecast.gapCents >= 0L -> "On track: ${Money.format(forecast.gapCents)} above the week's target."
                    else -> "Behind: ${Money.format(-forecast.gapCents)} short if the rest of the week runs like the last eight."
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (forecast.gapCents >= 0L) hero.content else hero.accent,
            )
        }
    }
}

@Composable
private fun HeroFigure(label: String, value: String, hero: HeroColors, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = hero.muted)
        Spacer(Modifier.height(3.dp))
        Text(value, style = MaterialTheme.typography.titleMedium, color = hero.content)
    }
}

@Composable
private fun ModelPanel(forecast: Forecast) {
    KeyValueRow("Typical night", Money.format(forecast.typicalNightCents))
    KeyValueRow("Trend", trendLabel(forecast.trendPerNightCents))
    forecast.strongestDay?.let { KeyValueRow("Strongest night", dayLabel(it)) }
    forecast.weakestDay?.let { KeyValueRow("Thinnest night", dayLabel(it)) }
    KeyValueRow("Confidence", "${(forecast.confidence * 100).roundToInt()}%")
    Spacer(Modifier.height(10.dp))
    GaugeBar(forecast.confidence, label = "Forecast confidence")
    Spacer(Modifier.height(10.dp))
    Text(
        text = forecast.basis,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private fun forecastDetailsSummary(forecast: Forecast): String = when {
    forecast.nightsLearned == 0 -> "No logged nights yet · following the plan"
    forecast.learning -> "Learning from ${forecast.nightsLearned} logged nights"
    else -> "${forecast.nightsLearned} nights · ${(forecast.confidence * 100).roundToInt()}% confidence · " +
        trendLabel(forecast.trendPerNightCents)
}

private fun tripPatternSummary(
    backhaul: com.steven.nightlybudget.domain.BackhaulReading,
    tripMix: com.steven.nightlybudget.domain.TripMixReading,
): String = buildList {
    if (tripMix.hasReading) {
        val lengths = tripMix.rows.count { it.count > 0 }
        add("${tripMix.offers} offers · $lengths trip lengths")
    }
    if (backhaul.hasReading) {
        add("${backhaul.count} with return miles · ${Money.format(backhaul.realPerMileCents)}/mi after the drive back")
    }
}.joinToString(" · ")

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PolicyPanel(
    advice: PolicyAdvice,
    state: AppState,
    current: Policy,
    actions: AppActions,
    onMessage: (String) -> Unit,
) {
    PanelCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(
                    label = "Min $/mi",
                    value = Money.format(advice.recommended.minPerMileCents),
                    modifier = Modifier.weight(1f),
                )
                StatTile(
                    label = "Min $/hr",
                    value = Money.format(advice.recommended.minPerHourCents),
                    modifier = Modifier.weight(1f),
                )
                StatTile(
                    label = "Pickup",
                    value = "≤ ${advice.recommended.maxPickupMinutes} min",
                    modifier = Modifier.weight(1f),
                )
            }

            Spacer(Modifier.height(14.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
            Spacer(Modifier.height(12.dp))

            if (advice.offersAnalysed == 0) {
                Text(
                    text = "No offers logged yet, so there is nothing to backtest. The three numbers above come from tonight's plan.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                KeyValueRow(
                    label = "Recommended floor",
                    value = "${Money.format(advice.recommendedPerHourCents)}/hr · " +
                        "${(advice.recommendedAcceptanceRate * 100).roundToInt()}% taken",
                    valueColor = MaterialTheme.colorScheme.primary,
                )
                KeyValueRow(
                    label = "Your saved floor",
                    value = "${Money.format(advice.currentPerHourCents)}/hr · " +
                        "${(advice.currentAcceptanceRate * 100).roundToInt()}% taken",
                )
            }

            Spacer(Modifier.height(8.dp))
            advice.reasons.forEach { reason ->
                Text(
                    text = "— $reason",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }

            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    actions.applyOfferPolicy(advice.recommended)
                    onMessage("Offer floor updated")
                },
                enabled = advice.recommended != current,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (advice.recommended == current) "Floor applied" else "Apply recommendation")
            }

            Spacer(Modifier.height(16.dp))
            Text(
                text = "How picky should the coach be",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "It never recommends a floor that would take less than this share of your offers, so it cannot talk you into sitting idle.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (40..90 step 10).forEach { percent ->
                    FilterChip(
                        selected = state.settings.minAcceptancePercent == percent,
                        onClick = { actions.setMinAcceptancePercent(percent) },
                        label = { Text("$percent%") },
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Auto-accept above the floor", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "The rule for hands-free nights: anything clearing all three numbers runs. " +
                            "Gig Budget cannot tap accept inside Uber or Lyft — it keeps the rule and checks the offers you log against it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = state.settings.autoAcceptEnabled,
                    onCheckedChange = { actions.setAutoAcceptEnabled(it) },
                )
            }
        }
    }
}

@Composable
private fun OfferStatsPanel(stats: OfferStats, onLog: () -> Unit, onScan: () -> Unit) {
    PanelCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(
                    "Accepted",
                    "${(stats.acceptanceRate * 100).roundToInt()}%",
                    Modifier.weight(1f),
                )
                StatTile("Taken", "${Money.format(stats.acceptedPerHourCents)}/hr", Modifier.weight(1f))
                StatTile("Declined", "${Money.format(stats.declinedPerHourCents)}/hr", Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile("Earned", Money.format(stats.earnedCents), Modifier.weight(1f))
                StatTile("Distance", "${Coach.tenthsToMiles(stats.milesTenths)} mi", Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
            Button(onClick = onLog, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.ui_coachscreen_log_an_offer)) }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onScan, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.ui_coachscreen_scan_an_offer_screenshot))
            }
        }
    }
}

@Composable
private fun EmptyOffers(onLog: () -> Unit, onScan: () -> Unit) {
    PanelCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("No offers logged yet", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Screenshot the offer and let the coach read the payout, miles and minutes on " +
                    "this phone, or log it by hand. Eight offers is enough for the coach to stop " +
                    "guessing and search your own numbers.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            Button(onClick = onLog, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.ui_coachscreen_log_an_offer)) }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onScan, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.ui_coachscreen_scan_an_offer_screenshot))
            }
        }
    }
}

@Composable
private fun OfferRow(offer: Offer, policy: Policy, onDelete: () -> Unit) {
    // The same verdict as before for an offer with no return leg, and the honest one for the rest.
    val clears = Backhaul.clears(policy, offer)
    PanelCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = offer.platform.label + " · " +
                        (Dates.parse(offer.date)?.let { Dates.short(it) } ?: offer.date),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(2.dp))
                Text(Money.format(offer.payoutCents), style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "${Coach.tenthsToMiles(offer.milesTenths)} mi · ${offer.minutes} min · " +
                        "${offer.pickupMinutes} min pickup",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "${Money.format(offer.perMileCents)}/mi · ${Money.format(offer.perHourCents)}/hr",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (offer.hasReturnLeg) {
                    Text(
                        text = "with ${Coach.tenthsToMiles(offer.returnMilesTenths)} mi home: " +
                            "${Money.format(offer.realPerMileCents)}/mi · " +
                            "${Money.format(offer.realPerHourCents)}/hr",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (clears) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                FloorBadge(if (offer.accepted) "Accepted" else "Declined", offer.accepted)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (clears) "clears floor" else "below floor",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (clears) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                )
            }
            IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, contentDescription = "Delete offer") }
        }
    }
}

@Composable
private fun FloorBadge(text: String, accepted: Boolean) {
    val container: Color = if (accepted) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val content: Color = if (accepted) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(container)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelSmall, color = content)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OfferCheckCard(
    payout: String,
    miles: String,
    minutes: String,
    pickup: String,
    onPayout: (String) -> Unit,
    onMiles: (String) -> Unit,
    onMinutes: (String) -> Unit,
    onPickup: (String) -> Unit,
    policy: Policy,
    verdict: QuickOfferVerdict?,
    canLog: Boolean,
    onLog: () -> Unit,
) {
    PanelCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("Check an offer", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Type the numbers from the ping to see the verdict before you decide. " +
                    "Nothing is saved.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BudgetField(
                    value = payout,
                    onValueChange = onPayout,
                    label = { Text(stringResource(R.string.ui_coachscreen_payout)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                )
                BudgetField(
                    value = miles,
                    onValueChange = onMiles,
                    label = { Text(stringResource(R.string.ui_coachscreen_miles)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BudgetField(
                    value = minutes,
                    onValueChange = onMinutes,
                    label = { Text(stringResource(R.string.ui_coachscreen_total_minutes)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                BudgetField(
                    value = pickup,
                    onValueChange = onPickup,
                    label = { Text(stringResource(R.string.ui_coachscreen_pickup_min)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Your floor: ${Money.format(policy.minPerMileCents)}/mi · " +
                    "${Money.format(policy.minPerHourCents)}/hr · pickup ≤ ${policy.maxPickupMinutes} min",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            if (verdict == null) {
                Text(
                    text = "Enter payout, miles and total minutes to see the check.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    text = verdict.headline,
                    style = MaterialTheme.typography.titleSmall,
                    color = when {
                        !verdict.valid -> MaterialTheme.colorScheme.onSurfaceVariant
                        verdict.clearsFloor -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.error
                    },
                )
                verdict.reasons.forEach { reason ->
                    Text(
                        text = "— $reason",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            if (canLog) {
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = onLog, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.ui_coachscreen_log_this_offer))
                }
            }
        }
    }
}

private fun trendLabel(centsPerNight: Long): String = when {
    centsPerNight == 0L -> "Flat"
    centsPerNight > 0L -> "+${Money.format(centsPerNight)} a night"
    else -> "${Money.format(centsPerNight)} a night"
}

private fun dayLabel(day: DayOfWeek): String = day.getDisplayName(TextStyle.FULL, Locale.US)
