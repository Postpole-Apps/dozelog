package com.postpole.dozelog.ui.pro

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.postpole.dozelog.ads.DismissMethod
import com.postpole.dozelog.ads.ProTrigger
import com.postpole.dozelog.billing.BillingGateway
import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.billing.OwnedPurchase
import com.postpole.dozelog.billing.ProductIds
import com.postpole.dozelog.billing.ProductResult
import com.postpole.dozelog.billing.PurchaseUpdate
import com.postpole.dozelog.ui.theme.DozelogTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
class ProPromptUiTest {
    @get:Rule val rule = createComposeRule()

    @get:Rule val tmp = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After fun tearDown() = scope.cancel()

    private val counts = List(30) { if (it % 4 == 3) 0 else (it % 7) + 1 }
    private val dismissals = CopyOnWriteArrayList<DismissMethod>()
    private val ctaTaps = CopyOnWriteArrayList<Unit>()

    private class PriceGateway(private val product: ProductResult) : BillingGateway {
        override val updates: Flow<PurchaseUpdate> = MutableSharedFlow()
        override val disconnects: Flow<Unit> = MutableSharedFlow()
        override suspend fun connect() = true
        override suspend fun queryProduct(productId: String) = product
        override suspend fun queryPurchases(): List<OwnedPurchase>? = emptyList()
        override fun launchPurchase(activity: Activity, productId: String) = true
        override suspend fun acknowledge(token: String) = true
    }

    /** The price as the app reads it: from [BillingRepository.price] over a fake gateway. */
    private fun priceFrom(product: ProductResult): String? = runBlocking {
        val store = PreferenceDataStoreFactory.create(scope = scope) { File(tmp.root, "price.preferences_pb") }
        val repo = BillingRepository(PriceGateway(product), store, scope, log = {})
        repo.refresh()
        repo.price(ProductIds.PRO).value
    }

