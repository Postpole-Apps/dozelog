package com.postpole.dozelog.ui.today

import com.postpole.dozelog.ads.PromptScreen
import com.postpole.dozelog.ads.PromptTriggers
import com.postpole.dozelog.data.CurrentBabySource
import com.postpole.dozelog.data.DbEnv
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.data.TimerRepository
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.baby
import com.postpole.dozelog.data.logEntry
import com.postpole.dozelog.data.db.DiaperKind
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.telemetry.GuardedTelemetry
import com.postpole.dozelog.telemetry.RecordingSink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

/** Records which save triggers Today called. Thread-safe. */
class FakeTriggers : PromptTriggers {
    val entrySaves = AtomicInteger()
    val growthScreens = CopyOnWriteArrayList<PromptScreen>()

    override suspend fun onEntrySaved() {
        entrySaves.incrementAndGet()
    }

    override suspend fun onGrowthSaved(returnScreen: PromptScreen) {
        growthScreens += returnScreen
    }
}

/**
 * A real [TodayViewModel] over in-memory Room and a fixed clock, with a ticker the test drives and a
 * recording telemetry sink. With [unconfinedMain] the view model's scope runs on the calling thread.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TodayHarness(
    dir: File,
    zone: ZoneId = ZoneOffset.UTC,
    startMs: Long = T0,
    unconfinedMain: Boolean = true,
    var is24Hour: Boolean = true,
) : AutoCloseable {
    val env = DbEnv(dir, startMs)
    val sink = RecordingSink()
    val triggers = FakeTriggers()
    val ticker = MutableStateFlow(Instant.ofEpochMilli(startMs))
    val settings = SettingsRepository(env.settingsStore)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    init {
        if (unconfinedMain) Dispatchers.setMain(Dispatchers.Unconfined)
    }

    val telemetry = GuardedTelemetry(sink, debug = true)
    val savedEvents = SavedEvents()
    val timers = TimerRepository(
        env.entries, env.db.logEntryDao(), env.db.breastSegmentDao(), settings, telemetry, env.clock, zone, Random(11),
    )

    val vm = TodayViewModel(
        currentBaby = CurrentBabySource(env.babies, settings),
        entries = env.entries,
        growth = env.growthRepo,
        timers = timers,
        savedEvents = savedEvents,
        settings = settings,
        telemetry = telemetry,
        triggers = triggers,
        clock = env.clock,
        zone = zone,
        ticker = MinuteTicker { ticker },
        timeFormat = TimeFormatProvider { is24Hour },
        random = Random(7),
    )

    private val unconfined = unconfinedMain

    init {
        scope.launch { vm.state.collect {} }
    }

    /** Moves the injected clock and fires one minute tick at the new time. */
    fun advance(ms: Long) {
        env.clock.nowMs += ms
        ticker.value = Instant.ofEpochMilli(env.clock.nowMs)
    }

    fun addBaby(id: String = "baby-1", name: String = "Test") = runBlocking {
        env.babies.add(baby(id).copy(name = name))
    }

    fun add(entry: LogEntry) = runBlocking { env.entries.insert(entry) }

    fun feed(id: String, minutesAgo: Long, babyId: String = "baby-1") =
        add(logEntry(id, babyId, EntryType.BOTTLE, T0 - minutesAgo * 60_000L, amountMl = 100.0))

    fun diaper(id: String, minutesAgo: Long, babyId: String = "baby-1") =
        add(logEntry(id, babyId, EntryType.DIAPER, T0 - minutesAgo * 60_000L).copy(diaperKind = DiaperKind.WET))

    fun allEntries(babyId: String = "baby-1"): List<LogEntry> = runBlocking {
        env.entries.observeRange(babyId, Instant.ofEpochMilli(0), Instant.ofEpochMilli(T0 * 2)).first().entries
    }

    override fun close() {
        scope.cancel()
        env.close()
        if (unconfined) Dispatchers.resetMain()
    }
}
