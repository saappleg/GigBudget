package com.steven.nightlybudget.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sqrt

/** One logged night reduced to what the model needs. */
private data class NightSample(val date: LocalDate, val grossCents: Long)

/**
 * What the coach expects this pay week to bring in. [expectedWeekCents] is gross earnings
 * (Uber + Lyft) for the whole pay week, so it can be read against the week's target directly.
 */
data class Forecast(
    val nightsLearned: Int,
    val typicalNightCents: Long,
    val expectedWeekCents: Long,
    val lowCents: Long,
    val highCents: Long,
    /** Positive when the projection clears the week's target, negative when it falls short. */
    val gapCents: Long,
    val perNightNeededCents: Long,
    val remainingNights: Int,
    val trendPerNightCents: Long,
    val strongestDay: DayOfWeek?,
    val weakestDay: DayOfWeek?,
    /** 0..1, rising with the number of nights the model has seen. */
    val confidence: Float,
    val learning: Boolean,
    val basis: String,
    /** The shift length the plan was read against, in minutes. */
    val shiftMinutes: Int,
    /** What recent logged nights actually paid per worked hour. */
    val observedPerHourCents: Long,
    /** What [perNightNeededCents] works out to per hour over that shift. */
    val neededPerHourCents: Long,
)

/**
 * One night still ahead this pay week, read at the rate the driver's own weekdays have paid. A rest
 * day is included so the card can price a swap, not just describe the schedule.
 */
data class PlannedNight(
    val date: LocalDate,
    val expectedCents: Long,
    val scheduled: Boolean,
    val skipped: Boolean,
    /** Planned off in advance: on the list for its usual rate, never a night to swap onto. */
    val off: Boolean = false,
)

/** The nights left this week, ranked by what they usually pay, with the best swap to consider. */
data class WeekPlan(
    val nights: List<PlannedNight>,
    val learning: Boolean,
    val weakest: PlannedNight?,
    val alternative: PlannedNight?,
    val gainCents: Long,
    /** What the scheduled nights are expected to bring in together. */
    val expectedCents: Long,
) {
    val hasPlan: Boolean get() = nights.isNotEmpty()
    val hasSwap: Boolean get() = weakest != null && alternative != null && gainCents > 0L
}

/** Accepted offers read as a promise, and logged nights read as the delivery. */
data class RateGap(
    val promisedPerHourCents: Long,
    val deliveredPerHourCents: Long,
    val offeredMinutes: Int,
    val workedMinutes: Int,
) {
    val gapCents: Long get() = promisedPerHourCents - deliveredPerHourCents

    /** Both halves need evidence before the comparison says anything honest. */
    val useful: Boolean get() = promisedPerHourCents > 0L && deliveredPerHourCents > 0L
}

/**
 * The three numbers a driver checks before tapping accept. Kept as a value so the current settings
 * and a recommendation can be compared and applied as one unit.
 */
data class Policy(
    val minPerMileCents: Long,
    val minPerHourCents: Long,
    val maxPickupMinutes: Int,
) {
    fun accepts(offer: Offer): Boolean =
        offer.perMileCents >= minPerMileCents &&
            offer.perHourCents >= minPerHourCents &&
            offer.pickupMinutes <= maxPickupMinutes
}

data class OfferStats(
    val total: Int = 0,
    val accepted: Int = 0,
    val declined: Int = 0,
    val acceptanceRate: Float = 0f,
    val acceptedPerHourCents: Long = 0L,
    val acceptedPerMileCents: Long = 0L,
    val declinedPerHourCents: Long = 0L,
    val earnedCents: Long = 0L,
    val milesTenths: Int = 0,
)

/** A candidate floor and what it would have realised. */
private data class Scored(
    val policy: Policy,
    val perHourCents: Long,
    val accepted: Int,
)

