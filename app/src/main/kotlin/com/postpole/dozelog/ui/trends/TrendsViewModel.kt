package com.postpole.dozelog.ui.trends

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.postpole.dozelog.ads.ProPromptCoordinator
import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.data.CurrentBabySource
import com.postpole.dozelog.data.EntryRepository
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.data.db.BreastSegment
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.domain.patterns.Patterns
import com.postpole.dozelog.domain.patterns.PatternsEngine
import com.postpole.dozelog.domain.trends.PeriodComparison
import com.postpole.dozelog.domain.trends.PeriodComparisonEngine
import com.postpole.dozelog.domain.totals.TotalsEngine
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.telemetry.AllowedEvent
import com.postpole.dozelog.telemetry.AllowedParam
import com.postpole.dozelog.telemetry.LimitParam
import com.postpole.dozelog.telemetry.Telemetry
import com.postpole.dozelog.ui.today.TimeFormatProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject

/** The ranges Trends can show. Only [D7] is free. */
enum class TrendsRange(val days: Int?) {
    D7(7), D30(30), D90(90), ALL(null);

    val isFree: Boolean get() = this == D7
}

/** Per-day values for one range, oldest day first. All lists have the size of [days]. */
data class TrendsSeries(
    val days: List<LocalDate>,
    val feeds: List<Int>,
    val sleepMs: List<Long>,
    val bottleMl: List<Double>,
    val pumpMl: List<Double>,
    val diapers: List<Int>,
) {
    val dayCount: Int get() = days.size
}

/** What the Patterns card shows. A free user never gets [Ready], so the numbers cannot reach the UI. */
sealed interface PatternsUi {
    /** Fewer than three days of data: "Keep logging", no Pro prompt. */
    data object NotEnough : PatternsUi

    /** Enough data, free user: a one-line teaser and the Pro card. */
    data object Teaser : PatternsUi

    data class Ready(val patterns: Patterns, val is24Hour: Boolean) : PatternsUi
}

/** What the "Compared with the previous period" card shows. A free user never gets [Ready]. */
sealed interface ComparisonUi {
    /** No comparison for this range (All time has no earlier period). */
    data object Hidden : ComparisonUi

    /** Either period has fewer than three days with entries. */
    data object NotEnough : ComparisonUi

    /** Enough data, free user: a one-line teaser and the Pro card. */
    data object Teaser : ComparisonUi

    data class Ready(val comparison: PeriodComparison.Ready, val unit: VolumeUnit) : ComparisonUi
}

data class TrendsState(
    val loaded: Boolean = false,
    val baby: Baby? = null,
    val range: TrendsRange = TrendsRange.D7,
    /** True once there is at least one entry on a day before today. */
    val hasFullDay: Boolean = false,
    val series: TrendsSeries? = null,
    val volumeUnit: VolumeUnit = VolumeUnit.ML,
    val patterns: PatternsUi = PatternsUi.NotEnough,
    val comparison: ComparisonUi = ComparisonUi.Hidden,
)

sealed interface TrendsEvent {
    /** A free user tapped a Pro range: open the Pro prompt, stay on the current range. */
    data object ShowPro : TrendsEvent
}

/** True when any entry starts on a local day before [today]. */
fun hasFullDay(entries: List<LogEntry>, today: LocalDate, zone: ZoneId): Boolean =
    entries.any { Instant.ofEpochMilli(it.startAt).atZone(zone).toLocalDate().isBefore(today) }

/**
 * Day totals for [range], ending on [today] (in [zone]). All time starts on the first day with an
 * entry. Every value comes from [TotalsEngine.dayTotals], so a sleep across midnight is split by
 * local day and a DST day is 23 or 25 hours long.
 */
