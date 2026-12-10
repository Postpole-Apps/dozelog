package com.postpole.dozelog.domain.quicklog

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/** What the time row of a quick-log sheet has selected. Never a time after now. */
sealed interface StartTime {
    data object Now : StartTime

    data class MinutesAgo(val minutes: Int) : StartTime

    /** A clock time; the latest such time that is not after now (so 23:50 at 00:05 is yesterday). */
    data class Custom(val time: LocalTime) : StartTime

    fun resolve(now: Instant, zone: ZoneId): Instant = when (this) {
        Now -> now
        is MinutesAgo -> now.minusSeconds(minutes * SECONDS_PER_MINUTE)
        is Custom -> {
            val today = now.atZone(zone).toLocalDate()
            val candidate = today.atTime(time).atZone(zone).toInstant()
            if (candidate.isAfter(now)) today.minusDays(1).atTime(time).atZone(zone).toInstant() else candidate
        }
    }

    companion object {
        /** The "Started earlier?" presets. */
        val PRESET_MINUTES = listOf(5, 10, 15)
        private const val SECONDS_PER_MINUTE = 60L
    }
}
