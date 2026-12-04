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
import com.postpole.dozelog.telemetry.Telemetry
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

    private val cached: Flow<Entitlements> = dataStore.data
        .map { Entitlements(ownsPro = it[OWNS_PRO] ?: false, ownsRemoveAds = it[OWNS_REMOVE_ADS] ?: false) }
        .distinctUntilChanged()

    val entitlements: StateFlow<Entitlements> = cached.stateIn(scope, SharingStarted.Eagerly, Entitlements.NONE)

    /** Kept so the template [ProGate][com.postpole.dozelog.ui.pro.ProGate] keeps working. */
    val isPro: StateFlow<Boolean> = entitlements.map { it.isPro }.stateIn(scope, SharingStarted.Eagerly, false)

    private val prices = MutableStateFlow<Map<String, String>>(emptyMap())
    private val pendingIds = MutableStateFlow<Set<String>>(emptySet())
    private val unavailableIds = MutableStateFlow<Set<String>>(emptySet())

    private val priceFlows: Map<String, StateFlow<String?>> = ProductIds.ALL.associateWith { id ->
        prices.map { it[id] }.stateIn(scope, SharingStarted.Eagerly, null)
    }
    private val pendingFlows: Map<String, StateFlow<Boolean>> = ProductIds.ALL.associateWith { id ->
        pendingIds.map { id in it }.stateIn(scope, SharingStarted.Eagerly, false)
    }
    private val unavailableFlows: Map<String, StateFlow<Boolean>> = ProductIds.ALL.associateWith { id ->
        unavailableIds.map { id in it }.stateIn(scope, SharingStarted.Eagerly, false)
    }

    /** Localized price from `ProductDetails.formattedPrice`, null until loaded. */
    fun price(productId: String): StateFlow<String?> = priceFlows.getValue(productId)

    /** True while a purchase of [productId] is PENDING (not yet paid); it is not granted. */
    fun pending(productId: String): StateFlow<Boolean> = pendingFlows.getValue(productId)

    /** True when Play answered but [productId] (or its purchasable offer) isn't available. */
    fun productUnavailable(productId: String): StateFlow<Boolean> = unavailableFlows.getValue(productId)

    private val _messages = Channel<BillingMessage>(Channel.BUFFERED)

    /** One-shot messages for the UI (purchase errors, launch failures). */
    val messages: Flow<BillingMessage> = _messages.receiveAsFlow()

    private val refreshLock = Mutex()
    private var started = false

    /** Call once at app start. Connects, loads products, restores purchases. */
    fun start() {
        if (started) return
        started = true
        scope.launch { cached.map { it.toParam() }.distinctUntilChanged().collect(telemetry::setEntitlement) }
        scope.launch { gateway.updates.collect(::onUpdate) }
        scope.launch { gateway.disconnects.collect { refresh() } }
        scope.launch { refresh() }
    }

    /** Reconnects if needed, then re-queries product details and owned purchases. */
    suspend fun refresh(): Boolean = refreshLock.withLock {
        if (!connectWithRetry()) return false
        for (productId in ProductIds.ALL.distinct()) {
            when (val product = gateway.queryProduct(productId)) {
                is ProductResult.Loaded -> {
                    prices.value = prices.value + (productId to product.formattedPrice)
                    unavailableIds.value = unavailableIds.value - productId
                }
                ProductResult.Unavailable -> {
                    prices.value = prices.value - productId
                    unavailableIds.value = unavailableIds.value + productId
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

    fun launchPurchase(activity: Activity, productId: String): Boolean {
        val launched = gateway.launchPurchase(activity, productId)
        if (launched) {
            telemetry.log(
                AllowedEvent.PURCHASE_STARTED,
                mapOf(AllowedParam.PRODUCT to ProductIds.param(productId)),
            )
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

    /**
     * Only PURCHASED counts as owned. With [revokeIfAbsent] (a full Play query) the cache becomes
     * exactly what Play reports, so a refund of one product leaves the other; without it (a purchase
     * callback) products are only ever added.
     */
    private suspend fun applyPurchases(purchases: List<OwnedPurchase>, revokeIfAbsent: Boolean, source: Source) {
        val purchased = purchases.filter { it.status == PurchaseStatus.PURCHASED }
        val ownedIds = purchased.flatMap { it.productIds }.toSet()
        pendingIds.value = purchases.filter { it.status == PurchaseStatus.PENDING }
            .flatMap { it.productIds }.toSet() - ownedIds

        val before = cached.first()
        val fromPlay = Entitlements.from(ownedIds)
        val after = if (revokeIfAbsent) {
            fromPlay
        } else {
            Entitlements(before.ownsPro || fromPlay.ownsPro, before.ownsRemoveAds || fromPlay.ownsRemoveAds)
        }
        if (after != before) {
            dataStore.edit {
                it[OWNS_PRO] = after.ownsPro
                it[OWNS_REMOVE_ADS] = after.ownsRemoveAds
            }
        }
        if (after.ownsPro && !before.ownsPro) logPurchaseEvent(ProductIds.PRO, source)
        if (after.ownsRemoveAds && !before.ownsRemoveAds) logPurchaseEvent(ProductIds.REMOVE_ADS, source)
        purchased.filter { !it.acknowledged }.forEach { acknowledgeWithRetry(it.token) }
    }

    /** `purchase` for a fresh buy, `purchase_restored` when found on refresh/restore. Neither carries a price. */
    private fun logPurchaseEvent(productId: String, source: Source) {
        val product = mapOf<AllowedParam, Any>(AllowedParam.PRODUCT to ProductIds.param(productId))
        when (source) {
            Source.PURCHASE_FLOW -> telemetry.log(AllowedEvent.PURCHASE, product)
            Source.REFRESH -> telemetry.log(AllowedEvent.PURCHASE_RESTORED, product)
        }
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
