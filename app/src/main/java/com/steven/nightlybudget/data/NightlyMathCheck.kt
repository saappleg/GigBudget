package com.steven.nightlybudget.data

import android.content.Context
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.TargetAudit
import com.steven.nightlybudget.domain.TargetEngine
import com.steven.nightlybudget.reminders.TargetBoundaryAlarm
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Records the last background arithmetic check without modifying balances or bills. */
object NightlyMathCheck {
    private const val PREFS = "nightly_math_check"
    private const val REVISION = 2

    enum class Source { SCHEDULED, ON_DEMAND, AUTOMATIC, UNKNOWN }

    data class Result(
        val date: LocalDate, val checkedAtMillis: Long, val problems: List<String>,
        val inputHash: Int, val validUntilMillis: Long, val zone: String,
        val source: Source = Source.UNKNOWN,
    )

    fun isCurrent(result: Result, state: AppState, nowMillis: Long = System.currentTimeMillis()): Boolean =
        result.inputHash == state.hashCode() && result.zone == ZoneId.systemDefault().id &&
            nowMillis >= result.checkedAtMillis && nowMillis < result.validUntilMillis

    fun last(context: Context): Result? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getInt("revision", 0) != REVISION) return null
        val date = Dates.parse(prefs.getString("date", null)) ?: return null
        val at = prefs.getLong("checkedAt", 0L).takeIf { it > 0L } ?: return null
        val problems = prefs.getString("problems", null).orEmpty().lineSequence()
            .filter { it.isNotBlank() }.toList()
        return Result(
            date, at, problems, prefs.getInt("inputHash", 0),
            prefs.getLong("validUntil", 0L), prefs.getString("zone", "").orEmpty(),
            Source.entries.firstOrNull { it.name == prefs.getString("source", null) } ?: Source.UNKNOWN,
        )
    }

    /** Scheduled and requested checks remain visible after a later check of another kind. */
    fun lastCheckedAt(context: Context, source: Source): Long? {
        if (source != Source.SCHEDULED && source != Source.ON_DEMAND) return null
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong("last-${source.name}", 0L).takeIf { it > 0L }
    }

    /** Run at each boundary, with an hourly fallback if Android delays the alarm. */
    @Synchronized
    fun run(
        context: Context,
        state: AppState,
        nowMillis: Long = System.currentTimeMillis(),
        force: Boolean = false,
        source: Source = Source.AUTOMATIC,
    ): Result? {
        if (!state.settings.onboarded) return null
        val date = Dates.nightDateAt(state.settings, nowMillis)
        val previous = last(context)
        if (!force && previous != null && previous.date == date && isCurrent(previous, state, nowMillis)) return previous
        val problems = runCatching {
            val now = Instant.ofEpochMilli(nowMillis).atZone(ZoneId.systemDefault()).toLocalDateTime()
            val target = TargetEngine.compute(state, date, now.toLocalTime(), now, nowMillis)
            TargetAudit.problems(state, target, nowMillis)
        }.getOrElse { failure ->
            AppLog.record(context, "nightly math", failure)
            listOf("Calculation failed (${failure.javaClass.simpleName})")
        }
        val validUntil = minOf(
            nowMillis + 60 * 60_000L,
            TargetBoundaryAlarm.nextBoundaryAtMillis(state, nowMillis),
        )
        val result = Result(date, nowMillis, problems, state.hashCode(), validUntil, ZoneId.systemDefault().id, source)
        val editor = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt("revision", REVISION)
            .putString("date", Dates.key(date))
            .putLong("checkedAt", nowMillis)
            .putString("problems", problems.joinToString("\n"))
            .putInt("inputHash", result.inputHash)
            .putLong("validUntil", result.validUntilMillis)
            .putString("zone", result.zone)
            .putString("source", source.name)
        if (source == Source.SCHEDULED || source == Source.ON_DEMAND) {
            editor.putLong("last-${source.name}", nowMillis)
        }
        editor.apply()
        if (problems.isNotEmpty()) AppLog.record(context, "nightly math", problems.joinToString(" | "))
        return result
    }
}
