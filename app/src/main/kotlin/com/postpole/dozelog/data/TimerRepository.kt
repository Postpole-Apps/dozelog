package com.postpole.dozelog.data

import com.postpole.dozelog.data.db.BreastSegment
import com.postpole.dozelog.data.db.BreastSegmentDao
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.data.db.LogEntryDao
import com.postpole.dozelog.data.db.PumpMode
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.data.db.SleepPlace
import com.postpole.dozelog.data.id.newId
import com.postpole.dozelog.domain.timer.RunningTimer
import com.postpole.dozelog.domain.timer.TimerEngine
import com.postpole.dozelog.telemetry.AllowedEvent
import com.postpole.dozelog.telemetry.Breadcrumb
import com.postpole.dozelog.telemetry.CrashKey
import com.postpole.dozelog.telemetry.Telemetry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

/** The outcome of asking to start a timer. */
sealed interface StartResult {
    data class Started(val entryId: String) : StartResult

    /** A timer of this type already runs for the baby. */
    data class AlreadyRunning(val entryId: String) : StartResult

    /** Another feed-or-pump timer runs for the baby: the UI asks whether to stop and save it first. */
    data class Conflict(val runningId: String) : StartResult
}

/** What Stop & save writes besides the end time. Every field is optional. */
data class StopDetails(
    val endAt: Long? = null,
    val pumpLeftMl: Double? = null,
    val pumpRightMl: Double? = null,
    /** The "Total" toggle: one volume for both sides, stored as `amountMl`. */
    val pumpTotalMl: Double? = null,
    val sleepPlace: SleepPlace? = null,
    val note: String? = null,
)

/**
 * Timers. A running timer is a [LogEntry] with `endAt = null`; only `startAt`, the breast segments and
 * `pausedMs` / `pump_paused_at:<entryId>` are stored, and elapsed time is always computed by [TimerEngine].
 * Writes are serialised, so a notification action and a tap cannot interleave.
 */
