package com.postpole.dozelog.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import com.postpole.dozelog.data.db.PurgeDao
import kotlinx.coroutines.flow.first
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/** Hard-deletes tombstones (`deleted = 1`) older than 30 days, at most once per 24 h. */
@Singleton
class PurgeJob @Inject constructor(
    private val purgeDao: PurgeDao,
    private val transactor: Transactor,
    private val settings: DataStore<Preferences>,
) {
    /** Returns true if a purge ran. */
    suspend fun purgeIfDue(now: Instant): Boolean {
        val nowMs = now.toEpochMilli()
        val last = settings.data.first()[LAST_PURGE_AT]
        // A last-run time in the future (clock moved back) counts as due.
        if (last != null && nowMs - last in 0 until RUN_EVERY.toMillis()) return false
        val cutoff = nowMs - KEEP_TOMBSTONES.toMillis()
        transactor.inTransaction {
            purgeDao.purgeSegments(cutoff)
            purgeDao.purgeEntries(cutoff)
            purgeDao.purgeGrowth(cutoff)
            purgeDao.purgeCustomTypes(cutoff)
            purgeDao.purgeBabies(cutoff)
        }
        settings.edit { it[LAST_PURGE_AT] = nowMs }
        return true
    }

    private companion object {
        val LAST_PURGE_AT = longPreferencesKey("last_purge_at")
        val RUN_EVERY: Duration = Duration.ofHours(24)
        val KEEP_TOMBSTONES: Duration = Duration.ofDays(30)
    }
}
