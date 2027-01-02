package com.steven.nightlybudget.ui

import com.steven.nightlybudget.domain.DomainText
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Settings
import com.steven.nightlybudget.domain.ShiftSchedule
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** The clock boundary that closes one budget night and starts the next. */
internal fun budgetNightEndLabel(settings: Settings, night: LocalDate): String {
    val zone = ZoneId.systemDefault()
    val boundary = Instant.ofEpochMilli(
        ShiftSchedule.budgetBoundaryAtMillis(night.plusDays(1), settings, zone),
    ).atZone(zone)
    val date = Dates.short(boundary.toLocalDate())
    val time = Dates.clockLabel(boundary.toLocalTime())
    return DomainText.t("$date at $time", "$date a las $time")
}
