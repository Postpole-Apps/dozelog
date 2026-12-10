package com.postpole.dozelog.domain.timer

import androidx.lifecycle.SavedStateHandle
import com.postpole.dozelog.data.DbEnv
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.baby
import com.postpole.dozelog.telemetry.GuardedTelemetry
import com.postpole.dozelog.telemetry.RecordingSink
import com.postpole.dozelog.ui.timer.TimerSavedBus
import com.postpole.dozelog.ui.timer.TimerViewModel
import com.postpole.dozelog.ui.today.FakeTriggers
import com.postpole.dozelog.ui.today.TimeFormatProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import java.io.File
import java.time.ZoneOffset

/** Polls [condition] until it holds or [timeoutMs] passes. Bounded, so a race fails the test instead of hanging it. */
fun awaitUntil(what: String, timeoutMs: Long = 10_000, condition: () -> Boolean) {
    val deadline = System.nanoTime() + timeoutMs * NANOS_PER_MS
    while (!condition()) {
        if (System.nanoTime() > deadline) throw AssertionError("Timed out waiting for $what")
        Thread.sleep(POLL_MS)
    }
}

private const val NANOS_PER_MS = 1_000_000L
private const val POLL_MS = 10L

/** A real [TimerViewModel] over in-memory Room and an injected clock, with recording telemetry. */
@OptIn(ExperimentalCoroutinesApi::class)
class TimerVmHarness(dir: File, kind: TimerKind, startMs: Long = T0, val babyId: String = "baby-1") : AutoCloseable {
    val env = DbEnv(dir, startMs)
    val sink = RecordingSink()
    val telemetry = GuardedTelemetry(sink, debug = true)
    val timers = env.timerRepo(telemetry)
    val settings = SettingsRepository(env.settingsStore)
    val triggers = FakeTriggers()
    val bus = TimerSavedBus()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    init {
        Dispatchers.setMain(Dispatchers.Unconfined)
        runBlocking { env.babies.add(baby(babyId)) }
    }

    val vm = TimerViewModel(
        savedState = SavedStateHandle(mapOf(TimerViewModel.ARG_BABY_ID to babyId, TimerViewModel.ARG_KIND to kind.name)),
        timers = timers,
        settings = settings,
        triggers = triggers,
        savedBus = bus,
        telemetry = telemetry,
        clock = env.clock,
        zone = ZoneOffset.UTC,
        timeFormat = TimeFormatProvider { true },
    )

    init {
        scope.launch { vm.state.collect {} }
    }

    fun advance(ms: Long) {
        env.clock.nowMs += ms
    }

    fun running(): List<TimerSnapshot> = runBlocking { timers.running(babyId) }

    override fun close() {
        scope.cancel()
        env.close()
        Dispatchers.resetMain()
    }
}
