package com.postpole.dozelog.data

import com.postpole.dozelog.data.db.GrowthDao
import com.postpole.dozelog.data.db.GrowthEntry
import com.postpole.dozelog.data.id.DeviceIdProvider
import kotlinx.coroutines.flow.Flow
import java.time.Clock

class GrowthRepository(
    private val growth: GrowthDao,
    private val transactor: Transactor,
    private val deviceIds: DeviceIdProvider,
    private val clock: Clock,
) {
    fun observe(babyId: String): Flow<List<GrowthEntry>> = growth.observe(babyId)

    suspend fun insert(entry: GrowthEntry): GrowthEntry {
        val deviceId = deviceIds.get()
        val now = nextUpdatedAt(clock, 0)
        val stored = entry.copy(createdAt = now, updatedAt = now, deviceId = deviceId, deleted = false)
        growth.insert(stored)
        return stored
    }

    suspend fun update(entry: GrowthEntry): GrowthEntry {
        val deviceId = deviceIds.get()
        val stored = entry.copy(updatedAt = nextUpdatedAt(clock, entry.updatedAt), deviceId = deviceId)
        growth.update(stored)
        return stored
    }

    /** Returns the tombstone to hand to [undoDelete], or null if there was no such live row. */
    suspend fun softDelete(id: String): GrowthEntry? {
        val deviceId = deviceIds.get()
        return transactor.run {
            val current = growth.getActive(id) ?: return@run null
            val stamp = nextUpdatedAt(clock, current.updatedAt)
            growth.tombstone(id, deviceId, stamp)
            current.copy(deleted = true, updatedAt = stamp, deviceId = deviceId)
        }
    }

    suspend fun undoDelete(tombstone: GrowthEntry): GrowthEntry {
        val deviceId = deviceIds.get()
        val restored = tombstone.copy(
            deleted = false,
            updatedAt = nextUpdatedAt(clock, tombstone.updatedAt),
            deviceId = deviceId,
        )
        growth.update(restored)
        return restored
    }
}
