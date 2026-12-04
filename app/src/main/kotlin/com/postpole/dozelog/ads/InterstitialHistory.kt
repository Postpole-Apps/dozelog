package com.postpole.dozelog.ads

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/** When interstitials were shown, kept in the `settings` DataStore as epoch milliseconds (latest few only). */
@Singleton
class InterstitialHistory @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    val timestamps: Flow<List<Instant>> = dataStore.data.map { parse(it[KEY]) }

    suspend fun record(at: Instant) {
        dataStore.edit {
            val updated = (parse(it[KEY]) + at).sorted().takeLast(MAX_KEPT)
            it[KEY] = updated.joinToString(",") { t -> t.toEpochMilli().toString() }
        }
    }

    private fun parse(raw: String?): List<Instant> =
        raw.orEmpty().split(',').mapNotNull { it.toLongOrNull()?.let(Instant::ofEpochMilli) }

    private companion object {
        val KEY = stringPreferencesKey("interstitial_history_ms")
        const val MAX_KEPT = 10
    }
}
