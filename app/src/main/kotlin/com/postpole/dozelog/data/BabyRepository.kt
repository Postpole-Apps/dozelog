package com.postpole.dozelog.data

import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.data.db.BabyDao
import com.postpole.dozelog.data.db.EntryDao
import com.postpole.dozelog.data.db.GrowthDao
import com.postpole.dozelog.data.id.DeviceIdProvider
import kotlinx.coroutines.flow.Flow
import java.time.Clock

/**
 * Owns every Baby write. `updatedAt` is only ever set here, as `max(clock, previous + 1)`.
 * Deletes are soft and cascade to the baby's entries, segments and growth rows in one transaction.
 */
class BabyRepository(
    private val babies: BabyDao,
    private val entries: EntryDao,
    private val growth: GrowthDao,
    private val transactor: Transactor,
    private val deviceIds: DeviceIdProvider,
    private val clock: Clock,
) {
    fun observeActive(): Flow<List<Baby>> = babies.observeActive()

    fun observeAll(): Flow<List<Baby>> = babies.observeAll()

    fun countActive(): Flow<Int> = babies.countActive()

    /** Inserts [baby] with `createdAt`, `updatedAt` and `deviceId` filled in. Returns the stored row. */
    suspend fun add(baby: Baby): Baby {
        val deviceId = deviceIds.get()
        val now = nextUpdatedAt(clock, 0)
        val stored = baby.copy(createdAt = now, updatedAt = now, deviceId = deviceId, deleted = false)
        babies.insert(stored)
        return stored
    }

    suspend fun update(baby: Baby): Baby {
        val deviceId = deviceIds.get()
        val stored = baby.copy(updatedAt = nextUpdatedAt(clock, baby.updatedAt), deviceId = deviceId)
        babies.update(stored)
        return stored
    }

    suspend fun archive(id: String): Baby? {
        val current = babies.getActive(id) ?: return null
        return update(current.copy(archived = true))
    }

    /**
     * Soft-deletes the baby and, in the same transaction and with the same `updatedAt`, its entries,
     * segments and growth rows. Returns the tombstone to hand to [undoDelete], or null if there was
     * no such live baby.
     */
    suspend fun softDelete(id: String): Baby? {
        val deviceId = deviceIds.get()
        return transactor.run {
            val current = babies.getActive(id) ?: return@run null
            val stamp = maxOf(
                nextUpdatedAt(clock, current.updatedAt),
                entries.maxStampForBaby(id) + 1,
                entries.maxSegmentStampForBaby(id) + 1,
                growth.maxStampForBaby(id) + 1,
            )
            babies.tombstone(id, deviceId, stamp)
            entries.tombstoneForBaby(id, deviceId, stamp)
            entries.tombstoneSegmentsForBaby(id, deviceId, stamp)
            growth.tombstoneForBaby(id, deviceId, stamp)
            current.copy(deleted = true, updatedAt = stamp, deviceId = deviceId)
        }
    }

    /**
     * Restores a tombstone from [softDelete] and the children deleted with it (the ones carrying the
     * same `updatedAt`), bumping `updatedAt` again.
     */
    suspend fun undoDelete(tombstone: Baby): Baby {
        val deviceId = deviceIds.get()
        return transactor.run {
            val stamp = nextUpdatedAt(clock, tombstone.updatedAt)
            val restored = tombstone.copy(deleted = false, updatedAt = stamp, deviceId = deviceId)
            babies.update(restored)
            entries.restoreForBaby(tombstone.id, tombstone.updatedAt, deviceId, stamp)
            entries.restoreSegmentsForBaby(tombstone.id, tombstone.updatedAt, deviceId, stamp)
            growth.restoreForBaby(tombstone.id, tombstone.updatedAt, deviceId, stamp)
            restored
        }
    }
}
