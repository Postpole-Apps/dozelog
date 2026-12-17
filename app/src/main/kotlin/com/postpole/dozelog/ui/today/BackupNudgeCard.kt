package com.postpole.dozelog.ui.today

import android.content.ActivityNotFoundException
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.postpole.dozelog.R
import com.postpole.dozelog.data.BackupRepository
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing

private const val BACKUP_FILE_NAME = "dozelog-backup.json"

/** The Today card that asks the person to save a backup file. Draws nothing when the policy says not to. */
@Composable
fun BackupNudgeCard(modifier: Modifier = Modifier, viewModel: BackupNudgeViewModel = hiltViewModel()) {
    val visible by viewModel.visible.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Storage Access Framework, like Settings: no storage permission. A cancelled picker returns a null Uri.
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(BackupRepository.MIME_TYPE),
    ) { uri -> viewModel.backUpTo(uri) }
    val failedText = stringResource(R.string.backup_failed)

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                BackupNudgeEvent.OpenBackupPicker -> try {
                    launcher.launch(BACKUP_FILE_NAME)
                } catch (_: ActivityNotFoundException) {
                    viewModel.onPickerUnavailable()
                }
                BackupNudgeEvent.BackupFailed -> Toast.makeText(context, failedText, Toast.LENGTH_SHORT).show()
            }
        }
    }

    if (visible) {
        BackupNudgeContent(onBackUpNow = viewModel::onBackUpNow, onNotNow = viewModel::onNotNow, modifier = modifier)
    }
}

@Composable
fun BackupNudgeContent(onBackUpNow: () -> Unit, onNotNow: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .padding(horizontal = Sizes.screenMargin)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(Sizes.cardPadding),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Text(stringResource(R.string.backup_nudge_body), style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            TextButton(onClick = onBackUpNow) { Text(stringResource(R.string.backup_nudge_action)) }
            TextButton(onClick = onNotNow) { Text(stringResource(R.string.backup_nudge_dismiss)) }
        }
    }
}
