package com.postpole.dozelog.ui.shell

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Today
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import com.postpole.dozelog.R
import com.postpole.dozelog.ui.AppNavHost
import com.postpole.dozelog.ui.Routes
import com.postpole.dozelog.ui.common.EmptyState
import com.postpole.dozelog.ui.theme.DozelogTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FloatingToolbarTest {
    @get:Rule val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val labels = listOf("Today", "History", "Trends", "Growth")

    @Composable
    private fun Toolbar(fontScale: Float = 1f) {
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
            DozelogTheme(darkTheme = false) {
                var selected by remember { mutableStateOf(TopLevelDestination.Today) }
                FloatingToolbar(selected = selected, onSelect = { selected = it })
            }
        }
    }

    @Test
    fun fourTabsWithTodaySelectedAtStart() {
        rule.setContent { Toolbar() }
        labels.forEach { rule.onNodeWithContentDescription(it).assertExists() }
        rule.onAllNodesWithContentDescription("Today").assertCountEquals(1)
        rule.onNodeWithContentDescription("Today").assertIsSelected()
        listOf("History", "Trends", "Growth").forEach {
            rule.onNodeWithContentDescription(it).assertIsNotSelected()
        }
    }

    @Test
    fun clickingHistorySelectsItAndShowsItsEmptyState() {
        rule.setContent { DozelogTheme(darkTheme = false) { AppNavHost(startDestination = Routes.TODAY, showProPrompts = false, today = { padding, _ -> EmptyState(Icons.Outlined.Today, context.getString(R.string.today_empty_title), context.getString(R.string.today_empty_body), contentPadding = padding) }, todayTitle = null, history = { padding -> EmptyState(Icons.Outlined.Today, context.getString(R.string.history_empty_title), context.getString(R.string.history_empty_body), contentPadding = padding) }) } }
        rule.onNodeWithText(context.getString(R.string.today_empty_title)).assertExists()
        rule.onNodeWithContentDescription("History").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("History").assertIsSelected()
        rule.onNodeWithContentDescription("Today").assertIsNotSelected()
        rule.onNodeWithText(context.getString(R.string.history_empty_title)).assertExists()
    }

    @Test
    fun atFontScale1_5_labelsAreHiddenButContentDescriptionsRemain() {
        rule.setContent { Toolbar(fontScale = 1.5f) }
        labels.forEach {
            rule.onNodeWithText(it).assertDoesNotExist()
            rule.onNodeWithContentDescription(it).assertExists()
        }
        rule.onNodeWithContentDescription("Today").assertIsSelected()
    }

    @Test
    fun labelsAreShownBelowFontScale1_5() {
        rule.setContent { Toolbar(fontScale = 1.4f) }
        labels.forEach { rule.onNodeWithText(it).assertExists() }
    }

    @Test
    fun everyTabIsAtLeast48dpAtFontScale2() {
        rule.setContent { Toolbar(fontScale = 2f) }
        labels.forEach {
            rule.onNodeWithContentDescription(it)
                .assertHeightIsAtLeast(48.dp)
                .assertWidthIsAtLeast(48.dp)
        }
    }

    @Test
    fun everyTabIsAtLeast48dp() {
        rule.setContent { Toolbar() }
        labels.forEach {
            rule.onNodeWithContentDescription(it)
                .assertHeightIsAtLeast(48.dp)
                .assertWidthIsAtLeast(48.dp)
        }
    }
}
