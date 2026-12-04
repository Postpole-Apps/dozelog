package com.postpole.dozelog.ads

import android.app.Activity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.SavedStateHandle
import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.billing.OwnedPurchase
import com.postpole.dozelog.billing.ProductIds
import com.postpole.dozelog.billing.PurchaseStatus
import com.postpole.dozelog.billing.PurchaseUpdate
import com.postpole.dozelog.telemetry.GuardedTelemetry
import com.postpole.dozelog.telemetry.MethodParam
import com.postpole.dozelog.telemetry.RecordingSink
import com.postpole.dozelog.telemetry.TriggerParam
import com.postpole.dozelog.ui.Routes
import com.postpole.dozelog.ui.pro.ProPromptCard
import com.postpole.dozelog.ui.pro.ProPromptSheetContent
import com.postpole.dozelog.ui.pro.ProViewModel
import com.postpole.dozelog.ui.theme.DozelogTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.CopyOnWriteArrayList

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ProPromptEventsTest {
    @get:Rule val compose = createComposeRule()

    private val allowedParamNames = setOf("trigger", "surface", "method")

    // region the three events

    @Test fun shownDismissedAndCta_carryOnlyEnumParams_forEveryTrigger() = runTest {
        for (trigger in ProTrigger.entries) {
            val h = ProPromptHarness(this)
            h.start()
            h.reachEligibility()
            val prompt = ActivePrompt(trigger, hostScreen(trigger))
            h.coordinator.onShown(prompt)
            h.coordinator.onDismissed(prompt, MethodParam.NOT_NOW)
            h.coordinator.onCta(prompt)
            h.settle()

            assertEquals(listOf("pro_prompt_shown", "pro_prompt_dismissed", "pro_prompt_cta_tap"), h.eventNames())
            val surface = trigger.surface.param.wire
            assertEquals(mapOf("trigger" to trigger.key, "surface" to surface), h.sink.events[0].second)
            assertEquals(
                mapOf("trigger" to trigger.key, "surface" to surface, "method" to "not_now"),
                h.sink.events[1].second,
            )
            assertEquals(mapOf("trigger" to trigger.key, "surface" to surface), h.sink.events[2].second)
            h.sink.events.forEach { (_, params) ->
                assertTrue(allowedParamNames.containsAll(params.keys))
                assertTrue("only strings", params.values.all { it is String })
            }
        }
    }

    @Test fun showing_logsOncePerPrompt_evenIfTheUiAsksAgain() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility()
        val prompt = ActivePrompt(ProTrigger.GROWTH_LOGGED, PromptScreen.GROWTH)
        h.coordinator.onShown(prompt)
        h.coordinator.onShown(prompt)
        h.settle()
        assertEquals(listOf("pro_prompt_shown"), h.eventNames())
    }

    @Test fun surfaceValues_areSheetForTheMilestone_cardForTheRest() {
        assertEquals("sheet", ProTrigger.ENTRIES_MILESTONE.surface.param.wire)
        listOf(ProTrigger.TRENDS_WEEK_FULL, ProTrigger.GROWTH_LOGGED, ProTrigger.SECOND_BABY_ADDED)
            .forEach { assertEquals("card", it.surface.param.wire) }
    }

    // endregion

    // region dismiss method mapping

    private fun methodsFromSheet(click: (androidx.compose.ui.test.junit4.ComposeContentTestRule) -> Unit): List<MethodParam> {
        val methods = CopyOnWriteArrayList<MethodParam>()
        compose.setContent {
            DozelogTheme(darkTheme = false) {
                ProPromptSheetContent(
                    price = "TEST_PRICE",
                    previewCounts = List(30) { 0 },
                    onCta = {},
                    onDismiss = { methods += it },
                )
            }
        }
        click(compose)
        return methods
    }

    @Test fun sheet_closeX_isClose() {
        val methods = methodsFromSheet { it.onNodeWithContentDescription("Close").performClick() }
        assertEquals(listOf(MethodParam.CLOSE), methods)
        assertEquals("close", methods.single().wire)
    }

    @Test fun sheet_notNow_isNotNow() {
        val methods = methodsFromSheet { it.onNodeWithText("Not now").performScrollTo().performClick() }
        assertEquals(listOf(MethodParam.NOT_NOW), methods)
        assertEquals("not_now", methods.single().wire)
    }

    @Test fun card_closeAndNotNow_mapTheSameWay() {
        val methods = CopyOnWriteArrayList<MethodParam>()
        compose.setContent {
            DozelogTheme(darkTheme = false) {
                ProPromptCard(ProTrigger.GROWTH_LOGGED, price = null, onCta = {}, onDismiss = { methods += it })
            }
        }
        compose.onNodeWithContentDescription("Close").performClick()
        compose.onNodeWithText("Not now").performClick()
        assertEquals(listOf(MethodParam.CLOSE, MethodParam.NOT_NOW), methods)
    }

    @Test fun swipeMapping_isTheThirdWireValue() {
        // Swipe down, scrim tap and back all reach `onDismissRequest`, which reports SWIPE.
        assertEquals("swipe", MethodParam.SWIPE.wire)
        assertEquals(listOf("close", "not_now", "swipe"), MethodParam.entries.map { it.wire })
    }

    // endregion

    // region the funnel

    @Test fun cta_navigatesWithAutoTrigger() {
        assertEquals("pro?trigger=auto_entries_milestone", Routes.pro(ProTrigger.ENTRIES_MILESTONE.autoParam))
        assertEquals("pro?trigger=auto_trends_week_full", Routes.pro(ProTrigger.TRENDS_WEEK_FULL.autoParam))
        assertEquals("pro?trigger=auto_growth_logged", Routes.pro(ProTrigger.GROWTH_LOGGED.autoParam))
        assertEquals("pro?trigger=auto_second_baby_added", Routes.pro(ProTrigger.SECOND_BABY_ADDED.autoParam))
        assertEquals("pro?trigger=settings", Routes.pro(TriggerParam.SETTINGS))
        ProTrigger.entries.forEach {
            assertEquals("auto_${it.key}", it.autoParam.wire)
        }
    }

    private class Funnel(val billing: BillingRepository, val sink: RecordingSink, val gateway: TestBillingGateway) {
        val telemetry = GuardedTelemetry(sink, debug = true)
    }

    private fun kotlinx.coroutines.test.TestScope.funnel(): Funnel {
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler))
        val gateway = TestBillingGateway()
        val sink = RecordingSink()
        val billing = BillingRepository(
            gateway, InMemoryPreferences(), scope,
            maxConnectAttempts = 1, initialBackoffMs = 1,
            maxAcknowledgeAttempts = 1, acknowledgeBackoffMs = 1,
            log = {}, telemetry = GuardedTelemetry(sink, debug = true),
        )
        return Funnel(billing, sink, gateway)
    }

    @Test fun proScreenView_logsTheAutoTrigger() = runTest {
        for (trigger in ProTrigger.entries) {
            val f = funnel()
            ProViewModel(f.billing, f.telemetry, SavedStateHandle(mapOf("trigger" to trigger.autoParam.wire)))
            val view = f.sink.events.single { it.first == "pro_screen_view" }.second
            assertEquals(mapOf("trigger" to "auto_${trigger.key}", "product" to "pro"), view)
        }
    }

    @Test fun proScreenView_fromSettings_orWithoutAnArgument_isSettings() = runTest {
        val noArg = funnel()
        ProViewModel(noArg.billing, noArg.telemetry, SavedStateHandle())
        assertEquals(
            mapOf("trigger" to "settings", "product" to "pro"),
            noArg.sink.events.single { it.first == "pro_screen_view" }.second,
        )
        val junk = funnel()
        ProViewModel(junk.billing, junk.telemetry, SavedStateHandle(mapOf("trigger" to "a user typed this")))
        assertEquals(
            mapOf("trigger" to "settings", "product" to "pro"),
            junk.sink.events.single { it.first == "pro_screen_view" }.second,
        )
    }

    @Test fun purchaseStartedAndPurchase_carryTheSameTrigger_andProduct() = runTest {
        val f = funnel()
        val activity = Robolectric.buildActivity(Activity::class.java).get()
        f.billing.start()
        advanceUntilIdle()
        val vm = ProViewModel(
            f.billing, f.telemetry, SavedStateHandle(mapOf("trigger" to "auto_growth_logged")),
        )
        vm.buy(activity)
        advanceUntilIdle()
        f.gateway.updatesFlow.emit(
            PurchaseUpdate.Purchases(
                listOf(OwnedPurchase("tok", PurchaseStatus.PURCHASED, true, listOf(ProductIds.PRO))),
            ),
        )
        advanceUntilIdle()

        val expected = mapOf("trigger" to "auto_growth_logged", "product" to "pro")
        assertEquals(expected, f.sink.events.single { it.first == "purchase_started" }.second)
        assertEquals(expected, f.sink.events.single { it.first == "purchase" }.second)
        assertEquals(listOf(ProductIds.PRO), f.gateway.launched.toList())
    }

    @Test fun purchaseFromSettings_keepsTriggerSettings() = runTest {
        val f = funnel()
        val activity = Robolectric.buildActivity(Activity::class.java).get()
        f.billing.start()
        advanceUntilIdle()
        ProViewModel(f.billing, f.telemetry, SavedStateHandle()).buy(activity)
        advanceUntilIdle()
        assertEquals(
            mapOf("trigger" to "settings", "product" to "pro"),
            f.sink.events.single { it.first == "purchase_started" }.second,
        )
    }

    // endregion
}
