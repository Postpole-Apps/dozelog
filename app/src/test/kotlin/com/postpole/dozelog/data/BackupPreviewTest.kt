package com.postpole.dozelog.data

import com.postpole.dozelog.data.db.EntryType
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class BackupPreviewTest {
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

    private suspend fun preview(env: DbEnv, text: String) = repo(env).preview(ByteArrayInputStream(text.toByteArray()))

    private suspend fun ready(env: DbEnv, text: String): BackupPreview =
        (preview(env, text) as PreviewResult.Ready).preview

    private fun day(ms: Long) = Instant.ofEpochMilli(ms).atOffset(ZoneOffset.UTC).toLocalDate()

    @Test fun emptyBackupHasNoCountsAndNoRange() = runBlocking {
        val p = ready(target, export(source))
        assertEquals(emptyList<String>(), p.babyNames)
        assertEquals(0, p.entries)
        assertEquals(0, p.growth)
        assertEquals(null, p.firstEntryDay)
        assertEquals(null, p.lastEntryDay)
        assertEquals(null, p.latestChangeAt)
    }

    @Test fun oneBabyListsItsNameAndCounts() = runBlocking {
        source.db.babyDao().insert(baby("b1", updatedAt = 5).copy(name = "Mia"))
        source.db.logEntryDao().insert(logEntry("e1", "b1", EntryType.BOTTLE, updatedAt = 9))
        source.db.growthDao().insert(growth("g1", "b1", updatedAt = 7))
        val p = ready(target, export(source))
        assertEquals(listOf("Mia"), p.babyNames)
        assertEquals(1, p.entries)
        assertEquals(1, p.growth)
        assertEquals(9L, p.latestChangeAt)
        assertEquals(day(T0), p.firstEntryDay)
        assertEquals(day(T0), p.lastEntryDay)
    }

    @Test fun severalBabiesAreAllListed() = runBlocking {
        source.db.babyDao().insert(baby("b1").copy(name = "Mia"))
        source.db.babyDao().insert(baby("b2").copy(name = "Leo"))
        source.db.babyDao().insert(baby("b3").copy(name = "Zoe"))
        val p = ready(target, export(source))
        assertEquals(setOf("Mia", "Leo", "Zoe"), p.babyNames.toSet())
        assertEquals(3, p.babyNames.size)
    }

    @Test fun entriesAcrossYearsGiveTheFullDateRange() = runBlocking {
        source.db.babyDao().insert(baby("b1"))
        val early = T0 - 800 * DAY
        val late = T0 + 400 * DAY
        source.db.logEntryDao().insert(logEntry("e1", "b1", startAt = early))
        source.db.logEntryDao().insert(logEntry("e2", "b1", startAt = T0))
        source.db.logEntryDao().insert(logEntry("e3", "b1", startAt = late))
        val p = ready(target, export(source))
        assertEquals(3, p.entries)
        assertEquals(day(early), p.firstEntryDay)
        assertEquals(day(late), p.lastEntryDay)
        assertTrue(p.firstEntryDay!!.year < p.lastEntryDay!!.year)
    }

    @Test fun deletedRowsAreNotCounted() = runBlocking {
        source.db.babyDao().insert(baby("b1").copy(name = "Mia"))
        source.db.babyDao().insert(baby("b2", deleted = true).copy(name = "Gone"))
        source.db.logEntryDao().insert(logEntry("e1", "b1"))
        source.db.logEntryDao().insert(logEntry("e2", "b1", startAt = T0 - 30 * DAY, deleted = true))
        source.db.growthDao().insert(growth("g1", "b1"))
        source.db.growthDao().insert(growth("g2", "b1", deleted = true))
        val p = ready(target, export(source))
        assertEquals(listOf("Mia"), p.babyNames)
        assertEquals(1, p.entries)
        assertEquals(1, p.growth)
        assertEquals(day(T0), p.firstEntryDay) // The deleted, older entry does not stretch the range.
    }

    @Test fun activeBabyCountsComeFromTheMergeResult() = runBlocking {
        target.db.babyDao().insert(baby("local-1"))
        target.db.babyDao().insert(baby("shared", updatedAt = 1))
        source.db.babyDao().insert(baby("shared", archived = true, updatedAt = 2)) // Newer: wins, archived.
        source.db.babyDao().insert(baby("new-1"))
        source.db.babyDao().insert(baby("new-2", archived = true))
        val p = ready(target, export(source))
        assertEquals(2, p.activeBabiesNow)
        assertEquals(2, p.activeBabiesAfter) // local-1 and new-1.
    }

    @Test fun previewWritesNothing() = runBlocking {
        source.db.babyDao().insert(baby("b1"))
        source.db.logEntryDao().insert(logEntry("e1", "b1"))
        ready(target, export(source))
        assertTrue(target.db.backupDao().allBabies().isEmpty())
        assertTrue(target.db.backupDao().allEntries().isEmpty())
    }

    @Test fun previewAndRestoreAgreeOnEveryRejection() = runBlocking {
        val good = JSONObject(export(source))
        val cases = mapOf(
            "{ not json" to RestoreFailure.INVALID,
            good.put("appId", "other.app").toString() to RestoreFailure.WRONG_APP,
            JSONObject(export(source)).put("formatVersion", 99).toString() to RestoreFailure.NEWER_FORMAT,
            JSONObject(export(source)).put("formatVersion", 0).toString() to RestoreFailure.INVALID,
            JSONObject(export(source)).apply { remove("babies") }.toString() to RestoreFailure.INVALID,
        )
        for ((text, reason) in cases) {
            assertEquals(PreviewResult.Failed(reason), preview(target, text))
            assertEquals(RestoreResult.Failed(reason), repo(target).restore(ByteArrayInputStream(text.toByteArray())))
        }
        assertTrue(target.db.backupDao().allBabies().isEmpty())
    }

    @Test fun tooLargeFileIsRejected() = runBlocking {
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
        assertEquals(PreviewResult.Failed(RestoreFailure.TOO_LARGE), repo(target).preview(big))
    }

    @Test fun unreadableFileIsRejectedAndReportedOnce() = runBlocking {
        val broken = object : InputStream() {
            override fun read(): Int = throw IOException("disk")
        }
        val errors = mutableListOf<Throwable>()
        val result = repo(target).preview(broken) { errors += it }
        assertEquals(PreviewResult.Failed(RestoreFailure.UNREADABLE), result)
        assertEquals(1, errors.size)
    }

    @Test fun entryDayUsesTheEntrysOwnOffset() = runBlocking {
        source.db.babyDao().insert(baby("b1"))
        // 23:30 UTC on a day is already the next day at +02:00.
        val start = LocalDate.of(2027, 3, 10).atTime(23, 30).toInstant(ZoneOffset.UTC).toEpochMilli()
        source.db.logEntryDao().insert(logEntry("e1", "b1", startAt = start).copy(zoneOffsetMin = 120))
        val p = ready(target, export(source))
        assertEquals(LocalDate.of(2027, 3, 11), p.firstEntryDay)
    }
}
