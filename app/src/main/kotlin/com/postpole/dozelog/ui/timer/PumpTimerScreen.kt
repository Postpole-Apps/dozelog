package com.postpole.dozelog.ui.timer

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import com.postpole.dozelog.R
import com.postpole.dozelog.data.db.PumpMode
import com.postpole.dozelog.domain.timer.TimerEngine
import com.postpole.dozelog.ui.theme.Sizes

/** Pump: a Left / Right / Both row instead of the circles, with Pause and Stop & save. Both counts once. */
@Composable
fun PumpTimerScreen(onBack: () -> Unit, viewModel: TimerViewModel = hiltViewModel()) {
    TimerHost(viewModel, onBack) { state, nowMs, nightDim, callbacks, notice ->
        PumpTimerContent(state, nowMs, nightDim, callbacks, notice = notice)
    }
}

@Composable
fun PumpTimerContent(
    state: TimerUiState,
    nowMs: Long,
    nightDim: Boolean,
    callbacks: TimerCallbacks,
    modifier: Modifier = Modifier,
    notice: (@Composable () -> Unit)? = null,
) {
    val snapshot = state.snapshot
    val mode = snapshot?.entry?.pumpMode ?: state.pumpMode
    TimerFrame(
        title = stringResource(R.string.tile_pump),
        nightDim = nightDim,
        onNightDimChange = callbacks.onNightDimChange,
        onBack = callbacks.onBack,
        onDiscard = callbacks.onDiscard,
        modifier = modifier,
        notice = notice,
        hero = {
            TimerHero(if (snapshot != null) TimerEngine.elapsedMs(snapshot, nowMs) else 0L)
            if (snapshot != null && TimerEngine.isForgotten(snapshot, nowMs)) StillRunningHint()
        },
        controls = {
            val modes = PumpMode.entries
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                modes.forEachIndexed { index, option ->
                    SegmentedButton(
                        selected = option == mode,
                        onClick = { callbacks.onPumpMode(option) },
                        shape = SegmentedButtonDefaults.itemShape(index, modes.size),
                        modifier = Modifier.height(Sizes.touchTargetMin),
                    ) {
                        Text(
                            stringResource(
                                when (option) {
                                    PumpMode.LEFT -> R.string.side_left
                                    PumpMode.RIGHT -> R.string.side_right
                                    PumpMode.BOTH -> R.string.side_both
                                },
                            ),
                        )
                    }
                }
            }
            ControlRow(
                pause = {
                    PauseButton(
                        paused = snapshot != null && TimerEngine.isPaused(snapshot),
                        enabled = snapshot != null,
                        onClick = callbacks.onTogglePause,
                    )
                },
                action = {
                    if (snapshot == null) {
                        BigActionButton(stringResource(R.string.timer_start), true, callbacks.onStart, TimerTags.START, it)
                    } else {
                        BigActionButton(stringResource(R.string.timer_stop_save), true, callbacks.onStop, TimerTags.STOP_SAVE, it)
                    }
                },
            )
        },
    )
}
