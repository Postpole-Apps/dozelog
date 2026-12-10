package com.postpole.dozelog.domain.format

/** The big timer text: "05:07" below an hour, "1:05:07" from an hour up. Negative counts as zero. */
fun formatTimer(elapsedMs: Long): String {
    val totalSeconds = (elapsedMs / MS_PER_SECOND).coerceAtLeast(0L)
    val hours = totalSeconds / SECONDS_PER_HOUR
    val minutes = totalSeconds % SECONDS_PER_HOUR / SECONDS_PER_MINUTE
    val seconds = totalSeconds % SECONDS_PER_MINUTE
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds) else "%02d:%02d".format(minutes, seconds)
}

/** Whole minutes for a screen reader, which hears this once a minute. */
fun spokenMinutes(elapsedMs: Long): Int = (elapsedMs / MS_PER_MINUTE).coerceAtLeast(0L).toInt()

private const val MS_PER_SECOND = 1_000L
private const val MS_PER_MINUTE = 60_000L
private const val SECONDS_PER_MINUTE = 60L
private const val SECONDS_PER_HOUR = 3_600L
