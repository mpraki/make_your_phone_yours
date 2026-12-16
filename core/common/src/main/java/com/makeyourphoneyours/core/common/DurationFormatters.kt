package com.makeyourphoneyours.core.common

/** Human-readable formatters for durations, limits, and Patience Gate countdowns. */
object DurationFormatters {

    const val LIMIT_NO_LIMIT = -1
    const val LIMIT_ALWAYS_BLOCKED = 0

    fun formatLimitMinutes(limitMinutes: Int): String = when {
        limitMinutes == LIMIT_NO_LIMIT -> "No Limit"
        limitMinutes <= LIMIT_ALWAYS_BLOCKED -> "Always Blocked"
        limitMinutes < 60 -> "${limitMinutes}m"
        limitMinutes % 60 == 0 -> "${limitMinutes / 60}h"
        else -> "${limitMinutes / 60}h ${limitMinutes % 60}m"
    }

    fun formatUsedSeconds(seconds: Int): String {
        val safe = seconds.coerceAtLeast(0)
        val hours = safe / 3600
        val minutes = (safe % 3600) / 60
        val secs = safe % 60
        return when {
            hours > 0 && minutes > 0 -> "${hours}h ${minutes}m"
            hours > 0 -> "${hours}h"
            minutes > 0 -> "${minutes}m ${secs}s"
            else -> "${secs}s"
        }
    }

    fun formatRemainingSeconds(seconds: Int): String {
        val safe = seconds.coerceAtLeast(0)
        val hours = safe / 3600
        val minutes = (safe % 3600) / 60
        val secs = safe % 60
        return when {
            hours > 0 -> "${hours}h ${minutes}m left"
            minutes > 0 -> "${minutes}m ${secs}s left"
            else -> "${secs}s left"
        }
    }

    fun formatCountdown(seconds: Int): String {
        val safe = seconds.coerceAtLeast(0)
        val mins = safe / 60
        val secs = safe % 60
        return "%d:%02d".format(mins, secs)
    }
}
