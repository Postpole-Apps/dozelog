package com.postpole.dozelog.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.postpole.dozelog.data.CurrentBabySource
import com.postpole.dozelog.data.EntryRepository
import com.postpole.dozelog.data.GrowthRepository
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.data.db.BottleContent
import com.postpole.dozelog.data.db.BreastSegment
import com.postpole.dozelog.data.db.DiaperKind
import com.postpole.dozelog.data.db.GrowthEntry
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.domain.quicklog.StartTime
import com.postpole.dozelog.domain.totals.DayTotals
import com.postpole.dozelog.domain.totals.TotalsEngine
import com.postpole.dozelog.domain.units.LengthUnit
import com.postpole.dozelog.domain.units.UnitPrefs
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.domain.units.WeightUnit
import com.postpole.dozelog.telemetry.Telemetry
import com.postpole.dozelog.ui.quicklog.QuickLogEnv
import com.postpole.dozelog.ui.today.TimeFormatProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject

/** One row of History: a log entry or a growth measurement. */
sealed interface HistoryItem {
    val id: String

    /** When the row happened (epoch ms): an entry's start, a measurement's time. */
    val at: Long

    data class Log(val entry: LogEntry) : HistoryItem {
        override val id get() = entry.id
        override val at get() = entry.startAt

        /** A running timer is not editable or deletable here. */
        val running get() = entry.endAt == null
    }

    data class Growth(val entry: GrowthEntry) : HistoryItem {
        override val id get() = entry.id
        override val at get() = entry.measuredAt
    }
}

/** One local day: its totals and its rows, newest first. */
data class HistoryDay(val day: LocalDate, val totals: DayTotals, val items: List<HistoryItem>)

data class HistoryState(
    val loaded: Boolean = false,
    val baby: Baby? = null,
    val babies: List<Baby> = emptyList(),
    /** Newest day first. */
    val days: List<HistoryDay> = emptyList(),
    val units: UnitPrefs = UnitPrefs(VolumeUnit.ML, WeightUnit.KG, LengthUnit.CM),
    val is24Hour: Boolean = false,
    val zone: ZoneId = ZoneId.systemDefault(),
)

/**
 * Groups entries and growth rows by the local day they start on (a sleep that crosses midnight stays on the
 * day it began), newest day first and newest row first within a day. Pure: no clock of its own.
 */
