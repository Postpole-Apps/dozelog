package com.postpole.dozelog.ui.settings

import android.app.Activity
import android.net.Uri
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.postpole.dozelog.ads.AdContentRating
import com.postpole.dozelog.ads.AdsConfig
import com.postpole.dozelog.ads.AdsConfigSource
import com.postpole.dozelog.ads.AdsSdk
import com.postpole.dozelog.ads.ConsentClient
import com.postpole.dozelog.ads.ConsentManager
import com.postpole.dozelog.ads.ConsentResult
import com.postpole.dozelog.billing.BillingGateway
import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.billing.OwnedPurchase
import com.postpole.dozelog.billing.ProductResult
import com.postpole.dozelog.billing.PurchaseUpdate
import com.postpole.dozelog.data.BackupFileService
import com.postpole.dozelog.data.BackupRepository
import com.postpole.dozelog.data.BackupStreams
import com.postpole.dozelog.data.DataEraser
import com.postpole.dozelog.data.DbEnv
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.telemetry.GuardedTelemetry
import com.postpole.dozelog.telemetry.RecordingSink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.InputStream
import java.io.OutputStream

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class DeleteAllDataViewModelTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var env: DbEnv
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sink = RecordingSink()
    private var erased = 0
    private var failure: Exception? = null
    private val eraser = DataEraser {
        failure?.let { throw it }
        erased++
    }

    private object Gateway : BillingGateway {
        override val updates: Flow<PurchaseUpdate> = MutableSharedFlow()
        override val disconnects: Flow<Unit> = MutableSharedFlow()
        override suspend fun connect() = true
        override suspend fun queryProduct(productId: String): ProductResult = ProductResult.Unavailable
        override suspend fun queryPurchases(): List<OwnedPurchase>? = emptyList()
        override fun launchPurchase(activity: Activity, productId: String) = true
        override suspend fun acknowledge(token: String) = true
    }

    private object NoConsent : ConsentClient {
        override fun gatherConsent(activity: Activity, onDone: (ConsentResult?) -> Unit) = Unit
        override fun canRequestAds() = false
        override fun privacyOptionsRequired() = false
        override fun showPrivacyOptionsForm(activity: Activity, onDismissed: () -> Unit) = Unit
    }

    private object NoSdk : AdsSdk {
        override fun initialize(maxContentRating: AdContentRating) = Unit
        override fun setMaxContentRating(rating: AdContentRating) = Unit
    }

    private object Config : AdsConfigSource {
        override val config: StateFlow<AdsConfig> = MutableStateFlow(AdsConfig(maxContentRating = AdContentRating.PG))
        override fun start() = Unit
    }

    private object NoStreams : BackupStreams {
        override fun openOutput(uri: Uri): OutputStream? = null
        override fun openInput(uri: Uri): InputStream? = null
        override fun discard(uri: Uri) = Unit
    }

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        env = DbEnv(tmp.newFolder("db"))
    }

    @After fun tearDown() {
        Dispatchers.resetMain()
        env.close()
        scope.cancel()
    }

    private fun viewModel(): SettingsViewModel {
        val telemetry = GuardedTelemetry(sink, debug = false)
        val settings = SettingsRepository(env.settingsStore)
        val backupRepo = BackupRepository(
            env.db.backupDao(), env.db.babyDao(), env.db.logEntryDao(), env.db.breastSegmentDao(),
            env.db.growthDao(), env.transactor, settings,
        )
        val store = PreferenceDataStoreFactory.create(scope = scope) { File(tmp.root, "billing.preferences_pb") }
        val billing = BillingRepository(Gateway, store, scope, log = {})
        return SettingsViewModel(
            BackupFileService(backupRepo, NoStreams, telemetry, settings, env.clock),
            billing,
            settings,
            ConsentManager(NoConsent, NoSdk, Config, telemetry),
            telemetry,
            eraser,
            com.postpole.dozelog.autobackup.AutoBackupManager(
                settings, billing, com.postpole.dozelog.autobackup.FakeScheduler(),
                com.postpole.dozelog.autobackup.FakePermissions(), telemetry,
            ),
        )
    }

    @Test fun nothingIsDeletedWithoutOpeningTheDialogAndTypingTheWord() = runTest {
        val vm = viewModel()
        vm.confirmDeleteAll("DELETE")
        assertEquals(0, erased)

        vm.requestDeleteAll()
        assertTrue(vm.deleteDialogOpen.value)
        vm.confirmDeleteAll("")
        vm.confirmDeleteAll("delet")
        vm.confirmDeleteAll("yes")
        assertEquals(0, erased)
        assertTrue(vm.deleteDialogOpen.value)
        assertTrue(sink.events.isEmpty())
    }

    @Test fun cancelChangesNothing() = runTest {
        val vm = viewModel()
        vm.requestDeleteAll()
        vm.cancelDeleteAll()
        assertFalse(vm.deleteDialogOpen.value)
        vm.confirmDeleteAll("DELETE")
        assertEquals(0, erased)
        assertTrue(sink.events.isEmpty())
    }

    @Test fun theTypedWordDeletesOnceAndLogsOneEventWithNoData() = runTest {
        val vm = viewModel()
        vm.requestDeleteAll()
        vm.confirmDeleteAll(" delete ")
        assertEquals(1, erased)
        assertFalse(vm.deleteDialogOpen.value)
        assertEquals(SettingsEvent.DataDeleted, vm.events.first())
        assertEquals(listOf("data_deleted" to emptyMap<String, Any>()), sink.events.toList())
    }

    @Test fun aFailureShowsAnErrorAndReportsASanitizedNonFatal() = runTest {
        failure = IllegalStateException("secret baby name")
        val vm = viewModel()
        vm.requestDeleteAll()
        vm.confirmDeleteAll("DELETE")
        assertEquals(0, erased)
        assertEquals(SettingsEvent.DataDeleteFailed, vm.events.first())
        assertTrue(sink.events.isEmpty())
        assertEquals(1, sink.nonFatals.size)
        assertFalse(sink.nonFatals.single().toString().contains("secret"))
    }
}
