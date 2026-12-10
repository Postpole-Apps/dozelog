package com.postpole.dozelog.domain.format

import java.util.Locale

/** "7:05" below an hour, "1:07:05" from an hour up. Whole seconds, rounded down; negative counts as zero. */
fun formatTimerClock(elapsedMs: Long, locale: Locale = Locale.getDefault()): String {
    val totalSeconds = (elapsedMs / MS_PER_SECOND).coerceAtLeast(0)
    val hours = totalSeconds / SECONDS_PER_HOUR
    val minutes = totalSeconds % SECONDS_PER_HOUR / SECONDS_PER_MINUTE
    val seconds = totalSeconds % SECONDS_PER_MINUTE
    return if (hours > 0) {
        String.format(locale, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(locale, "%d:%02d", minutes, seconds)
    }
}

private const val MS_PER_SECOND = 1000L
private const val SECONDS_PER_MINUTE = 60L
private const val SECONDS_PER_HOUR = 3600L