fun buildHistory(
    entries: List<LogEntry>,
    segments: List<BreastSegment>,
    growth: List<GrowthEntry>,
    zone: ZoneId,
): List<HistoryDay> {
    fun dayOf(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

    val entriesByDay = entries.groupBy { dayOf(it.startAt) }
    val growthByDay = growth.groupBy { dayOf(it.measuredAt) }
    val segmentsByEntry = segments.groupBy { it.entryId }
    return (entriesByDay.keys + growthByDay.keys).sortedDescending().map { day ->
        val items = entriesByDay[day].orEmpty().map { HistoryItem.Log(it) } +
            growthByDay[day].orEmpty().map { HistoryItem.Growth(it) }
        // The previous day's rows are included so a sleep that began the night before counts here too.
        val forTotals = entriesByDay[day].orEmpty() + entriesByDay[day.minusDays(1)].orEmpty()
        HistoryDay(
            day = day,
            totals = TotalsEngine.dayTotals(forTotals, forTotals.flatMap { segmentsByEntry[it.id].orEmpty() }, day, zone),
            items = items.sortedWith(compareByDescending<HistoryItem> { it.at }.thenByDescending { it.id }),
        )
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val currentBaby: CurrentBabySource,
    private val entries: EntryRepository,
    private val growth: GrowthRepository,
    settings: SettingsRepository,
    private val telemetry: Telemetry,
    private val clock: Clock,
    private val zone: ZoneId,
    private val timeFormat: TimeFormatProvider,
) : ViewModel() {

    private val unitPrefs: Flow<UnitPrefs> =
        combine(settings.volumeUnit, settings.weightUnit, settings.lengthUnit, ::UnitPrefs)

    val state: StateFlow<HistoryState> = currentBaby.selection
        .flatMapLatest { selection ->
            val baby = selection.current
            if (baby == null) {
                flowOf(HistoryState(loaded = true, babies = selection.active, zone = zone))
            } else {
                val from = Instant.EPOCH
                val to = Instant.ofEpochSecond(FAR_FUTURE_S)
                combine(entries.observeRange(baby.id, from, to), growth.observe(baby.id), unitPrefs) { slice, measurements, units ->
                    HistoryState(
                        loaded = true,
                        baby = baby,
                        babies = selection.active,
                        days = buildHistory(slice.entries, slice.segments, measurements, zone),
                        units = units,
                        is24Hour = timeFormat.is24Hour(),
                        zone = zone,
                    )
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), HistoryState())

    /** The phone's clock format and the current local time and date, for the edit sheets. */
    fun env(): QuickLogEnv {
        val local = clock.instant().atZone(zone)
        return QuickLogEnv(timeFormat.is24Hour(), local.toLocalTime().withSecond(0).withNano(0), local.toLocalDate())
    }

    fun selectBaby(id: String) {
        viewModelScope.launch { currentBaby.select(id) }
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
        if (entry.endAt == null) return // Running timers are not editable here.
        val resolved = start.resolve(clock.instant(), zone)
        // A start picked to the minute that equals the stored one keeps its seconds.
        val unchanged = resolved.truncatedTo(ChronoUnit.MINUTES) == Instant.ofEpochMilli(entry.startAt).truncatedTo(ChronoUnit.MINUTES)
        val startAt = if (unchanged) entry.startAt else resolved.toEpochMilli()
        val moved = startAt - entry.startAt
        val updated = fill(
            entry.copy(
                startAt = startAt,
                endAt = entry.endAt + moved,
                zoneOffsetMin = zone.rules.getOffset(Instant.ofEpochMilli(startAt)).totalSeconds / SECONDS_PER_MINUTE,
                note = note?.trim()?.takeIf { it.isNotEmpty() },
            ),
        )
        launchSafely { entries.update(updated) }
    }

    /** [date] is the measurement day: unchanged keeps the stored time, today is stamped now, earlier at noon. */
    fun editGrowth(entry: GrowthEntry, date: LocalDate, weightG: Double?, lengthMm: Double?, headMm: Double?, note: String?) {
        if (weightG == null && lengthMm == null && headMm == null) return
        val now = clock.instant()
        val currentDay = Instant.ofEpochMilli(entry.measuredAt).atZone(zone).toLocalDate()
        val measuredAt = when {
            date == currentDay -> entry.measuredAt
            date >= now.atZone(zone).toLocalDate() -> now.toEpochMilli()
            else -> date.atTime(LocalTime.NOON).atZone(zone).toInstant().toEpochMilli()
        }
        val updated = entry.copy(
            measuredAt = measuredAt, weightG = weightG, lengthMm = lengthMm, headMm = headMm,
            note = note?.trim()?.takeIf { it.isNotEmpty() },
        )
        launchSafely { growth.update(updated) }
    }

    /** Soft-delete: the row disappears and Undo brings it back. Running timers are left alone. */
    fun delete(item: HistoryItem) {
        if (item is HistoryItem.Log && item.running) return
        launchSafely {
            when (item) {
                is HistoryItem.Log -> entries.softDelete(item.id)
                is HistoryItem.Growth -> growth.softDelete(item.id)
            }
        }
    }

    fun undoDelete(item: HistoryItem) {
        launchSafely {
            when (item) {
                is HistoryItem.Log -> entries.undoDelete(item.id)
                is HistoryItem.Growth -> growth.undoDelete(item.id)
            }
        }
    }

    private fun launchSafely(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                telemetry.recordNonFatal(e)
            }
        }
    }

    private companion object {
        const val SECONDS_PER_MINUTE = 60
        const val STOP_TIMEOUT_MS = 5_000L

        /** Year 2100: a `to` that no entry passes. */
        const val FAR_FUTURE_S = 4_102_444_800L
    }
}
