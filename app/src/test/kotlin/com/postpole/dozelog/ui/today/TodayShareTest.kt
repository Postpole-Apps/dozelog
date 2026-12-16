package com.postpole.dozelog.ui.today

import com.postpole.dozelog.ads.until
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.CopyOnWriteArrayList

/** T0 is 2027-01-15 08:00 UTC; the fixed zone is UTC. */
@RunWith(RobolectricTestRunner::class)
class TodayShareTest {
    @get:Rule val tmp = TemporaryFolder()

    private var harness: TodayHarness? = null
    private val scope = CoroutineScope(Dispatchers.Default)

    @After fun tearDown() {
        scope.cancel()
        harness?.close()
    }

    private fun harness(pro: Boolean, name: String = "Mia") = TodayHarness(tmp.newFolder(), pro = pro).also {
        harness = it
        it.addBaby(name = name)
        runBlocking { until { it.vm.state.value.baby != null } }
    }

    private fun collect(h: TodayHarness): List<TodayEvent> {
        val seen = CopyOnWriteArrayList<TodayEvent>()
        scope.launch { h.vm.events.collect { seen += it } }
        return seen
    }

    @Test
    fun todayShareMatchesTheTodayTotalsAndEndsWithTheAppName() {
        val h = harness(pro = false)
        h.feed("f1", minutesAgo = 60)
        h.diaper("d1", minutesAgo = 30)
        runBlocking { until { h.vm.state.value.totals.feeds == 1 } }
        val seen = collect(h)

        h.vm.shareToday("Dozelog", "Baby")
        runBlocking { until { seen.isNotEmpty() } }

        val text = (seen.single() as TodayEvent.Share).text
        assertEquals(h.vm.state.value.totals.feeds, 1)
        assertTrue(text, text.startsWith("Mia - Today, Fri 15 Jan\nFeeds: 1 (bottle 3.38 fl oz (US))\nDiapers: 1 (1 wet)"))
        assertTrue(text, text.contains("Last feed: 07:00"))
        assertTrue(text, text.contains("Last diaper: 07:30"))
        assertTrue(text, text.endsWith("\n\nDozelog"))
    }

    @Test
    fun defaultBabyNameIsLeftOut() {
        val h = harness(pro = false, name = "Baby")
        h.feed("f1", minutesAgo = 60)
        runBlocking { until { h.vm.state.value.totals.feeds == 1 } }
        val seen = collect(h)

        h.vm.shareToday("Dozelog", "Baby")
        runBlocking { until { seen.isNotEmpty() } }

        assertTrue((seen.single() as TodayEvent.Share).text.startsWith("Today, Fri 15 Jan\n"))
    }

    @Test
    fun freeUserGetsTheProGateForTheWeekAndNoText() {
        val h = harness(pro = false)
        h.feed("f1", minutesAgo = 60)
        val seen = collect(h)

        h.vm.shareWeek("Dozelog", "Baby")
        runBlocking { until { seen.isNotEmpty() } }

        assertEquals(listOf<TodayEvent>(TodayEvent.ProRequired), seen.toList())
    }

    @Test
    fun proUserGetsOneLinePerDayForTheWeek() {
        val h = harness(pro = true)
        h.feed("f1", minutesAgo = 60)
        val seen = collect(h)

        h.vm.shareWeek("Dozelog", "Baby")
        runBlocking { until { seen.isNotEmpty() } }

        val text = (seen.single() as TodayEvent.Share).text
        assertTrue(text, text.startsWith("Mia - Last 7 days\n"))
        assertEquals(7, text.lines().count { it.contains(": ") })
        assertTrue(text, text.contains("Fri 15 Jan: 1 feed, 3.38 fl oz (US), 0 diapers, sleep 0m"))
    }

    @Test
    fun emptyRangeEmitsNoShareEvent() {
        val h = harness(pro = true)
        val seen = collect(h)

        h.vm.shareToday("Dozelog", "Baby")
        h.vm.shareWeek("Dozelog", "Baby")
        runBlocking { until { seen.size == 2 } }

        assertEquals(listOf<TodayEvent>(TodayEvent.NothingToShare, TodayEvent.NothingToShare), seen.toList())
        assertFalse(seen.any { it is TodayEvent.Share })
    }
}
