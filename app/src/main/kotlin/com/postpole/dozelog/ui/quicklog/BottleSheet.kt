package com.postpole.dozelog.ui.quicklog

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.R
import com.postpole.dozelog.data.db.BottleContent
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.ui.theme.NumberStyles
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt

private val CONTENTS = listOf(
    BottleContent.FORMULA to R.string.bottle_formula,
    BottleContent.EXPRESSED to R.string.bottle_expressed,
    BottleContent.OTHER to R.string.bottle_other,
)

/**
 * Content, an amount stepper (10 ml or 0.5 fl oz), tap-to-type, the time row, a note and Save. The
 * amount starts at [lastAmountMl] (this baby's last bottle) or 120 ml / 4 fl oz, so tile + Save is 2 taps.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BottleSheet(
    unit: VolumeUnit,
    lastAmountMl: Double?,
    now: () -> Instant,
    zone: ZoneId,
    is24Hour: Boolean,
    onSave: (QuickLogRequest.Bottle) -> Unit,
    onDismiss: () -> Unit,
) {
    var content by rememberSaveable { mutableStateOf(BottleContent.FORMULA) }
    var amountMl by rememberSaveable { mutableDoubleStateOf(BottleAmounts.default(unit, lastAmountMl)) }
    var typing by rememberSaveable { mutableStateOf(false) }
    var note by rememberSaveable { mutableStateOf("") }
    val time = rememberTimeChoice()
    val canSave = BottleAmounts.canSave(amountMl)

    QuickLogSheet(
        title = stringResource(R.string.sheet_bottle),
        onDismiss = onDismiss,
        onSave = { onSave(QuickLogRequest.Bottle(content, amountMl, time.resolve(now(), zone), note)) },
        saveEnabled = canSave,
    ) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            CONTENTS.forEachIndexed { index, (value, label) ->
                SegmentedButton(
                    selected = content == value,
                    onClick = { content = value },
                    shape = SegmentedButtonDefaults.itemShape(index, CONTENTS.size),
                    modifier = Modifier.defaultMinSize(minHeight = Sizes.touchTargetMin),
                ) { Text(stringResource(label), maxLines = 2, textAlign = TextAlign.Center) }
            }
        }
        AmountStepper(
            ml = amountMl,
            unit = unit,
            onStep = { amountMl = BottleAmounts.stepped(amountMl, unit, it) },
            onEdit = { typing = true },
        )
        TimeRow(time, is24Hour)
        NoteField(note, { note = it })
    }
    if (typing) {
        AmountKeypadDialog(
            unit = unit,
            initialText = typedText(amountMl, unit),
            onConfirm = {
                amountMl = it
                typing = false
            },
            onDismiss = { typing = false },
        )
    }
}

@Composable
private fun AmountStepper(ml: Double, unit: VolumeUnit, onStep: (Int) -> Unit, onEdit: () -> Unit) {
    val number = NumberFormat.getNumberInstance(Locale.getDefault()).apply { maximumFractionDigits = 2 }.format(unit.fromMl(ml))
    val unitLabel = volumeUnitLabel(unit)
    val editDescription = stringResource(R.string.cd_amount_edit, "$number $unitLabel")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        StepButton(Icons.Filled.Remove, stringResource(R.string.cd_amount_decrease)) { onStep(-1) }
        Column(
            Modifier
                .weight(1f)
                .defaultMinSize(minHeight = Sizes.touchTargetMin)
                .clickable(role = Role.Button, onClick = onEdit)
                .semantics { contentDescription = editDescription }
                .padding(horizontal = Spacing.s),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(number, style = NumberStyles.numberLarge, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
            Text(unitLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        StepButton(Icons.Filled.Add, stringResource(R.string.cd_amount_increase)) { onStep(1) }
    }
}

@Composable
private fun StepButton(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(Sizes.stepper).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
    ) {
        Icon(icon, contentDescription = description, modifier = Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurface)
    }
}

/** The text the keypad opens with: whole ml, or fl oz without trailing zeros. */
private fun typedText(ml: Double, unit: VolumeUnit): String =
    if (unit == VolumeUnit.ML) {
        ml.roundToInt().toString()
    } else {
        DecimalFormat("0.##", DecimalFormatSymbols(Locale.US)).format(unit.fromMl(ml))
    }
