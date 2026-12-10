package com.postpole.dozelog.ui.today

import android.app.Activity
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.postpole.dozelog.ads.PromptHarness
import com.postpole.dozelog.billing.BillingGateway
import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.billing.OwnedPurchase
import com.postpole.dozelog.billing.ProductResult
import com.postpole.dozelog.billing.PurchaseUpdate
import com.postpole.dozelog.data.DbEnv
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.baby
import com.postpole.dozelog.domain.units.LengthUnit
import com.postpole.dozelog.domain.units.UnitPrefs
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.domain.units.WeightUnit
import com.postpole.dozelog.telemetry.GuardedTelemetry
import com.postpole.dozelog.telemetry.RecordingSink
import com.postpole.dozelog.ui.pro.ProPromptViewModel
import com.postpole.dozelog.ui.quicklog.CoordinatorQuickLogHooks
import com.postpole.dozelog.ui.quicklog.QuickLogPromptHooks
import com.postpole.dozelog.ui.quicklog.QuickLogSaver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.runBlocking
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

/** A minute ticker the test moves by hand. */
class FakeTicker(start: Instant = Instant.ofEpochMilli(T0)) : MinuteTicker {
    val now = MutableStateFlow(start)
    override val ticks: Flow<Instant> get() = now
}

/** Counts what the coordinator hooks were told, then forwards to [delegate] when there is one. */
class CountingHooks(private val delegate: QuickLogPromptHooks? = null) : QuickLogPromptHooks {
    val entrySaved = AtomicInteger()
    val growthSaved = AtomicInteger()

    override suspend fun onEntrySaved() {
        entrySaved.incrementAndGet()
        delegate?.onEntrySaved()
    }

    override suspend fun onGrowthSaved() {
        growthSaved.incrementAndGet()
        delegate?.onGrowthSaved()
    }
}

private class NoPriceGateway : BillingGateway {
    override val updates: Flow<PurchaseUpdate> = MutableSharedFlow()
    override val disconnects: Flow<Unit> = MutableSharedFlow()
    override suspend fun connect() = true
    override suspend fun queryProduct(productId: String) = ProductResult.Unavailable
    override suspend fun queryPurchases(): List<OwnedPurchase>? = emptyList()
    override fun launchPurchase(activity: Activity, productId: String) = true
    override suspend fun acknowledge(token: String) = true
}

/**
 * In-memory Room, real settings and Pro-prompt stores in a temp folder, a recording telemetry sink and a
 * fixed clock (UTC, 08:00 on a fixed day), wired the way the app wires them.
 */
class TodayTestEnv(dir: File, coordinatorHooks: Boolean = true) : AutoCloseable {
    val prompts = PromptHarness(File(dir, "prompts").also { it.mkdirs() })
    private val dbDir = File(dir, "db").also { it.mkdirs() }
    val db = DbEnv(dbDir)
    val settings = SettingsRepository(db.settingsStore)
    val sink = RecordingSink()
    val hooks = CountingHooks(if (coordinatorHooks) CoordinatorQuickLogHooks(prompts.coordinator) else null)
    val zone: ZoneOffset = ZoneOffset.UTC
    val ticker = FakeTicker()
    val saver = QuickLogSaver(db.entries, db.growthRepo, GuardedTelemetry(sink, debug = true), hooks, db.clock, zone, Random(7))

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val viewModels = CopyOnWriteArrayList<TodayViewModel>()

    fun viewModel() = TodayViewModel(db.babies, db.entries, db.growthRepo, settings, saver, ticker, db.clock, zone)
        .also { viewModels += it }

    fun promptViewModel(): ProPromptViewModel {
        val store = PreferenceDataStoreFactory.create(scope = scope) { File(dbDir, "billing.preferences_pb") }
        val billing = BillingRepository(NoPriceGateway(), store, scope, log = {})
        return ProPromptViewModel(prompts.coordinator, billing, db.entries, db.clock)
    }

    /** One baby "a", and ml / kg / cm so amounts are easy to read. */
    suspend fun seedBaby(id: String = "a") {
        db.babies.add(baby(id))
        settings.setUnits(UnitPrefs(VolumeUnit.ML, WeightUnit.KG, LengthUnit.CM))
    }

    fun savedEvents() = sink.events.filter { it.first == "entry_saved" }

    override fun close() {
        // Stop the view models' coroutines first, so none of them is still reading Dispatchers.Main
        // when a test resets it.
        // (Bounded: with the real main looper blocked by this very call, a join could never finish.)
        viewModels.forEach { it.viewModelScope.coroutineContext.job.cancel() }
        runBlocking { viewModels.forEach { withTimeoutOrNull(1_000) { it.viewModelScope.coroutineContext.job.join() } } }
        db.close()
        prompts.close()
        scope.cancel()
    }
}

/**
 * Waits at most 10 s for [condition], letting the main looper and the composition run between checks
 * (Room and DataStore deliver on their own threads and resume the ViewModel on the main looper).
 */
fun ComposeTestRule.await(condition: () -> Boolean) {
    val deadline = System.currentTimeMillis() + 10_000
    while (!condition()) {
        check(System.currentTimeMillis() < deadline) {
            "Condition still not satisfied after 10 s. On screen:\n" + onRoot(useUnmergedTree = true).printToString()
        }
        waitForIdle()
        Thread.sleep(20)
    }
}

/** Waits at most 10 s for [condition], polling. */
suspend fun <T> Flow<T>.firstMatching(condition: (T) -> Boolean): T = withTimeout(10_000) { first(condition) }
