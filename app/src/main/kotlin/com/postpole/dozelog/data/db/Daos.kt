package com.postpole.dozelog.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

// Every SELECT here filters `deleted = 0` unless it carries @IncludesDeleted (DaoDeletedFilterTest).
// UPDATE and DELETE statements are exempt: they are how soft deletes, undo and the purge are written.

@Dao
interface BabyDao {
    @Insert
    suspend fun insert(baby: Baby)

    @Update
    suspend fun update(baby: Baby)

    @Query("SELECT * FROM baby WHERE id = :id AND deleted = 0")
    suspend fun getActive(id: String): Baby?

    @Query("SELECT * FROM baby WHERE archived = 0 AND deleted = 0 ORDER BY createdAt, id")
    fun observeActive(): Flow<List<Baby>>

    @Query("SELECT * FROM baby WHERE deleted = 0 ORDER BY createdAt, id")
    fun observeAll(): Flow<List<Baby>>

    @Query("SELECT COUNT(*) FROM baby WHERE archived = 0 AND deleted = 0")
    fun countActive(): Flow<Int>

    @Query("UPDATE baby SET deleted = 1, deviceId = :deviceId, updatedAt = :stamp WHERE id = :id AND deleted = 0")
    suspend fun tombstone(id: String, deviceId: String, stamp: Long)
}

@Dao
interface EntryDao {
    @Insert
    suspend fun insert(entry: LogEntry)

    @Update
    suspend fun update(entry: LogEntry)

    @Upsert
    suspend fun upsertSegments(segments: List<BreastSegment>)

    @Query("SELECT * FROM log_entry WHERE id = :id AND deleted = 0")
    suspend fun getActive(id: String): LogEntry?

    @Query(
        """
        SELECT * FROM log_entry
        WHERE babyId = :babyId AND deleted = 0
          AND startAt < :toMs AND (startAt >= :fromMs OR COALESCE(endAt, startAt) > :fromMs)
        ORDER BY startAt, id
        """,
    )
    fun observeRange(babyId: String, fromMs: Long, toMs: Long): Flow<List<LogEntry>>

    @Query(
        """
        SELECT s.* FROM breast_segment s
        JOIN log_entry e ON e.id = s.entryId
        WHERE e.babyId = :babyId AND e.deleted = 0 AND s.deleted = 0
          AND e.startAt < :toMs AND (e.startAt >= :fromMs OR COALESCE(e.endAt, e.startAt) > :fromMs)
        ORDER BY s.startAt, s.id
        """,
    )
    fun observeSegmentsInRange(babyId: String, fromMs: Long, toMs: Long): Flow<List<BreastSegment>>

    @Query("SELECT * FROM breast_segment WHERE entryId = :entryId AND deleted = 0 ORDER BY startAt, id")
    suspend fun segmentsOf(entryId: String): List<BreastSegment>

    /** Most recent completed breast or bottle feed. Bottles are instant, breast feeds need an end. */
    @Query(
        """
        SELECT * FROM log_entry
        WHERE babyId = :babyId AND deleted = 0
          AND (type = 'BOTTLE' OR (type = 'BREAST' AND endAt IS NOT NULL))
        ORDER BY startAt DESC, id DESC LIMIT 1
        """,
    )
    fun latestFeed(babyId: String): Flow<LogEntry?>

    @Query(
        """
        SELECT * FROM log_entry
        WHERE babyId = :babyId AND deleted = 0 AND endAt IS NULL AND type IN ('BREAST', 'PUMP', 'SLEEP')
        ORDER BY startAt DESC, id DESC LIMIT 1
        """,
    )
    fun running(babyId: String): Flow<LogEntry?>

    @Query("SELECT COUNT(*) FROM log_entry WHERE deleted = 0")
    fun countAllActive(): Flow<Int>

    @Query("SELECT startAt FROM log_entry WHERE babyId = :babyId AND deleted = 0 ORDER BY startAt")
    fun observeStartTimes(babyId: String): Flow<List<Long>>

    @Query("SELECT COALESCE(MAX(updatedAt), 0) FROM breast_segment WHERE entryId = :entryId AND deleted = 0")
    suspend fun maxSegmentStamp(entryId: String): Long

    @Query("UPDATE log_entry SET deleted = 1, deviceId = :deviceId, updatedAt = :stamp WHERE id = :id AND deleted = 0")
    suspend fun tombstone(id: String, deviceId: String, stamp: Long)

