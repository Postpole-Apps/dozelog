package com.postpole.dozelog.billing

import android.app.Activity
import android.content.Context
import android.util.Log
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.acknowledgePurchase
import com.android.billingclient.api.QueryProductDetailsResult
import com.android.billingclient.api.queryPurchasesAsync
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

class PlayBillingGateway(
    context: Context,
    private val productIds: List<String> = ProductIds.ALL,
) : BillingGateway {

    private val _updates = MutableSharedFlow<PurchaseUpdate>(extraBufferCapacity = 16)
    override val updates: Flow<PurchaseUpdate> = _updates.asSharedFlow()

    private val _disconnects = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    override val disconnects: Flow<Unit> = _disconnects.asSharedFlow()

    private class LaunchableProduct(val details: ProductDetails, val offerToken: String)

    private val launchables = java.util.concurrent.ConcurrentHashMap<String, LaunchableProduct>()

    private val client: BillingClient = BillingClient.newBuilder(context.applicationContext)
        .setListener(
            PurchasesUpdatedListener { result, purchases ->
                _updates.tryEmit(
                    when (result.responseCode) {
                        BillingClient.BillingResponseCode.OK ->
                            PurchaseUpdate.Purchases(
                                purchases.orEmpty()
                                    .filter { p -> p.products.any { it in productIds } }
                                    .map { it.toOwned() },
                            )
                        BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> PurchaseUpdate.AlreadyOwned
                        BillingClient.BillingResponseCode.USER_CANCELED -> PurchaseUpdate.Canceled
                        else -> PurchaseUpdate.Error(result.responseCode)
                    },
                )
            },
        )
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .build()

    override suspend fun connect(): Boolean {
        if (client.isReady) return true
        val done = CompletableDeferred<Boolean>()
        client.startConnection(
            object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    done.complete(result.responseCode == BillingClient.BillingResponseCode.OK)
                }

                override fun onBillingServiceDisconnected() {
                    done.complete(false)
                    _disconnects.tryEmit(Unit)
                }
            },
        )
        return done.await()
    }

    /** One [QueryProductDetailsParams] covers every product; the result for [productId] is returned. */
    override suspend fun queryProduct(productId: String): ProductResult {
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(
                productIds.distinct().map {
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(it)
                        .setProductType(BillingClient.ProductType.INAPP)
                        .build()
                },
            )
            .build()
        // The ktx wrapper drops unfetchedProductList, so use the callback API to see status codes.
        val done = CompletableDeferred<Pair<BillingResult, QueryProductDetailsResult>>()
        client.queryProductDetailsAsync(params) { billingResult, queryResult ->
            done.complete(billingResult to queryResult)
        }
        val (billingResult, result) = done.await()
        if (billingResult.responseCode != BillingClient.BillingResponseCode.OK) {
            Log.w(TAG, "queryProductDetails failed: ${billingResult.responseCode}")
            return ProductResult.Failed
        }
        result.unfetchedProductList.forEach {
            Log.w(TAG, "Product ${it.productId} not fetched, status code ${it.statusCode}")
        }
        productIds.forEach { launchables.remove(it) }
        var wanted: ProductResult = ProductResult.Unavailable
        for (details in result.productDetailsList) {
            val offers = details.oneTimePurchaseOfferDetailsList.orEmpty()
                .mapNotNull { o -> o.offerToken?.takeIf { it.isNotEmpty() }?.let { o to it } }
            // The legacy single-offer getter returns the legacy-compatible purchase option; prefer it.
            @Suppress("DEPRECATION")
            val legacyToken = details.oneTimePurchaseOfferDetails?.offerToken
            val chosen = offers.firstOrNull { it.second == legacyToken } ?: offers.firstOrNull() ?: continue
            launchables[details.productId] = LaunchableProduct(details, chosen.second)
            if (details.productId == productId) {
                wanted = ProductResult.Loaded(
                    formattedPrice = chosen.first.formattedPrice,
                    priceMicros = chosen.first.priceAmountMicros,
                    currencyCode = chosen.first.priceCurrencyCode,
                )
            }
        }
        return wanted
    }

    override suspend fun queryPurchases(): List<OwnedPurchase>? {
        val result = client.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build(),
        )
        if (result.billingResult.responseCode != BillingClient.BillingResponseCode.OK) return null
        return result.purchasesList
            .filter { p -> p.products.any { it in productIds } }
            .map { it.toOwned() }
    }

    override fun launchPurchase(activity: Activity, productId: String): Boolean {
        val product = launchables[productId] ?: return false
        val params = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(
                listOf(
                    BillingFlowParams.ProductDetailsParams.newBuilder()
                        .setProductDetails(product.details)
                        .setOfferToken(product.offerToken)
                        .build(),
                ),
            )
            .build()
        return client.launchBillingFlow(activity, params).responseCode ==
            BillingClient.BillingResponseCode.OK
    }

    override suspend fun acknowledge(token: String): Boolean {
        val result = client.acknowledgePurchase(
            AcknowledgePurchaseParams.newBuilder().setPurchaseToken(token).build(),
        )
        return result.responseCode == BillingClient.BillingResponseCode.OK
    }

    private companion object {
        const val TAG = "PlayBillingGateway"
    }

    private fun Purchase.toOwned() = OwnedPurchase(
        token = purchaseToken,
        status = when (purchaseState) {
            Purchase.PurchaseState.PURCHASED -> PurchaseStatus.PURCHASED
            Purchase.PurchaseState.PENDING -> PurchaseStatus.PENDING
            else -> PurchaseStatus.UNSPECIFIED
        },
        acknowledged = isAcknowledged,
        productIds = products.filter { it in productIds }.toSet(),
    )
}
