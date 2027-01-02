package com.steven.nightlybudget.domain

/**
 * The whole of what leaves the phone when the driver asks Gemini for a second opinion: derived
 * figures and settings, never balances, never bill names, never a note. The prompt is built here, in
 * one place, so that claim can be read and tested rather than trusted.
 */
object CoachPrompt {

    fun build(target: TargetResult, settings: Settings): String {
        val week = target.nextSeven
        val perNight = if (week.nightsLeft > 0) (week.stillNeededCents + week.nightsLeft - 1) / week.nightsLeft else 0L
        return "You are a practical budgeting coach for a rideshare driver. Reply in under 70 words, " +
            "plain text, one short paragraph, no lists or markdown. Never invent a number.\n\n" +
            "Tonight's minimum to earn: ${Money.format((target.totalCents - target.coveredCents).coerceAtLeast(0L))}. " +
            "Gas and food allowance for the shift: ${Money.format(target.allowanceCents)}. " +
            "Bills due inside the funding window: ${Money.format(target.dueTotalCents)}. " +
            "Nights in the next seven days: ${week.nightsLeft}, with " +
            "${Money.format(week.stillNeededCents)} still to make, about " +
            "${Money.format(perNight)} a night. " +
            "A typical shift is ${Coach.shiftHoursLabel(settings.shiftMinutes)} hours " +
            "starting at ${Dates.clockLabel(settings.shiftStartTime)}. " +
            "Offer floor: ${Money.format(settings.minPerMileCents)} a mile, " +
            "${Money.format(settings.minPerHourCents)} an hour, pickups under " +
            "${settings.maxPickupMinutes} minutes.\n\n" +
            "What is the single most useful thing this driver should do tonight?"
    }
}
