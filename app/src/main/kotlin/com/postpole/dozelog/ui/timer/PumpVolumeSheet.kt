package com.postpole.dozelog.ui.timer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import com.postpole.dozelog.R
import com.postpole.dozelog.data.PumpVolumes
import com.postpole.dozelog.data.db.PumpMode
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.ui.quicklog.QuickLogSheet
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing

/** Reads a typed amount: a comma or a point as the decimal mark. Blank or invalid is "no value". */
internal fun parseAmount(text: String): Double? =
    text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it >= 0 }

/**
 * The pump volumes in [unit], converted to ml. In "Total" mode one amount is stored on the pumped side, or split
 * equally when both sides were pumped, so the sum stays the total.
 */
internal fun pumpVolumes(
    unit: VolumeUnit,
    mode: PumpMode?,
    totalMode: Boolean,
    left: String,
    right: String,
    total: String,
): PumpVolumes {
    if (!totalMode) {
        return PumpVolumes(parseAmount(left)?.let(unit::toMl), parseAmount(right)?.let(unit::toMl))
    }
    val totalMl = parseAmount(total)?.let(unit::toMl) ?: return PumpVolumes()
    return when (mode) {
        PumpMode.LEFT -> PumpVolumes(leftMl = totalMl)
        PumpMode.RIGHT -> PumpVolumes(rightMl = totalMl)
        else -> PumpVolumes(leftMl = totalMl / 2, rightMl = totalMl / 2)
    }
}

/** Left and right volumes, or one "Total" field. Every field is optional. */
@Composable
fun PumpVolumeSheet(
    unit: VolumeUnit,
    mode: PumpMode?,
    onDismiss: () -> Unit,
    onSave: (PumpVolumes) -> Unit,
) {
    var totalMode by rememberSaveable { mutableStateOf(false) }
    var left by rememberSaveable { mutableStateOf("") }
    var right by rememberSaveable { mutableStateOf("") }
    var total by rememberSaveable { mutableStateOf("") }

    QuickLogSheet(
        title = stringResource(R.string.pump_volume_title),
        onDismiss = onDismiss,
        onSave = { close ->
            onSave(pumpVolumes(unit, mode, totalMode, left, right, total))
            close()
        },
    ) {
        Text(
            stringResource(R.string.pump_volume_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            Modifier.fillMaxWidth().heightIn(min = Sizes.touchTargetMin),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.pump_total), style = MaterialTheme.typography.bodyLarge)
            Switch(checked = totalMode, onCheckedChange = { totalMode = it })
        }
        if (totalMode) {
            AmountField(total, { total = it }, stringResource(R.string.pump_total), unit)
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
                AmountField(left, { left = it }, stringResource(R.string.side_left), unit, Modifier.weight(1f))
                AmountField(right, { right = it }, stringResource(R.string.side_right), unit, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun AmountField(value: String, onValueChange: (String) -> Unit, label: String, unit: VolumeUnit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = { onValueChange(it.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(MAX_AMOUNT_CHARS)) },
        label = { Text(label) },
        suffix = { Text(unit.symbol) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier.fillMaxWidth().heightIn(min = Sizes.fieldMinHeight),
    )
}

private const val MAX_AMOUNT_CHARS = 6
