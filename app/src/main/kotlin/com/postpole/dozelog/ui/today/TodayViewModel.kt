package com.postpole.dozelog.ui.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.postpole.dozelog.R
import com.postpole.dozelog.ads.PromptScreen
import com.postpole.dozelog.ads.PromptTriggers
import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.domain.summary.SummaryDay
import com.postpole.dozelog.domain.summary.SummaryFormatter
import com.postpole.dozelog.data.CurrentBabySource
import com.postpole.dozelog.data.EntryRepository
import com.postpole.dozelog.data.GrowthRepository
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.data.TimerRepository
import com.postpole.dozelog.domain.timer.StopStep
import com.postpole.dozelog.domain.timer.TimerEngine
import com.postpole.dozelog.domain.timer.TimerKind
import com.postpole.dozelog.domain.timer.TimerSnapshot
import com.postpole.dozelog.ui.timer.TimerSavedBus
import kotlinx.coroutines.flow.merge
import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.data.db.BottleContent
import com.postpole.dozelog.data.db.DiaperKind
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.GrowthEntry
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.data.id.newId
import com.postpole.dozelog.domain.format.formatClockTime
import com.postpole.dozelog.domain.format.formatDuration
import com.postpole.dozelog.domain.quicklog.StartTime
import com.postpole.dozelog.domain.quicklog.repeatedEntry
import com.postpole.dozelog.domain.totals.DayTotals
import com.postpole.dozelog.domain.totals.TotalsEngine
import com.postpole.dozelog.domain.units.UnitPrefs
import com.postpole.dozelog.telemetry.AllowedEvent
import com.postpole.dozelog.telemetry.Telemetry
import com.postpole.dozelog.ui.quicklog.QuickLogEnv
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import javax.inject.Inject
import kotlin.random.Random

/** Minute-aligned clock ticks. Emits once straight away, then at the top of every minute. Never every second. */
fun interface MinuteTicker {
    fun ticks(): Flow<Instant>

    companion object {
        fun system(clock: Clock): MinuteTicker = MinuteTicker {
            kotlinx.coroutines.flow.flow {
                while (true) {
                    val now = clock.instant()
                    emit(now)
                    kotlinx.coroutines.delay(MINUTE_MS - now.toEpochMilli() % MINUTE_MS)
                }
            }
        }

        private const val MINUTE_MS = 60_000L
    }
}

/** Whether the user's phone shows 24 h clock times. */
fun interface TimeFormatProvider {
    fun is24Hour(): Boolean
}

/** Today's 00–24 timeline as fractions (0..1) of the local day. */
data class TimelineData(
    val sleep: List<ClosedFloatingPointRange<Float>> = emptyList(),
    val feeds: List<Float> = emptyList(),
    val diapers: List<Float> = emptyList(),
)

/** The three "since" chips. A null text means no data yet. */
data class SinceChips(
    val feedText: String? = null,
    /** True while a feed timer runs: the feed chip then shows the previous feed's clock time. */
    val feedPrevious: Boolean = false,
    val diaperText: String? = null,
    val sleepText: String? = null,
    /** True while a sleep timer runs ("Asleep for"), false for "Awake for". */
    val asleep: Boolean = false,
)

data class TodayState(
    val loaded: Boolean = false,
    val baby: Baby? = null,
    val babies: List<Baby> = emptyList(),
    val day: LocalDate? = null,
    val chips: SinceChips = SinceChips(),
    val totals: DayTotals = DayTotals(0, 0L, 0L, 0.0, 0.0, 0L, 0L, 0L, emptyMap()),
    val timeline: TimelineData = TimelineData(),
    /** The timeline is hidden while a feed timer runs. */
    val showTimeline: Boolean = true,
    /** The baby has no entries at all: show the first-run card. */
    val firstRun: Boolean = false,
    val units: UnitPrefs = UnitPrefs(
        com.postpole.dozelog.domain.units.VolumeUnit.ML,
        com.postpole.dozelog.domain.units.WeightUnit.KG,
        com.postpole.dozelog.domain.units.LengthUnit.CM,
    ),
    val lastBottleMl: Double? = null,
    /** Amounts (ml) of this baby's latest bottles, newest first, with repeats. The sheet turns them into chips. */
    val recentBottleMl: List<Double> = emptyList(),
    /** This baby's running or paused timers: one card each. */
    val timers: List<TimerSnapshot> = emptyList(),
)

