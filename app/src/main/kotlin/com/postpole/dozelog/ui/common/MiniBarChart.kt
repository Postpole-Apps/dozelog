package com.postpole.dozelog.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import com.postpole.dozelog.ui.theme.LocalDozelogColors
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * A small bar chart, one bar per value, oldest on the left. A zero is an empty slot. It is
 * decorative detail, so the caller supplies the one [contentDescription] that describes it.
 */
@Composable
fun MiniBarChart(
    counts: List<Int>,
    contentDescription: String,
    modifier: Modifier = Modifier,
    barColor: Color = LocalDozelogColors.current.chartBar,
) {
    val peak = (counts.maxOrNull() ?: 0).coerceAtLeast(1)
    Canvas(
        modifier.semantics {
            this.contentDescription = contentDescription
            role = Role.Image
        },
    ) {
        if (counts.isEmpty()) return@Canvas
        val slot = size.width / counts.size
        val barWidth = slot * BAR_FILL
        counts.forEachIndexed { index, count ->
            if (count <= 0) return@forEachIndexed
            val height = size.height * count / peak
            drawRoundRect(
                color = barColor,
                topLeft = Offset(index * slot + (slot - barWidth) / 2f, size.height - height),
                size = Size(barWidth, height),
                cornerRadius = CornerRadius(barWidth / 4f),
            )
        }
    }
}

private const val BAR_FILL = 0.6f

/**
 * How many of [starts] fall on each of the last [days] local days ending at [today], oldest first.
 * Starts outside that window are ignored.
 */
fun dailyCounts(starts: List<Instant>, today: LocalDate, zone: ZoneId, days: Int = 30): List<Int> {
    val first = today.minusDays(days - 1L)
    val counts = IntArray(days)
    for (start in starts) {
        val day = start.atZone(zone).toLocalDate()
        if (day.isBefore(first) || day.isAfter(today)) continue
        counts[(day.toEpochDay() - first.toEpochDay()).toInt()]++
    }
    return counts.toList()
}
