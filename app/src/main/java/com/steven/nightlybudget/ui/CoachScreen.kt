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

    // Messages and templates used inside click handlers and local helpers are resolved here so
    // they follow the current locale without reading resources from LocalContext in composition.
    val offerReadScreenshot = stringResource(R.string.ui_coachscreen_offer_read_screenshot)
    val offerReadPartialTemplate = stringResource(R.string.ui_coachscreen_offer_read_partial)
    val missingJoiner = stringResource(R.string.ui_coachscreen_missing_joiner)
    val couldNotRead = stringResource(R.string.ui_coachscreen_could_not_read)
    val filledFromCheck = stringResource(R.string.ui_coachscreen_filled_from_check)
    val offerDeleted = stringResource(R.string.ui_coachscreen_offer_deleted)
    val offerLogged = stringResource(R.string.ui_coachscreen_offer_logged)
    val importedOne = stringResource(R.string.ui_coachscreen_imported_one)
    val importedMany = stringResource(R.string.ui_coachscreen_imported_many)
    val importedReplaced = stringResource(R.string.ui_coachscreen_imported_replaced)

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
                offerReadScreenshot
            } else {
                String.format(
                    Locale.getDefault(),
                    offerReadPartialTemplate,
                    scanned.missing.joinToString(missingJoiner),
                )
            },
        )
    }

    suspend fun scanOffer(uri: Uri) {
        scanning = true
        val text = ScreenshotTextReader.read(context, uri)
        scanning = false
        if (text.isNullOrBlank()) {
            onMessage(couldNotRead)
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
                onMessage(couldNotRead)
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
        // A verdict before anything is saved: the driver types the ping's numbers and sees whether
        // it clears the floor, with the reason for each threshold. Logging stays optional.
        item(key = "offer-check") {
            OfferCheckCard(
                payout = checkPayout,
                miles = checkMiles,
                minutes = checkMinutes,
                pickup = checkPickup,
                onPayout = { value -> checkPayout = value },
                onMiles = { value -> checkMiles = value.filter { it.isDigit() || it == '.' } },
                onMinutes = { value -> checkMinutes = value.filter(Char::isDigit).take(3) },
                onPickup = { value -> checkPickup = value.filter(Char::isDigit).take(3) },
                policy = current,
                verdict = checkVerdict,
                canLog = checkOffer != null,
                onLog = {
                    checkOffer?.let { offer ->
                        draft = offer
                        draftNote = filledFromCheck
                        logging = true
                    }
                },
            )
        }

        item(key = "policy-header") {
            SectionHeader(
                text = stringResource(R.string.ui_coachscreen_offer_floor),
                trailing = if (advice.learning) {
                    stringResource(R.string.ui_coachscreen_rule_of_thumb)
                } else {
                    stringResource(R.string.ui_coachscreen_offers_count, advice.offersAnalysed)
                },
            )
        }

        item(key = "policy") { PolicyPanel(advice, state, current, actions, onMessage) }
        // The floor judged against what a mile costs, rather than only against other offers.
        item(key = "policy-breakeven") {
            BreakEvenCard(state = state, policy = current, today = target.today)
        }

        item(key = "hero") { ForecastHero(forecast, target, rateGap) }

        item(key = "model-details") {
            ExpandablePanel(
                title = stringResource(R.string.ui_coachscreen_forecast_details),
                summary = forecastDetailsSummary(forecast),
            ) {
                ModelPanel(forecast)
            }
        }

        item(key = "gemini") {
            GeminiCoachCard(
                state = state,
                target = target,
                coachState = geminiState,
                requestScope = geminiScope,
            )
        }

        item(key = "offers-header") {
            SectionHeader(
                text = stringResource(R.string.ui_coachscreen_offers_logged),
                trailing = if (scanning) {
                    stringResource(R.string.ui_coachscreen_reading_screenshot)
                } else {
                    "${stats.total}"
                },
            )
        }

        if (scanning) {
            item(key = "offers-scanning") {
                InlineLoading(stringResource(R.string.ui_coachscreen_reading_screenshot_body))
            }
        }

        if (stats.total == 0) {
            item(key = "offers-empty") { EmptyOffers(onLog = logManually, onScan = scanScreenshot) }
        } else {
            item(key = "offers-stats") { OfferStatsPanel(stats, onLog = logManually, onScan = scanScreenshot) }
            if (backhaul.hasReading || tripMix.hasReading) {
                item(key = "offers-trip-patterns") {
                    ExpandablePanel(
                        title = stringResource(R.string.ui_coachscreen_trip_patterns_title),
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
                        onUndo(offerDeleted, { actions.logOffer(offer) })
                    },
                )
            }
            if (olderOffers.isNotEmpty()) {
                item(key = "offers-older") {
                    ExpandablePanel(
                        title = stringResource(R.string.ui_coachscreen_older_offers),
                        summary = stringResource(
                            if (olderOffers.size == 1) R.string.ui_coachscreen_older_offers_one
                            else R.string.ui_coachscreen_older_offers_many,
                            olderOffers.size,
                        ),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            olderOffers.forEach { offer ->
                                OfferRow(
                                    offer = offer,
                                    policy = current,
                                    onDelete = {
                                        actions.deleteOffer(offer.id)
                                        onUndo(offerDeleted, { actions.logOffer(offer) })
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
                if (!actions.saveAction { actions.logOffer(offer) }) return@OfferDialog
                logging = false
                draft = null
                draftNote = null
                onMessage(offerLogged)
            },
        )
    }

    sharedText?.let { text ->
        AlertDialog(
            onDismissRequest = { sharedText = null },
            title = { Text(stringResource(R.string.ui_coachscreen_what_was_shared)) },
            text = {
                Text(
                    stringResource(R.string.ui_coachscreen_shared_intro),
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
            onImport = saveImport@ { plan ->
                val saved = actions.importShifts(
                    plan.amends, plan.additions.map { it.toShift(newShiftId()) },
                )
                if (!saved) {
                    onMessage(com.steven.nightlybudget.domain.DomainText.t(
                        "Could not save the import. Check the nights and try again.",
                        "No se pudo guardar la importación. Revisa las noches e inténtalo de nuevo.",
                    ))
                    return@saveImport
                }
                earningsText = null
                val imported = String.format(
                    Locale.getDefault(),
                    if (plan.nights == 1) importedOne else importedMany,
                    plan.nights,
                )
                onMessage(
                    imported + if (plan.amends.isEmpty()) {
                        ""
                    } else {
                        String.format(Locale.getDefault(), importedReplaced, plan.amends.size)
                    },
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
                    text = stringResource(R.string.ui_coachscreen_week_forecast),
                    style = MaterialTheme.typography.labelSmall,
                    color = hero.accent,
                )
            }
            Spacer(Modifier.height(12.dp))
            MoneyFigure(cents = forecast.expectedWeekCents, color = hero.accent)
            Spacer(Modifier.height(4.dp))
            Text(
                text = when {
                    forecast.nightsLearned == 0 -> stringResource(
                        R.string.ui_coachscreen_no_nights_forecast,
                        forecast.remainingNights,
                    )
                    forecast.remainingNights > 0 -> stringResource(
                        if (forecast.remainingNights == 1) R.string.ui_coachscreen_projected_one
                        else R.string.ui_coachscreen_projected_many,
                        Dates.short(target.weekSummary.end),
                        forecast.remainingNights,
                    )
                    else -> stringResource(R.string.ui_coachscreen_logged_so_far)
                },
                style = MaterialTheme.typography.bodySmall,
                color = hero.muted,
            )
            if (forecast.nightsLearned > 0) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(
                        R.string.ui_coachscreen_likely_range,
                        Money.format(forecast.lowCents),
                        Money.format(forecast.highCents),
                        (forecast.confidence * 100).roundToInt(),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = hero.content,
                )
            }

            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = hero.content.copy(alpha = 0.12f))
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                HeroFigure(
                    stringResource(R.string.ui_coachscreen_target),
                    Money.format(target.weekSummary.targetCents),
                    hero,
                    Modifier.weight(1f),
                )
                HeroFigure(
                    stringResource(R.string.ui_coachscreen_per_night_needed),
                    Money.format(forecast.perNightNeededCents),
                    hero,
                    Modifier.weight(1f),
                )
            }
            if (forecast.neededPerHourCents > 0L) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(
                        R.string.ui_coachscreen_per_hour_shift,
                        Money.format(forecast.neededPerHourCents),
                        Coach.shiftHoursLabel(forecast.shiftMinutes),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = hero.muted,
                )
            }
            if (rateGap != null && rateGap.useful) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(
                        R.string.ui_coachscreen_promised_paid,
                        Money.format(rateGap.promisedPerHourCents),
                        Money.format(rateGap.deliveredPerHourCents),
                    ) + if (rateGap.gapCents > 0L) {
                        stringResource(
                            R.string.ui_coachscreen_hour_short,
                            Money.format(rateGap.gapCents),
                        )
                    } else {
                        stringResource(R.string.ui_coachscreen_offers_held)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = hero.muted,
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = when {
                    forecast.nightsLearned == 0 ->
                        stringResource(R.string.ui_coachscreen_plan_not_forecast)
                    target.weekSummary.targetCents == 0L ->
                        stringResource(R.string.ui_coachscreen_pure_tracking)
                    forecast.gapCents >= 0L -> stringResource(
                        R.string.ui_coachscreen_on_track,
                        Money.format(forecast.gapCents),
                    )
                    else -> stringResource(
                        R.string.ui_coachscreen_behind,
                        Money.format(-forecast.gapCents),
                    )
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
    KeyValueRow(
        stringResource(R.string.ui_coachscreen_typical_night),
        Money.format(forecast.typicalNightCents),
    )
    KeyValueRow(stringResource(R.string.ui_coachscreen_trend), trendLabel(forecast.trendPerNightCents))
    forecast.strongestDay?.let {
        KeyValueRow(stringResource(R.string.ui_coachscreen_strongest_night), dayLabel(it))
    }
    forecast.weakestDay?.let {
        KeyValueRow(stringResource(R.string.ui_coachscreen_thinnest_night), dayLabel(it))
    }
    KeyValueRow(
        stringResource(R.string.ui_coachscreen_confidence),
        stringResource(
            R.string.ui_coachscreen_percent,
            (forecast.confidence * 100).roundToInt(),
        ),
    )
    Spacer(Modifier.height(10.dp))
    GaugeBar(
        forecast.confidence,
        label = stringResource(R.string.ui_coachscreen_forecast_confidence),
    )
    Spacer(Modifier.height(10.dp))
    Text(
        text = forecast.basis,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun forecastDetailsSummary(forecast: Forecast): String = when {
    forecast.nightsLearned == 0 -> stringResource(R.string.ui_coachscreen_no_logged_nights_summary)
    forecast.learning -> stringResource(
        R.string.ui_coachscreen_learning_summary,
        forecast.nightsLearned,
    )
    else -> stringResource(
        R.string.ui_coachscreen_details_summary,
        forecast.nightsLearned,
        (forecast.confidence * 100).roundToInt(),
        trendLabel(forecast.trendPerNightCents),
    )
}

@Composable
private fun tripPatternSummary(
    backhaul: com.steven.nightlybudget.domain.BackhaulReading,
    tripMix: com.steven.nightlybudget.domain.TripMixReading,
): String {
    val tripMixLine = if (tripMix.hasReading) {
        val lengths = tripMix.rows.count { it.count > 0 }
        stringResource(R.string.ui_coachscreen_trip_mix_summary, tripMix.offers, lengths)
    } else {
        null
    }
    val backhaulLine = if (backhaul.hasReading) {
        stringResource(
            R.string.ui_coachscreen_backhaul_summary,
            backhaul.count,
            Money.format(backhaul.realPerMileCents),
        )
    } else {
        null
    }
    return listOfNotNull(tripMixLine, backhaulLine).joinToString(" · ")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PolicyPanel(
    advice: PolicyAdvice,
    state: AppState,
    current: Policy,
    actions: AppActions,
    onMessage: (String) -> Unit,
) {
    val floorUpdated = stringResource(R.string.ui_coachscreen_offer_floor_updated)
    PanelCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(
                    label = stringResource(R.string.ui_coachscreen_min_per_mile),
                    value = Money.format(advice.recommended.minPerMileCents),
                    modifier = Modifier.weight(1f),
                )
                StatTile(
                    label = stringResource(R.string.ui_coachscreen_min_per_hour),
                    value = Money.format(advice.recommended.minPerHourCents),
                    modifier = Modifier.weight(1f),
                )
                StatTile(
                    label = stringResource(R.string.ui_coachscreen_pickup),
                    value = stringResource(
                        R.string.ui_coachscreen_pickup_limit,
                        advice.recommended.maxPickupMinutes,
                    ),
                    modifier = Modifier.weight(1f),
                )
            }

            Spacer(Modifier.height(14.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
            Spacer(Modifier.height(12.dp))

            if (advice.offersAnalysed == 0) {
                Text(
                    text = stringResource(R.string.ui_coachscreen_no_offers_backtest),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                KeyValueRow(
                    label = stringResource(R.string.ui_coachscreen_recommended_floor),
                    value = stringResource(
                        R.string.ui_coachscreen_floor_rate,
                        Money.format(advice.recommendedPerHourCents),
                        (advice.recommendedAcceptanceRate * 100).roundToInt(),
                    ),
                    valueColor = MaterialTheme.colorScheme.primary,
                )
                KeyValueRow(
                    label = stringResource(R.string.ui_coachscreen_your_saved_floor),
                    value = stringResource(
                        R.string.ui_coachscreen_floor_rate,
                        Money.format(advice.currentPerHourCents),
                        (advice.currentAcceptanceRate * 100).roundToInt(),
                    ),
                )
            }

            Spacer(Modifier.height(8.dp))
            advice.reasons.forEach { reason ->
                Text(
                    text = stringResource(R.string.ui_coachscreen_reason_bullet, reason),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }

            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    actions.applyOfferPolicy(advice.recommended)
                    onMessage(floorUpdated)
                },
                enabled = advice.recommended != current,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    if (advice.recommended == current) {
                        stringResource(R.string.ui_coachscreen_floor_applied)
                    } else {
                        stringResource(R.string.ui_coachscreen_apply_recommendation)
                    },
                )
            }

            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.ui_coachscreen_how_picky),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.ui_coachscreen_picky_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (40..90 step 10).forEach { percent ->
                    FilterChip(
                        selected = state.settings.minAcceptancePercent == percent,
                        onClick = { actions.setMinAcceptancePercent(percent) },
                        label = { Text(stringResource(R.string.ui_coachscreen_percent, percent)) },
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.ui_coachscreen_auto_accept),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = stringResource(R.string.ui_coachscreen_auto_accept_note),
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
                    stringResource(R.string.ui_dialogs_accepted),
                    stringResource(
                        R.string.ui_coachscreen_percent,
                        (stats.acceptanceRate * 100).roundToInt(),
                    ),
                    Modifier.weight(1f),
                )
                StatTile(
                    stringResource(R.string.ui_coachscreen_stat_taken),
                    stringResource(
                        R.string.ui_coachscreen_per_hour,
                        Money.format(stats.acceptedPerHourCents),
                    ),
                    Modifier.weight(1f),
                )
                StatTile(
                    stringResource(R.string.ui_dialogs_declined),
                    stringResource(
                        R.string.ui_coachscreen_per_hour,
                        Money.format(stats.declinedPerHourCents),
                    ),
                    Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(
                    stringResource(R.string.ui_coachscreen_stat_earned),
                    Money.format(stats.earnedCents),
                    Modifier.weight(1f),
                )
                StatTile(
                    stringResource(R.string.ui_coachscreen_stat_distance),
                    stringResource(
                        R.string.ui_coachscreen_distance_value,
                        Coach.tenthsToMiles(stats.milesTenths),
                    ),
                    Modifier.weight(1f),
                )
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
            Text(
                stringResource(R.string.ui_coachscreen_empty_title),
                style = MaterialTheme.typography.titleSmall,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.ui_coachscreen_empty_body),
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
                    text = stringResource(
                        R.string.ui_coachscreen_distance_detail,
                        Coach.tenthsToMiles(offer.milesTenths),
                        offer.minutes,
                        offer.pickupMinutes,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(
                        R.string.ui_coachscreen_rate_pair,
                        Money.format(offer.perMileCents),
                        Money.format(offer.perHourCents),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (offer.hasReturnLeg) {
                    Text(
                        text = stringResource(
                            R.string.ui_coachscreen_return_leg,
                            Coach.tenthsToMiles(offer.returnMilesTenths),
                            Money.format(offer.realPerMileCents),
                            Money.format(offer.realPerHourCents),
                        ),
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
                FloorBadge(
                    if (offer.accepted) stringResource(R.string.ui_dialogs_accepted)
                    else stringResource(R.string.ui_dialogs_declined),
                    offer.accepted,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (clears) stringResource(R.string.ui_coachscreen_clears_floor)
                    else stringResource(R.string.ui_coachscreen_below_floor),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (clears) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = stringResource(R.string.ui_coachscreen_delete_offer),
                )
            }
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
            Text(
                stringResource(R.string.ui_coachscreen_check_offer),
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.ui_coachscreen_check_offer_intro),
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
                text = stringResource(
                    R.string.ui_coachscreen_your_floor,
                    Money.format(policy.minPerMileCents),
                    Money.format(policy.minPerHourCents),
                    policy.maxPickupMinutes,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            if (verdict == null) {
                Text(
                    text = stringResource(R.string.ui_coachscreen_check_prompt),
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
                        text = stringResource(R.string.ui_coachscreen_reason_bullet, reason),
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

@Composable
private fun trendLabel(centsPerNight: Long): String = when {
    centsPerNight == 0L -> stringResource(R.string.ui_coachscreen_flat)
    centsPerNight > 0L -> stringResource(
        R.string.ui_coachscreen_trend_up,
        Money.format(centsPerNight),
    )
    else -> stringResource(
        R.string.ui_coachscreen_trend_down,
        Money.format(centsPerNight),
    )
}

private fun dayLabel(day: DayOfWeek): String = day.getDisplayName(TextStyle.FULL, Locale.getDefault())
