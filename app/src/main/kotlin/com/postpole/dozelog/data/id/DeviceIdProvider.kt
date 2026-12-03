package com.postpole.dozelog.data.id

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.util.UUID
import javax.inject.Qualifier

/** Qualifies the DataStore that holds only the device id (file `device_identity`, not `settings`). */
@Qualifier
@Retention(AnnotationRetention.RUNTIME)
annotation class DeviceIdentityStore

const val DEVICE_IDENTITY_FILE = "device_identity"

/**
 * A random UUID v4 made on first use and kept in its own DataStore file. It is never derived from
 * ANDROID_ID, the Advertising ID, the app-set ID or the Firebase installation ID.
 */
class DeviceIdProvider(
    private val store: DataStore<Preferences>,
    private val generate: () -> UUID = UUID::randomUUID,
) {
    suspend fun get(): String {
        var id = ""
        store.edit { prefs ->
            id = prefs[KEY] ?: generate().toString().also { prefs[KEY] = it }
        }
        return id
    }

    private companion object {
        val KEY = stringPreferencesKey("device_id")
    }
}
