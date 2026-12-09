/******************************************************************************
 * Copyright (c) 2026 valo.media GmbH                                         *
 * All rights reserved.                                                       *
 *                                                                            *
 * This program is free software: you can redistribute it and/or modify       *
 * it under the terms of the GNU Affero General Public License as             *
 * published by the Free Software Foundation, either version 3 of the         *
 * License, or (at your option) any later version.                            *
 *                                                                            *
 * This program is distributed in the hope that it will be useful,            *
 * but WITHOUT ANY WARRANTY; without even the implied warranty of             *
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the              *
 * GNU Affero General Public License for more details.                        *
 *                                                                            *
 * You should have received a copy of the GNU Affero General Public License   *
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.     *
 ******************************************************************************/

package media.valo.tower_android.data.remote.billing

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
import com.android.billingclient.api.queryProductDetails
import com.android.billingclient.api.queryPurchasesAsync
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import media.valo.tower_android.model.BillingState
import media.valo.tower_android.model.SubscriptionOffer
import media.valo.tower_android.model.SubscriptionTier
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "PlayBillingDataSource"
private const val OPERATION_TIMEOUT_MILLIS = 15_000L
private const val ACKNOWLEDGEMENT_ERROR =
    "Dein Kauf wurde erkannt, konnte aber noch nicht bestätigt werden."
private const val PENDING_ERROR =
    "Ein Kauf wartet noch auf Bestätigung. Bitte prüfe ihn bei Google Play."

internal fun BillingResult.requireSuccess(operation: String) {
    if (responseCode != BillingClient.BillingResponseCode.OK) {
        // Never log debugMessage, purchase objects, exception messages, or tokens.
        Log.w(TAG, "$operation failed: response code $responseCode")
        throw BillingException(billingError(responseCode), responseCode = responseCode)
    }
}

internal fun billingError(code: Int): String = when (code) {
    BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED ->
        "Es besteht bereits ein Abonnement. Bitte verwalte es bei Google Play."
    BillingClient.BillingResponseCode.ITEM_UNAVAILABLE ->
        "Dieses Abonnement ist bei Google Play derzeit nicht verfügbar."
    BillingClient.BillingResponseCode.BILLING_UNAVAILABLE,
    BillingClient.BillingResponseCode.FEATURE_NOT_SUPPORTED ->
        "Käufe über Google Play sind auf diesem Gerät nicht verfügbar."
    else -> "Google Play ist derzeit nicht erreichbar. Bitte versuche es erneut."
}

/**
 * Application-scoped store coordinator.
 * All mutable bookkeeping is confined to [dispatcher], which is Main in production.
 * Only service operations are serialized and timed; checkout is never timed or awaited.
 */