data class PolicyAdvice(
    val recommended: Policy,
    /** Too little logged offer history to search, so the floor comes from the plan instead. */
    val learning: Boolean,
    val offersAnalysed: Int,
    /** Backtest of the saved settings over the logged offers. */
    val currentPerHourCents: Long,
    val currentAcceptanceRate: Float,
    /** Backtest of [recommended] over the same offers. */
    val recommendedPerHourCents: Long,
    val recommendedAcceptanceRate: Float,
    val reasons: List<String>,
)

/**
 * The app's on-device model. It never calls a network service and never sends a night, an offer or a
 * balance anywhere: both halves are small, explainable statistics over data already on the phone.
 *
 *  - The forecast averages logged nights by weekday, pulling thin weekdays toward the overall
 *    average so a single huge Friday cannot swing the week, then projects the nights still left.
 *  - The offer advice grid-searches minimum $/mile, minimum $/hour and maximum pickup time over the
 *    driver's own accepted and declined offers, and keeps the floor with the best realised $/hour
 *    that still accepts at least the driver's chosen share of offers.
 */
object Coach {
    const val MIN_OFFERS = 8
    const val MIN_ACCEPTED = 4
    const val HISTORY_DAYS = 56L
    const val MIN_NIGHTS_FOR_FORECAST = 4

    /** Bounds for the shift length the driver plans around. */
    const val MIN_SHIFT_MINUTES = 60
    const val MAX_SHIFT_MINUTES = 720

    /** Hours of logged shift time needed before the measured hourly rate replaces the plan's. */
    const val OBSERVED_MIN_MINUTES = 180L

    /**
     * The offer floor is never recommended above this per hour. Past it the bar mostly leaves good
     * offers on the table; a night that needs more is better solved with hours or nights.
     */
    const val MAX_HOUR_FLOOR_CENTS = 4_000L

    /** A weekday with no history is treated as if it had this many average nights. */
    private const val PRIOR_NIGHTS = 2.0

    /** Minutes of logged offers needed before a realised hourly rate is trusted at face value. */
    private const val RATE_SAMPLE_MINUTES = 300.0

    private val MILE_FLOORS = (60..360 step 10).map { it.toLong() }
    private val HOUR_FLOORS = (1200..4000 step 100).map { it.toLong() }
    private val PICKUP_CAPS = listOf(3, 5, 8, 10, 12, 15)

    fun forecast(state: AppState, target: TargetResult): Forecast {
        val today = target.today
        val samples = samplesOf(state, today)
        val overall = if (samples.isEmpty()) {
            0.0
        } else {
            samples.sumOf { it.grossCents }.toDouble() / samples.size
        }

        val counts = DayOfWeek.entries.associateWith { day -> samples.count { it.date.dayOfWeek == day } }
        val dayMean = dayMeans(samples, overall)

        val weekEnd = target.weekSummary.end
        val remaining = target.week.filter {
            it.isNight && !it.date.isBefore(today) && !it.date.isAfter(weekEnd)
        }
        val expectedRemaining = remaining.sumOf { dayMean.getValue(it.date.dayOfWeek) }
        val expectedWeek = target.weekSummary.earnedCents + expectedRemaining.roundToLong()

        val residuals = samples.map { it.grossCents - dayMean.getValue(it.date.dayOfWeek) }
        val sigma = if (residuals.size >= 2) {
            sqrt(residuals.sumOf { it * it } / residuals.size)
        } else {
            overall * 0.3
        }
        val band = if (remaining.isEmpty()) 0.0 else sigma * sqrt(remaining.size.toDouble())
        val expected = expectedWeek.coerceAtLeast(0L)
        val low = (expected - band.roundToLong()).coerceAtLeast(0L)
        val high = expected + band.roundToLong()

        val week = target.weekSummary
        val perNightNeeded = if (week.nightsLeft <= 0) 0L else {
            (week.stillNeededCents + week.nightsLeft - 1) / week.nightsLeft
        }
        val shift = shiftMinutes(state.settings)

        val observed = DayOfWeek.entries.filter { (counts[it] ?: 0) > 0 }
        val observedRate = observedPerHour(state, today)
        val strongest = if (observed.size >= 2) observed.maxByOrNull { dayMean.getValue(it) } else null
        val weakest = if (observed.size >= 2) observed.minByOrNull { dayMean.getValue(it) } else null

        return Forecast(
            nightsLearned = samples.size,
            typicalNightCents = overall.roundToLong(),
            expectedWeekCents = expected,
            lowCents = low,
            highCents = high,
            gapCents = expected - week.targetCents,
            perNightNeededCents = perNightNeeded,
            remainingNights = remaining.size,
            trendPerNightCents = trend(samples),
            strongestDay = strongest,
            weakestDay = weakest,
            confidence = samples.size / (samples.size + 4f),
            learning = samples.size < MIN_NIGHTS_FOR_FORECAST,
            basis = basis(samples.size, overall, strongest, weakest, dayMean),
            shiftMinutes = shift,
            neededPerHourCents = if (perNightNeeded <= 0L) 0L else perNightNeeded * 60L / shift,
            observedPerHourCents = observedRate.second,
        )
    }

