package com.postpole.dozelog.ui.today

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.postpole.dozelog.R
import com.postpole.dozelog.domain.format.formatDurationMs
import com.postpole.dozelog.domain.units.formatVolume
import com.postpole.dozelog.ui.theme.NumberStyles
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing
import java.text.NumberFormat

/**
 * Today's totals for the current baby: feeds, bottle volume, sleep and diapers, with the 00 to 24
 * timeline under them. The timeline is hidden while a feed timer runs.
 */
@Composable
fun TotalsCard(state: TodayUiState, modifier: Modifier = Modifier) {
    val count = NumberFormat.getIntegerInstance()
    val feeds = count.format(state.totals.feeds)
    val bottle = formatVolume(state.totals.bottleMl, state.units.volume)
    val sleep = formatDurationMs(state.totals.sleepMs)
    val diapers = count.format(state.diapers)
    Column(
        modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(Sizes.cardPadding),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Total(stringResource(R.string.total_feeds), feeds)
            Total(stringResource(R.string.total_bottle), bottle)
            Total(stringResource(R.string.total_sleep), sleep)
            Total(stringResource(R.string.total_diapers), diapers)
        }
        if (!state.feedTimerRunning) {
            DayTimeline(
                data = state.timeline,
                description = stringResource(R.string.cd_today_summary, feeds, bottle, sleep, diapers),
            )
        }
    }
}

@Composable
private fun RowScope.Total(label: String, value: String) {
    Column(Modifier.weight(1f)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(value, style = NumberStyles.numberSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 2)
    }
}
