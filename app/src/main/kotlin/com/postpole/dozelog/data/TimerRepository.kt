package com.postpole.dozelog.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import com.postpole.dozelog.data.db.BreastSegment
import com.postpole.dozelog.data.db.BreastSegmentDao
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.data.db.LogEntryDao
import com.postpole.dozelog.data.db.PumpMode
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.data.db.SleepPlace
import com.postpole.dozelog.data.id.newId
import com.postpole.dozelog.domain.timer.TimerEngine
import com.postpole.dozelog.domain.timer.TimerKind
import com.postpole.dozelog.domain.timer.TimerSnapshot
import com.postpole.dozelog.telemetry.AllowedEvent
import com.postpole.dozelog.telemetry.Breadcrumb
import com.postpole.dozelog.telemetry.Telemetry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

/** Pump volumes entered on the pump volume sheet. Every field is optional. */
data class PumpVolumes(val leftMl: Double? = null, val rightMl: Double? = null)

/** Extras saved with a stopped timer. */
data class StopDetails(
    /** Epoch ms of the real end, chosen on the end-time sheet; null means now. */
    val endAt: Long? = null,
    val pump: PumpVolumes = PumpVolumes(),
    val sleepPlace: SleepPlace? = null,
    val note: String? = null,
)

/**
 * Timers live in Room as `LogEntry` rows with `endAt = null`. Only start times, side segments and the
 * pump pause marker are stored; elapsed time is computed by [TimerEngine]. All commands run one at a time,
 * so a notification action and a tap never interleave.
 */