enum class SavedType(val labelRes: Int) {
    BREAST(R.string.entry_type_breast),
    PUMP(R.string.entry_type_pump),
    SLEEP(R.string.entry_type_sleep),
    DIAPER(R.string.entry_type_diaper),
    BOTTLE(R.string.entry_type_bottle),
    SOLIDS(R.string.entry_type_solids),
    NOTE(R.string.entry_type_note),
    GROWTH(R.string.entry_type_growth),
}

sealed interface TodayEvent {
    /** A row was written. The UI buzzes, shows "<type> saved" with Undo. */
    data class Saved(val id: String, val type: SavedType) : TodayEvent

    data object SaveFailed : TodayEvent

    /** Stopping this timer needs a sheet (end time or pump volume): open its timer screen. */
    data class OpenTimer(val kind: TimerKind, val babyId: String) : TodayEvent

    /** A summary is ready: the screen hands [text] to the share sheet. */
    data class Share(val text: String) : TodayEvent

    /** Nothing is logged in the range: show "Nothing logged yet", no share sheet. */
    data object NothingToShare : TodayEvent

    /** A free user asked for the 7-day summary: show the Pro gate. */
    data object ProRequired : TodayEvent
}

/** Everything the chips, totals and timeline show, from one slice of entries. Pure: no clock of its own. */
fun buildTodayState(
    baby: Baby,
    babies: List<Baby>,
    entries: List<LogEntry>,
    segments: List<com.postpole.dozelog.data.db.BreastSegment>,
    now: Instant,
    zone: ZoneId,
    is24Hour: Boolean,
    entryCount: Int,
    units: UnitPrefs,
    lastBottleMl: Double?,
    locale: java.util.Locale = java.util.Locale.getDefault(),
    timers: List<TimerSnapshot> = emptyList(),
    recentBottleMl: List<Double> = emptyList(),
): TodayState {
    val day = now.atZone(zone).toLocalDate()
    val feedTimerRunning = entries.any { it.type == EntryType.BREAST && it.endAt == null }
    val runningSleep = entries.filter { it.type == EntryType.SLEEP && it.endAt == null }.maxByOrNull { it.startAt }

    val feedText = if (feedTimerRunning) {
        TotalsEngine.previousFeedAt(entries)?.let { formatClockTime(it, zone, is24Hour, locale) }
    } else {
        TotalsEngine.sinceLastFeed(entries, now)?.let(::formatDuration)
    }
    val diaperText = entries.filter { it.type == EntryType.DIAPER }.maxOfOrNull { it.startAt }
        ?.let { formatDuration(since(it, now)) }
    val sleepText = if (runningSleep != null) {
        formatDuration(since(runningSleep.startAt, now))
    } else {
        entries.filter { it.type == EntryType.SLEEP && it.endAt != null }.maxOfOrNull { it.endAt!! }
            ?.let { formatDuration(since(it, now)) }
    }

    return TodayState(
        loaded = true,
        baby = baby,
        babies = babies,
        day = day,
        chips = SinceChips(feedText, feedTimerRunning, diaperText, sleepText, runningSleep != null),
        totals = TotalsEngine.dayTotals(entries, segments, day, zone),
        timeline = buildTimeline(entries, day, zone),
        showTimeline = !feedTimerRunning,
        firstRun = entryCount == 0,
        units = units,
        lastBottleMl = lastBottleMl,
        recentBottleMl = recentBottleMl,
        timers = timers,
    )
}

private fun since(fromMs: Long, now: Instant): Duration =
    Duration.between(Instant.ofEpochMilli(fromMs), now).let { if (it.isNegative) Duration.ZERO else it }

