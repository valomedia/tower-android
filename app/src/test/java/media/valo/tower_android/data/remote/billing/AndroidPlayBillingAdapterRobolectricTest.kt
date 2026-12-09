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
import android.app.Application
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.AcknowledgePurchaseResponseListener
import com.android.billingclient.api.AlternativeBillingOnlyAvailabilityListener
import com.android.billingclient.api.AlternativeBillingOnlyInformationDialogListener
import com.android.billingclient.api.AlternativeBillingOnlyReportingDetailsListener
import com.android.billingclient.api.BillingChoiceInfoResponseListener
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingConfigResponseListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingProgramAvailabilityListener
import com.android.billingclient.api.BillingProgramInformationDialogListener
import com.android.billingclient.api.BillingProgramInformationDialogParams
import com.android.billingclient.api.BillingProgramReportingDetailsListener
import com.android.billingclient.api.BillingProgramReportingDetailsParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ConsumeParams
import com.android.billingclient.api.ConsumeResponseListener
import com.android.billingclient.api.ExternalOfferAvailabilityListener
import com.android.billingclient.api.ExternalOfferInformationDialogListener
import com.android.billingclient.api.ExternalOfferReportingDetailsListener
import com.android.billingclient.api.GetBillingChoiceInfoParams
import com.android.billingclient.api.GetBillingConfigParams
import com.android.billingclient.api.InAppMessageParams
import com.android.billingclient.api.InAppMessageResponseListener
import com.android.billingclient.api.LaunchExternalLinkParams
import com.android.billingclient.api.LaunchExternalLinkResponseListener
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.ProductDetailsResponseListener
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesResponseListener
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryProductDetailsResult
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.TestPricingPhase
import com.android.billingclient.api.TestSubscriptionOffer
import com.android.billingclient.api.subscriptionProductDetails
import com.android.billingclient.api.subscriptionPurchase
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import media.valo.tower_android.model.SubscriptionTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.coroutines.ContinuationInterceptor

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33], manifest = Config.NONE)
class AndroidPlayBillingAdapterRobolectricTest {

    @Test
    fun `timed out connecting client is closed and the same data source retries with a fresh client`() = adapterTest {
        val factory = TestClientFactory()
        val adapter = AndroidPlayBillingAdapter(factory::create)
        val source = source(adapter)

        source.refreshPurchases()

        val retired = factory.clients.single()
        assertEquals(1, retired.starts)
        assertEquals(1, retired.ends)
        assertEquals(BillingClient.ConnectionState.CLOSED, retired.connectionState)
        assertFalse(source.state.value.isReady)
        assertFalse(source.state.value.isProcessing)
        assertNotNull(source.state.value.error)

        val retry = async(start = CoroutineStart.UNDISPATCHED) { source.refreshPurchases() }
        val current = factory.clients.last()
        assertEquals(2, factory.clients.size)
        assertEquals(BillingClient.ConnectionState.CONNECTING, current.connectionState)
        retired.finishSetup()
        retired.disconnect()
        retired.update(BillingResponseCode.OK, listOf(subscriptionPurchase(SubscriptionTier.MINI.productId)))
        repeat(3) { yield() }
        assertFalse(retry.isCompleted)
        assertFalse(adapter.isReady)
        assertNull(source.state.value.ownedTier)

        current.finishSetup()
        retry.await()

        assertTrue(source.state.value.isReady)
        assertFalse(source.state.value.isProcessing)
        assertNull(source.state.value.error)
        assertNull(source.state.value.ownedTier)
        source.refreshPurchases()
        assertEquals(2, factory.clients.size)
        assertEquals(1, retired.starts)
        assertEquals(1, current.starts)
        assertEquals(0, current.ends)
    }

    @Test
    fun `caller cancellation fences callbacks before closing and late callbacks cannot affect retry`() = adapterTest {
        val factory = TestClientFactory()
        val adapter = AndroidPlayBillingAdapter(factory::create)
        var updates = 0
        var disconnects = 0
        adapter.onPurchasesUpdated = { _, _ -> updates++ }
        adapter.onDisconnected = { disconnects++ }
        val attempt = launch(start = CoroutineStart.UNDISPATCHED) { adapter.connect() }
        val retired = factory.clients.single()
        retired.onEnd = {
            retired.update(BillingResponseCode.USER_CANCELED)
            retired.disconnect()
            retired.finishSetup()
        }

        attempt.cancelAndJoin()

        assertEquals(1, retired.ends)
        assertFalse(adapter.isReady)
        assertEquals(0, updates)
        assertEquals(0, disconnects)
        val retry = async(start = CoroutineStart.UNDISPATCHED) { adapter.connect() }
        val current = factory.clients.last()
        assertEquals(2, factory.clients.size)
        retired.finishSetup(BillingResponseCode.ERROR)
        retired.finishSetup()
        assertFalse(retry.isCompleted)
        current.finishSetup()
        retry.await()

        retired.update(BillingResponseCode.USER_CANCELED)
        retired.disconnect()
        assertEquals(0, updates)
        assertEquals(0, disconnects)
        assertTrue(adapter.isReady)
        current.update(BillingResponseCode.USER_CANCELED)
        current.disconnect()
        assertEquals(1, updates)
        assertEquals(1, disconnects)
    }

