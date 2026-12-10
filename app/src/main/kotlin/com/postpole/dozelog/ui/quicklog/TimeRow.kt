package com.postpole.dozelog.ui.quicklog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.R
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing
import java.time.Instant
import java.time.ZoneId

/** What the time row has picked: Now, a minus step, or a custom clock time. Survives rotation. */
@Stable
class TimeChoiceState(minus: Int = 0, custom: Int = NO_CUSTOM) {
    var minus by mutableIntStateOf(minus)
    var custom by mutableIntStateOf(custom)

    fun choice(): TimeChoice = TimeChoice(minus, custom.takeIf { it != NO_CUSTOM })

    /** The start time for a save at [now]. */
    fun resolve(now: Instant, zone: ZoneId): Instant = choice().resolve(now, zone)

    companion object {
        const val NO_CUSTOM = -1
    }
}

@Composable
fun rememberTimeChoice(): TimeChoiceState = rememberSaveable(
    saver = listSaver(save = { listOf(it.minus, it.custom) }, restore = { TimeChoiceState(it[0], it[1]) }),
) { TimeChoiceState() }

/**
 * `Now`, then "Started earlier?" with -5, -10, -15 min and Custom. Custom opens a time picker; a time
 * still ahead of now means yesterday (see [TimeChoice.customStart]), so a date beyond today is impossible.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun TimeRow(state: TimeChoiceState, is24Hour: Boolean, modifier: Modifier = Modifier) {
    var picking by rememberSaveable { mutableStateOf(false) }
    val now = state.minus == 0 && state.custom == TimeChoiceState.NO_CUSTOM
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            FilterChip(
                selected = now,
                onClick = {
                    state.minus = 0
                    state.custom = TimeChoiceState.NO_CUSTOM
                },
                label = { Text(stringResource(R.string.time_now)) },
                modifier = Modifier.heightIn(min = Sizes.touchTargetMin),
            )
        }
        Text(
            stringResource(R.string.started_earlier),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            TimeChoice.MINUS_STEPS.forEach { minutes ->
                FilterChip(
                    selected = state.minus == minutes && state.custom == TimeChoiceState.NO_CUSTOM,
                    onClick = {
                        state.minus = minutes
                        state.custom = TimeChoiceState.NO_CUSTOM
                    },
                    label = { Text(stringResource(R.string.minus_minutes, minutes)) },
                    modifier = Modifier.heightIn(min = Sizes.touchTargetMin),
                )
            }
            FilterChip(
                selected = state.custom != TimeChoiceState.NO_CUSTOM,
                onClick = { picking = true },
                label = { Text(customLabel(state, is24Hour)) },
                modifier = Modifier.heightIn(min = Sizes.touchTargetMin),
            )
        }
    }
    if (picking) {
        val initial = state.custom.takeIf { it != TimeChoiceState.NO_CUSTOM } ?: 0
        val picker = rememberTimePickerState(
            initialHour = initial / TimeChoice.MINUTES_PER_HOUR,
            initialMinute = initial % TimeChoice.MINUTES_PER_HOUR,
            is24Hour = is24Hour,
        )
        AlertDialog(
            onDismissRequest = { picking = false },
            title = { Text(stringResource(R.string.time_picker_title)) },
            text = { TimePicker(state = picker, modifier = Modifier.heightIn(min = 120.dp)) },
            confirmButton = {
                TextButton(onClick = {
                    state.custom = picker.hour * TimeChoice.MINUTES_PER_HOUR + picker.minute
                    state.minus = 0
                    picking = false
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { picking = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun customLabel(state: TimeChoiceState, is24Hour: Boolean): String {
    val minuteOfDay = state.custom
    if (minuteOfDay == TimeChoiceState.NO_CUSTOM) return stringResource(R.string.time_custom)
    val hour = minuteOfDay / TimeChoice.MINUTES_PER_HOUR
    val minute = minuteOfDay % TimeChoice.MINUTES_PER_HOUR
    val at = java.time.LocalTime.of(hour, minute)
    val pattern = if (is24Hour) "HH:mm" else "h:mm a"
    return java.time.format.DateTimeFormatter.ofPattern(pattern, java.util.Locale.getDefault()).format(at)
}
