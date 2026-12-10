package com.postpole.dozelog.ui.timer

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.postpole.dozelog.R
import com.postpole.dozelog.domain.timer.TimerEngine
import com.postpole.dozelog.ui.quicklog.QuickLogEnv
import com.postpole.dozelog.ui.quicklog.QuickLogSheet
import java.time.LocalTime
import java.time.ZoneId

/**
 * "When did it end?" for a forgotten timer: a time picker that starts at now. Save is enabled only while the
 * picked time lies between the start and now (a time later than now means that time yesterday).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EndTimeSheet(
    startAt: Long,
    nowMs: Long,
    zone: ZoneId,
    env: QuickLogEnv,
    onDismiss: () -> Unit,
    onSave: (endAt: Long) -> Unit,
) {
    val state = rememberTimePickerState(
        initialHour = env.nowTime.hour,
        initialMinute = env.nowTime.minute,
        is24Hour = env.is24Hour,
    )
    val endAt = TimerEngine.resolveEndAt(LocalTime.of(state.hour, state.minute), nowMs, zone)
    val valid = TimerEngine.isValidEnd(startAt, endAt, nowMs)

    QuickLogSheet(
        title = stringResource(R.string.timer_fix_end_title),
        onDismiss = onDismiss,
        saveEnabled = valid,
        onSave = { close ->
            onSave(endAt)
            close()
        },
    ) {
        TimePicker(state = state)
        Text(
            stringResource(R.string.timer_end_time_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
