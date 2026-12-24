package com.postpole.dozelog.ui.trends

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.postpole.dozelog.R
import com.postpole.dozelog.domain.format.formatDuration
import com.postpole.dozelog.domain.format.formatMinuteOfDay
import com.postpole.dozelog.domain.trends.ComparisonMetric
import com.postpole.dozelog.domain.trends.ComparisonRow
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.domain.units.formatVolume
import com.postpole.dozelog.ui.common.EmptyState
import com.postpole.dozelog.ui.common.MiniBarChart
import com.postpole.dozelog.ui.quicklog.EmptyStateLogSheet
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing
import java.text.NumberFormat
import java.time.Duration
import kotlin.math.abs
import kotlin.math.roundToInt

/** Trends: per-day charts for the current baby. [onOpenPro] opens the Pro screen for a locked range. */
@Composable
fun TrendsScreen(
    contentPadding: PaddingValues = PaddingValues(),
    onOpenPro: () -> Unit = {},
    viewModel: TrendsViewModel = hiltViewModel(),
) {
    val state = viewModel.state.collectAsStateWithLifecycle().value
    LaunchedEffect(viewModel) {
        viewModel.events.collect { if (it == TrendsEvent.ShowPro) onOpenPro() }
    }
    var logging by rememberSaveable { mutableStateOf(false) }
    TrendsContent(state, viewModel::selectRange, contentPadding, viewModel::onPatternTeaserTap, onLogFirst = { logging = true })
    if (logging) EmptyStateLogSheet(onDismiss = { logging = false })
}

@Composable
fun TrendsContent(
    state: TrendsState,
    onSelectRange: (TrendsRange) -> Unit,
    contentPadding: PaddingValues,
    onPatternTeaserTap: () -> Unit = {},
    onLogFirst: () -> Unit = {},
) {
    val series = state.series
    if (!state.loaded) return
    if (series == null || !state.hasFullDay) {
        EmptyState(
            icon = Icons.Outlined.BarChart,
            title = stringResource(R.string.trends_empty_title),
            body = stringResource(R.string.trends_empty_body),
            contentPadding = contentPadding,
            actionLabel = stringResource(R.string.empty_action_log_diaper),
            onAction = onLogFirst,
        )
        return
    }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding)
            .padding(horizontal = Sizes.screenMargin, vertical = Spacing.m),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        RangeSelector(state.range, onSelectRange)
        val range = rangeLabel(state.range)
        val days = series.dayCount
        val number = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }

        TrendChart(
            title = stringResource(R.string.trends_chart_feeds),
            range = range,
            values = series.feeds,
            average = number.format(series.feeds.sum().toDouble() / days),
        )
        TrendChart(
            title = stringResource(R.string.trends_chart_sleep),
            range = range,
            values = series.sleepMs.map { (it / MS_PER_MINUTE).toInt() },
            average = formatDuration(Duration.ofMillis(series.sleepMs.sum() / days)),
        )
        TrendChart(
            title = stringResource(R.string.trends_chart_bottle),
            range = range,
            values = series.bottleMl.map { it.roundToInt() },
            average = formatVolume(series.bottleMl.sum() / days, state.volumeUnit),
        )
        TrendChart(
            title = stringResource(R.string.trends_chart_pump),
            range = range,
            values = series.pumpMl.map { it.roundToInt() },
            average = formatVolume(series.pumpMl.sum() / days, state.volumeUnit),
        )
        TrendChart(
            title = stringResource(R.string.trends_chart_diapers),
            range = range,
            values = series.diapers,
            average = number.format(series.diapers.sum().toDouble() / days),
        )
        ComparisonCard(state.comparison, state.range, onPatternTeaserTap)
        PatternsCard(state.patterns, onPatternTeaserTap)
    }
}

@Composable
private fun ComparisonCard(comparison: ComparisonUi, range: TrendsRange, onTeaserTap: () -> Unit) {
    val days = range.days
    if (comparison == ComparisonUi.Hidden || days == null) return
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(Sizes.cardPadding),
        verticalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        Text(
            stringResource(R.string.compare_title, days),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        val body = MaterialTheme.typography.bodyMedium
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        when (comparison) {
            ComparisonUi.Hidden -> Unit
            ComparisonUi.NotEnough -> Text(stringResource(R.string.compare_not_enough), style = body, color = muted)
            ComparisonUi.Teaser -> {
                Text(stringResource(R.string.compare_teaser), style = body, color = muted)
                Button(onClick = onTeaserTap, modifier = Modifier.heightIn(min = Sizes.touchTargetMin)) {
                    Text(stringResource(R.string.upgrade_to_pro))
                }
            }
            is ComparisonUi.Ready -> comparison.comparison.rows.forEach { ComparisonRowItem(it, comparison.unit) }
        }
    }
}