    /**
     * What the accepted offers promised per hour against what the nights actually paid. The two are
     * worked out from the same kind of minutes, which is the only reason the gap means anything: it
     * is the difference between the ride the app told the driver to take and the night it produced.
     */
    fun rateGap(state: AppState, today: LocalDate = LocalDate.now()): RateGap {
        val accepted = state.offers.filter { it.accepted }
        val (minutes, delivered) = observedPerHour(state, today)
        return RateGap(
            promisedPerHourCents = weightedPerHour(accepted),
            deliveredPerHourCents = delivered,
            offeredMinutes = accepted.sumOf { it.minutes },
            workedMinutes = minutes,
        )
    }

    /**
     * The nights still ahead this pay week, ranked by what the driver's own weekdays have paid, and
     * the best swap on the table: the weakest scheduled night against a rest day that usually pays
     * more. It is the same day means the forecast uses, so the plan and the projection cannot
     * disagree about a Friday.
     */
    fun weekPlan(state: AppState, target: TargetResult): WeekPlan {
        val today = target.today
        val samples = samplesOf(state, today)
        val overall = if (samples.isEmpty()) 0.0 else {
            samples.sumOf { it.grossCents }.toDouble() / samples.size
        }
        val means = dayMeans(samples, overall)
        val weekEnd = target.weekSummary.end
        // Rest days are included on purpose: a swap can only be priced if the day being swapped to
        // is on the list, and a rest day that usually pays is exactly what makes the swap worth it.
        val remaining = target.week.filter {
            !it.date.isBefore(today) && !it.date.isAfter(weekEnd)
        }
        val nights = remaining.map { plan ->
            PlannedNight(
                date = plan.date,
                expectedCents = means.getValue(plan.date.dayOfWeek).roundToLong(),
                scheduled = plan.isNight,
                skipped = plan.isSkipped,
                off = plan.isOff,
            )
        }.sortedByDescending { it.expectedCents }
        val active = nights.filter { it.scheduled && !it.skipped }
        val weakest = active.minByOrNull { it.expectedCents }
        val alternative = if (weakest == null) {
            null
        } else {
            nights.filter { (!it.scheduled || it.skipped) && it.expectedCents > weakest.expectedCents }
                .maxByOrNull { it.expectedCents }
        }
        return WeekPlan(
            nights = nights,
            learning = samples.size < MIN_NIGHTS_FOR_FORECAST,
            weakest = weakest,
            alternative = alternative,
            gainCents = if (weakest != null && alternative != null) {
                alternative.expectedCents - weakest.expectedCents
            } else {
                0L
            },
            expectedCents = active.sumOf { it.expectedCents },
        )
    }

