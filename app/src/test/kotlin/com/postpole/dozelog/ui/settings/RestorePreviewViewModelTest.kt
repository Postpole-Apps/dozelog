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
import com.postpole.dozelog.data.PreviewResult
import com.postpole.dozelog.data.RestoreFailure
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.data.baby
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class RestorePreviewViewModelTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var env: DbEnv
    private lateinit var other: DbEnv
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sink = RecordingSink()
    private val uri: Uri = Uri.parse("content://example/backup.json")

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

    private class Streams(var input: () -> InputStream?) : BackupStreams {
        var opened = 0
        override fun openOutput(uri: Uri): OutputStream? = null
        override fun openInput(uri: Uri): InputStream? = input().also { opened++ }
        override fun discard(uri: Uri) = Unit
    }

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        env = DbEnv(tmp.newFolder("db"))
        other = DbEnv(tmp.newFolder("other"))
    }

    @After fun tearDown() {
        Dispatchers.resetMain()
        env.close()
        other.close()
        scope.cancel()
    }

    private fun repo(e: DbEnv) = BackupRepository(
        e.db.backupDao(), e.db.babyDao(), e.db.logEntryDao(), e.db.breastSegmentDao(),
        e.db.growthDao(), e.transactor, SettingsRepository(e.settingsStore),
    )

    private suspend fun backupOf(e: DbEnv): ByteArray = ByteArrayOutputStream().also { repo(e).export(it) }.toByteArray()

    private fun viewModel(streams: Streams): SettingsViewModel {
        val telemetry = GuardedTelemetry(sink, debug = false)
        val settings = SettingsRepository(env.settingsStore)
        val store = PreferenceDataStoreFactory.create(scope = scope) { File(tmp.root, "billing.preferences_pb") }
        val billing = BillingRepository(Gateway, store, scope, log = {})
        return SettingsViewModel(
            BackupFileService(repo(env), streams, telemetry, settings, env.clock),
            billing,
            settings,
            ConsentManager(NoConsent, NoSdk, Config, telemetry),
            telemetry,
            DataEraser { },
            com.postpole.dozelog.autobackup.AutoBackupManager(
                settings, billing, com.postpole.dozelog.autobackup.FakeScheduler(),
                com.postpole.dozelog.autobackup.FakePermissions(), telemetry,
            ),
        )
    }

    /** The read runs on Dispatchers.IO, so wait until the preview state shows up before asserting on it. */
    private fun SettingsViewModel.previewAndWait(uri: Uri) {
        previewRestoreFrom(uri)
        val end = System.currentTimeMillis() + 10_000
        while (restorePreview.value == null && System.currentTimeMillis() < end) Thread.sleep(10)
    }

    private fun seedOther(vararg ids: String) = runBlocking {
        ids.forEach { other.db.babyDao().insert(baby(it)) }
    }

    @Test fun cancelMakesNoWrite() = runBlocking {
        seedOther("b1")
        val bytes = backupOf(other)
        val streams = Streams { ByteArrayInputStream(bytes) }
        val vm = viewModel(streams)

        vm.previewAndWait(uri)
        assertTrue(vm.restorePreview.value?.result is PreviewResult.Ready)
        assertTrue(env.db.backupDao().allBabies().isEmpty())

        vm.cancelRestore()
        assertNull(vm.restorePreview.value)
        vm.confirmRestore() // Nothing pending after cancel.
        assertTrue(env.db.backupDao().allBabies().isEmpty())
        assertNull(SettingsRepository(env.settingsStore).lastBackupAt.first())
        assertEquals(1, streams.opened) // Only the preview read the file.
    }

    @Test fun confirmRestoresOnce() = runBlocking {
        seedOther("b1")
        val bytes = backupOf(other)
        val streams = Streams { ByteArrayInputStream(bytes) }
        val vm = viewModel(streams)

        vm.previewAndWait(uri)
        vm.confirmRestore()
        vm.confirmRestore() // A second tap does nothing.

        assertNull(vm.restorePreview.value)
        val end = System.currentTimeMillis() + 10_000
        while (env.db.backupDao().allBabies().isEmpty() && System.currentTimeMillis() < end) Thread.sleep(10)
        assertEquals(listOf("b1"),env.db.backupDao().allBabies().map { it.id })
        assertEquals(2, streams.opened) // One preview read, one restore read.
    }

    @Test fun rejectedFileOffersNoRestore() = runBlocking {
        val streams = Streams { ByteArrayInputStream("{ nope".toByteArray()) }
        val vm = viewModel(streams)
        vm.previewAndWait(uri)
        assertEquals(PreviewResult.Failed(RestoreFailure.INVALID), vm.restorePreview.value?.result)
        vm.confirmRestore()
        assertEquals(1, streams.opened)
        assertTrue(env.db.backupDao().allBabies().isEmpty())
    }

    @Test fun cancelledPickerOpensNothing() {
        val streams = Streams { ByteArrayInputStream(ByteArray(0)) }
        val vm = viewModel(streams)
        vm.previewRestoreFrom(null)
        assertNull(vm.restorePreview.value)
        assertEquals(0, streams.opened)
    }

    @Test fun failingReadReportsOneSanitizedNonFatal() = runBlocking {
        val streams = Streams {
            object : InputStream() {
                override fun read(): Int = throw IOException("Mia's backup.json")
            }
        }
        val vm = viewModel(streams)
        vm.previewAndWait(uri)
        assertEquals(PreviewResult.Failed(RestoreFailure.UNREADABLE), vm.restorePreview.value?.result)
        assertEquals(1, sink.nonFatals.size)
        assertFalse(sink.nonFatals.single().message.orEmpty().contains("Mia"))
    }

    @Test fun freeUserIsWarnedWhenRestoreWouldPassTheFreeLimit() = runBlocking {
        seedOther("b1", "b2", "b3")
        val bytes = backupOf(other)
        val vm = viewModel(Streams { ByteArrayInputStream(bytes) })
        vm.previewAndWait(uri)
        assertTrue(vm.restorePreview.value!!.overFreeLimit)
    }

    @Test fun noWarningWithinTheFreeLimit() = runBlocking {
        seedOther("b1", "b2")
        val bytes = backupOf(other)
        val vm = viewModel(Streams { ByteArrayInputStream(bytes) })
        vm.previewAndWait(uri)
        assertFalse(vm.restorePreview.value!!.overFreeLimit)
    }
}
