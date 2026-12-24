package com.postpole.dozelog.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.data.CurrentBabySource
import com.postpole.dozelog.data.EntryRepository
import com.postpole.dozelog.data.GrowthRepository
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.data.db.BottleContent
import com.postpole.dozelog.data.db.BreastSegment
import com.postpole.dozelog.data.db.DiaperKind
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.GrowthEntry
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.data.db.PumpMode
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.data.db.SleepPlace
import com.postpole.dozelog.data.id.newId
import com.postpole.dozelog.domain.history.EntryEditError
import com.postpole.dozelog.domain.history.EntryEditValidation
import com.postpole.dozelog.domain.history.HistoryFilter
import com.postpole.dozelog.domain.history.filterHistory
import com.postpole.dozelog.domain.history.isSearching
import com.postpole.dozelog.domain.quicklog.StartTime
import com.postpole.dozelog.domain.quicklog.repeatedEntry
import com.postpole.dozelog.domain.totals.DayTotals
import com.postpole.dozelog.domain.totals.TotalsEngine
import com.postpole.dozelog.domain.units.UnitPrefs
import com.postpole.dozelog.telemetry.AllowedEvent
import com.postpole.dozelog.telemetry.Telemetry
import com.postpole.dozelog.ui.quicklog.QuickLogEnv
import com.postpole.dozelog.ui.today.TimeFormatProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import javax.inject.Inject
import kotlin.random.Random

/** One row of History: a log entry or a growth entry. */
sealed interface HistoryItem {
    val id: String

    /** The time the row sorts and groups by: an entry's start, or a measurement's time. */
    val at: Long

    data class Log(val entry: LogEntry, val segments: List<BreastSegment>) : HistoryItem {
        override val id get() = entry.id
        override val at get() = entry.startAt

        /** A running timer is managed from Today, not here. */
        val running get() = entry.endAt == null
    }

    data class Growth(val entry: GrowthEntry) : HistoryItem {
        override val id get() = entry.id
        override val at get() = entry.measuredAt
    }
}

/** One local day: its items newest first, and the totals Today would show for it. */
data class HistoryDay(val day: LocalDate, val totals: DayTotals, val items: List<HistoryItem>)

data class HistoryState(
    val loaded: Boolean = false,
    val baby: Baby? = null,
    val days: List<HistoryDay> = emptyList(),
    val units: UnitPrefs = UnitPrefs(
        com.postpole.dozelog.domain.units.VolumeUnit.ML,
        com.postpole.dozelog.domain.units.WeightUnit.KG,
        com.postpole.dozelog.domain.units.LengthUnit.CM,
    ),
    val is24Hour: Boolean = true,
    val filter: HistoryFilter = HistoryFilter.ALL,
    val query: String = "",
    /** True when the baby has any entry or measurement at all, so an empty list can mean "no match". */
    val hasAnyItems: Boolean = false,
    /** A free user searched and older matches exist: show "Search older entries with Pro". */
    val olderMatchesHidden: Boolean = false,
) {
    /** A filter or a search is narrowing the list. */
    val narrowed: Boolean get() = filter != HistoryFilter.ALL || isSearching(query)
}

sealed interface HistoryEvent {
    /** A row was soft-deleted: the UI shows "Deleted" with Undo. */
    data class Deleted(val id: String, val growth: Boolean) : HistoryEvent

    /** "Log again" wrote a copy: the UI shows "<type> saved" with Undo, as Today does. */
    data class LoggedAgain(val id: String, val type: EntryType) : HistoryEvent

    /** A finished sleep, breast or pump entry was edited: the UI shows "Saved" with Undo. Holds the previous rows. */
    data class Edited(val entry: LogEntry, val segments: List<BreastSegment>) : HistoryEvent

    data object UpdateFailed : HistoryEvent
}

/**
 * Groups entries by the local day (in [zone]) they start on, newest day first and newest entry first
 * within a day. A sleep that crosses midnight stays on the day it started. Pure: no clock of its own.
 */