    @Test
    fun `cancellation after setup callback but before resumption also retires the attempt`() = adapterTest {
        val factory = TestClientFactory()
        val adapter = AndroidPlayBillingAdapter(factory::create)
        val attempt = launch(start = CoroutineStart.UNDISPATCHED) { adapter.connect() }
        val retired = factory.clients.single()

        retired.finishSetup()
        attempt.cancelAndJoin()

        assertEquals(1, retired.ends)
        assertFalse(adapter.isReady)
        val retry = async(start = CoroutineStart.UNDISPATCHED) { adapter.connect() }
        assertEquals(2, factory.clients.size)
        factory.clients.last().finishSetup()
        retry.await()
        assertTrue(adapter.isReady)
    }

    @Test
    fun `failed setup retires its client instead of reusing a closed connection`() = adapterTest {
        val factory = TestClientFactory()
        val adapter = AndroidPlayBillingAdapter(factory::create)
        val attempt = async(start = CoroutineStart.UNDISPATCHED) { runCatching { adapter.connect() } }
        val retired = factory.clients.single()

        retired.finishSetup(BillingResponseCode.SERVICE_UNAVAILABLE)

        assertTrue(attempt.await().exceptionOrNull() is BillingException)
        assertEquals(1, retired.ends)
        val retry = async(start = CoroutineStart.UNDISPATCHED) { adapter.connect() }
        assertEquals(2, factory.clients.size)
        factory.clients.last().finishSetup()
        retry.await()
        assertTrue(adapter.isReady)
        assertEquals(1, retired.starts)
    }

    @Test
    fun `successful connections and ordinary disconnections keep the shared lifetime client`() = adapterTest {
        val factory = TestClientFactory { connectImmediately = true }
        val adapter = AndroidPlayBillingAdapter(factory::create)
        adapter.connect()
        val client = factory.clients.single()
        adapter.connect()
        assertEquals(1, client.starts)

        client.disconnect()
        assertFalse(adapter.isReady)
        adapter.connect()

        assertEquals(1, factory.clients.size)
        assertEquals(2, client.starts)
        assertEquals(0, client.ends)
        assertTrue(adapter.isReady)
    }

    @Test
    fun `subscription inventory explicitly includes suspended purchases`() = adapterTest {
        val suspended = subscriptionPurchase(SubscriptionTier.MINI.productId, suspended = true)
        val factory = TestClientFactory {
            connectImmediately = true
            purchases = listOf(suspended)
        }
        val adapter = AndroidPlayBillingAdapter(factory::create)
        adapter.connect()

        assertEquals(listOf(suspended), adapter.queryPurchases())

        val params = factory.clients.single().purchaseQueries.single()
        assertTrue(params.getIncludeSuspendedSubscriptions())
        // Product type's accessor is obfuscated in the pinned Billing library.
        assertEquals(BillingClient.ProductType.SUBS, params.zza())
        assertTrue(suspended.isSuspended)
    }

    @Test
    fun `product purchase and acknowledgement timeouts never retire a ready client`() = adapterTest {
        val factory = TestClientFactory { connectImmediately = true }
        val adapter = AndroidPlayBillingAdapter(factory::create)
        adapter.connect()
        val client = factory.clients.single()
        client.answerProducts = false
        client.answerPurchases = false
        client.answerAcknowledgements = false
        val operations: List<suspend () -> Unit> = listOf(
            { adapter.queryProducts(listOf(SubscriptionTier.MINI.productId)) },
            { adapter.queryPurchases() },
            { adapter.acknowledge("test-purchase") }
        )
        for (operation in operations) {
            assertNull(withTimeoutOrNull(100) { operation(); true })
            assertTrue(adapter.isReady)
            assertEquals(0, client.ends)
            adapter.connect()
        }

        client.answerProducts = true
        client.answerPurchases = true
        client.answerAcknowledgements = true
        operations.forEach { it() }
        assertEquals(1, factory.clients.size)
        assertEquals(1, client.starts)
        var updates = 0
        adapter.onPurchasesUpdated = { _, _ -> updates++ }
        client.update(BillingResponseCode.OK, emptyList())
        assertEquals(1, updates)
    }

