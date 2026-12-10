package com.postpole.dozelog.ui.today

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.R
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.domain.format.formatTimer
import com.postpole.dozelog.domain.timer.RunningTimer
import com.postpole.dozelog.domain.timer.TimerEngine
import com.postpole.dozelog.domain.timer.TimerSnapshot
import com.postpole.dozelog.ui.theme.LocalDozelogColors
import com.postpole.dozelog.ui.theme.NumberStyles
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing
import com.postpole.dozelog.timers.TimerNotifier
import com.postpole.dozelog.ui.timer.rememberNowMs

const val TAG_TIMER_CARD = "today_timer_card"

/** One card per running timer for the current baby, newest first. The elapsed time ticks every second. */
@Composable
fun TimerCards(
    timers: List<RunningTimer>,
    onOpen: (RunningTimer) -> Unit,
    onPauseResume: (RunningTimer, nowMs: Long) -> Unit,
    onStop: (RunningTimer) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (timers.isEmpty()) return
    val now by rememberNowMs()
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        timers.forEach { timer ->
            key(timer.entry.id) {
                TimerCard(timer, TimerEngine.snapshot(timer, now), { onOpen(timer) }, { onPauseResume(timer, now) }, { onStop(timer) })
            }
        }
    }
}

@Composable
private fun TimerCard(timer: RunningTimer, snapshot: TimerSnapshot, onOpen: () -> Unit, onPauseResume: () -> Unit, onStop: () -> Unit) {
    val type = stringResource(TimerNotifier.typeLabel(timer.entry.type))
    val detail: String? = when {
        snapshot.paused -> stringResource(R.string.state_paused).replaceFirstChar { it.uppercase() }
        timer.entry.type == EntryType.BREAST -> snapshot.openSide?.let { stringResource(if (it == Side.LEFT) R.string.side_left else R.string.side_right) }
        timer.entry.type == EntryType.PUMP -> timer.entry.pumpMode?.let { stringResource(TimerNotifier.pumpModeLabel(it)) }
        else -> null
    }
    val title = if (detail != null) stringResource(R.string.timer_card_title, type, detail) else type
    val onCard = MaterialTheme.colorScheme.onPrimaryContainer
    Surface(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth().testTag(TAG_TIMER_CARD),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = onCard,
    ) {
        Row(Modifier.padding(Sizes.cardPadding), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    // Decorative: the title and the time carry the meaning.
                    Box(Modifier.size(8.dp).clip(CircleShape).background(LocalDozelogColors.current.liveIndicator))
                    Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (snapshot.hint) {
                    Text(stringResource(R.string.timer_still_running), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Text(formatTimer(snapshot.elapsedMs), style = NumberStyles.numberLarge, maxLines = 1)
            }
            if (timer.entry.type != EntryType.SLEEP) {
                OutlinedButton(
                    onClick = onPauseResume,
                    modifier = Modifier.heightIn(min = Sizes.buttonHeight),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = onCard),
                    border = BorderStroke(1.dp, onCard),
                ) {
                    Text(stringResource(if (snapshot.paused) R.string.timer_resume else R.string.timer_pause), maxLines = 1)
                }
            }
            Button(onClick = onStop, modifier = Modifier.heightIn(min = Sizes.buttonHeight)) {
                Text(stringResource(R.string.timer_stop), maxLines = 1)
            }
        }
    }
}
