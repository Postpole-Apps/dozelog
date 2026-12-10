package com.postpole.dozelog.ui.today

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.R
import com.postpole.dozelog.ui.theme.NumberStyles
import com.postpole.dozelog.ui.theme.Spacing

/**
 * Three equal chips: since the last feed (or the previous feed's clock time while a feed timer runs),
 * the last diaper, and awake or asleep for. No colour means good or bad, no "due", no predictions.
 */
@Composable
fun SinceChipsRow(chips: SinceChips, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
        SinceChip(
            label = stringResource(if (chips.feedPrevious) R.string.chip_previous_feed else R.string.chip_since_feed),
            value = chips.feedText,
            modifier = Modifier.weight(1f).fillMaxHeight(),
        )
        SinceChip(
            label = stringResource(R.string.chip_last_diaper),
            value = chips.diaperText?.let { stringResource(R.string.ago_format, it) },
            modifier = Modifier.weight(1f).fillMaxHeight(),
        )
        SinceChip(
            label = stringResource(if (chips.asleep) R.string.chip_asleep_for else R.string.chip_awake_for),
            value = chips.sleepText,
            modifier = Modifier.weight(1f).fillMaxHeight(),
        )
    }
}

@Composable
private fun SinceChip(label: String, value: String?, modifier: Modifier) {
    val spoken = "$label, ${value ?: stringResource(R.string.cd_no_data_yet)}"
    Column(
        modifier
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .semantics(mergeDescendants = true) { contentDescription = spoken }
            .padding(horizontal = Spacing.m, vertical = Spacing.s),
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        // No maxLines: at 200% the value wraps onto a second line instead of clipping.
        Text(value ?: "—", style = NumberStyles.numberSmall, color = MaterialTheme.colorScheme.onSurface)
    }
}
