package com.steven.nightlybudget.domain

import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/** Resolves saved wall-clock shift settings to the next real instant in the device time zone. */
object ShiftSchedule {
    fun localDateTimeAtMillis(
        date: java.time.LocalDate,
        time: LocalTime,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long = localTimeOn(date, time, zone).toInstant().toEpochMilli()

    /** End instant for one scheduled night, using that weekday's override when present. */
    fun nightEndAtMillis(
        night: java.time.LocalDate,
        settings: Settings,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long {
        val window = settings.shiftWindowFor(night)
        val endDate = if (window.endMinuteOfDay <= window.startMinuteOfDay) night.plusDays(1) else night
        val endTime = LocalTime.of(window.endMinuteOfDay / 60, window.endMinuteOfDay % 60)
        return localTimeOn(endDate, endTime, zone).toInstant().toEpochMilli()
    }

    /** The instant the budget date changes to [budgetDate]. */
    fun budgetBoundaryAtMillis(
        budgetDate: java.time.LocalDate,
        settings: Settings,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long = if (settings.nightCutoffFollowsShiftEnd) {
        nightEndAtMillis(budgetDate.minusDays(1), settings, zone)
    } else {
        localDateTimeAtMillis(budgetDate, settings.cutoffTime, zone)
    }

    /** Current budget date using the selected fixed cutoff or the prior night's individual end. */
    fun budgetNightDateAt(
        settings: Settings,
        atMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): java.time.LocalDate {
        if (!settings.nightCutoffFollowsShiftEnd) {
            return Dates.nightDateAt(settings.cutoffMinuteOfDay, atMillis, zone)
        }
        val instant = Instant.ofEpochMilli(atMillis).atZone(zone)
        val calendarDate = instant.toLocalDate()
        return (0L..4L)
            .map { offset -> calendarDate.minusDays(3).plusDays(offset) }
            .map { night -> night to nightEndAtMillis(night, settings, zone) }
            .filter { (_, end) -> end <= atMillis }
            .maxByOrNull { (_, end) -> end }
            ?.first
            ?.plusDays(1)
            ?: calendarDate.minusDays(1)
    }

    /** The next budget-date transition, including a different end time for each weekday. */
    fun nextBudgetBoundaryAfterMillis(
        atMillis: Long = System.currentTimeMillis(),
        settings: Settings,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long {
        val localDate = Instant.ofEpochMilli(atMillis).atZone(zone).toLocalDate()
        if (!settings.nightCutoffFollowsShiftEnd) {
            val today = localDateTimeAtMillis(localDate, settings.cutoffTime, zone)
            return if (today > atMillis) today else localDateTimeAtMillis(localDate.plusDays(1), settings.cutoffTime, zone)
        }
        return (0L..4L)
            .map { offset -> localDate.minusDays(1).plusDays(offset) }
            .map { night -> nightEndAtMillis(night, settings, zone) }
            .filter { it > atMillis }
            .minOrNull()
            ?: atMillis + 60_000L
    }

    fun nextEndAtMillis(
        startedAtMillis: Long,
        settings: Settings,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long {
        val firstNight = budgetNightDateAt(settings, startedAtMillis, zone)
        var night = firstNight
        repeat(8) {
            val end = nightEndAtMillis(night, settings, zone)
            if (end > startedAtMillis) return end
            night = night.plusDays(1)
        }
        return nightEndAtMillis(night, settings, zone)
    }

    fun minutesUntilEnd(startedAtMillis: Long, endAtMillis: Long): Int =
        ChronoUnit.MINUTES.between(
            Instant.ofEpochMilli(startedAtMillis),
            Instant.ofEpochMilli(endAtMillis),
        ).coerceIn(1L, 1_440L).toInt()

    /** Resolves an edited end on the same scheduled window as the running session. */
    fun editedEndForCurrentWindowAtMillis(
        startedAtMillis: Long,
        currentEndAtMillis: Long,
        settings: Settings,
        newEndMinuteOfDay: Int,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long {
        val currentEndDate = Instant.ofEpochMilli(currentEndAtMillis).atZone(zone).toLocalDate()
        val activeNight = Dates.nightDateAt(settings, startedAtMillis, zone)
        val window = settings.shiftWindowFor(activeNight)
        val scheduledWindowStart = if (window.endMinuteOfDay <= window.startMinuteOfDay) {
            currentEndDate.minusDays(1)
        } else {
            currentEndDate
        }
        val nextDayEnd = newEndMinuteOfDay < window.startMinuteOfDay
        val date = if (nextDayEnd) scheduledWindowStart.plusDays(1) else scheduledWindowStart
        val time = LocalTime.of(newEndMinuteOfDay / 60, newEndMinuteOfDay % 60)
        return localTimeOn(date, time, zone).toInstant().toEpochMilli()
    }

    /**
     * Spring-forward gaps move to the first valid local time. In the repeated fall-back hour,
     * choose its later occurrence so a selected clock time does not stop the shift an hour early.
     */
    private fun localTimeOn(date: java.time.LocalDate, time: LocalTime, zone: ZoneId): ZonedDateTime {
        val local = LocalDateTime.of(date, time)
        val rules = zone.rules
        val offsets = rules.getValidOffsets(local)
        return when {
            offsets.size == 1 -> ZonedDateTime.ofLocal(local, zone, offsets.single())
            offsets.size > 1 -> ZonedDateTime.ofLocal(local, zone, offsets.last())
            else -> {
                val transition = requireNotNull(rules.getTransition(local))
                ZonedDateTime.ofLocal(transition.dateTimeAfter, zone, transition.offsetAfter)
            }
        }
    }
}
