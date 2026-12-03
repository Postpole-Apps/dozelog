package com.postpole.dozelog.data.id

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import java.util.UUID
import javax.inject.Inject
import javax.inject.Qualifier
import javax.inject.Singleton

/** The DataStore file `device_identity`, kept apart from `settings`. */
@Qualifier
@Retention(AnnotationRetention.RUNTIME)
annotation class DeviceIdentityStore

/**
 * Per-install id stamped on every row write. A random UUID v4 made on first use. It is never
 * ANDROID_ID, the Advertising ID, the app-set ID or the Firebase installation ID, and it never
 * goes to analytics.
 */
@Singleton
class DeviceIdProvider @Inject constructor(
    @param:DeviceIdentityStore private val dataStore: DataStore<Preferences>,
) {
    suspend fun get(): String {
        dataStore.data.first()[DEVICE_ID]?.let { return it }
        var id = ""
        dataStore.edit { prefs ->
            id = prefs[DEVICE_ID] ?: UUID.randomUUID().toString().also { prefs[DEVICE_ID] = it }
        }
        return id
    }

    private companion object {
        val DEVICE_ID = stringPreferencesKey("device_id")
    }
}
