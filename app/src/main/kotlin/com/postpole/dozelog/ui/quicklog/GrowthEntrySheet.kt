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
import com.postpole.dozelog.domain.quicklog.GrowthInput
import com.postpole.dozelog.domain.units.LengthUnit
import com.postpole.dozelog.domain.units.UnitPrefs
import com.postpole.dozelog.domain.units.WeightUnit
import com.postpole.dozelog.domain.units.gramsToOz
import com.postpole.dozelog.domain.units.mmToCm
import com.postpole.dozelog.domain.units.mmToInches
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
    /** Set to edit an existing measurement: the sheet opens with these values. */
    initial: GrowthInitial? = null,
    onSave: (date: LocalDate, weightG: Double?, lengthMm: Double?, headMm: Double?, note: String?) -> Unit,
) {
    val fields = remember(initial, units) { GrowthFields.from(initial, units) }
    var date by rememberSaveable { mutableStateOf((initial?.date ?: env.today).toString()) }
    var kg by rememberSaveable { mutableStateOf(fields.kg) }
    var lb by rememberSaveable { mutableStateOf(fields.lb) }
    var oz by rememberSaveable { mutableStateOf(fields.oz) }
    var length by rememberSaveable { mutableStateOf(fields.length) }
    var head by rememberSaveable { mutableStateOf(fields.head) }
    var note by rememberSaveable { mutableStateOf(initial?.note.orEmpty()) }

    val lbOz = units.weight == WeightUnit.LB_OZ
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

/** The values an edited measurement opens with, in canonical units (g, mm). */
data class GrowthInitial(val date: LocalDate, val weightG: Double?, val lengthMm: Double?, val headMm: Double?, val note: String?)

/** The text of each field of the sheet for [GrowthInitial], in the preferred units. */
private class GrowthFields(val kg: String, val lb: String, val oz: String, val length: String, val head: String) {
    companion object {
        private fun fixed(value: Double, decimals: Int) =
            java.math.BigDecimal(value).setScale(decimals, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

        fun from(initial: GrowthInitial?, units: UnitPrefs): GrowthFields {
            if (initial == null) return GrowthFields("", "", "", "", "")
            fun len(mm: Double?) = mm?.let { fixed(if (units.length == LengthUnit.CM) mmToCm(it) else mmToInches(it), 1) }.orEmpty()
            val grams = initial.weightG
            var lb = ""
            var oz = ""
            if (grams != null) {
                // Ounces to one decimal, carrying a full 16 oz into the pound.
                val totalOz = Math.round(gramsToOz(grams) * 10) / 10.0
                val pounds = (totalOz / 16).toInt()
                lb = pounds.toString()
                oz = fixed(totalOz - pounds * 16, 1)
            }
            return GrowthFields(
                kg = grams?.let { fixed(it / 1000.0, 2) }.orEmpty(),
                lb = lb, oz = oz, length = len(initial.lengthMm), head = len(initial.headMm),
            )
        }
    }
}