fun buildHistoryDays(
    entries: List<LogEntry>,
    segments: List<BreastSegment>,
    growth: List<GrowthEntry>,
    zone: ZoneId,
    /** Entries the day totals count. History passes the unfiltered list so filtering never changes the totals. */
    totalsEntries: List<LogEntry> = entries,
): List<HistoryDay> {
    val segmentsByEntry = segments.groupBy { it.entryId }
    val items: List<HistoryItem> =
        entries.map { HistoryItem.Log(it, segmentsByEntry[it.id].orEmpty()) } + growth.map { HistoryItem.Growth(it) }
    return items
        .groupBy { Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() }
        .toSortedMap(reverseOrder())
        .map { (day, dayItems) ->
            HistoryDay(
                day = day,
                totals = TotalsEngine.dayTotals(totalsEntries, segments, day, zone),
                items = dayItems.sortedWith(compareByDescending<HistoryItem> { it.at }.thenByDescending { it.id }),
            )
        }
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HistoryViewModel(
    private val currentBaby: CurrentBabySource,
    private val entries: EntryRepository,
    private val growth: GrowthRepository,
    settings: SettingsRepository,
    private val telemetry: Telemetry,
    private val clock: Clock,
    private val zone: ZoneId,
    private val timeFormat: TimeFormatProvider,
    private val random: Random,
    private val isPro: Flow<Boolean> = flowOf(false),
) : ViewModel() {
    @Inject constructor(
        currentBaby: CurrentBabySource,
        entries: EntryRepository,
        growth: GrowthRepository,
        settings: SettingsRepository,
        telemetry: Telemetry,
        clock: Clock,
        zone: ZoneId,
        timeFormat: TimeFormatProvider,
        random: Random,
        billing: BillingRepository,
    ) : this(currentBaby, entries, growth, settings, telemetry, clock, zone, timeFormat, random, billing.isPro)

    // Kept in the view model so they survive rotation. Never sent to telemetry.
    private val filter = MutableStateFlow(HistoryFilter.ALL)
    private val query = MutableStateFlow("")

    fun setFilter(value: HistoryFilter) {
        filter.value = value
    }

    fun setQuery(value: String) {
        query.value = value
    }

    fun clearFilters() {
        filter.value = HistoryFilter.ALL
        query.value = ""
    }

    private val unitPrefs: Flow<UnitPrefs> =
        combine(settings.volumeUnit, settings.weightUnit, settings.lengthUnit, ::UnitPrefs)

    val state: StateFlow<HistoryState> = currentBaby.selection
        .flatMapLatest { selection ->
            val baby = selection.current
            if (baby == null) flowOf(HistoryState(loaded = true)) else babyState(baby)
        }
        .catch { e ->
            // A failing flow shows the empty state and records one sanitised non-fatal; the app stays open.
            telemetry.recordNonFatal(e)
            emit(HistoryState(loaded = true))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), HistoryState())

    private fun babyState(baby: Baby): Flow<HistoryState> =
        combine(
            entries.observeRange(baby.id, Instant.EPOCH, END_OF_TIME),
            growth.observe(baby.id),
            unitPrefs,
            combine(filter, query, isPro, ::Triple),
        ) { slice, measurements, units, (selected, text, pro) ->
            val shown = filterHistory(slice.entries, measurements, selected, text, pro, clock.millis())
            HistoryState(
                loaded = true,
                baby = baby,
                days = buildHistoryDays(shown.entries, slice.segments, shown.growth, zone, totalsEntries = slice.entries),
                units = units,
                is24Hour = timeFormat.is24Hour(),
                filter = selected,
                query = text,
                hasAnyItems = slice.entries.any { !it.deleted } || measurements.any { !it.deleted },
                olderMatchesHidden = shown.olderMatchesHidden,
            )
        }

    private val _events = Channel<HistoryEvent>(Channel.BUFFERED)
    val events: Flow<HistoryEvent> = _events.receiveAsFlow()

    val zoneId: ZoneId get() = zone

    /** The phone's clock format and the current local time and date, for the edit sheets. */
    fun env(): QuickLogEnv {
        val local = clock.instant().atZone(zone)
        return QuickLogEnv(timeFormat.is24Hour(), local.toLocalTime().withSecond(0).withNano(0), local.toLocalDate(), zone)
    }

    fun editDiaper(entry: LogEntry, kind: DiaperKind, start: StartTime, note: String?) =
        editEntry(entry, start, note) { it.copy(diaperKind = kind) }

    fun editBottle(entry: LogEntry, content: BottleContent, amountMl: Double, start: StartTime, note: String?) =
        editEntry(entry, start, note) { it.copy(bottleContent = content, amountMl = amountMl) }

    fun editSolids(entry: LogEntry, food: String, amount: Double?, unit: String?, start: StartTime, note: String?) =
        editEntry(entry, start, note) {
            it.copy(solidsText = food.trim(), solidsAmount = amount, solidsUnit = unit.takeIf { amount != null })
        }

    fun editNote(entry: LogEntry, text: String, start: StartTime) = editEntry(entry, start, text) { it }

    private fun editEntry(entry: LogEntry, start: StartTime, note: String?, fill: (LogEntry) -> LogEntry) {
        val newStart = resolveEditedStart(entry.startAt, start)
        val delta = newStart - entry.startAt
        val updated = fill(
            entry.copy(
                startAt = newStart,
                // A timed entry keeps its length when its start moves.
                endAt = entry.endAt?.plus(delta),
                zoneOffsetMin = if (delta == 0L) entry.zoneOffsetMin else offsetMinutes(newStart),
                note = note?.trim()?.takeIf { it.isNotEmpty() },
            ),
        )
        launchWrite { entries.update(updated) }
    }

    /**
     * Edits a finished sleep. [endTime] is a clock time: the first such time at or after the (new) start, so a sleep
     * over midnight ends the next day. Returns why it was not saved, or null when the write was started.
     */
    fun editSleep(item: HistoryItem.Log, start: StartTime, endTime: LocalTime, place: SleepPlace?, note: String?): EntryEditError? =
        editTimed(item, start, endTime, null, null) {
            it.copy(sleepPlace = place, note = note?.trim()?.takeIf { n -> n.isNotEmpty() })
        }

    fun editPump(
        item: HistoryItem.Log,
        start: StartTime,
        endTime: LocalTime,
        leftMl: Double?,
        rightMl: Double?,
        mode: PumpMode?,
        note: String?,
    ): EntryEditError? = editTimed(item, start, endTime, leftMl, rightMl) {
        it.copy(
            pumpLeftMl = leftMl, pumpRightMl = rightMl, pumpMode = mode,
            note = note?.trim()?.takeIf { n -> n.isNotEmpty() },
        )
    }

    private fun editTimed(
        item: HistoryItem.Log,
        start: StartTime,
        endTime: LocalTime,
        leftMl: Double?,
        rightMl: Double?,
        fill: (LogEntry) -> LogEntry,
    ): EntryEditError? {
        val entry = item.entry
        val oldEnd = entry.endAt ?: return null
        val newStart = resolveEditedStart(entry.startAt, start)
        val newEnd = resolveEditedEnd(oldEnd, newStart, endTime)
        EntryEditValidation.validate(newStart, newEnd, clock.millis(), leftMl, rightMl)?.let { return it }
        val moved = newStart != entry.startAt || newEnd != oldEnd
        val updated = fill(
            entry.copy(
                startAt = newStart,
                endAt = newEnd,
                zoneOffsetMin = if (newStart == entry.startAt) entry.zoneOffsetMin else offsetMinutes(newStart),
                // The edited times are the truth: an old pause no longer applies to them.
                pausedMs = if (moved) 0L else entry.pausedMs,
            ),
        )
        launchEdit(item, updated, item.segments)
        return null
    }

    /**
     * Edits a finished breastfeed: the segments become one left and one right segment of the given lengths, one
     * after the other from the start. The old segments are soft-deleted in the same transaction.
     */
    fun editBreast(item: HistoryItem.Log, start: StartTime, leftMs: Long, rightMs: Long): EntryEditError? {
        val entry = item.entry
        if (entry.endAt == null) return null
        val left = leftMs.coerceAtLeast(0L)
        val right = rightMs.coerceAtLeast(0L)
        val newStart = resolveEditedStart(entry.startAt, start)
        val newEnd = newStart + left + right
        EntryEditValidation.validate(newStart, newEnd, clock.millis())?.let { return it }
        val now = clock.millis()
        fun segment(side: Side, from: Long, to: Long) = BreastSegment(
            id = newId(clock, random), entryId = entry.id, side = side, startAt = from, endAt = to,
            createdAt = now, updatedAt = now, deviceId = "",
        )
        val rows = buildList {
            if (left > 0) add(segment(Side.LEFT, newStart, newStart + left))
            if (right > 0) add(segment(Side.RIGHT, newStart + left, newEnd))
        }
        val updated = entry.copy(
            startAt = newStart,
            endAt = newEnd,
            zoneOffsetMin = if (newStart == entry.startAt) entry.zoneOffsetMin else offsetMinutes(newStart),
            pausedMs = 0L,
        )
        launchEdit(item, updated, rows)
        return null
    }

    private fun launchEdit(item: HistoryItem.Log, updated: LogEntry, segments: List<BreastSegment>) {
        viewModelScope.launch {
            try {
                entries.updateReplacingSegments(updated, segments)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                telemetry.recordNonFatal(e)
                _events.send(HistoryEvent.UpdateFailed)
                return@launch
            }
            _events.send(HistoryEvent.Edited(item.entry, item.segments))
        }
    }

    /** Restores the row and segments an edit replaced. */
    fun undo(edited: HistoryEvent.Edited) {
        viewModelScope.launch {
            try {
                entries.updateReplacingSegments(edited.entry, edited.segments)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                telemetry.recordNonFatal(e)
            }
        }
    }

    /** An untouched end minute keeps the exact stored end; otherwise the first [endTime] at or after [newStart]. */
    private fun resolveEditedEnd(oldEnd: Long, newStart: Long, endTime: LocalTime): Long {
        val old = Instant.ofEpochMilli(oldEnd).atZone(zone)
        if (old.toLocalTime().withSecond(0).withNano(0) == endTime) return oldEnd
        val day = Instant.ofEpochMilli(newStart).atZone(zone).toLocalDate()
        val same = day.atTime(endTime).atZone(zone).toInstant().toEpochMilli()
        return if (same >= newStart) same else day.plusDays(1).atTime(endTime).atZone(zone).toInstant().toEpochMilli()
    }

    /** [date] is the measurement day: unchanged keeps the stored time, today is stamped now, earlier at noon. */
    fun editGrowth(entry: GrowthEntry, date: LocalDate, weightG: Double?, lengthMm: Double?, headMm: Double?, note: String?) {
        if (weightG == null && lengthMm == null && headMm == null) return
        val nowInstant = clock.instant()
        val currentDay = Instant.ofEpochMilli(entry.measuredAt).atZone(zone).toLocalDate()
        val measuredAt = when {
            date == currentDay -> entry.measuredAt
            date >= nowInstant.atZone(zone).toLocalDate() -> nowInstant.toEpochMilli()
            else -> date.atTime(LocalTime.NOON).atZone(zone).toInstant().toEpochMilli()
        }
        val updated = entry.copy(
            measuredAt = measuredAt, weightG = weightG, lengthMm = lengthMm, headMm = headMm,
            note = note?.trim()?.takeIf { it.isNotEmpty() },
        )
        launchWrite { growth.update(updated) }
    }

    /** An untouched time keeps the exact stored start; a changed one moves it to that minute of the same day. */
    private fun resolveEditedStart(startAt: Long, start: StartTime): Long {
        val resolved = start.resolve(clock.instant(), zone).toEpochMilli()
        if (start !is StartTime.OnDay) return resolved
        val original = Instant.ofEpochMilli(startAt).atZone(zone)
        val unchanged = original.toLocalDate() == start.day && original.toLocalTime().withSecond(0).withNano(0) == start.time
        return if (unchanged) startAt else resolved
    }

    private fun offsetMinutes(at: Long): Int =
        zone.rules.getOffset(Instant.ofEpochMilli(at)).totalSeconds / SECONDS_PER_MINUTE

    fun delete(item: HistoryItem) {
        if (item is HistoryItem.Log && item.running) return
        viewModelScope.launch {
            try {
                when (item) {
                    is HistoryItem.Growth -> growth.softDelete(item.id)
                    is HistoryItem.Log -> entries.softDelete(item.id)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                telemetry.recordNonFatal(e)
                _events.send(HistoryEvent.UpdateFailed)
                return@launch
            }
            _events.send(HistoryEvent.Deleted(item.id, growth = item is HistoryItem.Growth))
        }
    }

    /**
     * "Log again" from a row: one new entry with the row's type and details, started now. Only bottle, diaper,
     * solids and note rows repeat. Emits [HistoryEvent.LoggedAgain] so the UI can offer Undo.
     */
    fun logAgain(item: HistoryItem) {
        val source = (item as? HistoryItem.Log)?.takeIf { !it.running }?.entry ?: return
        val baby = state.value.baby ?: return
        val entry = repeatedEntry(source, baby.id, clock, zone, random) ?: return
        viewModelScope.launch {
            try {
                entries.insert(entry)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                telemetry.recordNonFatal(e)
                _events.send(HistoryEvent.UpdateFailed)
                return@launch
            }
            telemetry.log(AllowedEvent.ENTRY_SAVED)
            _events.send(HistoryEvent.LoggedAgain(entry.id, entry.type))
        }
    }

    /** Soft-deletes the copy that [logged] made. */
    fun undo(logged: HistoryEvent.LoggedAgain) {
        viewModelScope.launch {
            try {
                entries.softDelete(logged.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                telemetry.recordNonFatal(e)
            }
        }
    }

    fun undo(deleted: HistoryEvent.Deleted) {
        viewModelScope.launch {
            try {
                if (deleted.growth) growth.undoDelete(deleted.id) else entries.undoDelete(deleted.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                telemetry.recordNonFatal(e)
            }
        }
    }

    private fun launchWrite(write: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                write()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                telemetry.recordNonFatal(e)
                _events.send(HistoryEvent.UpdateFailed)
            }
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
        const val SECONDS_PER_MINUTE = 60

        /** Far enough ahead that every entry a phone can hold starts before it (year 2100). */
        val END_OF_TIME: Instant = Instant.ofEpochSecond(4_102_444_800L)
    }
}
