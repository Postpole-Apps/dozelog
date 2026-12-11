package com.postpole.dozelog.ui.trends

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
