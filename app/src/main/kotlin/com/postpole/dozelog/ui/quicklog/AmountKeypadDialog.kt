package com.postpole.dozelog.ui.quicklog

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import com.postpole.dozelog.R
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.ui.theme.Sizes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn

/** The unit's label as shown next to an amount. */
@Composable
fun volumeUnitLabel(unit: VolumeUnit): String = stringResource(
    when (unit) {
        VolumeUnit.ML -> R.string.unit_ml
        VolumeUnit.US_FL_OZ -> R.string.unit_fl_oz_us
        VolumeUnit.UK_FL_OZ -> R.string.unit_fl_oz_uk
    },
)

/**
 * Decimal keypad for a typed bottle amount. ml takes whole numbers 1 to 999; fl oz takes a decimal that
 * is rounded to the nearest 0.25 on confirm (max 33.75). OK stays off until the text is valid.
 */
@Composable
fun AmountKeypadDialog(
    unit: VolumeUnit,
    initialText: String,
    onConfirm: (Double) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(initialText) }
    val parsed = BottleAmounts.parseTyped(text, unit)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.bottle_amount_title)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(MAX_TYPED_CHARS) },
                singleLine = true,
                label = { Text(volumeUnitLabel(unit)) },
                supportingText = {
                    Text(
                        stringResource(
                            if (unit == VolumeUnit.ML) R.string.bottle_amount_hint_ml else R.string.bottle_amount_hint_fl_oz,
                        ),
                    )
                },
                isError = text.isNotBlank() && parsed == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth().heightIn(min = Sizes.fieldMinHeight),
            )
        },
        confirmButton = {
            TextButton(onClick = { parsed?.let(onConfirm) }, enabled = parsed != null) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

private const val MAX_TYPED_CHARS = 8