    fun offerStats(offers: List<Offer>): OfferStats {
        val accepted = offers.filter { it.accepted }
        val declined = offers.filterNot { it.accepted }
        val miles = accepted.sumOf { it.milesTenths }
        return OfferStats(
            total = offers.size,
            accepted = accepted.size,
            declined = declined.size,
            acceptanceRate = if (offers.isEmpty()) 0f else accepted.size.toFloat() / offers.size,
            acceptedPerHourCents = weightedPerHour(accepted),
            acceptedPerMileCents = if (miles <= 0) 0L else accepted.sumOf { it.payoutCents } * 10L / miles,
            declinedPerHourCents = weightedPerHour(declined),
            earnedCents = accepted.sumOf { it.payoutCents },
            milesTenths = offers.sumOf { it.milesTenths },
        )
    }

    fun advise(state: AppState, target: TargetResult): PolicyAdvice {
        val offers = state.offers
        val stats = offerStats(offers)
        val current = Policy(
            minPerMileCents = state.settings.minPerMileCents,
            minPerHourCents = state.settings.minPerHourCents,
            maxPickupMinutes = state.settings.maxPickupMinutes,
        )
        val currentRows = offers.filter { current.accepts(it) }
        val currentPerHour = scoredPerHour(state, target, currentRows)
        val currentRate = rate(currentRows.size, offers.size)

        val acceptedCount = offers.count { it.accepted }
        if (offers.size < MIN_OFFERS || acceptedCount < MIN_ACCEPTED) {
            val recommended = ruleOfThumb(state, target, stats)
            val recRows = offers.filter { recommended.accepts(it) }
            return PolicyAdvice(
                recommended = recommended,
                learning = true,
                offersAnalysed = offers.size,
                currentPerHourCents = currentPerHour,
                currentAcceptanceRate = currentRate,
                recommendedPerHourCents = scoredPerHour(state, target, recRows),
                recommendedAcceptanceRate = rate(recRows.size, offers.size),
                reasons = learningReasons(state, target, offers.size, acceptedCount),
            )
        }

        val floorPercent = state.settings.minAcceptancePercent.coerceIn(10, 100)
        val required = max(3, ceil(offers.size * floorPercent / 100.0).toInt())
        var best: Scored? = null

        for (mile in MILE_FLOORS) {
            for (hour in HOUR_FLOORS) {
                for (pickup in PICKUP_CAPS) {
                    val policy = Policy(mile, hour, pickup)
                    val rows = offers.filter { policy.accepts(it) }
                    if (rows.size < required) continue
                    val candidate = Scored(policy, scoredPerHour(state, target, rows), rows.size)
                    if (betterFloor(candidate, best)) best = candidate
                }
            }
        }

        val chosen = best?.policy
            ?: Policy(MILE_FLOORS.first(), HOUR_FLOORS.first(), PICKUP_CAPS.last())
        val recommended = if (chosen.minPerHourCents > MAX_HOUR_FLOOR_CENTS) {
            chosen.copy(minPerHourCents = MAX_HOUR_FLOOR_CENTS)
        } else {
            chosen
        }
        val recPerHour = best?.perHourCents ?: 0L
        val bestCount = best?.accepted ?: 0
        val recRate = rate(bestCount, offers.size)

        val reasons = buildList {
            add(
                DomainText.t(
                    "Best rate your own offers allow at a $floorPercent% acceptance floor: " +
                        "${Money.format(recPerHour)}/hr, taking $bestCount of ${offers.size}.",
                    "La mejor tarifa que permiten tus ofertas con un mínimo de aceptación de " +
                        "$floorPercent%: ${Money.format(recPerHour)}/hora, tomando $bestCount de " +
                        "${offers.size}.",
                ),
            )
            if (currentRows.isNotEmpty()) {
                val diff = recPerHour - currentPerHour
                val comparison = if (diff > 0L) {
                    DomainText.t(
                        "${Money.format(diff)}/hr below the recommendation on this sample.",
                        "${Money.format(diff)}/hora por debajo de la recomendación en esta muestra.",
                    )
                } else if (diff == 0L) {
                    DomainText.t(
                        "the same rate, so the saved numbers are already doing the work.",
                        "la misma tarifa, así que tus números guardados ya funcionan bien.",
                    )
                } else {
                    DomainText.t(
                        "${Money.format(-diff)}/hr better on this sample.",
                        "${Money.format(-diff)}/hora mejor en esta muestra.",
                    )
                }
                add(
                    DomainText.t(
                        "Your saved floor would have paid ${Money.format(currentPerHour)}/hr over " +
                            "${currentRows.size} offers — $comparison",
                        "Tu umbral guardado habría pagado ${Money.format(currentPerHour)}/hora en " +
                            "${currentRows.size} ofertas — $comparison",
                    ),
                )
            }
            if (recommended.minPerHourCents >= MAX_HOUR_FLOOR_CENTS) {
                add(
                    DomainText.t(
                        "The hourly floor stops at ${Money.format(MAX_HOUR_FLOOR_CENTS)}/hr: above that " +
                            "a bar mostly leaves good offers on the table, so a bigger night is better " +
                            "solved with hours or another shift.",
                        "El umbral por hora llega hasta ${Money.format(MAX_HOUR_FLOOR_CENTS)}/hora: más " +
                            "arriba, la barrera deja pasar pocas ofertas buenas, así que una noche más " +
                            "grande se resuelve mejor con horas o con otro turno.",
                    ),
                )
            }
            if (stats.declined > 0) {
                val declinedTail = if (stats.declinedPerHourCents < recPerHour) {
                    DomainText.t(
                        "Declining them protected your rate.",
                        "Rechazarlas protegió tu tarifa.",
                    )
                } else {
                    DomainText.t(
                        "Some of those were worth taking.",
                        "Algunas de esas valía la pena tomarlas.",
                    )
                }
                add(
                    DomainText.t(
                        "Offers you declined averaged ${Money.format(stats.declinedPerHourCents)}/hr. $declinedTail",
                        "Las ofertas que rechazaste promediaron ${Money.format(stats.declinedPerHourCents)}/hora. $declinedTail",
                    ),
                )
            }
            val (minutesOnClock, paidPerHour) = observedPerHour(state, target.today)
            if (minutesOnClock >= OBSERVED_MIN_MINUTES) {
                add(
                    DomainText.t(
                        "Your last ${minutesOnClock / 60}h on the clock paid " +
                            "${Money.format(paidPerHour)}/hr, so the floor is measured against what a " +
                            "night really pays rather than what the plan hopes for.",
                        "Tus últimas ${minutesOnClock / 60} h en el cronómetro pagaron " +
                            "${Money.format(paidPerHour)}/hora, así que el umbral se mide contra lo " +
                            "que una noche realmente paga, no contra lo que espera el plan.",
                    ),
                )
            }
            add(
                DomainText.t(
                    "Anything under all three numbers is the decline; auto-accept only above them.",
                    "Todo lo que quede por debajo de los tres números es rechazo; la aceptación automática solo aplica por encima.",
                ),
            )
        }

        return PolicyAdvice(
            recommended = recommended,
            learning = false,
            offersAnalysed = offers.size,
            currentPerHourCents = currentPerHour,
            currentAcceptanceRate = currentRate,
            recommendedPerHourCents = recPerHour,
            recommendedAcceptanceRate = recRate,
            reasons = reasons,
        )
    }

