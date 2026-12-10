package com.postpole.dozelog.ui.timer

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.R
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.domain.format.formatDuration
import com.postpole.dozelog.domain.format.spokenMinutes
import com.postpole.dozelog.domain.timer.TimerEngine
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing
import java.time.Duration

/** The breastfeed timer for one baby: route `timer/breast/{babyId}`. */
@Composable
fun BreastTimerScreen(onBack: () -> Unit, viewModel: TimerViewModel = androidx.hilt.navigation.compose.hiltViewModel()) {
    TimerHost(EntryType.BREAST, onBack, viewModel) { state, now, handlers -> BreastTimerContent(state, now, handlers) }
}

@Composable
fun BreastTimerContent(state: TimerScreenState, nowMs: Long, handlers: TimerHandlers) {
    val timer = state.timer
    val snapshot = timer?.let { TimerEngine.snapshot(it, nowMs) }
    TimerFrame(
        title = stringResource(R.string.tile_breastfeed),
        state = state,
        handlers = handlers,
        hero = {
            TimerHero(snapshot?.elapsedMs ?: 0L)
            if (snapshot != null) {
                Text(
                    stringResource(
                        R.string.timer_per_side,
                        formatDuration(Duration.ofMillis(snapshot.leftMs)),
                        formatDuration(Duration.ofMillis(snapshot.rightMs)),
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
                snapshot.lastSide?.let { last ->
                    Text(
                        stringResource(R.string.timer_last_side, stringResource(sideLabel(last))),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
                if (snapshot.hint) {
                    Text(
                        stringResource(R.string.timer_still_running),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        controls = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                SideCircle(Side.LEFT, snapshot?.leftMs ?: 0L, running = snapshot?.openSide == Side.LEFT, paused = snapshot?.paused == true && snapshot.lastSide == Side.LEFT, tag = TAG_SIDE_LEFT) {
                    handlers.onTapSide(Side.LEFT)
                }
                SideCircle(Side.RIGHT, snapshot?.rightMs ?: 0L, running = snapshot?.openSide == Side.RIGHT, paused = snapshot?.paused == true && snapshot.lastSide == Side.RIGHT, tag = TAG_SIDE_RIGHT) {
                    handlers.onTapSide(Side.RIGHT)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.m), verticalAlignment = Alignment.CenterVertically) {
                PauseButton(paused = snapshot?.paused == true, enabled = timer != null, onClick = handlers.onPauseResume)
                BigActionButton(stringResource(R.string.timer_stop_save), timer != null, TAG_STOP, handlers.onStop, Modifier.weight(1f))
            }
        },
    )
}

internal fun sideLabel(side: Side): Int = if (side == Side.LEFT) R.string.side_left else R.string.side_right

/** A 148 dp side button. The running side is `primaryContainer` with a 3 dp `primary` ring. */
@Composable
private fun SideCircle(side: Side, sideMs: Long, running: Boolean, paused: Boolean, tag: String, onClick: () -> Unit) {
    val resources = LocalContext.current.resources
    val minutes = spokenMinutes(sideMs)
    val stateLabel = resources.getString(
        when {
            running -> R.string.state_running
            paused -> R.string.state_paused
            else -> R.string.state_stopped
        },
    )
    val description = resources.getString(
        R.string.cd_side_state,
        resources.getString(sideLabel(side)),
        stateLabel,
        resources.getQuantityString(R.plurals.spoken_minutes, minutes, minutes),
    )
    Surface(
        onClick = onClick,
        modifier = Modifier
            .size(Sizes.timerSideButton)
            .testTag(tag)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
            },
        shape = CircleShape,
        color = if (running) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (running) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        border = if (running) BorderStroke(3.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        androidx.compose.foundation.layout.Box(Modifier.padding(Spacing.s), contentAlignment = Alignment.Center) {
            Text(stringResource(sideLabel(side)), style = MaterialTheme.typography.headlineSmall, maxLines = 1)
        }
    }
}
