package com.postpole.dozelog.data

import com.postpole.dozelog.data.db.PurgeDao
import com.postpole.dozelog.domain.reminder.FeedReminderPolicy
import com.postpole.dozelog.domain.widget.WidgetState
import com.postpole.dozelog.domain.widget.orEmptyOnFailure
import com.postpole.dozelog.telemetry.GuardedTelemetry
import com.postpole.dozelog.telemetry.RecordingSink
import com.postpole.dozelog.telemetry.SanitizedThrowable
import com.postpole.dozelog.telemetry.runGuarded
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

private const val SECRET = "Baby Emma note 120ml /data/user/0/secret.json"

@RunWith(RobolectricTestRunner::class)
class CrashSafetyTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var env: DbEnv
    private val sink = RecordingSink()
    private val telemetry = GuardedTelemetry(sink, debug = false)

    @Before fun setUp() { env = DbEnv(tmp.root) }

    @After fun tearDown() = env.close()

    private fun assertSanitized(t: Throwable) {
        assertTrue(t is SanitizedThrowable)
        var c: Throwable? = t
        while (c != null) {
            assertFalse(c.message.orEmpty().contains("Emma"))
            assertFalse(c.message.orEmpty().contains("120"))
            assertFalse(c.message.orEmpty().contains("/data"))
            c = c.cause
        }
        assertEquals(IllegalStateException::class.java.name, t.message)
    }

    // --- start-up ---

    @Test
    fun failingAdsAndBillingInitCompleteAndEachReportsOneSanitizedNonFatal() {
        var laterStepRan = false
        telemetry.runGuarded { throw IllegalStateException(SECRET) } // billing connect
        telemetry.runGuarded { throw IllegalStateException(SECRET) } // ads consent
        telemetry.runGuarded { laterStepRan = true }
        assertTrue("later steps still run", laterStepRan)
        assertEquals(2, sink.nonFatals.size)
        sink.nonFatals.forEach(::assertSanitized)
    }

    @Test
    fun cancellationIsNeverSwallowed() {
        var thrown: Throwable? = null
        try {
            telemetry.runGuarded { throw CancellationException("stop") }
        } catch (e: CancellationException) {
            thrown = e
        }
        assertNotNull(thrown)
        assertTrue(sink.nonFatals.isEmpty())
    }

    @Test
    fun aFailingSinkNeverEscapes() {
        val broken = object : com.postpole.dozelog.telemetry.Telemetry by telemetry {
            override fun recordNonFatal(t: Throwable) = throw IllegalStateException("sink down")
        }
        assertNull(broken.runGuarded { throw IllegalStateException(SECRET) })
    }

    // --- widget ---

    @Test
    fun aFailedReadRendersTheEmptyWidgetStateAndReportsOnce() = runBlocking {
        val reported = mutableListOf<Throwable>()
        val failing: Flow<WidgetState> = flow { throw IllegalStateException(SECRET) }
        val states = failing.orEmptyOnFailure { reported += SanitizedThrowable.of(it) }.toList()
        assertEquals(listOf<WidgetState>(WidgetState.NoBaby), states)
        assertEquals(1, reported.size)
        assertSanitized(reported.single())
    }

    @Test
    fun widgetFailureNeverSwallowsCancellation() = runBlocking {
        val failing: Flow<WidgetState> = flow { throw CancellationException("x") }
        var thrown = false
        try {
            failing.orEmptyOnFailure { }.toList()
        } catch (_: CancellationException) {
            thrown = true
        }
        assertTrue(thrown)
    }

    // --- feed reminder ---

    @Test
    fun reminderNotifiesOnlyWhenEnabledPermittedAndBabyActive() {
        assertTrue(FeedReminderPolicy.shouldNotify(enabled = true, permitted = true, babyActive = true))
        assertFalse("setting off", FeedReminderPolicy.shouldNotify(false, true, true))
        assertFalse("permission denied", FeedReminderPolicy.shouldNotify(true, false, true))
        assertFalse("baby deleted", FeedReminderPolicy.shouldNotify(true, true, false))
    }

    // --- purge ---

    private class FailingPurgeDao(private val real: PurgeDao) : PurgeDao by real {
        override suspend fun purgeBabies(cutoff: Long): Int = throw IllegalStateException(SECRET)
    }

    @Test
    fun aFailingPurgeIsReportedOnceDeletesNothingAndRetriesNextRun() = runBlocking {
        val now = T0
        env.db.babyDao().insert(baby()) // live parent of the tombstoned entry
        env.db.babyDao().insert(baby("old", updatedAt = now - 40 * DAY, deleted = true))
        env.db.logEntryDao().insert(
            logEntry("e-old", type = com.postpole.dozelog.data.db.EntryType.BREAST, updatedAt = now - 40 * DAY, deleted = true),
        )
        val failing = PurgeJob(FailingPurgeDao(env.db.purgeDao()), env.transactor, env.settingsStore)

        assertFalse(failing.runSafely(Instant.ofEpochMilli(now), telemetry))

        assertEquals(1, sink.nonFatals.size)
        assertSanitized(sink.nonFatals.single())
        assertNotNull("rolled back, nothing half-deleted", env.db.babyDao().getById("old"))
        assertNotNull(env.db.logEntryDao().getById("e-old"))

        // The failed run did not stamp "last purge", so the next run is due and succeeds.
        assertTrue(env.purge.runSafely(Instant.ofEpochMilli(now), telemetry))
        assertNull(env.db.babyDao().getById("old"))
        assertEquals(1, sink.nonFatals.size)
    }
}
