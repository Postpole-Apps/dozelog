package com.postpole.dozelog.ui.timer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.postpole.dozelog.R
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.PumpMode
import com.postpole.dozelog.domain.timer.TimerEngine
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing

/** The pump timer for one baby: route `timer/pump/{babyId}`. */
@Composable
fun PumpTimerScreen(onBack: () -> Unit, viewModel: TimerViewModel = androidx.hilt.navigation.compose.hiltViewModel()) {
    TimerHost(EntryType.PUMP, onBack, viewModel) { state, now, handlers -> PumpTimerContent(state, now, handlers) }
}

@Composable
fun PumpTimerContent(state: TimerScreenState, nowMs: Long, handlers: TimerHandlers) {
    val timer = state.timer
    val snapshot = timer?.let { TimerEngine.snapshot(it, nowMs) }
    TimerFrame(
        title = stringResource(R.string.tile_pump),
        state = state,
        handlers = handlers,
        hero = {
            TimerHero(snapshot?.elapsedMs ?: 0L)
            if (snapshot?.hint == true) {
                Text(stringResource(R.string.timer_still_running), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
        },
        controls = {
            PumpModeRow(state.pumpMode, handlers.onPumpMode)
            if (timer == null) {
                BigActionButton(stringResource(R.string.timer_start), true, TAG_START, handlers.onStart, Modifier.fillMaxWidth())
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.m), verticalAlignment = Alignment.CenterVertically) {
                    PauseButton(paused = snapshot?.paused == true, enabled = true, onClick = handlers.onPauseResume)
                    BigActionButton(stringResource(R.string.timer_stop_save), true, TAG_STOP, handlers.onStop, Modifier.weight(1f))
                }
            }
        },
    )
}

/** Left / Right / Both. Both counts once. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PumpModeRow(selected: PumpMode, onSelect: (PumpMode) -> Unit) {
    val modes = listOf(PumpMode.LEFT to R.string.side_left, PumpMode.RIGHT to R.string.side_right, PumpMode.BOTH to R.string.side_both)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().testTag(TAG_PUMP_MODES)) {
        modes.forEachIndexed { index, (mode, label) ->
            SegmentedButton(
                selected = mode == selected,
                onClick = { onSelect(mode) },
                shape = SegmentedButtonDefaults.itemShape(index, modes.size),
                modifier = Modifier.heightIn(min = Sizes.touchTargetMin),
            ) {
                Text(stringResource(label), maxLines = 1)
            }
        }
    }
}
