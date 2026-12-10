package com.postpole.dozelog.ui.today

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.R
import com.postpole.dozelog.data.db.PumpMode
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.domain.format.formatTimerClock
import com.postpole.dozelog.domain.timer.TimerEngine
import com.postpole.dozelog.domain.timer.TimerKind
import com.postpole.dozelog.domain.timer.TimerSnapshot
import com.postpole.dozelog.ui.theme.LocalDozelogColors
import com.postpole.dozelog.ui.theme.NumberStyles
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing

/** "Breastfeed · Left": the type and, when there is one, the side or state. Sleep is just "Sleep". */
@Composable
private fun cardTitle(s: TimerSnapshot): String {
    val type = stringResource(
        when (s.kind) {
            TimerKind.BREAST -> R.string.entry_type_breast
            TimerKind.PUMP -> R.string.entry_type_pump
            TimerKind.SLEEP -> R.string.entry_type_sleep
        },
    )
    val detail: String? = when {
        s.kind == TimerKind.SLEEP -> null
        TimerEngine.isPaused(s) -> stringResource(R.string.state_paused)
        s.kind == TimerKind.BREAST -> TimerEngine.runningSide(s)?.let { stringResource(if (it == Side.LEFT) R.string.side_left else R.string.side_right) }
        else -> when (s.entry.pumpMode) {
            PumpMode.LEFT -> stringResource(R.string.side_left)
            PumpMode.RIGHT -> stringResource(R.string.side_right)
            PumpMode.BOTH -> stringResource(R.string.side_both)
            null -> null
        }
    }
    return if (detail != null) stringResource(R.string.timer_card_title, type, detail) else type
}

/** One card per running timer, at the top of Today. Tapping it opens the timer screen. */
@Composable
fun TimerCard(
    timer: TimerSnapshot,
    nowMs: Long,
    onOpen: () -> Unit,
    onTogglePause: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val paused = TimerEngine.isPaused(timer)
    Surface(
        onClick = onOpen,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Column(Modifier.padding(Sizes.cardPadding), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Decorative: the card text already says it is running.
                Spacer(Modifier.size(8.dp).clip(CircleShape).background(LocalDozelogColors.current.liveIndicator))
                Spacer(Modifier.width(Spacing.s))
                Text(cardTitle(timer), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (TimerEngine.isForgotten(timer, nowMs)) {
                Text(stringResource(R.string.timer_still_running), style = MaterialTheme.typography.bodySmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                Text(
                    formatTimerClock(TimerEngine.elapsedMs(timer, nowMs)),
                    style = NumberStyles.numberLarge,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                if (timer.kind != TimerKind.SLEEP) {
                    OutlinedButton(onClick = onTogglePause, modifier = Modifier.heightIn(min = Sizes.buttonHeight)) {
                        Text(stringResource(if (paused) R.string.timer_resume else R.string.timer_pause), maxLines = 1)
                    }
                }
                Button(onClick = onStop, modifier = Modifier.heightIn(min = Sizes.buttonHeight)) {
                    Text(stringResource(R.string.timer_stop), maxLines = 1)
                }
            }
        }
    }
}
