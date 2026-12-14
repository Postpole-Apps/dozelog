package com.postpole.dozelog.ui.growth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.postpole.dozelog.data.CurrentBabySource
import com.postpole.dozelog.data.GrowthRepository
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.data.db.GrowthEntry
import com.postpole.dozelog.data.id.newId
import com.postpole.dozelog.domain.units.LengthUnit
import com.postpole.dozelog.domain.units.UnitPrefs
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.domain.units.WeightUnit
import com.postpole.dozelog.telemetry.AllowedEvent
import com.postpole.dozelog.telemetry.Telemetry
import com.postpole.dozelog.ui.quicklog.QuickLogEnv
import com.postpole.dozelog.ui.today.TimeFormatProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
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

/**
 * One measurement and its change since the previous one. A delta is the difference to the nearest
 * earlier entry that has the same measure, and is null when either side is missing.
 */
data class GrowthRow(
    val entry: GrowthEntry,
    val weightDeltaG: Double?,
    val lengthDeltaMm: Double?,
    val headDeltaMm: Double?,
)

data class GrowthState(
    val loaded: Boolean = false,
    val baby: Baby? = null,
    /** Newest first. */
    val rows: List<GrowthRow> = emptyList(),
    val units: UnitPrefs = UnitPrefs(VolumeUnit.ML, WeightUnit.KG, LengthUnit.CM),
)

sealed interface GrowthEvent {
    data class Deleted(val id: String) : GrowthEvent

    data object UpdateFailed : GrowthEvent
}

/** Newest first by time then id. Deltas compare each value with the nearest earlier entry that has it. */
fun buildGrowthRows(entries: List<GrowthEntry>): List<GrowthRow> {
    val ascending = entries.sortedWith(compareBy<GrowthEntry> { it.measuredAt }.thenBy { it.id })
    var weight: Double? = null
    var length: Double? = null
    var head: Double? = null
    val rows = ascending.map { e ->
        val row = GrowthRow(
            entry = e,
            weightDeltaG = delta(e.weightG, weight),
            lengthDeltaMm = delta(e.lengthMm, length),
            headDeltaMm = delta(e.headMm, head),
        )
        e.weightG?.let { weight = it }
        e.lengthMm?.let { length = it }
        e.headMm?.let { head = it }
        row
    }
    return rows.asReversed()
}

private fun delta(now: Double?, before: Double?): Double? = if (now != null && before != null) now - before else null

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class GrowthViewModel @Inject constructor(
    currentBaby: CurrentBabySource,
    private val growth: GrowthRepository,
    settings: SettingsRepository,
    private val telemetry: Telemetry,
    private val clock: Clock,
    private val zone: ZoneId,
    private val timeFormat: TimeFormatProvider,
    private val random: Random,
) : ViewModel() {

    private val unitPrefs: Flow<UnitPrefs> =
        combine(settings.volumeUnit, settings.weightUnit, settings.lengthUnit, ::UnitPrefs)

    val state: StateFlow<GrowthState> = currentBaby.selection
        .flatMapLatest { selection ->
            val baby = selection.current
            if (baby == null) {
                flowOf(GrowthState(loaded = true))
            } else {
                combine(growth.observe(baby.id), unitPrefs) { entries, units ->
                    GrowthState(loaded = true, baby = baby, rows = buildGrowthRows(entries), units = units)
                }
            }
        }
        .catch { e ->
            telemetry.recordNonFatal(e)
            emit(GrowthState(loaded = true))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), GrowthState())

    private val _events = Channel<GrowthEvent>(Channel.BUFFERED)
    val events: Flow<GrowthEvent> = _events.receiveAsFlow()

    val zoneId: ZoneId get() = zone

    /** The phone's clock format and the current local time and date, for the sheet. */
    fun env(): QuickLogEnv {
        val local = clock.instant().atZone(zone)
        return QuickLogEnv(timeFormat.is24Hour(), local.toLocalTime().withSecond(0).withNano(0), local.toLocalDate(), zone)
    }

    /** [date] is the measurement day: today is stamped now, an earlier day at noon local time. */
    fun add(date: LocalDate, weightG: Double?, lengthMm: Double?, headMm: Double?, note: String?) {
        val baby = state.value.baby ?: return
        if (weightG == null && lengthMm == null && headMm == null) return
        val now = clock.instant()
        val measuredAt = if (date >= now.atZone(zone).toLocalDate()) now else date.atTime(LocalTime.NOON).atZone(zone).toInstant()
        val entry = GrowthEntry(
            id = newId(clock, random), babyId = baby.id, measuredAt = measuredAt.toEpochMilli(),
            weightG = weightG, lengthMm = lengthMm, headMm = headMm,
            note = note?.trim()?.takeIf { it.isNotEmpty() },
            createdAt = now.toEpochMilli(), updatedAt = now.toEpochMilli(), deviceId = "",
        )
        launchWrite {
            growth.insert(entry)
            telemetry.log(AllowedEvent.ENTRY_SAVED)
        }
    }

    /** An unchanged day keeps the stored time; today is stamped now, an earlier day at noon. */
    fun edit(entry: GrowthEntry, date: LocalDate, weightG: Double?, lengthMm: Double?, headMm: Double?, note: String?) {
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
        launchWrite { growth.update(updated) }
    }

    fun delete(row: GrowthRow) {
        viewModelScope.launch {
            try {
                growth.softDelete(row.entry.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                telemetry.recordNonFatal(e)
                _events.send(GrowthEvent.UpdateFailed)
                return@launch
            }
            _events.send(GrowthEvent.Deleted(row.entry.id))
        }
    }

    fun undo(deleted: GrowthEvent.Deleted) {
        viewModelScope.launch {
            try {
                growth.undoDelete(deleted.id)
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
                _events.send(GrowthEvent.UpdateFailed)
            }
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
