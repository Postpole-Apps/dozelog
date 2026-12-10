package com.postpole.dozelog.ui.quicklog

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import com.postpole.dozelog.R
import com.postpole.dozelog.domain.units.LengthUnit
import com.postpole.dozelog.domain.units.UnitPrefs
import com.postpole.dozelog.domain.units.WeightUnit
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * Date (today or earlier), weight (kg with 2 decimals, or lb and oz), length and head size (cm or in,
 * 1 decimal) and a note. Save needs at least one valid measure and no half-typed one. Stored as g and mm.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GrowthEntrySheet(
    units: UnitPrefs,
    today: LocalDate,
    zone: ZoneId,
    onSave: (QuickLogRequest.Growth) -> Unit,
    onDismiss: () -> Unit,
) {
    var dayEpoch by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    var pickingDate by rememberSaveable { mutableStateOf(false) }
    var kg by rememberSaveable { mutableStateOf("") }
    var lb by rememberSaveable { mutableStateOf("") }
    var oz by rememberSaveable { mutableStateOf("") }
    var length by rememberSaveable { mutableStateOf("") }
    var head by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }

    val weight = GrowthMath.weightGrams(units.weight, kg, lb, oz)
    val lengthMm = GrowthMath.lengthMm(units.length, length)
    val headMm = GrowthMath.lengthMm(units.length, head)
    val weightTyped = if (units.weight == WeightUnit.LB_OZ) lb.isNotBlank() || oz.isNotBlank() else kg.isNotBlank()
    val anyInvalid = (weightTyped && weight == null) ||
        GrowthMath.invalid(lengthMm, length) || GrowthMath.invalid(headMm, head)
    val canSave = !anyInvalid && (weight != null || lengthMm != null || headMm != null)
    val date = LocalDate.ofEpochDay(dayEpoch)

    QuickLogSheet(
        title = stringResource(R.string.sheet_growth),
        onDismiss = onDismiss,
        onSave = {
            // A date can never be after today, even if the clock moved while the sheet was open.
            val day = if (GrowthMath.isSelectable(date, today)) date else today
            onSave(QuickLogRequest.Growth(day.atStartOfDay(zone).toInstant(), weight, lengthMm, headMm, note))
        },
        saveEnabled = canSave,
        enterSaves = false,
    ) {
        OutlinedTextField(
            value = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(date),
            onValueChange = {},
            readOnly = true,
            label = { Text(stringResource(R.string.growth_date_label)) },
            trailingIcon = {
                IconButton(onClick = { pickingDate = true }, modifier = Modifier.heightIn(min = Sizes.touchTargetMin)) {
                    Icon(Icons.Outlined.CalendarMonth, contentDescription = stringResource(R.string.cd_pick_date))
                }
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = Sizes.fieldMinHeight),
        )
        if (units.weight == WeightUnit.LB_OZ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                MeasureField(lb, { lb = it }, stringResource(R.string.growth_field_format, stringResource(R.string.growth_weight), stringResource(R.string.unit_lb)), Modifier.weight(1f))
                MeasureField(oz, { oz = it }, stringResource(R.string.unit_oz), Modifier.weight(1f))
            }
        } else {
            MeasureField(kg, { kg = it }, stringResource(R.string.growth_field_format, stringResource(R.string.growth_weight), stringResource(R.string.unit_kg)))
        }
        val lengthUnit = stringResource(if (units.length == LengthUnit.IN) R.string.unit_in else R.string.unit_cm)
        MeasureField(length, { length = it }, stringResource(R.string.growth_field_format, stringResource(R.string.growth_length), lengthUnit))
        MeasureField(head, { head = it }, stringResource(R.string.growth_field_format, stringResource(R.string.growth_head), lengthUnit))
        NoteField(note, { note = it })
        if (!canSave && !anyInvalid) {
            Text(stringResource(R.string.growth_need_one), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    if (pickingDate) {
        val picker = rememberDatePickerState(
            initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                    GrowthMath.isSelectable(utcDay(utcTimeMillis), today)

                override fun isSelectableYear(year: Int): Boolean = year <= today.year
            },
        )
        DatePickerDialog(
            onDismissRequest = { pickingDate = false },
            confirmButton = {
                TextButton(onClick = {
                    picker.selectedDateMillis?.let { millis ->
                        utcDay(millis).takeIf { GrowthMath.isSelectable(it, today) }?.let { dayEpoch = it.toEpochDay() }
                    }
                    pickingDate = false
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { pickingDate = false }) { Text(stringResource(R.string.cancel)) } },
        ) { DatePicker(state = picker) }
    }
}

private fun utcDay(utcMillis: Long): LocalDate = Instant.ofEpochMilli(utcMillis).atZone(ZoneOffset.UTC).toLocalDate()

@Composable
private fun MeasureField(value: String, onValueChange: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = { onValueChange(it.take(MAX_MEASURE_CHARS)) },
        label = { Text(label, maxLines = 1) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier.fillMaxWidth().heightIn(min = Sizes.fieldMinHeight),
    )
}

private const val MAX_MEASURE_CHARS = 7
