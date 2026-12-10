package com.postpole.dozelog.domain.format

import java.time.Duration

private const val MIN_PER_HOUR = 60L
private const val MIN_PER_DAY = 24 * MIN_PER_HOUR

/**
 * Whole minutes as "48m", "2h 48m" or "1d 2h". The letters are unit symbols, like "ml" and "kg".
 * A negative duration reads as "0m".
 */
fun formatDuration(duration: Duration): String {
    val total = duration.toMinutes().coerceAtLeast(0)
    val days = total / MIN_PER_DAY
    val hours = total % MIN_PER_DAY / MIN_PER_HOUR
    val minutes = total % MIN_PER_HOUR
    return when {
        days > 0 -> "${days}d ${hours}h"
        hours > 0 -> "${hours}h ${minutes}m"
        else -> "${minutes}m"
    }
}

/** Same as [formatDuration] for a length in milliseconds. */
fun formatDurationMs(ms: Long): String = formatDuration(Duration.ofMillis(ms))
