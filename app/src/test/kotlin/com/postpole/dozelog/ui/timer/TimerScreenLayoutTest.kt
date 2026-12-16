package com.postpole.dozelog.ui.timer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.db.PumpMode
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.data.logEntry
import com.postpole.dozelog.data.segment
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.domain.timer.TimerKind
import com.postpole.dozelog.domain.timer.TimerSnapshot
import com.postpole.dozelog.ui.pro.PRO_SHEET_CONTENT_TAG
import com.postpole.dozelog.ui.theme.DozelogTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Sizes and placement of the timer controls, at a typical phone size. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class TimerScreenLayoutTest {
    @get:Rule val rule = createComposeRule()

    private val now = T0 + 12 * MIN

    private fun breast(paused: Boolean) = TimerSnapshot(
        logEntry("b", type = EntryType.BREAST, startAt = T0, endAt = null),
        listOf(segment("s1", "b", Side.LEFT, T0, if (paused) T0 + 5 * MIN else null)),
    )

    private fun pump() = TimerSnapshot(logEntry("p", type = EntryType.PUMP, startAt = T0, endAt = null).copy(pumpMode = PumpMode.BOTH))

    private fun sleep() = TimerSnapshot(logEntry("z", type = EntryType.SLEEP, startAt = T0, endAt = null))

    private fun show(kind: TimerKind, snapshot: TimerSnapshot?, nightDim: ((Boolean) -> Unit)? = null, fontScale: Float = 1f) {
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                DozelogTheme(darkTheme = false) {
                    var dim by remember { mutableStateOf(false) }
                    Box(Modifier.size(411.dp, 891.dp)) {
                        val state = TimerUiState(loaded = true, kind = kind, snapshot = snapshot)
                        val callbacks = TimerCallbacks(onNightDimChange = { dim = it; nightDim?.invoke(it) })
                        when (kind) {
                            TimerKind.BREAST -> BreastTimerContent(state, now, dim, callbacks)
                            TimerKind.PUMP -> PumpTimerContent(state, now, dim, callbacks)
                            TimerKind.SLEEP -> SleepTimerContent(state, now, dim, callbacks)
                        }
                    }
                }
            }
        }
    }

    private fun assertWithinRoot(vararg tags: String) {
        val root = rule.onRoot().getBoundsInRoot()
        tags.forEach { tag ->
            val b = rule.onNodeWithTag(tag).getBoundsInRoot()
            assertTrue("$tag $b is clipped by $root", b.left >= root.left && b.right <= root.right && b.bottom <= root.bottom)
        }
    }

    @Test fun pauseButton_isLabelledPauseTimer() {
        show(TimerKind.BREAST, breast(paused = false))
        rule.onNodeWithTag(TimerTags.PAUSE).assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Pause timer")))
        rule.onNodeWithContentDescription("Pause timer").assertExists()
    }

    @Test fun pauseButton_whenPaused_isLabelledResumeTimer() {
        show(TimerKind.BREAST, breast(paused = true))
        rule.onNodeWithTag(TimerTags.PAUSE).assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Resume timer")))
        rule.onNodeWithContentDescription("Resume timer").assertExists()
    }

    @Test fun atFontScale2_breastControlsKeepTheirSizeAndStayOnScreenBelowHalf() {
        show(TimerKind.BREAST, breast(paused = false), fontScale = 2f)
        rule.onNodeWithTag(TimerTags.SIDE_LEFT).assertWidthIsAtLeast(148.dp).assertHeightIsAtLeast(148.dp)
        rule.onNodeWithTag(TimerTags.SIDE_RIGHT).assertWidthIsAtLeast(148.dp).assertHeightIsAtLeast(148.dp)
        rule.onNodeWithTag(TimerTags.PAUSE).assertWidthIsAtLeast(96.dp).assertHeightIsAtLeast(96.dp)
        rule.onNodeWithTag(TimerTags.STOP_SAVE).assertHeightIsAtLeast(96.dp)
        assertBelowHalf(TimerTags.SIDE_LEFT, TimerTags.SIDE_RIGHT, TimerTags.PAUSE, TimerTags.STOP_SAVE)
        assertWithinRoot(TimerTags.SIDE_LEFT, TimerTags.SIDE_RIGHT, TimerTags.PAUSE, TimerTags.STOP_SAVE)
    }

    @Test fun atFontScale2_pumpControlsStayOnScreen() {
        show(TimerKind.PUMP, pump(), fontScale = 2f)
        assertBelowHalf(TimerTags.PAUSE, TimerTags.STOP_SAVE)
        assertWithinRoot(TimerTags.PAUSE, TimerTags.STOP_SAVE)
    }

    @Test fun atFontScale2_sleepStopStaysOnScreen() {
        show(TimerKind.SLEEP, sleep(), fontScale = 2f)
        rule.onNodeWithTag(TimerTags.STOP_SAVE).assertHeightIsAtLeast(96.dp)
        assertWithinRoot(TimerTags.STOP_SAVE)
    }

    private fun top(tag: String) = rule.onNodeWithTag(tag).getBoundsInRoot().top

    private fun assertBelowHalf(vararg tags: String) {
        val half = rule.onRoot().getBoundsInRoot().height / 2
        tags.forEach { tag -> assertTrue("$tag top ${top(tag)} is above the half of $half", top(tag) >= half) }
    }

    @Test fun breastfeed_sidesAre148_controlsAre96_andAllSitBelowHalf() {
        show(TimerKind.BREAST, breast(paused = false))
        rule.onNodeWithTag(TimerTags.SIDE_LEFT).assertWidthIsAtLeast(148.dp).assertHeightIsAtLeast(148.dp)
        rule.onNodeWithTag(TimerTags.SIDE_RIGHT).assertWidthIsAtLeast(148.dp).assertHeightIsAtLeast(148.dp)
        rule.onNodeWithTag(TimerTags.PAUSE).assertHeightIsAtLeast(96.dp).assertWidthIsAtLeast(96.dp)
        rule.onNodeWithTag(TimerTags.STOP_SAVE).assertHeightIsAtLeast(96.dp)
        assertBelowHalf(TimerTags.SIDE_LEFT, TimerTags.SIDE_RIGHT, TimerTags.PAUSE, TimerTags.STOP_SAVE)
    }

    @Test fun breastfeed_paused_keepsTheSameLayout() {
        show(TimerKind.BREAST, breast(paused = true))
        rule.onNodeWithTag(TimerTags.SIDE_LEFT).assertWidthIsAtLeast(148.dp)
        rule.onAllNodesWithText("Resume").assertCountEquals(1)
        assertBelowHalf(TimerTags.SIDE_LEFT, TimerTags.SIDE_RIGHT, TimerTags.PAUSE, TimerTags.STOP_SAVE)
    }

    @Test fun pump_hasPauseAndStopBelowHalf() {
        show(TimerKind.PUMP, pump())
        rule.onNodeWithTag(TimerTags.PAUSE).assertHeightIsAtLeast(96.dp)
        rule.onNodeWithTag(TimerTags.STOP_SAVE).assertHeightIsAtLeast(96.dp)
        assertBelowHalf(TimerTags.PAUSE, TimerTags.STOP_SAVE)
    }

    @Test fun pump_beforeStart_showsStartBelowHalf() {
        show(TimerKind.PUMP, null)
        rule.onNodeWithTag(TimerTags.START).assertHeightIsAtLeast(96.dp)
        assertBelowHalf(TimerTags.START)
    }

    @Test fun sleep_hasOneBigButton_andNoPause() {
        show(TimerKind.SLEEP, sleep())
        rule.onNodeWithTag(TimerTags.STOP_SAVE).assertHeightIsAtLeast(96.dp)
        rule.onAllNodesWithTagCount(TimerTags.PAUSE, 0)
        assertBelowHalf(TimerTags.STOP_SAVE)
    }

    @Test fun nightDim_isAtLeast48dp_andTogglesItsStateDescription() {
        show(TimerKind.BREAST, breast(paused = false))
        val button = rule.onNodeWithTag(TimerTags.NIGHT_DIM)
        button.assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        button.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Off"))
        button.performClick()
        rule.onNodeWithTag(TimerTags.NIGHT_DIM).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "On"))
        rule.onNodeWithTag(TimerTags.NIGHT_DIM).performClick()
        rule.onNodeWithTag(TimerTags.NIGHT_DIM).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Off"))
        assertEquals(1, rule.onAllNodesWithContentDescription("Night dim").fetchSemanticsNodes().size)
    }

    private fun assertNoAdAndNoProPrompt(kind: TimerKind) {
        show(kind, null)
        rule.onAllNodesWithContentDescription("Advertisement").assertCountEquals(0)
        rule.onAllNodesWithContentDescription("Close").assertCountEquals(0) // the Pro card's and sheet's close button
        rule.onAllNodesWithTagCount(PRO_SHEET_CONTENT_TAG, 0)
    }

    @Test fun breastTimer_hasNoAdNode_andNoProPromptNode() = assertNoAdAndNoProPrompt(TimerKind.BREAST)

    @Test fun pumpTimer_hasNoAdNode_andNoProPromptNode() = assertNoAdAndNoProPrompt(TimerKind.PUMP)

    @Test fun sleepTimer_hasNoAdNode_andNoProPromptNode() = assertNoAdAndNoProPrompt(TimerKind.SLEEP)

    @Test fun theHeroIsOneLine_andItsDescriptionNamesTheMinutes() {
        show(TimerKind.BREAST, breast(paused = false))
        rule.onNodeWithTag(TimerTags.HERO).assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Elapsed 12m")))
    }

    private fun ComposeContentTestRule.onAllNodesWithTagCount(tag: String, expected: Int) {
        assertEquals(expected, onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().size)
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteractionCollection.assertCountEquals(expected: Int) {
        assertEquals(expected, fetchSemanticsNodes().size)
    }
}
