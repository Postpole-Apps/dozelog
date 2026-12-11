package com.postpole.dozelog.ui.quicklog

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.R
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing
import kotlinx.coroutines.launch

/**
 * The shared quick-log sheet: a modal bottom sheet with a handle, a title, scrolling content and a
 * 56 dp full-width Save button. [onSave] is null for a sheet that saves on a tap in its content
 * (Diaper). Both [onSave] and [content] get `close`, which hides the sheet and then calls
 * [onDismiss], so "sheet fully closed" is a real moment. A hardware Enter saves; on a multi-line
 * sheet it is Ctrl+Enter, so Enter can still start a new line.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickLogSheet(
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onSave: ((close: () -> Unit) -> Unit)? = null,
    saveEnabled: Boolean = true,
    multiline: Boolean = false,
    content: @Composable ColumnScope.(close: () -> Unit) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    val close: () -> Unit = {
        if (!closing) {
            closing = true
            scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() }
        }
    }
    val submit: () -> Unit = { if (!closing && saveEnabled) onSave?.invoke(close) }

    ModalBottomSheet(
        onDismissRequest = { if (!closing) { closing = true; onDismiss() } },
        sheetState = sheetState,
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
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
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .onPreviewKeyEvent { event ->
                    val enter = event.key == Key.Enter || event.key == Key.NumPadEnter
                    if (onSave != null && enter && event.type == KeyEventType.KeyUp && (!multiline || event.isCtrlPressed)) {
                        submit()
                        true
                    } else {
                        false
                    }
                }
                .padding(horizontal = Sizes.screenMargin),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = Spacing.l))
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(Spacing.l),
            ) {
                content(close)
            }
            if (onSave != null) {
                Button(
                    onClick = submit,
                    enabled = saveEnabled && !closing,
                    modifier = Modifier.padding(vertical = Spacing.l).fillMaxWidth().heightIn(min = Sizes.buttonHeight),
                ) {
                    Text(stringResource(R.string.save))
                }
            }
        }
    }
}

/** What every sheet needs from the outside: the phone's clock format and the current local time and date. */
data class QuickLogEnv(
    val is24Hour: Boolean,
    val nowTime: java.time.LocalTime,
    val today: java.time.LocalDate,
    /** The zone that local times and dates are read in. */
    val zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
)

/** The start an edit sheet begins with: the entry's own local day and minute. */
fun editStart(startAt: Long, zone: java.time.ZoneId): com.postpole.dozelog.domain.quicklog.StartTime.OnDay {
    val local = java.time.Instant.ofEpochMilli(startAt).atZone(zone)
    return com.postpole.dozelog.domain.quicklog.StartTime.OnDay(local.toLocalDate(), local.toLocalTime().withSecond(0).withNano(0))
}

/** The optional-note limit shared by every sheet. */
const val MAX_NOTE_CHARS = 500

private const val HANDLE_ALPHA = 0.4f
