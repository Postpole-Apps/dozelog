package com.postpole.dozelog.ui.pro

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import com.postpole.dozelog.ui.theme.DozelogTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ProScreenContentTest {
    @get:Rule val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun show(fontScale: Float, isPro: Boolean = false) {
        rule.setContent {
            DozelogTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    ProScreenContent(
                        isPro = isPro,
                        price = "PRICE",
                        pending = false,
                        unavailable = false,
                        canBuy = true,
                        onBuy = {},
                        onRestore = {},
                    )
                }
            }
        }
    }

    @Test fun showsEveryLineAndHeading() {
        show(fontScale = 1.0f)
        ProFeatureGroups.forEach { group ->
            rule.onNodeWithText(context.getString(group.heading)).performScrollTo().assertIsDisplayed()
            group.lines.forEach {
                rule.onNodeWithText("• " + context.getString(it)).performScrollTo().assertIsDisplayed()
            }
        }
    }

    @Test fun showsEveryLineWhenOwned() {
        show(fontScale = 1.0f, isPro = true)
        ProFeatureGroups.flatMap { it.lines }.forEach {
            rule.onNodeWithText("• " + context.getString(it)).performScrollTo().assertIsDisplayed()
        }
    }

    @Test fun buyButtonReachableAtFontScale2() {
        show(fontScale = 2.0f)
        rule.onNodeWithTag(PRO_BUY_TAG).performScrollTo().assertIsDisplayed()
    }

    @Test fun usesAtMostThreeHeadingsInTheIssueOrder() {
        assertTrue(ProFeatureGroups.size <= 3)
        val order = listOf(
            "pro_feature_pdf", "pro_feature_csv", "pro_feature_trends", "pro_feature_widgets",
            "pro_feature_babies", "pro_feature_share_search", "pro_feature_reminders", "pro_feature_ads",
        )
        val names = ProFeatureGroups.flatMap { it.lines }.map { context.resources.getResourceEntryName(it) }
        assertEquals(order + "pro_feature_data", names)
    }
}
