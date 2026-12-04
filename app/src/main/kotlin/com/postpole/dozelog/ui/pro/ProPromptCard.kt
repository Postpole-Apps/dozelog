package com.postpole.dozelog.ui.pro

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.postpole.dozelog.R
import com.postpole.dozelog.ads.ProTrigger
import com.postpole.dozelog.ads.PromptScreen
import com.postpole.dozelog.ads.PromptSurface
import com.postpole.dozelog.ads.ScreenSignals
import com.postpole.dozelog.telemetry.MethodParam
import com.postpole.dozelog.telemetry.TriggerParam
import com.postpole.dozelog.ui.common.MiniBarChart
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The inline Pro card. It is laid out in the screen's content flow, so it scrolls with it and
 * never covers anything. It is an invitation, not a gate: no lock icon.
 *
 * [trendsPreviewCounts] is the optional blurred 30-day chart, used on Trends only.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProPromptCard(
    trigger: ProTrigger,
    price: String?,
    onCta: () -> Unit,
    onDismiss: (MethodParam) -> Unit,
    modifier: Modifier = Modifier,
    trendsPreviewCounts: List<Int>? = null,
) {
    require(trigger.surface == PromptSurface.CARD) { "Only card triggers use the inline card" }
    val (titleRes, bodyRes) = cardCopy(trigger)
    // At normal size the body stops at 4 lines; at 200% it may take what it needs.
    val bodyMaxLines = if (LocalDensity.current.fontScale >= LARGE_FONT_SCALE) Int.MAX_VALUE else 4
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.padding(Sizes.cardPadding), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(titleRes),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                )
                CloseButton(onClick = { onDismiss(MethodParam.CLOSE) })
            }
            Text(
                text = stringResource(bodyRes),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = bodyMaxLines,
                overflow = TextOverflow.Ellipsis,
            )
            if (trendsPreviewCounts != null) BlurredPreview(trendsPreviewCounts)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                verticalArrangement = Arrangement.spacedBy(Spacing.s),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(onClick = onCta, modifier = Modifier.heightIn(min = Sizes.touchTargetMin)) {
                    Text(proCtaText(price))
                }
                TextButton(
                    onClick = { onDismiss(MethodParam.NOT_NOW) },
                    modifier = Modifier.heightIn(min = Sizes.touchTargetMin),
                ) {
                    Text(stringResource(R.string.pro_prompt_not_now))
                }
            }
        }
    }
}

/** A 30-day chart that is only a taste: blurred on API 31+, faded under a veil below that. */
@Composable
private fun BlurredPreview(counts: List<Int>) {
    val chartModifier = Modifier
        .fillMaxWidth()
        .height(PREVIEW_HEIGHT)
    Box {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MiniBarChart(
                counts = counts,
                contentDescription = stringResource(R.string.cd_pro_prompt_preview),
                modifier = chartModifier.blur(8.dp),
            )
        } else {
            MiniBarChart(
                counts = counts,
                contentDescription = stringResource(R.string.cd_pro_prompt_preview),
                modifier = chartModifier.alpha(0.35f),
            )
            Box(chartModifier.background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.6f)))
        }
        Text(
            text = stringResource(R.string.pro_prompt_trends_preview_label),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.align(Alignment.Center),
        )
    }
}

private fun cardCopy(trigger: ProTrigger): Pair<Int, Int> = when (trigger) {
    ProTrigger.GROWTH_LOGGED -> R.string.pro_card_growth_title to R.string.pro_card_growth_body
    ProTrigger.SECOND_BABY_ADDED -> R.string.pro_card_second_baby_title to R.string.pro_card_second_baby_body
    ProTrigger.TRENDS_WEEK_FULL -> R.string.pro_card_trends_title to R.string.pro_card_trends_body
    ProTrigger.ENTRIES_MILESTONE -> error("The entries milestone is a sheet, not a card")
}

/**
 * Renders the automatic card for [screen] when the coordinator offers one. Place it in the
 * screen's content flow at its card slot. A screen without a slot never calls this, so its
 * prompts simply stay pending.
 */
@Composable
fun ProPromptCardHost(
    screen: PromptScreen,
    signals: ScreenSignals,
    onOpenPro: (TriggerParam) -> Unit,
    modifier: Modifier = Modifier.padding(horizontal = Sizes.screenMargin),
    viewModel: ProPromptViewModel = hiltViewModel(),
) {
    val signalFlow = remember { MutableStateFlow(signals) }
    LaunchedEffect(signals) { signalFlow.value = signals }
    val prompt by remember(screen) { viewModel.promptFor(screen, signalFlow) }.collectAsStateWithLifecycle()
    val price by viewModel.price.collectAsStateWithLifecycle()
    val counts by viewModel.previewCounts.collectAsStateWithLifecycle()
    val open = prompt?.takeIf { it.surface == PromptSurface.CARD } ?: return
    val openOnCta by rememberUpdatedState(onOpenPro)
    LaunchedEffect(open) { viewModel.onShown(open) }
    ProPromptCard(
        trigger = open.trigger,
        price = price,
        trendsPreviewCounts = if (open.trigger == ProTrigger.TRENDS_WEEK_FULL) counts else null,
        onCta = {
            viewModel.onCta(open)
            openOnCta(open.trigger.autoParam)
        },
        onDismiss = { viewModel.onDismissed(open, it) },
        modifier = modifier,
    )
}

private const val LARGE_FONT_SCALE = 2f
private val PREVIEW_HEIGHT = 80.dp
