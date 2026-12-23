package com.postpole.dozelog.ui.today

import android.app.Activity
import com.postpole.dozelog.billing.BillingGateway
import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.billing.OwnedPurchase
import com.postpole.dozelog.billing.ProductResult
import com.postpole.dozelog.billing.PurchaseUpdate
import com.postpole.dozelog.data.DbEnv
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.baby
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.logEntry
import com.postpole.dozelog.domain.onboarding.Checklist
import com.postpole.dozelog.telemetry.GuardedTelemetry
import com.postpole.dozelog.telemetry.RecordingSink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class GettingStartedViewModelTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var env: DbEnv
    private lateinit var settings: SettingsRepository
    private lateinit var scope: CoroutineScope
    private val sink = RecordingSink()
    private var widgetPlaced = false

    private object Gateway : BillingGateway {
        override val updates: Flow<PurchaseUpdate> = MutableSharedFlow()
        override val disconnects: Flow<Unit> = MutableSharedFlow()
        override suspend fun connect() = true
        override suspend fun queryProduct(productId: String): ProductResult = ProductResult.Unavailable
        override suspend fun queryPurchases(): List<OwnedPurchase>? = emptyList()
        override fun launchPurchase(activity: Activity, productId: String) = true
        override suspend fun acknowledge(token: String) = true
    }

    @Before fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        env = DbEnv(tmp.newFolder("db"))
        settings = SettingsRepository(env.settingsStore)
    }

    @After fun tearDown() {
        scope.cancel()
        env.close()
        Dispatchers.resetMain()
    }

    private fun viewModel(setupComplete: Boolean = true): GettingStartedViewModel {
        if (setupComplete) runBlocking { settings.completeSetup() }
        val vm = GettingStartedViewModel(
            settings, env.entries, env.timers, BillingRepository(Gateway, env.settingsStore, scope, log = {}),
            { widgetPlaced }, GuardedTelemetry(sink, debug = true), env.clock,
        )
        scope.launch { vm.checklist.collect {} }
        return vm
    }

    private suspend fun GettingStartedViewModel.awaitCard(predicate: (Checklist?) -> Boolean): Checklist? =
        try {
            withTimeout(5_000) { checklist.first(predicate) }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            val dump = "setup=${settings.setupComplete.first()} start=${settings.checklistStartedAt.first()} " +
                "hidden=${settings.checklistHidden.first()} done=${settings.checklistDone.first()} " +
                "running=${env.timers.observeRunning().first()} feed=${env.entries.observeAnyFeed().first()} now=${env.clock.nowMs}"
            throw AssertionError("timeout; nonFatals=${sink.nonFatals.map { it.toString() }} value=${checklist.value} $dump", e)
        }

    private fun addBaby() = runBlocking<Unit> { env.babies.add(baby("baby-1")) }

    @Test fun newUserSeesTheCardWithNothingDone() = runBlocking<Unit> {
        val vm = viewModel()
        assertEquals(0, vm.awaitCard { it != null }!!.doneCount)
        assertEquals(env.clock.nowMs, settings.checklistStartedAt.first { it != null })
    }

    @Test fun noCardBeforeSetup() = runBlocking<Unit> {
        val vm = viewModel(setupComplete = false)
        Thread.sleep(200)
        assertNull(vm.checklist.value)
        assertNull(settings.checklistStartedAt.first())
    }

    @Test fun loggingAFeedTicksTheStep() = runBlocking<Unit> {
        addBaby()
        val vm = viewModel()
        vm.awaitCard { it != null }

        env.entries.insert(logEntry("f1", type = EntryType.BOTTLE))

        val card = vm.awaitCard { it?.doneCount == 1 }!!
        assertTrue(card.steps.first().done)
    }

    @Test fun aDeletedFeedDoesNotTick() = runBlocking<Unit> {
        addBaby()
        env.entries.insert(logEntry("f1", type = EntryType.BOTTLE))
        env.entries.softDelete("f1")
        val vm = viewModel()
        assertEquals(0, vm.awaitCard { it != null }!!.doneCount)
    }

    @Test fun turningOnTheReminderTicksTheStep() = runBlocking<Unit> {
        val vm = viewModel()
        vm.awaitCard { it != null }
        settings.setFeedReminderEnabled(true)
        vm.awaitCard { it?.doneCount == 1 }
    }

    @Test fun upgradeWithExistingDataTicksTheRightStepsAndStartsTheWindowNow() = runBlocking<Unit> {
        addBaby()
        env.entries.insert(logEntry("f1", type = EntryType.BREAST))
        env.entries.insert(logEntry("s1", type = EntryType.SLEEP, startAt = T0 - 1_000))
        val vm = viewModel()
        assertEquals(2, vm.awaitCard { it != null }!!.doneCount)
    }

    @Test fun aRunningTimerHidesTheCardAndItComesBack() = runBlocking<Unit> {
        addBaby()
        val vm = viewModel()
        vm.awaitCard { it != null }

        val running = env.timers.startSleep("baby-1")
        vm.awaitCard { it == null }

        env.timers.stop(running.id)
        vm.awaitCard { it != null }
    }

    @Test fun hideRemovesTheCardForGoodAndSendsOneEventWithTheStepCount() = runBlocking<Unit> {
        settings.setFeedReminderEnabled(true)
        val vm = viewModel()
        vm.awaitCard { it?.doneCount == 1 }

        vm.hide()

        vm.awaitCard { it == null }
        assertTrue(settings.checklistHidden.first())
        val hidden = sink.events.filter { it.first == "onboarding_checklist_hidden" }
        assertEquals(1, hidden.size)
        assertEquals(mapOf<String, Any>("steps_done" to "1"), hidden.single().second)
    }

    @Test fun afterSevenDaysTheCardIsGone() = runBlocking<Unit> {
        val vm = viewModel()
        vm.awaitCard { it != null }
        settings.startChecklistIfNeeded(0) // already started: no effect
        env.clock.nowMs += 8L * 24 * 60 * 60 * 1000

        // The window is evaluated on new data; a fresh view model (a new visit) sees the new day.
        val later = viewModel()
        later.awaitCard { it == null }
    }

    @Test fun aTickedStepStaysTickedWhenTheFeedIsDeleted() = runBlocking<Unit> {
        addBaby()
        env.entries.insert(logEntry("f1", type = EntryType.BOTTLE))
        val vm = viewModel()
        vm.awaitCard { it?.doneCount == 1 }
        withTimeout(5_000) { settings.checklistDone.first { it.contains("FIRST_FEED") } }

        env.entries.softDelete("f1")

        assertEquals(1, vm.awaitCard { it != null }!!.doneCount)
    }
}
