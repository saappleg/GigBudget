package com.steven.nightlybudget.domain

/**
 * One clock hour of a night, read across every night that carried timed fares.
 * [hour] is the clock hour (0–23); [perNightCents] is the average that hour actually brought in.
 */
data class HourPoint(
    val hour: Int,
    val cents: Long,
    val nights: Int,
) {
    val perNightCents: Long get() = if (nights <= 0) 0L else cents / nights
    val hasMoney: Boolean get() = cents > 0L
}

/**
 * How a night pays as it runs: which hour earns best, and the hour after which the takings fall away.
 *
 * The hours card already says which start hour has paid best, which answers when to begin. This
 * answers when to stop: the same timed fares, read hour by hour from the driver's usual start, with
 * the marginal hour that is no longer worth the time. It is a measurement of nights already worked,
 * not a prediction, and a night with no timed fares simply does not contribute.
 */
data class NightCurveReading(
    val startHour: Int,
    val points: List<HourPoint>,
    val timedNights: Int,
    val totalCents: Long,
    /** The floor an hour is judged against: the driver's own, or half the best hour when none is set. */
    val thresholdCents: Long,
    val bestHour: Int?,
    /** The last hour of the night that still clears the floor; null when nothing does. */
    val lastPayingHour: Int?,
    /** What the hours after [lastPayingHour] brought in, which is what stopping would have given up. */
    val afterLastPayingCents: Long,
) {
    val hasReading: Boolean get() = timedNights > 0 && totalCents > 0L
    val best: HourPoint? get() = points.firstOrNull { it.hour == bestHour }
    val peakCents: Long get() = best?.perNightCents ?: 0L
    /** Share of the night's money that lands in the hours after the last paying one. */
    val lateShare: Float
        get() = if (totalCents <= 0L) 0f else afterLastPayingCents.toFloat() / totalCents
}

object NightCurve {
    /**
     * [startHour] is where the night is read from, so 11 PM, midnight, 1 AM and 2 AM come out in the
     * order they were lived rather than in calendar order. [floorCents] is the driver's own hourly
     * floor; without one, an hour has to pay at least half the best hour to count as worth it.
     */
    fun read(
        state: AppState,
        startHour: Int = state.settings.shiftStartHour,
        floorCents: Long = state.settings.nightFloorCents,
    ): NightCurveReading {
        val start = startHour.coerceIn(0, 23)
        val byHour = mutableMapOf<Int, Long>()
        val nightsByHour = mutableMapOf<Int, MutableSet<String>>()
        var timedNights = 0
        state.shifts.forEach { shift ->
            val fares = shift.timedFares
            if (fares.isEmpty()) return@forEach
            timedNights++
            fares.forEach { fare ->
                val hour = fare.atMinute / 60
                byHour[hour] = (byHour[hour] ?: 0L) + fare.totalCents
                nightsByHour.getOrPut(hour) { mutableSetOf() } += shift.id
            }
        }
        // Read in night order from the driver's usual start, wrapping past midnight.
        val ordered = (0 until 24).map { offset -> (start + offset) % 24 }
        val points = ordered.map { hour ->
            HourPoint(
                hour = hour,
                cents = byHour[hour] ?: 0L,
                nights = nightsByHour[hour]?.size ?: 0,
            )
        }
        val best = points.filter { it.hasMoney }.maxByOrNull { it.perNightCents }
        val threshold = if (floorCents > 0L) floorCents else (best?.perNightCents ?: 0L) / 2L
        val lastPaying = points
            .withIndex()
            .lastOrNull { (_, point) -> point.hasMoney && point.perNightCents >= threshold }
            ?.index
        val afterCents = if (lastPaying == null) 0L else points.drop(lastPaying + 1).sumOf { it.cents }
        return NightCurveReading(
            startHour = start,
            points = points,
            timedNights = timedNights,
            totalCents = byHour.values.sum(),
            thresholdCents = threshold,
            bestHour = best?.hour,
            lastPayingHour = lastPaying?.let { points[it].hour },
            afterLastPayingCents = afterCents,
        )
    }
}
