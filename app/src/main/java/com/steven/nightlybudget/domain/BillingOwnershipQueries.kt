package com.steven.nightlybudget.domain

/** Play requires separate ownership requests for subscriptions and one-time products. */
enum class BillingProductGroup { SUBSCRIPTIONS, ONE_TIME }

sealed interface OwnershipPart<out T, out E> {
    data class Success<T>(val values: List<T>) : OwnershipPart<T, Nothing>
    data class Failure<E>(val error: E) : OwnershipPart<Nothing, E>
}

sealed interface OwnershipAnswer<out T, out E> {
    data class Complete<T>(val values: List<T>) : OwnershipAnswer<T, Nothing>
    data class Failed<E>(val error: E) : OwnershipAnswer<Nothing, E>
}

/** Only a complete, current pair of responses may change stored access. */
class BillingOwnershipQueries<T, E> {
    private var generation = 0L
    private var completed = false
    private val parts = mutableMapOf<BillingProductGroup, OwnershipPart<T, E>>()

    @Synchronized
    fun begin(): Long {
        generation++
        completed = false
        parts.clear()
        return generation
    }

    @Synchronized
    fun accept(
        request: Long,
        group: BillingProductGroup,
        part: OwnershipPart<T, E>,
    ): OwnershipAnswer<T, E>? {
        if (request != generation || completed || group in parts) return null
        parts[group] = part
        if (parts.size != BillingProductGroup.entries.size) return null
        completed = true
        val values = mutableListOf<T>()
        for (kind in BillingProductGroup.entries) {
            when (val result = parts.getValue(kind)) {
                is OwnershipPart.Success -> values.addAll(result.values)
                is OwnershipPart.Failure -> return OwnershipAnswer.Failed(result.error)
            }
        }
        return OwnershipAnswer.Complete(values)
    }
}
