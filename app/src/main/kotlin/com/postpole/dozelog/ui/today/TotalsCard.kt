package com.postpole.dozelog.ui.today

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.R
import com.postpole.dozelog.domain.format.formatDuration
import com.postpole.dozelog.domain.totals.DayTotals
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.domain.units.formatVolume
import com.postpole.dozelog.ui.theme.NumberStyles
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing
import java.time.Duration

/** Today's totals (feeds, bottle volume, sleep, diapers) and, unless a feed timer runs, the 00–24 timeline. */
@Composable
fun TotalsCard(
    totals: DayTotals,
    timeline: TimelineData,
    showTimeline: Boolean,
    volumeUnit: VolumeUnit,
    modifier: Modifier = Modifier,
) {
    val feeds = totals.feeds.toString()
    val bottle = formatVolume(totals.bottleMl, volumeUnit)
    val sleep = formatDuration(Duration.ofMillis(totals.sleepMs))
    val diapers = totals.diapersByKind.values.sum().toString()
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(Sizes.cardPadding),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Total(stringResource(R.string.total_feeds), feeds, Modifier.weight(1f))
            Total(stringResource(R.string.total_bottle), bottle, Modifier.weight(1f))
            Total(stringResource(R.string.total_sleep), sleep, Modifier.weight(1f))
            Total(stringResource(R.string.total_diapers), diapers, Modifier.weight(1f))
        }
        if (showTimeline) {
            DayTimeline(timeline, stringResource(R.string.cd_today_summary, feeds, bottle, sleep, diapers))
        }
    }
}

@Composable
private fun Total(label: String, value: String, modifier: Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = NumberStyles.numberSmall, color = MaterialTheme.colorScheme.onSurface)
    }
}
