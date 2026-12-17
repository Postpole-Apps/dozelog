package com.postpole.dozelog.data

import com.postpole.dozelog.data.db.BabyDao
import com.postpole.dozelog.data.db.WipeDao
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * "Delete all data on this device". Every table is emptied and the baby-related settings are cleared in one
 * Room transaction, the settings write last: if anything throws, Room rolls the deletes back and nothing is lost.
 * It never touches Pro, purchase state, ads consent, the 18+ confirmation or analytics consent (those live
 * elsewhere, or are not cleared by [SettingsRepository.clearBabyData]).
 */
@Singleton
class DataDeletionRepository @Inject constructor(
    private val wipeDao: WipeDao,
    private val babyDao: BabyDao,
    private val transactor: Transactor,
    private val settings: SettingsRepository,
) {
    /** Ids of every baby (archived too) as they were before the delete, so their reminder alarms can be cancelled. */
    suspend fun babyIds(): List<String> = babyDao.observeAll().first().map { it.id }

    /** Throws on failure, with nothing deleted. */
    suspend fun deleteAll() {
        transactor.inTransaction {
            wipeDao.deleteSegments()
            wipeDao.deleteEntries()
            wipeDao.deleteGrowth()
            wipeDao.deleteCustomTypes()
            wipeDao.deleteBabies()
            settings.clearBabyData()
        }
    }
}
