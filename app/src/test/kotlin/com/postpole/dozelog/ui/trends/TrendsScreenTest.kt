package com.postpole.dozelog.ui.trends

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.postpole.dozelog.domain.trends.ComparisonMetric
import com.postpole.dozelog.domain.trends.ComparisonRow
import com.postpole.dozelog.domain.trends.PeriodComparison
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.ui.theme.DozelogTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h3000dp")
class TrendsScreenTest {
    @get:Rule val rule = createComposeRule()

    private val today = LocalDate.of(2027, 1, 15)

    private fun series(days: Int = 7) = TrendsSeries(
        days = List(days) { today.minusDays(days - 1L - it) },
        feeds = List(days) { if (it == days - 1) 8 else 6 },
        sleepMs = List(days) { 14 * 3_600_000L },
        bottleMl = List(days) { 300.0 },
        pumpMl = List(days) { 0.0 },
        diapers = List(days) { 7 },
    )

    private fun show(state: TrendsState, onSelect: (TrendsRange) -> Unit = {}) = rule.setContent {
        DozelogTheme(darkTheme = false) { TrendsContent(state, onSelect, PaddingValues()) }
    }

    @Test
    fun emptyStateShowsUntilThereIsAFullDay() {
        show(TrendsState(loaded = true, hasFullDay = false, series = series()))
        rule.onNodeWithText("No trends yet").assertIsDisplayed()
        rule.onNodeWithText("30 days").assertDoesNotExist()
    }

    @Test
    fun chartsRenderWithAverages() {
        show(TrendsState(loaded = true, hasFullDay = true, series = series()))
        rule.onNodeWithText("Feeds per day").assertIsDisplayed()
        rule.onNodeWithText("Average per day: 6.3").assertIsDisplayed()
        rule.onNodeWithText("Sleep per day").assertIsDisplayed()
        rule.onNodeWithText("Average per day: 14h 0m").assertIsDisplayed()
        rule.onNodeWithText("Bottle volume per day").assertIsDisplayed()
        rule.onNodeWithText("Pump volume per day").assertIsDisplayed()
        rule.onNodeWithText("Diapers per day").assertIsDisplayed()
        rule.onNodeWithText("Average per day: 7").assertIsDisplayed()
    }

    private fun ready(vararg rows: ComparisonRow) =
        ComparisonUi.Ready(PeriodComparison.Ready(7, rows.toList()), VolumeUnit.ML)

    private fun withComparison(comparison: ComparisonUi, onTeaser: () -> Unit = {}) = rule.setContent {
        DozelogTheme(darkTheme = false) {
            TrendsContent(
                TrendsState(loaded = true, hasFullDay = true, series = series(), comparison = comparison),
                {}, PaddingValues(), onPatternTeaserTap = onTeaser,
            )
        }
    }

    @Test
    fun comparisonCardShowsSignedDifferencesAndNoChange() {
        withComparison(
            ready(
                ComparisonRow(ComparisonMetric.FEEDS, 6.6, 6.0, 0.6),
                ComparisonRow(ComparisonMetric.MILK, 300.0, 300.0, 0.0),
                ComparisonRow(ComparisonMetric.SLEEP, 735.0, 780.0, -45.0),
                ComparisonRow(ComparisonMetric.DIAPERS, 7.0, 8.0, -1.0),
            ),
        )
        rule.onNodeWithText("Compared with the previous 7 days").assertExists()
        rule.onNodeWithText("+0.6 feeds a day").assertExists()
        rule.onNodeWithText("No change").assertExists()
        rule.onNodeWithText("−45m of sleep a day").assertExists()
        rule.onNodeWithText("−1 diaper a day").assertExists()
    }

    @Test
    fun comparisonRowIsOneMergedTalkBackGroup() {
        withComparison(ready(ComparisonRow(ComparisonMetric.FEEDS, 6.6, 6.0, 0.6)))
        val group = rule.onNode(hasText("Feeds") and hasText("+0.6 feeds a day", substring = true), useUnmergedTree = false)
        group.assertExists()
        group.assertTextContains("Average a day: 6.6 now, 6 before", substring = true)
    }

    @Test
    fun comparisonNotEnoughDaysShowsTheMessageAndNoNumbers() {
        withComparison(ComparisonUi.NotEnough)
        rule.onNodeWithText("Not enough days to compare yet.").assertExists()
        rule.onNodeWithText("No change").assertDoesNotExist()
    }

    @Test
    fun lockedComparisonTeaserOpensTheProCardOnTap() {
        var taps = 0
        withComparison(ComparisonUi.Teaser, onTeaser = { taps++ })
        rule.onNodeWithText("Compared with the previous 7 days").assertExists()
        rule.onNodeWithText("See how these days compare with the days before.").assertExists()
        rule.onAllNodesWithText("Upgrade to Pro")[0].performClick()
        assertEquals(1, taps)
    }

    @Config(qualifiers = "w411dp-h3000dp", fontScale = 2.0f)
    @Test
    fun comparisonCardRendersAtFontScaleTwo() {
        withComparison(ready(ComparisonRow(ComparisonMetric.SLEEP, 735.0, 780.0, -45.0)))
        rule.onNodeWithText("−45m of sleep a day").assertExists()
    }

    @Test
    fun tappingAnyRangeReportsIt() {
        val picked = mutableListOf<TrendsRange>()
        show(TrendsState(loaded = true, hasFullDay = true, series = series()), picked::add)
        rule.onNodeWithText("30 days").performClick()
        rule.onNodeWithText("90 days").performClick()
        rule.onNodeWithText("All time").performClick()
        assertEquals(listOf(TrendsRange.D30, TrendsRange.D90, TrendsRange.ALL), picked)
    }
}
