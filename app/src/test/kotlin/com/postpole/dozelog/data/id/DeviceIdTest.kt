package com.postpole.dozelog.data.id

import android.content.Context
import android.provider.Settings
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class DeviceIdTest {
    @get:Rule val tmp = TemporaryFolder()

    private val uuidV4 = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")

    /** One DataStore per "app start"; cancelling its scope releases the file for the next one. */
    private class Instance(file: File) {
        val job = Job()
        val store: DataStore<Preferences> =
            PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file }
        val provider = DeviceIdProvider(store)
    }

    private fun file() = File(tmp.root, "device_identity.preferences_pb")

    @Test
    fun isStableAcrossTwoProviderInstancesOnTheSameFile() = runBlocking {
        val first = Instance(file())
        val id = first.provider.get()
        assertEquals(id, first.provider.get())
        first.job.cancelAndJoin()

        val second = Instance(file())
        assertEquals(id, second.provider.get())
        second.job.cancelAndJoin()
    }

    @Test
    fun isAValidUuidV4NotTheAndroidId() = runBlocking {
        val instance = Instance(file())
        val id = instance.provider.get()
        assertTrue(id, uuidV4.matches(id))
        assertEquals(4, UUID.fromString(id).version())

        val context = ApplicationProvider.getApplicationContext<Context>()
        val androidId = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        assertNotEquals(androidId, id)
        instance.job.cancelAndJoin()
    }

    @Test
    fun isRegeneratedAfterTheFileIsCleared() = runBlocking {
        val first = Instance(file())
        val id = first.provider.get()
        first.job.cancelAndJoin()
        assertTrue(file().delete())

        val second = Instance(file())
        val fresh = second.provider.get()
        assertTrue(uuidV4.matches(fresh))
        assertNotEquals(id, fresh)
        second.job.cancelAndJoin()
    }

    @Test
    fun livesInItsOwnFileAndNeverInSettings() = runBlocking {
        val identity = Instance(file())
        val settings = Instance(File(tmp.root, "settings.preferences_pb"))
        identity.provider.get()
        assertTrue(file().exists())
        assertEquals(emptySet<String>(), settings.store.data.first().asMap().keys.map { it.name }.toSet())
        identity.job.cancelAndJoin()
        settings.job.cancelAndJoin()
    }
}
