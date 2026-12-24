package com.postpole.dozelog.data

import android.content.Context
import android.database.sqlite.SQLiteException
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory

/**
 * Builds the app database. Never `fallbackToDestructiveMigration`. A corrupt file is not deleted: see
 * [KeepCorruptFileFactory].
 */
fun buildAppDatabase(context: Context, name: String): AppDatabase =
    Room.databaseBuilder(context, AppDatabase::class.java, name)
        .openHelperFactory(KeepCorruptFileFactory())
        .build()

/**
 * By default Android deletes a database file it finds corrupt and silently opens a new empty one, which would destroy
 * data a backup or a repair could still use. This reports the corruption as an exception instead, so
 * [DatabaseHealth] can show the recovery screen and the file stays where it is.
 */
class KeepCorruptFileFactory(
    private val delegate: SupportSQLiteOpenHelper.Factory = FrameworkSQLiteOpenHelperFactory(),
) : SupportSQLiteOpenHelper.Factory {
    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper {
        val wrapped = SupportSQLiteOpenHelper.Configuration.builder(configuration.context)
            .name(configuration.name)
            .callback(KeepCorruptCallback(configuration.callback))
            .noBackupDirectory(configuration.useNoBackupDirectory)
            .allowDataLossOnRecovery(configuration.allowDataLossOnRecovery)
            .build()
        return delegate.create(wrapped)
    }
}

private class KeepCorruptCallback(private val inner: SupportSQLiteOpenHelper.Callback) :
    SupportSQLiteOpenHelper.Callback(inner.version) {
    override fun onConfigure(db: SupportSQLiteDatabase) = inner.onConfigure(db)
    override fun onCreate(db: SupportSQLiteDatabase) = inner.onCreate(db)
    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) =
        inner.onUpgrade(db, oldVersion, newVersion)
    override fun onDowngrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) =
        inner.onDowngrade(db, oldVersion, newVersion)
    override fun onOpen(db: SupportSQLiteDatabase) = inner.onOpen(db)
    override fun onCorruption(db: SupportSQLiteDatabase) {
        throw SQLiteException("database is corrupt")
    }
}
