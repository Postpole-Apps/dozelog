package com.postpole.dozelog.billing

import android.app.Activity
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import com.postpole.dozelog.telemetry.AllowedEvent
import com.postpole.dozelog.telemetry.AllowedParam
import com.postpole.dozelog.telemetry.Breadcrumb
import com.postpole.dozelog.telemetry.CrashKey
import com.postpole.dozelog.telemetry.EntitlementParam
import com.postpole.dozelog.telemetry.ProductParam
import com.postpole.dozelog.telemetry.ScreenName
import com.postpole.dozelog.telemetry.Telemetry
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

private class FakeGateway : BillingGateway {
    val updatesFlow = MutableSharedFlow<PurchaseUpdate>(extraBufferCapacity = 16)
    override val updates: Flow<PurchaseUpdate> = updatesFlow
    val disconnectsFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    override val disconnects: Flow<Unit> = disconnectsFlow

    var connectFailures = 0
    var connectCalls = 0
    var queryPurchasesCalls = 0

    /** Answer for any product without its own entry in [productById]. */
    var product: ProductResult = ProductResult.Loaded("$4.99")
    val productById = mutableMapOf<String, ProductResult>()
    val queriedProducts = CopyOnWriteArrayList<String>()
    var owned: List<OwnedPurchase>? = emptyList()
    var acknowledgeFailures = 0
    val acknowledged = mutableListOf<String>()
    val launched = mutableListOf<String>()

    override suspend fun connect(): Boolean {
        connectCalls++
        if (connectFailures > 0) {
            connectFailures--
            return false
        }
        return true
    }

    override suspend fun queryProduct(productId: String): ProductResult {
        queriedProducts += productId
        return productById[productId] ?: product
    }

    override suspend fun queryPurchases(): List<OwnedPurchase>? {
        queryPurchasesCalls++
        return owned
    }

    override fun launchPurchase(activity: Activity, productId: String): Boolean {
        launched += productId
        return launchResult
    }

