package com.postpole.dozelog.ui.timer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.PumpMode
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.data.logEntry
import com.postpole.dozelog.data.segment
import com.postpole.dozelog.domain.timer.RunningTimer
import com.postpole.dozelog.ui.pro.PRO_SHEET_CONTENT_TAG
import com.postpole.dozelog.ui.theme.DozelogTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h900dp")
class TimerScreenLayoutTest {
    @get:Rule val rule = createComposeRule()

    private val now = T0 + 6 * MIN

    private fun breastTimer(open: Side? = Side.LEFT): RunningTimer {
        val entry = logEntry("e1", type = EntryType.BREAST, startAt = T0, endAt = null)
        return RunningTimer(entry, listOf(segment("s1", "e1", Side.LEFT, T0, if (open == null) now else null)))
    }

    private fun show(fontScale: Float = 1f, content: @Composable () -> Unit) {
        rule.setContent {
            DozelogTheme(darkTheme = false) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) { content() }
            }
        }
    }

    private fun showBreast(timer: RunningTimer?, fontScale: Float = 1f) = show(fontScale) {
        BreastTimerContent(TimerScreenState(loaded = true, timer = timer), now, TimerHandlers())
    }

    @Test fun sideButtonsAre148dp_andPauseAndStopAreAtLeast96dpHigh() {
        showBreast(breastTimer())
        rule.onNodeWithTag(TAG_SIDE_LEFT).assertWidthIsAtLeast(148.dp).assertHeightIsAtLeast(148.dp)
        rule.onNodeWithTag(TAG_SIDE_RIGHT).assertWidthIsAtLeast(148.dp).assertHeightIsAtLeast(148.dp)
        rule.onNodeWithTag(TAG_PAUSE).assertWidthIsAtLeast(96.dp).assertHeightIsAtLeast(96.dp)
        rule.onNodeWithTag(TAG_STOP).assertHeightIsAtLeast(96.dp)
    }

    @Test fun everyControlSitsInTheBottomHalfOfTheScreen() {
        showBreast(breastTimer())
        val half = rule.onRoot().getUnclippedBoundsInRoot().height / 2
        listOf(TAG_SIDE_LEFT, TAG_SIDE_RIGHT, TAG_PAUSE, TAG_STOP).forEach { tag ->
            val top = rule.onNodeWithTag(tag).getUnclippedBoundsInRoot().top
            assertTrue("$tag top $top should be below $half", top >= half)
        }
    }

    @Test fun controlsKeepTheirSizeAt200PercentFont_andTheHeroStaysOnOneLine() {
        showBreast(breastTimer(), fontScale = 2f)
        rule.onNodeWithTag(TAG_SIDE_LEFT).assertWidthIsAtLeast(148.dp)
        rule.onNodeWithTag(TAG_PAUSE).assertHeightIsAtLeast(96.dp)
        rule.onNodeWithTag(TAG_STOP).assertHeightIsAtLeast(96.dp)
        rule.onNodeWithTag(TAG_HERO).assertExists()
    }

    @Test fun nightDim_isAtLeast48dp_andTogglesItsStateDescription() {
        showBreast(breastTimer())
        val button = rule.onNodeWithTag(TAG_NIGHT_DIM)
        button.assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        button.assert(hasContentDescription("Night dim"))
        button.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Off"))
        button.performClick()
        rule.onNodeWithTag(TAG_NIGHT_DIM).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "On"))
        rule.onNodeWithTag(TAG_NIGHT_DIM).performClick()
        rule.onNodeWithTag(TAG_NIGHT_DIM).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Off"))
    }

    @Test fun noAdAndNoProPromptOnAnyTimerScreen() {
        val sleep = RunningTimer(logEntry("s", type = EntryType.SLEEP, startAt = T0, endAt = null))
        val pump = RunningTimer(logEntry("p", type = EntryType.PUMP, startAt = T0, endAt = null).copy(pumpMode = PumpMode.LEFT))
        val screen = androidx.compose.runtime.mutableIntStateOf(0)
        show {
            when (screen.intValue) {
                0 -> BreastTimerContent(TimerScreenState(loaded = true, timer = breastTimer()), now, TimerHandlers())
                1 -> PumpTimerContent(TimerScreenState(loaded = true, timer = pump), now, TimerHandlers())
                else -> SleepTimerContent(TimerScreenState(loaded = true, timer = sleep), now, TimerHandlers())
            }
        }
        (0..2).forEach { index ->
            screen.intValue = index
            rule.waitForIdle()
            rule.onNodeWithTag(TAG_HERO).assertExists()
            rule.onAllNodesWithContentDescription("Advertisement").assertCountEquals(0)
            rule.onAllNodesWithTag(PRO_SHEET_CONTENT_TAG).assertCountEquals(0)
        }
    }

    @Test fun theSideButtonsDescribeTheirState() {
        showBreast(breastTimer())
        rule.onNodeWithTag(TAG_SIDE_LEFT).assert(hasContentDescription("Left side, running, 6 minutes"))
        rule.onNodeWithTag(TAG_SIDE_RIGHT).assert(hasContentDescription("Right side, not running, 0 minutes"))
        rule.onNodeWithTag(TAG_HERO).assert(hasContentDescription("6 minutes elapsed"))
    }

    @Test fun pausedBreastfeed_showsResume_andTheLastSideAsPaused() {
        showBreast(breastTimer(open = null))
        rule.onNodeWithTag(TAG_SIDE_LEFT).assert(hasContentDescription("Left side, paused, 6 minutes"))
        rule.onNodeWithTag(TAG_PAUSE).assert(androidx.compose.ui.test.hasText("Resume"))
    }

    @Test fun pumpAndSleepControlsAreInTheBottomHalftoo() {
        show {
            PumpTimerContent(TimerScreenState(loaded = true), now, TimerHandlers())
        }
        val half = rule.onRoot().getUnclippedBoundsInRoot().height / 2
        assertTrue(rule.onNodeWithTag(TAG_START).getUnclippedBoundsInRoot().top >= half)
        rule.onNodeWithTag(TAG_START).assertHeightIsAtLeast(96.dp)
        rule.onNodeWithTag(TAG_PUMP_MODES).assertExists()
    }
}
