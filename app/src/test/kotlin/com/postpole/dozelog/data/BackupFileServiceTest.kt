package com.postpole.dozelog.data

import android.net.Uri
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.telemetry.GuardedTelemetry
import com.postpole.dozelog.telemetry.TelemetrySink
import kotlinx.coroutines.runBlocking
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
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

@RunWith(RobolectricTestRunner::class)
class BackupFileServiceTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var env: DbEnv
    private val uri: Uri = Uri.parse("content://example/backup.json")

    private class RecordingSink : TelemetrySink {
        val nonFatals = mutableListOf<Throwable>()
        var events = 0
        override fun event(name: String, params: Map<String, Any>) { events++ }
        override fun userProperty(name: String, value: String) = Unit
        override fun crashKey(key: String, value: Any) = Unit
        override fun breadcrumb(line: String) = Unit
        override fun nonFatal(t: Throwable) { nonFatals += t }
    }

    private class FakeStreams(
        var output: () -> OutputStream? = { ByteArrayOutputStream() },
        var input: () -> InputStream? = { ByteArrayInputStream(ByteArray(0)) },
    ) : BackupStreams {
        var discarded = 0
        var opened = 0
        override fun openOutput(uri: Uri): OutputStream? = output().also { opened++ }
        override fun openInput(uri: Uri): InputStream? = input().also { opened++ }
        override fun discard(uri: Uri) { discarded++ }
    }

    private val sink = RecordingSink()

    @Before fun setUp() { env = DbEnv(tmp.newFolder("db")) }
    @After fun tearDown() { env.close() }

    private fun service(streams: BackupStreams) = BackupFileService(
        BackupRepository(
            env.db.backupDao(), env.db.babyDao(), env.db.logEntryDao(), env.db.breastSegmentDao(),
            env.db.growthDao(), env.transactor, SettingsRepository(env.settingsStore),
        ),
        streams,
        GuardedTelemetry(sink, debug = false),
        SettingsRepository(env.settingsStore),
        env.clock,
    )

    private class FailingOut(
        private val onWrite: Throwable? = null,
        private val onClose: Throwable? = null,
    ) : OutputStream() {
        override fun write(b: Int) { onWrite?.let { throw it } }
        override fun write(b: ByteArray, off: Int, len: Int) { onWrite?.let { throw it } }
        override fun close() { onClose?.let { throw it } }
    }

    @Test fun cancelledPickerIsNeitherAnErrorNorReported() = runBlocking {
        val streams = FakeStreams()
        val svc = service(streams)
        assertEquals(BackupOutcome.CANCELLED, svc.backUp(null))
        assertNull(svc.restore(null))
        assertEquals(0, streams.opened)
        assertEquals(0, streams.discarded)
        assertTrue(sink.nonFatals.isEmpty())
        assertEquals(0, sink.events)
    }

    @Test fun writeFailureFailsRemovesThePartialFileAndReportsOnlyTheClass() = runBlocking {
        val streams = FakeStreams(output = { FailingOut(onWrite = IOException("note: secret feed at /sdcard/Baby Ada")) })
        env.db.babyDao().insert(baby("b1", updatedAt = 1))

        assertEquals(BackupOutcome.FAILED, service(streams).backUp(uri))

        assertEquals(1, streams.discarded)
        assertEquals(1, sink.nonFatals.size)
        assertNoFreeText(sink.nonFatals.single(), IOException::class.java.name)
    }

    @Test fun closeFailureFailsAndRemovesThePartialFile() = runBlocking {
        val streams = FakeStreams(output = { FailingOut(onClose = IOException("closed by provider")) })
        assertEquals(BackupOutcome.FAILED, service(streams).backUp(uri))
        assertEquals(1, streams.discarded)
        assertEquals(1, sink.nonFatals.size)
    }

    @Test fun revokedDestinationFailsWithoutThrowing() = runBlocking {
        val streams = FakeStreams(output = { throw SecurityException("Permission Denial: /storage/Ada") })
        assertEquals(BackupOutcome.FAILED, service(streams).backUp(uri))
        assertEquals(1, streams.discarded)
        assertNoFreeText(sink.nonFatals.single(), SecurityException::class.java.name)
    }

    @Test fun providerThatReturnsNoStreamFails() = runBlocking {
        assertEquals(BackupOutcome.FAILED, service(FakeStreams(output = { null })).backUp(uri))
    }

    @Test fun successWritesAndReportsNothing() = runBlocking {
        val out = ByteArrayOutputStream()
        val streams = FakeStreams(output = { out })
        assertEquals(BackupOutcome.DONE, service(streams).backUp(uri))
        assertTrue(out.toString(Charsets.UTF_8).startsWith("{\"formatVersion\":1"))
        assertEquals(0, streams.discarded)
        assertTrue(sink.nonFatals.isEmpty())
    }

    private class ThrowingIn(private val t: Throwable) : InputStream() {
        override fun read(): Int = throw t
        override fun read(b: ByteArray, off: Int, len: Int): Int = throw t
    }

    @Test fun readFailureDuringRestoreChangesNothingAndIsReported() = runBlocking {
        val streams = FakeStreams(input = { ThrowingIn(IOException("disk Ada")) })
        assertEquals(RestoreResult.Failed(RestoreFailure.UNREADABLE), service(streams).restore(uri))
        assertTrue(env.db.backupDao().allBabies().isEmpty())
        assertNoFreeText(sink.nonFatals.single(), IOException::class.java.name)
    }

    @Test fun securityExceptionDuringRestoreIsReportedNotThrown() = runBlocking {
        val streams = FakeStreams(input = { throw SecurityException("no access to /Download/Ada.json") })
        assertEquals(RestoreResult.Failed(RestoreFailure.UNREADABLE), service(streams).restore(uri))
        assertNoFreeText(sink.nonFatals.single(), SecurityException::class.java.name)
    }

    @Test fun outOfMemoryDuringRestoreIsAnErrorResult() = runBlocking {
        val streams = FakeStreams(input = { ThrowingIn(OutOfMemoryError("Failed to allocate 40MB for Ada")) })
        assertEquals(RestoreResult.Failed(RestoreFailure.TOO_LARGE), service(streams).restore(uri))
        assertEquals(1, sink.nonFatals.size)
    }

    @Test fun anInvalidFileIsRejectedWithoutATelemetryReport() = runBlocking {
        val streams = FakeStreams(input = { ByteArrayInputStream("{ not json".toByteArray()) })
        assertEquals(RestoreResult.Failed(RestoreFailure.INVALID), service(streams).restore(uri))
        assertTrue(sink.nonFatals.isEmpty())
    }

    @Test fun aValidBackupRoundTripsThroughTheService() = runBlocking {
        env.db.babyDao().insert(baby("b1", updatedAt = 10))
        env.db.logEntryDao().insert(logEntry("e1", "b1", EntryType.BOTTLE, amountMl = 90.0, updatedAt = 11))
        val out = ByteArrayOutputStream()
        service(FakeStreams(output = { out })).backUp(uri)

        val other = DbEnv(tmp.newFolder("other"))
        try {
            val repo = BackupRepository(
                other.db.backupDao(), other.db.babyDao(), other.db.logEntryDao(), other.db.breastSegmentDao(),
                other.db.growthDao(), other.transactor, SettingsRepository(other.settingsStore),
            )
            val streams = FakeStreams(input = { ByteArrayInputStream(out.toByteArray()) })
            val result = BackupFileService(
                repo, streams, GuardedTelemetry(sink, debug = false), SettingsRepository(env.settingsStore), env.clock,
            ).restore(uri)
            assertEquals(RestoreResult.Success(1, 1, 0, 0), result)
        } finally {
            other.close()
        }
    }

    /** What reaches Crashlytics carries the class name only: no message, no free text anywhere in the chain. */
    private fun assertNoFreeText(t: Throwable, className: String) {
        var cur: Throwable? = t
        while (cur != null) {
            val m = cur.message.orEmpty()
            assertTrue("unexpected text: $m", m.isEmpty() || m.startsWith("java.") || m.startsWith("kotlin."))
            cur = cur.cause
        }
        assertEquals(className, t.message)
    }
}
