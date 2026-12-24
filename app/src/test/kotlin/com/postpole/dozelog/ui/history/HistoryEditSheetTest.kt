package com.postpole.dozelog.ui.history

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.unit.Density
import com.postpole.dozelog.data.CurrentBabySource
import com.postpole.dozelog.data.DbEnv
import com.postpole.dozelog.data.HOUR
import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.baby
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.logEntry
import com.postpole.dozelog.telemetry.GuardedTelemetry
import com.postpole.dozelog.telemetry.RecordingSink
import com.postpole.dozelog.ui.theme.DozelogTheme
import com.postpole.dozelog.ui.today.TimeFormatProvider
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

/** Tapping a finished timer row opens its edit sheet; a running row stays put. T0 is 2027-01-15 08:00 UTC. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2000dp")
class HistoryEditSheetTest {
    @get:Rule val rule = createComposeRule()

    @get:Rule val tmp = TemporaryFolder()

    private var env: DbEnv? = null

    @After fun tearDown() = env?.close() ?: Unit

    private fun show(entry: com.postpole.dozelog.data.db.LogEntry, fontScale: Float = 1f) {
        val e = DbEnv(tmp.newFolder()).also { env = it }
        runBlocking {
            e.babies.add(baby("baby-1"))
            e.entries.insert(entry)
        }
        val settings = SettingsRepository(e.settingsStore)
        val vm = HistoryViewModel(
            currentBaby = CurrentBabySource(e.babies, settings),
            entries = e.entries,
            growth = e.growthRepo,
            settings = settings,
            telemetry = GuardedTelemetry(RecordingSink(), debug = true),
            clock = e.clock,
            zone = ZoneOffset.UTC,
            timeFormat = TimeFormatProvider { true },
            random = kotlin.random.Random(1),
        )
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                DozelogTheme(darkTheme = false) { HistoryScreen(viewModel = vm, reportButton = {}) }
            }
        }
    }

    @Test
    fun tappingAFinishedSleepRowOpensTheEditSheet() {
        show(logEntry("s", type = EntryType.SLEEP, startAt = T0 - 6 * HOUR, endAt = T0 - 150 * MIN))
        rule.waitUntil(5_000) { rule.onAllNodesWithText("02:00–05:30 · 3h 30m").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("02:00–05:30 · 3h 30m").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Place").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Place").assertIsDisplayed()
        rule.onNodeWithText("Save").assertIsDisplayed()
    }

    @Test
    fun theSleepSheetWorksAtFontScaleTwo() {
        show(logEntry("s", type = EntryType.SLEEP, startAt = T0 - 6 * HOUR, endAt = T0 - 150 * MIN), fontScale = 2f)
        rule.waitUntil(5_000) { rule.onAllNodesWithText("02:00–05:30 · 3h 30m").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("02:00–05:30 · 3h 30m").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Place").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Save").assertIsDisplayed()
    }

    @Test
    fun tappingARunningSleepRowDoesNotOpenASheet() {
        show(logEntry("run", type = EntryType.SLEEP, startAt = T0 - 5 * MIN, endAt = null))
        rule.waitUntil(5_000) { rule.onAllNodesWithText("07:55 – Running").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("07:55 – Running").performClick()
        rule.waitForIdle()
        assertEquals(0, rule.onAllNodesWithText("Place").fetchSemanticsNodes().size)
        assertEquals(0, rule.onAllNodesWithText("Save").fetchSemanticsNodes().size)
    }
}
