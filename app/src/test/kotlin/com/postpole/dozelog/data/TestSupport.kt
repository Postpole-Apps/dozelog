package com.postpole.dozelog.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.data.db.BreastSegment
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.GrowthEntry
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.data.id.DeviceIdProvider
import com.postpole.dozelog.telemetry.NoOpTelemetry
import com.postpole.dozelog.telemetry.Telemetry
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** A clock the test moves by hand. */
class MutableClock(var nowMs: Long, private val zone: ZoneId = ZoneOffset.UTC) : Clock() {
    override fun getZone(): ZoneId = zone
    override fun withZone(zone: ZoneId): Clock = MutableClock(nowMs, zone)
    override fun instant(): Instant = Instant.ofEpochMilli(nowMs)
}

const val T0 = 1_800_000_000_000L
const val MIN = 60_000L
const val HOUR = 60 * MIN
const val DAY = 24 * HOUR

fun baby(id: String = "baby-1", archived: Boolean = false, updatedAt: Long = 0, deleted: Boolean = false) = Baby(
    id = id, name = "Test", birthDate = null, colorTag = 0, archived = archived,
    createdAt = 1, updatedAt = updatedAt, deviceId = "d", deleted = deleted,
)

fun logEntry(
    id: String,
    babyId: String = "baby-1",
    type: EntryType = EntryType.BOTTLE,
    startAt: Long = T0,
    endAt: Long? = startAt,
    amountMl: Double? = null,
    updatedAt: Long = 0,
    deleted: Boolean = false,
) = LogEntry(
    id = id, babyId = babyId, type = type, startAt = startAt, endAt = endAt, zoneOffsetMin = 0,
    bottleContent = null, amountMl = amountMl, pumpLeftMl = null, pumpRightMl = null, pumpMode = null,
    diaperKind = null, sleepPlace = null, solidsText = null, solidsAmount = null, solidsUnit = null,
    note = null, pausedMs = 0, createdAt = 1, updatedAt = updatedAt, deviceId = "d", deleted = deleted,
)

fun segment(id: String, entryId: String, side: Side, startAt: Long, endAt: Long?, updatedAt: Long = 0, deleted: Boolean = false) =
    BreastSegment(
        id = id, entryId = entryId, side = side, startAt = startAt, endAt = endAt,
        createdAt = 1, updatedAt = updatedAt, deviceId = "d", deleted = deleted,
    )

fun growth(id: String, babyId: String = "baby-1", updatedAt: Long = 0, deleted: Boolean = false) = GrowthEntry(
    id = id, babyId = babyId, measuredAt = T0, weightG = 3500.0, lengthMm = 500.0, headMm = 350.0, note = null,
    createdAt = 1, updatedAt = updatedAt, deviceId = "d", deleted = deleted,
)

/** In-memory Room, real DataStores in [dir], and the repositories wired to an injected clock. */
class DbEnv(dir: File, startMs: Long = T0) : AutoCloseable {
    val clock = MutableClock(startMs)
    val db: AppDatabase = Room
        .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val settingsStore: DataStore<Preferences> =
        PreferenceDataStoreFactory.create(scope = scope) { File(dir, "settings.preferences_pb") }
    private val deviceStore: DataStore<Preferences> =
        PreferenceDataStoreFactory.create(scope = scope) { File(dir, "device_identity.preferences_pb") }

    val transactor = Transactor(db)
    val deviceIds = DeviceIdProvider(deviceStore)
    val babies = BabyRepository(
        db.babyDao(), db.logEntryDao(), db.breastSegmentDao(), db.growthDao(), transactor, deviceIds, clock,
    )
    val entries = EntryRepository(db.logEntryDao(), db.breastSegmentDao(), transactor, deviceIds, clock)
    val growthRepo = GrowthRepository(db.growthDao(), transactor, deviceIds, clock)
    val purge = PurgeJob(db.purgeDao(), transactor, settingsStore)

    /** A timer repository over this database, reporting to [telemetry]. */
    fun timerRepo(telemetry: Telemetry = NoOpTelemetry, zone: ZoneId = ZoneOffset.UTC, seed: Int = 1) =
        TimerRepository(db.logEntryDao(), db.breastSegmentDao(), entries, settingsStore, telemetry, clock, zone, Random(seed))

    val timers = timerRepo()

    override fun close() {
        db.close()
        scope.cancel()
    }
}
