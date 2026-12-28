package com.steven.nightlybudget.domain

/**
 * A night graded against what an hour of it is worth to the driver.
 *
 * The nightly number comes from bills, so a week with cheap bills reads as covered at any rate at
 * all: eight dollars an hour is a success when the rent is small. The offer floor answers a
 * different question — whether one ping is worth taking — and the coach's recommendation is about
 * that floor. This is the driver's own wage, applied to a night already worked, so the night itself
 * can be called thin without the bills having to be.
 */
data class NightHour(val earnedCents: Long, val minutes: Int, val floorCents: Long) {
    val perHourCents: Long get() = if (minutes <= 0) 0L else earnedCents * 60L / minutes
    val below: Boolean get() = floorCents > 0L && perHourCents < floorCents
    val shortPerHourCents: Long get() = (floorCents - perHourCents).coerceAtLeast(0L)

    /** "18.40/hr · 6.60 under your 25.00 floor", in the app's money format. */
    val line: String
        get() = if (below) {
            DomainText.t(
                "${Money.format(perHourCents)}/hr · ${Money.format(shortPerHourCents)} under your " +
                    "${Money.format(floorCents)} floor",
                "${Money.format(perHourCents)}/hora · ${Money.format(shortPerHourCents)} por debajo " +
                    "de tu umbral de ${Money.format(floorCents)}",
            )
        } else {
            DomainText.t(
                "${Money.format(perHourCents)}/hr · clears your ${Money.format(floorCents)} floor",
                "${Money.format(perHourCents)}/hora · supera tu umbral de ${Money.format(floorCents)}",
            )
        }
}

object NightFloor {
    /** Null when there is no floor, no hours or no money: an ungradeable night is not a bad one. */
    fun grade(earnedCents: Long, minutes: Int, floorCents: Long): NightHour? =
        if (floorCents <= 0L || minutes <= 0 || earnedCents <= 0L) null
        else NightHour(earnedCents = earnedCents, minutes = minutes, floorCents = floorCents)
}
