package com.postpole.dozelog.autobackup

import android.app.Activity
import android.net.Uri
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.postpole.dozelog.billing.BillingGateway
import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.billing.OwnedPurchase
import com.postpole.dozelog.billing.ProductResult
import com.postpole.dozelog.billing.PurchaseUpdate
import com.postpole.dozelog.data.DbEnv
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.telemetry.GuardedTelemetry
import com.postpole.dozelog.telemetry.RecordingSink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
import java.io.File

@RunWith(RobolectricTestRunner::class)
class AutoBackupManagerTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var env: DbEnv
    private lateinit var settings: SettingsRepository
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val scheduler = FakeScheduler()
    private val permissions = FakePermissions()
    private val a: Uri = Uri.parse("content://tree/a")
    private val b: Uri = Uri.parse("content://tree/b")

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
        env = DbEnv(tmp.newFolder("db"))
        settings = SettingsRepository(env.settingsStore)
    }

    @After fun tearDown() {
        env.close()
        scope.cancel()
    }

    private fun billing(): BillingRepository {
        val store = PreferenceDataStoreFactory.create(scope = scope) { File(tmp.root, "billing.preferences_pb") }
        return BillingRepository(Gateway, store, scope, log = {})
    }

    private fun manager(perms: FolderPermissions = permissions) =
        AutoBackupManager(settings, billing(), scheduler, perms, GuardedTelemetry(RecordingSink(), debug = false))

    @Test fun enableKeepsOnlyTheNewFolderAndSchedules() = runBlocking {
        val m = manager()
        assertTrue(m.enable(a))
        assertTrue(m.enable(b))
        assertEquals(setOf(b), permissions.held)
        assertEquals(b.toString(), settings.autoBackupFolder.first())
        assertEquals(2, scheduler.scheduled)
    }

    @Test fun disableCancelsTheJobAndReleasesThePermission() = runBlocking {
        val m = manager()
        m.enable(a)
        m.disable()
        assertEquals(1, scheduler.cancelled)
        assertTrue(permissions.held.isEmpty())
        assertNull(settings.autoBackupFolder.first())
        assertFalse(settings.autoBackupNeedsAttention.first())
    }

    @Test fun losingProCancelsTheJobAndReleasesTheFolder() = runBlocking {
        val m = manager()
        m.enable(a)
        m.reconcile(isPro = true, folder = settings.autoBackupFolder.first())
        assertEquals(0, scheduler.cancelled)
        m.reconcile(isPro = false, folder = settings.autoBackupFolder.first())
        assertEquals(1, scheduler.cancelled)
        assertTrue(permissions.held.isEmpty())
        assertNull(settings.autoBackupFolder.first())
    }

    @Test fun aFailedPermissionGrantLeavesItOff() = runBlocking {
        val refusing = object : FolderPermissions {
            override fun keep(folder: Uri) = throw SecurityException("no")
            override fun release(folder: Uri) = Unit
        }
        assertFalse(manager(refusing).enable(a))
        assertNull(settings.autoBackupFolder.first())
        assertEquals(0, scheduler.scheduled)
    }
}