    var launchResult = true
    override suspend fun acknowledge(token: String): Boolean {
        acknowledged += token
        if (acknowledgeFailures > 0) {
            acknowledgeFailures--
            return false
        }
        return true
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class BillingRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    private val gateway = FakeGateway()
    private lateinit var dataStore: DataStore<Preferences>

    private fun TestScope.repo(): BillingRepository {
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler))
        dataStore = PreferenceDataStoreFactory.create(scope = scope) { File(tmp.root, "t.preferences_pb") }
        return BillingRepository(
            gateway, dataStore, scope,
            maxConnectAttempts = 3, initialBackoffMs = 10,
            maxAcknowledgeAttempts = 3, acknowledgeBackoffMs = 10,
            log = {},
        )
    }

    private val purchased = OwnedPurchase("tok", PurchaseStatus.PURCHASED, acknowledged = false, productIds = listOf(ProductIds.PRO))
    private val removeAdsPurchased =
        OwnedPurchase("tok-ra", PurchaseStatus.PURCHASED, acknowledged = true, productIds = listOf(ProductIds.REMOVE_ADS))
    private val pendingPro = OwnedPurchase("tok", PurchaseStatus.PENDING, false, listOf(ProductIds.PRO))

    @Test fun purchased_grantsProAndAcknowledges() = runTest {
        val repo = repo()
        gateway.owned = listOf(purchased)
        repo.start()
        advanceUntilIdle()
        assertTrue(repo.isPro.value)
        assertEquals(listOf("tok"), gateway.acknowledged)
        assertEquals("$4.99", repo.price(ProductIds.PRO).value)
    }

    @Test fun alreadyAcknowledged_isNotAcknowledgedAgain() = runTest {
        val repo = repo()
        gateway.owned = listOf(purchased.copy(acknowledged = true))
        repo.start()
        advanceUntilIdle()
        assertTrue(repo.isPro.value)
        assertTrue(gateway.acknowledged.isEmpty())
    }

    @Test fun pending_doesNotGrantPro() = runTest {
        val repo = repo()
        repo.start()
        advanceUntilIdle()
        gateway.updatesFlow.emit(PurchaseUpdate.Purchases(listOf(pendingPro)))
        advanceUntilIdle()
        assertFalse(repo.isPro.value)
        assertTrue(repo.pending(ProductIds.PRO).value)
        assertFalse(repo.pending(ProductIds.REMOVE_ADS).value)
        assertTrue(gateway.acknowledged.isEmpty())
    }

    @Test fun pending_thenPurchased_grantsPro() = runTest {
        val repo = repo()
        gateway.owned = listOf(pendingPro)
        repo.start()
        advanceUntilIdle()
        assertFalse(repo.isPro.value)
        gateway.owned = listOf(purchased)
        repo.restore()
        advanceUntilIdle()
        assertTrue(repo.isPro.value)
        assertFalse(repo.pending(ProductIds.PRO).value)
    }

    @Test fun itemAlreadyOwned_restoresFromPlay() = runTest {
        val repo = repo()
        repo.start()
        advanceUntilIdle()
        assertFalse(repo.isPro.value)
        gateway.owned = listOf(purchased.copy(acknowledged = true))
        gateway.updatesFlow.emit(PurchaseUpdate.AlreadyOwned)
        advanceUntilIdle()
        assertTrue(repo.isPro.value)
    }

    @Test fun refund_revokesCachedPro() = runTest {
        val repo = repo()
        gateway.owned = listOf(purchased)
        repo.start()
        advanceUntilIdle()
        assertTrue(repo.isPro.value)
        gateway.owned = emptyList() // refunded / revoked
        repo.restore()
        advanceUntilIdle()
        assertFalse(repo.isPro.value)
    }

    @Test fun failedQuery_keepsCachedPro() = runTest {
        val repo = repo()
        gateway.owned = listOf(purchased)
        repo.start()
        advanceUntilIdle()
        gateway.owned = null // Play query failed: must not revoke
        repo.restore()
        advanceUntilIdle()
        assertTrue(repo.isPro.value)
    }

    @Test fun connect_retriesWithBackoff() = runTest {
        val repo = repo()
        gateway.connectFailures = 2
        gateway.owned = listOf(purchased)
        repo.start()
        advanceUntilIdle()
        assertEquals(3, gateway.connectCalls)
        assertTrue(repo.isPro.value)
    }

    @Test fun acknowledgeFailure_isRetried() = runTest {
        val repo = repo()
        gateway.owned = listOf(purchased)
        gateway.acknowledgeFailures = 2
        repo.start()
        advanceUntilIdle()
        assertTrue(repo.isPro.value)
        assertEquals(listOf("tok", "tok", "tok"), gateway.acknowledged)
    }

    @Test fun acknowledgeFailure_givesUpAfterMaxAttemptsButKeepsPro() = runTest {
        val repo = repo()
        gateway.owned = listOf(purchased)
        gateway.acknowledgeFailures = 10
        repo.start()
        advanceUntilIdle()
        assertTrue(repo.isPro.value)
        assertEquals(3, gateway.acknowledged.size)
    }

    @Test fun disconnect_triggersRefresh() = runTest {
        val repo = repo()
        repo.start()
        advanceUntilIdle()
        val before = gateway.queryPurchasesCalls
        gateway.owned = listOf(purchased.copy(acknowledged = true))
        gateway.disconnectsFlow.emit(Unit)
        advanceUntilIdle()
        assertEquals(before + 1, gateway.queryPurchasesCalls)
        assertTrue(repo.isPro.value)
    }

    @Test fun foreground_refreshesPurchases() = runTest {
        val repo = repo()
        repo.start()
        advanceUntilIdle()
        gateway.owned = listOf(purchased.copy(acknowledged = true))
        repo.onForeground()
        advanceUntilIdle()
        assertTrue(repo.isPro.value)
    }

    @Test fun unspecifiedState_doesNotGrantPro() = runTest {
        val repo = repo()
        gateway.owned = listOf(OwnedPurchase("tok", PurchaseStatus.UNSPECIFIED, false, listOf(ProductIds.PRO)))
        repo.start()
        advanceUntilIdle()
        assertFalse(repo.isPro.value)
        assertFalse(repo.pending(ProductIds.PRO).value)
        assertTrue(gateway.acknowledged.isEmpty())
    }

    @Test fun canceled_leavesStateUnchanged() = runTest {
        val repo = repo()
        repo.start()
        advanceUntilIdle()
        gateway.updatesFlow.emit(PurchaseUpdate.Canceled)
        advanceUntilIdle()
        assertFalse(repo.isPro.value)
        assertFalse(repo.pending(ProductIds.PRO).value)
        assertEquals("$4.99", repo.price(ProductIds.PRO).value)
    }

    @Test fun error_leavesStateUnchangedAndEmitsMessage() = runTest {
        val repo = repo()
        gateway.owned = listOf(purchased)
        repo.start()
        advanceUntilIdle()
        gateway.updatesFlow.emit(PurchaseUpdate.Error(6))
        advanceUntilIdle()
        assertTrue(repo.isPro.value)
        assertFalse(repo.pending(ProductIds.PRO).value)
        assertEquals(BillingMessage.PURCHASE_ERROR, repo.messages.first())
    }

    @Test fun missingProduct_marksUnavailable() = runTest {
        val repo = repo()
        gateway.product = ProductResult.Unavailable
        repo.start()
        advanceUntilIdle()
        assertTrue(repo.productUnavailable(ProductIds.PRO).value)
        assertEquals(null, repo.price(ProductIds.PRO).value)
        assertFalse(repo.isPro.value)
    }

    @Test fun failedProductQuery_isNotUnavailable() = runTest {
        val repo = repo()
        gateway.product = ProductResult.Failed
        repo.start()
        advanceUntilIdle()
        assertFalse(repo.productUnavailable(ProductIds.PRO).value)
        assertEquals(null, repo.price(ProductIds.PRO).value)
    }

    // ---- Remove ads and Pro together --------------------------------------------------------

    @Test fun restore_queriesBothProducts() = runTest {
        val repo = repo()
        repo.start()
        advanceUntilIdle()
        gateway.queriedProducts.clear()
        gateway.owned = listOf(purchased.copy(acknowledged = true), removeAdsPurchased)
        assertTrue(repo.restore())
        advanceUntilIdle()
        assertEquals(ProductIds.ALL, gateway.queriedProducts.toList())
        assertEquals(Entitlements(ownsPro = true, ownsRemoveAds = true), repo.entitlements.value)
    }

    @Test fun price_ofRemoveAds_comesFromProductDetailsFormattedPrice() = runTest {
        val repo = repo()
        gateway.productById[ProductIds.REMOVE_ADS] = ProductResult.Loaded("₹199", priceMicros = 199_000_000, currencyCode = "INR")
        gateway.productById[ProductIds.PRO] = ProductResult.Loaded("₹499", priceMicros = 499_000_000, currencyCode = "INR")
        repo.start()
        advanceUntilIdle()
        assertEquals("₹199", repo.price(ProductIds.REMOVE_ADS).value)
        assertEquals("₹499", repo.price(ProductIds.PRO).value)
    }

    @Test fun removeAds_onlyHidesAdsAndIsNotPro() = runTest {
        val repo = repo()
        gateway.owned = listOf(removeAdsPurchased)
        repo.start()
        advanceUntilIdle()
        assertEquals(Entitlements(ownsPro = false, ownsRemoveAds = true), repo.entitlements.value)
        assertFalse(repo.isPro.value)
        assertTrue(repo.entitlements.value.adsHidden)
    }

    @Test fun refund_ofOneProduct_leavesTheOther() = runTest {
        val repo = repo()
        gateway.owned = listOf(purchased.copy(acknowledged = true), removeAdsPurchased)
        repo.start()
        advanceUntilIdle()
        gateway.owned = listOf(removeAdsPurchased) // Pro refunded
        repo.restore()
        advanceUntilIdle()
        assertEquals(Entitlements(ownsPro = false, ownsRemoveAds = true), repo.entitlements.value)
        gateway.owned = listOf(purchased.copy(acknowledged = true), removeAdsPurchased)
        repo.restore()
        advanceUntilIdle()
        gateway.owned = listOf(purchased.copy(acknowledged = true)) // Remove ads refunded
        repo.restore()
        advanceUntilIdle()
        assertEquals(Entitlements(ownsPro = true, ownsRemoveAds = false), repo.entitlements.value)
    }

    @Test fun pendingRemoveAds_isNotOwned() = runTest {
        val repo = repo()
        gateway.owned = listOf(OwnedPurchase("tok-ra", PurchaseStatus.PENDING, false, listOf(ProductIds.REMOVE_ADS)))
        repo.start()
        advanceUntilIdle()
        assertTrue(repo.pending(ProductIds.REMOVE_ADS).value)
        assertFalse(repo.pending(ProductIds.PRO).value)
        assertFalse(repo.entitlements.value.adsHidden)
    }

    @Test fun purchaseFlow_ofRemoveAds_keepsExistingPro() = runTest {
        val repo = repo()
        gateway.owned = listOf(purchased.copy(acknowledged = true))
        repo.start()
        advanceUntilIdle()
        gateway.updatesFlow.emit(PurchaseUpdate.Purchases(listOf(removeAdsPurchased)))
        advanceUntilIdle()
        assertEquals(Entitlements(ownsPro = true, ownsRemoveAds = true), repo.entitlements.value)
    }

    // ---- Telemetry --------------------------------------------------------------------------

    private class FakeTelemetry : Telemetry {
        val events = CopyOnWriteArrayList<Pair<AllowedEvent, Map<AllowedParam, Any>>>()
        val nonFatals = CopyOnWriteArrayList<Throwable>()
        val entitlementValues = CopyOnWriteArrayList<EntitlementParam>()
        override fun log(event: AllowedEvent, params: Map<AllowedParam, Any>) { events += event to params }
        override fun screen(screen: ScreenName) = Unit
        override fun setEntitlement(value: EntitlementParam) { entitlementValues += value }
        override fun crashKey(key: CrashKey, value: Any) = Unit
        override fun breadcrumb(b: Breadcrumb) = Unit
        override fun recordNonFatal(t: Throwable) { nonFatals += t }
    }

    private fun TestScope.repoWith(telemetry: Telemetry): BillingRepository {
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler))
        dataStore = PreferenceDataStoreFactory.create(scope = scope) { File(tmp.root, "a.preferences_pb") }
        return BillingRepository(
            gateway, dataStore, scope,
            maxConnectAttempts = 3, initialBackoffMs = 10,
            maxAcknowledgeAttempts = 3, acknowledgeBackoffMs = 10,
            log = {}, telemetry = telemetry,
        )
    }

    @Test fun purchaseFlow_logsPurchaseWithProductOnly() = runTest {
        val telemetry = FakeTelemetry()
        val repo = repoWith(telemetry)
        gateway.product = ProductResult.Loaded("₹499", priceMicros = 499_000_000, currencyCode = "INR")
        repo.start()
        advanceUntilIdle()
        gateway.updatesFlow.emit(PurchaseUpdate.Purchases(listOf(purchased)))
        advanceUntilIdle()
        val purchase = telemetry.events.single { it.first == AllowedEvent.PURCHASE }.second
        assertEquals(mapOf<AllowedParam, Any>(AllowedParam.PRODUCT to ProductParam.PRO), purchase)
    }

    @Test fun purchaseFlow_ofRemoveAds_logsRemoveAdsProduct() = runTest {
        val telemetry = FakeTelemetry()
        val repo = repoWith(telemetry)
        repo.start()
        advanceUntilIdle()
        gateway.updatesFlow.emit(PurchaseUpdate.Purchases(listOf(removeAdsPurchased)))
        advanceUntilIdle()
        val purchase = telemetry.events.single { it.first == AllowedEvent.PURCHASE }.second
        assertEquals(mapOf<AllowedParam, Any>(AllowedParam.PRODUCT to ProductParam.REMOVE_ADS), purchase)
    }

    @Test fun refreshFindingPurchase_logsRestoredNotPurchase() = runTest {
        val telemetry = FakeTelemetry()
        val repo = repoWith(telemetry)
        gateway.owned = listOf(purchased.copy(acknowledged = true))
        repo.start()
        advanceUntilIdle()
        assertEquals(listOf(AllowedEvent.PURCHASE_RESTORED), telemetry.events.map { it.first })
        assertEquals(
            mapOf<AllowedParam, Any>(AllowedParam.PRODUCT to ProductParam.PRO),
            telemetry.events.single().second,
        )
    }

    @Test fun entitlementUserProperty_followsEntitlements_proWins() = runTest {
        val telemetry = FakeTelemetry()
        val repo = repoWith(telemetry)
        repo.start()
        advanceUntilIdle()
        gateway.owned = listOf(removeAdsPurchased)
        repo.restore()
        advanceUntilIdle()
        gateway.owned = listOf(removeAdsPurchased, purchased.copy(acknowledged = true))
        repo.restore()
        advanceUntilIdle()
        assertEquals(
            listOf(EntitlementParam.FREE, EntitlementParam.REMOVE_ADS, EntitlementParam.PRO),
            telemetry.entitlementValues.toList(),
        )
    }

    @Test fun purchaseError_isRecordedAsNonFatal() = runTest {
        val telemetry = FakeTelemetry()
        val repo = repoWith(telemetry)
        repo.start()
        advanceUntilIdle()
        gateway.updatesFlow.emit(PurchaseUpdate.Error(6))
        advanceUntilIdle()
        assertTrue(telemetry.nonFatals.single() is BillingException)
    }

    @Test fun connect_givesUpAfterMaxAttempts() = runTest {
        val repo = repo()
        gateway.connectFailures = 10
        repo.start()
        advanceUntilIdle()
        assertEquals(3, gateway.connectCalls)
        assertFalse(repo.isPro.value)
    }
}
