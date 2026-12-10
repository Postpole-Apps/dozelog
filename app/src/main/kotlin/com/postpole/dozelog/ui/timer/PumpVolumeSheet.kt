package com.postpole.dozelog.ui.timer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.R
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.ui.quicklog.QuickLogSheet
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing

private const val MAX_DIGITS = 7

/** A typed volume in [unit] as ml. Blank or not a non-negative number is null. */
internal fun parseVolumeMl(text: String, unit: VolumeUnit): Double? =
    text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it >= 0.0 && it.isFinite() }?.let(unit::toMl)

/**
 * Pump volume: left and right, or one Total. Every field is optional, so Save always works.
 * Volumes are stored in ml whatever unit is shown.
 */
@Composable
fun PumpVolumeSheet(
    unit: VolumeUnit,
    onSave: (leftMl: Double?, rightMl: Double?, totalMl: Double?) -> Unit,
    onDismiss: () -> Unit,
) {
    var total by remember { mutableStateOf(false) }
    var left by remember { mutableStateOf("") }
    var right by remember { mutableStateOf("") }
    var all by remember { mutableStateOf("") }
    QuickLogSheet(
        title = stringResource(R.string.pump_volume_title),
        onDismiss = onDismiss,
        onSave = {
            if (total) onSave(null, null, parseVolumeMl(all, unit)) else onSave(parseVolumeMl(left, unit), parseVolumeMl(right, unit), null)
        },
    ) {
        FilterChip(
            selected = total,
            onClick = { total = !total },
            label = { Text(stringResource(R.string.pump_total)) },
            modifier = Modifier.heightIn(min = Sizes.touchTargetMin),
        )
        if (total) {
            VolumeField(all, { all = it }, stringResource(R.string.pump_total_label, unit.symbol), Modifier.fillMaxWidth())
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
                VolumeField(left, { left = it }, stringResource(R.string.pump_left_label, unit.symbol), Modifier.weight(1f))
                VolumeField(right, { right = it }, stringResource(R.string.pump_right_label, unit.symbol), Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun VolumeField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(MAX_DIGITS)) },
        label = { Text(label, maxLines = 2) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier.heightIn(min = Sizes.fieldMinHeight.coerceAtLeast(56.dp)),
    )
}
