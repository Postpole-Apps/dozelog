package com.postpole.dozelog.ui.quicklog

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import com.postpole.dozelog.R
import com.postpole.dozelog.data.db.GrowthEntry
import com.postpole.dozelog.domain.quicklog.GrowthInput
import com.postpole.dozelog.domain.units.LengthUnit
import com.postpole.dozelog.domain.units.gramsToLbOz
import com.postpole.dozelog.domain.units.mmToCm
import com.postpole.dozelog.domain.units.mmToInches
import com.postpole.dozelog.domain.units.UnitPrefs
import com.postpole.dozelog.domain.units.WeightUnit
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * Date (today or earlier), weight (kg, or lb and oz), length and head size (cm or in), and a note.
 * Save is enabled when at least one measure is valid. Values are handed over as canonical g and mm.
 */
@Composable
fun GrowthEntrySheet(
    env: QuickLogEnv,
    units: UnitPrefs,
    onDismiss: () -> Unit,
    initial: GrowthEntry? = null,
    onSave: (date: LocalDate, weightG: Double?, lengthMm: Double?, headMm: Double?, note: String?) -> Unit,
) {
    val lbOz = units.weight == WeightUnit.LB_OZ
    var date by rememberSaveable {
        mutableStateOf((initial?.let { Instant.ofEpochMilli(it.measuredAt).atZone(env.zone).toLocalDate() } ?: env.today).toString())
    }
    var kg by rememberSaveable {
        mutableStateOf(initial?.weightG?.takeIf { !lbOz }?.let { plainNumber(Math.round(it / GRAMS_PER_KG_CENTI) / CENTI) }.orEmpty())
    }
    var lb by rememberSaveable { mutableStateOf(initial?.weightG?.takeIf { lbOz }?.let { gramsToLbOz(it).first.toString() }.orEmpty()) }
    var oz by rememberSaveable { mutableStateOf(initial?.weightG?.takeIf { lbOz }?.let { gramsToLbOz(it).second.toString() }.orEmpty()) }
    var length by rememberSaveable { mutableStateOf(initial?.lengthMm?.let { lengthText(it, units.length) }.orEmpty()) }
    var head by rememberSaveable { mutableStateOf(initial?.headMm?.let { lengthText(it, units.length) }.orEmpty()) }
    var note by rememberSaveable { mutableStateOf(initial?.note.orEmpty()) }

    val weightG = if (lbOz) GrowthInput.weightGramsFromLbOz(lb, oz) else GrowthInput.weightGramsFromKg(kg)
    val lengthMm = GrowthInput.lengthMm(length, units.length)
    val headMm = GrowthInput.lengthMm(head, units.length)
    val canSave = GrowthInput.canSave(weightG, lengthMm, headMm)
    val lengthSuffix = stringResource(if (units.length == LengthUnit.CM) R.string.unit_cm else R.string.unit_in)

    QuickLogSheet(
        title = stringResource(R.string.sheet_growth),
        onDismiss = onDismiss,
        saveEnabled = canSave,
        multiline = true,
        onSave = { close ->
            onSave(LocalDate.parse(date), weightG, lengthMm, headMm, note)
            close()
        },
    ) {
        GrowthDateField(LocalDate.parse(date), env.today) { date = it.toString() }
        if (lbOz) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                MeasureField(lb, { lb = it }, "${stringResource(R.string.growth_weight)} (${stringResource(R.string.unit_lb)})", Modifier.weight(1f), KeyboardType.Number)
                MeasureField(oz, { oz = it }, stringResource(R.string.unit_oz), Modifier.weight(1f))
            }
        } else {
            MeasureField(kg, { kg = it }, "${stringResource(R.string.growth_weight)} (${stringResource(R.string.unit_kg)})")
        }
        MeasureField(length, { length = it }, "${stringResource(R.string.growth_length)} ($lengthSuffix)")
        MeasureField(head, { head = it }, "${stringResource(R.string.growth_head)} ($lengthSuffix)")
        NoteField(note, { note = it })
        if (!canSave) {
            Text(
                stringResource(R.string.growth_need_one),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MeasureField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Decimal,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { onValueChange(it.take(MAX_MEASURE_CHARS)) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        modifier = modifier.fillMaxWidth().heightIn(min = Sizes.fieldMinHeight),
    )
}

/** A read-only date field that opens a date picker; dates after [today] cannot be picked. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GrowthDateField(value: LocalDate, today: LocalDate, onValueChange: (LocalDate) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val pickLabel = stringResource(R.string.cd_pick_date)
    Box(Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = value.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)),
            onValueChange = {},
            readOnly = true,
            label = { Text(stringResource(R.string.growth_date)) },
            trailingIcon = { Icon(Icons.Outlined.CalendarMonth, contentDescription = pickLabel) },
            modifier = Modifier.fillMaxWidth().heightIn(min = Sizes.fieldMinHeight),
        )
        // The text field swallows taps, so a transparent layer over it opens the picker.
        Box(Modifier.matchParentSize().semantics { role = Role.Button }.clickable { open = true })
    }
    if (open) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = value.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            selectableDates = remember(today) {
                object : SelectableDates {
                    override fun isSelectableDate(utcTimeMillis: Long) = GrowthInput.isSelectableDate(utcTimeMillis, today)

                    override fun isSelectableYear(year: Int) = year <= today.year
                }
            },
        )
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        state.selectedDateMillis?.let { onValueChange(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                        open = false
                    },
                ) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.cancel)) } },
        ) { DatePicker(state = state) }
    }
}

private const val MAX_MEASURE_CHARS = 7
private const val GRAMS_PER_KG_CENTI = 10.0
private const val CENTI = 100.0

/** A stored length as the sheet's text: one decimal in cm or in, a plain dot. */
private fun lengthText(mm: Double, unit: LengthUnit): String {
    val value = if (unit == LengthUnit.CM) mmToCm(mm) else mmToInches(mm)
    return plainNumber(Math.round(value * 10) / 10.0)
}
