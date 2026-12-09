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
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryProductDetailsResult
import com.android.billingclient.api.QueryPurchasesParams
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/** The small Play boundary lets tests control callback order without contacting the store. */
internal interface PlayBillingAdapter {
    val isReady: Boolean
    var onPurchasesUpdated: ((BillingResult, List<Purchase>?) -> Unit)?
    var onDisconnected: (() -> Unit)?

    suspend fun connect()
    suspend fun queryProducts(productIds: List<String>): List<ProductDetails>
    suspend fun queryPurchases(): List<Purchase>
    suspend fun acknowledge(purchaseToken: String)
    fun launch(activity: Activity, product: ProductDetails, offerToken: String): BillingResult
}

/** Shares the application-scoped client unless a failed connection attempt requires retiring it. */
internal class AndroidPlayBillingAdapter(
    private val createClient: (PurchasesUpdatedListener) -> BillingClient
) : PlayBillingAdapter {
    constructor(context: Context) : this({ listener ->
        BillingClient.newBuilder(context.applicationContext)
            .setListener(listener)
            .enablePendingPurchases(
                PendingPurchasesParams.newBuilder()
                    .enableOneTimeProducts()
                    .enablePrepaidPlans()
                    .build()
            )
            .build()
    })

    override var onPurchasesUpdated: ((BillingResult, List<Purchase>?) -> Unit)? = null
    override var onDisconnected: (() -> Unit)? = null

    private val clientLock = Any()
    private var currentSession: ClientSession? = null
    private val client: BillingClient get() = session().client

    private fun session(): ClientSession = synchronized(clientLock) {
        currentSession ?: ClientSession().also { currentSession = it }
    }

    private inner class ClientSession {
        val client = createClient(PurchasesUpdatedListener { result, purchases ->
            ifCurrent { onPurchasesUpdated?.invoke(result, purchases) }
        })

        fun ifCurrent(action: () -> Unit) = synchronized(clientLock) {
            if (currentSession === this) action()
        }
    }

    private fun retire(session: ClientSession) {
        val retired = synchronized(clientLock) {
            if (currentSession !== session) false else {
                currentSession = null
                true
            }
        }
        if (retired) {
            try {
                session.client.endConnection()
            } catch (e: Exception) {
                Log.w(TAG, "Closing Play connection failed: ${e.javaClass.simpleName}")
            }
        }
    }

    override val isReady: Boolean
        get() = synchronized(clientLock) { currentSession?.client?.isReady == true }

    override suspend fun connect() {
        val session = session()
        if (session.client.isReady) return
        try {
            val result = awaitCallback<BillingResult> { answer ->
                session.client.startConnection(object : BillingClientStateListener {
                    override fun onBillingSetupFinished(billingResult: BillingResult) {
                        session.ifCurrent { answer(billingResult) }
                    }

                    override fun onBillingServiceDisconnected() {
                        session.ifCurrent {
                            Log.w(TAG, "Play connection disconnected")
                            onDisconnected?.invoke()
                        }
                    }
                })
            }
            result.requireSuccess("connect")
        } catch (e: Exception) {
            retire(session)
            throw e
        }
    }

    override suspend fun queryProducts(productIds: List<String>): List<ProductDetails> {
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(productIds.map { id ->
                QueryProductDetailsParams.Product.newBuilder()
                    .setProductId(id)
                    .setProductType(BillingClient.ProductType.SUBS)
                    .build()
            })
            .build()
        val (result, products) = awaitCallback<Pair<BillingResult, QueryProductDetailsResult>> { answer ->
            client.queryProductDetailsAsync(params) { result, products -> answer(result to products) }
        }
        result.requireSuccess("query products")
        for (product in products.unfetchedProductList) {
            Log.w(TAG, "Unfetched product ${product.productId}: status ${product.statusCode}")
        }
        return products.productDetailsList
    }

    override suspend fun queryPurchases(): List<Purchase> {
        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.SUBS)
            .includeSuspendedSubscriptions(true)
            .build()
        val (result, purchases) = awaitCallback<Pair<BillingResult, List<Purchase>>> { answer ->
            client.queryPurchasesAsync(params) { result, purchases -> answer(result to purchases) }
        }
        result.requireSuccess("query purchases")
        return purchases
    }

    override suspend fun acknowledge(purchaseToken: String) {
        val params = AcknowledgePurchaseParams.newBuilder()
            .setPurchaseToken(purchaseToken)
            .build()
        val result = awaitCallback<BillingResult> { answer ->
            client.acknowledgePurchase(params) { answer(it) }
        }
        result.requireSuccess("acknowledge")
    }

    override fun launch(activity: Activity, product: ProductDetails, offerToken: String): BillingResult =
        client.launchBillingFlow(activity, purchaseParams(product, offerToken))
}

/** A cancelled or duplicate callback can never publish a result into a later request. */
private suspend fun <T> awaitCallback(register: ((T) -> Unit) -> Unit): T =
    suspendCancellableCoroutine { continuation ->
        val answered = AtomicBoolean(false)
        register { value ->
            if (answered.compareAndSet(false, true)) continuation.resume(value)
        }
    }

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

private const val TAG = "PlayBillingAdapter"
