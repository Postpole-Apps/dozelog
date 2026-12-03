package com.postpole.dozelog.data

import com.postpole.dozelog.data.db.BreastSegment
import com.postpole.dozelog.data.db.EntryDao
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.data.id.DeviceIdProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

class EntryRepository(
    private val entries: EntryDao,
    private val transactor: Transactor,
    private val deviceIds: DeviceIdProvider,
    private val clock: Clock,
) {
    /**
     * Entries that overlap the local [day] in [zone]: they start in it, or a timed entry (sleep)
     * started earlier and ends after the day began. The totals engine decides what counts where.
     */
    fun observeDay(babyId: String, day: LocalDate, zone: ZoneId): Flow<List<LogEntry>> =
        observeRange(babyId, day.startMs(zone), day.plusDays(1).startMs(zone))

    /** Entries overlapping `[fromMs, toMs)`. */
    fun observeRange(babyId: String, fromMs: Long, toMs: Long): Flow<List<LogEntry>> =
        entries.observeRange(babyId, fromMs, toMs)

    fun observeSegmentsDay(babyId: String, day: LocalDate, zone: ZoneId): Flow<List<BreastSegment>> =
        entries.observeSegmentsInRange(babyId, day.startMs(zone), day.plusDays(1).startMs(zone))

    fun observeSegmentsRange(babyId: String, fromMs: Long, toMs: Long): Flow<List<BreastSegment>> =
        entries.observeSegmentsInRange(babyId, fromMs, toMs)

    /** The most recent completed breast or bottle feed. Pump and solids are not feeds. */
    fun latestFeed(babyId: String): Flow<LogEntry?> = entries.latestFeed(babyId)

    /** The running timer (breast, pump or sleep with no end), if any. */
    fun running(babyId: String): Flow<LogEntry?> = entries.running(babyId)

    fun countAllActive(): Flow<Int> = entries.countAllActive()

    /** Local days (in [zone]) on which the baby has at least one live entry, oldest first. */
    fun distinctDaysWithEntries(babyId: String, zone: ZoneId): Flow<List<LocalDate>> =
        entries.observeStartTimes(babyId).map { starts ->
            starts.map { java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }.distinct()
        }

    /** Inserts [entry] and its [segments] atomically, filling in the sync fields. */
    suspend fun insert(entry: LogEntry, segments: List<BreastSegment> = emptyList()): LogEntry {
        val deviceId = deviceIds.get()
        return transactor.run {
            val now = nextUpdatedAt(clock, 0)
            val stored = entry.copy(createdAt = now, updatedAt = now, deviceId = deviceId, deleted = false)
            entries.insert(stored)
            if (segments.isNotEmpty()) {
                entries.upsertSegments(
                    segments.map {
                        it.copy(entryId = stored.id, createdAt = now, updatedAt = now, deviceId = deviceId, deleted = false)
                    },
                )
            }
            stored
        }
    }

    /** Updates [entry] and upserts [segments] (new or changed ones) in one transaction. */
    suspend fun update(entry: LogEntry, segments: List<BreastSegment> = emptyList()): LogEntry {
        val deviceId = deviceIds.get()
        return transactor.run {
            val stored = entry.copy(updatedAt = nextUpdatedAt(clock, entry.updatedAt), deviceId = deviceId)
            entries.update(stored)
            if (segments.isNotEmpty()) {
                entries.upsertSegments(
                    segments.map {
                        val stamp = nextUpdatedAt(clock, it.updatedAt)
                        it.copy(
                            entryId = stored.id,
                            createdAt = if (it.createdAt == 0L) stamp else it.createdAt,
                            updatedAt = stamp,
                            deviceId = deviceId,
                            deleted = false,
                        )
                    },
                )
            }
            stored
        }
    }

    /**
     * Soft-deletes the entry and its segments in one transaction with the same `updatedAt`.
     * Returns the tombstone to hand to [undoDelete], or null if there was no such live entry.
     */
    suspend fun softDelete(id: String): LogEntry? {
        val deviceId = deviceIds.get()
        return transactor.run {
            val current = entries.getActive(id) ?: return@run null
            val stamp = maxOf(nextUpdatedAt(clock, current.updatedAt), entries.maxSegmentStamp(id) + 1)
            entries.tombstone(id, deviceId, stamp)
            entries.tombstoneSegments(id, deviceId, stamp)
            current.copy(deleted = true, updatedAt = stamp, deviceId = deviceId)
        }
    }

    /** Restores a tombstone from [softDelete] and the segments deleted with it, bumping `updatedAt`. */
    suspend fun undoDelete(tombstone: LogEntry): LogEntry {
        val deviceId = deviceIds.get()
        return transactor.run {
            val stamp = nextUpdatedAt(clock, tombstone.updatedAt)
            val restored = tombstone.copy(deleted = false, updatedAt = stamp, deviceId = deviceId)
            entries.update(restored)
            entries.restoreSegments(tombstone.id, tombstone.updatedAt, deviceId, stamp)
            restored
        }
    }

    private fun LocalDate.startMs(zone: ZoneId): Long = atStartOfDay(zone).toInstant().toEpochMilli()
}