@Singleton
class PlayBillingDataSource internal constructor(
    private val createClient: (PurchasesUpdatedListener) -> BillingClient,
    private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher,
    private val acknowledgementScheduler: PurchaseAcknowledgementScheduler,
    private val checkoutReturnObserver: CheckoutReturnObserver,
    private val operationTimeoutMillis: Long = OPERATION_TIMEOUT_MILLIS
) : BillingDataSource {

    @Inject
    internal constructor(
        @ApplicationContext context: Context,
        acknowledgementScheduler: PurchaseAcknowledgementScheduler
    ) : this(
        { listener ->
            BillingClient.newBuilder(context.applicationContext)
                .setListener(listener)
                .enablePendingPurchases(
                    PendingPurchasesParams.newBuilder()
                        .enableOneTimeProducts()
                        .enablePrepaidPlans()
                        .build()
                )
                .build()
        },
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        Dispatchers.Main.immediate,
        acknowledgementScheduler,
        AndroidCheckoutReturnObserver()
    )

    private val mutableState = MutableStateFlow(BillingState())
    override val state = mutableState.asStateFlow()

    private val serviceMutex = Mutex()
    private val purchases = mutableMapOf<String, Purchase>()
    private val acknowledgedTokens = mutableSetOf<String>()
    private var ownershipRevision = 0L
    private var ownershipKnown = false
    private var serviceWork = 0
    @Volatile
    private var checkoutSequence = 0L

    private class Checkout {
        var handedOff = false
        var uiReturned = false
        var stopObserving: (() -> Unit)? = null
    }

    private var checkout: Checkout? = null

    // Inventory recovery must not erase a checkout result or a worker acknowledgement failure.
    private var checkoutError: String? = null
        set(value) {
            field = value
            publishError()
        }
    private var refreshError: String? = null
        set(value) {
            field = value
            publishError()
        }
    private var acknowledgementError: String? = null
        set(value) {
            field = value
            publishError()
        }

    private var currentClient: BillingClient? = null
    private val client: BillingClient
        get() = currentClient ?: newClient().also { currentClient = it }
    private val isConnected: Boolean get() = currentClient?.isReady == true

    private fun newClient(): BillingClient {
        lateinit var created: BillingClient
        created = createClient { result, purchases ->
            val checkoutAtReceipt = checkoutSequence
            scope.launch(dispatcher) {
                if (currentClient === created) handlePurchaseUpdate(result, purchases, checkoutAtReceipt)
            }
        }
        return created
    }

    init {
        currentClient = newClient()
    }

    override suspend fun getSubscriptionOffers(): List<SubscriptionOffer> = withContext(dispatcher) {
        serviceMutex.withLock {
            connect()
            storeOperation("query products") {
                queryProducts(SubscriptionTier.entries.map { it.productId })
            }.mapNotNull { it.toSubscriptionOffer() }
        }
    }

    override suspend fun refreshPurchases() = withContext(dispatcher) {
        serviceWork++
        publishOwnership()
        try {
            serviceMutex.withLock { refreshLocked() }
        } catch (e: BillingException) {
            ownershipKnown = false
            refreshError = e.message
        } finally {
            serviceWork--
            publishOwnership()
        }
    }

    // Do not capture an Activity in an application-scope job or across preflight suspension.
    override suspend fun launchPurchase(activity: Activity, tier: SubscriptionTier) =
        launchPurchase(WeakReference(activity), tier)

    private suspend fun launchPurchase(activity: WeakReference<Activity>, tier: SubscriptionTier) =
        withContext(dispatcher) {
            if (checkout != null || serviceWork > 0) {
                fail("Bitte warte, bis der aktuelle Vorgang abgeschlossen ist.")
            }
            val reservation = Checkout()
            checkoutSequence++
            checkout = reservation
            checkoutError = null
            publishOwnership()
            try {
                serviceMutex.withLock {
                    // A failed query is not an empty inventory: never launch without this check.
                    refreshLocked()
                    requireNoSubscription()
                    val product = storeOperation("query purchase product") {
                        queryProducts(listOf(tier.productId))
                    }.firstOrNull { it.productId == tier.productId }
                        ?: throw BillingException("Dieses Abonnement ist derzeit nicht verfügbar.")
                    val plan = product.monthlyBasePlan()
                        ?: throw BillingException("Für dieses Abonnement ist kein monatlicher Tarif verfügbar.")
                    if (plan.offerToken.isBlank()) {
                        throw BillingException("Dieses Abonnement ist derzeit nicht verfügbar.")
                    }
                    // A purchase update may have arrived during the product query.
                    requireNoSubscription()
                    if (!isConnected || !ownershipKnown) {
                        throw BillingException(billingError(BillingClient.BillingResponseCode.SERVICE_DISCONNECTED))
                    }
                    if (checkout !== reservation) {
                        throw BillingException("Der Kauf wurde unterbrochen. Bitte versuche es erneut.")
                    }
                    val host = activity.get()?.takeUnless { it.isFinishing || it.isDestroyed }
                        ?: throw BillingException("Bitte öffne die Abonnementseite erneut, um den Kauf zu starten.")
                    reservation.stopObserving = checkoutReturnObserver.observe(host) {
                        scope.launch(dispatcher) {
                            if (checkout === reservation) {
                                reservation.uiReturned = true
                                refreshPurchases()
                            }
                        }
                    }
                    // This synchronous handoff has no suspension or checkout deadline.
                    // Once Play accepts it, caller cancellation must not release the reservation.
                    val result = try {
                        client.launchBillingFlow(host, purchaseParams(product, plan.offerToken))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "launch purchase failed: ${e.javaClass.simpleName}")
                        throw BillingException(billingError(BillingClient.BillingResponseCode.ERROR))
                    }
                    when (result.responseCode) {
                        BillingClient.BillingResponseCode.OK -> reservation.handedOff = true
                        BillingClient.BillingResponseCode.USER_CANCELED -> checkoutError = null
                        BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                            refreshLocked()
                            throw BillingException(billingError(result.responseCode))
                        }
                        else -> result.requireSuccess("launch purchase")
                    }
                }
            } catch (e: BillingException) {
                checkoutError = e.message
                throw e
            } finally {
                if (!reservation.handedOff && checkout === reservation) releaseCheckout()
                publishOwnership()
            }
        }

    override fun clearError() {
        checkoutError = null
        refreshError = null
        acknowledgementError = null
    }

    private suspend fun connect() = storeOperation("connect") {
        val connecting = client
        if (connecting.isReady) return@storeOperation
        try {
            val result = suspendCancellableCoroutine { continuation ->
                val answered = AtomicBoolean(false)
                connecting.startConnection(object : BillingClientStateListener {
                    override fun onBillingSetupFinished(result: BillingResult) {
                        if (answered.compareAndSet(false, true)) continuation.resume(result)
                    }

                    override fun onBillingServiceDisconnected() {
                        scope.launch(dispatcher) {
                            if (currentClient === connecting && !connecting.isReady) {
                                ownershipKnown = false
                                publishOwnership()
                            }
                        }
                    }
                })
            }
            result.requireSuccess("connect")
        } catch (e: Exception) {
            // A timed-out or cancelled setup must not leave the next attempt stuck connecting.
            currentClient = null
            try {
                connecting.endConnection()
            } catch (closeError: Exception) {
                Log.w(TAG, "Closing Play connection failed: ${closeError.javaClass.simpleName}")
            }
            throw e
        }
    }

    private suspend fun queryProducts(productIds: List<String>): List<ProductDetails> {
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(productIds.map { id ->
                QueryProductDetailsParams.Product.newBuilder()
                    .setProductId(id)
                    .setProductType(BillingClient.ProductType.SUBS)
                    .build()
            })
            .build()
        val result = client.queryProductDetails(params)
        result.billingResult.requireSuccess("query products")
        return result.productDetailsList.orEmpty()
    }

    private suspend fun queryPurchases(): List<Purchase> {
        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.SUBS)
            .includeSuspendedSubscriptions(true)
            .build()
        val result = client.queryPurchasesAsync(params)
        result.billingResult.requireSuccess("query purchases")
        return result.purchasesList
    }

    private suspend fun acknowledge(purchaseToken: String) {
        val params = AcknowledgePurchaseParams.newBuilder().setPurchaseToken(purchaseToken).build()
        client.acknowledgePurchase(params).requireSuccess("acknowledge")
    }

    /** Must be called under the service mutex, but listeners remain free to update ownership. */
    private suspend fun refreshLocked() {
        try {
            connect()
            storeOperation("query purchases") {
                // Listener updates supersede a query that was already in flight.
                // Retry within the same deadline rather than erasing the newer purchase.
                do {
                    val revision = ownershipRevision
                    // Only a query started after this checkout UI returned may release it.
                    // Neither callbacks nor inventory contents identify the originating checkout.
                    val completedCheckout = checkout?.takeIf { it.handedOff && it.uiReturned }
                    val snapshot = queryPurchases()
                    val current = revision == ownershipRevision
                    if (current) {
                        purchases.clear()
                        purchases.putAll(snapshot.associateBy { it.purchaseToken })
                        ownershipKnown = true
                        if (completedCheckout != null && checkout === completedCheckout) {
                            releaseCheckout()
                        }
                        publishOwnership()
                    }
                } while (!current)
            }
        } catch (e: BillingException) {
            ownershipKnown = false
            throw e
        }
        scheduleAcknowledgements(purchases.values.toList())
        refreshError = null
    }

    private suspend fun scheduleAcknowledgements(updated: Collection<Purchase>) {
        for (purchase in updated) {
            if (purchase.purchaseState == Purchase.PurchaseState.PURCHASED && !purchase.isAcknowledged &&
                purchase.purchaseToken !in acknowledgedTokens &&
                purchase.products.any { SubscriptionTier.fromProductId(it) != null }
            ) {
                storeOperation("schedule acknowledgement") {
                    acknowledgementScheduler.enqueue(purchase.purchaseToken)
                }
            }
        }
    }

    /** WorkManager owns retries; this operation never depends on a successful inventory refresh. */
    internal suspend fun acknowledgePurchase(purchaseToken: String) = withContext(dispatcher) {
        serviceMutex.withLock {
            if (purchaseToken in acknowledgedTokens) return@withLock
            try {
                connect()
                try {
                    storeOperation("acknowledge") { acknowledge(purchaseToken) }
                } catch (e: BillingException) {
                    if (e.responseCode != BillingClient.BillingResponseCode.ITEM_NOT_OWNED) throw e
                    // Refresh Play's cache on ITEM_NOT_OWNED, including replay after a lost success.
                    val purchase = storeOperation("query acknowledgement ownership") {
                        queryPurchases()
                    }.firstOrNull { it.purchaseToken == purchaseToken }
                    if (purchase != null && !purchase.isAcknowledged) {
                        storeOperation("acknowledge") { acknowledge(purchaseToken) }
                    }
                }
                acknowledgedTokens += purchaseToken
                acknowledgementError = null
            } catch (e: BillingException) {
                acknowledgementError = ACKNOWLEDGEMENT_ERROR
                throw e
            }
        }
    }

    private fun releaseCheckout() {
        checkout?.stopObserving?.invoke()
        checkout = null
    }

    private fun requireNoSubscription() {
        if (purchases.values.any { it.purchaseState == Purchase.PurchaseState.PENDING }) {
            throw BillingException(PENDING_ERROR)
        }
        if (purchases.values.any { it.purchaseState == Purchase.PurchaseState.PURCHASED }) {
            throw BillingException(billingError(BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED))
        }
    }

    private suspend fun handlePurchaseUpdate(
        result: BillingResult,
        updated: List<Purchase>?,
        checkoutAtReceipt: Long
    ) {
        Log.d(TAG, "Purchase update: response code ${result.responseCode}, count ${updated?.size ?: 0}")
        val noNewCheckoutSinceReceipt = checkoutSequence == checkoutAtReceipt
        // This only fences queued error changes, not callbacks from an older checkout.
        // Play's package-scoped broadcasts can reach a replacement client after a newer launch.
        // Ownership updates remain global; callbacks never release the checkout reservation.
        if (!noNewCheckoutSinceReceipt && result.responseCode != BillingClient.BillingResponseCode.OK) return
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                ownershipRevision++
                // Listener results are deltas, never an authoritative empty ownership snapshot.
                updated.orEmpty().forEach { purchase ->
                    val previous = purchases[purchase.purchaseToken]
                    if (previous?.purchaseState != Purchase.PurchaseState.PURCHASED ||
                        purchase.purchaseState == Purchase.PurchaseState.PURCHASED
                    ) {
                        purchases[purchase.purchaseToken] = purchase
                    }
                }
                if (noNewCheckoutSinceReceipt) checkoutError = null
                publishOwnership()
                try {
                    // Persist confirmed callback purchases even if reconciliation is unavailable.
                    scheduleAcknowledgements(updated.orEmpty())
                } catch (e: BillingException) {
                    refreshError = e.message
                }
                scope.launch(dispatcher) { refreshPurchases() }
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> checkoutError = null
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                checkoutError = billingError(result.responseCode)
                scope.launch(dispatcher) { refreshPurchases() }
            }
            else -> checkoutError = billingError(result.responseCode)
        }
        publishOwnership()
    }

    private fun publishOwnership() {
        val activePurchases = purchases.values
            .filter { it.purchaseState == Purchase.PurchaseState.PURCHASED && !it.isSuspended }
        val ownedProducts = activePurchases.flatMap { it.products }
        mutableState.update {
            it.copy(
                ownedTier = SubscriptionTier.entries.firstOrNull { tier -> tier.productId in ownedProducts },
                hasActiveSubscription = activePurchases.isNotEmpty(),
                hasPendingPurchase = purchases.values.any { purchase ->
                    purchase.purchaseState == Purchase.PurchaseState.PENDING
                },
                hasSuspendedSubscription = purchases.values.any { purchase -> purchase.isSuspended },
                isReady = ownershipKnown && isConnected,
                isProcessing = serviceWork > 0 || checkout != null
            )
        }
    }

    private fun publishError() {
        mutableState.update {
            it.copy(error = checkoutError ?: acknowledgementError ?: refreshError)
        }
    }

    private fun fail(message: String): Nothing {
        checkoutError = message
        throw BillingException(message)
    }

    private suspend fun <T> storeOperation(operation: String, block: suspend () -> T): T {
        try {
            return withTimeout(operationTimeoutMillis) { block() }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "$operation timed out")
            throw BillingException("Google Play antwortet nicht. Bitte versuche es erneut.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: BillingException) {
            throw e
        } catch (e: Exception) {
            // Exception messages and Play debug strings can contain purchase tokens.
            Log.w(TAG, "$operation failed: ${e.javaClass.simpleName}")
            throw BillingException(billingError(BillingClient.BillingResponseCode.ERROR))
        }
    }
}

