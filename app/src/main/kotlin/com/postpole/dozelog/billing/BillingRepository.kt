package com.postpole.dozelog.billing

import android.app.Activity
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import com.postpole.dozelog.telemetry.AllowedEvent
import com.postpole.dozelog.telemetry.AllowedParam
import com.postpole.dozelog.telemetry.NoOpTelemetry
import com.postpole.dozelog.telemetry.ProductParam
import com.postpole.dozelog.telemetry.Telemetry
import com.postpole.dozelog.telemetry.TriggerParam
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/**
 * Owns the Pro and Remove ads entitlements. [entitlements] is cached in DataStore for instant
 * startup but is reconciled with Play on every connect and foreground, so a refund of one product
 * removes only that product.
 */
class BillingRepository(
    private val gateway: BillingGateway,
    private val dataStore: DataStore<Preferences>,
    private val scope: CoroutineScope,
    private val maxConnectAttempts: Int = 5,
    private val initialBackoffMs: Long = 1_000,
    private val maxAcknowledgeAttempts: Int = 3,
    private val acknowledgeBackoffMs: Long = 500,
    private val log: (String) -> Unit = { Log.w("BillingRepository", it) },
    private val telemetry: Telemetry = NoOpTelemetry,
) {
    private enum class Source { PURCHASE_FLOW, REFRESH }

    private val storedEntitlements: Flow<Entitlements> = dataStore.data
        .map { Entitlements(ownsPro = it[OWNS_PRO] ?: false, ownsRemoveAds = it[OWNS_REMOVE_ADS] ?: false) }

    val entitlements: StateFlow<Entitlements> = storedEntitlements
        .stateIn(scope, SharingStarted.Eagerly, Entitlements())

    /**
     * The stored entitlements, without the "free" placeholder [entitlements] starts with. For callers that run
     * in a cold process (the home-screen widget) and must not treat "not read yet" as "free".
     */
    fun observeStoredEntitlements(): Flow<Entitlements> = storedEntitlements

    /** Kept so the template [com.postpole.dozelog.ui.pro.ProGate] keeps working. */
    val isPro: StateFlow<Boolean> = entitlements
        .map { it.isPro }
        .stateIn(scope, SharingStarted.Eagerly, false)

    private val prices = ConcurrentHashMap<String, MutableStateFlow<String?>>()
    private val pendingFlows = ConcurrentHashMap<String, MutableStateFlow<Boolean>>()
    private val unavailableFlows = ConcurrentHashMap<String, MutableStateFlow<Boolean>>()

    /** Localized price from ProductDetails.formattedPrice, null until loaded. */
    fun price(productId: String): StateFlow<String?> = priceFlow(productId)

    /** True while a purchase of [productId] is PENDING (not yet paid); the product is not granted. */
    fun pending(productId: String): StateFlow<Boolean> = pendingFlow(productId)

    /** True when Play answered but [productId] / its offer isn't available (so don't show "loading"). */
    fun productUnavailable(productId: String): StateFlow<Boolean> = unavailableFlow(productId)

    private fun priceFlow(id: String) = prices.getOrPut(id) { MutableStateFlow(null) }
    private fun pendingFlow(id: String) = pendingFlows.getOrPut(id) { MutableStateFlow(false) }
    private fun unavailableFlow(id: String) = unavailableFlows.getOrPut(id) { MutableStateFlow(false) }

    private val _messages = Channel<BillingMessage>(Channel.BUFFERED)

    /** One-shot messages for the UI (purchase errors, launch failures). */
    val messages: Flow<BillingMessage> = _messages.receiveAsFlow()

    /** The Pro screen trigger each purchase flow was started with, so `purchase` carries the same one. */
    private val launchTriggers = ConcurrentHashMap<String, TriggerParam>()

    private val refreshLock = Mutex()
    private var started = false

    /** Call once at app start. Connects, loads products, restores purchases. */
    fun start() {
        if (started) return
        started = true
        scope.launch { gateway.updates.collect(::onUpdate) }
        scope.launch { gateway.disconnects.collect { refresh() } }
        scope.launch { entitlements.map { it.toParam() }.distinctUntilChanged().collect(telemetry::setEntitlement) }
        scope.launch { refresh() }
    }

    /** Reconnects if needed, then re-queries product details and owned purchases for every product. */
    suspend fun refresh(): Boolean = refreshLock.withLock {
        if (!connectWithRetry()) return false
        for (id in ProductIds.ALL) {
            when (val product = gateway.queryProduct(id)) {
                is ProductResult.Loaded -> {
                    priceFlow(id).value = product.formattedPrice
                    unavailableFlow(id).value = false
                }
                ProductResult.Unavailable -> {
                    priceFlow(id).value = null
                    unavailableFlow(id).value = true
                }
                ProductResult.Failed -> telemetry.recordNonFatal(BillingException("Product details query failed"))
            }
        }
        val owned = gateway.queryPurchases()
        if (owned == null) {
            telemetry.recordNonFatal(BillingException("Purchases query failed"))
            return false
        }
        applyPurchases(owned, revokeIfAbsent = true, source = Source.REFRESH)
        true
    }

    /** User-initiated restore of both products. */
    suspend fun restore(): Boolean = refresh()

    /** Call when the app comes to the foreground to pick up pending completions and refunds. */
    fun onForeground() {
        if (started) scope.launch { refresh() }
    }

    fun launchPurchase(
        activity: Activity,
        productId: String = ProductIds.PRO,
        trigger: TriggerParam? = null,
    ): Boolean {
        val launched = gateway.launchPurchase(activity, productId)
        if (launched) {
            if (trigger != null) launchTriggers[productId] = trigger
            ProductIds.param(productId)?.let {
                telemetry.log(AllowedEvent.PURCHASE_STARTED, withTrigger(it, trigger))
            }
        } else {
            telemetry.recordNonFatal(BillingException("Could not launch purchase flow"))
            _messages.trySend(BillingMessage.LAUNCH_FAILED)
        }
        return launched
    }

    private suspend fun onUpdate(update: PurchaseUpdate) {
        when (update) {
            is PurchaseUpdate.Purchases ->
                applyPurchases(update.purchases, revokeIfAbsent = false, source = Source.PURCHASE_FLOW)
            PurchaseUpdate.AlreadyOwned -> refresh()
            PurchaseUpdate.Canceled -> Unit
            is PurchaseUpdate.Error -> {
                log("Purchase failed with code ${update.code}")
                telemetry.recordNonFatal(BillingException("Purchase failed with code ${update.code}"))
                _messages.trySend(BillingMessage.PURCHASE_ERROR)
            }
        }
    }

    private suspend fun applyPurchases(purchases: List<OwnedPurchase>, revokeIfAbsent: Boolean, source: Source) {
        val purchased = purchases.filter { it.status == PurchaseStatus.PURCHASED }
        val owned = purchased.flatMap { it.productIds }.toSet()
        for (id in ProductIds.ALL) {
            pendingFlow(id).value = id !in owned &&
                purchases.any { it.status == PurchaseStatus.PENDING && id in it.productIds }
        }

        val prefs = dataStore.data.first()
        val hadPro = prefs[OWNS_PRO] ?: false
        val hadRemoveAds = prefs[OWNS_REMOVE_ADS] ?: false
        val now = Entitlements.from(owned)
        // A purchase flow only ever adds; a full reconcile with Play also removes (refunds).
        val ownsPro = if (revokeIfAbsent) now.ownsPro else (hadPro || now.ownsPro)
        val ownsRemoveAds = if (revokeIfAbsent) now.ownsRemoveAds else (hadRemoveAds || now.ownsRemoveAds)
        dataStore.edit {
            it[OWNS_PRO] = ownsPro
            it[OWNS_REMOVE_ADS] = ownsRemoveAds
        }
        if (now.ownsPro && !hadPro) logPurchaseEvent(ProductIds.PRO, source)
        if (now.ownsRemoveAds && !hadRemoveAds) logPurchaseEvent(ProductIds.REMOVE_ADS, source)
        purchased.filter { !it.acknowledged }.forEach { acknowledgeWithRetry(it.token) }
    }

    /** `purchase` for a fresh buy, `purchase_restored` when found on refresh/restore. Neither carries a price. */
    private fun logPurchaseEvent(productId: String, source: Source) {
        val product = ProductIds.param(productId) ?: return
        when (source) {
            Source.PURCHASE_FLOW ->
                telemetry.log(AllowedEvent.PURCHASE, withTrigger(product, launchTriggers.remove(productId)))
            Source.REFRESH ->
                telemetry.log(AllowedEvent.PURCHASE_RESTORED, mapOf<AllowedParam, Any>(AllowedParam.PRODUCT to product))
        }
    }

    private fun withTrigger(product: ProductParam, trigger: TriggerParam?): Map<AllowedParam, Any> =
        buildMap {
            put(AllowedParam.PRODUCT, product)
            if (trigger != null) put(AllowedParam.TRIGGER, trigger)
        }

    /** Play refunds unacknowledged purchases after 3 days, so retry now; the next refresh retries again. */
    private suspend fun acknowledgeWithRetry(token: String) {
        var backoff = acknowledgeBackoffMs
        repeat(maxAcknowledgeAttempts) { attempt ->
            if (gateway.acknowledge(token)) return
            log("Acknowledge failed (attempt ${attempt + 1}/$maxAcknowledgeAttempts)")
            if (attempt < maxAcknowledgeAttempts - 1) {
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(MAX_BACKOFF_MS)
            }
        }
        telemetry.recordNonFatal(BillingException("Acknowledge failed after $maxAcknowledgeAttempts attempts"))
    }

    private suspend fun connectWithRetry(): Boolean {
        var backoff = initialBackoffMs
        repeat(maxConnectAttempts) { attempt ->
            if (gateway.connect()) return true
            if (attempt < maxConnectAttempts - 1) {
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(MAX_BACKOFF_MS)
            }
        }
        return false
    }

    private companion object {
        val OWNS_PRO = booleanPreferencesKey("owns_pro")
        val OWNS_REMOVE_ADS = booleanPreferencesKey("owns_remove_ads")
        const val MAX_BACKOFF_MS = 15_000L
    }
}
