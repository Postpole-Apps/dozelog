package com.postpole.dozelog.ui.quicklog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import com.postpole.dozelog.R
import com.postpole.dozelog.data.db.BreastSegment
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.data.db.PumpMode
import com.postpole.dozelog.data.db.SleepPlace
import com.postpole.dozelog.domain.history.EntryEditError
import com.postpole.dozelog.domain.quicklog.StartTime
import com.postpole.dozelog.domain.totals.TotalsEngine
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.ui.theme.Spacing
import java.time.LocalTime
import java.util.Locale

private const val MS_PER_SECOND = 1000L
private const val SECONDS_PER_MINUTE = 60L
private const val MAX_DIGITS = 4
private const val MAX_AMOUNT_CHARS = 7

private val SLEEP_PLACES = listOf(
    SleepPlace.CRIB to R.string.sleep_place_crib,
    SleepPlace.PRAM to R.string.sleep_place_pram,
    SleepPlace.CARRIER to R.string.sleep_place_carrier,
    SleepPlace.BED to R.string.sleep_place_bed,
    SleepPlace.OTHER to R.string.sleep_place_other,
)

private val PUMP_MODES = listOf(
    PumpMode.LEFT to R.string.side_left,
    PumpMode.RIGHT to R.string.side_right,
    PumpMode.BOTH to R.string.side_both,
)

/** The inline message for a failed validation. */
@Composable
private fun ErrorText(error: EntryEditError?) {
    if (error == null) return
    Text(
        stringResource(
            when (error) {
                EntryEditError.START_IN_FUTURE -> R.string.edit_error_future
                EntryEditError.END_NOT_AFTER_START -> R.string.edit_error_end_before_start
                EntryEditError.TOO_LONG -> R.string.edit_error_too_long
                EntryEditError.NEGATIVE_AMOUNT -> R.string.edit_error_negative
            },
        ),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/** Start and end clock times of a finished entry. The end is a clock time; the view model places it after the start. */
@Composable
private fun StartEndRows(
    env: QuickLogEnv,
    entry: LogEntry,
    start: StartTime,
    onStart: (StartTime) -> Unit,
    end: LocalTime,
    onEnd: (LocalTime) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(stringResource(R.string.edit_start_label), style = MaterialTheme.typography.labelLarge)
        TimeRow(selected = start, onSelect = onStart, env = env)
        Text(stringResource(R.string.edit_end_label), style = MaterialTheme.typography.labelLarge)
        TimeRow(
            selected = editStart(entry.endAt ?: entry.startAt, env.zone).copy(time = end),
            onSelect = { (it as? StartTime.OnDay)?.let { picked -> onEnd(picked.time) } },
            env = env,
            dialogTitle = stringResource(R.string.time_dialog_end_title),
        )
    }
}

private fun endClock(entry: LogEntry, env: QuickLogEnv): LocalTime = editStart(entry.endAt ?: entry.startAt, env.zone).time

/** Start time, end time, place and note of a finished sleep. [onSave] returns why it was refused, or null. */
@Composable
fun SleepEditSheet(
    env: QuickLogEnv,
    entry: LogEntry,
    onDismiss: () -> Unit,
    onSave: (start: StartTime, end: LocalTime, place: SleepPlace?, note: String?) -> EntryEditError?,
) {
    var start by remember { mutableStateOf<StartTime>(editStart(entry.startAt, env.zone)) }
    var end by remember { mutableStateOf(endClock(entry, env)) }
    var place by rememberSaveable { mutableStateOf(entry.sleepPlace) }
    var note by rememberSaveable { mutableStateOf(entry.note.orEmpty()) }
    var error by remember { mutableStateOf<EntryEditError?>(null) }
    QuickLogSheet(
        title = stringResource(R.string.entry_type_sleep),
        onDismiss = onDismiss,
        onSave = { close ->
            error = onSave(start, end, place, note)
            if (error == null) close()
        },
    ) {
        StartEndRows(env, entry, start, { start = it; error = null }, end, { end = it; error = null })
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(stringResource(R.string.edit_place_label), style = MaterialTheme.typography.labelLarge)
            ChipsRow {
                SLEEP_PLACES.forEach { (value, label) ->
                    FilterChip(
                        selected = place == value,
                        onClick = { place = if (place == value) null else value },
                        label = { Text(stringResource(label)) },
                    )
                }
            }
        }
        NoteField(note, { note = it })
        ErrorText(error)
    }
}

