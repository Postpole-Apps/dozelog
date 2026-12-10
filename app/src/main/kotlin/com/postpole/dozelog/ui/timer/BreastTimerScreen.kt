package com.postpole.dozelog.ui.timer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.hilt.navigation.compose.hiltViewModel
import com.postpole.dozelog.R
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.domain.format.formatDuration
import com.postpole.dozelog.domain.timer.TimerEngine
import com.postpole.dozelog.ui.theme.Spacing
import java.time.Duration

/** Breastfeed: Left and Right circles in the bottom half, with Pause and Stop & save below them. */
@Composable
fun BreastTimerScreen(onBack: () -> Unit, viewModel: TimerViewModel = hiltViewModel()) {
    TimerHost(viewModel, onBack) { state, nowMs, nightDim, callbacks, notice ->
        BreastTimerContent(state, nowMs, nightDim, callbacks, notice = notice)
    }
}

@Composable
fun BreastTimerContent(
    state: TimerUiState,
    nowMs: Long,
    nightDim: Boolean,
    callbacks: TimerCallbacks,
    modifier: Modifier = Modifier,
    notice: (@Composable () -> Unit)? = null,
) {
    val snapshot = state.snapshot
    val running = snapshot != null
    TimerFrame(
        title = stringResource(R.string.tile_breastfeed),
        nightDim = nightDim,
        onNightDimChange = callbacks.onNightDimChange,
        onBack = callbacks.onBack,
        onDiscard = callbacks.onDiscard,
        modifier = modifier,
        notice = notice,
        hero = {
            TimerHero(if (snapshot != null) TimerEngine.elapsedMs(snapshot, nowMs) else 0L)
            if (snapshot != null) {
                val left = formatDuration(Duration.ofMillis(TimerEngine.sideMs(snapshot, Side.LEFT, nowMs)))
                val right = formatDuration(Duration.ofMillis(TimerEngine.sideMs(snapshot, Side.RIGHT, nowMs)))
                Text(
                    stringResource(R.string.timer_sides_format, left, right),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
                TimerEngine.lastSide(snapshot)?.let { last ->
                    Text(
                        stringResource(R.string.timer_last_side, stringResource(if (last == Side.LEFT) R.string.side_left else R.string.side_right)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (TimerEngine.isForgotten(snapshot, nowMs)) StillRunningHint()
            }
        },
        controls = {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                SideButton(
                    stringResource(R.string.side_left), sideState(snapshot, Side.LEFT),
                    snapshot?.let { TimerEngine.sideMs(it, Side.LEFT, nowMs) } ?: 0L,
                    { callbacks.onSide(Side.LEFT) }, TimerTags.SIDE_LEFT,
                )
                SideButton(
                    stringResource(R.string.side_right), sideState(snapshot, Side.RIGHT),
                    snapshot?.let { TimerEngine.sideMs(it, Side.RIGHT, nowMs) } ?: 0L,
                    { callbacks.onSide(Side.RIGHT) }, TimerTags.SIDE_RIGHT,
                )
            }
            ControlRow(
                pause = {
                    PauseButton(
                        paused = snapshot != null && TimerEngine.isPaused(snapshot),
                        enabled = running,
                        onClick = callbacks.onTogglePause,
                    )
                },
                action = { BigActionButton(stringResource(R.string.timer_stop_save), running, callbacks.onStop, TimerTags.STOP_SAVE, it) },
            )
        },
    )
}

/** "Still running?": a hint, not advice. */
@Composable
fun StillRunningHint(modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.timer_still_running),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}
