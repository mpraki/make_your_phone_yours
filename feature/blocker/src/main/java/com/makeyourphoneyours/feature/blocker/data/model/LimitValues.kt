package com.makeyourphoneyours.feature.blocker.data.model

object LimitValues {
    const val NO_LIMIT = -1
    const val ALWAYS_BLOCKED = 0
    const val MIN_TIMED_MINUTES = 15
    const val MAX_TIMED_MINUTES = 720
    const val STEP_MINUTES = 15

    val TIMED_MINUTES: List<Int> = (MIN_TIMED_MINUTES..MAX_TIMED_MINUTES step STEP_MINUTES).toList()

    val ALL_VALID_LIMITS: List<Int> = listOf(ALWAYS_BLOCKED) + TIMED_MINUTES + listOf(NO_LIMIT)

    /**
     * Converts a limit value into a comparable strictness rank (lower = stricter).
     * `0 (Always Blocked)` -> `0`, timed -> `15..720`, `No Limit (-1)` -> `Int.MAX_VALUE`.
     */
    fun strictnessRank(limitMinutes: Int): Int = when {
        limitMinutes == NO_LIMIT -> Int.MAX_VALUE
        limitMinutes <= ALWAYS_BLOCKED -> ALWAYS_BLOCKED
        else -> limitMinutes
    }

    fun isValidLimit(limitMinutes: Int): Boolean = limitMinutes in ALL_VALID_LIMITS

    fun coerceToValidLimit(limitMinutes: Int): Int = when {
        limitMinutes == NO_LIMIT -> NO_LIMIT
        limitMinutes <= ALWAYS_BLOCKED -> ALWAYS_BLOCKED
        limitMinutes >= MAX_TIMED_MINUTES -> MAX_TIMED_MINUTES
        else -> {
            val rounded = ((limitMinutes + STEP_MINUTES / 2) / STEP_MINUTES) * STEP_MINUTES
            rounded.coerceIn(MIN_TIMED_MINUTES, MAX_TIMED_MINUTES)
        }
    }
}
