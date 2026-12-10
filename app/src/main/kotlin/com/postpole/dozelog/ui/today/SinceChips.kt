package com.postpole.dozelog.ui.today

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.R
import com.postpole.dozelog.domain.format.formatClockTime
import com.postpole.dozelog.domain.format.formatDuration
import com.postpole.dozelog.ui.theme.DozelogShape
import com.postpole.dozelog.ui.theme.NumberStyles
import com.postpole.dozelog.ui.theme.Spacing
import java.time.ZoneId

/**
 * Three equal chips: since the last feed (or the previous feed's clock time while a feed timer runs),
 * the last diaper, and awake or asleep for. No colour means good or bad, no "due", no predictions.
 */
@Composable
fun SinceChips(state: TodayUiState, zone: ZoneId, is24Hour: Boolean, modifier: Modifier = Modifier) {
    val feedLabel: String
    val feedValue: String?
    if (state.feedTimerRunning) {
        feedLabel = stringResource(R.string.chip_previous_feed)
        feedValue = state.previousFeedAt?.let { formatClockTime(it, zone, is24Hour) }
    } else {
        feedLabel = stringResource(R.string.chip_since_feed)
        feedValue = state.sinceFeed?.let(::formatDuration)
    }
    val diaperValue = state.lastDiaperAgo?.let { stringResource(R.string.ago_format, formatDuration(it)) }
    val sleepLabel = stringResource(if (state.sleepTimerRunning) R.string.chip_asleep_for else R.string.chip_awake_for)
    val sleepValue = (if (state.sleepTimerRunning) state.asleepFor else state.awakeFor)?.let(::formatDuration)

    Row(
        modifier.fillMaxWidth().height(IntrinsicSize.Max),
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        Chip(feedLabel, feedValue)
        Chip(stringResource(R.string.chip_last_diaper), diaperValue)
        Chip(sleepLabel, sleepValue)
    }
}

@Composable
private fun RowScope.Chip(label: String, value: String?) {
    val shown = value ?: "—"
    val spoken = value ?: stringResource(R.string.cd_no_data_yet)
    val description = stringResource(R.string.cd_chip_format, label, spoken)
    Column(
        Modifier
            .weight(1f)
            .fillMaxHeight()
            .heightIn(min = 56.dp)
            .clip(DozelogShape.sinceChip)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(horizontal = Spacing.m, vertical = Spacing.s),
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        // Wraps onto two lines at large font sizes instead of clipping.
        Text(shown, style = NumberStyles.numberSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 2)
    }
}
