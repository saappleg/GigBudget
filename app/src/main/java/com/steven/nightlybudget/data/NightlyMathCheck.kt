package com.steven.nightlybudget.data

import android.content.Context
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.TargetAudit
import com.steven.nightlybudget.domain.TargetEngine
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Records the last background arithmetic check without modifying balances or bills. */
object NightlyMathCheck {
    private const val PREFS = "nightly_math_check"
    private const val REVISION = 1

    data class Result(val date: LocalDate, val checkedAtMillis: Long, val problems: List<String>)

    fun last(context: Context): Result? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getInt("revision", 0) != REVISION) return null
        val date = Dates.parse(prefs.getString("date", null)) ?: return null
        val at = prefs.getLong("checkedAt", 0L).takeIf { it > 0L } ?: return null
        val problems = prefs.getString("problems", null).orEmpty().lineSequence()
            .filter { it.isNotBlank() }.toList()
        return Result(date, at, problems)
    }

    /** Run at each boundary, with an hourly fallback if Android delays the alarm. */
    fun run(
        context: Context,
        state: AppState,
        nowMillis: Long = System.currentTimeMillis(),
        force: Boolean = false,
    ): Result? {
        if (!state.settings.onboarded) return null
        val date = Dates.nightDateAt(state.settings, nowMillis)
        val previous = last(context)
        if (!force && previous?.date == date) return previous
        val problems = runCatching {
            val now = Instant.ofEpochMilli(nowMillis).atZone(ZoneId.systemDefault()).toLocalDateTime()
            TargetAudit.problems(TargetEngine.compute(state, date, now.toLocalTime(), now, nowMillis))
        }.getOrElse { failure ->
            AppLog.record(context, "nightly math", failure)
            listOf("Calculation failed (${failure.javaClass.simpleName})")
        }
        val result = Result(date, nowMillis, problems)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt("revision", REVISION)
            .putString("date", Dates.key(date))
            .putLong("checkedAt", nowMillis)
            .putString("problems", problems.joinToString("\n"))
            .apply()
        if (problems.isNotEmpty()) AppLog.record(context, "nightly math", problems.joinToString(" | "))
        return result
    }
}
