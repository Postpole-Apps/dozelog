package com.postpole.dozelog.ads

import android.app.Activity
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.postpole.dozelog.billing.BillingGateway
import com.postpole.dozelog.billing.Entitlements
import com.postpole.dozelog.billing.OwnedPurchase
import com.postpole.dozelog.billing.ProductResult
import com.postpole.dozelog.billing.PurchaseUpdate
import com.postpole.dozelog.data.DAY
import com.postpole.dozelog.data.MutableClock
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.telemetry.GuardedTelemetry
import com.postpole.dozelog.telemetry.RecordingSink
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.CopyOnWriteArrayList

val UTC: ZoneOffset = ZoneOffset.UTC

/** Noon UTC on a fixed day: outside quiet hours, so a test changes exactly one thing. */
val NOON: Instant = LocalDateTime.of(2026, 6, 15, 12, 0).toInstant(UTC)

/** The main screen each trigger lives on (growth follows its save, so it is given its own screen). */
fun hostScreen(trigger: ProTrigger): PromptScreen = when (trigger) {
    ProTrigger.ENTRIES_MILESTONE, ProTrigger.SECOND_BABY_ADDED -> PromptScreen.TODAY
    ProTrigger.TRENDS_WEEK_FULL -> PromptScreen.TRENDS
    ProTrigger.GROWTH_LOGGED -> PromptScreen.GROWTH
}

fun pendingOf(
    trigger: ProTrigger,
    firedAt: Instant = NOON.minus(Duration.ofHours(1)),
    firedInSession: Int = 1,
    screen: PromptScreen = hostScreen(trigger),
) = PendingPrompt(trigger, firedAt, firedInSession, screen)

/** A context in which every rule is satisfied. */
fun openContext(sessionNumber: Int = 5, installDay: Int = 5) =
    PromptContext(sessionNumber = sessionNumber, installDay = installDay)

fun stateWith(vararg pending: PendingPrompt, base: ProPromptState = ProPromptState()) =
    base.copy(pending = pending.toList())

fun proPolicy(zone: ZoneId = UTC) = ProPromptPolicy(Clock.fixed(NOON, zone)) { zone }

/** Evaluates [trigger] on its own screen. */
fun ProPromptPolicy.decide(
    trigger: ProTrigger,
    ctx: PromptContext = openContext(),
    state: ProPromptState = stateWith(pendingOf(trigger)),
    config: ProPromptConfig = ProPromptConfig.DEFAULTS,
    now: Instant = NOON,
): PromptDecision = evaluate(hostScreen(trigger), ctx, state, config, now).decision

/** [RemoteValues] backed by a map, with the defaults for anything not given. */
class MapRemoteValues(
    private val longs: Map<String, Long> = emptyMap(),
    private val bools: Map<String, Boolean> = emptyMap(),
) : RemoteValues {
    override fun bool(key: String) = bools[key] ?: true
    override fun long(key: String) = longs[key] ?: error("No value for $key")
    override fun string(key: String) = "PG"
}

fun remoteValues(
    enabled: Boolean = true,
    minSession: Long = 3,
    threshold: Long = 50,
    growthDays: Long = 14,
) = MapRemoteValues(
    longs = mapOf(
        ProPromptConfigKeys.MIN_SESSION to minSession,
        ProPromptConfigKeys.ENTRIES_THRESHOLD to threshold,
        ProPromptConfigKeys.GROWTH_MIN_DAYS to growthDays,
    ),
    bools = mapOf(ProPromptConfigKeys.ENABLED to enabled),
)

/** Baby-data facts the test moves by hand. */
class FakeFacts : ProPromptFacts {
    val count = MutableStateFlow(0)

    @Volatile var days = 0
    override val entryCount: Flow<Int> = count

    override suspend fun distinctEntryDays(): Int = days
}

/** A [DataStore] held in memory: same contract as the real one, updates are serialised. */
class InMemoryPreferences : DataStore<Preferences> {
    private val state = MutableStateFlow(emptyPreferences())
    private val lock = Mutex()
    override val data: Flow<Preferences> = state

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
        lock.withLock { transform(state.value).also { state.value = it } }
}

/** A billing gateway that answers with a fixed price and records what was launched. */
class TestBillingGateway(var product: ProductResult = ProductResult.Loaded("TEST_PRICE")) : BillingGateway {
    val updatesFlow = MutableSharedFlow<PurchaseUpdate>(extraBufferCapacity = 16)
    override val updates: Flow<PurchaseUpdate> = updatesFlow
    override val disconnects: Flow<Unit> = MutableSharedFlow()
    val launched = CopyOnWriteArrayList<String>()

    override suspend fun connect() = true
    override suspend fun queryProduct(productId: String) = product
    override suspend fun queryPurchases(): List<OwnedPurchase> = emptyList()
    override fun launchPurchase(activity: Activity, productId: String): Boolean {
        launched += productId
        return true
    }

    override suspend fun acknowledge(token: String) = true
}

/**
 * The coordinator wired to fakes on the test scheduler. Time, sessions, counts, timers and
 * entitlements are all moved by hand. Call [start] first: it begins session 1.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ProPromptHarness(private val scope: TestScope) {
    val clock = MutableClock(T0, UTC)

    /** In memory, so the test scheduler alone decides when things happen (no file I/O on real threads). */
    val dataStore: DataStore<Preferences> = InMemoryPreferences()
    val session = SessionTracker(dataStore, clock) { UTC }
    val store = ProPromptStore(dataStore)
    val config = MutableStateFlow(ProPromptConfig.DEFAULTS)
    val entitlements = MutableStateFlow(Entitlements())
    val running = MutableStateFlow(false)
    val facts = FakeFacts()
    val sink = RecordingSink()
    val signals = MutableStateFlow(ScreenSignals())

    /** Debug mode: any param that isn't in the allowlist throws, so a test fails on a bad event. */
    val telemetry = GuardedTelemetry(sink, debug = true)

    fun newCoordinator() = ProPromptCoordinator(
        store = store,
        policy = ProPromptPolicy(clock) { UTC },
        configs = config,
        entitlements = entitlements,
        session = session,
        timers = RunningTimerSource { running },
        facts = facts,
        telemetry = telemetry,
        clock = clock,
        scope = scope.backgroundScope,
    )

    val coordinator = newCoordinator()

    suspend fun start() {
        session.startSession()
        settle()
    }

    /** Sessions 2 and 3 on the next day: cards and sheets are both allowed from here. */
    suspend fun reachEligibility() {
        session.startSession()
        clock.nowMs += DAY
        session.startSession()
        settle()
    }

    suspend fun nextSession() {
        session.startSession()
        settle()
    }

    /**
     * Runs everything due now. `advanceUntilIdle` is not enough here: it ignores tasks that only
     * `backgroundScope` has scheduled, and the coordinator and its collectors live there.
     */
    fun settle() = scope.runCurrent()

    /** Starts collecting the prompt for [screen], as a screen would. */
    fun watch(screen: PromptScreen, from: ProPromptCoordinator = coordinator): StateFlow<ActivePrompt?> {
        val flow = from.promptFor(screen, signals)
        scope.backgroundScope.launch { flow.collect { } }
        settle()
        return flow
    }

    suspend fun state(): ProPromptState = store.state.first()

    fun eventNames(): List<String> = sink.events.map { it.first }
}
