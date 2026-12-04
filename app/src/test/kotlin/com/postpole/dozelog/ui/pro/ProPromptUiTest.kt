package com.postpole.dozelog.ui.pro

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.height
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.ads.InMemoryPreferences
import com.postpole.dozelog.ads.ProTrigger
import com.postpole.dozelog.ads.TestBillingGateway
import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.billing.ProductIds
import com.postpole.dozelog.billing.ProductResult
import com.postpole.dozelog.ui.theme.DozelogTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ProPromptUiTest {
    @get:Rule val compose = createComposeRule()

    private val counts = List(30) { (it % 5) }

    /** The price the UI shows, read from [BillingRepository.price] of a repository on a fake gateway. */
    private fun priceFromBilling(result: ProductResult): String? {
        var price: String? = null
        runTest {
            val scope = CoroutineScope(StandardTestDispatcher(testScheduler))
            val billing = BillingRepository(
                TestBillingGateway(result), InMemoryPreferences(), scope,
                maxConnectAttempts = 1, initialBackoffMs = 1, maxAcknowledgeAttempts = 1, acknowledgeBackoffMs = 1,
                log = {},
            )
            billing.start()
            advanceUntilIdle()
            price = billing.price(ProductIds.PRO).value
        }
        return price
    }

    @Composable
    private fun Themed(fontScale: Float = 1f, dark: Boolean = false, content: @Composable () -> Unit) {
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
            DozelogTheme(darkTheme = dark) { content() }
        }
    }

    // region touch targets

    @Test fun sheet_closeAndNotNow_areAtLeast48dp() {
        compose.setContent {
            Themed { ProPromptSheetContent("TEST_PRICE", counts, onCta = {}, onDismiss = {}) }
        }
        compose.onNodeWithContentDescription("Close").assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("Not now").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
    }

    @Test fun sheet_closeAndNotNow_stay48dpAtFontScale2() {
        compose.setContent {
            Themed(fontScale = 2f) { ProPromptSheetContent("TEST_PRICE", counts, onCta = {}, onDismiss = {}) }
        }
        compose.onNodeWithContentDescription("Close").assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("Not now").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
    }

    // The rule allows one setContent per test, so the loops below swap this state instead.
    private val cardTrigger = mutableStateOf(ProTrigger.GROWTH_LOGGED)
    private val cardPrice = mutableStateOf<String?>("TEST_PRICE")
    private val cardCards = ProTrigger.entries.filter { it != ProTrigger.ENTRIES_MILESTONE }

    private fun setCardContent(counts: List<Int>? = null) {
        compose.setContent {
            Themed {
                ProPromptCard(
                    cardTrigger.value, cardPrice.value, onCta = {}, onDismiss = {},
                    trendsPreviewCounts = counts.takeIf { cardTrigger.value == ProTrigger.TRENDS_WEEK_FULL },
                )
            }
        }
    }

    private fun showCard(trigger: ProTrigger, price: String? = "TEST_PRICE") {
        compose.runOnUiThread {
            cardTrigger.value = trigger
            cardPrice.value = price
        }
        compose.waitForIdle()
    }

    @Test fun card_closeAndNotNow_areAtLeast48dp_forEveryCard() {
        setCardContent()
        for (trigger in cardCards) {
            showCard(trigger)
            compose.onNodeWithContentDescription("Close").assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
            compose.onNodeWithText("Not now").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
            compose.onNodeWithText("Get Pro · TEST_PRICE").assertHeightIsAtLeast(48.dp)
        }
    }

    @Test fun sheet_primaryButton_is56dpHighAtLeast() {
        compose.setContent {
            Themed { ProPromptSheetContent("TEST_PRICE", counts, onCta = {}, onDismiss = {}) }
        }
        compose.onNodeWithText("Get Pro · TEST_PRICE").assertHeightIsAtLeast(56.dp)
    }

    // endregion

    // region price

    @Test fun cta_readsTheBillingPrice_orJustGetPro() {
        val price = priceFromBilling(ProductResult.Loaded("TEST_PRICE"))
        assertEquals("TEST_PRICE", price)
        compose.setContent {
            Themed { ProPromptSheetContent(price, counts, onCta = {}, onDismiss = {}) }
        }
        compose.onNodeWithText("Get Pro · TEST_PRICE").assertExists()
    }

    @Test fun cta_withNoPrice_readsGetPro() {
        val price = priceFromBilling(ProductResult.Unavailable)
        assertEquals(null, price)
        compose.setContent {
            Themed { ProPromptSheetContent(price, counts, onCta = {}, onDismiss = {}) }
        }
        compose.onNodeWithText("Get Pro").assertExists()
        compose.onAllNodesWithContentDescription("TEST_PRICE").assertCountEquals(0)
    }

    @Test fun card_cta_readsThePrice_orJustGetPro() {
        setCardContent()
        compose.onNodeWithText("Get Pro · TEST_PRICE").assertExists()
        showCard(ProTrigger.GROWTH_LOGGED, price = null)
        compose.onNodeWithText("Get Pro").assertExists()
        compose.onAllNodesWithContentDescription("TEST_PRICE").assertCountEquals(0)
    }

    // endregion

    // region scrolling and copy

    @Test fun sheet_contentScrolls_atFontScale2() {
        compose.setContent {
            Themed(fontScale = 2f) {
                ProPromptSheetContent(
                    "TEST_PRICE", counts, onCta = {}, onDismiss = {},
                    modifier = Modifier.height(320.dp),
                )
            }
        }
        compose.onNodeWithTag(PRO_PROMPT_SHEET_CONTENT_TAG).assert(hasScrollAction())
        compose.onNodeWithTag(PRO_PROMPT_SHEET_CONTENT_TAG).performScrollToNode(hasText("Not now"))
        compose.onNodeWithText("Not now").assertIsDisplayed()
    }

    @Test fun sheet_showsTitleSubtitleBenefitsAndPreview() {
        compose.setContent {
            Themed { ProPromptSheetContent("TEST_PRICE", counts, onCta = {}, onDismiss = {}) }
        }
        compose.onNodeWithText("30-day trends, a PDF report and widgets").assertExists()
        compose.onNodeWithText("One-time purchase. Everything you use for free today stays free.").assertExists()
        compose.onNodeWithText("30-day trends (Pro)").assertExists()
        compose.onNodeWithContentDescription("Preview of 30-day trends").assertExists()
        compose.onNodeWithText("30-day, 90-day and all-time trends").assertExists()
        compose.onNodeWithText("A PDF report you can take to a doctor visit").assertExists()
        compose.onNodeWithText("Home-screen widget and Quick Settings tiles").assertExists()
    }

    @Test fun sheet_rendersInDarkTheme() {
        compose.setContent {
            Themed(dark = true) { ProPromptSheetContent("TEST_PRICE", counts, onCta = {}, onDismiss = {}) }
        }
        compose.onNodeWithText("Get Pro · TEST_PRICE").assertExists()
    }

    @Test fun card_bodyHasNoLineCapAtFontScale2() {
        compose.setContent {
            Themed(fontScale = 2f) {
                ProPromptCard(ProTrigger.SECOND_BABY_ADDED, "TEST_PRICE", onCta = {}, onDismiss = {})
            }
        }
        compose.onNodeWithText(
            "You can already log two babies on the free plan. Pro adds any number of active babies, and a PDF per baby. One-time purchase.",
        ).assertExists()
    }

    // endregion

    // region card

    @Test fun card_hasNoLockIcon_andOnlyTheCloseIcon() {
        setCardContent(counts)
        for (trigger in cardCards) {
            showCard(trigger)
            compose.onAllNodesWithContentDescription("lock", substring = true, ignoreCase = true).assertCountEquals(0)
            compose.onAllNodesWithContentDescription("Close").assertCountEquals(1)
        }
    }

    @Test fun trendsCard_showsTheBlurredPreviewAndItsLabel() {
        compose.setContent {
            Themed {
                ProPromptCard(
                    ProTrigger.TRENDS_WEEK_FULL, "TEST_PRICE", onCta = {}, onDismiss = {}, trendsPreviewCounts = counts,
                )
            }
        }
        compose.onNodeWithText("30 days · Pro").assertExists()
        compose.onNodeWithContentDescription("Preview of 30-day trends").assertExists()
        compose.onNodeWithText("See 30 days, 90 days and All time").assertExists()
    }

    @Test fun otherCards_haveNoPreview() {
        compose.setContent {
            Themed { ProPromptCard(ProTrigger.GROWTH_LOGGED, "TEST_PRICE", onCta = {}, onDismiss = {}) }
        }
        compose.onAllNodesWithContentDescription("Preview of 30-day trends").assertCountEquals(0)
    }

    // endregion
}
