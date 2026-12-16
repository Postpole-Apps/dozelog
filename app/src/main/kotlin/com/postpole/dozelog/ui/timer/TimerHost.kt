package com.postpole.dozelog.ui.timer

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.core.app.NotificationManagerCompat
import com.postpole.dozelog.R
import com.postpole.dozelog.data.db.PumpMode
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.data.db.SleepPlace
import com.postpole.dozelog.domain.timer.NotificationPermissionPolicy

/** Everything the timer controls can do. The screens are stateless: they only call these. */
class TimerCallbacks(
    val onBack: () -> Unit = {},
    val onNightDimChange: (Boolean) -> Unit = {},
    val onDiscard: () -> Unit = {},
    val onSide: (Side) -> Unit = {},
    val onTogglePause: () -> Unit = {},
    val onStop: () -> Unit = {},
    val onStart: () -> Unit = {},
    val onPumpMode: (PumpMode) -> Unit = {},
    val onSleepPlace: (SleepPlace?) -> Unit = {},
    val onSleepNote: (String) -> Unit = {},
)

/**
 * The part every timer screen shares: Night dim, the one-time notification permission request, the "notifications
 * are off" card, the replace / discard dialogs and the end-time and pump volume sheets. Nothing here shows an ad
 * or a Pro prompt; a save hands "saved" to Today and leaves.
 */
@Composable
fun TimerHost(
    viewModel: TimerViewModel,
    onBack: () -> Unit,
    content: @Composable (
        state: TimerUiState,
        nowMs: Long,
        nightDim: Boolean,
        callbacks: TimerCallbacks,
        notice: (@Composable () -> Unit)?,
    ) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val nowMs by rememberNowMs()
    var nightDim by rememberSaveable { mutableStateOf(false) }
    NightDimEffect(nightDim)

    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val notificationsEnabled = rememberNotificationsEnabled()
    var showRationale by rememberSaveable { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notificationsEnabled.value = NotificationManagerCompat.from(context).areNotificationsEnabled()
        if (!granted) viewModel.onNotifDenied()
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                // In context: a timer start explains first, then asks, never at launch. The timer runs either way.
                TimerEvent.Started -> {
                    val denials = viewModel.state.value.notifDenialCount
                    if (NotificationPermissionPolicy.shouldRequest(Build.VERSION.SDK_INT, denials, notificationsEnabled.value)) {
                        showRationale = true
                    }
                }
                TimerEvent.Saved -> {
                    haptic.performHapticFeedback(
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackType.Confirm else HapticFeedbackType.LongPress,
                    )
                    onBack()
                }
                TimerEvent.Discarded -> onBack()
                TimerEvent.Failed -> Unit
            }
        }
    }

    val callbacks = TimerCallbacks(
        onBack = onBack,
        onNightDimChange = { nightDim = it },
        onDiscard = viewModel::requestDiscard,
        onSide = viewModel::onSide,
        onTogglePause = viewModel::togglePause,
        onStop = viewModel::onStop,
        onStart = { if (state.kind == com.postpole.dozelog.domain.timer.TimerKind.SLEEP) viewModel.startSleep() else viewModel.startPump() },
        onPumpMode = viewModel::setPumpMode,
        onSleepPlace = viewModel::setSleepPlace,
        onSleepNote = viewModel::setSleepNote,
    )
    val notice: (@Composable () -> Unit)? = if (state.loaded && viewModel.showNotifCard(notificationsEnabled.value)) {
        { NotificationDeniedCard(onOpenSettings = { openNotificationSettings(context) }, onDismiss = viewModel::dismissNotifCard) }
    } else {
        null
    }

    content(state, nowMs, nightDim, callbacks, notice)

    if (showRationale) {
        NotificationRationaleDialog(
            onContinue = {
                showRationale = false
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            },
            onNotNow = { showRationale = false },
        )
    }

    state.replace?.let {
        AlertDialog(
            onDismissRequest = viewModel::cancelReplace,
            title = { Text(stringResource(R.string.timer_replace_title)) },
            text = { Text(stringResource(R.string.timer_replace_body)) },
            confirmButton = { TextButton(onClick = viewModel::confirmReplace) { Text(stringResource(R.string.timer_stop_save)) } },
            dismissButton = { TextButton(onClick = viewModel::cancelReplace) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (state.confirmDiscard) {
        AlertDialog(
            onDismissRequest = viewModel::cancelDiscard,
            title = { Text(stringResource(R.string.timer_discard)) },
            text = { Text(stringResource(R.string.timer_discard_confirm)) },
            confirmButton = { TextButton(onClick = viewModel::confirmDiscard) { Text(stringResource(R.string.timer_discard_action)) } },
            dismissButton = { TextButton(onClick = viewModel::cancelDiscard) { Text(stringResource(R.string.cancel)) } },
        )
    }
    val snapshot = state.snapshot
    if (snapshot != null) {
        when (state.sheet) {
            TimerSheet.END_TIME -> EndTimeSheet(
                startAt = snapshot.entry.startAt,
                nowMs = viewModel.nowMs(),
                zone = viewModel.zone(),
                env = viewModel.env(),
                onDismiss = viewModel::dismissSheet,
                onSave = { viewModel.saveWithEnd(it) },
            )
            TimerSheet.PUMP_VOLUME -> PumpVolumeSheet(
                unit = state.volumeUnit,
                mode = snapshot.entry.pumpMode,
                onDismiss = viewModel::dismissSheet,
                onSave = viewModel::savePump,
            )
            null -> Unit
        }
    }
}
