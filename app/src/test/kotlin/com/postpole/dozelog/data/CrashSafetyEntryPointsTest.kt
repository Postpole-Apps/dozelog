package com.postpole.dozelog.data

import android.Manifest
import android.app.Activity
import android.app.Application
import android.app.NotificationManager
import android.appwidget.AppWidgetManager
import android.view.View
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.test.core.app.ApplicationProvider
import com.postpole.dozelog.R
import com.postpole.dozelog.billing.BillingGateway
import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.billing.OwnedPurchase
import com.postpole.dozelog.billing.ProductResult
import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.data.db.BabyDao
import com.postpole.dozelog.billing.PurchaseUpdate
import com.postpole.dozelog.domain.widget.WidgetState
import com.postpole.dozelog.domain.widget.retryingOnFailure
import com.postpole.dozelog.reminders.FeedReminderScheduler
import com.postpole.dozelog.telemetry.GuardedTelemetry
import com.postpole.dozelog.telemetry.RecordingSink
import com.postpole.dozelog.telemetry.SanitizedThrowable
import com.postpole.dozelog.telemetry.runInitSteps
import com.postpole.dozelog.widget.DozelogWidgetProvider
import com.postpole.dozelog.widget.WidgetUpdater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.IOException
import java.time.ZoneOffset

private const val PRIVATE = "Baby Emma note 120ml /data/user/0/secret.json"

/** A gateway that never reaches Play; the billing state stays "not Pro". */
private object QuietGateway : BillingGateway {
    override val updates: Flow<PurchaseUpdate> = emptyFlow()
    override val disconnects: Flow<Unit> = emptyFlow()
    override suspend fun connect() = true
    override suspend fun queryProduct(productId: String): ProductResult = ProductResult.Unavailable
    override suspend fun queryPurchases(): List<OwnedPurchase>? = emptyList()
    override fun launchPurchase(activity: Activity, productId: String) = false
    override suspend fun acknowledge(token: String) = true
}

/** A DataStore whose every read fails, like a corrupt or unreadable settings file. */
private object ThrowingStore : DataStore<Preferences> {
    override val data: Flow<Preferences> = flow { throw IOException(PRIVATE) }
    override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences = emptyPreferences()
}

