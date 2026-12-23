package com.postpole.dozelog.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

// Rules (checked by DaoDeletedFilterTest, which reads this file):
//  * every SELECT filters `deleted = 0`, unless the function carries @IncludesDeleted;
//  * one @Query per line, as a single string literal.

@Dao
interface BabyDao {
    @Insert
    suspend fun insert(baby: Baby)

    @Update
    suspend fun update(baby: Baby)

    @IncludesDeleted
    @Query("SELECT * FROM baby WHERE id = :id")
    suspend fun getById(id: String): Baby?

    @Query("SELECT * FROM baby WHERE archived = 0 AND deleted = 0 ORDER BY createdAt, id")
    fun observeActive(): Flow<List<Baby>>

    @Query("SELECT * FROM baby WHERE deleted = 0 ORDER BY createdAt, id")
    fun observeAll(): Flow<List<Baby>>

    @Query("SELECT COUNT(*) FROM baby WHERE archived = 0 AND deleted = 0")
    fun countActive(): Flow<Int>

    @Query("UPDATE baby SET deleted = :deleted, updatedAt = :updatedAt, deviceId = :deviceId WHERE id = :id")
    suspend fun setDeleted(id: String, deleted: Boolean, updatedAt: Long, deviceId: String)
}

@Dao
interface LogEntryDao {
    @Insert
    suspend fun insert(entry: LogEntry)

    @Update
    suspend fun update(entry: LogEntry)

    @IncludesDeleted
    @Query("SELECT * FROM log_entry WHERE id = :id")
    suspend fun getById(id: String): LogEntry?

    /** Entries that start inside [from, to), or that started earlier and are still running past [from]. */
    @Query("SELECT * FROM log_entry WHERE babyId = :babyId AND deleted = 0 AND ((startAt >= :from AND startAt < :to) OR (startAt < :from AND endAt > :from)) ORDER BY startAt, id")
    fun observeOverlapping(babyId: String, from: Long, to: Long): Flow<List<LogEntry>>

    @Query("SELECT * FROM log_entry WHERE babyId = :babyId AND deleted = 0 AND type IN ('BREAST', 'BOTTLE') AND endAt IS NOT NULL ORDER BY startAt DESC, id DESC LIMIT 1")
    fun latestFeed(babyId: String): Flow<LogEntry?>

    @Query("SELECT * FROM log_entry WHERE babyId = :babyId AND deleted = 0 AND endAt IS NULL ORDER BY startAt DESC, id DESC")
    fun running(babyId: String): Flow<List<LogEntry>>

    /** Every baby's running (or paused) timers, oldest first. Query only: no schema change. */
    @Query("SELECT * FROM log_entry WHERE deleted = 0 AND endAt IS NULL ORDER BY startAt, id")
    fun runningAll(): Flow<List<LogEntry>>

    /** True while any baby has a running (or paused) timer. Query only: no schema change. */
    @Query("SELECT EXISTS(SELECT 1 FROM log_entry WHERE endAt IS NULL AND deleted = 0)")
    fun observeAnyRunning(): Flow<Boolean>

    @Query("SELECT COUNT(*) FROM log_entry WHERE deleted = 0")
    fun countAllActive(): Flow<Int>

    @Query("SELECT EXISTS(SELECT 1 FROM log_entry WHERE deleted = 0 AND type IN ('BREAST', 'BOTTLE'))")
    fun observeAnyFeed(): Flow<Boolean>

    @Query("SELECT EXISTS(SELECT 1 FROM log_entry WHERE deleted = 0 AND type = 'SLEEP')")
    fun observeAnySleep(): Flow<Boolean>

    @Query("SELECT amountMl FROM log_entry WHERE babyId = :babyId AND deleted = 0 AND type = 'BOTTLE' AND amountMl IS NOT NULL ORDER BY startAt DESC, id DESC LIMIT 1")
    fun observeLastBottleMl(babyId: String): Flow<Double?>

    @Query("SELECT amountMl FROM log_entry WHERE babyId = :babyId AND deleted = 0 AND type = 'BOTTLE' AND amountMl IS NOT NULL AND amountMl > 0 ORDER BY startAt DESC, id DESC LIMIT :limit")
    fun observeRecentBottleAmounts(babyId: String, limit: Int): Flow<List<Double>>

    @Query("SELECT COUNT(*) FROM log_entry WHERE babyId = :babyId AND deleted = 0")
    fun observeCountForBaby(babyId: String): Flow<Int>

    @Query("SELECT startAt FROM log_entry WHERE babyId = :babyId AND deleted = 0 ORDER BY startAt")
    fun observeStartTimes(babyId: String): Flow<List<Long>>