/** Start time, left and right durations (minutes and seconds) of a finished breastfeed. */
@Composable
fun BreastEditSheet(
    env: QuickLogEnv,
    entry: LogEntry,
    segments: List<BreastSegment>,
    onDismiss: () -> Unit,
    onSave: (start: StartTime, leftMs: Long, rightMs: Long) -> EntryEditError?,
) {
    val seeded = remember(entry.id) {
        val d = TotalsEngine.breastDuration(entry, segments)
        // Without segments the whole span is shown on the left, so nothing is lost.
        if (d.leftMs + d.rightMs == 0L) (entry.endAt ?: entry.startAt) - entry.startAt to 0L else d.leftMs to d.rightMs
    }
    var start by remember { mutableStateOf<StartTime>(editStart(entry.startAt, env.zone)) }
    var leftMin by rememberSaveable { mutableStateOf((seeded.first / MS_PER_SECOND / SECONDS_PER_MINUTE).toString()) }
    var leftSec by rememberSaveable { mutableStateOf((seeded.first / MS_PER_SECOND % SECONDS_PER_MINUTE).toString()) }
    var rightMin by rememberSaveable { mutableStateOf((seeded.second / MS_PER_SECOND / SECONDS_PER_MINUTE).toString()) }
    var rightSec by rememberSaveable { mutableStateOf((seeded.second / MS_PER_SECOND % SECONDS_PER_MINUTE).toString()) }
    var error by remember { mutableStateOf<EntryEditError?>(null) }
    fun ms(min: String, sec: String) = ((min.toLongOrNull() ?: 0L) * SECONDS_PER_MINUTE + (sec.toLongOrNull() ?: 0L)) * MS_PER_SECOND
    QuickLogSheet(
        title = stringResource(R.string.entry_type_breast),
        onDismiss = onDismiss,
        onSave = { close ->
            error = onSave(start, ms(leftMin, leftSec), ms(rightMin, rightSec))
            if (error == null) close()
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(stringResource(R.string.edit_start_label), style = MaterialTheme.typography.labelLarge)
            TimeRow(selected = start, onSelect = { start = it; error = null }, env = env)
        }
        SideDuration(stringResource(R.string.edit_left_label), leftMin, leftSec, { leftMin = it; error = null }, { leftSec = it; error = null })
        SideDuration(stringResource(R.string.edit_right_label), rightMin, rightSec, { rightMin = it; error = null }, { rightSec = it; error = null })
        ErrorText(error)
    }
}

@Composable
private fun SideDuration(label: String, minutes: String, seconds: String, onMinutes: (String) -> Unit, onSeconds: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            NumberField(minutes, onMinutes, stringResource(R.string.edit_minutes_label), Modifier.weight(1f))
            NumberField(seconds, onSeconds, stringResource(R.string.edit_seconds_label), Modifier.weight(1f))
        }
    }
}

@Composable
private fun NumberField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = { text -> onChange(text.filter { it.isDigit() }.take(MAX_DIGITS)) },
        label = { Text(label, maxLines = 2) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}

/** Start and end time, left and right amount (in [unit]), mode and note of a finished pump session. */
@Composable
fun PumpEditSheet(
    env: QuickLogEnv,
    entry: LogEntry,
    unit: VolumeUnit,
    onDismiss: () -> Unit,
    onSave: (start: StartTime, end: LocalTime, leftMl: Double?, rightMl: Double?, mode: PumpMode?, note: String?) -> EntryEditError?,
) {
    var start by remember { mutableStateOf<StartTime>(editStart(entry.startAt, env.zone)) }
    var end by remember { mutableStateOf(endClock(entry, env)) }
    var left by rememberSaveable { mutableStateOf(entry.pumpLeftMl?.let { plainUnitText(it, unit) }.orEmpty()) }
    var right by rememberSaveable { mutableStateOf(entry.pumpRightMl?.let { plainUnitText(it, unit) }.orEmpty()) }
    var mode by rememberSaveable { mutableStateOf(entry.pumpMode) }
    var note by rememberSaveable { mutableStateOf(entry.note.orEmpty()) }
    var error by remember { mutableStateOf<EntryEditError?>(null) }
    val leftMl = parseAmount(left, unit)
    val rightMl = parseAmount(right, unit)
    val unitLabel = volumeUnitLabel(unit)
    QuickLogSheet(
        title = stringResource(R.string.entry_type_pump),
        onDismiss = onDismiss,
        saveEnabled = !leftMl.invalid() && !rightMl.invalid(),
        onSave = { close ->
            error = onSave(start, end, leftMl, rightMl, mode, note)
            if (error == null) close()
        },
    ) {
        StartEndRows(env, entry, start, { start = it; error = null }, end, { end = it; error = null })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            AmountField(left, { left = it; error = null }, stringResource(R.string.edit_pump_left_label, unitLabel), leftMl.invalid(), Modifier.weight(1f))
            AmountField(right, { right = it; error = null }, stringResource(R.string.edit_pump_right_label, unitLabel), rightMl.invalid(), Modifier.weight(1f))
        }
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(stringResource(R.string.edit_mode_label), style = MaterialTheme.typography.labelLarge)
            ChipsRow {
                PUMP_MODES.forEach { (value, label) ->
                    FilterChip(
                        selected = mode == value,
                        onClick = { mode = if (mode == value) null else value },
                        label = { Text(stringResource(label)) },
                    )
                }
            }
        }
        NoteField(note, { note = it })
        ErrorText(error)
    }
}

@Composable
private fun AmountField(value: String, onChange: (String) -> Unit, label: String, isError: Boolean, modifier: Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.take(MAX_AMOUNT_CHARS)) },
        label = { Text(label, maxLines = 2) },
        singleLine = true,
        isError = isError,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipsRow(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        content()
    }
}

/** Text that is not a number parses to NaN. A blank field is null (not set), never NaN. */
private fun Double?.invalid(): Boolean = this != null && isNaN()

/** Canonical ml from the text in [unit]: null when blank, NaN when it is not a number. */
private fun parseAmount(text: String, unit: VolumeUnit): Double? {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return null
    val value = trimmed.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() } ?: return Double.NaN
    return unit.toMl(value)
}

private fun plainUnitText(ml: Double, unit: VolumeUnit): String =
    "%.2f".format(Locale.ROOT, unit.fromMl(ml)).trimEnd('0').trimEnd('.')
