package com.postpole.dozelog.ads

import android.app.Activity
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.lifecycle.SavedStateHandle
import com.postpole.dozelog.billing.BillingGateway
import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.billing.OwnedPurchase
import com.postpole.dozelog.billing.ProductIds
import com.postpole.dozelog.billing.ProductResult
import com.postpole.dozelog.billing.PurchaseStatus
import com.postpole.dozelog.billing.PurchaseUpdate
import com.postpole.dozelog.telemetry.GuardedTelemetry
import com.postpole.dozelog.telemetry.MethodParam
import com.postpole.dozelog.telemetry.RecordingSink
import com.postpole.dozelog.telemetry.TriggerParam
import com.postpole.dozelog.ui.Routes
import com.postpole.dozelog.ui.pro.ProViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class ProPromptEventsTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var h: PromptHarness

    @Before fun setUp() {
        h = PromptHarness(tmp.root)
    }

    @After fun tearDown() = h.close()

    private fun eventNames() = h.sink.events.map { it.first }

    @Test fun shownDismissedAndCta_carryOnlyTheEnumParams() = runBlocking {
        h.reachSheetEligibility()
        h.stats.entryCount = 50
        h.coordinator.onEntrySaved()
        val sheet = h.coordinator.currentPrompt(PromptScreen.TODAY)!!
        h.coordinator.onShown(sheet)
        h.coordinator.onDismissed(sheet, DismissMethod.CLOSE)

        h.stats.days = 20
        h.coordinator.registerCardSlot(PromptScreen.TODAY)
        h.newSession(24 * 60 * 60 * 1000L)
        h.coordinator.onGrowthSaved(PromptScreen.TODAY)
        val card = h.coordinator.currentPrompt(PromptScreen.TODAY)!!
        h.coordinator.onShown(card)
        h.coordinator.onCta(card)

        until { h.sink.events.size == 4 }
        assertEquals(
            listOf(
                "pro_prompt_shown" to mapOf("trigger" to "entries_milestone", "surface" to "sheet"),
                "pro_prompt_dismissed" to mapOf("trigger" to "entries_milestone", "surface" to "sheet", "method" to "close"),
                "pro_prompt_shown" to mapOf("trigger" to "growth_logged", "surface" to "card"),
                "pro_prompt_cta_tap" to mapOf("trigger" to "growth_logged", "surface" to "card"),
            ),
            h.sink.events.toList().take(4),
        )
    }

    @Test fun dismissMethods_mapToCloseNotNowSwipe() {
        assertEquals(MethodParam.CLOSE, DismissMethod.CLOSE.param)
        assertEquals(MethodParam.NOT_NOW, DismissMethod.NOT_NOW.param)
        assertEquals(MethodParam.SWIPE, DismissMethod.SWIPE.param)
        assertEquals(listOf("close", "not_now", "swipe"), DismissMethod.entries.map { it.param.wire })
    }

    @Test fun everyDismissMethodIsLoggedWithItsWireValue() = runBlocking {
        h.reachSheetEligibility()
        h.stats.days = 20
        h.coordinator.registerCardSlot(PromptScreen.TODAY)
        for (method in DismissMethod.entries) {
            h.coordinator.onDismissed(ActivePrompt(ProTrigger.GROWTH_LOGGED, PromptScreen.TODAY), method)
        }
        until { h.sink.events.size == 3 }
        assertEquals(
            listOf("close", "not_now", "swipe"),
            h.sink.events.map { it.second["method"] },
        )
    }

    @Test fun cta_navigatesWithAutoTrigger() {
        val expected = mapOf(
            ProTrigger.ENTRIES_MILESTONE to "pro?trigger=auto_entries_milestone",
            ProTrigger.TRENDS_WEEK_FULL to "pro?trigger=auto_trends_week_full",
            ProTrigger.GROWTH_LOGGED to "pro?trigger=auto_growth_logged",
            ProTrigger.SECOND_BABY_ADDED to "pro?trigger=auto_second_baby_added",
        )
        for (trigger in ProTrigger.entries) {
            assertEquals(expected[trigger], Routes.pro(trigger.autoParam.wire))
        }
        assertEquals("pro?trigger={trigger}", Routes.PRO_PATTERN)
    }

    @Test fun triggerArgument_mapsToTheFunnelValue_andUnknownFallsBackToSettings() {
        for (trigger in ProTrigger.entries) {
            assertEquals(trigger.autoParam, ProViewModel.triggerFromArg(trigger.autoParam.wire))
        }
        assertEquals(TriggerParam.SETTINGS, ProViewModel.triggerFromArg("settings"))
        assertEquals(TriggerParam.SETTINGS, ProViewModel.triggerFromArg(null))
        assertEquals(TriggerParam.SETTINGS, ProViewModel.triggerFromArg("entries_milestone"))
        assertEquals(TriggerParam.SETTINGS, ProViewModel.triggerFromArg("some free text"))
    }

    private class FakeGateway : BillingGateway {
        val updatesFlow = MutableSharedFlow<PurchaseUpdate>(extraBufferCapacity = 16)
        override val updates: Flow<PurchaseUpdate> = updatesFlow
        override val disconnects: Flow<Unit> = MutableSharedFlow()
        override suspend fun connect() = true
        override suspend fun queryProduct(productId: String): ProductResult = ProductResult.Loaded("TEST_PRICE")
        override suspend fun queryPurchases(): List<OwnedPurchase>? = emptyList()
        override fun launchPurchase(activity: Activity, productId: String) = true
        override suspend fun acknowledge(token: String) = true
    }

    private fun billingStore(scope: CoroutineScope, name: String) =
        PreferenceDataStoreFactory.create(scope = scope) { File(tmp.root, "$name.preferences_pb") }

    private fun billing(
        gateway: FakeGateway,
        store: androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>,
        scope: CoroutineScope,
        sink: RecordingSink,
    ) = BillingRepository(gateway, store, scope, log = {}, telemetry = GuardedTelemetry(sink, debug = true))

    @Test fun proScreenView_logsTheTrigger() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val sink = RecordingSink()
            val telemetry = GuardedTelemetry(sink, debug = true)
            val repo = billing(FakeGateway(), billingStore(scope, "view"), scope, sink)
            ProViewModel(repo, telemetry, SavedStateHandle(mapOf("trigger" to "auto_growth_logged")))
            ProViewModel(repo, telemetry, SavedStateHandle())
            assertEquals(
                listOf(
                    "pro_screen_view" to mapOf("trigger" to "auto_growth_logged", "product" to "pro"),
                    "pro_screen_view" to mapOf("trigger" to "settings", "product" to "pro"),
                ),
                sink.events.toList(),
            )
        } finally {
            scope.cancel()
        }
    }

    @Test fun purchaseStartedAndPurchase_carryTheSameTrigger() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val sink = RecordingSink()
            val gateway = FakeGateway()
            val store = billingStore(scope, "purchase")
            val repo = billing(gateway, store, scope, sink)
            repo.start()
            // Let the first refresh finish, so it cannot revoke what the purchase flow grants.
            val ownsPro = booleanPreferencesKey("owns_pro")
            until { repo.price(ProductIds.PRO).value != null && store.data.first()[ownsPro] != null }
            until { gateway.updatesFlow.subscriptionCount.value > 0 }

            val activity = Robolectric.buildActivity(Activity::class.java).get()
            repo.launchPurchase(activity, ProductIds.PRO, TriggerParam.AUTO_ENTRIES_MILESTONE)
            gateway.updatesFlow.emit(
                PurchaseUpdate.Purchases(
                    listOf(OwnedPurchase("tok", PurchaseStatus.PURCHASED, true, listOf(ProductIds.PRO))),
                ),
            )
            until { sink.events.any { it.first == "purchase" } }

            val funnel = sink.events.filter { it.first == "purchase_started" || it.first == "purchase" }
            assertEquals(
                listOf(
                    "purchase_started" to mapOf("trigger" to "auto_entries_milestone", "product" to "pro"),
                    "purchase" to mapOf("trigger" to "auto_entries_milestone", "product" to "pro"),
                ),
                funnel,
            )
        } finally {
            scope.cancel()
        }
    }

    @Test fun noEventIsLoggedWhenNothingIsShown() = runBlocking {
        h.reachSheetEligibility()
        h.stats.entryCount = 50
        h.coordinator.onEntrySaved()
        h.coordinator.currentPrompt(PromptScreen.TODAY)
        assertEquals(emptyList<String>(), eventNames())
    }
}