/** One metric as one TalkBack group: the label, the change and both averages are read together. */
@Composable
private fun ComparisonRowItem(row: ComparisonRow, unit: VolumeUnit) {
    val number = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }
    fun amount(value: Double): String = when (row.metric) {
        ComparisonMetric.FEEDS, ComparisonMetric.DIAPERS -> number.format(value)
        ComparisonMetric.MILK -> formatVolume(unit.toMl(value), unit)
        ComparisonMetric.SLEEP -> formatDuration(Duration.ofMinutes(value.roundToInt().toLong()))
    }
    val label = stringResource(
        when (row.metric) {
            ComparisonMetric.FEEDS -> R.string.compare_label_feeds
            ComparisonMetric.MILK -> R.string.compare_label_milk
            ComparisonMetric.SLEEP -> R.string.compare_label_sleep
            ComparisonMetric.DIAPERS -> R.string.compare_label_diapers
        },
    )
    val change = if (row.isNoChange) {
        stringResource(R.string.compare_no_change)
    } else {
        // Sleep is compared in minutes, milk in the display unit; the sign is added by hand so it is a real minus.
        val signed = (if (row.delta < 0) "−" else "+") + amount(abs(row.delta))
        val quantity = if (abs(row.delta) == 1.0) 1 else 2
        when (row.metric) {
            ComparisonMetric.FEEDS -> pluralStringResource(R.plurals.compare_delta_feeds, quantity, signed)
            ComparisonMetric.MILK -> stringResource(R.string.compare_delta_milk, signed)
            ComparisonMetric.SLEEP -> stringResource(R.string.compare_delta_sleep, signed)
            ComparisonMetric.DIAPERS -> pluralStringResource(R.plurals.compare_delta_diapers, quantity, signed)
        }
    }
    val averages = stringResource(R.string.compare_averages, amount(row.current), amount(row.previous))
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
        Text(change, style = MaterialTheme.typography.bodyMedium)
        Text(averages, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PatternsCard(patterns: PatternsUi, onTeaserTap: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(Sizes.cardPadding),
        verticalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        Text(
            stringResource(R.string.patterns_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        val body = MaterialTheme.typography.bodyMedium
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        when (patterns) {
            PatternsUi.NotEnough -> Text(stringResource(R.string.patterns_empty), style = body, color = muted)
            PatternsUi.Teaser -> {
                Text(stringResource(R.string.patterns_teaser), style = body, color = muted)
                Button(onClick = onTeaserTap, modifier = Modifier.heightIn(min = Sizes.touchTargetMin)) {
                    Text(stringResource(R.string.upgrade_to_pro))
                }
            }
            is PatternsUi.Ready -> {
                val p = patterns.patterns
                // A value is shown only when it is a real, positive length of time.
                p.avgLongestSleepMs?.takeIf { it > 0 }?.let {
                    Text(stringResource(R.string.patterns_longest_sleep, formatDuration(Duration.ofMillis(it))), style = body)
                }
                p.avgFeedIntervalMs?.takeIf { it > 0 }?.let {
                    Text(stringResource(R.string.patterns_feed_interval, formatDuration(Duration.ofMillis(it))), style = body)
                }
                p.typicalFirstFeedMinute?.let {
                    Text(stringResource(R.string.patterns_first_feed, formatMinuteOfDay(it, patterns.is24Hour)), style = body)
                }
                p.typicalBedtimeMinute?.let {
                    Text(stringResource(R.string.patterns_bedtime, formatMinuteOfDay(it, patterns.is24Hour)), style = body)
                }
                Text(stringResource(R.string.patterns_basis), style = MaterialTheme.typography.labelMedium, color = muted)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RangeSelector(selected: TrendsRange, onSelect: (TrendsRange) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
        TrendsRange.entries.forEach { range ->
            FilterChip(
                selected = range == selected,
                onClick = { onSelect(range) },
                label = { Text(rangeLabel(range)) },
            )
        }
    }
}

@Composable
private fun rangeLabel(range: TrendsRange): String = stringResource(
    when (range) {
        TrendsRange.D7 -> R.string.trends_range_7d
        TrendsRange.D30 -> R.string.trends_range_30d
        TrendsRange.D90 -> R.string.trends_range_90d
        TrendsRange.ALL -> R.string.trends_range_all
    },
)

@Composable
private fun TrendChart(title: String, range: String, values: List<Int>, average: String) {
    val summary = stringResource(R.string.trends_average, average)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(Sizes.cardPadding),
        verticalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
        MiniBarChart(
            values = values,
            description = stringResource(R.string.cd_trends_chart, title, range) + ". " + summary,
        )
        Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private const val MS_PER_MINUTE = 60_000L
