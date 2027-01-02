package com.steven.nightlybudget.domain

import java.time.LocalTime

enum class PaceStage { BEFORE, DURING, AFTER }

/**
 * How tonight is going against its own number. [minutesLeft] is what is left of the shift, so the
 * remaining target can be read as an hourly pace rather than a lump sum.
 */
data class NightPace(
    val targetCents: Long,
    val earnedCents: Long,
    val remainingCents: Long,
    val stage: PaceStage,
    val minutesLeft: Int,
    /** What the rest of the shift has to average to land on the target; 0 once the shift is over. */
    val neededPerHourCents: Long,
    /** Where a flat pace through the shift would put the night by now. */
    val expectedByNowCents: Long,
    /** Earned minus expected: positive is ahead of pace. */
    val aheadCents: Long,
    /** What recent nights actually paid per hour; 0 when there is not enough history to say. */
    val measuredPerHourCents: Long = 0L,
    /** Where the night lands if the rest of the shift pays at that measured rate. */
    val projectedFinishCents: Long = 0L,
) {
    val progress: Float get() = Money.percent(earnedCents, targetCents)
    val onPace: Boolean get() = aheadCents >= 0L

    /** How much the measured rate says this night will miss by. 0 when it lands or when unknown. */
    val shortfallCents: Long
        get() = if (measuredPerHourCents <= 0L) 0L else (targetCents - projectedFinishCents).coerceAtLeast(0L)

    /** The card can only promise a finish when there is a measured rate behind it. */
    val canProject: Boolean get() = measuredPerHourCents > 0L && stage == PaceStage.DURING
}

/**
 * The live pace through a shift. It only uses the clock and the shift the driver described, so the
 * same numbers explain the card in the UI and can be tested without a device.
 */
object Pace {
    private const val MINUTES_PER_DAY = 24 * 60

    /**
     * The pace taken from the shift timer rather than from the plan. [workedMinutes] is what the
     * clock says (breaks already removed), so a late start or a long break shows up honestly: the
     * old reading assumed the night began at the hour in Settings, whatever actually happened.
     */
    fun fromClock(
        targetCents: Long,
        earnedCents: Long,
        workedMinutes: Long,
        plannedMinutes: Int,
        measuredPerHourCents: Long = 0L,
    ): NightPace {
        val length = plannedMinutes.coerceIn(1, 1_440)
        val elapsed = workedMinutes.coerceIn(0L, MINUTES_PER_DAY.toLong()).toInt()
        val stage = when {
            elapsed <= 0 -> PaceStage.BEFORE
            elapsed >= length -> PaceStage.AFTER
            else -> PaceStage.DURING
        }
        return build(targetCents, earnedCents, elapsed, length, stage, measuredPerHourCents)
    }

    fun compute(
        targetCents: Long,
        earnedCents: Long,
        startHour: Int,
        shiftMinutes: Int,
        now: LocalTime,
        earlyHourCutoff: Int,
        measuredPerHourCents: Long = 0L,
        /** The scheduled start to the minute; -1 falls back to [startHour] on the hour. */
        startMinuteOfDay: Int = -1,
        /** Minute-precision cutoff. Null retains the older whole-hour argument. */
        earlyCutoffMinuteOfDay: Int? = null,
    ): NightPace {
        val startMinute = if (startMinuteOfDay in 0..1_439) startMinuteOfDay
        else startHour.coerceIn(0, 23) * 60
        val length = shiftMinutes.coerceIn(1, 1_440)
        val endMinute = startMinute + length
        val nowMinute = now.hour * 60 + now.minute
        val overnight = nowMinute + MINUTES_PER_DAY
        val cutoffMinute = earlyCutoffMinuteOfDay?.takeIf { it in 0..1_439 }
            ?: earlyHourCutoff.coerceIn(0, 23) * 60

        // Before the cut-off hour an evening shift is still last night's: a 6pm shift at 1am is five
        // hours in, not fifteen hours away. A shift that starts before noon is today's, so at 1am it
        // is still ahead of the driver instead of already finished.
        val stage = when {
            nowMinute < cutoffMinute && startMinute >= 12 * 60 ->
                if (overnight < endMinute) PaceStage.DURING else PaceStage.AFTER
            nowMinute < startMinute -> PaceStage.BEFORE
            nowMinute < endMinute -> PaceStage.DURING
            else -> PaceStage.AFTER
        }

        // Minutes of the shift already driven, which is all the card needs to derive both the time
        // left and where a flat pace would have put the night by now.
        val elapsed = when (stage) {
            PaceStage.BEFORE -> 0
            PaceStage.DURING ->
                (if (nowMinute < startMinute) overnight else nowMinute) - startMinute
            PaceStage.AFTER -> length
        }.coerceIn(0, length)
        return build(targetCents, earnedCents, elapsed, length, stage, measuredPerHourCents)
    }

    /**
     * The arithmetic both readings share: once a caller knows how far into the shift the driver is,
     * the money part is the same sum whether the minutes came from a timer or from the wall clock.
     */
    private fun build(
        targetCents: Long,
        earnedCents: Long,
        elapsed: Int,
        length: Int,
        stage: PaceStage,
        measuredPerHourCents: Long = 0L,
    ): NightPace {
        val target = targetCents.coerceAtLeast(0L)
        val minutesLeft = (length - elapsed).coerceAtLeast(0)
        val remaining = (target - earnedCents).coerceAtLeast(0L)
        val expected = target * elapsed / length
        // The measured rate is what the nights actually paid, so it answers a different question
        // from the needed rate: not "what do I have to make" but "what am I on track to make".
        val projected = if (measuredPerHourCents > 0L) {
            earnedCents + measuredPerHourCents * minutesLeft / 60L
        } else {
            0L
        }
        return NightPace(
            targetCents = target,
            earnedCents = earnedCents,
            remainingCents = remaining,
            stage = stage,
            minutesLeft = minutesLeft,
            neededPerHourCents = if (minutesLeft <= 0) 0L else (remaining * 60L + minutesLeft - 1L) / minutesLeft,
            expectedByNowCents = expected,
            aheadCents = earnedCents - expected,
            measuredPerHourCents = measuredPerHourCents,
            projectedFinishCents = projected,
        )
    }
}
