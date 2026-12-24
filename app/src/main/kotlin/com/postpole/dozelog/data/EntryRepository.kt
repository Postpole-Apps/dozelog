package com.postpole.dozelog.data

import com.postpole.dozelog.data.db.BreastSegment
import com.postpole.dozelog.data.db.BreastSegmentDao
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.data.db.LogEntryDao
import com.postpole.dozelog.data.id.DeviceIdProvider
import com.postpole.dozelog.domain.totals.TotalsEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/** Entries and their breast segments, as the inputs of [TotalsEngine]. */
data class LogSlice(val entries: List<LogEntry>, val segments: List<BreastSegment>)

@Singleton
class EntryRepository @Inject constructor(
    private val entries: LogEntryDao,
    private val segments: BreastSegmentDao,
    private val transactor: Transactor,
    private val deviceIds: DeviceIdProvider,
    private val clock: Clock,
) {
    suspend fun insert(entry: LogEntry, segmentRows: List<BreastSegment> = emptyList()) {
        val device = deviceIds.get()
        val now = clock.millis()
        transactor.inTransaction {
            entries.insert(entry.copy(updatedAt = now, deviceId = device))
            segmentRows.forEach { segments.insert(it.copy(entryId = entry.id, updatedAt = now, deviceId = device)) }
        }
    }

    /** Updates the entry, and inserts or updates each of [segmentRows]. */
    suspend fun update(entry: LogEntry, segmentRows: List<BreastSegment> = emptyList()) {
        val device = deviceIds.get()
        transactor.inTransaction {
            val previous = entries.getById(entry.id) ?: throw NoSuchElementException("Entry not found")
            val now = clock.millis()
            entries.update(
                entry.copy(
                    createdAt = previous.createdAt,
                    updatedAt = nextUpdatedAt(now, previous.updatedAt),
                    deviceId = device,
                    deleted = previous.deleted,
                ),
            )
            segmentRows.forEach { segment ->
                val old = segments.getById(segment.id)
                if (old == null) {
                    segments.insert(segment.copy(entryId = entry.id, updatedAt = now, deviceId = device))
                } else {
                    segments.update(
                        segment.copy(
                            entryId = old.entryId,
                            createdAt = old.createdAt,
                            updatedAt = nextUpdatedAt(now, old.updatedAt),
                            deviceId = device,
                            deleted = old.deleted,
                        ),
                    )
                }
            }
        }
    }

    /**
     * Updates the entry and makes [segmentRows] its live segments, in one transaction. Live segments that are
     * not in [segmentRows] are soft-deleted (so none is orphaned); a row that already exists, deleted or not,
     * is updated and revived, otherwise it is inserted. Used by edits and by their Undo.
     */
    suspend fun updateReplacingSegments(entry: LogEntry, segmentRows: List<BreastSegment>) {
        val device = deviceIds.get()
        transactor.inTransaction {
            val previous = entries.getById(entry.id) ?: throw NoSuchElementException("Entry not found")
            val now = clock.millis()
            entries.update(
                entry.copy(
                    createdAt = previous.createdAt,
                    updatedAt = nextUpdatedAt(now, previous.updatedAt),
                    deviceId = device,
                    deleted = previous.deleted,
                ),
            )
            val keep = segmentRows.mapTo(HashSet()) { it.id }
            segments.forEntry(entry.id).filter { it.id !in keep }.forEach { stale ->
                segments.update(stale.copy(updatedAt = nextUpdatedAt(now, stale.updatedAt), deviceId = device, deleted = true))
            }
            segmentRows.forEach { segment ->
                val old = segments.getById(segment.id)
                if (old == null) {
                    segments.insert(segment.copy(entryId = entry.id, updatedAt = now, deviceId = device, deleted = false))
                } else {
                    segments.update(
                        segment.copy(
                            entryId = old.entryId,
                            createdAt = old.createdAt,
                            updatedAt = nextUpdatedAt(now, old.updatedAt),
                            deviceId = device,
                            deleted = false,
                        ),
                    )
                }
            }
        }
    }

    /** Soft-deletes the entry and its segments with one shared `updatedAt`. */
    suspend fun softDelete(id: String) {
        val device = deviceIds.get()
        transactor.inTransaction {
            val entry = entries.getById(id)?.takeUnless { it.deleted } ?: return@inTransaction
            val ts = nextUpdatedAt(clock.millis(), entry.updatedAt, segments.maxUpdatedAtForEntry(id))
            segments.softDeleteForEntry(id, ts, device)
            entries.setDeleted(id, true, ts, device)
        }
    }

    suspend fun undoDelete(id: String) {
        val device = deviceIds.get()
        transactor.inTransaction {
            val entry = entries.getById(id)?.takeIf { it.deleted } ?: return@inTransaction
            val ts = nextUpdatedAt(clock.millis(), entry.updatedAt)
            entries.setDeleted(id, false, ts, device)
            segments.undoForEntry(id, entry.updatedAt, ts, device)
        }
    }

    /** Entries of the local [day] in [zone], including a sleep that began the night before. */
    fun observeDay(babyId: String, day: LocalDate, zone: ZoneId): Flow<LogSlice> {
        val range = TotalsEngine.dayRange(day, zone)
        return observeRange(babyId, range.start, range.end)
    }

    /** Entries starting in `[from, to)`, plus any entry that began earlier and runs past [from]. */
    fun observeRange(babyId: String, from: Instant, to: Instant): Flow<LogSlice> {
        val fromMs = from.toEpochMilli()
        val toMs = to.toEpochMilli()
        return combine(
            entries.observeOverlapping(babyId, fromMs, toMs),
            segments.observeOverlapping(babyId, fromMs, toMs),
        ) { e, s -> LogSlice(e, s) }
    }

    /** Most recent completed BREAST or BOTTLE entry. */
    fun latestFeed(babyId: String): Flow<LogEntry?> = entries.latestFeed(babyId)

    /** Running timers (`endAt == null`), newest first. */
    fun running(babyId: String): Flow<List<LogEntry>> = entries.running(babyId)

    /** True while any baby has a running or paused timer. */
    fun observeAnyRunning(): Flow<Boolean> = entries.observeAnyRunning()

    /** The amount of this baby's most recent bottle, or null without one. */
    fun lastBottleMl(babyId: String): Flow<Double?> = entries.observeLastBottleMl(babyId)

    /** The amounts (ml) of this baby's latest active bottles, newest first, with repeats. Feeds the quick-log chips. */
    fun recentBottleAmounts(babyId: String, limit: Int = RECENT_BOTTLE_ROWS): Flow<List<Double>> =
        entries.observeRecentBottleAmounts(babyId, limit)

    /** How many active entries this baby has, ever. */
    fun countForBaby(babyId: String): Flow<Int> = entries.observeCountForBaby(babyId)

    fun countAllActive(): Flow<Int> = entries.countAllActive()

    /** True while any baby has an active breast or bottle entry. */
    fun observeAnyFeed(): Flow<Boolean> = entries.observeAnyFeed()

    /** True while any baby has an active sleep entry. */
    fun observeAnySleep(): Flow<Boolean> = entries.observeAnySleep()

    /** Distinct local days (in [zone]) that have at least one entry, oldest first. */
    fun distinctDaysWithEntries(babyId: String, zone: ZoneId): Flow<List<LocalDate>> =
        entries.observeStartTimes(babyId).map { starts ->
            starts.map { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }.distinct()
        }

    /** Distinct local days (in [zone]) with at least one active entry, any baby. */
    suspend fun countDaysWithEntries(zone: ZoneId): Int =
        entries.allStartTimes().mapTo(HashSet()) { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }.size

    /** Feed entries per local day for the [days] days up to and including [today], oldest first. */
    fun observeDailyFeedCounts(today: LocalDate, days: Int, zone: ZoneId): Flow<List<Int>> {
        val first = today.minusDays((days - 1).toLong())
        return entries.observeFeedStartTimes(first.atStartOfDay(zone).toInstant().toEpochMilli()).map { starts ->
            val perDay = starts.groupingBy { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }.eachCount()
            List(days) { perDay[first.plusDays(it.toLong())] ?: 0 }
        }
    }

    private companion object {
        const val RECENT_BOTTLE_ROWS = 30
    }
}
