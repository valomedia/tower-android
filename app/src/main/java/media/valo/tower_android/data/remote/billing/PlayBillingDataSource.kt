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

//
//  PlayBillingDataSource.kt
//  Tower_Android
//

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
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "PlayBillingDataSource"
private const val ACKNOWLEDGEMENT_ERROR =
    "Dein Kauf wurde erkannt, konnte aber noch nicht bestätigt werden."
private const val PENDING_ERROR =
    "Ein Kauf wartet noch auf Bestätigung. Bitte prüfe ihn bei Google Play."

/** Translate a failed Play response into a user-facing error and log its response code. */
internal fun BillingResult.requireSuccess(operation: String) {
    if (responseCode != BillingClient.BillingResponseCode.OK) {
        // Limit diagnostics to the operation and response code to keep purchase data private.
        Log.w(TAG, "$operation failed: response code $responseCode")
        throw BillingException(billingError(responseCode), responseCode = responseCode)
    }
}

/** Map Play response codes to app-controlled German messages for pricing. */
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
 * Application-scoped Google Play catalogue, ownership, and checkout coordinator.
 * Maintains one client connection and receives purchase updates for the life of the process.
 * Mutable bookkeeping is confined to [dispatcher], which is Main in production.
 * Call [clearError] on that dispatcher as well.
 *
 * Connection and inventory queries are serialized with [serviceMutex] and bounded by timeouts.
 * Purchase callbacks merge ownership immediately and schedule acknowledgement in [scope].
 * A checkout accepted by Play remains reserved until its listener callback or process restart.
 *
 * @param createClient Factory attaching the purchase listener to each new connection.
 * @param scope Application-lifetime scope for callbacks and acknowledgement retries.
 * @param dispatcher Dispatcher confining state mutations and billing calls.
 * @param operationTimeout Deadline for each connection, query, or acknowledgement operation.
 */
