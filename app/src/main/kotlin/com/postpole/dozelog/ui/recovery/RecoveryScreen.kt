package com.postpole.dozelog.ui.recovery

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.postpole.dozelog.R

/** Shown instead of the app when the database cannot be opened. */
@Composable
fun RecoveryHost(viewModel: RecoveryViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { viewModel.restoreFrom(it) }
    RecoveryScreen(
        state = state,
        onTryAgain = viewModel::tryAgain,
        onRestore = { picker.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
        onStartFresh = viewModel::startFresh,
    )
}

@Composable
fun RecoveryScreen(
    state: RecoveryUiState,
    onTryAgain: () -> Unit,
    onRestore: () -> Unit,
    onStartFresh: () -> Unit,
) {
    var confirming by rememberSaveable { mutableStateOf(false) }
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        // Scrolls, so all three actions stay reachable at the largest font size.
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.recovery_title), style = MaterialTheme.typography.headlineMedium)
            Text(
                stringResource(R.string.recovery_message, stringResource(R.string.app_name)),
                style = MaterialTheme.typography.bodyLarge,
            )
            state.problem?.let {
                val text = when (it) {
                    RecoveryProblem.STILL_UNREADABLE -> R.string.recovery_still_unreadable
                    RecoveryProblem.RESTORE_FAILED -> R.string.recovery_restore_failed
                    RecoveryProblem.START_FRESH_FAILED -> R.string.recovery_start_fresh_failed
                }
                Text(stringResource(text), color = MaterialTheme.colorScheme.error)
            }
            Button(onClick = onTryAgain, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.recovery_try_again))
            }
            OutlinedButton(onClick = onRestore, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.recovery_restore))
            }
            OutlinedButton(onClick = { confirming = true }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.recovery_start_fresh))
            }
        }
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.recovery_confirm_title)) },
            text = { Text(stringResource(R.string.recovery_confirm_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirming = false
                    onStartFresh()
                }) { Text(stringResource(R.string.recovery_confirm_yes)) }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.recovery_confirm_cancel)) }
            },
        )
    }
}