    /**
     * Ranks two feasible floors. The realised $/hour decides first. A flat tie means several
     * thresholds all kept the same best-paid offers, so the stricter floor wins: it is the number
     * that still held the acceptance floor while leaving the worst offers out.
     */
    private fun betterFloor(candidate: Scored, incumbent: Scored?): Boolean {
        if (incumbent == null) return true
        if (candidate.perHourCents != incumbent.perHourCents) {
            return candidate.perHourCents > incumbent.perHourCents
        }
        if (candidate.policy.minPerHourCents != incumbent.policy.minPerHourCents) {
            return candidate.policy.minPerHourCents > incumbent.policy.minPerHourCents
        }
        if (candidate.policy.minPerMileCents != incumbent.policy.minPerMileCents) {
            return candidate.policy.minPerMileCents > incumbent.policy.minPerMileCents
        }
        return candidate.policy.maxPickupMinutes < incumbent.policy.maxPickupMinutes
    }

    private fun learningReasons(
        state: AppState,
        target: TargetResult,
        offers: Int,
        accepted: Int,
    ): List<String> = buildList {
        val missing = when {
            offers < MIN_OFFERS -> DomainText.t(
                "Log ${MIN_OFFERS - offers} more offer${if (MIN_OFFERS - offers == 1) "" else "s"}",
                if (MIN_OFFERS - offers == 1) "Registra 1 oferta más"
                else "Registra ${MIN_OFFERS - offers} ofertas más",
            )
            else -> DomainText.t(
                "Accept ${MIN_ACCEPTED - accepted} more offer${if (MIN_ACCEPTED - accepted == 1) "" else "s"}",
                if (MIN_ACCEPTED - accepted == 1) "Acepta 1 oferta más"
                else "Acepta ${MIN_ACCEPTED - accepted} ofertas más",
            )
        }
        add(
            DomainText.t(
                "$missing and the coach switches from a rule of thumb to a search of your own numbers.",
                "$missing y el coach cambia de regla general a una búsqueda con tus propios números.",
            ),
        )
        val nightlyTarget = nightlyTarget(target)
        if (nightlyTarget > 0L) {
            val hours = shiftHoursLabel(shiftMinutes(state.settings))
            val shiftPhrase = if (hours == "1") "de 1 hora" else "de $hours horas"
            add(
                DomainText.t(
                    "For now the hourly floor comes from your plan: ${Money.format(nightlyTarget)} a night " +
                        "over your ${shiftLabel(state.settings)} shift, with pickup capped at " +
                        "${state.settings.maxPickupMinutes} min.",
                    "Por ahora, el umbral por hora sale de tu plan: ${Money.format(nightlyTarget)} por " +
                        "noche en tu turno $shiftPhrase, con recogida máxima de " +
                        "${state.settings.maxPickupMinutes} min.",
                ),
            )
        } else {
            add(
                DomainText.t(
                    "With no target set tonight, the floor falls back to a standard rideshare baseline.",
                    "Sin una meta definida para esta noche, el umbral vuelve a una base estándar de viajes.",
                ),
            )
        }
    }

