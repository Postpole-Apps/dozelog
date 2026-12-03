package com.postpole.dozelog.data

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.data.db.BreastSegment
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.GrowthEntry
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.data.id.DeviceIdProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** A clock the test moves by hand (forwards or backwards). */
class MutableClock(var millis: Long) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId?): Clock = this
    override fun instant(): Instant = Instant.ofEpochMilli(millis)
    override fun millis(): Long = millis
}

/** In-memory Room plus real repositories on an injected clock. Call [close] when done. */
class DbFixture(tmp: File, val clock: MutableClock = MutableClock(START)) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val db: AppDatabase = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        AppDatabase::class.java,
    ).allowMainThreadQueries().build()
    val settings = PreferenceDataStoreFactory.create(scope = scope) { File(tmp, "settings.preferences_pb") }
    val deviceIds = DeviceIdProvider(
        PreferenceDataStoreFactory.create(scope = scope) { File(tmp, "device_identity.preferences_pb") },
    )
    val transactor = Transactor(db)
    val babies = BabyRepository(db.babyDao(), db.entryDao(), db.growthDao(), transactor, deviceIds, clock)
    val entries = EntryRepository(db.entryDao(), transactor, deviceIds, clock)
    val growth = GrowthRepository(db.growthDao(), transactor, deviceIds, clock)
    val purge = PurgeJob(db.purgeDao(), transactor, settings)

    fun close() {
        db.close()
        scope.cancel()
    }

    /** Reads one INTEGER column straight from SQLite, deleted rows included. */
    fun longs(sql: String): List<Long> =
        db.openHelper.readableDatabase.query(sql).use { c ->
            buildList { while (c.moveToNext()) add(c.getLong(0)) }
        }

    companion object {
        const val START = 1_700_000_000_000L
    }
}

fun newBaby(id: String) =
    Baby(id = id, name = "B", birthDate = null, colorTag = 0, createdAt = 0, updatedAt = 0, deviceId = "")

fun newEntry(
    id: String,
    babyId: String,
    type: EntryType = EntryType.BOTTLE,
    startAt: Long = DbFixture.START,
    endAt: Long? = startAt,
) = LogEntry(
    id = id, babyId = babyId, type = type, startAt = startAt, endAt = endAt, zoneOffsetMin = 0,
    bottleContent = null, amountMl = null, pumpLeftMl = null, pumpRightMl = null, pumpMode = null,
    diaperKind = null, sleepPlace = null, solidsText = null, solidsAmount = null, solidsUnit = null,
    note = null, createdAt = 0, updatedAt = 0, deviceId = "",
)

fun newSegment(id: String, entryId: String, side: Side = Side.LEFT, startAt: Long = 0, endAt: Long? = 1) =
    BreastSegment(id = id, entryId = entryId, side = side, startAt = startAt, endAt = endAt, createdAt = 0, updatedAt = 0, deviceId = "")

fun newGrowth(id: String, babyId: String) =
    GrowthEntry(
        id = id, babyId = babyId, measuredAt = DbFixture.START, weightG = 3500.0, lengthMm = null,
        headMm = null, note = null, createdAt = 0, updatedAt = 0, deviceId = "",
    )
