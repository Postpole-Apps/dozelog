package com.postpole.dozelog.ui.pro

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.R
import com.postpole.dozelog.ads.DismissMethod
import com.postpole.dozelog.ads.ProTrigger
import com.postpole.dozelog.ui.common.MiniBarChart
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing

/** Title and body for a card trigger; null for the sheet-only [ProTrigger.ENTRIES_MILESTONE]. */
private fun cardCopy(trigger: ProTrigger): Pair<Int, Int>? = when (trigger) {
    ProTrigger.GROWTH_LOGGED -> R.string.pro_card_growth_title to R.string.pro_card_growth_body
    ProTrigger.SECOND_BABY_ADDED -> R.string.pro_card_second_baby_title to R.string.pro_card_second_baby_body
    ProTrigger.TRENDS_WEEK_FULL -> R.string.pro_card_trends_title to R.string.pro_card_trends_body
    ProTrigger.ENTRIES_MILESTONE -> null
}

/**
 * The inline Pro card. It sits in the screen's own content flow, so it scrolls with it and never
 * covers anything. There is no lock icon: it is an invitation, not a gate. [trendsPreview] (Trends
 * only) is the user's own 30-day chart, blurred.
 */
@Composable
fun ProPromptCard(
    trigger: ProTrigger,
    price: String?,
    onCta: () -> Unit,
    onDismiss: (DismissMethod) -> Unit,
    modifier: Modifier = Modifier,
    trendsPreview: List<Int>? = null,
) {
    val (title, body) = cardCopy(trigger) ?: return
    // At 200% the body is never cut off.
    val bodyMaxLines = if (LocalDensity.current.fontScale >= LARGE_FONT_SCALE) Int.MAX_VALUE else BODY_MAX_LINES
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.padding(Sizes.cardPadding)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { onDismiss(DismissMethod.CLOSE) }, modifier = Modifier.size(Sizes.touchTargetMin)) {
                    Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.pro_prompt_close))
                }
            }
            Text(
                stringResource(body),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = bodyMaxLines,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = Spacing.xs),
            )
            if (trendsPreview != null) {
                BlurredPreview(trendsPreview, Modifier.padding(top = Spacing.m))
            }
            Row(
                Modifier.fillMaxWidth().padding(top = Spacing.m),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(onClick = onCta, modifier = Modifier.heightIn(min = Sizes.touchTargetMin)) {
                    Text(proCtaText(price))
                }
                TextButton(
                    onClick = { onDismiss(DismissMethod.NOT_NOW) },
                    modifier = Modifier.padding(start = Spacing.s).heightIn(min = Sizes.touchTargetMin),
                ) {
                    Text(stringResource(R.string.pro_prompt_not_now))
                }
            }
        }
    }
}

/** A 30-day chart that hints at what Pro shows: blurred on API 31+, faded under a scrim below that. */
@Composable
private fun BlurredPreview(counts: List<Int>, modifier: Modifier = Modifier) {
    Column(modifier) {
        Box(Modifier.clip(RoundedCornerShape(8.dp))) {
            val description = stringResource(R.string.cd_pro_prompt_preview)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MiniBarChart(counts, description, Modifier.blur(8.dp), height = PREVIEW_HEIGHT)
            } else {
                MiniBarChart(counts, description, Modifier.alpha(0.35f), height = PREVIEW_HEIGHT)
                Box(
                    Modifier
                        .matchParentSize()
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.6f)),
                )
            }
        }
        Text(
            stringResource(R.string.pro_prompt_trends_preview_label),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = Spacing.xs),
        )
    }
}

private const val BODY_MAX_LINES = 4
private const val LARGE_FONT_SCALE = 2f
private val PREVIEW_HEIGHT = 72.dp
