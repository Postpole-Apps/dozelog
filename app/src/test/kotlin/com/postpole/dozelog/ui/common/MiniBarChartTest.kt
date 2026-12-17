package com.postpole.dozelog.ui.common

import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.ui.theme.DozelogTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MiniBarChartTest {
    @get:Rule val rule = createComposeRule()

    private val summary = "Feeds per day, last 3 days: 2, 0, 5"

    @Test
    fun exposesTheOneLineSummaryToTalkBack() {
        rule.setContent { DozelogTheme(darkTheme = false) { MiniBarChart(listOf(2, 0, 5), summary) } }
        rule.onNodeWithContentDescription(summary).assertContentDescriptionEquals(summary)
    }

    @Test
    fun honoursTheRequestedHeight() {
        rule.setContent { DozelogTheme(darkTheme = false) { MiniBarChart(listOf(1, 2, 3), summary, height = 80.dp) } }
        rule.onNodeWithContentDescription(summary).assertHeightIsEqualTo(80.dp)
    }

    @Test
    fun emptyAndAllZeroValuesStillComposeWithTheirDescription() {
        rule.setContent {
            DozelogTheme(darkTheme = false) {
                MiniBarChart(emptyList(), "empty chart")
                MiniBarChart(listOf(0, 0, 0), "zero chart")
            }
        }
        rule.onNodeWithContentDescription("empty chart").assertContentDescriptionEquals("empty chart")
        rule.onNodeWithContentDescription("zero chart").assertContentDescriptionEquals("zero chart")
    }
}
