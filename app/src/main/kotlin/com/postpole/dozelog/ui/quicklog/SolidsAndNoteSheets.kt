package com.postpole.dozelog.ui.quicklog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import com.postpole.dozelog.R
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing
import java.time.Instant
import java.time.ZoneId

/** Stored unit codes for a solids amount, with the label shown on the chip. */
private val SOLIDS_UNITS = listOf(
    "g" to R.string.unit_g,
    "ml" to R.string.unit_ml,
    "tsp" to R.string.unit_tsp,
    "tbsp" to R.string.unit_tbsp,
    "portion" to R.string.unit_portion,
)

/** A food (required, up to 60 characters), an optional amount with a unit, the time row and a note. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SolidsSheet(
    now: () -> Instant,
    zone: ZoneId,
    is24Hour: Boolean,
    onSave: (QuickLogRequest.Solids) -> Unit,
    onDismiss: () -> Unit,
) {
    var food by rememberSaveable { mutableStateOf("") }
    var amountText by rememberSaveable { mutableStateOf("") }
    var unit by rememberSaveable { mutableStateOf(SOLIDS_UNITS.first().first) }
    var note by rememberSaveable { mutableStateOf("") }
    val time = rememberTimeChoice()
    val amount = amountText.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }

    QuickLogSheet(
        title = stringResource(R.string.sheet_solids),
        onDismiss = onDismiss,
        onSave = { onSave(QuickLogRequest.Solids(food, amount, unit, time.resolve(now(), zone), note)) },
        saveEnabled = food.isNotBlank(),
    ) {
        OutlinedTextField(
            value = food,
            onValueChange = { food = it.take(MAX_FOOD_LENGTH) },
            label = { Text(stringResource(R.string.solids_food_label)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().heightIn(min = Sizes.fieldMinHeight),
        )
        OutlinedTextField(
            value = amountText,
            onValueChange = { amountText = it.take(MAX_AMOUNT_CHARS) },
            label = { Text(stringResource(R.string.solids_amount_label)) },
            singleLine = true,
            isError = amountText.isNotBlank() && amount == null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth().heightIn(min = Sizes.fieldMinHeight),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            SOLIDS_UNITS.forEach { (code, label) ->
                FilterChip(
                    selected = unit == code,
                    onClick = { unit = code },
                    label = { Text(stringResource(label)) },
                    modifier = Modifier.heightIn(min = Sizes.touchTargetMin),
                )
            }
        }
        TimeRow(time, is24Hour)
        NoteField(note, { note = it })
    }
}

/** A multiline note (required, up to 500 characters) and the time row. */
@Composable
fun NoteSheet(
    now: () -> Instant,
    zone: ZoneId,
    is24Hour: Boolean,
    onSave: (QuickLogRequest.Note) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by rememberSaveable { mutableStateOf("") }
    val time = rememberTimeChoice()
    QuickLogSheet(
        title = stringResource(R.string.sheet_note),
        onDismiss = onDismiss,
        onSave = { onSave(QuickLogRequest.Note(text, time.resolve(now(), zone))) },
        saveEnabled = text.isNotBlank(),
        enterSaves = false, // Enter adds a line in a multiline field.
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it.take(MAX_NOTE_LENGTH) },
            label = { Text(stringResource(R.string.note_text_label)) },
            minLines = 3,
            maxLines = 8,
            modifier = Modifier.fillMaxWidth(),
        )
        TimeRow(time, is24Hour)
    }
}

private const val MAX_AMOUNT_CHARS = 8