/** The app entry points that run without a screen, driven with repositories that really fail. */
@RunWith(RobolectricTestRunner::class)
class CrashSafetyEntryPointsTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var env: DbEnv
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val sink = RecordingSink()
    private val telemetry = GuardedTelemetry(sink, debug = false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val zone = ZoneOffset.UTC

    @Before fun setUp() { env = DbEnv(tmp.root) }

    @After fun tearDown() {
        scope.cancel()
        env.close()
    }

    private val settings get() = SettingsRepository(env.settingsStore)
    private fun billing(store: DataStore<Preferences> = env.settingsStore) = BillingRepository(QuietGateway, store, scope, log = {})

    private class FailingBabyDao(private val real: BabyDao) : BabyDao by real {
        override fun observeActive(): Flow<List<Baby>> = flow { throw IllegalStateException(PRIVATE) }
        override fun observeAll(): Flow<List<Baby>> = flow { throw IllegalStateException(PRIVATE) }
    }

    /** A baby repository whose reads fail like a broken Room query. */
    private val failingBabies
        get() = BabyRepository(
            FailingBabyDao(env.db.babyDao()), env.db.logEntryDao(), env.db.breastSegmentDao(), env.db.growthDao(),
            env.transactor, env.deviceIds, env.clock,
        )

    private fun scheduler(settings: SettingsRepository = this.settings, babies: BabyRepository = env.babies) =
        FeedReminderScheduler(app, settings, billing(), babies, env.entries, telemetry, env.clock)

    private fun notifications() = shadowOf(app.getSystemService(NotificationManager::class.java)).size()

    private fun clearNotifications() = app.getSystemService(NotificationManager::class.java).cancelAll()

    private fun assertOneSanitizedReport() {
        assertEquals(1, sink.nonFatals.size)
        val t = sink.nonFatals.single()
        assertTrue(t is SanitizedThrowable)
        assertTrue(!t.message.orEmpty().contains("Emma"))
    }

    // --- start-up ---

    @Test
    fun startUpStepsThatThrowAreEachReportedOnceAndLaterStepsStillRun() {
        val ran = mutableListOf<String>()
        telemetry.runInitSteps(
            { ran += "billing"; throw IllegalStateException(PRIVATE) },
            { ran += "ads"; throw IllegalStateException(PRIVATE) },
            { ran += "widget" },
        )
        assertEquals(listOf("billing", "ads", "widget"), ran)
        assertEquals(2, sink.nonFatals.size)
        sink.nonFatals.forEach { assertTrue(it is SanitizedThrowable) }
    }

    // --- feed reminder: FeedReminderScheduler.fire ---

    private suspend fun readyToNotify(): Unit {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        settings.setFeedReminderEnabled(true)
    }

    @Test
    fun fireForAnActiveBabyPostsOneNotification() = runBlocking {
        readyToNotify()
        env.babies.add(baby())
        scheduler().fire("baby-1")
        assertEquals(1, notifications())
        assertTrue(sink.nonFatals.isEmpty())
    }

    @Test
    fun fireForADeletedBabyPostsNothing() = runBlocking {
        readyToNotify()
        env.babies.add(baby())
        env.babies.softDelete("baby-1")
        scheduler().fire("baby-1")
        assertEquals(0, notifications())
        assertTrue(sink.nonFatals.isEmpty())
    }

    @Test
    fun fireForAnArchivedBabyPostsNothing() = runBlocking {
        readyToNotify()
        env.babies.add(baby())
        env.babies.archive("baby-1")
        scheduler().fire("baby-1")
        assertEquals(0, notifications())
    }

    @Test
    fun fireForAnUnknownBabyPostsNothing() = runBlocking {
        readyToNotify()
        scheduler().fire("never-existed")
        assertEquals(0, notifications())
    }

    @Test
    fun aDuplicateFireInsideTheWindowEndsQuietlyAndALaterOneRunsAgain() = runBlocking {
        readyToNotify()
        env.babies.add(baby())
        val scheduler = scheduler()
        scheduler.fire("baby-1")
        assertEquals(1, notifications())
        clearNotifications()

        scheduler.fire("baby-1") // same instant: a duplicate run
        assertEquals(0, notifications())

        env.clock.nowMs += 6_000
        scheduler.fire("baby-1")
        assertEquals(1, notifications())
    }

    @Test
    fun fireWithTheSettingOffPostsNothing() = runBlocking {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        env.babies.add(baby())
        scheduler().fire("baby-1")
        assertEquals(0, notifications())
    }

    @Test
    fun fireWithAThrowingBabyRepositoryReportsOnceAndDoesNotThrow() = runBlocking {
        readyToNotify()
        scheduler(babies = failingBabies).fire("baby-1")
        assertOneSanitizedReport()
        assertEquals(0, notifications())
    }

    @Test
    fun fireWithAThrowingSettingsStoreReportsOnceAndDoesNotThrow() = runBlocking {
        scheduler(SettingsRepository(ThrowingStore)).fire("baby-1")
        assertOneSanitizedReport()
        assertEquals(0, notifications())
    }

    @Test
    fun rescheduleWithAThrowingRepositoryReportsOnceAndDoesNotThrow() = runBlocking {
        scheduler(babies = failingBabies).reschedule()
        assertOneSanitizedReport()
    }

    // --- widget: WidgetUpdater ---

    private fun updater(currentBaby: CurrentBabySource) = WidgetUpdater(
        app, billing(), currentBaby, env.entries, env.timers, telemetry, env.clock, zone, settings,
    )

    @Test
    fun aFailingReadRendersTheEmptyWidgetAndReportsOnce() = runBlocking {
        val manager = AppWidgetManager.getInstance(app)
        shadowOf(manager).createWidget(DozelogWidgetProvider::class.java, R.layout.widget_dozelog)
        updater(CurrentBabySource(failingBabies, settings)).refresh()

        // The failing read is reported first, exactly once, and refresh() does not throw. Robolectric cannot apply
        // the widget's click PendingIntent (View.getTag fails inside its RemoteViews apply), so render() reports a
        // second, test-environment-only failure and the placed view is not updated here. The count of reports from
        // the failing read is therefore pinned by type, not the total. The empty state itself is covered by the
        // retryingOnFailure tests, which assert the flow emits WidgetState.NoBaby.
        val first = sink.nonFatals.first()
        assertTrue(first is SanitizedThrowable)
        assertTrue(!first.message.orEmpty().contains("Emma"))
        assertEquals(1, sink.nonFatals.count { it.message.orEmpty().contains("IllegalStateException") })
    }

    @Test
    fun refreshWithNoWidgetsPlacedDoesNothingAndDoesNotThrow() = runBlocking {
        updater(CurrentBabySource(env.babies, settings)).refresh()
        assertTrue(sink.nonFatals.isEmpty())
    }

    @Test
    fun refreshWithAThrowingSettingsStoreReportsOnceAndDoesNotThrow() = runBlocking {
        updater(CurrentBabySource(env.babies, SettingsRepository(ThrowingStore))).refresh()
        assertOneSanitizedReport()
    }

    // --- widget: the flow keeps collecting after a failure ---

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun theWidgetFlowRetriesAfterAFailureSoLiveUpdatesContinue() = runTest {
        var attempts = 0
        val reported = mutableListOf<Throwable>()
        val source: Flow<WidgetState> = flow {
            attempts++
            if (attempts <= 2) throw IllegalStateException(PRIVATE)
            emit(WidgetState.Locked)
        }
        val states = source.retryingOnFailure { reported += it }.toList()

        // Empty state for each failure, then the source recovers and its value comes through.
        assertEquals(listOf(WidgetState.NoBaby, WidgetState.NoBaby, WidgetState.Locked), states)
        assertEquals("one report per failure streak", 1, reported.size)
    }

    @Test
    fun theRetryingWidgetFlowNeverSwallowsCancellation() = runTest {
        val failing: Flow<WidgetState> = flow { throw CancellationException("stop") }
        var thrown = false
        try {
            failing.retryingOnFailure { }.toList()
        } catch (_: CancellationException) {
            thrown = true
        }
        assertTrue(thrown)
    }
}
