package com.postpole.dozelog.ui.quicklog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.postpole.dozelog.R
import com.postpole.dozelog.domain.quicklog.StartTime
import com.postpole.dozelog.ui.theme.Spacing
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * "Now", then "Started earlier?" with −5, −10, −15 min and Custom. Time defaults to now. Custom opens
 * a time picker; a clock time later than now means that time yesterday (see [StartTime.Custom]).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TimeRow(
    selected: StartTime,
    onSelect: (StartTime) -> Unit,
    env: QuickLogEnv,
    modifier: Modifier = Modifier,
    dialogTitle: String = stringResource(R.string.time_dialog_title),
) {
    val is24Hour = env.is24Hour
    var picking by remember { mutableStateOf(false) }
    val editing = selected as? StartTime.OnDay
    if (editing != null) {
        // Editing a logged entry: its time on its own day, changed with the picker.
        FilterChip(
            selected = true,
            onClick = { picking = true },
            label = { Text(clockText(editing.time, is24Hour)) },
            modifier = modifier,
        )
        if (picking) {
            CustomTimeDialog(
                title = dialogTitle,
                initial = editing.time,
                is24Hour = is24Hour,
                onConfirm = {
                    onSelect(StartTime.OnDay(editing.day, it))
                    picking = false
                },
                onDismiss = { picking = false },
            )
        }
        return
    }
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        FilterChip(
            selected = selected == StartTime.Now,
            onClick = { onSelect(StartTime.Now) },
            label = { Text(stringResource(R.string.time_now)) },
        )
        Text(
            stringResource(R.string.started_earlier),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        StartTime.PRESET_MINUTES.forEach { minutes ->
            FilterChip(
                selected = selected == StartTime.MinutesAgo(minutes),
                onClick = { onSelect(StartTime.MinutesAgo(minutes)) },
                label = { Text(stringResource(R.string.minus_minutes, minutes)) },
            )
        }
        FilterChip(
            selected = selected is StartTime.Custom,
            onClick = { picking = true },
            label = {
                Text(
                    (selected as? StartTime.Custom)?.let { clockText(it.time, is24Hour) } ?: stringResource(R.string.time_custom),
                )
            },
        )
    }
    if (picking) {
        CustomTimeDialog(
            title = dialogTitle,
            initial = (selected as? StartTime.Custom)?.time ?: env.nowTime,
            is24Hour = is24Hour,
            onConfirm = {
                onSelect(StartTime.Custom(it))
                picking = false
            },
            onDismiss = { picking = false },
        )
    }
}

private fun clockText(time: LocalTime, is24Hour: Boolean): String =
    if (is24Hour) time.format(DateTimeFormatter.ofPattern("HH:mm")) else time.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CustomTimeDialog(
    title: String,
    initial: LocalTime,
    is24Hour: Boolean,
    onConfirm: (LocalTime) -> Unit,
    onDismiss: () -> Unit,
) {
    val state = rememberTimePickerState(initialHour = initial.hour, initialMinute = initial.minute, is24Hour = is24Hour)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { TimePicker(state = state) },
        confirmButton = { TextButton(onClick = { onConfirm(LocalTime.of(state.hour, state.minute)) }) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
