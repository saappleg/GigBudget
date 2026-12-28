package com.steven.nightlybudget.domain

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * One CSV of everything a driver might need to hand to someone else: nights worked, fuel bought and
 * movements between accounts. Every amount is written in cents so no spreadsheet rounding can change
 * a total, and the file never contains the Gemini key or any note the driver did not log.
 */
object CsvExport {
    private const val HEADER = "record,date,label,amount_cents,miles_tenths,minutes,note"

    fun all(state: AppState): String = buildString {
        appendLine(HEADER)
        state.shifts.sortedBy { it.date }.forEach { shift ->
            row(
                record = "shift",
                date = shift.date,
                label = shift.gigAccountsOn
                    .filter { shift.earningsFor(it) > 0L }
                    .joinToString("/") { "${it.label} ${shift.earningsFor(it)}" }
                    .ifBlank { "${shift.uberCents}/${shift.lyftCents}" },
                cents = shift.earningsCents,
                milesTenths = shift.milesTenths,
                minutes = shift.minutes,
                note = listOfNotNull(
                    shift.note.takeIf { it.isNotBlank() },
                    shift.windowLabel?.let { "clock $it" },
                ).joinToString(" "),
            )
        }
        state.shifts.sortedBy { it.date }.forEach { shift ->
            if (shift.tipsCents > 0L) {
                row(
                    record = "shift_tip",
                    date = shift.date,
                    label = shift.gigAccountsOn
                        .filter { shift.tipsFor(it) > 0L }
                        .joinToString("/") { "${it.label} tips ${shift.tipsFor(it)}" },
                    cents = shift.tipsCents,
                    milesTenths = 0,
                    minutes = 0,
                    note = "",
                )
            }
        }
        state.shifts.sortedBy { it.date }.forEach { shift ->
            if (shift.gasCents > 0L || shift.foodCents > 0L || shift.otherCents > 0L) {
                row(
                    record = "shift_expense",
                    date = shift.date,
                    label = "gas ${shift.gasCents}/food ${shift.foodCents}/other ${shift.otherCents}",
                    cents = -shift.expensesCents,
                    milesTenths = 0,
                    minutes = 0,
                    note = shift.otherDetail.joinToString("; ") {
                        "${it.label} ${Money.plain(it.cents)}"
                    },
                )
            }
        }
        state.blocks.sortedBy { it.date }.forEach { block ->
            row(
                record = "block",
                date = block.date,
                label = "${block.platform.label} offer ${block.originalOfferCents}/${block.payoutCents}",
                cents = block.payoutCents,
                milesTenths = 0,
                minutes = if (block.completed) block.actualMinutes else block.estimatedMinutes,
                note = buildString {
                    append("estimated ${block.estimatedMinutes} min")
                    if (block.completed) append(" · actual ${block.actualMinutes} min")
                    append(" · quoted ${block.quotedPerHourCents}/hr")
                    if (block.completed) append(" · actual ${block.actualPerHourCents}/hr")
                },
            )
        }
        state.fillUps.sortedBy { it.date }.forEach { fill ->
            row(
                record = "fillup",
                date = fill.date,
                label = fill.account.label,
                cents = -fill.costCents,
                milesTenths = fill.odometerTenths,
                minutes = 0,
                note = "${Fuel.gallonsText(fill.gallonsThousandths)} gal",
            )
        }
        state.activity.forEach { event ->
            val stamp = runCatching {
                DateTimeFormatter.ISO_LOCAL_DATE.format(
                    Instant.ofEpochMilli(event.recordedAtMillis).atZone(ZoneId.systemDefault()),
                )
            }.getOrDefault("")
            row(
                record = "money_move",
                date = stamp,
                label = event.description,
                cents = event.changes.values.sum(),
                milesTenths = 0,
                minutes = 0,
                note = if (event.recordWithoutBalanceChanges) {
                    "Repayment already reflected in account balance"
                } else {
                    event.changes.entries.joinToString(" ") { "${it.key.label}=${it.value}" }
                },
            )
        }
    }

    private fun StringBuilder.row(
        record: String,
        date: String,
        label: String,
        cents: Long,
        milesTenths: Int,
        minutes: Int,
        note: String,
    ) {
        append(record).append(',')
        append(date).append(',')
        append(escape(label)).append(',')
        append(cents).append(',')
        append(milesTenths).append(',')
        append(minutes).append(',')
        appendLine(escape(note))
    }

    /** Quotes a field that could otherwise break the row, doubling any quote inside it. */
    private fun escape(value: String): String =
        if (value.any { it == ',' || it == '"' || it == '\n' }) {
            "\"" + value.replace("\"", "\"\"") + "\""
        } else {
            value
        }
}
