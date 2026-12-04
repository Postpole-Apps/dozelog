package com.postpole.dozelog.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.ui.theme.LocalDozelogColors

/**
 * A small bar chart, one bar per value, oldest first. A value of 0 draws no bar, so days without
 * data stay empty. [description] is the accessibility label for the whole chart.
 */
@Composable
fun MiniBarChart(
    values: List<Int>,
    description: String,
    modifier: Modifier = Modifier,
    height: Dp = 120.dp,
    barColor: Color = LocalDozelogColors.current.chartBar,
) {
    Canvas(
        modifier
            .fillMaxWidth()
            .height(height)
            .semantics { contentDescription = description },
    ) {
        if (values.isEmpty()) return@Canvas
        val max = values.max().coerceAtLeast(1)
        val slot = size.width / values.size
        val barWidth = slot * BAR_FRACTION
        val radius = CornerRadius(barWidth / 4f, barWidth / 4f)
        values.forEachIndexed { index, value ->
            if (value <= 0) return@forEachIndexed
            val barHeight = size.height * value / max
            drawRoundRect(
                color = barColor,
                topLeft = Offset(index * slot + (slot - barWidth) / 2f, size.height - barHeight),
                size = Size(barWidth, barHeight),
                cornerRadius = radius,
            )
        }
    }
}

private const val BAR_FRACTION = 0.7f
