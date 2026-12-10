package com.postpole.dozelog.ui.quicklog

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.R
import com.postpole.dozelog.ui.theme.DozelogShape
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing

/**
 * The shared quick-log sheet: a 32 x 4 handle, a title, scrolling [content] and a full-width 56 dp
 * Save at the bottom. A null [onSave] means the sheet saves from its own controls (the diaper kinds)
 * and has no Save button. Enter on a hardware keyboard saves when [enterSaves] and [saveEnabled].
 * There is no ad slot here.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickLogSheet(
    title: String,
    onDismiss: () -> Unit,
    onSave: (() -> Unit)?,
    modifier: Modifier = Modifier,
    saveEnabled: Boolean = true,
    enterSaves: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = DozelogShape.sheetTop,
        dragHandle = {
            Box(
                Modifier
                    .padding(vertical = Spacing.m)
                    .size(width = 32.dp, height = 4.dp)
                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = HANDLE_ALPHA), RoundedCornerShape(2.dp)),
            )
        },
    ) {
        Column(
            modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = Sizes.screenMargin)
                .onPreviewKeyEvent { event ->
                    val enter = event.key == Key.Enter || event.key == Key.NumPadEnter
                    if (onSave != null && enterSaves && enter && event.type == KeyEventType.KeyUp) {
                        if (saveEnabled) onSave()
                        true
                    } else {
                        false
                    }
                },
            verticalArrangement = Arrangement.spacedBy(Spacing.m),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.m),
                content = content,
            )
            if (onSave != null) {
                Button(
                    onClick = onSave,
                    enabled = saveEnabled,
                    modifier = Modifier.fillMaxWidth().heightIn(min = Sizes.buttonHeight),
                ) {
                    Text(stringResource(R.string.save))
                }
            }
            Box(Modifier.size(Spacing.s))
        }
    }
}

private const val HANDLE_ALPHA = 0.4f

/** The optional note: up to [MAX_NOTE_LENGTH] characters. */
@Composable
fun NoteField(value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = { onValueChange(it.take(MAX_NOTE_LENGTH)) },
        label = { Text(stringResource(R.string.note_label)) },
        modifier = modifier.fillMaxWidth().heightIn(min = Sizes.fieldMinHeight),
        minLines = 1,
        maxLines = 4,
    )
}
