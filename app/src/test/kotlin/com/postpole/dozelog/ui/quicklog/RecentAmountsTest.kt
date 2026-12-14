package com.postpole.dozelog.ui.quicklog

import com.postpole.dozelog.ads.until
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.logEntry
import com.postpole.dozelog.domain.quicklog.BottleAmounts
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.ui.today.TodayHarness
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The chips' data: this baby's active bottle amounts from the device, newest first. */
@RunWith(RobolectricTestRunner::class)
class RecentAmountsTest {
    @get:Rule val tmp = TemporaryFolder()

    private var harness: TodayHarness? = null

    @After fun tearDown() = harness?.close() ?: Unit

    private fun bottle(id: String, minutesAgo: Long, ml: Double, babyId: String = "baby-1", deleted: Boolean = false) =
        logEntry(id, babyId, EntryType.BOTTLE, T0 - minutesAgo * 60_000L, amountMl = ml, deleted = deleted)

    @Test
    fun recentAmountsAreNewestFirstPerBabyAndSkipSoftDeletedRows() {
        val h = TodayHarness(tmp.newFolder()).also { harness = it }
        h.addBaby()
        h.addBaby("baby-2", "Other")
        runBlocking { until { h.vm.state.value.baby != null } }
        h.add(bottle("a", 400, 60.0))
        h.add(bottle("b", 300, 90.0))
        h.add(bottle("c", 200, 90.0))
        h.add(bottle("gone", 100, 777.0, deleted = true))
        h.add(bottle("d", 50, 120.0))
        h.add(bottle("other", 10, 555.0, babyId = "baby-2"))

        runBlocking { until { h.vm.state.value.recentBottleMl.isNotEmpty() } }
        val recent = h.vm.state.value.recentBottleMl
        assertEquals(listOf(120.0, 90.0, 90.0, 60.0), recent)
        assertEquals(listOf(120.0, 90.0, 60.0), BottleAmounts.recentChips(recent, VolumeUnit.ML))
    }

    @Test
    fun noHistoryMeansNoChips() {
        val h = TodayHarness(tmp.newFolder()).also { harness = it }
        h.addBaby()
        runBlocking { until { h.vm.state.value.baby != null } }
        assertEquals(emptyList<Double>(), h.vm.state.value.recentBottleMl)
        assertEquals(emptyList<Double>(), BottleAmounts.recentChips(h.vm.state.value.recentBottleMl, VolumeUnit.ML))
    }
}