@Singleton
class TimerRepository @Inject constructor(
    private val entries: EntryRepository,
    private val entryDao: LogEntryDao,
    private val segmentDao: BreastSegmentDao,
    private val settings: SettingsRepository,
    private val telemetry: Telemetry,
    private val clock: Clock,
    private val zone: ZoneId,
    private val random: Random,
) {
    private val writes = Mutex()

    /** Every running or paused timer, any baby, oldest first. */
    fun observeAll(): Flow<List<RunningTimer>> = combine(
        entryDao.observeAllRunning(),
        segmentDao.observeRunningSegments(),
        settings.pumpPausedAt,
    ) { running, segments, paused ->
        val byEntry = segments.groupBy { it.entryId }
        running.map { RunningTimer(it, byEntry[it.id].orEmpty(), paused[it.id]) }
    }

    fun observeRunning(babyId: String): Flow<List<RunningTimer>> =
        observeAll().map { all -> all.filter { it.entry.babyId == babyId } }

    suspend fun runningNow(): List<RunningTimer> = observeAll().first()

    suspend fun get(entryId: String): RunningTimer? = runningNow().firstOrNull { it.entry.id == entryId }

    /** Starts a timer. A breastfeed starts on [side]; a pump takes [pumpMode]. */
    suspend fun start(babyId: String, type: EntryType, side: Side? = null, pumpMode: PumpMode? = null): StartResult =
        writes.withLock {
            val family = requireNotNull(TimerEngine.familyOf(type)) { "Not a timer type" }
            val running = runningNow().filter { it.entry.babyId == babyId }
            running.firstOrNull { it.entry.type == type }?.let { return@withLock StartResult.AlreadyRunning(it.entry.id) }
            running.firstOrNull { TimerEngine.familyOf(it.entry.type) == family }
                ?.let { return@withLock StartResult.Conflict(it.entry.id) }
            begin(babyId, type, side, pumpMode)
        }

    /** Stop & save the conflicting feed or pump timer without volumes, then start the new one. */
    suspend fun replaceAndStart(babyId: String, type: EntryType, side: Side? = null, pumpMode: PumpMode? = null): StartResult {
        val family = TimerEngine.familyOf(type) ?: return start(babyId, type, side, pumpMode)
        val conflicting = runningNow().firstOrNull {
            it.entry.babyId == babyId && it.entry.type != type && TimerEngine.familyOf(it.entry.type) == family
        }
        if (conflicting != null) stop(conflicting.entry.id)
        return start(babyId, type, side, pumpMode)
    }

    private suspend fun begin(babyId: String, type: EntryType, side: Side?, pumpMode: PumpMode?): StartResult {
        val now = clock.millis()
        val id = newId(clock, random)
        val entry = LogEntry(
            id = id, babyId = babyId, type = type, startAt = now, endAt = null,
            zoneOffsetMin = zone.rules.getOffset(Instant.ofEpochMilli(now)).totalSeconds / SECONDS_PER_MINUTE,
            bottleContent = null, amountMl = null, pumpLeftMl = null, pumpRightMl = null,
            pumpMode = if (type == EntryType.PUMP) pumpMode ?: PumpMode.BOTH else null,
            diaperKind = null, sleepPlace = null, solidsText = null, solidsAmount = null, solidsUnit = null,
            note = null, createdAt = now, updatedAt = now, deviceId = "",
        )
        val segments = if (type == EntryType.BREAST) listOf(newSegment(id, side ?: Side.LEFT, now)) else emptyList()
        entries.insert(entry, segments)
        telemetry.breadcrumb(Breadcrumb.TIMER_START)
        telemetry.crashKey(CrashKey.TIMER_RUNNING, true)
        return StartResult.Started(id)
    }

    private fun newSegment(entryId: String, side: Side, startAt: Long) = BreastSegment(
        id = newId(clock, random), entryId = entryId, side = side, startAt = startAt, endAt = null,
        createdAt = startAt, updatedAt = startAt, deviceId = "",
    )

    /** Left or Right: opens a segment, closes the other side's, or does nothing for the running side. */
    suspend fun tapSide(entryId: String, side: Side) = writes.withLock<Unit> {
        val timer = get(entryId)?.takeIf { it.entry.type == EntryType.BREAST } ?: return@withLock
        val open = timer.segments.firstOrNull { it.endAt == null }
        if (open?.side == side) return@withLock
        switchTo(timer, open, side)
    }

    /** Closes the running side and opens the other one. Does nothing while paused. */
    suspend fun switchSide(entryId: String) = writes.withLock<Unit> {
        val timer = get(entryId)?.takeIf { it.entry.type == EntryType.BREAST } ?: return@withLock
        val open = timer.segments.firstOrNull { it.endAt == null } ?: return@withLock
        switchTo(timer, open, if (open.side == Side.LEFT) Side.RIGHT else Side.LEFT)
    }

    private suspend fun switchTo(timer: RunningTimer, open: BreastSegment?, side: Side) {
        val now = clock.millis()
        val rows = listOfNotNull(open?.copy(endAt = maxOf(now, open.startAt)), newSegment(timer.entry.id, side, now))
        entries.update(timer.entry, rows)
    }

    /** Breastfeed: closes the open segment. Pump: stores `pump_paused_at:<entryId>`. Sleep has no pause. */
    suspend fun pause(entryId: String) = writes.withLock<Unit> {
        val timer = get(entryId) ?: return@withLock
        val now = clock.millis()
        when (timer.entry.type) {
            EntryType.BREAST -> timer.segments.firstOrNull { it.endAt == null }?.let {
                entries.update(timer.entry, listOf(it.copy(endAt = maxOf(now, it.startAt))))
            }
            EntryType.PUMP -> if (timer.pausedAt == null) settings.setPumpPausedAt(entryId, now)
            else -> Unit
        }
    }

    /** Breastfeed: opens a new segment on the last side. Pump: adds the pause to `pausedMs`. */
    suspend fun resume(entryId: String) = writes.withLock<Unit> {
        val timer = get(entryId) ?: return@withLock
        val now = clock.millis()
        when (timer.entry.type) {
            EntryType.BREAST -> if (timer.segments.none { it.endAt == null }) {
                val last = timer.segments.maxWithOrNull(compareBy({ it.startAt }, { it.id }))?.side ?: Side.LEFT
                entries.update(timer.entry, listOf(newSegment(entryId, last, now)))
            }
            EntryType.PUMP -> timer.pausedAt?.let {
                entries.update(timer.entry.copy(pausedMs = timer.entry.pausedMs + (now - it).coerceAtLeast(0L)))
                settings.clearPumpPausedAt(entryId)
            }
            else -> Unit
        }
    }

    suspend fun setPumpMode(entryId: String, mode: PumpMode) = writes.withLock<Unit> {
        val timer = get(entryId)?.takeIf { it.entry.type == EntryType.PUMP } ?: return@withLock
        entries.update(timer.entry.copy(pumpMode = mode))
    }

    /**
     * Stop & save: sets `endAt` (default now, always within `startAt..now`) and any [details].
     * Returns false when the timer is gone (deleted elsewhere, or already stopped).
     */
    suspend fun stop(entryId: String, details: StopDetails = StopDetails()): Boolean = writes.withLock {
        val timer = get(entryId) ?: return@withLock false
        val entry = timer.entry
        val now = clock.millis()
        val end = (details.endAt ?: now).coerceAtMost(now).coerceAtLeast(entry.startAt)
        var saved = entry.copy(endAt = end)
        var rows = emptyList<BreastSegment>()
        when (entry.type) {
            EntryType.BREAST -> {
                rows = timer.segments.filter { it.endAt == null }.map { it.copy(endAt = maxOf(end, it.startAt)) }
                val last = (timer.segments.mapNotNull { it.endAt } + rows.mapNotNull { it.endAt }).maxOrNull() ?: end
                saved = saved.copy(endAt = maxOf(end, last))
            }
            EntryType.PUMP -> saved = saved.copy(
                pausedMs = entry.pausedMs + (timer.pausedAt?.let { (end - it).coerceAtLeast(0L) } ?: 0L),
                pumpLeftMl = details.pumpLeftMl,
                pumpRightMl = details.pumpRightMl,
                amountMl = details.pumpTotalMl,
            )
            else -> saved = saved.copy(sleepPlace = details.sleepPlace, note = details.note?.trim()?.takeIf { it.isNotEmpty() })
        }
        entries.update(saved, rows)
        if (entry.type == EntryType.PUMP) settings.clearPumpPausedAt(entryId)
        telemetry.log(AllowedEvent.ENTRY_SAVED)
        stopped()
        true
    }

    /** Soft-deletes the running entry and its segments. */
    suspend fun discard(entryId: String) = writes.withLock<Unit> {
        if (get(entryId) == null) return@withLock
        entries.softDelete(entryId)
        settings.clearPumpPausedAt(entryId)
        stopped()
    }

    private suspend fun stopped() {
        telemetry.breadcrumb(Breadcrumb.TIMER_STOP)
        telemetry.crashKey(CrashKey.TIMER_RUNNING, entryDao.allRunning().isNotEmpty())
    }

    private companion object {
        const val SECONDS_PER_MINUTE = 60
    }
}
