package com.steven.nightlybudget.data

import android.content.Context
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.BillPhase
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.SetAside
import com.steven.nightlybudget.domain.Nudges
import com.steven.nightlybudget.domain.TargetEngine
import com.steven.nightlybudget.domain.Tonight
import com.steven.nightlybudget.domain.ShiftSchedule
import com.steven.nightlybudget.domain.statusAt
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * A plain-text snapshot of the numbers, for the times a screenshot would have to do.
 *
 * Every bug reported against this app so far arrived as a picture of the notification shade. The
 * figures that picture shows are computed, so they can be printed instead — with the plan they came
 * from and the logs that explain a surprise. Nothing here is private that the app does not already
 * show on screen: no Gemini key, no notes, no balances beyond the four the driver sees.
 */
object Diagnostics {
    /** Safe to share with support. Excludes names, balances, dates, logs and account identifiers. */
    fun redacted(state: AppState): String {
        val nowMillis = System.currentTimeMillis()
        val now = Instant.ofEpochMilli(nowMillis).atZone(ZoneId.systemDefault()).toLocalDateTime()
        val today = Dates.nightDateAt(state.settings, nowMillis)
        val target = TargetEngine.compute(state, today, now.toLocalTime(), now, nowMillis)
        val issues = com.steven.nightlybudget.domain.TargetAudit.problems(state, target, nowMillis)
        return buildString {
            appendLine("Gig Budget redacted diagnostics")
            appendLine("Open bills: ${state.items.count { !it.closed && !it.paused }}")
            appendLine("Planned dates: ${target.plannedNights.size}")
            appendLine("Arithmetic checks: ${if (issues.isEmpty()) "passed" else "needs attention"}")
            issues.forEach { appendLine(it.replace(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}"), "[date]")) }
        }
    }
    fun snapshot(
        context: Context,
        state: AppState,
        now: LocalDateTime? = null,
        nowMillis: Long = System.currentTimeMillis(),
    ): String {
        val moment = now ?: java.time.Instant.ofEpochMilli(nowMillis)
            .atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
        val momentMillis = if (now != null) {
            now.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        } else nowMillis
        // The same night the hero, the shade, the widget and the tile are showing. This read the
        // calendar date, so between midnight and the cut-off a report taken at 1:42 AM described the
        // night after the one on the screen: the split of a bill over two nights instead of three,
        // and a target the driver could not find anywhere in the app. Both dates are printed when
        // they differ, so a report taken in those hours still says when it was taken.
        val today = Dates.nightDateAt(state.settings, momentMillis)
        val calendar = moment.toLocalDate()
        val plan = TargetEngine.compute(state, today, moment.toLocalTime(), moment, momentMillis)
        val number = Tonight.display(
            state, today, onBreak = state.activeBreakStartedAt != null,
            now = momentMillis, calculatedTarget = plan,
        )
        val next = number.plan
        val itemsById = state.items.associateBy { it.id }
        val nudge = Nudges.balanceCheck(state, today)

        return buildString {
            appendLine("Gig Budget diagnostics")
            appendLine("taken ${moment.withSecond(0).withNano(0)}")
            appendLine()
            appendLine("— tonight —")
            append("date ${Dates.key(today)}")
            if (today != calendar) append(" · calendar ${Dates.key(calendar)}")
            val boundary = Instant.ofEpochMilli(
                ShiftSchedule.budgetBoundaryAtMillis(today.plusDays(1), state.settings),
            ).atZone(ZoneId.systemDefault())
            append(" · cutoff ${Dates.clockLabel(boundary.toLocalTime())}")
            appendLine(" · closes ${Dates.short(boundary.toLocalDate())}")
            appendLine("target ${Money.format(number.targetCents)}")
            appendLine("covered ${Money.format(number.coveredCents)}")
            appendLine("remaining ${Money.format(number.remainingCents)}")
            appendLine("per hour ${Money.format(number.perHourCents)} · ${number.leftLabel}")
            appendLine("worked ${number.workedMinutes}m of ${number.shiftMinutes}m")
            appendLine("logged tonight ${Money.format(number.earnedCents)}")
            appendLine("in hand ${Money.format(number.inHandCents)}")
            appendLine("pending ${Money.format(number.pendingCents)}")
            appendLine()
            appendLine("— shade —")
            appendLine("title ${number.title}")
            appendLine("body ${number.detail}")
            appendLine("subtext ${number.split}")
            appendLine()
            appendLine("— balances —")
            state.allAccounts().forEach { account ->
                append(account.label)
                append(' ')
                append(Money.format(state.balance(account)))
                if (state.payoutTiming(account) == com.steven.nightlybudget.domain.PayoutTiming.WEEKLY &&
                    state.pendingBalance(account) > 0L
                ) {
                    append(" (pending ")
                    append(Money.format(state.pendingBalance(account)))
                    append(')')
                }
                appendLine()
            }
            appendLine("unassigned ${Money.format(state.unassigned())}")
            appendLine("pending payouts excluded ${Money.format(state.pendingTotal())}")
            appendLine("backup advances owed ${Money.format(state.totalBackupBalanceOwed())}")
            appendLine(
                "${if (state.settings.setAsideEnabled) "reserved for bills" else "bill envelopes"} " +
                    Money.format(state.reservedForItems()),
            )
            appendLine(
                "set aside ${Money.format(state.reservedForItems())} of " +
                    "${Money.format(SetAside.backing(state))} in the accounts",
            )
            val weeklyPlatforms = state.gigAccounts().filter {
                state.payoutTiming(it) == com.steven.nightlybudget.domain.PayoutTiming.WEEKLY
            }
            appendLine("set-aside ${if (state.settings.setAsideEnabled) "on" else "off"} · " +
                "weekly payouts ${weeklyPlatforms.joinToString { it.label }.ifEmpty { "none" }}")
            appendLine()
            appendLine("— the night —")
            if (next == null) {
                appendLine("no scheduled night")
            } else {
                appendLine("${if (next.date == today) "tonight" else "next"} " +
                    "${Dates.short(next.date)} · due ${Money.format(next.dueCents)} · " +
                    "allowance ${Money.format(next.allowanceCents)}")
                // In due-date order, with the date printed: the report has to let a driver check
                // that the bill leaving first is the one the night is earning for.
                next.funded.forEach { share ->
                    append("  ${share.itemName} ${Money.format(share.cents)}")
                    share.dueDate?.let { due ->
                        append(" · due ${Dates.short(due)}")
                        share.dueTime?.let { clock -> append(" at ${Dates.clockLabel(clock)}") }
                    }
                    val phase = itemsById[share.itemId]?.let { item ->
                        val due = share.dueDate ?: return@let null
                        item.copy(dueDate = Dates.key(due))
                            .statusAt(momentMillis, state.settings.setAsideEnabled).phase
                    }
                    if (phase == BillPhase.OVERDUE) append(" · overdue")
                    else if (phase == BillPhase.GRACE) append(" · in grace")
                    if (share.coveredCents > 0L) {
                        append(" · ${Money.format(share.coveredCents)} covered")
                    }
                    appendLine()
                }
            }
            appendLine("bills due after ${Dates.short(plan.windowEnd)}: ${Money.format(plan.laterCents)}")
            appendLine()
            appendLine("— open bills —")
            state.items.filter { !it.closed }.forEach { item ->
                append(item.name)
                append(" · ")
                append(item.recurrence.label)
                append(" · ")
                append(item.dueLabel)
                append(" · ")
                append("original ${Money.format(item.amountCents)}")
                if (item.onceAmountCents != null) append(" · override ${Money.format(item.currentAmountCents)}")
                append(" · owed ${Money.format(item.amountDueCents)}")
                item.graceUntil?.let { append(" · grace ends ${Dates.short(it)}") }
                plan.items.firstOrNull { it.item.id == item.id }?.let { pressure ->
                    if (pressure.additionalInstallments > 0) {
                        append(" · " + pressure.additionalInstallments + " later due installments ")
                        append(Money.format(pressure.additionalCents))
                        append(" (" + Money.format(pressure.additionalOverdueCents) + " overdue)")
                    }
                    append(" · eligible ")
                    append(pressure.fundingNights.joinToString { Dates.short(it) }.ifEmpty { "none" })
                }
                if (item.paidTowardCents > 0L) {
                    append(" · paid toward ${Money.format(item.paidTowardCents)}")
                    append(" · owed ${Money.format(item.amountDueCents)}")
                }
                if (item.paused) append(" · paused")
                if (item.onceAmountCents != null) append(" · one time")
                if (item.setAsideCents > 0L) {
                    // With set-aside switched off the envelope is inert bookkeeping — every screen
                    // hides it and the set-aside total reads $0.00. Printing "reserved" here made a
                    // report taken with it off claim $195 held while the line above said nothing
                    // was; say what the figure is instead of contradicting the total.
                    append(if (state.settings.setAsideEnabled) " · reserved " else " · kept (set-aside off) ")
                    append(Money.format(item.setAsideCents))
                    if (state.settings.setAsideEnabled) append(" · to fund ${Money.format(state.remainingFor(item))}")
                }
                appendLine()
            }
            appendLine()
            appendLine("— nudges —")
            appendLine(
                if (nudge == null) "none"
                else "balances: last checked ${nudge.daysSince?.let { "$it days ago" } ?: "never"}" +
                    (nudge.pendingCents.takeIf { it > 0L }?.let {
                        " · pending ${Money.format(it)} lands " +
                            (nudge.arrivesOn?.let { day -> Dates.short(day) } ?: "soon")
                    } ?: ""),
            )
            appendLine(
                "missed night: " +
                    (Nudges.missedNight(state, today)?.let { Dates.short(it) } ?: "none"),
            )
            appendLine()
            appendLine("— nightly math —")
            val check = NightlyMathCheck.last(context)
            if (check == null) appendLine("No check recorded") else {
                appendLine("budget date ${check.date} · checked ${Instant.ofEpochMilli(check.checkedAtMillis).atZone(ZoneId.systemDefault())} · ${check.source}")
                appendLine(if (NightlyMathCheck.isCurrent(check, state, momentMillis)) "current" else "cached")
                check.problems.forEach { appendLine(it) }
            }
            for (source in listOf(NightlyMathCheck.Source.SCHEDULED, NightlyMathCheck.Source.ON_DEMAND)) {
                val at = NightlyMathCheck.lastCheckedAt(context, source)
                appendLine("${source.name}: ${at?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()) } ?: "never"}")
            }
            appendLine()
            appendLine("— problem log —")
            appendLine(AppLog.tail(context, 12) ?: "empty")
            appendLine()
            appendLine("— widget log —")
            appendLine(WidgetLog.last(context) ?: "empty")
        }
    }
}
