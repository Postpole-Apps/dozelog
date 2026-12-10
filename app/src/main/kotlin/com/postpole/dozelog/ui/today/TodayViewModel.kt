package com.postpole.dozelog.ui.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.postpole.dozelog.data.BabyRepository
import com.postpole.dozelog.data.EntryRepository
import com.postpole.dozelog.data.GrowthRepository
import com.postpole.dozelog.data.LogSlice
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.domain.totals.DayTotals
import com.postpole.dozelog.domain.totals.TotalsEngine
import com.postpole.dozelog.domain.units.UnitPrefs
import com.postpole.dozelog.ui.quicklog.QuickLogRequest
import com.postpole.dozelog.ui.quicklog.QuickLogSaver
import com.postpole.dozelog.ui.quicklog.SavedRow
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

/** Everything the Today screen shows for the current baby. Durations are raw; the screen formats them. */
data class TodayUiState(
    val loading: Boolean = true,
    val babies: List<Baby> = emptyList(),
    val baby: Baby? = null,
    val now: Instant = Instant.EPOCH,
    val today: LocalDate = LocalDate.ofEpochDay(0),
    /** Since the last completed feed started; null without one. */
    val sinceFeed: Duration? = null,
    /** Start of the last completed feed, shown as a clock time while a feed timer runs. */
    val previousFeedAt: Instant? = null,
    val feedTimerRunning: Boolean = false,
    val lastDiaperAgo: Duration? = null,
    /** Since the last sleep ended; null without one. */
    val awakeFor: Duration? = null,
    val sleepTimerRunning: Boolean = false,
    val asleepFor: Duration? = null,
    val totals: DayTotals = EMPTY_TOTALS,
    val timeline: DayTimelineData = DayTimelineData(),
    val units: UnitPrefs = UnitPrefs.forLocale(java.util.Locale.ROOT),
    val lastBottleMl: Double? = null,
    /** The baby has no entries and no growth rows at all. */
    val firstRun: Boolean = false,
) {
    val diapers: Int get() = totals.diapersByKind.values.sum()

    companion object {
        val EMPTY_TOTALS = DayTotals(0, 0, 0, 0.0, 0.0, 0, 0, 0, emptyMap())
    }
}

private data class Selection(val babies: List<Baby>, val current: Baby?)

private data class Recent(
    val feed: LogEntry?,
    val running: List<LogEntry>,
    val diaper: LogEntry?,
    val sleep: LogEntry?,
)

private data class Extras(val entryCount: Int, val growthCount: Int, val lastBottleMl: Double?, val units: UnitPrefs)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TodayViewModel @Inject constructor(
    babies: BabyRepository,
    private val entries: EntryRepository,
    private val growth: GrowthRepository,
    private val settings: SettingsRepository,
    private val saver: QuickLogSaver,
    ticker: MinuteTicker,
    private val clock: Clock,
    private val zone: ZoneId,
) : ViewModel() {
    /** The minute ticker, seeded with the clock so the first state doesn't wait up to a minute. */
    private val now: StateFlow<Instant> = ticker.ticks.stateIn(viewModelScope, SharingStarted.Eagerly, clock.instant())

    /** The saved baby, or the first active one when it is archived, deleted or not set. */
    private val selection: Flow<Selection> = combine(babies.observeActive(), settings.currentBabyId) { list, id ->
        Selection(list, list.firstOrNull { it.id == id } ?: list.firstOrNull())
    }

    private val units: Flow<UnitPrefs> = combine(settings.volumeUnit, settings.weightUnit, settings.lengthUnit, ::UnitPrefs)

    val state: StateFlow<TodayUiState> = selection
        .distinctUntilChanged()
        .flatMapLatest { sel -> sel.current?.let { dataFor(sel, it) } ?: emptyFor(sel) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), TodayUiState())

    private fun emptyFor(sel: Selection): Flow<TodayUiState> = combine(now, units) { instant, prefs ->
        TodayUiState(loading = false, babies = sel.babies, now = instant, today = dayOf(instant), units = prefs)
    }

    private fun dayOf(instant: Instant): LocalDate = instant.atZone(zone).toLocalDate()

    private fun dataFor(sel: Selection, baby: Baby): Flow<TodayUiState> {
        val id = baby.id
        val slice = now.map(::dayOf).distinctUntilChanged().flatMapLatest { entries.observeDay(id, it, zone) }
        val recent = combine(
            entries.latestFeed(id),
            entries.running(id),
            entries.latestDiaper(id),
            entries.latestSleep(id),
            ::Recent,
        )
        val extras = combine(
            entries.countForBaby(id),
            growth.observe(id),
            entries.latestBottle(id),
            units,
        ) { count, growthRows, bottle, prefs -> Extras(count, growthRows.size, bottle?.amountMl, prefs) }
        return combine(slice, recent, extras, now) { s, r, e, instant -> build(sel, baby, s, r, e, instant) }
    }

    private fun build(sel: Selection, baby: Baby, slice: LogSlice, recent: Recent, extras: Extras, now: Instant): TodayUiState {
        val day = dayOf(now)
        val lastFeeds = listOfNotNull(recent.feed)
        val sleeping = recent.running.firstOrNull { it.type == EntryType.SLEEP }
        return TodayUiState(
            loading = false,
            babies = sel.babies,
            baby = baby,
            now = now,
            today = day,
            sinceFeed = TotalsEngine.sinceLastFeed(lastFeeds, now),
            previousFeedAt = TotalsEngine.previousFeedAt(lastFeeds),
            feedTimerRunning = recent.running.any { it.type == EntryType.BREAST || it.type == EntryType.BOTTLE },
            lastDiaperAgo = recent.diaper?.let { since(it.startAt, now) },
            awakeFor = recent.sleep?.endAt?.let { since(it, now) },
            sleepTimerRunning = sleeping != null,
            asleepFor = sleeping?.let { since(it.startAt, now) },
            totals = TotalsEngine.dayTotals(slice.entries, slice.segments, day, zone),
            timeline = buildTimeline(slice.entries, day, zone),
            units = extras.units,
            lastBottleMl = extras.lastBottleMl,
            firstRun = extras.entryCount == 0 && extras.growthCount == 0,
        )
    }

    private fun since(ms: Long, now: Instant): Duration =
        Duration.between(Instant.ofEpochMilli(ms), now).let { if (it.isNegative) Duration.ZERO else it }

    fun now(): Instant = clock.instant()

    val zoneId: ZoneId get() = zone

    fun selectBaby(id: String) {
        viewModelScope.launch { settings.setCurrentBabyId(id) }
    }

    /**
     * Saves [request] for the current baby, then runs [onSaved] on the main thread. Everything a save
     * triggers (entry_saved, the Pro prompt hook) has run by then.
     */
    fun save(request: QuickLogRequest, onSaved: (SavedRow) -> Unit) {
        viewModelScope.launch {
            val babyId = selection.first().current?.id ?: return@launch
            onSaved(saver.save(babyId, request))
        }
    }

    fun undo(row: SavedRow) {
        viewModelScope.launch { saver.undo(row) }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
