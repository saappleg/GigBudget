package com.steven.nightlybudget.domain

/**
 * A night’s earnings grouped by where the work came from. Balances are deliberately not consulted:
 * moving money between platform accounts must not rewrite the source of an earning.
 */
data class EarningsSource(
    val account: Account?,
    val label: String,
    val cents: Long,
)

/** Source attribution for the earnings recorded on one driving night. */
object EarningsSources {
    fun forNight(
        shifts: List<Shift>,
        date: String,
        gigs: List<Account> = Account.GIGS,
    ): List<EarningsSource> {
        val nightShifts = shifts.filter { it.date == date }
        if (nightShifts.isEmpty()) return emptyList()
        // Any app with money on these nights is read too, so a removed app's past earnings stay
        // attributed instead of folding into cash.
        val platforms = (gigs + nightShifts.flatMap { it.gigAccountsOn }).distinct()

        return buildList {
            platforms.forEach { platform ->
                val platformPaid = nightShifts.sumOf { shift ->
                    (shift.earningsFor(platform) + shift.tipsFor(platform)).coerceAtLeast(0L)
                }
                // A cash-paid tip still came from the selected app. Quick-entry fare details preserve
                // that source even though the amount was credited to Cash.
                val cashTips = nightShifts.sumOf { shift ->
                    shift.fares.asSequence()
                        .filter { it.platform == platform && it.tipInCash }
                        .sumOf { it.tipCents.coerceAtLeast(0L) }
                }
                // Cash rides are Uber work; their recorded earnings stay separate from the Uber
                // balance so they are counted once here without depending on where that balance sits.
                val cashRide = if (platform == Account.UBER) {
                    nightShifts.sumOf { it.cashRideCents.coerceAtLeast(0L) }
                } else {
                    0L
                }
                val total = platformPaid + cashTips + cashRide
                if (total > 0L) add(EarningsSource(platform, platform.label, total))
            }

            val detailedCashTips = nightShifts.sumOf { shift ->
                shift.fares.asSequence()
                    .filter { it.tipInCash }
                    .sumOf { it.tipCents.coerceAtLeast(0L) }
            }
            // Older/manual shift entries may have cash tips without a fare row to identify an app.
            val unassignedCash = (
                nightShifts.sumOf { it.cashTipsCents.coerceAtLeast(0L) } - detailedCashTips
            ).coerceAtLeast(0L)
            if (unassignedCash > 0L) {
                add(EarningsSource(Account.CASH, Account.CASH.label, unassignedCash))
            }

            val positiveAdjustment = nightShifts.sumOf { it.adjustmentCents }.coerceAtLeast(0L)
            if (positiveAdjustment > 0L) {
                add(EarningsSource(null, DomainText.t("Adjustment", "Ajuste"), positiveAdjustment))
            }
        }
    }
}