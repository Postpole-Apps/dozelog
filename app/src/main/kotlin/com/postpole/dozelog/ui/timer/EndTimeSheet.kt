package com.postpole.dozelog.ui.timer

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.postpole.dozelog.R
import com.postpole.dozelog.domain.timer.EndTime
import com.postpole.dozelog.domain.timer.EndTimeCheck
import com.postpole.dozelog.ui.quicklog.QuickLogEnv
import com.postpole.dozelog.ui.quicklog.QuickLogSheet
import java.time.LocalTime
import java.time.ZoneId

/**
 * "When did it end?" for a forgotten timer. The picker starts at now; Save is off for an end before
 * the start or after now.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EndTimeSheet(
    startAt: Long,
    nowMs: Long,
    zone: ZoneId,
    env: QuickLogEnv,
    onConfirm: (endAt: Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val picker = rememberTimePickerState(initialHour = env.nowTime.hour, initialMinute = env.nowTime.minute, is24Hour = env.is24Hour)
    val end = EndTime.resolve(LocalTime.of(picker.hour, picker.minute), nowMs, zone)
    val check = EndTime.validate(end, startAt, nowMs)
    QuickLogSheet(
        title = stringResource(R.string.timer_fix_end_title),
        onDismiss = onDismiss,
        onSave = { onConfirm(end) },
        saveEnabled = check == EndTimeCheck.OK,
    ) {
        TimePicker(state = picker)
        if (check != EndTimeCheck.OK) {
            Text(stringResource(R.string.timer_end_invalid), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }
}
