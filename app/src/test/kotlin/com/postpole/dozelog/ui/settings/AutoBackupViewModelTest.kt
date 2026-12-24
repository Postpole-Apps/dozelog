package com.postpole.dozelog.ui.settings

import android.app.Activity
import android.net.Uri
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import com.postpole.dozelog.ads.AdContentRating
import com.postpole.dozelog.ads.AdsConfig
import com.postpole.dozelog.ads.AdsConfigSource
import com.postpole.dozelog.ads.AdsSdk
import com.postpole.dozelog.ads.ConsentClient
import com.postpole.dozelog.ads.ConsentManager
import com.postpole.dozelog.ads.ConsentResult
import com.postpole.dozelog.autobackup.AutoBackupManager
import com.postpole.dozelog.autobackup.FakePermissions
import com.postpole.dozelog.autobackup.FakeScheduler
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
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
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
import java.io.File
import java.io.InputStream
import java.io.OutputStream

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class AutoBackupViewModelTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var env: DbEnv
    private lateinit var settings: SettingsRepository
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val scheduler = FakeScheduler()
    private val permissions = FakePermissions()
    private val folder: Uri = Uri.parse("content://tree/chosen")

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
        settings = SettingsRepository(env.settingsStore)
    }

    @After fun tearDown() {
        Dispatchers.resetMain()
        env.close()
        scope.cancel()
    }

    private fun viewModel(pro: Boolean): SettingsViewModel {
        val telemetry = GuardedTelemetry(RecordingSink(), debug = false)
        val backupRepo = BackupRepository(
            env.db.backupDao(), env.db.babyDao(), env.db.logEntryDao(), env.db.breastSegmentDao(),
            env.db.growthDao(), env.transactor, settings,
        )
        val store = PreferenceDataStoreFactory.create(scope = scope) { File(tmp.root, "billing.preferences_pb") }
        runBlocking { store.edit { it[booleanPreferencesKey("owns_pro")] = pro } }
        val billing = BillingRepository(Gateway, store, scope, log = {})
        if (pro) runBlocking { billing.isPro.first { it } }
        return SettingsViewModel(
            BackupFileService(backupRepo, NoStreams, telemetry, settings, env.clock),
            billing,
            settings,
            ConsentManager(NoConsent, NoSdk, Config, telemetry),
            telemetry,
            DataEraser { },
            AutoBackupManager(settings, billing, scheduler, permissions, telemetry),
        )
    }

    @Test fun aFreeUserGetsTheProCardAndNothingIsSaved() = runBlocking {
        val vm = viewModel(pro = false)
        assertEquals(AutoBackupTap.PRO_CARD, vm.onAutoBackupTapped())
        vm.onAutoBackupFolderPicked(folder)
        assertNull(settings.autoBackupFolder.first())
        assertTrue(permissions.held.isEmpty())
        assertEquals(0, scheduler.scheduled)
    }

    @Test fun aProUserGetsThePickerAndTheChosenFolderIsKept() = runBlocking {
        val vm = viewModel(pro = true)
        assertEquals(AutoBackupTap.CHOOSE_FOLDER, vm.onAutoBackupTapped())
        vm.onAutoBackupFolderPicked(null)
        assertNull(settings.autoBackupFolder.first())
        vm.onAutoBackupFolderPicked(folder)
        waitUntil { scheduler.scheduled == 1 }
        assertEquals(folder.toString(), settings.autoBackupFolder.first())
        assertEquals(setOf(folder), permissions.held)
    }

    /** The ViewModel's work hops to the DataStore thread, so wait for it. */
    private fun waitUntil(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!condition() && System.currentTimeMillis() < end) Thread.sleep(10)
    }

    @Test fun turningOffCancelsTheJobAndReleasesTheFolder() = runBlocking {
        val vm = viewModel(pro = true)
        vm.onAutoBackupFolderPicked(folder)
        waitUntil { scheduler.scheduled == 1 }
        vm.turnOffAutoBackup()
        waitUntil { scheduler.cancelled == 1 }
        assertEquals(1, scheduler.cancelled)
        waitUntil { permissions.held.isEmpty() && runBlocking { settings.autoBackupFolder.first() } == null }
        assertTrue(permissions.held.isEmpty())
        assertNull(settings.autoBackupFolder.first())
    }
}