fun buildTrends(
    entries: List<LogEntry>,
    segments: List<BreastSegment>,
    range: TrendsRange,
    today: LocalDate,
    zone: ZoneId,
): TrendsSeries {
    val first = when (val n = range.days) {
        null -> entries.minOfOrNull { Instant.ofEpochMilli(it.startAt).atZone(zone).toLocalDate() }
            ?.takeIf { it.isBefore(today) } ?: today
        else -> today.minusDays(n - 1L)
    }
    val count = ChronoUnit.DAYS.between(first, today).toInt() + 1
    val days = List(count) { first.plusDays(it.toLong()) }
    val totals = days.map { TotalsEngine.dayTotals(entries, segments, it, zone) }
    return TrendsSeries(
        days = days,
        feeds = totals.map { it.feeds },
        sleepMs = totals.map { it.sleepMs },
        bottleMl = totals.map { it.bottleMl },
        pumpMl = totals.map { it.pumpMl },
        diapers = totals.map { t -> t.diapersByKind.values.sum() },
    )
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TrendsViewModel internal constructor(
    private val currentBaby: CurrentBabySource,
    private val entries: EntryRepository,
    settings: SettingsRepository,
    private val telemetry: Telemetry,
    private val clock: Clock,
    private val zone: ZoneId,
    private val isPro: () -> Boolean,
    private val onHardGate: suspend () -> Unit,
    private val is24Hour: () -> Boolean = { false },
) : ViewModel() {

    @Inject
    constructor(
        currentBaby: CurrentBabySource,
        entries: EntryRepository,
        settings: SettingsRepository,
        billing: BillingRepository,
        coordinator: ProPromptCoordinator,
        telemetry: Telemetry,
        clock: Clock,
        zone: ZoneId,
        timeFormat: TimeFormatProvider,
    ) : this(
        currentBaby, entries, settings, telemetry, clock, zone,
        isPro = { billing.isPro.value },
        onHardGate = { coordinator.onHardGateShown() },
        is24Hour = { timeFormat.is24Hour() },
    )

    private val range = MutableStateFlow(TrendsRange.D7)

    val state: StateFlow<TrendsState> = currentBaby.selection
        .flatMapLatest { selection ->
            val baby = selection.current
            if (baby == null) flowOf(TrendsState(loaded = true)) else babyState(baby, settings.volumeUnit)
        }
        .catch { e ->
            telemetry.recordNonFatal(e)
            emit(TrendsState(loaded = true))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), TrendsState())

    private fun babyState(baby: Baby, volumeUnit: Flow<VolumeUnit>): Flow<TrendsState> =
        combine(
            entries.observeRange(baby.id, Instant.EPOCH, END_OF_TIME),
            range,
            volumeUnit,
        ) { slice, selected, unit ->
            val now = clock.instant()
            val today = now.atZone(zone).toLocalDate()
            TrendsState(
                loaded = true,
                baby = baby,
                range = selected,
                hasFullDay = hasFullDay(slice.entries, today, zone),
                series = buildTrends(slice.entries, slice.segments, selected, today, zone),
                volumeUnit = unit,
                patterns = patternsUi(PatternsEngine.compute(slice.entries, today, now, zone)),
                comparison = comparisonUi(
                    selected.days?.let {
                        PeriodComparisonEngine.compare(slice.entries, slice.segments, it, today, zone, unit)
                    },
                    unit,
                ),
            )
        }

    /** Only a Pro user gets the numbers; a free user gets the teaser once there is something to compare. */
    private fun comparisonUi(comparison: PeriodComparison?, unit: VolumeUnit): ComparisonUi = when (comparison) {
        null -> ComparisonUi.Hidden
        PeriodComparison.NotEnoughDays -> ComparisonUi.NotEnough
        is PeriodComparison.Ready -> if (isPro()) ComparisonUi.Ready(comparison, unit) else ComparisonUi.Teaser
    }

    /** Only a Pro user gets the numbers; a free user gets the teaser, and nothing when there is no pattern yet. */
    private fun patternsUi(patterns: Patterns?): PatternsUi = when {
        patterns == null -> PatternsUi.NotEnough
        isPro() -> PatternsUi.Ready(patterns, is24Hour())
        else -> PatternsUi.Teaser
    }

    private val _events = Channel<TrendsEvent>(Channel.BUFFERED)
    val events: Flow<TrendsEvent> = _events.receiveAsFlow()

    /** A free user stays on 7 days and gets the Pro prompt for the longer ranges. */
    fun selectRange(selected: TrendsRange) {
        if (selected.isFree || isPro()) {
            range.value = selected
            return
        }
        telemetry.log(AllowedEvent.FREE_LIMIT_HIT, mapOf(AllowedParam.LIMIT to LimitParam.TRENDS_RANGE))
        viewModelScope.launch {
            onHardGate()
            _events.send(TrendsEvent.ShowPro)
        }
    }

    /** A free user tapped the Patterns teaser: same Pro prompt flow as a locked range. */
    fun onPatternTeaserTap() {
        viewModelScope.launch {
            onHardGate()
            _events.send(TrendsEvent.ShowPro)
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L

        /** Far enough ahead that every entry a phone can hold starts before it (year 2100). */
        val END_OF_TIME: Instant = Instant.ofEpochSecond(4_102_444_800L)
    }
}
