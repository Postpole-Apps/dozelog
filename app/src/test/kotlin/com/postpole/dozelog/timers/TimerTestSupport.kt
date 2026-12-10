package com.postpole.dozelog.timers

import android.app.NotificationManager
import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.postpole.dozelog.data.DbEnv
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.data.TimerRepository
import com.postpole.dozelog.data.baby
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.domain.timer.RunningTimer
import com.postpole.dozelog.telemetry.GuardedTelemetry
import com.postpole.dozelog.telemetry.RecordingSink
import com.postpole.dozelog.ui.timer.TimerScreenState
import com.postpole.dozelog.ui.timer.TimerViewModel
import com.postpole.dozelog.ui.today.FakeTriggers
import com.postpole.dozelog.ui.today.SavedEvents
import com.postpole.dozelog.ui.today.TimeFormatProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import java.io.File
import java.time.ZoneOffset
import kotlin.random.Random

const val BOUND_MS = 10_000L

/** Real Room, DataStore and repositories over an injected clock, plus a notifier and a view model factory. */
@OptIn(ExperimentalCoroutinesApi::class)
class TimerHarness(dir: File, startMs: Long = com.postpole.dozelog.data.T0) : AutoCloseable {
    val env = DbEnv(dir, startMs)
    val sink = RecordingSink()
    val telemetry = GuardedTelemetry(sink, debug = true)
    val settings = SettingsRepository(env.settingsStore)
    val context: Context = ApplicationProvider.getApplicationContext()
    val timers = newTimers()
    val notifier = TimerNotifier(context, timers, env.babies, env.clock)
    val triggers = FakeTriggers()
    val savedEvents = SavedEvents()
    val permission = NotificationPermissionPolicy(settings, env.clock)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    init {
        Dispatchers.setMain(Dispatchers.Unconfined)
    }

    /** A second repository over the same database: what a fresh process would build. */
    fun newTimers() = TimerRepository(
        env.entries, env.db.logEntryDao(), env.db.breastSegmentDao(), settings, telemetry, env.clock, ZoneOffset.UTC, Random(3),
    )

    fun addBaby(id: String = "baby-1", name: String = "Test") = runBlocking { env.babies.add(baby(id).copy(name = name)) }

    fun advance(ms: Long) {
        env.clock.nowMs += ms
    }

    val now: Long get() = env.clock.nowMs

    fun running(): List<RunningTimer> = runBlocking { timers.runningNow() }

    fun timer(entryId: String): RunningTimer? = runBlocking { timers.get(entryId) }

    fun entry(entryId: String): LogEntry? = runBlocking { env.db.logEntryDao().getById(entryId) }

    fun manager(): NotificationManager = context.getSystemService(NotificationManager::class.java)

    fun viewModel(type: EntryType, babyId: String = "baby-1"): TimerViewModel {
        val vm = TimerViewModel(
            savedState = SavedStateHandle(mapOf(TimerViewModel.BABY_ARG to babyId)),
            timers = timers,
            settings = settings,
            permission = permission,
            triggers = triggers,
            savedEvents = savedEvents,
            telemetry = telemetry,
            clock = env.clock,
            zone = ZoneOffset.UTC,
            timeFormat = TimeFormatProvider { true },
        )
        vm.bind(type)
        scope.launch { vm.state.collect {} }
        return vm
    }

    /** Waits (bounded) until the view model's state satisfies [condition]. */
    fun await(vm: TimerViewModel, condition: (TimerScreenState) -> Boolean): TimerScreenState =
        runBlocking { withTimeout(BOUND_MS) { vm.state.first(condition) } }

    override fun close() {
        scope.cancel()
        env.close()
        Dispatchers.resetMain()
    }
}
