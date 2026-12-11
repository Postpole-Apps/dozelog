package com.postpole.dozelog.ui.quicklog

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.R
import com.postpole.dozelog.domain.quicklog.StartTime

/** A multi-line note (required, 500 characters) and the time row. */
/** The values an edited note opens with. */
data class NoteInitial(val text: String, val start: StartTime)

@Composable
fun NoteSheet(
    env: QuickLogEnv,
    onDismiss: () -> Unit,
    /** Set to edit an existing note: the sheet opens with this text and time. */
    initial: NoteInitial? = null,
    onSave: (text: String, start: StartTime) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(initial?.text.orEmpty()) }
    var start by remember { mutableStateOf(initial?.start ?: StartTime.Now) }
    QuickLogSheet(
        title = stringResource(R.string.sheet_note),
        onDismiss = onDismiss,
        saveEnabled = text.isNotBlank(),
        multiline = true,
        onSave = { close ->
            onSave(text, start)
            close()
        },
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it.take(MAX_NOTE_CHARS) },
            label = { Text(stringResource(R.string.note_text_label)) },
            minLines = 4,
            maxLines = 10,
            modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
        )
        TimeRow(selected = start, onSelect = { start = it }, env = env)
    }
}
