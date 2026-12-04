package com.postpole.dozelog.ui.pro

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.postpole.dozelog.R
import com.postpole.dozelog.ads.PromptScreen
import com.postpole.dozelog.ads.PromptSurface
import com.postpole.dozelog.ads.ScreenSignals
import com.postpole.dozelog.telemetry.MethodParam
import com.postpole.dozelog.telemetry.TriggerParam
import com.postpole.dozelog.ui.common.MiniBarChart
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing
import kotlinx.coroutines.flow.MutableStateFlow

/** The test tag of the scrolling column inside the sheet. */
const val PRO_PROMPT_SHEET_CONTENT_TAG = "pro_prompt_sheet_content"

/** "Get Pro · <price>", or "Get Pro" while [price] is null. The price is always Play's formatted price. */
@Composable
internal fun proCtaText(price: String?): String =
    if (price != null) stringResource(R.string.pro_cta_price, price) else stringResource(R.string.pro_cta_no_price)

/**
 * The automatic Pro sheet: a dismissible modal bottom sheet, never full screen.
 * Swipe down, a scrim tap and back all arrive as [MethodParam.SWIPE].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProPromptSheet(
    price: String?,
    previewCounts: List<Int>,
    onCta: () -> Unit,
    onDismiss: (MethodParam) -> Unit,
) {
    val maxHeight = (LocalConfiguration.current.screenHeightDp * SHEET_MAX_HEIGHT_FRACTION).dp
    ModalBottomSheet(
        onDismissRequest = { onDismiss(MethodParam.SWIPE) },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        scrimColor = Color.Black.copy(alpha = 0.32f),
        dragHandle = {
            Box(
                Modifier
                    .padding(vertical = Spacing.m)
                    .size(width = 32.dp, height = 4.dp)
                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f), CircleShape),
            )
        },
    ) {
        ProPromptSheetContent(
            price = price,
            previewCounts = previewCounts,
            onCta = onCta,
            onDismiss = onDismiss,
            modifier = Modifier.heightIn(max = maxHeight),
        )
    }
}

/** The sheet's content, scrollable and height-capped by the caller's [modifier] so Today still peeks above. */
@Composable
fun ProPromptSheetContent(
    price: String?,
    previewCounts: List<Int>,
    onCta: () -> Unit,
    onDismiss: (MethodParam) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .testTag(PRO_PROMPT_SHEET_CONTENT_TAG)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Sizes.screenMargin)
            .padding(bottom = Spacing.l),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.pro_prompt_sheet_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
            CloseButton(onClick = { onDismiss(MethodParam.CLOSE) })
        }
        Text(
            text = stringResource(R.string.pro_prompt_one_time),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = stringResource(R.string.pro_prompt_preview_30d),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        MiniBarChart(
            counts = previewCounts,
            contentDescription = stringResource(R.string.cd_pro_prompt_preview),
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp),
        )
        BenefitRow(Icons.Outlined.BarChart, stringResource(R.string.pro_benefit_trends))
        BenefitRow(Icons.Outlined.PictureAsPdf, stringResource(R.string.pro_benefit_pdf))
        BenefitRow(Icons.Outlined.Widgets, stringResource(R.string.pro_benefit_widgets))
        Button(
            onClick = onCta,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Sizes.buttonHeight),
        ) {
            Text(proCtaText(price))
        }
        TextButton(
            onClick = { onDismiss(MethodParam.NOT_NOW) },
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .heightIn(min = Sizes.touchTargetMin),
        ) {
            Text(stringResource(R.string.pro_prompt_not_now))
        }
    }
}

@Composable
internal fun CloseButton(onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(Sizes.touchTargetMin)) {
        Icon(
            imageVector = Icons.Outlined.Close,
            contentDescription = stringResource(R.string.pro_prompt_close),
        )
    }
}

@Composable
private fun BenefitRow(icon: ImageVector, text: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Sizes.listRowMin),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.l),
    ) {
        Box(
            Modifier
                .size(40.dp)
                .background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(24.dp),
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * Renders the automatic sheet for [screen] when the coordinator offers one. Call it from the main
 * screen at its rest point; [signals] carries the keyboard and Undo snackbar state. [onOpenPro]
 * navigates to the Pro screen with the given `auto_<trigger>` value.
 */
@Composable
fun ProPromptSheetHost(
    screen: PromptScreen,
    signals: ScreenSignals,
    onOpenPro: (TriggerParam) -> Unit,
    viewModel: ProPromptViewModel = hiltViewModel(),
) {
    val signalFlow = remember { MutableStateFlow(signals) }
    LaunchedEffect(signals) { signalFlow.value = signals }
    val prompt by remember(screen) { viewModel.promptFor(screen, signalFlow) }.collectAsStateWithLifecycle()
    val price by viewModel.price.collectAsStateWithLifecycle()
    val counts by viewModel.previewCounts.collectAsStateWithLifecycle()
    val open = prompt?.takeIf { it.surface == PromptSurface.SHEET } ?: return
    val openOnCta by rememberUpdatedState(onOpenPro)
    LaunchedEffect(open) { viewModel.onShown(open) }
    ProPromptSheet(
        price = price,
        previewCounts = counts,
        onCta = {
            viewModel.onCta(open)
            openOnCta(open.trigger.autoParam)
        },
        onDismiss = { viewModel.onDismissed(open, it) },
    )
}

private const val SHEET_MAX_HEIGHT_FRACTION = 0.85f
