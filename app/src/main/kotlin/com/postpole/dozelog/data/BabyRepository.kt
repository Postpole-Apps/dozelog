package com.postpole.dozelog.data

import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.data.db.BabyDao
import com.postpole.dozelog.data.db.BreastSegmentDao
import com.postpole.dozelog.data.db.GrowthDao
import com.postpole.dozelog.data.db.LogEntryDao
import com.postpole.dozelog.data.id.DeviceIdProvider
import kotlinx.coroutines.flow.Flow
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/** Writes stamp `updatedAt` and `deviceId`. Deletes are soft and cascade in one transaction. */
@Singleton
class BabyRepository @Inject constructor(
    private val babies: BabyDao,
    private val entries: LogEntryDao,
    private val segments: BreastSegmentDao,
    private val growth: GrowthDao,
    private val transactor: Transactor,
    private val deviceIds: DeviceIdProvider,
    private val clock: Clock,
) {
    fun observeActive(): Flow<List<Baby>> = babies.observeActive()

    fun observeAll(): Flow<List<Baby>> = babies.observeAll()

    fun countActive(): Flow<Int> = babies.countActive()

    /** One baby by id, or null if there is no such row. */
    suspend fun find(id: String): Baby? = babies.getById(id)

    suspend fun add(baby: Baby) {
        val device = deviceIds.get()
        babies.insert(baby.copy(updatedAt = clock.millis(), deviceId = device))
    }

    suspend fun update(baby: Baby) {
        val device = deviceIds.get()
        transactor.inTransaction {
            val previous = babies.getById(baby.id) ?: throw NoSuchElementException("Baby not found")
            babies.update(
                baby.copy(
                    createdAt = previous.createdAt,
                    updatedAt = nextUpdatedAt(clock.millis(), previous.updatedAt),
                    deviceId = device,
                    deleted = previous.deleted,
                ),
            )
        }
    }

    suspend fun archive(id: String, archived: Boolean = true) {
        val previous = babies.getById(id) ?: throw NoSuchElementException("Baby not found")
        update(previous.copy(archived = archived))
    }

    /** Soft-deletes the baby and its entries, segments and growth rows with one shared `updatedAt`. */
    suspend fun softDelete(id: String) {
        val device = deviceIds.get()
        transactor.inTransaction {
            val baby = babies.getById(id)?.takeUnless { it.deleted } ?: return@inTransaction
            val ts = nextUpdatedAt(
                clock.millis(),
                baby.updatedAt,
                entries.maxUpdatedAtForBaby(id),
                segments.maxUpdatedAtForBaby(id),
                growth.maxUpdatedAtForBaby(id),
            )
            // Segments first: they are matched through their still-live entries.
            segments.softDeleteForBaby(id, ts, device)
            entries.softDeleteForBaby(id, ts, device)
            growth.softDeleteForBaby(id, ts, device)
            babies.setDeleted(id, true, ts, device)
        }
    }

    /** Restores the baby and exactly the rows its delete tombstoned. */
    suspend fun undoDelete(id: String) {
        val device = deviceIds.get()
        transactor.inTransaction {
            val baby = babies.getById(id)?.takeIf { it.deleted } ?: return@inTransaction
            val deletedAt = baby.updatedAt
            val ts = nextUpdatedAt(clock.millis(), deletedAt)
            babies.setDeleted(id, false, ts, device)
            // Entries first: segments are matched through their restored entries.
            entries.undoForBaby(id, deletedAt, ts, device)
            segments.undoForBaby(id, deletedAt, ts, device)
            growth.undoForBaby(id, deletedAt, ts, device)
        }
    }
}
