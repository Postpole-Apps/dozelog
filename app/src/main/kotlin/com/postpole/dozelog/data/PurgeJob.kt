package com.postpole.dozelog.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import com.postpole.dozelog.data.db.PurgeDao
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/**
 * Hard-deletes tombstones (`deleted = 1`) whose `updatedAt` is older than 30 days. Runs at most once
 * per 24 h; the last run is kept in the `settings` DataStore.
 */
class PurgeJob(
    private val dao: PurgeDao,
    private val transactor: Transactor,
    private val settings: DataStore<Preferences>,
) {
    /** Returns true if it ran, false if the last run was less than 24 h ago. */
    suspend fun purgeIfDue(now: Long): Boolean {
        val last = settings.data.first()[LAST_RUN]
        if (last != null && now - last < INTERVAL_MS) return false
        val cutoff = now - RETENTION_MS
        transactor.run {
            dao.purgeSegments(cutoff)
            dao.purgeEntries(cutoff)
            dao.purgeGrowth(cutoff)
            dao.purgeCustomTypes(cutoff)
            dao.purgeBabies(cutoff)
        }
        settings.edit { it[LAST_RUN] = now }
        return true
    }

    companion object {
        val RETENTION_MS: Long = TimeUnit.DAYS.toMillis(30)
        val INTERVAL_MS: Long = TimeUnit.HOURS.toMillis(24)
        private val LAST_RUN = longPreferencesKey("purge_last_run")
    }
}