    @Query("UPDATE breast_segment SET deleted = 1, deviceId = :deviceId, updatedAt = :stamp WHERE entryId = :entryId AND deleted = 0")
    suspend fun tombstoneSegments(entryId: String, deviceId: String, stamp: Long)

    /** Restores the segments that were deleted together with the entry (same tombstone stamp). */
    @Query(
        """
        UPDATE breast_segment SET deleted = 0, deviceId = :deviceId, updatedAt = :stamp
        WHERE entryId = :entryId AND deleted = 1 AND updatedAt = :tombstoneStamp
        """,
    )
    suspend fun restoreSegments(entryId: String, tombstoneStamp: Long, deviceId: String, stamp: Long)

    // Cascade from a baby delete or undo.
    @Query("SELECT COALESCE(MAX(updatedAt), 0) FROM log_entry WHERE babyId = :babyId AND deleted = 0")
    suspend fun maxStampForBaby(babyId: String): Long

    @Query(
        """
        SELECT COALESCE(MAX(s.updatedAt), 0) FROM breast_segment s
        JOIN log_entry e ON e.id = s.entryId
        WHERE e.babyId = :babyId AND e.deleted = 0 AND s.deleted = 0
        """,
    )
    suspend fun maxSegmentStampForBaby(babyId: String): Long

    @Query("UPDATE log_entry SET deleted = 1, deviceId = :deviceId, updatedAt = :stamp WHERE babyId = :babyId AND deleted = 0")
    suspend fun tombstoneForBaby(babyId: String, deviceId: String, stamp: Long)

    @Query(
        """
        UPDATE breast_segment SET deleted = 1, deviceId = :deviceId, updatedAt = :stamp
        WHERE deleted = 0 AND entryId IN (SELECT id FROM log_entry WHERE babyId = :babyId)
        """,
    )
    suspend fun tombstoneSegmentsForBaby(babyId: String, deviceId: String, stamp: Long)

    @Query(
        """
        UPDATE log_entry SET deleted = 0, deviceId = :deviceId, updatedAt = :stamp
        WHERE babyId = :babyId AND deleted = 1 AND updatedAt = :tombstoneStamp
        """,
    )
    suspend fun restoreForBaby(babyId: String, tombstoneStamp: Long, deviceId: String, stamp: Long)

    @Query(
        """
        UPDATE breast_segment SET deleted = 0, deviceId = :deviceId, updatedAt = :stamp
        WHERE deleted = 1 AND updatedAt = :tombstoneStamp
          AND entryId IN (SELECT id FROM log_entry WHERE babyId = :babyId)
        """,
    )
    suspend fun restoreSegmentsForBaby(babyId: String, tombstoneStamp: Long, deviceId: String, stamp: Long)
}

@Dao
interface GrowthDao {
    @Insert
    suspend fun insert(entry: GrowthEntry)

    @Update
    suspend fun update(entry: GrowthEntry)

    @Query("SELECT * FROM growth_entry WHERE id = :id AND deleted = 0")
    suspend fun getActive(id: String): GrowthEntry?

    @Query("SELECT * FROM growth_entry WHERE babyId = :babyId AND deleted = 0 ORDER BY measuredAt DESC, id DESC")
    fun observe(babyId: String): Flow<List<GrowthEntry>>

    @Query("SELECT COALESCE(MAX(updatedAt), 0) FROM growth_entry WHERE babyId = :babyId AND deleted = 0")
    suspend fun maxStampForBaby(babyId: String): Long

    @Query("UPDATE growth_entry SET deleted = 1, deviceId = :deviceId, updatedAt = :stamp WHERE id = :id AND deleted = 0")
    suspend fun tombstone(id: String, deviceId: String, stamp: Long)

    @Query("UPDATE growth_entry SET deleted = 1, deviceId = :deviceId, updatedAt = :stamp WHERE babyId = :babyId AND deleted = 0")
    suspend fun tombstoneForBaby(babyId: String, deviceId: String, stamp: Long)

    @Query(
        """
        UPDATE growth_entry SET deleted = 0, deviceId = :deviceId, updatedAt = :stamp
        WHERE babyId = :babyId AND deleted = 1 AND updatedAt = :tombstoneStamp
        """,
    )
    suspend fun restoreForBaby(babyId: String, tombstoneStamp: Long, deviceId: String, stamp: Long)
}

/** Hard deletes of expired tombstones. DELETE statements only, so nothing here reads rows. */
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
