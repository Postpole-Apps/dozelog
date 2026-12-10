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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.domain.totals.TotalsEngine
import com.postpole.dozelog.ui.theme.LocalDozelogColors
import java.time.LocalDate
import java.time.ZoneId

/** Positions along the day, each 0f (00:00) to 1f (24:00). Sleep blocks are `start..end`. */
data class DayTimelineData(
    val sleeps: List<ClosedFloatingPointRange<Float>> = emptyList(),
    val feeds: List<Float> = emptyList(),
    val diapers: List<Float> = emptyList(),
)

/** Sleep clipped to the day, feed starts and diaper times of [day] in [zone]. Running timers are skipped. */
fun buildTimeline(entries: List<LogEntry>, day: LocalDate, zone: ZoneId): DayTimelineData {
    val range = TotalsEngine.dayRange(day, zone)
    val from = range.start.toEpochMilli()
    val to = range.end.toEpochMilli()
    val length = (to - from).toFloat()

    fun at(ms: Long) = ((ms - from) / length).coerceIn(0f, 1f)
    val done = entries.filter { it.endAt != null && it.startAt < to && (it.endAt!! > from || it.startAt >= from) }
    return DayTimelineData(
        sleeps = done.filter { it.type == EntryType.SLEEP && it.endAt!! > from }
            .map { at(it.startAt)..at(it.endAt!!) },
        feeds = done.filter { it.startAt in from until to && it.type in FEED_TYPES }.map { at(it.startAt) },
        diapers = done.filter { it.startAt in from until to && it.type == EntryType.DIAPER }.map { at(it.startAt) },
    )
}

private val FEED_TYPES = setOf(EntryType.BREAST, EntryType.BOTTLE)
private val HOUR_LABELS = listOf("00", "06", "12", "18", "24")
private val TIMELINE_HEIGHT = 24.dp

/** The 00 to 24 strip under the totals. It has one description for the whole thing. */
@Composable
fun DayTimeline(data: DayTimelineData, description: String, modifier: Modifier = Modifier) {
    val colors = LocalDozelogColors.current
    val sleepColor = colors.chartBar
    val feedColor = MaterialTheme.colorScheme.primary
    val diaperColor = MaterialTheme.colorScheme.tertiary
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
    Column(modifier.clearAndSetSemantics { contentDescription = description }) {
        Canvas(Modifier.fillMaxWidth().height(TIMELINE_HEIGHT)) {
            val width = size.width
            val h = size.height
            drawRoundRect(trackColor, Offset.Zero, size, CornerRadius(4.dp.toPx()))
            data.sleeps.forEach { block ->
                val left = block.start * width
                val blockWidth = ((block.endInclusive - block.start) * width).coerceAtLeast(2.dp.toPx())
                drawRoundRect(sleepColor, Offset(left, 0f), Size(blockWidth, h), CornerRadius(4.dp.toPx()))
            }
            val tickW = 2.dp.toPx()
            val tickH = 12.dp.toPx()
            data.feeds.forEach {
                drawRect(feedColor, Offset((it * width - tickW / 2).coerceIn(0f, width - tickW), (h - tickH) / 2), Size(tickW, tickH))
            }
            val dot = 6.dp.toPx()
            data.diapers.forEach {
                drawCircle(diaperColor, dot / 2, Offset((it * width).coerceIn(dot / 2, width - dot / 2), h - dot / 2 - 1.dp.toPx()))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            HOUR_LABELS.forEach {
                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
