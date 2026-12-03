package com.postpole.dozelog.data

import com.postpole.dozelog.data.db.GrowthDao
import com.postpole.dozelog.data.db.GrowthEntry
import com.postpole.dozelog.data.id.DeviceIdProvider
import kotlinx.coroutines.flow.Flow
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class GrowthRepository @Inject constructor(
    private val growth: GrowthDao,
    private val transactor: Transactor,
    private val deviceIds: DeviceIdProvider,
    private val clock: Clock,
) {
    fun observe(babyId: String): Flow<List<GrowthEntry>> = growth.observe(babyId)

    suspend fun insert(entry: GrowthEntry) {
        val device = deviceIds.get()
        growth.insert(entry.copy(updatedAt = clock.millis(), deviceId = device))
    }

    suspend fun update(entry: GrowthEntry) {
        val device = deviceIds.get()
        transactor.inTransaction {
            val previous = growth.getById(entry.id) ?: throw NoSuchElementException("Growth entry not found")
            growth.update(
                entry.copy(
                    createdAt = previous.createdAt,
                    updatedAt = nextUpdatedAt(clock.millis(), previous.updatedAt),
                    deviceId = device,
                    deleted = previous.deleted,
                ),
            )
        }
    }

    suspend fun softDelete(id: String) = setDeleted(id, deleted = true)

    suspend fun undoDelete(id: String) = setDeleted(id, deleted = false)

    private suspend fun setDeleted(id: String, deleted: Boolean) {
        val device = deviceIds.get()
        transactor.inTransaction {
            val previous = growth.getById(id)?.takeIf { it.deleted != deleted } ?: return@inTransaction
            growth.setDeleted(id, deleted, nextUpdatedAt(clock.millis(), previous.updatedAt), device)
        }
    }
}
