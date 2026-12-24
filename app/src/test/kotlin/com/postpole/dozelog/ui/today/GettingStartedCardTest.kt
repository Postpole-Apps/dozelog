package com.postpole.dozelog.ui.today

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import com.postpole.dozelog.domain.onboarding.Checklist
import com.postpole.dozelog.domain.onboarding.ChecklistInputs
import com.postpole.dozelog.domain.onboarding.ChecklistStep
import com.postpole.dozelog.domain.onboarding.GettingStarted
import com.postpole.dozelog.ui.theme.DozelogTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Getting started card on its own: ticking, Hide, no card with a running timer, font scale 2.0 and semantics. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2000dp")
class GettingStartedCardTest {
    @get:Rule val rule = createComposeRule()

    private fun inputs(feed: Boolean = false, timerRunning: Boolean = false, hidden: Boolean = false) = ChecklistInputs(
        startedAtMs = 0, nowMs = 0, hidden = hidden, timerRunning = timerRunning, feedLogged = feed, sleepLogged = false,
        reminderOn = false, widgetPlaced = false, isPro = false,
    )

    private fun stateDescription(text: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text)

    @Test fun showsFourStepsEachWithAStateDescription() {
        rule.setContent { DozelogTheme(darkTheme = false) { GettingStartedCard(GettingStarted.evaluate(inputs()), {}, {}) } }
        listOf("Log your first feed", "Try a sleep timer", "Turn on the feed reminder", "Add the widget").forEach {
            rule.onNodeWithText(it).assert(stateDescription("not done"))
        }
    }

    @Test fun anActionTicksItsStep() {
        var feed by mutableStateOf(false)
        rule.setContent {
            DozelogTheme(darkTheme = false) { GettingStartedCard(GettingStarted.evaluate(inputs(feed = feed)), {}, {}) }
        }
        rule.onNodeWithText("Log your first feed").assert(stateDescription("not done"))
        rule.onNodeWithText("0 of 4 done").assertExists()

        feed = true
        rule.waitForIdle()

        rule.onNodeWithText("Log your first feed").assert(stateDescription("done"))
        rule.onNodeWithText("1 of 4 done").assertExists()
    }

    @Test fun tappingAStepReportsIt() {
        val tapped = mutableListOf<ChecklistStep>()
        rule.setContent { DozelogTheme(darkTheme = false) { GettingStartedCard(GettingStarted.evaluate(inputs()), { tapped += it }, {}) } }
        rule.onNodeWithText("Turn on the feed reminder").performClick()
        assertEquals(listOf(ChecklistStep.FEED_REMINDER), tapped)
    }

    @Test fun hideRemovesTheCard() {
        var hidden by mutableStateOf(false)
        rule.setContent {
            DozelogTheme(darkTheme = false) {
                GettingStartedCard(GettingStarted.evaluate(inputs(hidden = hidden)), {}, { hidden = true })
            }
        }
        rule.onNodeWithTag(GettingStartedTags.CARD).assertExists()
        rule.onNodeWithTag(GettingStartedTags.HIDE).performClick()
        rule.onNodeWithTag(GettingStartedTags.CARD).assertDoesNotExist()
    }

    @Test fun noCardWhileATimerRuns() {
        rule.setContent {
            DozelogTheme(darkTheme = false) { GettingStartedCard(GettingStarted.evaluate(inputs(timerRunning = true)), {}, {}) }
        }
        rule.onNodeWithTag(GettingStartedTags.CARD).assertDoesNotExist()
    }

    @Test fun theHeaderCollapsesAndExpandsForAccessibilityServices() {
        rule.setContent { DozelogTheme(darkTheme = false) { GettingStartedCard(GettingStarted.evaluate(inputs()), {}, {}) } }
        rule.onNodeWithText("Getting started").assert(SemanticsMatcher.keyIsDefined(SemanticsActions.Collapse))
        rule.onNodeWithText("Getting started").performSemanticsAction(SemanticsActions.Collapse)
        rule.onNodeWithText("Log your first feed").assertDoesNotExist()
        rule.onNodeWithText("Getting started").performSemanticsAction(SemanticsActions.Expand)
        rule.onNodeWithText("Log your first feed").assertExists()
    }

    @Test fun stepsAreAtLeast48dpHighAtFontScaleTwo() {
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                DozelogTheme(darkTheme = false) { GettingStartedCard(GettingStarted.evaluate(inputs()), {}, {}) }
            }
        }
        rule.onNodeWithText("Log your first feed").assertHeightIsAtLeast(48.dp)
        rule.onNodeWithTag(GettingStartedTags.HIDE).assertHeightIsAtLeast(48.dp)
        rule.onNodeWithText("Turn on the feed reminder").assertExists()
    }

    @Test fun nullChecklistDrawsNothing() {
        val none: Checklist? = null
        rule.setContent { DozelogTheme(darkTheme = false) { GettingStartedCard(none, {}, {}) } }
        rule.onNodeWithTag(GettingStartedTags.CARD).assertDoesNotExist()
    }
}