@Singleton
class PlayBillingDataSource internal constructor(
    private val createClient: (PurchasesUpdatedListener) -> BillingClient,
    private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher,
    private val operationTimeout: Duration = 15.seconds
) : BillingDataSource {

    @Inject
    internal constructor(@ApplicationContext context: Context) : this(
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
        Dispatchers.Main.immediate
    )

    private val mutableState = MutableStateFlow(BillingState())
    override val state = mutableState.asStateFlow()

    private val serviceMutex = Mutex()
    /** Last queried inventory plus listener updates, keyed by purchase token. */
    private val purchases = mutableMapOf<String, Purchase>()
    private val acknowledgedTokens = mutableSetOf<String>()
    private val acknowledgingTokens = mutableSetOf<String>()
    private val acknowledgementFailures = mutableSetOf<String>()
    /** Increments on successful listener updates to detect stale inventory query results. */
    private var ownershipRevision = 0L
    private var ownershipKnown = false
    private var serviceWork = 0
    /** PREFLIGHT belongs to the caller; AWAITING_CALLBACK belongs to the Play listener. */
    private enum class Checkout { IDLE, PREFLIGHT, AWAITING_CALLBACK }
    private var checkout = Checkout.IDLE

    // Each operation clears its own error; publishError applies their display priority.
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

    /** Attach a listener that accepts callbacks from the current client connection. */
    private fun newClient(): BillingClient {
        lateinit var created: BillingClient
        created = createClient { result, purchases ->
            scope.launch(dispatcher) {
                if (currentClient === created) handlePurchaseUpdate(result, purchases)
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

    // Keep the checkout host weakly referenced across suspending preflight work.
    override suspend fun launchPurchase(activity: Activity, tier: SubscriptionTier) =
        launchPurchase(WeakReference(activity), tier)

    private suspend fun launchPurchase(activity: WeakReference<Activity>, tier: SubscriptionTier) =
        withContext(dispatcher) {
            if (checkout != Checkout.IDLE || serviceWork > 0) {
                fail("Bitte warte, bis der aktuelle Vorgang abgeschlossen ist.")
            }
            checkout = Checkout.PREFLIGHT
            var handedOff = false
            checkoutError = null
            publishOwnership()
            try {
                serviceMutex.withLock {
                    // A successful inventory query establishes eligibility for a new subscription.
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
                    val host = activity.get()?.takeUnless { it.isFinishing || it.isDestroyed }
                        ?: throw BillingException("Bitte öffne die Abonnementseite erneut, um den Kauf zu starten.")
                    // Reserve checkout before launch to allow a synchronous listener to complete it.
                    // Play owns the reservation after accepting the launch request.
                    checkout = Checkout.AWAITING_CALLBACK
                    val result = try {
                        client.launchBillingFlow(host, purchaseParams(product, plan.offerToken))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "launch purchase failed: ${e.javaClass.simpleName}")
                        throw BillingException(billingError(BillingClient.BillingResponseCode.ERROR))
                    }
                    when (result.responseCode) {
                        BillingClient.BillingResponseCode.OK -> handedOff = true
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
                if (!handedOff) checkout = Checkout.IDLE
                publishOwnership()
            }
        }

    override fun clearError() {
        checkoutError = null
        refreshError = null
        acknowledgementError = null
    }

    /** Reuse a ready connection or establish one, disposing of failed and cancelled attempts. */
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
            // The next attempt gets a fresh client after failed or cancelled setup.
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

    /**
     * Replace inventory with a successful query that is current relative to listener updates.
     * Caller holds [serviceMutex]; listener deltas can still arrive while queries suspend.
     * Stale queries retry within the same operation deadline.
     * Acknowledgement retries use the latest known inventory even when restoration fails.
     */
    private suspend fun refreshLocked() {
        try {
            connect()
            storeOperation("query purchases") {
                do {
                    val revision = ownershipRevision
                    val snapshot = queryPurchases()
                    val current = revision == ownershipRevision
                    if (current) {
                        purchases.clear()
                        purchases.putAll(snapshot.associateBy { it.purchaseToken })
                        ownershipKnown = true
                        publishOwnership()
                    }
                } while (!current)
            }
        } catch (e: BillingException) {
            ownershipKnown = false
            throw e
        } finally {
            retryAcknowledgements()
        }
        refreshError = null
    }

    /**
     * Acknowledge purchased products belonging to recognized tiers in application scope.
     * In-flight and successfully acknowledged tokens are deduplicated for this process.
     * Failures remain eligible for retry on the next refresh or purchase update.
     * After process restart, Play's inventory supplies outstanding acknowledgement status.
     */
    private fun retryAcknowledgements() {
        val tokens = purchases.values.filter { purchase ->
            purchase.purchaseState == Purchase.PurchaseState.PURCHASED && !purchase.isAcknowledged &&
                purchase.purchaseToken !in acknowledgedTokens &&
                purchase.products.any { SubscriptionTier.fromProductId(it) != null }
        }.map { it.purchaseToken }.toSet()
        acknowledgementFailures.retainAll(tokens)
        acknowledgementError = ACKNOWLEDGEMENT_ERROR.takeIf { acknowledgementFailures.isNotEmpty() }
        for (token in tokens) {
            if (!acknowledgingTokens.add(token)) continue
            scope.launch(dispatcher) {
                try {
                    if (!isConnected) serviceMutex.withLock { connect() }
                    storeOperation("acknowledge") { acknowledge(token) }
                    acknowledgedTokens += token
                    acknowledgementFailures -= token
                } catch (e: BillingException) {
                    val current = purchases[token]
                    if (current?.purchaseState == Purchase.PurchaseState.PURCHASED && !current.isAcknowledged) {
                        acknowledgementFailures += token
                    }
                } finally {
                    acknowledgingTokens -= token
                    acknowledgementError = ACKNOWLEDGEMENT_ERROR.takeIf { acknowledgementFailures.isNotEmpty() }
                }
            }
        }
    }

    /** Require an empty inventory before checkout, including unknown, pending, and suspended products. */
    private fun requireNoSubscription() {
        if (purchases.values.any { it.purchaseState == Purchase.PurchaseState.PENDING }) {
            throw BillingException(PENDING_ERROR)
        }
        if (purchases.isNotEmpty()) {
            throw BillingException(billingError(BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED))
        }
    }

    /**
     * Complete a handed-off checkout and merge listener deltas into the cached inventory.
     * Successful updates preserve purchased state over older pending reports,
     * then schedule acknowledgement and a full ownership refresh.
     */
    private fun handlePurchaseUpdate(result: BillingResult, updated: List<Purchase>?) {
        // Updates during preflight retain the caller's checkout reservation.
        if (checkout == Checkout.AWAITING_CALLBACK) checkout = Checkout.IDLE
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                ownershipRevision++
                // Full inventory replacement belongs to refreshLocked; this callback supplies deltas.
                updated.orEmpty().forEach { purchase ->
                    val previous = purchases[purchase.purchaseToken]
                    if (previous?.purchaseState != Purchase.PurchaseState.PURCHASED ||
                        purchase.purchaseState == Purchase.PurchaseState.PURCHASED
                    ) {
                        purchases[purchase.purchaseToken] = purchase
                    }
                }
                checkoutError = null
                publishOwnership()
                retryAcknowledgements()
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

    /** Publish displayable ownership alongside current query and checkout readiness. */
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
                isProcessing = serviceWork > 0 || checkout != Checkout.IDLE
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

    /**
     * Bound a Play operation and translate SDK failures into [BillingException].
     * Caller cancellation propagates; a local timeout becomes a retryable user-facing failure.
     * Logs contain the operation label and exception type to keep purchase data private.
     */
    private suspend fun <T> storeOperation(operation: String, block: suspend () -> T): T {
        try {
            return withTimeout(operationTimeout) { block() }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "$operation timed out")
            throw BillingException("Google Play antwortet nicht. Bitte versuche es erneut.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: BillingException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "$operation failed: ${e.javaClass.simpleName}")
            throw BillingException(billingError(BillingClient.BillingResponseCode.ERROR))
        }
    }
}

/**
 * Select the first base plan whose final pricing phase renews monthly (`P1M` in Play's format).
 * Play identifies base plans with a null offer ID; introductory offers have their own IDs.
 * Both displayed prices and checkout tokens use this selection.
 *
 * @return Matching monthly base plan, or `null` when none is available.
 */
internal fun ProductDetails.monthlyBasePlan(): ProductDetails.SubscriptionOfferDetails? =
    subscriptionOfferDetails?.firstOrNull { plan ->
        plan.offerId == null &&
            plan.pricingPhases.pricingPhaseList.lastOrNull()?.billingPeriod == "P1M"
    }

/** Build checkout parameters from a freshly queried product and its selected base-plan token. */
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

/**
 * Map a recognized Play product to its tier, store copy, and localized monthly price.
 * The displayed price comes from the selected base plan's final pricing phase.
 * Unknown products and missing monthly base plans are logged for catalogue diagnostics.
 *
 * @return Offer for the tier, or `null` for an unknown product or missing monthly base plan.
 */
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
