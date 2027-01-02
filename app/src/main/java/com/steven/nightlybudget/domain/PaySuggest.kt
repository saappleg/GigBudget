package com.steven.nightlybudget.domain

import java.time.LocalDate

/** How to pay one bill, and the sentence that explains why. */
data class PaySuggestion(
    val allocations: Map<Account, Long>,
    val owedCents: Long,
    /** False when the money in hand is not enough and a part payment is the honest answer. */
    val coversOwed: Boolean,
    val reason: String,
) {
    val totalCents: Long get() = allocations.values.sumOf { it }
    val hasSuggestion: Boolean get() = allocations.isNotEmpty()
    val primary: Account? get() = allocations.maxByOrNull { it.value }?.key

    /** "Bank $120.00 · Cash $30.00", the split as one line. */
    val summary: String
        get() = allocations.entries
            .sortedByDescending { it.value }
            .joinToString(" · ") { (account, cents) -> "${account.label} ${Money.format(cents)}" }
}

/**
 * Which account a bill should come out of.
 *
 * The pay dialog already knows four balances, so it could always fill them largest-first — which is
 * exactly the wrong habit when the bank balance is rent and the Uber balance is gas. This keeps each
 * account's next week of named bills where it is, then pays from the account that covers the bill and
 * leaves the least behind: the bill the driver named the account for, unless that account cannot
 * carry it, and otherwise the smallest account that can. When no single account can, it splits, and
 * when even the split is short it says so instead of pretending a part payment is the whole thing.
 */
object PaySuggest {
    fun forItem(state: AppState, item: BudgetItem, today: LocalDate): PaySuggestion {
        val owed = item.amountDueCents
        if (owed <= 0L) {
            return PaySuggestion(
                emptyMap(),
                0L,
                true,
                DomainText.t("Nothing left to pay on this one.", "No queda nada por pagar en esta."),
            )
        }
        val named = item.payingAccount
        if (named != null && state.availableIn(named) >= owed) {
            return PaySuggestion(
                allocations = mapOf(named to owed),
                owedCents = owed,
                coversOwed = true,
                reason = DomainText.t(
                    "${named.label} is the account this bill is paid from, and it covers it.",
                    "${named.label} es la cuenta desde la que se paga esta factura y la cubre.",
                ),
            )
        }
        // What each account already owes for the bills named against it inside the week, so a
        // suggestion does not spend money another bill is waiting on.
        val committed = committedByAccount(state, today, excluding = item.id)
        val free = state.allAccounts().associateWith { account ->
            (state.availableIn(account) - committed[account].orZero()).coerceAtLeast(0L)
        }
        val sole = state.allAccounts().filter { free.getValue(it) >= owed }.minByOrNull { free.getValue(it) }
        if (sole != null) {
            val why = if (named != null) {
                DomainText.t(
                    "${named.label} cannot cover it without its own bills; ${sole.label} can, and keeps its next week covered too.",
                    "${named.label} no puede cubrirla sin sus propias facturas; ${sole.label} sí puede y también deja cubierta su próxima semana.",
                )
            } else {
                DomainText.t(
                    "${sole.label} covers it and leaves the next week of bills where they are.",
                    "${sole.label} la cubre y deja las facturas de la próxima semana en su lugar.",
                )
            }
            return PaySuggestion(mapOf(sole to owed), owed, true, why)
        }
        val split = split(owed, free)
        if (split.second == 0L) {
            return PaySuggestion(
                split.first,
                owed,
                true,
                DomainText.t(
                    "No single account covers it, so this split pays it without moving another bill's money.",
                    "Ninguna cuenta sola la cubre, así que este reparto la paga sin mover el dinero de otra factura.",
                ),
            )
        }
        // The reserved money is not enough. Fall back to the plain balances, and be clear about it.
        val plain = state.allAccounts().associateWith { state.availableIn(it) }
        val fallback = split(owed, plain)
        return PaySuggestion(
            allocations = fallback.first,
            owedCents = owed,
            coversOwed = fallback.second == 0L,
            reason = if (fallback.second == 0L) {
                DomainText.t(
                    "The next week's bills are already spoken for, so this reaches into that money. Paying it leaves those nights to make it up.",
                    "Las facturas de la próxima semana ya están comprometidas, así que esto toma de ese dinero. Al pagarla, esas noches tendrán que recuperarlo.",
                )
            } else {
                DomainText.t(
                    "The accounts in hand do not cover this: ${Money.format(fallback.second)} would still be owed.",
                    "Las cuentas disponibles no cubren esto: aún se deberían ${Money.format(fallback.second)}.",
                )
            },
        )
    }

    /** Greedy split from the largest free balance down; returns the split and what is still owed. */
    private fun split(owed: Long, available: Map<Account, Long>): Pair<Map<Account, Long>, Long> {
        var need = owed
        val out = linkedMapOf<Account, Long>()
        available.keys.sortedByDescending { available[it].orZero() }.forEach { account ->
            if (need <= 0L) return@forEach
            val take = minOf(need, available[account].orZero())
            if (take > 0L) {
                out[account] = take
                need -= take
            }
        }
        return out to need
    }

    /**
     * The next week of bills, by the account each one says it is paid from. Bills with no account
     * named are not counted against any one of them: the driver never said which pot they come from.
     */
    fun committedByAccount(
        state: AppState,
        today: LocalDate,
        excluding: String? = null,
    ): Map<Account, Long> {
        val horizon = Horizon.read(state, today, days = 7)
        val byId = state.items.associateBy { it.id }
        val out = mutableMapOf<Account, Long>()
        horizon.rows.forEach { row ->
            if (row.itemId == excluding) return@forEach
            val account = byId[row.itemId]?.payingAccount ?: return@forEach
            out[account] = (out[account] ?: 0L) + row.cents
        }
        return out
    }

    private fun Long?.orZero(): Long = this ?: 0L
}
