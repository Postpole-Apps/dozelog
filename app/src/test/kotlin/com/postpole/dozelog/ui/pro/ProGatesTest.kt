package com.postpole.dozelog.ui.pro

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.postpole.dozelog.data.CurrentBabySource
import com.postpole.dozelog.data.DAY
import com.postpole.dozelog.data.DbEnv
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.baby
import com.postpole.dozelog.data.logEntry
import com.postpole.dozelog.telemetry.GuardedTelemetry
import com.postpole.dozelog.telemetry.RecordingSink
import com.postpole.dozelog.ui.babies.BabyHarness
import com.postpole.dozelog.ui.babies.FreeLimitContent
import com.postpole.dozelog.ui.babies.SaveResult
import com.postpole.dozelog.ui.theme.DozelogTheme
import com.postpole.dozelog.ui.trends.TrendsRange
import com.postpole.dozelog.ui.trends.TrendsScreen
import com.postpole.dozelog.ui.trends.TrendsViewModel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicInteger

/** Free users get the Pro prompt at the gates; Pro users get the content. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h3000dp")
class ProGatesTest {
    @get:Rule val rule = createComposeRule()

    @get:Rule val tmp = TemporaryFolder()

    private var env: DbEnv? = null
    private var babyHarness: BabyHarness? = null

    @After fun tearDown() {
        env?.close()
        babyHarness?.close()
    }

    private class TrendsRig(val vm: TrendsViewModel, val proOpened: AtomicInteger, val hardGates: AtomicInteger)

    /** A real Trends view model over in-memory Room with one entry yesterday, so the charts show. */
    private fun showTrends(pro: Boolean): TrendsRig {
        val e = DbEnv(tmp.newFolder()).also { env = it }
        runBlocking {
            e.babies.add(baby("baby-1"))
            e.entries.insert(logEntry("e1", startAt = T0 - DAY))
        }
        val hardGates = AtomicInteger()
        val settings = SettingsRepository(e.settingsStore)
        val vm = TrendsViewModel(
            currentBaby = CurrentBabySource(e.babies, settings),
            entries = e.entries,
            settings = settings,
            telemetry = GuardedTelemetry(RecordingSink(), debug = true),
            clock = e.clock,
            zone = ZoneOffset.UTC,
            isPro = { pro },
            onHardGate = { hardGates.incrementAndGet() },
        )
        val opened = AtomicInteger()
        rule.setContent {
            DozelogTheme(darkTheme = false) {
                TrendsScreen(PaddingValues(), onOpenPro = { opened.incrementAndGet() }, viewModel = vm)
            }
        }
        rule.waitUntil(TIMEOUT_MS) { rule.onAllNodesWithText("30 days").fetchSemanticsNodes().isNotEmpty() }
        return TrendsRig(vm, opened, hardGates)
    }

    @Test
    fun freeUserTapping30_90OrAllTimeGetsTheProPromptAndStaysOn7Days() {
        val rig = showTrends(pro = false)
        listOf("30 days", "90 days", "All time").forEachIndexed { i, label ->
            rule.onNodeWithText(label).performClick()
            rule.waitUntil(TIMEOUT_MS) { rig.proOpened.get() == i + 1 }
        }
        assertEquals(3, rig.hardGates.get())
        assertEquals(TrendsRange.D7, rig.vm.state.value.range)
        rule.onNodeWithText("Feeds per day").assertIsDisplayed()
    }

    @Test
    fun proUserTappingEachRangeSwitchesToItWithoutAPrompt() {
        val rig = showTrends(pro = true)
        listOf("30 days" to TrendsRange.D30, "90 days" to TrendsRange.D90, "All time" to TrendsRange.ALL).forEach { (label, range) ->
            rule.onNodeWithText(label).performClick()
            rule.waitUntil(TIMEOUT_MS) { rig.vm.state.value.range == range }
            rule.onNodeWithText("Feeds per day").assertIsDisplayed()
        }
        assertEquals(0, rig.proOpened.get())
        assertEquals(0, rig.hardGates.get())
    }

    @Test
    fun the7DayRangeStaysFreeForFreeUsers() {
        val rig = showTrends(pro = false)
        rule.onNodeWithText("7 days").performClick()
        rule.waitForIdle()
        assertEquals(0, rig.proOpened.get())
        assertEquals(0, rig.hardGates.get())
        assertEquals(TrendsRange.D7, rig.vm.state.value.range)
    }

    // ---- Babies free limit ----

    private fun seedTwoBabies(h: BabyHarness) = runBlocking {
        h.env.babies.add(baby("a").copy(name = "Ana"))
        h.env.babies.add(baby("b").copy(name = "Ben"))
    }

    @Test
    fun freeUserAddingAThirdActiveBabySeesTheProPromptAndNoBabyIsAdded() {
        val h = BabyHarness(tmp.newFolder(), pro = false).also { babyHarness = it }
        seedTwoBabies(h)
        assertEquals(SaveResult.LimitReached, runBlocking { h.manager.save(h.draft("Cleo")) })
        assertEquals(2, runBlocking { h.active() }.size)
        // BabiesScreen shows this sheet when the save reports LimitReached.
        rule.setContent {
            DozelogTheme(darkTheme = false) {
                FreeLimitContent(price = "TEST_PRICE", onGetPro = {}, onArchive = {}, onNotNow = {})
            }
        }
        rule.onNodeWithText("Two active babies on the free plan").assertIsDisplayed()
        rule.onNodeWithText("Get Pro · TEST_PRICE").assertIsDisplayed()
        rule.onNodeWithText("Archive a baby").assertIsDisplayed()
        rule.onNodeWithText("Not now").assertIsDisplayed()
    }

    @Test
    fun proUserAddingAThirdBabyGetsItAndNoPrompt() {
        val h = BabyHarness(tmp.newFolder(), pro = true).also { babyHarness = it }
        seedTwoBabies(h)
        val result = runBlocking { h.manager.save(h.draft("Cleo")) }
        assertEquals(SaveResult.Saved, result)
        val names = runBlocking { h.active() }.map { it.name }
        assertEquals(3, names.size)
        // With Pro there is no limit sheet; the baby list simply has the new baby.
        rule.setContent {
            DozelogTheme(darkTheme = false) {
                if (result == SaveResult.LimitReached) {
                    FreeLimitContent(price = "TEST_PRICE", onGetPro = {}, onArchive = {}, onNotNow = {})
                } else {
                    Column { names.forEach { Text(it) } }
                }
            }
        }
        rule.onNodeWithText("Cleo").assertIsDisplayed()
        rule.onNodeWithText("Two active babies on the free plan").assertDoesNotExist()
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