    @Test
    fun `delayed cancellation delivered to replacement client cannot release newer checkout`() = adapterTest {
        val product = subscriptionProductDetails(
            SubscriptionTier.MINI.productId,
            offers = listOf(TestSubscriptionOffer(
                basePlanId = "monthly",
                pricingPhases = listOf(TestPricingPhase("P1M", "9,99 €"))
            ))
        )
        val factory = TestClientFactory {
            connectImmediately = true
            products = listOf(product)
        }
        val adapter = AndroidPlayBillingAdapter(factory::create)
        var returned: (() -> Unit)? = null
        val source = source(adapter, CheckoutReturnObserver { _, callback ->
            returned = callback
            val dispose: () -> Unit = { returned = null }
            dispose
        })
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            source.launchPurchase(controller.get(), SubscriptionTier.MINI)
            val retired = factory.clients.single()
            retired.disconnect()
            retired.connectImmediately = false
            val reconnect = async(start = CoroutineStart.UNDISPATCHED) { source.refreshPurchases() }
            retired.finishSetup(BillingResponseCode.SERVICE_UNAVAILABLE)
            reconnect.await()
            repeat(3) { yield() }
            assertEquals(1, retired.ends)
            assertTrue(source.state.value.isProcessing)

            // A successful empty restoration while Play UI is active must not release checkout.
            source.refreshPurchases()
            assertTrue(source.state.value.isProcessing)
            assertEquals(2, factory.clients.size)
            retired.update(BillingResponseCode.USER_CANCELED)
            repeat(3) { yield() }
            assertTrue(source.state.value.isProcessing)

            returned!!()
            repeat(10) { yield() }
            assertFalse(source.state.value.isProcessing)
            assertTrue(source.state.value.isReady)
            assertNull(source.state.value.error)
            source.launchPurchase(controller.get(), SubscriptionTier.MINI)
            val replacement = factory.clients.last()
            assertEquals(1, replacement.launches)

            // Play's package-scoped broadcast from A can arrive at the replacement client
            // after B starts; invoking only the retired listener does not model that race.
            replacement.update(BillingResponseCode.USER_CANCELED)
            repeat(10) { yield() }
            assertTrue(source.state.value.isProcessing)
            source.refreshPurchases()
            assertTrue(source.state.value.isProcessing)
            try {
                source.launchPurchase(controller.get(), SubscriptionTier.MINI)
                error("A delayed cancellation must not permit another checkout")
            } catch (_: BillingException) {
                assertEquals(1, replacement.launches)
            }

            returned!!()
            repeat(10) { yield() }
            assertFalse(source.state.value.isProcessing)
            source.launchPurchase(controller.get(), SubscriptionTier.MINI)
            assertEquals(2, replacement.launches)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun `query timeout during checkout keeps the client and its purchase listener alive`() = adapterTest {
        val product = subscriptionProductDetails(
            SubscriptionTier.MINI.productId,
            offers = listOf(TestSubscriptionOffer(
                basePlanId = "monthly",
                pricingPhases = listOf(TestPricingPhase("P1M", "9,99 €"))
            ))
        )
        val factory = TestClientFactory {
            connectImmediately = true
            products = listOf(product)
        }
        val adapter = AndroidPlayBillingAdapter(factory::create)
        var returned: (() -> Unit)? = null
        val source = source(adapter, CheckoutReturnObserver { _, callback ->
            returned = callback
            val dispose: () -> Unit = { returned = null }
            dispose
        })
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            source.launchPurchase(controller.get(), SubscriptionTier.MINI)
            val client = factory.clients.single()
            assertEquals(1, client.launches)
            assertTrue(source.state.value.isProcessing)
            client.answerPurchases = false

            source.refreshPurchases()

            assertTrue(source.state.value.isProcessing)
            val refreshError = source.state.value.error
            assertNotNull(refreshError)
            assertTrue(adapter.isReady)
            assertEquals(0, client.ends)
            assertEquals(1, factory.clients.size)
            client.update(BillingResponseCode.USER_CANCELED)
            repeat(3) { yield() }
            assertTrue(source.state.value.isProcessing)
            assertEquals(refreshError, source.state.value.error)
            client.answerPurchases = true
            returned!!()
            repeat(10) { yield() }
            assertFalse(source.state.value.isProcessing)
            assertNull(source.state.value.error)
        } finally {
            controller.pause().stop().destroy()
        }
    }
}

private fun adapterTest(block: suspend CoroutineScope.() -> Unit) = runBlocking {
    withTimeout(10_000, block)
}

private fun CoroutineScope.source(
    adapter: PlayBillingAdapter,
    observer: CheckoutReturnObserver = CheckoutReturnObserver { _, _ -> {} }
) = PlayBillingDataSource(
    adapter,
    this,
    coroutineContext[ContinuationInterceptor] as CoroutineDispatcher,
    PurchaseAcknowledgementScheduler {},
    observer,
    operationTimeoutMillis = 100
)

