package com.steven.nightlybudget.domain

import java.time.LocalDate
import java.util.UUID

/**
 * Turns an earnings screen into nights for one platform.
 *
 * [ShiftScanner] guesses the platform from the brand name in the text, which is right when the whole
 * screen was captured and wrong the moment the screenshot is cropped to the figures — the guess then
 * falls back to Uber and Lyft money lands in Uber's column. Here the driver states the platform, and
 * the same parse is reused so nothing else about reading the screen changes.
 */
object EarningsImport {

    fun parse(text: String, today: LocalDate, platform: Account): List<ScannedShift> =
        ShiftScanner.parse(text, today).map { it.copy(platform = platform) }

    /** What the import is worth, shown before it lands. */
    fun totalCents(nights: List<ScannedShift>): Long = nights.sumOf { it.cents }

    /**
     * A night already logged is amended, never added beside itself. Importing a week twice, or
     * importing Lyft after logging Uber for the same night, has to end with one row per night that
     * carries both platforms — a second row would count the night twice in every total, the week
     * forecast and the fuel log.
     */
    data class MergePlan(
        val amends: List<Shift>,
        val additions: List<ScannedShift>,
    ) {
        val nights: Int get() = amends.size + additions.size
        val isEmpty: Boolean get() = nights == 0
    }

    fun plan(existing: List<Shift>, nights: List<ScannedShift>): MergePlan {
        val logged = existing.associateBy { it.date }
        val amends = LinkedHashMap<String, Shift>()
        val additions = LinkedHashMap<String, ScannedShift>()
        for (night in nights) {
            val key = Dates.key(night.date)
            val current = amends[key] ?: logged[key]
            if (current == null) {
                // Last one wins if a screenshot lists the same night twice, rather than counting it twice.
                additions[key] = night
            } else {
                amends[key] = current.copy(
                    uberCents = if (night.platform == Account.UBER) night.cents else current.uberCents,
                    lyftCents = if (night.platform == Account.LYFT) night.cents else current.lyftCents,
                    gigCents = if (
                        night.platform.gig &&
                        night.platform != Account.UBER &&
                        night.platform != Account.LYFT
                    ) {
                        current.gigCents + (night.platform to night.cents)
                    } else {
                        current.gigCents
                    },
                    // A screen that named a time leaves one timed fare behind it. Re-importing the
                    // same screen replaces that entry instead of counting the hour twice.
                    fares = if (night.hasTime) {
                        current.fares.filterNot {
                            it.platform == night.platform && it.atMinute == night.atMinute
                        } + FareEntry(
                            id = UUID.randomUUID().toString(),
                            atMinute = night.atMinute,
                            platform = night.platform,
                            cents = night.cents,
                        )
                    } else {
                        current.fares
                    },
                )
            }
        }
        return MergePlan(amends = amends.values.toList(), additions = additions.values.toList())
    }
}
