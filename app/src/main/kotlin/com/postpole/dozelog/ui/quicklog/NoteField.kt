package com.postpole.dozelog.ui.quicklog

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.postpole.dozelog.R
import com.postpole.dozelog.ui.theme.Sizes

/** The optional note: "Note (optional)", up to 500 characters. */
@Composable
fun NoteField(value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = { onValueChange(it.take(MAX_NOTE_CHARS)) },
        label = { Text(stringResource(R.string.note_label)) },
        minLines = 2,
        maxLines = 6,
        modifier = modifier.fillMaxWidth().heightIn(min = Sizes.fieldMinHeight),
    )
}
