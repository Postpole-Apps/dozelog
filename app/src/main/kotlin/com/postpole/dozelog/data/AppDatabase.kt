package com.postpole.dozelog.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.data.db.BabyDao
import com.postpole.dozelog.data.db.BreastSegment
import com.postpole.dozelog.data.db.Converters
import com.postpole.dozelog.data.db.CustomType
import com.postpole.dozelog.data.db.EntryDao
import com.postpole.dozelog.data.db.GrowthDao
import com.postpole.dozelog.data.db.GrowthEntry
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.data.db.PurgeDao

const val DATABASE_NAME = "dozelog.db"

@Database(
    entities = [Baby::class, LogEntry::class, BreastSegment::class, GrowthEntry::class, CustomType::class],
    version = 1,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun babyDao(): BabyDao
    abstract fun entryDao(): EntryDao
    abstract fun growthDao(): GrowthDao
    abstract fun purgeDao(): PurgeDao
}
