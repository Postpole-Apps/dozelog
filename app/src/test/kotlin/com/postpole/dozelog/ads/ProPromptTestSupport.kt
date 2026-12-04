package com.postpole.dozelog.ads

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.postpole.dozelog.billing.Entitlements
import com.postpole.dozelog.data.DAY
import com.postpole.dozelog.data.MutableClock
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.telemetry.GuardedTelemetry
import com.postpole.dozelog.telemetry.RecordingSink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

val PROMPT_ZONE: ZoneOffset = ZoneOffset.UTC

/** 08:00 UTC: a time at which nothing is quiet. */
val PROMPT_NOW: Instant = Instant.ofEpochMilli(T0)

/** A local time in [PROMPT_ZONE] on the same day as [PROMPT_NOW]. */
fun promptAt(hour: Int, minute: Int): Instant =
    LocalDateTime.of(PROMPT_NOW.atZone(PROMPT_ZONE).toLocalDate(), java.time.LocalTime.of(hour, minute)).toInstant(PROMPT_ZONE)

fun promptPolicyAt(now: Instant = PROMPT_NOW) = ProPromptPolicy(Clock.fixed(now, PROMPT_ZONE)) { PROMPT_ZONE }

/** A context in which every rule is satisfied, so a test changes exactly one thing. */
fun openCtx(
    access: AccessLevel = AccessLevel.FREE,
    sessionNumber: Int = 5,
    installDay: Int = 5,
    anyTimerRunning: Boolean = false,
    keyboardOpen: Boolean = false,
    undoSnackbarVisible: Boolean = false,
    interstitialShownThisSession: Boolean = false,
    proPromptShownThisSession: Boolean = false,
    hardGateLockedCardVisible: Boolean = false,
) = PromptContext(
    access, sessionNumber, installDay, anyTimerRunning, keyboardOpen, undoSnackbarVisible,
    interstitialShownThisSession, proPromptShownThisSession, hardGateLockedCardVisible,
)

fun screenOf(trigger: ProTrigger): PromptScreen = when (trigger) {
    ProTrigger.TRENDS_WEEK_FULL -> PromptScreen.TRENDS
    else -> PromptScreen.TODAY
}

fun pendingOf(
    trigger: ProTrigger,
    firedAt: Instant = PROMPT_NOW.minus(Duration.ofHours(1)),
    firedInSession: Int = 1,
    screen: PromptScreen = screenOf(trigger),
) = PendingPrompt(trigger, firedAt, firedInSession, screen)

fun stateOf(vararg pending: PendingPrompt, base: ProPromptState = ProPromptState()) =
    base.copy(pending = pending.toList())

fun ProPromptPolicy.evaluateAt(
    trigger: ProTrigger,
    ctx: PromptContext = openCtx(),
    state: ProPromptState = stateOf(pendingOf(trigger)),
    config: ProPromptConfig = ProPromptConfig.DEFAULTS,
    now: Instant = PROMPT_NOW,
) = evaluate(screenOf(trigger), ctx, state, config, now)

/** Polls until [condition] holds, for at most 10 s. */
suspend fun until(condition: suspend () -> Boolean) {
    withTimeout(10_000) {
        while (!condition()) delay(10)
    }
}

class FakeProPromptConfigSource(initial: ProPromptConfig = ProPromptConfig.DEFAULTS) : ProPromptConfigSource {
    override val config = MutableStateFlow(initial)
    override fun start() = Unit
}

class FakePromptStats : PromptStats {
    @Volatile var entryCount = 0

    @Volatile var days = 0
    override suspend fun activeEntryCount() = entryCount
    override suspend fun daysWithEntries() = days
}

/** Real store, session tracker and coordinator over a temp DataStore, with fakes at the edges. */
class PromptHarness(dir: File) {
    val clock = MutableClock(T0, PROMPT_ZONE)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val dataStore: DataStore<Preferences> =
        PreferenceDataStoreFactory.create(scope = scope) { File(dir, "prompts.preferences_pb") }
    val store = ProPromptStore(dataStore)
    val session = SessionTracker(dataStore, clock) { PROMPT_ZONE }
    val config = FakeProPromptConfigSource()
    val entitlements = MutableStateFlow(Entitlements())
    val timerRunning = MutableStateFlow(false)
    val stats = FakePromptStats()
    val sink = RecordingSink()
    val coordinator = ProPromptCoordinator(
        store = store,
        policy = ProPromptPolicy(clock) { PROMPT_ZONE },
        configSource = config,
        session = session,
        entitlements = entitlements as StateFlow<Entitlements>,
        timers = RunningTimerSource { timerRunning },
        stats = stats,
        telemetry = GuardedTelemetry(sink, debug = true),
        clock = clock,
        scope = scope,
    )

    /** Starts the next session, [afterMs] later. */
    suspend fun newSession(afterMs: Long = 0) {
        clock.nowMs += afterMs
        session.startSession()
    }

    /** Session 3 on install day 2: the earliest at which a sheet may show. */
    suspend fun reachSheetEligibility() {
        newSession()
        newSession(DAY)
        newSession(DAY)
    }

    suspend fun pending() = store.state.first().pending

    fun close() = scope.cancel()
}
