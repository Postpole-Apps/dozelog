package com.postpole.dozelog.domain.format

import java.time.Duration

/** "2h 48m" from an hour up, "40m" below it. Whole minutes, rounded down; negative counts as zero. */
fun formatDuration(duration: Duration): String {
    val totalMinutes = duration.toMinutes().coerceAtLeast(0)
    val hours = totalMinutes / MINUTES_PER_HOUR
    val minutes = totalMinutes % MINUTES_PER_HOUR
    return if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m"
}

private const val MINUTES_PER_HOUR = 60L
