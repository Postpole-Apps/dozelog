package com.postpole.dozelog.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.postpole.dozelog.telemetry.GuardedTelemetry
import com.postpole.dozelog.telemetry.RecordingSink
import com.postpole.dozelog.telemetry.SanitizedThrowable
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class DatabaseHealthTest {
    @get:Rule val tmp = TemporaryFolder()
    private val sink = RecordingSink()
    private lateinit var file: File
    private lateinit var db: AppDatabase
    private lateinit var health: DatabaseHealth

    @Before fun setUp() {
        file = File(tmp.root, "dozelog.db")
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = buildAppDatabase(context, file.absolutePath)
        health = DatabaseHealth(db, file, GuardedTelemetry(sink, debug = false))
    }

    @After fun tearDown() {
        runCatching { db.close() }
    }

    private fun garbage() = ByteArray(4096) { (it * 31 + 7).toByte() }

    @Test fun healthyDatabaseGivesTheNormalState() = runBlocking {
        assertTrue(health.check())
        assertEquals(DatabaseState.HEALTHY, health.state.value)
        assertTrue(sink.nonFatals.isEmpty())
    }

    @Test fun existingHealthyDatabaseIsStillHealthyOnTheNextLaunch() = runBlocking {
        assertTrue(health.check())
        db.close()
        assertTrue(health.check())
        assertEquals(DatabaseState.HEALTHY, health.state.value)
    }

    @Test fun corruptFileGivesTheRecoveryState() = runBlocking {
        file.writeBytes(garbage())
        assertFalse(health.check())
        assertEquals(DatabaseState.UNREADABLE, health.state.value)
        assertEquals(1, sink.nonFatals.size)
        // Android's default would delete the corrupt file and open an empty one; it must stay as it was.
        assertArrayEquals(garbage(), file.readBytes())
    }

    @Test fun zeroByteFileGivesTheRecoveryState() = runBlocking {
        file.writeBytes(ByteArray(0))
        assertFalse(health.check())
        assertEquals(DatabaseState.UNREADABLE, health.state.value)
    }

    @Test fun readOnlyDatabaseGivesTheRecoveryState() = runBlocking {
        assertTrue(health.check())
        db.close()
        file.setReadOnly()
        File(file.path + "-wal").setReadOnly()
        File(file.path + "-shm").setReadOnly()
        tmp.root.setReadOnly()
        try {
            assumeFalse("running as a user that ignores file permissions", file.canWrite())
            assertFalse(health.check())
            assertEquals(DatabaseState.UNREADABLE, health.state.value)
        } finally {
            tmp.root.setWritable(true)
        }
    }

    @Test fun failureIsReportedOnceAndCarriesNoPathOrText() = runBlocking {
        file.writeBytes(garbage())
        health.check()
        health.check()
        assertEquals(1, sink.nonFatals.size)
        var t: Throwable? = sink.nonFatals.single()
        assertTrue(t is SanitizedThrowable)
        while (t != null) {
            val msg = t.message.orEmpty()
            assertFalse(msg.contains(tmp.root.path))
            assertFalse(msg.contains("dozelog.db"))
            assertFalse(msg.contains(" ")) // a class name, never free text
            t = t.cause
        }
    }

    @Test fun startFreshKeepsTheOriginalBytesAndCreatesAnEmptyDatabase() = runBlocking {
        val bytes = garbage()
        file.writeBytes(bytes)
        assertFalse(health.check())

        assertNotNull(health.quarantine())
        val broken = File(tmp.root, "dozelog.db.broken")
        assertTrue(broken.exists())
        assertArrayEquals(bytes, broken.readBytes())
        assertFalse(file.exists())

        assertTrue(health.check())
        assertEquals(DatabaseState.HEALTHY, health.state.value)
        assertTrue(file.length() > 0)
        assertEquals(0, db.openHelper.writableDatabase.query("SELECT COUNT(*) FROM baby").use { it.moveToFirst(); it.getInt(0) })
        assertArrayEquals(bytes, broken.readBytes())
    }

    @Test fun anEarlierBrokenCopyIsNeverOverwritten() = runBlocking {
        val first = garbage()
        File(tmp.root, "dozelog.db.broken").writeBytes(first)
        val second = ByteArray(100) { 9 }
        file.writeBytes(second)

        assertNotNull(health.quarantine())

        assertArrayEquals(first, File(tmp.root, "dozelog.db.broken").readBytes())
        assertArrayEquals(second, File(tmp.root, "dozelog.db.broken.1").readBytes())
    }

    @Test fun rollbackPutsTheOriginalFileBack() = runBlocking {
        val bytes = garbage()
        file.writeBytes(bytes)
        val q = health.quarantine()
        assertNotNull(q)
        assertTrue(health.check()) // an empty database now exists
        health.rollback(q!!)

        assertArrayEquals(bytes, file.readBytes())
        assertFalse(File(tmp.root, "dozelog.db.broken").exists())
        assertEquals(DatabaseState.UNREADABLE, health.state.value)
    }

    @Test fun quarantineOfNothingIsAnEmptyMove() = runBlocking {
        val q = health.quarantine()
        assertNotNull(q)
        assertNull(File(tmp.root, "dozelog.db.broken").takeIf { it.exists() })
    }
}
