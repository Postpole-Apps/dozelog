package com.postpole.dozelog.domain.quicklog

import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.data.id.newId
import java.time.Clock
import java.time.ZoneId
import kotlin.random.Random

/** Only bottle, diaper, solids and note entries can be logged again. Timers and growth cannot. */
val REPEATABLE_TYPES: Set<EntryType> = setOf(EntryType.BOTTLE, EntryType.DIAPER, EntryType.SOLIDS, EntryType.NOTE)

/**
 * The new entry for "Log again": [source]'s type and details, a fresh id, started now for [babyId]. Null when
 * the type cannot be repeated.
 */
fun repeatedEntry(source: LogEntry, babyId: String, clock: Clock, zone: ZoneId, random: Random): LogEntry? {
    if (source.type !in REPEATABLE_TYPES) return null
    val now = clock.instant()
    val ms = now.toEpochMilli()
    return source.copy(
        id = newId(clock, random), babyId = babyId, startAt = ms, endAt = ms,
        zoneOffsetMin = zone.rules.getOffset(now).totalSeconds / SECONDS_PER_MINUTE,
        createdAt = ms, updatedAt = ms, deviceId = "", deleted = false,
    )
}

private const val SECONDS_PER_MINUTE = 60
