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
import com.android.billingclient.api.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/** The SDK subclass shared by purchase and connection tests; never contacts Play. */
internal class TestBillingClient(private val scope: CoroutineScope) : BillingClient() {
    lateinit var purchasesListener: PurchasesUpdatedListener
    private var state = ConnectionState.DISCONNECTED
    private lateinit var stateListener: BillingClientStateListener
    var connections = 0
    var ends = 0
    var purchaseQueries = 0
    var connectImmediately = true
    var answerProducts = true
    var answerPurchases = true
    var answerAcknowledgements = true
    val productQueries = mutableListOf<List<String>>()
    val purchaseQueryParams = mutableListOf<QueryPurchasesParams>()
    val acknowledgements = mutableListOf<String>()
    val launches = mutableListOf<Pair<ProductDetails, String>>()
    var inventory = emptyList<Purchase>()
    var products = emptyList<ProductDetails>()
    var connection: suspend () -> Unit = {}
    var query: suspend () -> List<Purchase> = { inventory }
    var productQuery: suspend () -> List<ProductDetails> = { products }
    var acknowledge: suspend (String) -> Unit = {}
    var launchResult = billingResult()
    var onLaunch: () -> Unit = {}
    var onEnd: () -> Unit = {}

    override fun isReady(): Boolean = state == ConnectionState.CONNECTED
    override fun getConnectionState(): Int = state

    override fun startConnection(listener: BillingClientStateListener) {
        connections++
        if (state == ConnectionState.CONNECTING || state == ConnectionState.CLOSED) {
            listener.onBillingSetupFinished(billingResult(BillingResponseCode.DEVELOPER_ERROR))
            return
        }
        state = ConnectionState.CONNECTING
        stateListener = listener
        if (connectImmediately) respond({ connection() }) { result, _ -> finishSetup(result.responseCode) }
    }

    override fun endConnection() {
        ends++
        state = ConnectionState.CLOSED
        onEnd()
    }

    fun finishSetup(code: Int = BillingResponseCode.OK) {
        if (state != ConnectionState.CLOSED) {
            state = if (code == BillingResponseCode.OK) ConnectionState.CONNECTED else ConnectionState.DISCONNECTED
        }
        stateListener.onBillingSetupFinished(billingResult(code))
    }

    fun disconnect() {
        if (state != ConnectionState.CLOSED) state = ConnectionState.DISCONNECTED
        stateListener.onBillingServiceDisconnected()
    }

    fun update(code: Int, purchases: List<Purchase>? = null) {
        purchasesListener.onPurchasesUpdated(billingResult(code), purchases)
    }

    override fun queryProductDetailsAsync(params: QueryProductDetailsParams, listener: ProductDetailsResponseListener) {
        // Product accessors are obfuscated in the pinned Billing library.
        productQueries += params.zza().map { (it as QueryProductDetailsParams.Product).zza() }
        if (answerProducts) respond({ productQuery() }) { result, products ->
            listener.onProductDetailsResponse(result, QueryProductDetailsResult.create(products.orEmpty(), emptyList()))
        }
    }

    override fun queryPurchasesAsync(params: QueryPurchasesParams, listener: PurchasesResponseListener) {
        purchaseQueries++
        purchaseQueryParams += params
        if (answerPurchases) respond({ query() }) { result, purchases ->
            listener.onQueryPurchasesResponse(result, purchases.orEmpty())
        }
    }

    override fun acknowledgePurchase(params: AcknowledgePurchaseParams, listener: AcknowledgePurchaseResponseListener) {
        acknowledgements += params.purchaseToken
        if (answerAcknowledgements) respond({ acknowledge(params.purchaseToken) }) { result, _ ->
            listener.onAcknowledgePurchaseResponse(result)
        }
    }

    override fun launchBillingFlow(activity: Activity, params: BillingFlowParams): BillingResult {
        check(isReady)
        val selected = params.zzk().single() as BillingFlowParams.ProductDetailsParams
        launches += selected.zza() to requireNotNull(selected.zzb())
        onLaunch()
        return launchResult
    }

    private fun <T> respond(block: suspend () -> T, answer: (BillingResult, T?) -> Unit) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                answer(billingResult(), block())
            } catch (e: BillingException) {
                answer(billingResult(e.responseCode ?: BillingResponseCode.ERROR), null)
            }
        }
    }

    override fun isFeatureSupported(feature: String): BillingResult = error("Unused in billing tests")
    override fun consumeAsync(params: ConsumeParams, listener: ConsumeResponseListener): Unit = error("Unused")
    override fun getBillingConfigAsync(params: GetBillingConfigParams, listener: BillingConfigResponseListener): Unit = error("Unused")
    override fun getBillingChoiceInfoAsync(params: GetBillingChoiceInfoParams, listener: BillingChoiceInfoResponseListener): Unit = error("Unused")
    override fun showInAppMessages(activity: Activity, params: InAppMessageParams, listener: InAppMessageResponseListener): BillingResult = error("Unused")
    override fun showAlternativeBillingOnlyInformationDialog(activity: Activity, listener: AlternativeBillingOnlyInformationDialogListener): BillingResult = error("Unused")
    override fun showExternalOfferInformationDialog(activity: Activity, listener: ExternalOfferInformationDialogListener): BillingResult = error("Unused")
    override fun isAlternativeBillingOnlyAvailableAsync(listener: AlternativeBillingOnlyAvailabilityListener): Unit = error("Unused")
    override fun isExternalOfferAvailableAsync(listener: ExternalOfferAvailabilityListener): Unit = error("Unused")
    override fun createAlternativeBillingOnlyReportingDetailsAsync(listener: AlternativeBillingOnlyReportingDetailsListener): Unit = error("Unused")
    override fun createExternalOfferReportingDetailsAsync(listener: ExternalOfferReportingDetailsListener): Unit = error("Unused")
    override fun createBillingProgramReportingDetailsAsync(params: BillingProgramReportingDetailsParams, listener: BillingProgramReportingDetailsListener): Unit = error("Unused")
    override fun isBillingProgramAvailableAsync(program: Int, listener: BillingProgramAvailabilityListener): Unit = error("Unused")
    override fun launchExternalLink(activity: Activity, params: LaunchExternalLinkParams, listener: LaunchExternalLinkResponseListener): Unit = error("Unused")
    override fun showBillingProgramInformationDialog(activity: Activity, params: BillingProgramInformationDialogParams, listener: BillingProgramInformationDialogListener): Unit = error("Unused")
}

internal fun billingResult(code: Int = BillingClient.BillingResponseCode.OK): BillingResult =
    BillingResult.newBuilder().setResponseCode(code).build()
