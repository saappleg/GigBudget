package com.steven.nightlybudget.domain

/**
 * A bill that keeps being paid a different amount from the one it describes itself with.
 *
 * The Pay dialog takes a one-off amount, which is the right thing for a bill that changes once — but
 * when it changes for good, the standing amount is never touched, and every target from then on is
 * quietly short by the difference. Rent that went up fifteen dollars is fifteen dollars missing from
 * every night for as long as nobody notices. The payment history is already kept per bill, so three
 * payments at the same new price are a reading rather than a guess.
 */
data class PriceDrift(
    val itemId: String,
    val name: String,
    val billCents: Long,
    val paidCents: Long,
    val payments: Int,
) {
    val differenceCents: Long get() = paidCents - billCents

    /** What the bill card prints: what it has actually been costing. */
    val line: String
        get() = DomainText.t(
            "${Money.format(paidCents)} paid the last $payments times · " +
                "the bill says ${Money.format(billCents)}",
            "Se pagó ${Money.format(paidCents)} las últimas $payments veces · " +
                "la factura dice ${Money.format(billCents)}",
        )
}

object BillDrift {
    /** Three payments is a price, not a one-off. */
    const val PAYMENTS = 3

    /** Every open bill whose last three payments agree with each other and disagree with the bill. */
    fun read(state: AppState): List<PriceDrift> =
        state.items.mapNotNull { item -> forItem(state, item) }

    fun forItem(state: AppState, item: BudgetItem): PriceDrift? {
        // A closed bill asks for nothing more, and a one-off amount was chosen on purpose: neither
        // is drift.
        if (item.closed || item.onceAmountCents != null) return null
        val paid = state.activity
            .filter { it.itemId == item.id }
            .sortedByDescending { it.recordedAtMillis }
            .map { event -> -event.changes.values.sum() }
            .filter { it > 0L }
            .take(PAYMENTS)
        if (paid.size < PAYMENTS) return null
        val price = paid.first()
        if (paid.any { it != price }) return null
        if (price == item.amountCents) return null
        return PriceDrift(
            itemId = item.id,
            name = item.name,
            billCents = item.amountCents,
            paidCents = price,
            payments = paid.size,
        )
    }
}