    /** Start times of every active entry, any baby. Query only: no schema change. */
    @Query("SELECT startAt FROM log_entry WHERE deleted = 0")
    suspend fun allStartTimes(): List<Long>

    /** Start times of active BREAST and BOTTLE entries at or after [fromMs], any baby. */
    @Query("SELECT startAt FROM log_entry WHERE deleted = 0 AND type IN ('BREAST', 'BOTTLE') AND startAt >= :fromMs")
    fun observeFeedStartTimes(fromMs: Long): Flow<List<Long>>

    @Query("UPDATE log_entry SET deleted = :deleted, updatedAt = :updatedAt, deviceId = :deviceId WHERE id = :id")
    suspend fun setDeleted(id: String, deleted: Boolean, updatedAt: Long, deviceId: String)

    @Query("UPDATE log_entry SET deleted = 1, updatedAt = :updatedAt, deviceId = :deviceId WHERE babyId = :babyId AND deleted = 0")
    suspend fun softDeleteForBaby(babyId: String, updatedAt: Long, deviceId: String)

    /** Restores only the rows that the baby's own delete tombstoned (same [deletedAt]). */
    @Query("UPDATE log_entry SET deleted = 0, updatedAt = :updatedAt, deviceId = :deviceId WHERE babyId = :babyId AND deleted = 1 AND updatedAt = :deletedAt")
    suspend fun undoForBaby(babyId: String, deletedAt: Long, updatedAt: Long, deviceId: String)

    @IncludesDeleted
    @Query("SELECT COALESCE(MAX(updatedAt), 0) FROM log_entry WHERE babyId = :babyId")
    suspend fun maxUpdatedAtForBaby(babyId: String): Long
}

@Dao
interface BreastSegmentDao {
    @Insert
    suspend fun insert(segment: BreastSegment)

    @Update
    suspend fun update(segment: BreastSegment)

    @IncludesDeleted
    @Query("SELECT * FROM breast_segment WHERE id = :id")
    suspend fun getById(id: String): BreastSegment?

    /** Segments of the entries that [LogEntryDao.observeOverlapping] returns for the same arguments. */
    @Query("SELECT s.* FROM breast_segment s JOIN log_entry e ON e.id = s.entryId WHERE e.babyId = :babyId AND e.deleted = 0 AND s.deleted = 0 AND ((e.startAt >= :from AND e.startAt < :to) OR (e.startAt < :from AND e.endAt > :from)) ORDER BY s.startAt, s.id")
    fun observeOverlapping(babyId: String, from: Long, to: Long): Flow<List<BreastSegment>>

    /** The live segments of one entry, oldest first. Query only: no schema change. */
    @Query("SELECT * FROM breast_segment WHERE entryId = :entryId AND deleted = 0 ORDER BY startAt, id")
    suspend fun forEntry(entryId: String): List<BreastSegment>

    /** The live segments of every running (or paused) timer. Query only: no schema change. */
    @Query("SELECT s.* FROM breast_segment s JOIN log_entry e ON e.id = s.entryId WHERE e.endAt IS NULL AND e.deleted = 0 AND s.deleted = 0 ORDER BY s.startAt, s.id")
    fun forRunning(): Flow<List<BreastSegment>>

    @Query("UPDATE breast_segment SET deleted = 1, updatedAt = :updatedAt, deviceId = :deviceId WHERE entryId = :entryId AND deleted = 0")
    suspend fun softDeleteForEntry(entryId: String, updatedAt: Long, deviceId: String)

    @Query("UPDATE breast_segment SET deleted = 0, updatedAt = :updatedAt, deviceId = :deviceId WHERE entryId = :entryId AND deleted = 1 AND updatedAt = :deletedAt")
    suspend fun undoForEntry(entryId: String, deletedAt: Long, updatedAt: Long, deviceId: String)

    /** Run before the baby's entries are tombstoned: it matches only live entries. */
    @Query("UPDATE breast_segment SET deleted = 1, updatedAt = :updatedAt, deviceId = :deviceId WHERE deleted = 0 AND entryId IN (SELECT id FROM log_entry WHERE babyId = :babyId AND deleted = 0)")
    suspend fun softDeleteForBaby(babyId: String, updatedAt: Long, deviceId: String)

    /** Run after the baby's entries are restored: it matches only live entries. */
    @Query("UPDATE breast_segment SET deleted = 0, updatedAt = :updatedAt, deviceId = :deviceId WHERE deleted = 1 AND updatedAt = :deletedAt AND entryId IN (SELECT id FROM log_entry WHERE babyId = :babyId AND deleted = 0)")
    suspend fun undoForBaby(babyId: String, deletedAt: Long, updatedAt: Long, deviceId: String)

