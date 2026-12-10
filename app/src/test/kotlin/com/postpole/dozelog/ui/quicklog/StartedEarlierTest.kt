package com.postpole.dozelog.ui.quicklog

import com.postpole.dozelog.ads.until
import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.db.DiaperKind
import com.postpole.dozelog.domain.quicklog.StartTime
import com.postpole.dozelog.ui.today.TodayHarness
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class StartedEarlierTest {
    @get:Rule val tmp = TemporaryFolder()

    private var harness: TodayHarness? = null

    @After fun tearDown() = harness?.close() ?: Unit

    private val now = Instant.ofEpochMilli(T0)

    @Test
    fun minusTenSetsStartAtToTenMinutesAgo() {
        assertEquals(now.minusSeconds(600), StartTime.MinutesAgo(10).resolve(now, ZoneOffset.UTC))
        assertEquals(now, StartTime.Now.resolve(now, ZoneOffset.UTC))
    }

    @Test
    fun savedEntryUsesTheChosenStart() {
        val h = TodayHarness(tmp.newFolder()).also { harness = it }
        h.addBaby()
        runBlocking { until { h.vm.state.value.baby != null } }
        h.vm.saveDiaper(DiaperKind.WET, StartTime.MinutesAgo(10), null)
        runBlocking { until { h.allEntries().isNotEmpty() } }
        assertEquals(T0 - 10 * MIN, h.allEntries().single().startAt)
    }

    @Test
    fun custom2350At0005MeansYesterday() {
        val nowAt0005 = Instant.parse("2027-01-15T00:05:00Z")
        assertEquals(
            Instant.parse("2027-01-14T23:50:00Z"),
            StartTime.Custom(LocalTime.of(23, 50)).resolve(nowAt0005, ZoneOffset.UTC),
        )
    }

    @Test
    fun customTimeEarlierTodayStaysToday() {
        val nowAt0805 = Instant.parse("2027-01-15T08:05:00Z")
        assertEquals(
            Instant.parse("2027-01-15T07:50:00Z"),
            StartTime.Custom(LocalTime.of(7, 50)).resolve(nowAt0805, ZoneOffset.UTC),
        )
    }

    @Test
    fun customTimeEqualToNowIsNow() {
        val nowAt0805 = Instant.parse("2027-01-15T08:05:00Z")
        assertEquals(nowAt0805, StartTime.Custom(LocalTime.of(8, 5)).resolve(nowAt0805, ZoneOffset.UTC))
    }
}
