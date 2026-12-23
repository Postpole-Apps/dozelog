package com.postpole.dozelog.ui.pro

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MoreHoriz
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.R
import com.postpole.dozelog.ads.DismissMethod
import com.postpole.dozelog.ui.common.MiniBarChart
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing

const val PRO_SHEET_CONTENT_TAG = "pro_prompt_sheet_content"

/** Price text for the Pro buttons. Never a hardcoded price: with no price loaded the button just says Get Pro. */
@Composable
fun proCtaText(price: String?): String =
    if (price != null) stringResource(R.string.pro_cta_price, price) else stringResource(R.string.pro_cta_no_price)

/**
 * The automatic Pro sheet: a dismissible modal bottom sheet, never full screen. A swipe down, a
 * scrim tap or back all report [DismissMethod.SWIPE].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProPromptSheet(
    price: String?,
    dailyFeedCounts: List<Int>,
    onCta: () -> Unit,
    onDismiss: (DismissMethod) -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = { onDismiss(DismissMethod.SWIPE) },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        scrimColor = Color.Black.copy(alpha = 0.32f),
        dragHandle = {
            Box(
                Modifier
                    .padding(vertical = Spacing.m)
                    .size(width = 32.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)),
            )
        },
    ) {
        ProPromptSheetContent(price, dailyFeedCounts, onCta, onDismiss)
    }
}

/** The sheet body, split out so tests and previews can render it without the modal window. */
@Composable
fun ProPromptSheetContent(
    price: String?,
    dailyFeedCounts: List<Int>,
    onCta: () -> Unit,
    onDismiss: (DismissMethod) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Capped at 85% of the window so the screen behind always peeks above.
    val maxHeight = (LocalConfiguration.current.screenHeightDp * SHEET_MAX_HEIGHT_FRACTION).dp
    Column(
        modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .testTag(PRO_SHEET_CONTENT_TAG)
            .verticalScroll(rememberScrollState())
            .padding(start = Spacing.xl, end = Spacing.xl, bottom = Spacing.xl),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.pro_prompt_sheet_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { onDismiss(DismissMethod.CLOSE) }, modifier = Modifier.size(Sizes.touchTargetMin)) {
                Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.pro_prompt_close))
            }
        }
        Text(
            stringResource(R.string.pro_prompt_one_time),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = Spacing.xs),
        )
        Text(
            stringResource(R.string.pro_prompt_preview_30d),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = Spacing.l, bottom = Spacing.s),
        )
        MiniBarChart(
            values = dailyFeedCounts,
            description = stringResource(R.string.cd_pro_prompt_preview),
        )
        Column(Modifier.padding(top = Spacing.l), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            BenefitRow(Icons.Outlined.BarChart, R.string.pro_benefit_trends)
            BenefitRow(Icons.Outlined.PictureAsPdf, R.string.pro_benefit_pdf)
            BenefitRow(Icons.Outlined.Widgets, R.string.pro_benefit_widgets)
            BenefitRow(Icons.Outlined.MoreHoriz, R.string.pro_benefit_more)
        }
        Button(
            onClick = onCta,
            modifier = Modifier.padding(top = Spacing.l).fillMaxWidth().heightIn(min = Sizes.buttonHeight),
        ) {
            Text(proCtaText(price))
        }
        TextButton(
            onClick = { onDismiss(DismissMethod.NOT_NOW) },
            modifier = Modifier.fillMaxWidth().heightIn(min = Sizes.touchTargetMin),
        ) {
            Text(stringResource(R.string.pro_prompt_not_now))
        }
    }
}

@Composable
private fun BenefitRow(icon: ImageVector, text: Int) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = Sizes.listRowMin),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
        }
        Spacer(Modifier.size(Spacing.l))
        Text(stringResource(text), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
    }
}

private const val SHEET_MAX_HEIGHT_FRACTION = 0.85f