    private fun ruleOfThumb(state: AppState, target: TargetResult, stats: OfferStats): Policy {
        val requiredHour = nightlyTarget(target) * 60.0 / shiftMinutes(state.settings)
        // A big catch-up night would otherwise read as a $100/hr bar and reject everything.
        val hour = max(1800L, roundTo(requiredHour.roundToLong(), 100L))
            .coerceAtMost(MAX_HOUR_FLOOR_CENTS)
        val mile = max(80L, roundTo(stats.acceptedPerMileCents.takeIf { it > 0L } ?: 120L, 10L))
        return Policy(
            minPerMileCents = mile,
            minPerHourCents = hour,
            maxPickupMinutes = state.settings.maxPickupMinutes.coerceIn(3, 15),
        )
    }

    private fun nightlyTarget(target: TargetResult): Long {
        val week = target.weekSummary
        return if (week.nightsLeft > 0) week.targetCents / week.nightsLeft else target.nextShift?.totalCents ?: 0L
    }

    /**
     * What recent nights actually paid for every hour on the clock, weighted by the hours logged.
     * This is only possible because a shift can carry its minutes; without them there is no answer.
     * Returns (minutes of evidence, cents per hour).
     */
    fun observedPerHour(state: AppState, today: LocalDate = LocalDate.now()): Pair<Int, Long> {
        val cutoff = today.minusDays(HISTORY_DAYS)
        val rows = state.shifts.filter { shift ->
            val date = Dates.parse(shift.date) ?: return@filter false
            shift.minutes > 0 && !date.isBefore(cutoff) && !date.isAfter(today)
        }
        val minutes = rows.sumOf { it.minutes }
        if (minutes <= 0) return 0 to 0L
        return minutes to rows.sumOf { it.earningsCents } * 60L / minutes
    }

