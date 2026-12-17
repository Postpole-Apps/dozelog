package com.postpole.dozelog.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.data.db.BabyDao
import com.postpole.dozelog.data.db.BackupDao
import com.postpole.dozelog.data.db.BreastSegment
import com.postpole.dozelog.data.db.BreastSegmentDao
import com.postpole.dozelog.data.db.Converters
import com.postpole.dozelog.data.db.CustomType
import com.postpole.dozelog.data.db.GrowthDao
import com.postpole.dozelog.data.db.GrowthEntry
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.data.db.LogEntryDao
import com.postpole.dozelog.data.db.PurgeDao
import com.postpole.dozelog.data.db.WipeDao

/** Database file `dozelog.db`. No build has shipped, so v1 is the baseline: no migrations yet. */
@Database(
    entities = [Baby::class, LogEntry::class, BreastSegment::class, GrowthEntry::class, CustomType::class],
    version = 1,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun babyDao(): BabyDao
    abstract fun logEntryDao(): LogEntryDao
    abstract fun breastSegmentDao(): BreastSegmentDao
    abstract fun growthDao(): GrowthDao
    abstract fun purgeDao(): PurgeDao
    abstract fun backupDao(): BackupDao
    abstract fun wipeDao(): WipeDao
}