    @IncludesDeleted
    @Query("SELECT COALESCE(MAX(updatedAt), 0) FROM breast_segment WHERE entryId = :entryId")
    suspend fun maxUpdatedAtForEntry(entryId: String): Long

    @IncludesDeleted
    @Query("SELECT COALESCE(MAX(updatedAt), 0) FROM breast_segment WHERE entryId IN (SELECT id FROM log_entry WHERE babyId = :babyId)")
    suspend fun maxUpdatedAtForBaby(babyId: String): Long
}

@Dao
interface GrowthDao {
    @Insert
    suspend fun insert(entry: GrowthEntry)

    @Update
    suspend fun update(entry: GrowthEntry)

    @IncludesDeleted
    @Query("SELECT * FROM growth_entry WHERE id = :id")
    suspend fun getById(id: String): GrowthEntry?

    @Query("SELECT * FROM growth_entry WHERE babyId = :babyId AND deleted = 0 ORDER BY measuredAt, id")
    fun observe(babyId: String): Flow<List<GrowthEntry>>

    @Query("UPDATE growth_entry SET deleted = :deleted, updatedAt = :updatedAt, deviceId = :deviceId WHERE id = :id")
    suspend fun setDeleted(id: String, deleted: Boolean, updatedAt: Long, deviceId: String)

    @Query("UPDATE growth_entry SET deleted = 1, updatedAt = :updatedAt, deviceId = :deviceId WHERE babyId = :babyId AND deleted = 0")
    suspend fun softDeleteForBaby(babyId: String, updatedAt: Long, deviceId: String)

    @Query("UPDATE growth_entry SET deleted = 0, updatedAt = :updatedAt, deviceId = :deviceId WHERE babyId = :babyId AND deleted = 1 AND updatedAt = :deletedAt")
    suspend fun undoForBaby(babyId: String, deletedAt: Long, updatedAt: Long, deviceId: String)

    @IncludesDeleted
    @Query("SELECT COALESCE(MAX(updatedAt), 0) FROM growth_entry WHERE babyId = :babyId")
    suspend fun maxUpdatedAtForBaby(babyId: String): Long
}

/** Whole-table reads for the backup writer. They include soft-deleted rows. Query only: no schema change. */
@Dao
interface BackupDao {
    @IncludesDeleted
    @Query("SELECT * FROM baby ORDER BY createdAt, id")
    suspend fun allBabies(): List<Baby>

    @IncludesDeleted
    @Query("SELECT * FROM log_entry ORDER BY startAt, id")
    suspend fun allEntries(): List<LogEntry>

    @IncludesDeleted
    @Query("SELECT * FROM breast_segment ORDER BY startAt, id")
    suspend fun allSegments(): List<BreastSegment>

    @IncludesDeleted
    @Query("SELECT * FROM growth_entry ORDER BY measuredAt, id")
    suspend fun allGrowth(): List<GrowthEntry>
}

@Dao
interface PurgeDao {
    @Query("DELETE FROM breast_segment WHERE deleted = 1 AND updatedAt < :cutoff")
    suspend fun purgeSegments(cutoff: Long): Int

    @Query("DELETE FROM log_entry WHERE deleted = 1 AND updatedAt < :cutoff")
    suspend fun purgeEntries(cutoff: Long): Int

    @Query("DELETE FROM growth_entry WHERE deleted = 1 AND updatedAt < :cutoff")
    suspend fun purgeGrowth(cutoff: Long): Int

    @Query("DELETE FROM custom_type WHERE deleted = 1 AND updatedAt < :cutoff")
    suspend fun purgeCustomTypes(cutoff: Long): Int

    @Query("DELETE FROM baby WHERE deleted = 1 AND updatedAt < :cutoff")
    suspend fun purgeBabies(cutoff: Long): Int
}

/** Erases every row, for "Delete all data". Deletes only: the schema is untouched. Children first. */
@Dao
interface WipeDao {
    @Query("DELETE FROM breast_segment")
    suspend fun deleteSegments(): Int

    @Query("DELETE FROM log_entry")
    suspend fun deleteEntries(): Int

    @Query("DELETE FROM growth_entry")
    suspend fun deleteGrowth(): Int

    @Query("DELETE FROM custom_type")
    suspend fun deleteCustomTypes(): Int

    @Query("DELETE FROM baby")
    suspend fun deleteBabies(): Int
}