    /** The plan's own hourly need, used as the prior an observed rate is pulled toward. */
    private fun planPerHourCents(state: AppState, target: TargetResult): Long =
        nightlyTarget(target) * 60L / shiftMinutes(state.settings)

    /** A night's real hourly rate takes over from the plan once there is enough of it to trust. */
    private fun priorPerHourCents(state: AppState, target: TargetResult): Long {
        val (minutes, rate) = observedPerHour(state, target.today)
        return if (minutes >= OBSERVED_MIN_MINUTES) rate else planPerHourCents(state, target)
    }

    /**
     * A realised hourly rate read from a handful of short offers can look wild, so it is pulled back
     * toward the plan's hourly need until the logged sample is long enough to stand on its own.
     */
    private fun scoredPerHour(state: AppState, target: TargetResult, rows: List<Offer>): Long {
        val observed = weightedPerHour(rows)
        if (observed <= 0L) return 0L
        val minutes = rows.sumOf { it.minutes }
        val confidence = (minutes / RATE_SAMPLE_MINUTES).coerceIn(0.0, 1.0)
        if (confidence >= 1.0) return observed
        val prior = priorPerHourCents(state, target)
        val blended = (prior + (observed - prior) * confidence).roundToLong()
        // A thin sample also never reports above the floor ceiling: past that an hourly rate is no
        // longer a useful filter, and two lucky short offers should not claim it.
        return blended.coerceAtMost(MAX_HOUR_FLOOR_CENTS)
    }

    private fun weightedPerHour(rows: List<Offer>): Long {
        val minutes = rows.sumOf { it.minutes }
        if (minutes <= 0) return 0L
        return rows.sumOf { it.payoutCents } * 60L / minutes
    }

    /** Logged nights in the model's window, which is what every forecast reading is built from. */
    private fun samplesOf(state: AppState, today: LocalDate): List<NightSample> {
        val cutoff = today.minusDays(HISTORY_DAYS)
        return state.shifts.mapNotNull { shift ->
            val date = Dates.parse(shift.date) ?: return@mapNotNull null
            when {
                shift.earningsCents <= 0L -> null
                date.isAfter(today) || date.isBefore(cutoff) -> null
                else -> NightSample(date, shift.earningsCents)
            }
        }
    }

    /**
     * Each weekday's average, pulled toward the overall average by [PRIOR_NIGHTS] so a single huge
     * Friday cannot swing the week and an unworked Tuesday is not read as zero.
     */
    private fun dayMeans(samples: List<NightSample>, overall: Double): Map<DayOfWeek, Double> =
        DayOfWeek.entries.associateWith { day ->
            val rows = samples.filter { it.date.dayOfWeek == day }
            (rows.sumOf { it.grossCents }.toDouble() + overall * PRIOR_NIGHTS) / (rows.size + PRIOR_NIGHTS)
        }

    fun shiftMinutes(settings: Settings): Int =
        settings.shiftMinutes.coerceIn(MIN_SHIFT_MINUTES, MAX_SHIFT_MINUTES)

    /** "5" for 300 minutes, "5.5" for 330, so labels read "5-hour" and "5.5-hour". */
    fun shiftHoursLabel(minutes: Int): String {
        val whole = minutes / 60
        val half = (minutes % 60) / 30
        return if (half == 1) "$whole.5" else "$whole"
    }

    private fun shiftLabel(settings: Settings): String {
        val minutes = shiftMinutes(settings)
        return DomainText.t(
            if (minutes % 60 == 0) "${minutes / 60}-hour" else "${shiftHoursLabel(minutes)}-hour",
            if (minutes % 60 == 0) "de ${minutes / 60} horas" else "de ${shiftHoursLabel(minutes)} horas",
        )
    }

