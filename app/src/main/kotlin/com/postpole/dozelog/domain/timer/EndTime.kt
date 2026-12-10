package com.postpole.dozelog.domain.timer

import java.time.LocalTime
import java.time.ZoneId

/** Whether an end time is allowed: `start <= end <= now`. */
enum class EndTimeCheck { OK, BEFORE_START, AFTER_NOW }

object EndTime {
    fun validate(endMs: Long, startMs: Long, nowMs: Long): EndTimeCheck = when {
        endMs < startMs -> EndTimeCheck.BEFORE_START
        endMs > nowMs -> EndTimeCheck.AFTER_NOW
        else -> EndTimeCheck.OK
    }

    /** The latest instant at clock time [time] that is not after now (23:50 at 00:05 is yesterday). */
    fun resolve(time: LocalTime, nowMs: Long, zone: ZoneId): Long {
        val today = java.time.Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val candidate = today.atTime(time).atZone(zone).toInstant().toEpochMilli()
        return if (candidate > nowMs) today.minusDays(1).atTime(time).atZone(zone).toInstant().toEpochMilli() else candidate
    }
}