@Singleton
class TimerRepository @Inject constructor(
    private val entryDao: LogEntryDao,
    private val segmentDao: BreastSegmentDao,
    private val entries: EntryRepository,
    private val dataStore: DataStore<Preferences>,
    private val telemetry: Telemetry,
    private val clock: Clock,
    private val zone: ZoneId,
    private val random: Random,
) {
    private val mutex = Mutex()

    // ---- reads -------------------------------------------------------------------------------

    /** Every baby's running or paused timers, oldest first. Re-emits on any timer write or pump pause change. */
    fun observeRunning(): Flow<List<TimerSnapshot>> =
        combine(entryDao.runningAll(), segmentDao.forRunning(), dataStore.data) { rows, segments, prefs ->
            rows.mapNotNull { entry ->
                if (TimerKind.of(entry.type) == null) return@mapNotNull null
                TimerSnapshot(entry, segments.filter { it.entryId == entry.id }, prefs[pausedKey(entry.id)])
            }
        }

    fun observeRunning(babyId: String): Flow<List<TimerSnapshot>> =
        observeRunning().map { all -> all.filter { it.babyId == babyId } }

    suspend fun running(babyId: String): List<TimerSnapshot> = observeRunning(babyId).first()

    suspend fun snapshot(entryId: String): TimerSnapshot? = snapshotOf(entryId)

    private suspend fun snapshotOf(entryId: String): TimerSnapshot? {
        val entry = entryDao.getById(entryId)?.takeIf { !it.deleted && it.endAt == null } ?: return null
        if (TimerKind.of(entry.type) == null) return null
        return TimerSnapshot(entry, segmentDao.forEntry(entryId), dataStore.data.first()[pausedKey(entryId)])
    }

    // ---- start -------------------------------------------------------------------------------

    /** Starts a breastfeed with the first segment open on [side]. */
    suspend fun startBreast(babyId: String, side: Side): LogEntry = mutex.withLock {
        val now = clock.millis()
        val entry = newEntry(babyId, TimerKind.BREAST, now, pumpMode = null)
        entries.insert(entry, listOf(newSegment(entry.id, side, now)))
        started()
        entry
    }

    suspend fun startPump(babyId: String, mode: PumpMode): LogEntry = mutex.withLock {
        val entry = newEntry(babyId, TimerKind.PUMP, clock.millis(), pumpMode = mode)
        entries.insert(entry)
        started()
        entry
    }

    suspend fun startSleep(babyId: String): LogEntry = mutex.withLock {
        val entry = newEntry(babyId, TimerKind.SLEEP, clock.millis(), pumpMode = null)
        entries.insert(entry)
        started()
        entry
    }

    // ---- breastfeed sides --------------------------------------------------------------------

    /**
     * Left or Right: with nothing open it opens a segment on [side]; on the other side it closes the open
     * segment and opens a new one; on the running side it does nothing.
     */
    suspend fun tapSide(entryId: String, side: Side) = mutex.withLock {
        val s = snapshotOf(entryId)?.takeIf { it.kind == TimerKind.BREAST } ?: return@withLock
        val open = TimerEngine.openSegment(s)
        if (open?.side == side) return@withLock
        val now = clock.millis()
        val closed = open?.copy(endAt = maxOf(now, open.startAt))
        entries.update(s.entry, listOfNotNull(closed) + newSegment(entryId, side, now))
    }

    /** Closes the open segment and opens the other side; while paused it opens the side after the last one. */
    suspend fun switchSide(entryId: String) {
        val s = snapshotOf(entryId)?.takeIf { it.kind == TimerKind.BREAST } ?: return
        val current = TimerEngine.runningSide(s) ?: TimerEngine.lastSide(s) ?: Side.LEFT
        tapSide(entryId, other(current))
    }

    private fun other(side: Side) = if (side == Side.LEFT) Side.RIGHT else Side.LEFT

    // ---- pause and resume --------------------------------------------------------------------

    suspend fun pause(entryId: String) = mutex.withLock {
        val s = snapshotOf(entryId) ?: return@withLock
        val now = clock.millis()
        when (s.kind) {
            TimerKind.BREAST -> TimerEngine.openSegment(s)?.let { open ->
                entries.update(s.entry, listOf(open.copy(endAt = maxOf(now, open.startAt))))
            }
            TimerKind.PUMP -> if (s.pausedAt == null) dataStore.edit { it[pausedKey(entryId)] = now }
            TimerKind.SLEEP -> Unit
        }
    }

    suspend fun resume(entryId: String) = mutex.withLock {
        val s = snapshotOf(entryId) ?: return@withLock
        val now = clock.millis()
        when (s.kind) {
            TimerKind.BREAST -> if (TimerEngine.openSegment(s) == null) {
                val side = TimerEngine.lastSide(s) ?: Side.LEFT
                entries.update(s.entry, listOf(newSegment(entryId, side, now)))
            }
            TimerKind.PUMP -> s.pausedAt?.let { pausedAt ->
                entries.update(s.entry.copy(pausedMs = s.entry.pausedMs + (now - pausedAt).coerceAtLeast(0)))
                dataStore.edit { it.remove(pausedKey(entryId)) }
            }
            TimerKind.SLEEP -> Unit
        }
    }

    suspend fun togglePause(entryId: String) {
        val s = snapshotOf(entryId) ?: return
        if (TimerEngine.isPaused(s)) resume(entryId) else pause(entryId)
    }

    suspend fun setPumpMode(entryId: String, mode: PumpMode) = mutex.withLock {
        val s = snapshotOf(entryId)?.takeIf { it.kind == TimerKind.PUMP } ?: return@withLock
        entries.update(s.entry.copy(pumpMode = mode))
    }

    // ---- stop and discard --------------------------------------------------------------------

    /** Saves the timer: `endAt` = the chosen end or now, the open segment closed. Returns null if it no longer runs. */
    suspend fun stop(entryId: String, details: StopDetails = StopDetails()): LogEntry? = mutex.withLock {
        val s = snapshotOf(entryId) ?: return@withLock null
        val now = clock.millis()
        val endAt = (details.endAt ?: now).coerceAtLeast(s.entry.startAt)
        var entry = s.entry.copy(endAt = endAt)
        val closed = mutableListOf<BreastSegment>()
        when (s.kind) {
            TimerKind.BREAST -> TimerEngine.openSegment(s)?.let { closed += it.copy(endAt = maxOf(endAt, it.startAt)) }
            TimerKind.PUMP -> {
                val pausedAt = s.pausedAt
                val extra = if (pausedAt != null) (endAt - pausedAt).coerceAtLeast(0) else 0L
                entry = entry.copy(
                    pausedMs = entry.pausedMs + extra,
                    pumpLeftMl = details.pump.leftMl,
                    pumpRightMl = details.pump.rightMl,
                )
            }
            TimerKind.SLEEP -> entry = entry.copy(
                sleepPlace = details.sleepPlace,
                note = details.note?.trim()?.takeIf { it.isNotEmpty() },
            )
        }
        entries.update(entry, closed)
        if (s.pausedAt != null) dataStore.edit { it.remove(pausedKey(entryId)) }
        telemetry.breadcrumb(Breadcrumb.TIMER_STOP)
        telemetry.log(AllowedEvent.ENTRY_SAVED)
        entry
    }

    /** Soft-deletes the running entry and its segments. */
    suspend fun discard(entryId: String) = mutex.withLock {
        val s = snapshotOf(entryId) ?: return@withLock
        entries.softDelete(entryId)
        if (s.pausedAt != null) dataStore.edit { it.remove(pausedKey(entryId)) }
        telemetry.breadcrumb(Breadcrumb.TIMER_STOP)
    }

    // ---- helpers -----------------------------------------------------------------------------

    private fun started() = telemetry.breadcrumb(Breadcrumb.TIMER_START)

    private fun newEntry(babyId: String, kind: TimerKind, now: Long, pumpMode: PumpMode?) = LogEntry(
        id = newId(clock, random), babyId = babyId, type = kind.entryType, startAt = now, endAt = null,
        zoneOffsetMin = zone.rules.getOffset(clock.instant()).totalSeconds / SECONDS_PER_MINUTE,
        bottleContent = null, amountMl = null, pumpLeftMl = null, pumpRightMl = null, pumpMode = pumpMode,
        diaperKind = null, sleepPlace = null, solidsText = null, solidsAmount = null, solidsUnit = null,
        note = null, createdAt = now, updatedAt = now, deviceId = "",
    )

    private fun newSegment(entryId: String, side: Side, now: Long) = BreastSegment(
        id = newId(clock, random), entryId = entryId, side = side, startAt = now, endAt = null,
        createdAt = now, updatedAt = now, deviceId = "",
    )

    companion object {
        private const val SECONDS_PER_MINUTE = 60
        private const val PAUSED_PREFIX = "pump_paused_at:"

        /** `pump_paused_at:<entryId>` in the settings DataStore (epoch ms). */
        fun pausedKey(entryId: String) = longPreferencesKey(PAUSED_PREFIX + entryId)
    }
}
