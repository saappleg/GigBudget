package com.steven.nightlybudget.domain

import java.time.LocalDateTime
import java.time.ZoneId

enum class BillPhase { CLOSED, PAUSED, UNDATED, UPCOMING, GRACE, OVERDUE }

/** The payment's deadline and money still owed, independent of the nightly target. */
data class BillStatus(
    val phase: BillPhase,
    val dueAt: LocalDateTime?,
    val graceEndsAt: LocalDateTime?,
    val owedCents: Long,
    val reservedCents: Long,
) {
    val fundedCents: Long get() = reservedCents.coerceIn(0L, owedCents)
    val unfundedCents: Long get() = (owedCents - fundedCents).coerceAtLeast(0L)
}

fun BudgetItem.statusAt(
    nowMillis: Long,
    setAsideEnabled: Boolean,
    zone: ZoneId = ZoneId.systemDefault(),
): BillStatus {
    val dueMoment = dueAt
    val endMoment = graceUntil?.atTime(dueClock ?: java.time.LocalTime.MAX)
    fun instant(moment: LocalDateTime): Long =
        ShiftSchedule.localDateTimeAtMillis(moment.toLocalDate(), moment.toLocalTime(), zone)
    val phase = when {
        closed -> BillPhase.CLOSED
        paused -> BillPhase.PAUSED
        dueMoment == null || endMoment == null -> BillPhase.UNDATED
        nowMillis <= instant(dueMoment) -> BillPhase.UPCOMING
        graceDays > 0 && nowMillis <= instant(endMoment) -> BillPhase.GRACE
        else -> BillPhase.OVERDUE
    }
    return BillStatus(
        phase, dueMoment, endMoment, amountDueCents,
        if (setAsideEnabled) setAsideCents.coerceIn(0L, amountDueCents) else 0L,
    )
}