private fun billingResult(code: Int = BillingResponseCode.OK): BillingResult =
    BillingResult.newBuilder().setResponseCode(code).build()

private class TestClientFactory(private val configure: TestBillingClient.() -> Unit = {}) {
    val clients = mutableListOf<TestBillingClient>()

    fun create(listener: PurchasesUpdatedListener): BillingClient =
        TestBillingClient(listener).apply(configure).also { clients += it }
}

private class TestBillingClient(private val purchasesListener: PurchasesUpdatedListener) : BillingClient() {
    private var state = ConnectionState.DISCONNECTED
    private lateinit var stateListener: BillingClientStateListener
    var starts = 0
    var ends = 0
    var launches = 0
    var connectImmediately = false
    var answerProducts = true
    var answerPurchases = true
    var answerAcknowledgements = true
    var products = emptyList<ProductDetails>()
    var purchases = emptyList<Purchase>()
    val purchaseQueries = mutableListOf<QueryPurchasesParams>()
    var onEnd: () -> Unit = {}

    override fun isReady(): Boolean = state == ConnectionState.CONNECTED
    override fun getConnectionState(): Int = state

    override fun startConnection(listener: BillingClientStateListener) {
        starts++
        if (state == ConnectionState.CONNECTING || state == ConnectionState.CLOSED) {
            listener.onBillingSetupFinished(billingResult(BillingResponseCode.DEVELOPER_ERROR))
            return
        }
        state = ConnectionState.CONNECTING
        stateListener = listener
        if (connectImmediately) finishSetup()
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
        if (answerProducts) listener.onProductDetailsResponse(
            billingResult(),
            QueryProductDetailsResult.create(products, emptyList())
        )
    }

    override fun queryPurchasesAsync(params: QueryPurchasesParams, listener: PurchasesResponseListener) {
        purchaseQueries += params
        if (answerPurchases) listener.onQueryPurchasesResponse(billingResult(), purchases)
    }

    override fun acknowledgePurchase(params: AcknowledgePurchaseParams, listener: AcknowledgePurchaseResponseListener) {
        if (answerAcknowledgements) listener.onAcknowledgePurchaseResponse(billingResult())
    }

    override fun launchBillingFlow(activity: Activity, params: BillingFlowParams): BillingResult {
        check(isReady)
        launches++
        return billingResult()
    }

    override fun isFeatureSupported(feature: String): BillingResult = error("Unused in adapter tests")
    override fun consumeAsync(params: ConsumeParams, listener: ConsumeResponseListener): Unit =
        error("Unused in adapter tests")
    override fun getBillingConfigAsync(params: GetBillingConfigParams, listener: BillingConfigResponseListener): Unit =
        error("Unused in adapter tests")
    override fun getBillingChoiceInfoAsync(params: GetBillingChoiceInfoParams, listener: BillingChoiceInfoResponseListener): Unit =
        error("Unused in adapter tests")
    override fun showInAppMessages(activity: Activity, params: InAppMessageParams, listener: InAppMessageResponseListener): BillingResult =
        error("Unused in adapter tests")
    override fun showAlternativeBillingOnlyInformationDialog(activity: Activity, listener: AlternativeBillingOnlyInformationDialogListener): BillingResult =
        error("Unused in adapter tests")
    override fun showExternalOfferInformationDialog(activity: Activity, listener: ExternalOfferInformationDialogListener): BillingResult =
        error("Unused in adapter tests")
    override fun isAlternativeBillingOnlyAvailableAsync(listener: AlternativeBillingOnlyAvailabilityListener): Unit =
        error("Unused in adapter tests")
    override fun isExternalOfferAvailableAsync(listener: ExternalOfferAvailabilityListener): Unit =
        error("Unused in adapter tests")
    override fun createAlternativeBillingOnlyReportingDetailsAsync(listener: AlternativeBillingOnlyReportingDetailsListener): Unit =
        error("Unused in adapter tests")
    override fun createExternalOfferReportingDetailsAsync(listener: ExternalOfferReportingDetailsListener): Unit =
        error("Unused in adapter tests")
    override fun createBillingProgramReportingDetailsAsync(params: BillingProgramReportingDetailsParams, listener: BillingProgramReportingDetailsListener): Unit =
        error("Unused in adapter tests")
    override fun isBillingProgramAvailableAsync(program: Int, listener: BillingProgramAvailabilityListener): Unit =
        error("Unused in adapter tests")
    override fun launchExternalLink(activity: Activity, params: LaunchExternalLinkParams, listener: LaunchExternalLinkResponseListener): Unit =
        error("Unused in adapter tests")
    override fun showBillingProgramInformationDialog(activity: Activity, params: BillingProgramInformationDialogParams, listener: BillingProgramInformationDialogListener): Unit =
        error("Unused in adapter tests")
}
