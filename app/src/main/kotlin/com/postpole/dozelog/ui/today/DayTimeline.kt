package com.postpole.dozelog.ui.today

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.ui.theme.LocalDozelogColors

private val HOUR_LABELS = listOf("00", "06", "12", "18", "24")

/**
 * The compact 00–24 timeline: sleep blocks, feed ticks (2×12 dp) and diaper dots (6 dp), 24 dp tall.
 * It reads as one summary, [description], not as its parts.
 */
@Composable
fun DayTimeline(data: TimelineData, description: String, modifier: Modifier = Modifier) {
    val sleepColor = LocalDozelogColors.current.chartBar
    val feedColor = MaterialTheme.colorScheme.primary
    val diaperColor = MaterialTheme.colorScheme.tertiary
    val track = MaterialTheme.colorScheme.surfaceContainerHigh
    Column(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description }) {
        Canvas(Modifier.fillMaxWidth().height(24.dp)) {
            val centreY = size.height / 2
            val blockHeight = 12.dp.toPx()
            drawRect(track, Offset(0f, centreY - 0.5.dp.toPx()), Size(size.width, 1.dp.toPx()))
            data.sleep.forEach { range ->
                val left = range.start * size.width
                val width = ((range.endInclusive - range.start) * size.width).coerceAtLeast(2.dp.toPx())
                drawRect(sleepColor, Offset(left, centreY - blockHeight / 2), Size(width, blockHeight))
            }
            data.feeds.forEach { at ->
                val x = (at * size.width).coerceIn(1.dp.toPx(), size.width - 1.dp.toPx())
                drawRect(feedColor, Offset(x - 1.dp.toPx(), centreY - 6.dp.toPx()), Size(2.dp.toPx(), 12.dp.toPx()))
            }
            data.diapers.forEach { at ->
                val x = (at * size.width).coerceIn(3.dp.toPx(), size.width - 3.dp.toPx())
                drawCircle(diaperColor, radius = 3.dp.toPx(), center = Offset(x, centreY))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            HOUR_LABELS.forEach {
                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
