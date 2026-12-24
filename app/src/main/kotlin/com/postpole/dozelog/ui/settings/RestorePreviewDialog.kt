package com.postpole.dozelog.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.R
import com.postpole.dozelog.data.BackupPreview
import com.postpole.dozelog.data.PreviewResult
import com.postpole.dozelog.data.RestoreFailure
import com.postpole.dozelog.ui.babies.FREE_ACTIVE_BABIES
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@StringRes
internal fun RestoreFailure.messageRes(): Int = when (this) {
    RestoreFailure.UNREADABLE -> R.string.restore_backup_unreadable
    RestoreFailure.TOO_LARGE -> R.string.restore_backup_too_large
    RestoreFailure.INVALID -> R.string.restore_backup_invalid
    RestoreFailure.WRONG_APP -> R.string.restore_backup_wrong_app
    RestoreFailure.NEWER_FORMAT -> R.string.restore_backup_newer
    RestoreFailure.WRITE_FAILED -> R.string.restore_backup_write_failed
}

/**
 * Shows what a backup file holds before it is merged. A rejected file shows its usual message with only "OK".
 * Baby names are drawn here and nowhere else: they never reach telemetry or logs.
 */
@Composable
fun RestorePreviewDialog(state: RestorePreviewState, onRestore: () -> Unit, onCancel: () -> Unit) {
    val minTarget = Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp)
    when (val result = state.result) {
        is PreviewResult.Failed -> AlertDialog(
            onDismissRequest = onCancel,
            title = { Text(stringResource(R.string.restore_preview_title)) },
            text = { Text(stringResource(result.reason.messageRes())) },
            confirmButton = {
                TextButton(onClick = onCancel, modifier = minTarget) {
                    Text(stringResource(R.string.restore_preview_ok))
                }
            },
        )
        is PreviewResult.Ready -> AlertDialog(
            onDismissRequest = onCancel,
            title = { Text(stringResource(R.string.restore_preview_title)) },
            text = { PreviewBody(result.preview, state.overFreeLimit) },
            confirmButton = {
                TextButton(onClick = onRestore, modifier = minTarget) {
                    Text(stringResource(R.string.restore_preview_restore))
                }
            },
            dismissButton = {
                TextButton(onClick = onCancel, modifier = minTarget) {
                    Text(stringResource(R.string.restore_preview_cancel))
                }
            },
        )
    }
}

@Composable
private fun PreviewBody(p: BackupPreview, overFreeLimit: Boolean) {
    val date = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        p.latestChangeAt?.let {
            val day = Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate()
            Text(stringResource(R.string.restore_preview_latest, day.format(date)))
        }
        Text(stringResource(R.string.restore_preview_babies, p.babyNames.size))
        p.babyNames.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
        Text(stringResource(R.string.restore_preview_entries, p.entries))
        Text(stringResource(R.string.restore_preview_growth, p.growth))
        val first: LocalDate? = p.firstEntryDay
        val last: LocalDate? = p.lastEntryDay
        if (first != null && last != null) {
            Text(stringResource(R.string.restore_preview_range, first.format(date), last.format(date)))
        }
        if (overFreeLimit) {
            Text(
                stringResource(R.string.restore_preview_limit, FREE_ACTIVE_BABIES, p.activeBabiesAfter),
                color = MaterialTheme.colorScheme.error,
            )
        }
        Text(stringResource(R.string.restore_preview_explain))
    }
}
