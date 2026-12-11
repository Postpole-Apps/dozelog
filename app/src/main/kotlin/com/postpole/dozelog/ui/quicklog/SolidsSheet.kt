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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import com.postpole.dozelog.R
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.domain.quicklog.StartTime
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing

const val MAX_FOOD_CHARS = 60

/** The stored unit code and its label. The code is stored as is; the label is for display. */
private val UNITS = listOf(
    "g" to R.string.unit_g,
    "ml" to R.string.unit_ml,
    "tsp" to R.string.unit_tsp,
    "tbsp" to R.string.unit_tbsp,
    "portion" to R.string.unit_portion,
)

/** Food (required, 60 characters), an optional amount with a unit, the time row and an optional note. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SolidsSheet(
    env: QuickLogEnv,
    onDismiss: () -> Unit,
    initial: LogEntry? = null,
    onSave: (food: String, amount: Double?, unit: String?, start: StartTime, note: String?) -> Unit,
) {
    var food by rememberSaveable { mutableStateOf(initial?.solidsText.orEmpty()) }
    var amountText by rememberSaveable { mutableStateOf(initial?.solidsAmount?.let(::plainNumber).orEmpty()) }
    var unit by rememberSaveable { mutableStateOf(initial?.solidsUnit?.takeIf { u -> UNITS.any { it.first == u } } ?: UNITS.first().first) }
    var start by remember { mutableStateOf<StartTime>(initial?.let { editStart(it.startAt, env.zone) } ?: StartTime.Now) }
    var note by rememberSaveable { mutableStateOf(initial?.note.orEmpty()) }
    val amount = amountText.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }

    QuickLogSheet(
        title = stringResource(R.string.sheet_solids),
        onDismiss = onDismiss,
        saveEnabled = food.isNotBlank(),
        onSave = { close ->
            onSave(food, amount, unit, start, note)
            close()
        },
    ) {
        OutlinedTextField(
            value = food,
            onValueChange = { food = it.take(MAX_FOOD_CHARS) },
            label = { Text(stringResource(R.string.solids_food_label)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().heightIn(min = Sizes.fieldMinHeight),
        )
        OutlinedTextField(
            value = amountText,
            onValueChange = { amountText = it.take(MAX_AMOUNT_CHARS) },
            label = { Text(stringResource(R.string.solids_amount_label)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth().heightIn(min = Sizes.fieldMinHeight),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            UNITS.forEach { (code, label) ->
                FilterChip(selected = unit == code, onClick = { unit = code }, label = { Text(stringResource(label)) })
            }
        }
        TimeRow(selected = start, onSelect = { start = it }, env = env)
        NoteField(note, { note = it })
    }
}

private const val MAX_AMOUNT_CHARS = 7

/** 2 as "2", 1.5 as "1.5": a plain dot, no grouping, so it parses back the same. */
internal fun plainNumber(value: Double): String =
    if (value % 1.0 == 0.0) value.toLong().toString() else value.toString().take(MAX_AMOUNT_CHARS)
