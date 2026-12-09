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

import android.app.Application
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.subscriptionPurchase
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import media.valo.tower_android.model.SubscriptionTier
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.coroutines.ContinuationInterceptor

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33], manifest = Config.NONE)
class PlayBillingConnectionRobolectricTest {
    @Test
    fun `timed out setup retires its client and late callbacks cannot affect retry`() = connectionTest {
        val fixture = ConnectionFixture(this)
        val source = fixture.source
        source.refreshPurchases()
        val retired = fixture.clients.single()
        assertEquals(1, retired.ends)
        assertFalse(source.state.value.isReady)
        assertFalse(source.state.value.isProcessing)
        assertNotNull(source.state.value.error)

        val retry = async(start = CoroutineStart.UNDISPATCHED) { source.refreshPurchases() }
        val current = fixture.clients.last()
        assertEquals(2, fixture.clients.size)
        retired.finishSetup()
        retired.disconnect()
        retired.update(BillingResponseCode.OK, listOf(subscriptionPurchase(SubscriptionTier.MINI.productId)))
        repeat(3) { yield() }
        assertFalse(retry.isCompleted)
        assertNull(source.state.value.ownedTier)
        current.finishSetup()
        retry.await()
        assertTrue(source.state.value.isReady)
        assertNull(source.state.value.error)
        source.refreshPurchases()
        assertEquals(1, current.connections)
        assertEquals(0, current.ends)
    }

    @Test
    fun `caller cancellation retires setup and fences callbacks fired while closing`() = connectionTest {
        val fixture = ConnectionFixture(this)
        val source = fixture.source
        val attempt = launch(start = CoroutineStart.UNDISPATCHED) { source.refreshPurchases() }
        val retired = fixture.clients.single()
        retired.onEnd = {
            retired.update(BillingResponseCode.ERROR)
            retired.disconnect()
            retired.finishSetup()
        }
        attempt.cancelAndJoin()
        repeat(3) { yield() }
        assertEquals(1, retired.ends)
        assertFalse(source.state.value.isProcessing)
        assertNull(source.state.value.error)
        val retry = async(start = CoroutineStart.UNDISPATCHED) { source.refreshPurchases() }
        retired.finishSetup(BillingResponseCode.ERROR)
        assertFalse(retry.isCompleted)
        fixture.clients.last().finishSetup()
        retry.await()
        assertTrue(source.state.value.isReady)
        assertNull(source.state.value.error)
    }

    @Test
    fun `cancellation after setup callback but before resumption retires the attempt`() = connectionTest {
        val fixture = ConnectionFixture(this)
        val attempt = launch(start = CoroutineStart.UNDISPATCHED) { fixture.source.refreshPurchases() }
        val retired = fixture.clients.single()
        retired.finishSetup()
        attempt.cancelAndJoin()
        assertEquals(1, retired.ends)
        val retry = async(start = CoroutineStart.UNDISPATCHED) { fixture.source.refreshPurchases() }
        assertEquals(2, fixture.clients.size)
        fixture.clients.last().finishSetup()
        retry.await()
        assertTrue(fixture.source.state.value.isReady)
    }

    @Test
    fun `failed setup retries on a fresh client but ordinary disconnection reuses it`() = connectionTest {
        val fixture = ConnectionFixture(this)
        val attempt = async(start = CoroutineStart.UNDISPATCHED) { fixture.source.refreshPurchases() }
        val retired = fixture.clients.single()
        retired.finishSetup(BillingResponseCode.SERVICE_UNAVAILABLE)
        attempt.await()
        assertEquals(1, retired.ends)
        assertNotNull(fixture.source.state.value.error)
        val retry = async(start = CoroutineStart.UNDISPATCHED) { fixture.source.refreshPurchases() }
        val current = fixture.clients.last()
        current.finishSetup()
        retry.await()
        current.disconnect()
        repeat(3) { yield() }
        assertFalse(fixture.source.state.value.isReady)
        current.connectImmediately = true
        fixture.source.refreshPurchases()
        assertEquals(2, fixture.clients.size)
        assertEquals(2, current.connections)
        assertEquals(0, current.ends)
        assertTrue(fixture.source.state.value.isReady)
    }

    @Test
    fun `subscription inventory explicitly includes suspended purchases`() = connectionTest {
        val fixture = ConnectionFixture(this)
        val client = fixture.clients.single()
        client.connectImmediately = true
        client.inventory = listOf(subscriptionPurchase(SubscriptionTier.MINI.productId, suspended = true))
        fixture.source.refreshPurchases()
        val params = client.purchaseQueryParams.single()
        assertTrue(params.getIncludeSuspendedSubscriptions())
        assertEquals(BillingClient.ProductType.SUBS, params.zza())
        assertTrue(fixture.source.state.value.hasSuspendedSubscription)
        assertFalse(fixture.source.state.value.hasActiveSubscription)
    }

    @Test
    fun `service query timeouts retain a ready client and its purchase listener`() = connectionTest {
        val fixture = ConnectionFixture(this)
        val client = fixture.clients.single()
        client.connectImmediately = true
        client.answerPurchases = false
        fixture.source.refreshPurchases()
        assertNotNull(fixture.source.state.value.error)
        client.answerProducts = false
        try {
            fixture.source.getSubscriptionOffers()
            error("Expected a query timeout")
        } catch (_: BillingException) {
            assertTrue(client.isReady)
        }
        assertEquals(0, client.ends)
        assertEquals(1, client.connections)
        client.answerPurchases = true
        client.inventory = listOf(subscriptionPurchase(SubscriptionTier.MINI.productId, acknowledged = true))
        client.update(BillingResponseCode.OK, client.inventory)
        repeat(10) { yield() }
        assertEquals(SubscriptionTier.MINI, fixture.source.state.value.ownedTier)
        assertTrue(fixture.source.state.value.isReady)
        assertNull(fixture.source.state.value.error)
    }
}

private fun connectionTest(block: suspend CoroutineScope.() -> Unit) = runBlocking {
    withTimeout(10_000, block)
}

private class ConnectionFixture(scope: CoroutineScope) {
    val clients = mutableListOf<TestBillingClient>()
    val source = PlayBillingDataSource(
        { listener ->
            TestBillingClient(scope).apply {
                purchasesListener = listener
                connectImmediately = false
            }.also { clients += it }
        },
        scope,
        scope.coroutineContext[ContinuationInterceptor] as CoroutineDispatcher,
        PurchaseAcknowledgementScheduler {},
        CheckoutReturnObserver { _, _ -> {} },
        operationTimeoutMillis = 100
    )
}
