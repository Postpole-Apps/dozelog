package com.postpole.dozelog.ui.quicklog

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.R
import com.postpole.dozelog.data.db.BottleContent
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.domain.quicklog.BottleAmounts
import com.postpole.dozelog.domain.quicklog.StartTime
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.ui.theme.NumberStyles
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing

private val CONTENTS = listOf(
    BottleContent.FORMULA to R.string.bottle_formula,
    BottleContent.EXPRESSED to R.string.bottle_expressed,
    BottleContent.OTHER to R.string.bottle_other,
)

/**
 * Content, an amount stepper (10 ml or 0.5 fl oz, never below 0), a time row, an optional note and Save.
 * The amount starts at this baby's last bottle, else 120 ml / 4 fl oz, so tile plus Save is two taps.
 */
@Composable
fun BottleSheet(
    env: QuickLogEnv,
    unit: VolumeUnit,
    lastBottleMl: Double?,
    onDismiss: () -> Unit,
    initial: LogEntry? = null,
    /** This baby's latest bottle amounts (ml), newest first. Up to 3 distinct ones show as chips (not when editing). */
    recentMl: List<Double> = emptyList(),
    onSave: (content: BottleContent, amountMl: Double, start: StartTime, note: String?) -> Unit,
) {
    var content by rememberSaveable { mutableStateOf(initial?.bottleContent ?: BottleContent.FORMULA) }
    var amountMl by rememberSaveable {
        mutableDoubleStateOf(initial?.amountMl?.takeIf { it > 0 } ?: BottleAmounts.defaultMl(unit, lastBottleMl))
    }
    var start by remember { mutableStateOf<StartTime>(initial?.let { editStart(it.startAt, env.zone) } ?: StartTime.Now) }
    var note by rememberSaveable { mutableStateOf(initial?.note.orEmpty()) }
    var typing by remember { mutableStateOf(false) }

    QuickLogSheet(
        title = stringResource(R.string.sheet_bottle),
        onDismiss = onDismiss,
        saveEnabled = BottleAmounts.canSave(amountMl),
        onSave = { close ->
            onSave(content, amountMl, start, note)
            close()
        },
    ) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            CONTENTS.forEachIndexed { index, (value, label) ->
                SegmentedButton(
                    selected = content == value,
                    onClick = { content = value },
                    shape = SegmentedButtonDefaults.itemShape(index, CONTENTS.size),
                ) { Text(stringResource(label), maxLines = 2) }
            }
        }
        AmountStepper(amountMl, unit, onChange = { amountMl = it }, onEdit = { typing = true })
        val chips = if (initial == null) BottleAmounts.recentChips(recentMl, unit) else emptyList()
        if (chips.isNotEmpty()) {
            val unitLabel = volumeUnitLabel(unit)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.s, Alignment.CenterHorizontally)) {
                chips.forEach { ml ->
                    SuggestionChip(onClick = { amountMl = ml }, label = { Text("${amountText(ml, unit)} $unitLabel") })
                }
            }
        }
        TimeRow(selected = start, onSelect = { start = it }, env = env)
        NoteField(note, { note = it })
    }
    if (typing) {
        AmountKeypadDialog(
            unit = unit,
            initialMl = amountMl,
            onConfirm = {
                amountMl = it
                typing = false
            },
            onDismiss = { typing = false },
        )
    }
}

@Composable
private fun AmountStepper(amountMl: Double, unit: VolumeUnit, onChange: (Double) -> Unit, onEdit: () -> Unit) {
    val value = amountText(amountMl, unit)
    val unitLabel = volumeUnitLabel(unit)
    val editDescription = stringResource(R.string.cd_amount_edit, "$value $unitLabel")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        StepButton(Icons.Filled.Remove, stringResource(R.string.cd_amount_decrease)) {
            onChange(BottleAmounts.step(amountMl, unit, -1))
        }
        Column(
            Modifier
                .weight(1f)
                .clip(MaterialTheme.shapes.medium)
                .clickable(onClick = onEdit)
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    contentDescription = editDescription
                }
                .padding(vertical = Spacing.s),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(value, style = NumberStyles.numberLarge, maxLines = 1)
            Text(unitLabel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        StepButton(Icons.Filled.Add, stringResource(R.string.cd_amount_increase)) {
            onChange(BottleAmounts.step(amountMl, unit, 1))
        }
    }
}

@Composable
private fun StepButton(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(Sizes.stepper).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
    ) {
        Icon(icon, contentDescription = description, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(24.dp))
    }
}
