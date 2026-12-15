package com.steven.nightlybudget.domain

import java.time.LocalDate
import java.time.ZoneId

/** Budget nights intersected by the real elapsed interval [start, end). */
object ShiftAttribution {
    fun dates(
        startedAtMillis: Long,
        endedAtMillis: Long,
        cutoffMinuteOfDay: Int,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<LocalDate> {
        require(endedAtMillis >= startedAtMillis) { "Shift end precedes its start" }
        val first = Dates.nightDateAt(cutoffMinuteOfDay, startedAtMillis, zone)
        if (endedAtMillis == startedAtMillis) return listOf(first)
        val last = Dates.nightDateAt(cutoffMinuteOfDay, endedAtMillis - 1L, zone)
        return generateSequence(first) { previous ->
            previous.plusDays(1).takeIf { !it.isAfter(last) }
        }.toList()
    }
}