    @Composable
    private fun Themed(fontScale: Float = 1f, content: @Composable () -> Unit) {
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
            DozelogTheme(darkTheme = false) { content() }
        }
    }

    private fun showSheet(price: String?, fontScale: Float = 1f) = rule.setContent {
        Themed(fontScale) {
            ProPromptSheetContent(
                price = price,
                dailyFeedCounts = counts,
                onCta = { ctaTaps += Unit },
                onDismiss = { dismissals += it },
            )
        }
    }

    private fun showCard(trigger: ProTrigger, price: String?, preview: Boolean = false) = rule.setContent {
        Themed {
            ProPromptCard(
                trigger = trigger,
                price = price,
                trendsPreview = counts.takeIf { preview },
                onCta = { ctaTaps += Unit },
                onDismiss = { dismissals += it },
            )
        }
    }

    @Test fun sheet_closeAndNotNow_areAtLeast48dp() {
        showSheet("TEST_PRICE")
        rule.onNodeWithContentDescription("Close").assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        rule.onNodeWithText("Not now").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
    }

    @Test fun card_closeAndNotNow_areAtLeast48dp() {
        showCard(ProTrigger.GROWTH_LOGGED, "TEST_PRICE")
        rule.onNodeWithContentDescription("Close").assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        rule.onNodeWithText("Not now").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
    }

    @Test fun cta_readsTheFormattedPriceFromBilling() {
        val price = priceFrom(ProductResult.Loaded("TEST_PRICE"))
        assertEquals("TEST_PRICE", price)
        showSheet(price)
        rule.onNodeWithText("Get Pro · TEST_PRICE").performScrollTo().assertHeightIsAtLeast(56.dp).assertIsDisplayed()
    }

    @Test fun cta_withoutAPrice_justSaysGetPro() {
        val price = priceFrom(ProductResult.Unavailable)
        assertEquals(null, price)
        showSheet(price)
        rule.onNodeWithText("Get Pro").performScrollTo().assertIsDisplayed()
        rule.onAllNodes(SemanticsMatcher("has a price") { node ->
            node.config.getOrNull(SemanticsProperties.Text)?.any { it.text.contains("·") } == true
        }).let { assertTrue(it.fetchSemanticsNodes().isEmpty()) }
    }

    @Test fun cardCta_followsTheSamePriceRule() {
        showCard(ProTrigger.SECOND_BABY_ADDED, "TEST_PRICE")
        rule.onNodeWithText("Get Pro · TEST_PRICE").assertHeightIsAtLeast(48.dp)
    }

    @Test fun cardCta_withoutAPrice() {
        showCard(ProTrigger.SECOND_BABY_ADDED, null)
        rule.onNodeWithText("Get Pro").assertHeightIsAtLeast(48.dp)
    }

    @Test fun sheet_contentScrolls_atFontScale2() {
        showSheet("TEST_PRICE", fontScale = 2f)
        rule.onNodeWithTag(PRO_SHEET_CONTENT_TAG).assert(hasScrollAction())
        rule.onNodeWithText("Not now").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        rule.onNodeWithContentDescription("Close").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
    }

    @Test fun card_atFontScale2_buttonsStayAtLeast48dp() {
        rule.setContent {
            Themed(fontScale = 2f) {
                ProPromptCard(
                    trigger = ProTrigger.GROWTH_LOGGED,
                    price = "TEST_PRICE",
                    trendsPreview = null,
                    onCta = { ctaTaps += Unit },
                    onDismiss = { dismissals += it },
                )
            }
        }
        rule.onNodeWithContentDescription("Close").assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        rule.onNodeWithText("Not now").assertHeightIsAtLeast(48.dp)
        rule.onNodeWithText("Get Pro · TEST_PRICE").assertHeightIsAtLeast(48.dp)
    }

    @Test fun sheet_buttonsReportTheirDismissMethod() {
        showSheet("TEST_PRICE")
        rule.onNodeWithContentDescription("Close").performClick()
        rule.onNodeWithText("Not now").performScrollTo().performClick()
        rule.onNodeWithText("Get Pro · TEST_PRICE").performScrollTo().performClick()
        assertEquals(listOf(DismissMethod.CLOSE, DismissMethod.NOT_NOW), dismissals.toList())
        assertEquals(1, ctaTaps.size)
    }

    @Test fun sheet_hasThePreviewAndTheBenefits() {
        showSheet("TEST_PRICE")
        rule.onNodeWithText("30-day trends (Pro)").assertIsDisplayed()
        rule.onNodeWithContentDescription("Preview of 30-day trends").assertIsDisplayed()
        rule.onNodeWithText("30-day, 90-day and all-time trends").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("A PDF report and CSV export").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Home-screen widget and Quick Settings tiles").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("More than 2 babies, 7-day share, all-time search and custom feed reminders")
            .performScrollTo().assertIsDisplayed()
    }

    @Test fun growthCard_hasNoLockIcon() = assertNoLockIcon(ProTrigger.GROWTH_LOGGED)

    @Test fun secondBabyCard_hasNoLockIcon() = assertNoLockIcon(ProTrigger.SECOND_BABY_ADDED)

    @Test fun trendsCard_hasNoLockIcon() = assertNoLockIcon(ProTrigger.TRENDS_WEEK_FULL)

    /** Only the close button (and the Trends preview chart) may carry a content description: no lock. */
    private fun assertNoLockIcon(trigger: ProTrigger) {
        showCard(trigger, "TEST_PRICE", preview = trigger == ProTrigger.TRENDS_WEEK_FULL)
        val described = rule.onAllNodes(
            SemanticsMatcher("has a description") {
                it.config.getOrNull(SemanticsProperties.ContentDescription) != null
            },
        ).fetchSemanticsNodes().flatMap { it.config[SemanticsProperties.ContentDescription] }
        val allowed = setOf("Close", "Preview of 30-day trends")
        assertTrue("$described", described.all { it in allowed })
        assertTrue("$described", described.none { it.contains("lock", ignoreCase = true) })
    }

    @Test fun trendsCard_showsThePreviewAndItsLabel() {
        showCard(ProTrigger.TRENDS_WEEK_FULL, "TEST_PRICE", preview = true)
        rule.onNodeWithContentDescription("Preview of 30-day trends").assertIsDisplayed()
        rule.onNodeWithText("30 days · Pro").assertIsDisplayed()
        rule.onNodeWithText("See 30 days, 90 days and All time").assertIsDisplayed()
    }

    @Test fun card_bodyHasNoLineCap_at200Percent() {
        setCardAtScale(2f)
        rule.onNodeWithText(
            "You can already log two babies on the free plan. Pro adds any number of active babies, and a PDF per baby. One-time purchase.",
        ).assertIsDisplayed()
    }

    private fun setCardAtScale(scale: Float) = rule.setContent {
        Themed(scale) {
            ProPromptCard(ProTrigger.SECOND_BABY_ADDED, "TEST_PRICE", onCta = {}, onDismiss = {})
        }
    }
}
