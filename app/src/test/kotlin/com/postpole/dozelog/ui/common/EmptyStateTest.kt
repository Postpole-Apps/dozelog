package com.postpole.dozelog.ui.common

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Today
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.ui.theme.DozelogTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class EmptyStateTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun showsTitleAndBody() {
        rule.setContent {
            DozelogTheme(darkTheme = false) { EmptyState(Icons.Outlined.Today, "Nothing yet", "Log something first.") }
        }
        rule.onNodeWithText("Nothing yet").assertIsDisplayed()
        rule.onNodeWithText("Log something first.").assertIsDisplayed()
    }

    @Test
    fun actionIsAtLeast48dpAndClickable() {
        var clicks = 0
        rule.setContent {
            DozelogTheme(darkTheme = false) {
                EmptyState(Icons.Outlined.Today, "Nothing yet", "Log something first.", actionLabel = "Log it", onAction = { clicks++ })
            }
        }
        rule.onNodeWithText("Log it").assertHasClickAction().assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, clicks)
    }

    @Test
    fun noActionButtonWithoutALabelAndCallback() {
        rule.setContent {
            DozelogTheme(darkTheme = false) { EmptyState(Icons.Outlined.Today, "Nothing yet", "Log something first.", actionLabel = "Log it") }
        }
        rule.onNodeWithText("Log it").assertDoesNotExist()
    }

    @Test
    fun actionStaysReachableAtFontScale2() {
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                DozelogTheme(darkTheme = false) {
                    EmptyState(Icons.Outlined.Today, "Nothing yet", "Log something first, then come back here.", actionLabel = "Log it", onAction = {})
                }
            }
        }
        rule.onNodeWithText("Log it").performScrollTo().assertIsDisplayed()
    }
}
