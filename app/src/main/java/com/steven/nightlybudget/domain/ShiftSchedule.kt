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

    fun nextEndAtMillis(
        startedAtMillis: Long,
        settings: Settings,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long {
        val startedAt = Instant.ofEpochMilli(startedAtMillis).atZone(zone)
        val endTime = settings.shiftEndTime
        var end = localTimeOn(startedAt.toLocalDate(), endTime, zone)
        if (!end.toInstant().isAfter(startedAt.toInstant())) {
            end = localTimeOn(startedAt.toLocalDate().plusDays(1), endTime, zone)
        }
        return end.toInstant().toEpochMilli()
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
        val scheduledWindowStart = if (settings.shiftEndMinuteOfDay < settings.startMinuteOfDay) {
            currentEndDate.minusDays(1)
        } else {
            currentEndDate
        }
        val nextDayEnd = newEndMinuteOfDay < settings.startMinuteOfDay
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
