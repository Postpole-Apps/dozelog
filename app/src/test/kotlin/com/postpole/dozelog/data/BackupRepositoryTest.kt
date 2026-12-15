package com.postpole.dozelog.data

import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.domain.units.LengthUnit
import com.postpole.dozelog.domain.units.UnitPrefs
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.domain.units.WeightUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream

@RunWith(RobolectricTestRunner::class)
class BackupRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var source: DbEnv
    private lateinit var target: DbEnv

    @Before fun setUp() {
        source = DbEnv(tmp.newFolder("source"))
        target = DbEnv(tmp.newFolder("target"))
    }

    @After fun tearDown() {
        source.close()
        target.close()
    }

    private fun repo(env: DbEnv) = BackupRepository(
        env.db.backupDao(), env.db.babyDao(), env.db.logEntryDao(), env.db.breastSegmentDao(),
        env.db.growthDao(), env.transactor, SettingsRepository(env.settingsStore),
    )

    private suspend fun export(env: DbEnv): String =
        ByteArrayOutputStream().also { repo(env).export(it) }.toString(Charsets.UTF_8)

    private suspend fun restore(env: DbEnv, text: String) = repo(env).restore(ByteArrayInputStream(text.toByteArray()))

    private suspend fun seed(env: DbEnv) {
        env.db.babyDao().insert(baby("b1", updatedAt = 10))
        env.db.babyDao().insert(baby("b2", updatedAt = 11, deleted = true))
        env.db.logEntryDao().insert(logEntry("e1", "b1", EntryType.BREAST, endAt = null, updatedAt = 12))
        env.db.logEntryDao().insert(logEntry("e2", "b1", EntryType.BOTTLE, amountMl = 120.5, updatedAt = 13, deleted = true))
        env.db.breastSegmentDao().insert(segment("s1", "e1", Side.LEFT, T0, null, updatedAt = 14))
        env.db.breastSegmentDao().insert(segment("s2", "e1", Side.RIGHT, T0 + MIN, T0 + 2 * MIN, updatedAt = 15, deleted = true))
        env.db.growthDao().insert(growth("g1", "b1", updatedAt = 16))
        env.db.growthDao().insert(growth("g2", "b1", updatedAt = 17, deleted = true))
        SettingsRepository(env.settingsStore).apply {
            setUnits(UnitPrefs(VolumeUnit.entries.last(), WeightUnit.LB_OZ, LengthUnit.IN))
            setThemeMode(ThemeMode.DARK)
            setDynamicColor(true)
            setDefaultCurrency("EUR")
        }
    }

    private fun root(text: String) = JSONObject(text)

    private fun assertRejected(reason: RestoreFailure, result: RestoreResult) {
        assertEquals(RestoreResult.Failed(reason), result)
    }

    private suspend fun assertTargetEmpty() {
        assertTrue(target.db.backupDao().allBabies().isEmpty())
        assertTrue(target.db.backupDao().allEntries().isEmpty())
    }

    @Test
    fun roundTripReproducesEveryTableAndTheSettings() = runBlocking {
        seed(source)
        val result = restore(target, export(source))

        assertEquals(RestoreResult.Success(2, 2, 2, 2), result)
        assertEquals(source.db.backupDao().allBabies(), target.db.backupDao().allBabies())
        assertEquals(source.db.backupDao().allEntries(), target.db.backupDao().allEntries())
        assertEquals(source.db.backupDao().allSegments(), target.db.backupDao().allSegments())
        assertEquals(source.db.backupDao().allGrowth(), target.db.backupDao().allGrowth())

        val s = SettingsRepository(target.settingsStore)
        assertEquals(VolumeUnit.entries.last(), s.volumeUnit.first())
        assertEquals(WeightUnit.LB_OZ, s.weightUnit.first())
        assertEquals(LengthUnit.IN, s.lengthUnit.first())
        assertEquals(ThemeMode.DARK, s.themeMode.first())
        assertTrue(s.dynamicColor.first())
        assertEquals("EUR", s.defaultCurrency.first())
    }

    @Test
    fun exportCarriesFormatVersionAndAppId() = runBlocking {
        seed(source)
        val json = root(export(source))
        assertEquals(1, json.getInt("formatVersion"))
        assertEquals("com.postpole.dozelog", json.getString("appId"))
    }

    @Test
    fun malformedJsonIsRejectedAndChangesNothing() = runBlocking {
        assertRejected(RestoreFailure.INVALID, restore(target, "{ not json"))
        assertRejected(RestoreFailure.INVALID, restore(target, ""))
        assertTargetEmpty()
    }

    @Test
    fun wrongAppIdIsRejected() = runBlocking {
        seed(source)
        val json = root(export(source)).put("appId", "com.other.app")
        assertRejected(RestoreFailure.WRONG_APP, restore(target, json.toString()))
        assertTargetEmpty()
    }

    @Test
    fun newerFormatIsRejected() = runBlocking {
        seed(source)
        val json = root(export(source)).put("formatVersion", 2)
        assertRejected(RestoreFailure.NEWER_FORMAT, restore(target, json.toString()))
        assertTargetEmpty()
    }

    @Test
    fun oversizedFileIsRejected() = runBlocking {
        val big = object : InputStream() {
            private var left = BackupRepository.MAX_BYTES + 1
            override fun read(): Int = if (left-- > 0) ' '.code else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (left <= 0) return -1
                val n = minOf(len.toLong(), left).toInt()
                b.fill(' '.code.toByte(), off, off + n)
                left -= n
                return n
            }
        }
        assertRejected(RestoreFailure.TOO_LARGE, repo(target).restore(big))
        assertTargetEmpty()
    }

    @Test
    fun aBadRowAnywhereInTheFileWritesNothing() = runBlocking {
        seed(source)
        val json = root(export(source))
        // The last table is bad (unknown parent), after valid babies and entries.
        json.getJSONArray("growth").getJSONObject(0).put("babyId", "missing")
        assertRejected(RestoreFailure.INVALID, restore(target, json.toString()))
        assertTargetEmpty()

        val badEnum = root(export(source))
        badEnum.getJSONArray("entries").getJSONObject(0).put("type", "NOPE")
        assertRejected(RestoreFailure.INVALID, restore(target, badEnum.toString()))
        assertTargetEmpty()
    }

    @Test
    fun rejectedRestoreLeavesExistingDataAlone() = runBlocking {
        seed(target)
        val before = target.db.backupDao().allBabies()
        assertRejected(RestoreFailure.INVALID, restore(target, "[]"))
        assertEquals(before, target.db.backupDao().allBabies())
    }

    @Test
    fun mergeKeepsTheRowWithTheNewerUpdatedAt() = runBlocking {
        // The device has b1 (updatedAt 10) and e1 (updatedAt 50); the file has b1 at 20 and e1 at 5.
        target.db.babyDao().insert(baby("b1", updatedAt = 10))
        target.db.logEntryDao().insert(logEntry("e1", "b1", amountMl = 99.0, updatedAt = 50))
        source.db.babyDao().insert(baby("b1", updatedAt = 20).copy(name = "Renamed"))
        source.db.logEntryDao().insert(logEntry("e1", "b1", amountMl = 1.0, updatedAt = 5))
        source.db.logEntryDao().insert(logEntry("e3", "b1", updatedAt = 6))

        assertTrue(restore(target, export(source)) is RestoreResult.Success)

        assertEquals("Renamed", target.db.babyDao().getById("b1")?.name)
        assertEquals(99.0, target.db.logEntryDao().getById("e1")?.amountMl)
        assertEquals(6L, target.db.logEntryDao().getById("e3")?.updatedAt)
    }

    @Test
    fun aNewerTombstoneInTheFileDeletesTheLocalRow() = runBlocking {
        target.db.babyDao().insert(baby("b1", updatedAt = 10))
        source.db.babyDao().insert(baby("b1", updatedAt = 20, deleted = true))
        restore(target, export(source))
        assertEquals(true, target.db.babyDao().getById("b1")?.deleted)
    }

    @Test
    fun restoringTwiceIsHarmless() = runBlocking {
        seed(source)
        val text = export(source)
        restore(target, text)
        assertTrue(restore(target, text) is RestoreResult.Success)
        assertEquals(source.db.backupDao().allEntries(), target.db.backupDao().allEntries())
        assertNull(target.db.babyDao().getById("nope"))
    }
}
