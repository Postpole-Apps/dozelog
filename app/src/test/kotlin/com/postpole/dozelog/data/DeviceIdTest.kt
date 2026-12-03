package com.postpole.dozelog.data

import android.content.Context
import android.provider.Settings
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.postpole.dozelog.data.id.DEVICE_IDENTITY_FILE
import com.postpole.dozelog.data.id.DeviceIdProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
    private val file by lazy { File(tmp.root, "$DEVICE_IDENTITY_FILE.preferences_pb") }

    /** Opens the file with a fresh DataStore, runs [block], then closes it so the file can be reopened. */
    private fun <T> withProvider(block: suspend (DeviceIdProvider) -> T): T = runBlocking {
        val job = Job()
        val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file }
        try {
            block(DeviceIdProvider(store))
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test
    fun idIsStableAcrossTwoProviderInstancesOnTheSameFile() {
        val first = withProvider { it.get() }
        val second = withProvider { it.get() }
        assertEquals(first, second)
    }

    @Test
    fun idIsAValidUuidV4() {
        val id = withProvider { it.get() }
        val uuid = UUID.fromString(id)
        assertEquals(4, uuid.version())
        assertEquals(2, uuid.variant())
        assertEquals(id, id.lowercase())
        assertEquals(36, id.length)
    }

    @Test
    fun idIsNotTheAndroidId() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val androidId = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        assertNotEquals(androidId, withProvider { it.get() })
    }

    @Test
    fun idIsRegeneratedAfterTheFileIsCleared() {
        val first = withProvider { it.get() }
        assertEquals(true, file.delete())
        val second = withProvider { it.get() }
        assertNotEquals(first, second)
        assertEquals(4, UUID.fromString(second).version())
    }

    @Test
    fun theIdLivesInItsOwnFileNotInSettings() {
        withProvider { it.get() }
        assertEquals(true, file.exists())
        assertEquals("device_identity.preferences_pb", file.name)
        assertEquals(false, File(tmp.root, "settings.preferences_pb").exists())
    }
}
