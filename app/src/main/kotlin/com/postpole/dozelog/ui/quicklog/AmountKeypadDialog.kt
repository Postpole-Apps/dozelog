package com.postpole.dozelog.ui.quicklog

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import com.postpole.dozelog.R
import com.postpole.dozelog.domain.quicklog.BottleAmounts
import com.postpole.dozelog.domain.units.VolumeUnit
import java.text.NumberFormat

@Composable
fun volumeUnitLabel(unit: VolumeUnit): String = stringResource(
    when (unit) {
        VolumeUnit.ML -> R.string.unit_ml
        VolumeUnit.US_FL_OZ -> R.string.unit_fl_oz_us
        VolumeUnit.UK_FL_OZ -> R.string.unit_fl_oz_uk
    },
)

/** The amount as shown between the stepper buttons: up to 2 decimals, no unit. */
fun amountText(ml: Double, unit: VolumeUnit): String =
    NumberFormat.getNumberInstance().apply { minimumFractionDigits = 0; maximumFractionDigits = 2 }.format(unit.fromMl(ml))

/** The starting text of the keypad: whole ml, or fl oz to two decimals with a plain dot. */
private fun plainAmount(ml: Double, unit: VolumeUnit): String {
    if (unit == VolumeUnit.ML) return Math.round(ml).toString()
    val value = unit.fromMl(ml)
    return if (value % 1.0 == 0.0) value.toLong().toString() else "%.2f".format(java.util.Locale.ROOT, value).trimEnd('0')
}

/**
 * A decimal keypad for typing the amount. ml takes whole numbers (1–999); fl oz takes decimals,
 * rounded to the nearest 0.25 on confirm (to 33.75). [onConfirm] gets canonical ml.
 */
@Composable
fun AmountKeypadDialog(
    unit: VolumeUnit,
    initialMl: Double,
    onConfirm: (Double) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf(plainAmount(initialMl, unit)) }
    val parsed = BottleAmounts.parseTyped(text, unit)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.amount_keypad_title)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(MAX_TYPED_CHARS) },
                label = { Text(stringResource(R.string.amount_keypad_label, volumeUnitLabel(unit))) },
                singleLine = true,
                isError = text.isNotEmpty() && parsed == null,
                keyboardOptions = KeyboardOptions(keyboardType = if (unit == VolumeUnit.ML) KeyboardType.Number else KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { parsed?.let(onConfirm) }, enabled = parsed != null) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

private const val MAX_TYPED_CHARS = 6
