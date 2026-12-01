package com.steven.nightlybudget.domain

import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Nights grouped by the hour they started, so the app can say what a late start is worth against an
 * early one. Only nights that carry both a start and their hours can join a band: without them the
 * hourly rate would be a guess.
 */
data class HourBand(val hour: Int, val nights: Int, val cents: Long, val minutes: Int) {
    val perHourCents: Long get() = if (minutes <= 0) 0L else cents * 60L / minutes
}

/** Money that landed in one clock hour, from the fares that carry a time. */
data class FareHour(val hour: Int, val cents: Long)

/**
 * What the clock says about the work: which start hours pay best, and where in the night the money
 * actually arrives. Both halves are optional — a driver who never recorded a start time still gets
 * the fare half once fares carry times, and vice versa.
 */
data class HourReading(
    val bands: List<HourBand>,
    val fareHours: List<FareHour>,
    val timedFares: Int,
    val untimedFares: Int,
) {
    val hasBands: Boolean get() = bands.size >= 2
    val hasFares: Boolean get() = fareHours.isNotEmpty()
    val bestBand: HourBand? get() = bands.maxByOrNull { it.perHourCents }
    /** The worst band that has more than one night behind it, so a single slow night cannot claim it. */
    val worstBand: HourBand?
        get() = bands.filter { it.nights >= 2 }.minByOrNull { it.perHourCents }
            ?: bands.minByOrNull { it.perHourCents }
    val peakFareHour: FareHour? get() = fareHours.maxByOrNull { it.cents }
    val firstFareHour: Int? get() = fareHours.minOfOrNull { it.hour }
    val lastFareHour: Int? get() = fareHours.maxOfOrNull { it.hour }
    val isEmpty: Boolean get() = !hasBands && !hasFares
}

object Hours {
    /** Hours a night can be read across: evening through the small hours, where the work happens. */
    val BAND_HOURS: List<Int> = listOf(17, 18, 19, 20, 21, 22, 23, 0, 1, 2, 3, 4)

    fun read(shifts: List<Shift>): HourReading {
        val bands = shifts
            .filter { it.startMinute in 0..1439 && it.minutes > 0 && it.earningsCents > 0L }
            .groupBy { it.startMinute / 60 }
            .map { (hour, rows) ->
                HourBand(
                    hour = hour,
                    nights = rows.size,
                    cents = rows.sumOf { it.earningsCents },
                    minutes = rows.sumOf { it.minutes },
                )
            }
            .sortedBy { order(it.hour) }

        val fares = shifts.flatMap { it.fares }
        val timed = fares.filter { it.atMinute in 0..1439 }
        val fareHours = timed
            .groupBy { it.atMinute / 60 }
            .map { (hour, rows) -> FareHour(hour, rows.sumOf { it.totalCents }) }
            .sortedBy { order(it.hour) }

        return HourReading(
            bands = bands,
            fareHours = fareHours,
            timedFares = timed.size,
            untimedFares = fares.size - timed.size,
        )
    }

    private val hourLabel: DateTimeFormatter = DateTimeFormatter.ofPattern("h a", Locale.US)

    /** "9 PM" — the label a driver reads, not a 24-hour figure, and no minutes on a whole hour. */
    fun label(hour: Int): String =
        LocalTime.of(hour.coerceIn(0, 23), 0).format(hourLabel)

    /** "10 PM – 1 AM" for a run of hours, in the order the night runs. */
    fun rangeLabel(from: Int, to: Int): String =
        if (from == to) label(from) else "${label(from)} – ${label(to)}"

    /**
     * The order a night runs in: 5 PM first, then through midnight into the small hours. Sorting by
     * the hour number alone would put 1 AM before 10 PM and read as nonsense.
     */
    fun order(hour: Int): Int = (hour - 12 + 24) % 24
}