/** The display and launch paths deliberately share the exact base-plan selection policy. */
internal fun ProductDetails.monthlyBasePlan(): ProductDetails.SubscriptionOfferDetails? =
    subscriptionOfferDetails?.firstOrNull { plan ->
        plan.offerId == null &&
            plan.pricingPhases.pricingPhaseList.lastOrNull()?.billingPeriod == "P1M"
    }

internal fun purchaseParams(product: ProductDetails, offerToken: String): BillingFlowParams =
    BillingFlowParams.newBuilder()
        .setProductDetailsParamsList(
            listOf(
                BillingFlowParams.ProductDetailsParams.newBuilder()
                    .setProductDetails(product)
                    .setOfferToken(offerToken)
                    .build()
            )
        )
        .build()

internal fun ProductDetails.toSubscriptionOffer(): SubscriptionOffer? {
    val tier = SubscriptionTier.fromProductId(productId)
    if (tier == null) {
        Log.w(TAG, "Google Play returned $productId, which belongs to no tier")
        return null
    }
    val price = monthlyBasePlan()?.pricingPhases?.pricingPhaseList?.lastOrNull()
    if (price == null) {
        Log.w(TAG, "Google Play returned $productId without a monthly base plan")
        return null
    }
    return SubscriptionOffer(
        tier = tier,
        name = name,
        description = description,
        formattedPrice = price.formattedPrice
    )
}