fun buildTimeline(entries: List<LogEntry>, day: LocalDate, zone: ZoneId): TimelineData {
    val range = TotalsEngine.dayRange(day, zone)
    val from = range.start.toEpochMilli()
    val to = range.end.toEpochMilli()
    val length = (to - from).toFloat()

    fun fraction(ms: Long) = ((ms - from) / length).coerceIn(0f, 1f)
    val started = entries.filter { it.endAt != null && it.startAt in from until to }
    return TimelineData(
        sleep = entries
            .filter { it.type == EntryType.SLEEP && it.endAt != null && it.endAt > from && it.startAt < to }
            .map { fraction(it.startAt)..fraction(it.endAt!!) },
        feeds = started.filter { it.type == EntryType.BREAST || it.type == EntryType.BOTTLE }.map { fraction(it.startAt) },
        diapers = started.filter { it.type == EntryType.DIAPER }.map { fraction(it.startAt) },
    )
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TodayViewModel(
    private val currentBaby: CurrentBabySource,
    private val entries: EntryRepository,
    private val growth: GrowthRepository,
    private val timers: TimerRepository,
    private val timerSaved: TimerSavedBus,
    settings: SettingsRepository,
    private val telemetry: Telemetry,
    private val triggers: PromptTriggers,
    private val clock: Clock,
    private val zone: ZoneId,
    ticker: MinuteTicker,
    private val timeFormat: TimeFormatProvider,
    private val random: Random,
    private val isPro: () -> Boolean,
) : ViewModel() {
    @Inject constructor(
        currentBaby: CurrentBabySource,
        entries: EntryRepository,
        growth: GrowthRepository,
        timers: TimerRepository,
        timerSaved: TimerSavedBus,
        settings: SettingsRepository,
        telemetry: Telemetry,
        triggers: PromptTriggers,
        clock: Clock,
        zone: ZoneId,
        ticker: MinuteTicker,
        timeFormat: TimeFormatProvider,
        random: Random,
        billing: BillingRepository,
    ) : this(
        currentBaby, entries, growth, timers, timerSaved, settings, telemetry, triggers, clock, zone, ticker,
        timeFormat, random, { billing.isPro.value },
    )

    private val volumeUnit = settings.volumeUnit

    private val now: StateFlow<Instant> = ticker.ticks().stateIn(viewModelScope, SharingStarted.Eagerly, clock.instant())

    private val unitPrefs: Flow<UnitPrefs> =
        combine(settings.volumeUnit, settings.weightUnit, settings.lengthUnit, ::UnitPrefs)

    val state: StateFlow<TodayState> = currentBaby.selection
        .flatMapLatest { selection ->
            val baby = selection.current
            if (baby == null) flowOf(TodayState(loaded = true, babies = selection.active)) else babyState(baby, selection.active)
        }
        .catch { e ->
            telemetry.recordNonFatal(e)
            emit(TodayState(loaded = true))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), TodayState())

    private fun babyState(baby: Baby, babies: List<Baby>): Flow<TodayState> =
        now.map { it.atZone(zone).toLocalDate() }.distinctUntilChanged().flatMapLatest { day ->
            val from = day.minusDays(HISTORY_DAYS).atStartOfDay(zone).toInstant()
            val to = TotalsEngine.dayRange(day, zone).end
            val inputs = combine(
                entries.observeRange(baby.id, from, to),
                entries.countForBaby(baby.id),
                combine(entries.lastBottleMl(baby.id), entries.recentBottleAmounts(baby.id)) { last, recent -> last to recent },
                unitPrefs,
                timers.observeRunning(baby.id),
            ) { slice, count, bottles, units, running ->
                Inputs(slice.entries, slice.segments, count, bottles.first, bottles.second, units, running)
            }
            combine(inputs, now) { i, at ->
                buildTodayState(
                    baby, babies, i.entries, i.segments, at, zone, timeFormat.is24Hour(), i.count, i.units, i.lastMl,
                    timers = i.timers,
                    recentBottleMl = i.recentMl,
                )
            }
        }

    private class Inputs(
        val entries: List<LogEntry>,
        val segments: List<com.postpole.dozelog.data.db.BreastSegment>,
        val count: Int,
        val lastMl: Double?,
        val recentMl: List<Double>,
        val units: UnitPrefs,
        val timers: List<TimerSnapshot>,
    )

    private val _events = Channel<TodayEvent>(Channel.BUFFERED)

    /** Saves made on Today, plus timers saved on a timer screen (which wait here until Today is back). */
    val events: Flow<TodayEvent> = merge(_events.receiveAsFlow(), timerSaved.events)

    /** Pause or Resume from a timer card. */
    fun toggleTimerPause(id: String) {
        viewModelScope.launch {
            try {
                timers.togglePause(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                telemetry.recordNonFatal(e)
            }
        }
    }

    /**
     * Stop from a timer card: saves right away when nothing needs asking. A pump (volumes) or a forgotten
     * timer (end time) opens its timer screen instead, where the sheet is.
     */
    fun stopTimer(timer: TimerSnapshot) {
        if (TimerEngine.stopStep(timer, clock.millis()) != StopStep.SAVE_NOW) {
            _events.trySend(TodayEvent.OpenTimer(timer.kind, timer.babyId))
            return
        }
        viewModelScope.launch {
            try {
                val saved = timers.stop(timer.id) ?: return@launch
                val type = if (timer.kind == TimerKind.SLEEP) SavedType.SLEEP else SavedType.BREAST
                _events.send(TodayEvent.Saved(saved.id, type))
                triggers.onEntrySaved()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                telemetry.recordNonFatal(e)
                _events.send(TodayEvent.SaveFailed)
            }
        }
    }

    /** Free: today's summary as text. */
    fun shareToday(appName: String, defaultBabyName: String) = share(SHARE_TODAY_DAYS, appName, defaultBabyName)

    /** Pro: one line per day for the last 7 days. A free user gets the Pro gate and nothing is built. */
    fun shareWeek(appName: String, defaultBabyName: String) {
        if (!isPro()) {
            _events.trySend(TodayEvent.ProRequired)
            return
        }
        share(SHARE_WEEK_DAYS, appName, defaultBabyName)
    }

    private fun share(dayCount: Int, appName: String, defaultBabyName: String) {
        val baby = state.value.baby ?: run {
            _events.trySend(TodayEvent.NothingToShare)
            return
        }
        viewModelScope.launch {
            val event = try {
                val today = clock.instant().atZone(zone).toLocalDate()
                val first = today.minusDays(dayCount - 1L)
                val slice = entries.observeRange(
                    baby.id,
                    first.minusDays(1).atStartOfDay(zone).toInstant(),
                    TotalsEngine.dayRange(today, zone).end,
                ).first()
                val days = (0 until dayCount).map { summaryDay(first.plusDays(it.toLong()), slice.entries, slice.segments) }
                val name = baby.name.trim().takeIf { it.isNotEmpty() && it != defaultBabyName }
                val volume = volumeUnit.first()
                val text = if (dayCount == SHARE_TODAY_DAYS) {
                    SummaryFormatter.today(days.last(), name, volume, timeFormat.is24Hour(), zone, appName)
                } else {
                    SummaryFormatter.week(days, name, volume, appName)
                }
                if (text == null) TodayEvent.NothingToShare else TodayEvent.Share(text)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                telemetry.recordNonFatal(e)
                TodayEvent.NothingToShare
            }
            _events.send(event)
        }
    }

    private fun summaryDay(
        day: LocalDate,
        all: List<LogEntry>,
        segments: List<com.postpole.dozelog.data.db.BreastSegment>,
    ): SummaryDay {
        val range = TotalsEngine.dayRange(day, zone)
        val from = range.start.toEpochMilli()
        val to = range.end.toEpochMilli()
        val inDay = all.filter { it.endAt != null && it.startAt in from until to }
        return SummaryDay(
            date = day,
            totals = TotalsEngine.dayTotals(all, segments, day, zone),
            lastFeedAt = TotalsEngine.previousFeedAt(inDay),
            lastDiaperAt = inDay.filter { it.type == EntryType.DIAPER }.maxOfOrNull { it.startAt }?.let(Instant::ofEpochMilli),
        )
    }

    fun today(): LocalDate = clock.instant().atZone(zone).toLocalDate()

    /** The phone's clock format and the current local time and date, for the sheets. */
    fun env(): QuickLogEnv {
        val local = clock.instant().atZone(zone)
        return QuickLogEnv(timeFormat.is24Hour(), local.toLocalTime().withSecond(0).withNano(0), local.toLocalDate())
    }

    fun saveDiaper(kind: DiaperKind, start: StartTime, note: String?) =
        saveEntry(SavedType.DIAPER, EntryType.DIAPER, start, note) { it.copy(diaperKind = kind) }

    fun saveBottle(content: BottleContent, amountMl: Double, start: StartTime, note: String?) =
        saveEntry(SavedType.BOTTLE, EntryType.BOTTLE, start, note) { it.copy(bottleContent = content, amountMl = amountMl) }

    fun saveSolids(food: String, amount: Double?, unit: String?, start: StartTime, note: String?) =
        saveEntry(SavedType.SOLIDS, EntryType.SOLIDS, start, note) {
            it.copy(solidsText = food.trim(), solidsAmount = amount, solidsUnit = unit.takeIf { amount != null })
        }

    fun saveNote(text: String, start: StartTime) =
        saveEntry(SavedType.NOTE, EntryType.NOTE, start, text) { it }

    /**
     * "Log again": one new entry with [source]'s type and details, started now. It goes through the normal
     * save path, so the usual saved event (and its Undo) follows. Only bottle, diaper, solids and note entries
     * repeat; timers and growth do not.
     */
    fun logAgain(source: LogEntry) {
        val type = SavedType.entries.firstOrNull { it.name == source.type.name } ?: return
        val baby = state.value.baby ?: return
        val entry = repeatedEntry(source, baby.id, clock, zone, random) ?: return
        launchSave(type, entry.id, growth = false) { entries.insert(entry) }
    }

    private fun saveEntry(
        type: SavedType,
        entryType: EntryType,
        start: StartTime,
        note: String?,
        fill: (LogEntry) -> LogEntry,
    ) {
        val baby = state.value.baby ?: return
        val nowInstant = clock.instant()
        val startAt = start.resolve(nowInstant, zone)
        val id = newId(clock, random)
        val entry = fill(
            LogEntry(
                id = id, babyId = baby.id, type = entryType, startAt = startAt.toEpochMilli(), endAt = startAt.toEpochMilli(),
                zoneOffsetMin = zone.rules.getOffset(startAt).totalSeconds / SECONDS_PER_MINUTE,
                bottleContent = null, amountMl = null, pumpLeftMl = null, pumpRightMl = null, pumpMode = null,
                diaperKind = null, sleepPlace = null, solidsText = null, solidsAmount = null, solidsUnit = null,
                note = note?.trim()?.takeIf { it.isNotEmpty() },
                createdAt = nowInstant.toEpochMilli(), updatedAt = nowInstant.toEpochMilli(), deviceId = "",
            ),
        )
        launchSave(type, id, growth = false) { entries.insert(entry) }
    }

    /** [date] is the measurement day: today is stamped now, an earlier day at noon local time. */
    fun saveGrowth(date: LocalDate, weightG: Double?, lengthMm: Double?, headMm: Double?, note: String?) {
        val baby = state.value.baby ?: return
        if (weightG == null && lengthMm == null && headMm == null) return
        val nowInstant = clock.instant()
        val measuredAt = if (date >= today()) nowInstant else date.atTime(LocalTime.NOON).atZone(zone).toInstant()
        val id = newId(clock, random)
        val entry = GrowthEntry(
            id = id, babyId = baby.id, measuredAt = measuredAt.toEpochMilli(),
            weightG = weightG, lengthMm = lengthMm, headMm = headMm,
            note = note?.trim()?.takeIf { it.isNotEmpty() },
            createdAt = nowInstant.toEpochMilli(), updatedAt = nowInstant.toEpochMilli(), deviceId = "",
        )
        launchSave(SavedType.GROWTH, id, growth = true) { growth.insert(entry) }
    }

    private fun launchSave(type: SavedType, id: String, growth: Boolean, write: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                write()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                telemetry.recordNonFatal(e)
                _events.send(TodayEvent.SaveFailed)
                return@launch
            }
            telemetry.log(AllowedEvent.ENTRY_SAVED)
            _events.send(TodayEvent.Saved(id, type))
            try {
                if (growth) triggers.onGrowthSaved(PromptScreen.TODAY) else triggers.onEntrySaved()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                telemetry.recordNonFatal(e)
            }
        }
    }

    /** Soft-deletes the row that [saved] made: `deleted = 1` with `updatedAt` bumped. */
    fun undo(saved: TodayEvent.Saved) {
        viewModelScope.launch {
            if (saved.type == SavedType.GROWTH) growth.softDelete(saved.id) else entries.softDelete(saved.id)
        }
    }

    fun selectBaby(id: String) {
        viewModelScope.launch { currentBaby.select(id) }
    }

    private companion object {
        const val HISTORY_DAYS = 7L
        const val SHARE_TODAY_DAYS = 1
        const val SHARE_WEEK_DAYS = 7
        const val SECONDS_PER_MINUTE = 60
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