    private fun rate(part: Int, whole: Int): Float = if (whole <= 0) 0f else part.toFloat() / whole

    private fun roundTo(value: Long, step: Long): Long = ((value + step / 2) / step) * step

    /** Least-squares slope in cents per night over the last dozen logged nights. */
    private fun trend(samples: List<NightSample>): Long {
        val ordered = samples.sortedBy { it.date }.takeLast(12)
        if (ordered.size < 3) return 0L
        val first = ordered.first().date
        val xs = ordered.map { ChronoUnit.DAYS.between(first, it.date).toDouble() }
        val meanX = xs.average()
        val meanY = ordered.sumOf { it.grossCents }.toDouble() / ordered.size
        var numerator = 0.0
        var denominator = 0.0
        ordered.forEachIndexed { index, sample ->
            val dx = xs[index] - meanX
            numerator += dx * (sample.grossCents - meanY)
            denominator += dx * dx
        }
        if (denominator <= 0.0) return 0L
        return (numerator / denominator).roundToLong()
    }

    private fun basis(
        nights: Int,
        overall: Double,
        strongest: DayOfWeek?,
        weakest: DayOfWeek?,
        dayMean: Map<DayOfWeek, Double>,
    ): String {
        if (nights == 0) {
            return DomainText.t(
                "No nights logged yet. Log two or three shifts and the model can project the week.",
                "Aún no hay noches registradas. Registra dos o tres turnos y el modelo podrá proyectar la semana.",
            )
        }
        fun dayName(day: DayOfWeek): String =
            day.getDisplayName(TextStyle.FULL, DomainText.locale)
                .lowercase(DomainText.locale)
                .replaceFirstChar { it.uppercase(DomainText.locale) }
        return buildString {
            if (DomainText.isSpanish) {
                append(
                    if (nights == 1) "Aprendido de 1 noche registrada en las últimas 8 semanas. "
                    else "Aprendido de $nights noches registradas en las últimas 8 semanas. ",
                )
                if (strongest != null && weakest != null) {
                    append(dayName(strongest))
                    append(" es tu noche más fuerte con ")
                    append(Money.format(dayMean.getValue(strongest).roundToLong()))
                    append("; ")
                    append(dayName(weakest))
                    append(" es la más floja con ")
                    append(Money.format(dayMean.getValue(weakest).roundToLong()))
                    append(". ")
                }
                append("Los días flojos se acercan a tu promedio de ${Money.format(overall.roundToLong())}, ")
                append("para que una gran noche no mueva el pronóstico.")
            } else {
                val plural = if (nights == 1) "night" else "nights"
                append("Learned from $nights logged $plural in the last 8 weeks. ")
                if (strongest != null && weakest != null) {
                    append(dayName(strongest))
                    append(" is your strongest night at ")
                    append(Money.format(dayMean.getValue(strongest).roundToLong()))
                    append("; ")
                    append(dayName(weakest))
                    append(" is thinnest at ")
                    append(Money.format(dayMean.getValue(weakest).roundToLong()))
                    append(". ")
                }
                append("Thin weekdays are pulled toward your ${Money.format(overall.roundToLong())} average, ")
                append("so one big night cannot swing the forecast.")
            }
        }
    }

    /** Parses a distance typed as miles into tenths of a mile, e.g. "7.4" -> 74. */
    fun parseMilesToTenths(input: String): Int? {
        val cleaned = input.trim().removeSuffix("mi").trim().replace(',', '.')
        if (cleaned.isEmpty()) return null
        val value = cleaned.toDoubleOrNull() ?: return null
        if (value <= 0.0 || value > 500.0) return null
        return (value * 10.0).roundToInt()
    }

    /** The stored tenths as plain miles, e.g. 74 -> "7.4". */
    fun tenthsToMiles(tenths: Int): String = "${tenths / 10}.${tenths % 10}"
}
