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
import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.TestPricingPhase
import com.android.billingclient.api.TestSubscriptionOffer
import com.android.billingclient.api.subscriptionProductDetails
import com.android.billingclient.api.subscriptionPurchase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import media.valo.tower_android.model.SubscriptionTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.resume

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33], manifest = Config.NONE)
class PlayBillingPurchasesRobolectricTest {

    @Test
    fun `restore recognizes non-renewing purchased ownership and acknowledges it`() = billingTest {
        adapter.inventory = listOf(purchase(autoRenewing = false))

        source.refreshPurchases()
        settle()

        assertEquals(SubscriptionTier.MINI, source.state.value.ownedTier)
        assertTrue(source.state.value.hasActiveSubscription)
        assertTrue(source.state.value.isReady)
        assertFalse(source.state.value.isProcessing)
        assertFalse(source.state.value.hasPendingPurchase)
        assertNull(source.state.value.error)
        assertEquals(listOf("test-purchase"), adapter.acknowledgements)
    }

    @Test
    fun `already acknowledged purchases are restored without acknowledging again`() = billingTest {
        adapter.inventory = listOf(purchase(acknowledged = true))
        source.refreshPurchases()
        assertEquals(SubscriptionTier.MINI, source.state.value.ownedTier)
        assertTrue(adapter.acknowledgements.isEmpty())
    }

    @Test
    fun `pending has no ownership and blocks every tier without acknowledgement`() = billingTest {
        adapter.inventory = listOf(purchase(pending = true))
        source.refreshPurchases()
        assertTrue(source.state.value.hasPendingPurchase)
        assertFalse(source.state.value.hasActiveSubscription)
        assertNull(source.state.value.ownedTier)
        for (tier in SubscriptionTier.entries) {
            expectBillingFailure { source.launchPurchase(activity, tier) }
        }
        assertTrue(adapter.launches.isEmpty())
        assertTrue(adapter.acknowledgements.isEmpty())
        assertFalse(source.state.value.isProcessing)
    }

    @Test
    fun `owned subscription blocks every tier instead of specifying a replacement`() = billingTest {
        adapter.inventory = listOf(purchase(acknowledged = true))
        for (tier in SubscriptionTier.entries) {
            expectBillingFailure { source.launchPurchase(activity, tier) }
        }
        assertEquals(SubscriptionTier.MINI, source.state.value.ownedTier)
        assertTrue(adapter.launches.isEmpty())
        assertTrue(adapter.productQueries.isEmpty())
    }

    @Test
    fun `suspended subscription is restored separately and prevents buying any tier`() = billingTest {
        adapter.inventory = listOf(purchase(acknowledged = true, suspended = true))
        source.refreshPurchases()

        assertTrue(source.state.value.isReady)
        assertTrue(source.state.value.hasSuspendedSubscription)
        assertFalse(source.state.value.hasActiveSubscription)
        assertNull(source.state.value.ownedTier)
        assertFalse(source.state.value.hasPendingPurchase)
        for (tier in SubscriptionTier.entries) {
            val failure = expectBillingFailure { source.launchPurchase(activity, tier) }
            assertTrue(failure.message!!.contains("Google Play"))
        }
        assertTrue(adapter.launches.isEmpty())
        assertTrue(adapter.productQueries.isEmpty())
        assertTrue(adapter.acknowledgements.isEmpty())
    }

    @Test
    fun `resumed subscription callback replaces suspended state with active ownership`() = billingTest {
        adapter.inventory = listOf(purchase(acknowledged = true, suspended = true))
        source.refreshPurchases()
        adapter.inventory = listOf(purchase(acknowledged = true))

        adapter.update(BillingResponseCode.OK, adapter.inventory)
        settle()

        assertFalse(source.state.value.hasSuspendedSubscription)
        assertTrue(source.state.value.hasActiveSubscription)
        assertEquals(SubscriptionTier.MINI, source.state.value.ownedTier)
        assertNull(source.state.value.error)
    }

    @Test
    fun `unknown suspended subscription also prevents a second purchase`() = billingTest {
        adapter.inventory = listOf(subscriptionPurchase("legacy.subscription", suspended = true))

        expectBillingFailure { source.launchPurchase(activity, SubscriptionTier.BASIC) }

        assertTrue(adapter.launches.isEmpty())
        assertTrue(source.state.value.hasSuspendedSubscription)
        assertFalse(source.state.value.hasActiveSubscription)
        assertNull(source.state.value.ownedTier)
        assertNotNull(source.state.value.error)
    }

    @Test
    fun `unknown active subscription restores ownership and prevents a second purchase`() = billingTest {
        adapter.inventory = listOf(subscriptionPurchase("legacy.subscription"))
        source.refreshPurchases()

        assertTrue(source.state.value.isReady)
        assertTrue(source.state.value.hasActiveSubscription)
        assertNull(source.state.value.ownedTier)
        assertFalse(source.state.value.hasPendingPurchase)
        assertFalse(source.state.value.hasSuspendedSubscription)
        assertNull(source.state.value.error)
        for (tier in SubscriptionTier.entries) {
            expectBillingFailure { source.launchPurchase(activity, tier) }
        }
        assertTrue(adapter.launches.isEmpty())
        assertNotNull(source.state.value.error)
    }

    @Test
    fun `restoration replaces recognized unknown suspended and absent ownership`() = billingTest {
        adapter.inventory = listOf(purchase(acknowledged = true))
        source.refreshPurchases()
        assertTrue(source.state.value.hasActiveSubscription)
        assertEquals(SubscriptionTier.MINI, source.state.value.ownedTier)

        adapter.inventory = listOf(subscriptionPurchase("legacy.subscription"))
        source.refreshPurchases()
        assertTrue(source.state.value.hasActiveSubscription)
        assertNull(source.state.value.ownedTier)

        adapter.inventory = listOf(subscriptionPurchase("legacy.subscription", suspended = true))
        source.refreshPurchases()
        assertFalse(source.state.value.hasActiveSubscription)
        assertTrue(source.state.value.hasSuspendedSubscription)
        assertNull(source.state.value.ownedTier)

        adapter.inventory = emptyList()
        source.refreshPurchases()
        assertFalse(source.state.value.hasActiveSubscription)
        assertFalse(source.state.value.hasSuspendedSubscription)
        assertNull(source.state.value.ownedTier)
    }

    @Test
    fun `unknown active callback survives failed reconciliation until an empty restore`() = billingTest {
        source.refreshPurchases()
        adapter.query = { throw BillingException("Käufe konnten nicht geladen werden.") }
        adapter.update(BillingResponseCode.OK, listOf(subscriptionPurchase("legacy.subscription")))
        settle()

        assertTrue(source.state.value.hasActiveSubscription)
        assertNull(source.state.value.ownedTier)
        assertFalse(source.state.value.isReady)
        assertNotNull(source.state.value.error)

        adapter.query = { emptyList() }
        source.refreshPurchases()
        assertFalse(source.state.value.hasActiveSubscription)
        assertNull(source.state.value.ownedTier)
        assertTrue(source.state.value.isReady)
        assertNull(source.state.value.error)
    }

    @Test
    fun `launch freshly queries details and selects the same monthly base plan as display`() = billingTest {
        source.getSubscriptionOffers()
        val fresh = product(
            listOf(
                plan("monthly", offerId = "intro", period = "P1M"),
                plan("annual", period = "P1Y"),
                plan("monthly", period = "P1M"),
                plan("other-monthly", period = "P1M")
            )
        )
        adapter.products = listOf(fresh)

        source.launchPurchase(activity, SubscriptionTier.MINI)

        assertEquals(2, adapter.productQueries.size)
        assertEquals(listOf(SubscriptionTier.MINI.productId), adapter.productQueries.last())
        assertSame(fresh, adapter.launches.single().first)
        assertEquals("token-monthly-base", adapter.launches.single().second)
        assertEquals(fresh.monthlyBasePlan()?.offerToken, adapter.launches.single().second)
        assertEquals("9,99 €", fresh.toSubscriptionOffer()?.formattedPrice)
        assertTrue(source.state.value.isProcessing)
        assertNull(source.state.value.ownedTier)
    }

    @Test
    fun `Play parameters contain only the selected product and token without replacement`() = billingTest {
        val details = product()
        val params = purchaseParams(details, details.monthlyBasePlan()!!.offerToken)
        // Billing exposes these accessors under obfuscated names in the pinned library.
        // Keep the assertions here so an SDK change cannot silently change purchase parameters.
        val selected = params.zzk().single() as com.android.billingclient.api.BillingFlowParams.ProductDetailsParams
        assertSame(details, selected.zza())
        assertEquals("token-monthly-base", selected.zzb())
        assertNull(selected.subscriptionProductReplacementParams)
        assertNull(params.zzh())
    }

    @Test
    fun `no monthly plan prevents launch even when a price was available earlier`() = billingTest {
        source.getSubscriptionOffers()
        adapter.products = listOf(product(listOf(plan("annual", period = "P1Y"))))
        expectBillingFailure { source.launchPurchase(activity, SubscriptionTier.MINI) }
        assertTrue(adapter.launches.isEmpty())
        assertFalse(source.state.value.isProcessing)
    }

    @Test
    fun `checkout has no timeout and double taps do not launch a second flow`() = billingTest(timeout = 50) {
        source.launchPurchase(activity, SubscriptionTier.MINI)
        delay(150)
        assertTrue(source.state.value.isProcessing)
        expectBillingFailure { source.launchPurchase(activity, SubscriptionTier.BASIC) }
        assertEquals(1, adapter.launches.size)

        adapter.update(BillingResponseCode.USER_CANCELED)
        settle()
        assertTrue(source.state.value.isProcessing)
        completeCheckout()
        assertFalse(source.state.value.isProcessing)
        assertNull(source.state.value.error)
    }

    @Test
    fun `refresh during checkout does not release its processing reservation`() = billingTest {
        source.launchPurchase(activity, SubscriptionTier.MINI)
        source.refreshPurchases()
        assertTrue(source.state.value.isProcessing)
        adapter.update(BillingResponseCode.USER_CANCELED)
        settle()
        assertTrue(source.state.value.isProcessing)
        completeCheckout()
        assertFalse(source.state.value.isProcessing)
    }

    @Test
    fun `restore publishes ownership without releasing checkout before UI return`() = billingTest {
        source.launchPurchase(activity, SubscriptionTier.MINI)
        adapter.inventory = listOf(purchase(acknowledged = true))
        source.refreshPurchases()
        assertTrue(source.state.value.isProcessing)
        assertEquals(SubscriptionTier.MINI, source.state.value.ownedTier)
        completeCheckout()
        assertFalse(source.state.value.isProcessing)
    }

    @Test
    fun `callbacks cannot release an active checkout regardless of outcome or inventory`() {
        val outcomes = listOf(
            BillingResponseCode.USER_CANCELED to emptyList(),
            BillingResponseCode.ERROR to emptyList(),
            BillingResponseCode.ITEM_ALREADY_OWNED to listOf(purchase(acknowledged = true)),
            BillingResponseCode.OK to emptyList(),
            BillingResponseCode.OK to listOf(purchase()),
            BillingResponseCode.OK to listOf(purchase(pending = true))
        )
        for ((code, inventory) in outcomes) billingTest {
            source.launchPurchase(activity, SubscriptionTier.MINI)
            adapter.inventory = inventory
            adapter.update(code, inventory)
            settle()
            assertTrue(source.state.value.isProcessing)
            source.refreshPurchases()
            assertTrue(source.state.value.isProcessing)
            expectBillingFailure { source.launchPurchase(activity, SubscriptionTier.MINI) }
            assertEquals(1, adapter.launches.size)
            completeCheckout()
            assertFalse(source.state.value.isProcessing)
        }
    }

    @Test
    fun `queued cancellation from before launch cannot cancel a newer checkout`() = billingTest {
        adapter.update(BillingResponseCode.USER_CANCELED)
        source.launchPurchase(activity, SubscriptionTier.MINI)
        settle()
        assertTrue(source.state.value.isProcessing)
        assertEquals(1, adapter.launches.size)
        assertNull(source.state.value.error)
    }

    @Test
    fun `queued error cannot replace the result of a newer failed launch`() = billingTest {
        adapter.update(BillingResponseCode.ERROR)
        adapter.products = emptyList()
        val failure = expectBillingFailure { source.launchPurchase(activity, SubscriptionTier.MINI) }
        settle()
        assertEquals(failure.message, source.state.value.error)
        assertFalse(source.state.value.isProcessing)
    }

    @Test
    fun `immediate cancellation is not an error or ownership`() = billingTest {
        adapter.launchResult = result(BillingResponseCode.USER_CANCELED)
        source.launchPurchase(activity, SubscriptionTier.MINI)
        assertFalse(source.state.value.isProcessing)
        assertNull(source.state.value.error)
        assertNull(source.state.value.ownedTier)
    }

    @Test
    fun `immediate errors release checkout but listener errors wait for UI return`() = billingTest {
        adapter.launchResult = result(BillingResponseCode.ERROR)
        expectBillingFailure { source.launchPurchase(activity, SubscriptionTier.MINI) }
        assertFalse(source.state.value.isProcessing)
        assertTrue(source.state.value.error!!.contains("Google Play"))
        source.clearError()
        assertNull(source.state.value.error)

        adapter.launchResult = result(BillingResponseCode.OK)
        source.launchPurchase(activity, SubscriptionTier.MINI)
        adapter.update(BillingResponseCode.NETWORK_ERROR)
        settle()
        assertTrue(source.state.value.isProcessing)
        assertNotNull(source.state.value.error)
        completeCheckout()
        assertFalse(source.state.value.isProcessing)
        assertNotNull(source.state.value.error)
    }

    @Test
    fun `checkout failure survives a foreground refresh with empty inventory until dismissed`() = billingTest {
        source.launchPurchase(activity, SubscriptionTier.MINI)
        adapter.update(BillingResponseCode.NETWORK_ERROR)
        settle()
        completeCheckout()
        val checkoutError = source.state.value.error
        assertNotNull(checkoutError)

        // TrialExpiryViewModel refreshes this shared state whenever the app returns to foreground.
        BillingRepository(source).refreshPurchases()

        assertEquals(checkoutError, source.state.value.error)
        assertNull(source.state.value.ownedTier)
        assertTrue(source.state.value.isReady)
        assertFalse(source.state.value.isProcessing)
        source.clearError()
        assertNull(source.state.value.error)
    }

    @Test
    fun `failed and recovered refreshes do not replace a checkout failure`() = billingTest {
        source.launchPurchase(activity, SubscriptionTier.MINI)
        adapter.update(BillingResponseCode.NETWORK_ERROR)
        settle()
        completeCheckout()
        val checkoutError = source.state.value.error
        assertNotNull(checkoutError)

        adapter.query = { throw BillingException("Käufe konnten nicht geladen werden.") }
        source.refreshPurchases()
        assertFalse(source.state.value.isReady)
        assertEquals(checkoutError, source.state.value.error)
        adapter.query = { emptyList() }
        source.refreshPurchases()
        assertEquals(checkoutError, source.state.value.error)

        source.launchPurchase(activity, SubscriptionTier.MINI)
        assertNull(source.state.value.error)
        assertTrue(source.state.value.isProcessing)
    }

    @Test
    fun `refresh begun before a checkout failure cannot erase its error on completion`() = billingTest {
        source.launchPurchase(activity, SubscriptionTier.MINI)
        val snapshot = CompletableDeferred<List<Purchase>>()
        adapter.query = { snapshot.await() }
        val refresh = scope.launch { source.refreshPurchases() }
        settle()
        adapter.update(BillingResponseCode.ERROR)
        settle()
        val checkoutError = source.state.value.error
        assertNotNull(checkoutError)

        snapshot.complete(emptyList())
        refresh.join()
        assertTrue(source.state.value.isProcessing)
        completeCheckout()

        assertEquals(checkoutError, source.state.value.error)
        assertTrue(source.state.value.isReady)
        assertFalse(source.state.value.isProcessing)
    }

    @Test
    fun `already-owned callback keeps its explanation after automatic restoration`() = billingTest {
        source.launchPurchase(activity, SubscriptionTier.MINI)
        adapter.inventory = listOf(purchase(acknowledged = true))
        adapter.update(BillingResponseCode.ITEM_ALREADY_OWNED)
        settle()

        assertEquals(billingError(BillingResponseCode.ITEM_ALREADY_OWNED), source.state.value.error)
        assertEquals(SubscriptionTier.MINI, source.state.value.ownedTier)
        assertEquals(2, adapter.purchaseQueries)
        assertTrue(source.state.value.isProcessing)
        completeCheckout()
        assertFalse(source.state.value.isProcessing)
    }

    @Test
    fun `a subsequent purchase outcome clears the checkout failure`() = billingTest {
        for (outcome in listOf(BillingResponseCode.USER_CANCELED, BillingResponseCode.OK)) {
            adapter.update(BillingResponseCode.ERROR)
            settle()
            assertNotNull(source.state.value.error)

            adapter.update(outcome)
            settle()
            assertNull(source.state.value.error)
        }
    }

    @Test
    fun `queued purchase success cannot clear a newer failed launch`() = billingTest {
        adapter.update(BillingResponseCode.OK, emptyList())
        adapter.products = emptyList()
        val failure = expectBillingFailure { source.launchPurchase(activity, SubscriptionTier.MINI) }
        settle()

        assertEquals(failure.message, source.state.value.error)
        assertFalse(source.state.value.isProcessing)
    }

    @Test
    fun `successful refresh clears an earlier inventory failure`() = billingTest {
        adapter.query = { throw BillingException("Käufe konnten nicht geladen werden.") }
        source.refreshPurchases()
        assertNotNull(source.state.value.error)

        adapter.query = { emptyList() }
        source.refreshPurchases()

        assertNull(source.state.value.error)
        assertTrue(source.state.value.isReady)
    }

    @Test
    fun `already-owned launch response restores ownership`() = billingTest {
        adapter.onLaunch = {
            adapter.inventory = listOf(purchase(acknowledged = true))
        }
        adapter.launchResult = result(BillingResponseCode.ITEM_ALREADY_OWNED)
        expectBillingFailure { source.launchPurchase(activity, SubscriptionTier.MINI) }
        assertEquals(SubscriptionTier.MINI, source.state.value.ownedTier)
        assertEquals(2, adapter.purchaseQueries)
        assertFalse(source.state.value.isProcessing)
    }

    @Test
    fun `pending callback updates ownership before UI return and subsequent purchase is acknowledged`() = billingTest {
        source.launchPurchase(activity, SubscriptionTier.MINI)
        adapter.inventory = listOf(purchase(pending = true))
        adapter.update(BillingResponseCode.OK, adapter.inventory)
        settle()
        assertTrue(source.state.value.isProcessing)
        assertTrue(source.state.value.hasPendingPurchase)
        assertNull(source.state.value.ownedTier)
        assertTrue(adapter.acknowledgements.isEmpty())

        adapter.inventory = listOf(purchase())
        adapter.update(BillingResponseCode.OK, adapter.inventory)
        settle()
        assertFalse(source.state.value.hasPendingPurchase)
        assertEquals(SubscriptionTier.MINI, source.state.value.ownedTier)
        assertEquals(1, adapter.acknowledgements.size)
        assertTrue(source.state.value.isProcessing)
        completeCheckout()
        assertFalse(source.state.value.isProcessing)
    }

    @Test
    fun `acknowledgement failure preserves ownership and retries on foreground restoration`() = billingTest {
        adapter.inventory = listOf(purchase())
        adapter.acknowledge = { throw BillingException("Bestätigung fehlgeschlagen.") }
        source.refreshPurchases()
        settle()
        assertEquals(SubscriptionTier.MINI, source.state.value.ownedTier)
        assertTrue(source.state.value.isReady)
        assertNotNull(source.state.value.error)
        assertFalse(source.state.value.isProcessing)

        adapter.acknowledge = {}
        BillingRepository(source).refreshPurchases()
        settle()
        assertEquals(2, adapter.purchaseQueries)
        assertEquals(2, adapter.acknowledgements.size)
        assertNull(source.state.value.error)
    }

    @Test
    fun `checkout outcomes cannot erase an unresolved acknowledgement failure`() = billingTest {
        adapter.inventory = listOf(purchase())
        adapter.acknowledge = { throw BillingException("Bestätigung fehlgeschlagen.") }
        source.refreshPurchases()
        settle()
        val acknowledgementError = source.state.value.error
        assertNotNull(acknowledgementError)

        adapter.update(BillingResponseCode.OK, adapter.inventory)
        settle()
        assertEquals(acknowledgementError, source.state.value.error)
        adapter.update(BillingResponseCode.USER_CANCELED)
        settle()
        assertEquals(acknowledgementError, source.state.value.error)

        adapter.acknowledge = {}
        source.refreshPurchases()
        settle()
        assertNull(source.state.value.error)
    }

    @Test
    fun `failed refresh still retries acknowledgement without erasing checkout or refresh errors`() = billingTest {
        adapter.inventory = listOf(purchase())
        adapter.acknowledge = { throw BillingException("Bestätigung fehlgeschlagen.") }
        source.refreshPurchases()
        settle()
        adapter.update(BillingResponseCode.ITEM_UNAVAILABLE)
        settle()
        val checkoutError = source.state.value.error
        adapter.query = { throw BillingException("Käufe konnten nicht geladen werden.") }
        adapter.acknowledge = {}
        source.refreshPurchases()
        settle()
        assertEquals(2, adapter.acknowledgements.size)
        assertEquals(checkoutError, source.state.value.error)
        adapter.update(BillingResponseCode.USER_CANCELED)
        settle()
        assertEquals(billingError(BillingResponseCode.ERROR), source.state.value.error)
    }

    @Test
    fun `ownership is published while acknowledgement is pending and duplicate attempts are deduplicated`() = billingTest {
        val acknowledged = CompletableDeferred<Unit>()
        adapter.inventory = listOf(purchase())
        adapter.acknowledge = { acknowledged.await() }
        source.refreshPurchases()
        settle()
        assertEquals(SubscriptionTier.MINI, source.state.value.ownedTier)
        assertFalse(source.state.value.isProcessing)
        adapter.update(BillingResponseCode.OK, adapter.inventory)
        source.refreshPurchases()
        settle()
        assertEquals(listOf("test-purchase"), adapter.acknowledgements)
        acknowledged.complete(Unit)
        settle()
        assertNull(source.state.value.error)
    }

    @Test
    fun `application scope cancellation is not reported as an acknowledgement failure`() = billingTest {
        val entered = CompletableDeferred<Unit>()
        adapter.inventory = listOf(purchase())
        adapter.acknowledge = {
            entered.complete(Unit)
            CompletableDeferred<Unit>().await()
        }
        source.refreshPurchases()
        entered.await()
        scope.coroutineContext[Job]!!.cancelAndJoin()
        assertNull(source.state.value.error)
        assertEquals(SubscriptionTier.MINI, source.state.value.ownedTier)
        assertFalse(source.state.value.isProcessing)
    }

    @Test
    fun `one successful token does not hide another failed acknowledgement`() = billingTest {
        adapter.inventory = listOf(
            purchase(),
            subscriptionPurchase(SubscriptionTier.BASIC.productId, token = "other-purchase")
        )
        adapter.acknowledge = { token ->
            if (token == "test-purchase") throw BillingException("Bestätigung fehlgeschlagen.")
        }
        source.refreshPurchases()
        settle()
        assertNotNull(source.state.value.error)
        assertEquals(2, adapter.acknowledgements.size)
        adapter.acknowledge = {}
        source.refreshPurchases()
        settle()
        assertEquals(listOf("test-purchase", "other-purchase", "test-purchase"), adapter.acknowledgements)
        assertNull(source.state.value.error)
    }

    @Test
    fun `failed ownership query is not an empty inventory and cannot launch`() = billingTest {
        adapter.inventory = listOf(purchase(acknowledged = true))
        source.refreshPurchases()
        adapter.query = { throw BillingException("Käufe konnten nicht geladen werden.") }
        source.refreshPurchases()
        assertEquals(SubscriptionTier.MINI, source.state.value.ownedTier)
        assertFalse(source.state.value.isReady)
        assertNotNull(source.state.value.error)
        expectBillingFailure { source.launchPurchase(activity, SubscriptionTier.BASIC) }
        assertTrue(adapter.launches.isEmpty())
    }

    @Test
    fun `successful empty restore clears previous ownership`() = billingTest {
        adapter.inventory = listOf(purchase(acknowledged = true))
        source.refreshPurchases()
        adapter.inventory = emptyList()
        source.refreshPurchases()
        assertNull(source.state.value.ownedTier)
        assertFalse(source.state.value.hasActiveSubscription)
        assertTrue(source.state.value.isReady)
        assertNull(source.state.value.error)
    }

    @Test
    fun `purchase update supersedes an older in-flight ownership snapshot`() = billingTest {
        val oldSnapshot = CompletableDeferred<List<Purchase>>()
        adapter.query = { oldSnapshot.await() }
        val refresh = scope.launch { source.refreshPurchases() }
        settle()
        adapter.inventory = listOf(purchase(acknowledged = true))
        adapter.update(BillingResponseCode.OK, adapter.inventory)
        settle()
        assertEquals(SubscriptionTier.MINI, source.state.value.ownedTier)
        adapter.query = { adapter.inventory }
        oldSnapshot.complete(emptyList())
        refresh.join()
        settle()
        assertEquals(SubscriptionTier.MINI, source.state.value.ownedTier)
        assertFalse(source.state.value.isProcessing)
    }

    @Test
    fun `listener delta does not erase known ownership if its reconciliation fails`() = billingTest {
        adapter.inventory = listOf(purchase(acknowledged = true))
        source.refreshPurchases()
        adapter.query = { throw BillingException("Käufe konnten nicht geladen werden.") }
        adapter.update(BillingResponseCode.OK, emptyList())
        settle()
        assertEquals(SubscriptionTier.MINI, source.state.value.ownedTier)
        assertNotNull(source.state.value.error)
    }

    @Test
    fun `late timed-out query cannot overwrite a newer successful restore`() = billingTest(timeout = 50) {
        var answer: ((List<Purchase>) -> Unit)? = null
        adapter.query = { suspendCancellableCoroutine { continuation -> answer = { continuation.resume(it) } } }
        source.refreshPurchases()
        assertFalse(source.state.value.isReady)
        assertFalse(source.state.value.isProcessing)
        assertNotNull(source.state.value.error)

        adapter.inventory = listOf(purchase(acknowledged = true))
        adapter.query = { adapter.inventory }
        source.refreshPurchases()
        answer!!(emptyList())
        settle()
        assertEquals(SubscriptionTier.MINI, source.state.value.ownedTier)
        assertTrue(source.state.value.isReady)
    }

    @Test
    fun `connection product and acknowledgement timeouts release processing and permit retry`() = billingTest(timeout = 50) {
        adapter.connection = { CompletableDeferred<Unit>().await() }
        source.refreshPurchases()
        assertFalse(source.state.value.isReady)
        assertFalse(source.state.value.isProcessing)
        assertNotNull(source.state.value.error)

        adapter.connection = {}
        source.refreshPurchases()
        adapter.productQuery = { CompletableDeferred<List<ProductDetails>>().await() }
        expectBillingFailure { source.launchPurchase(activity, SubscriptionTier.MINI) }
        assertFalse(source.state.value.isProcessing)
        source.clearError()
        adapter.productQuery = { adapter.products }

        adapter.inventory = listOf(purchase())
        adapter.acknowledge = { CompletableDeferred<Unit>().await() }
        source.refreshPurchases()
        delay(100)
        assertEquals(SubscriptionTier.MINI, source.state.value.ownedTier)
        assertNotNull(source.state.value.error)
        assertFalse(source.state.value.isProcessing)
        adapter.acknowledge = {}
        source.refreshPurchases()
        settle()
        assertNull(source.state.value.error)
    }

    @Test
    fun `cancelling the caller during preflight releases reservation without an error`() = billingTest {
        val entered = CompletableDeferred<Unit>()
        adapter.query = {
            entered.complete(Unit)
            CompletableDeferred<List<Purchase>>().await()
        }
        val launch = scope.launch { source.launchPurchase(activity, SubscriptionTier.MINI) }
        entered.await()
        assertTrue(source.state.value.isProcessing)
        launch.cancelAndJoin()
        assertFalse(source.state.value.isProcessing)
        assertNull(source.state.value.error)
        assertTrue(adapter.launches.isEmpty())
    }

    @Test
    fun `caller cancellation after Play accepts checkout does not release its reservation`() = billingTest {
        val caller = scope.launch(start = CoroutineStart.LAZY) {
            source.launchPurchase(activity, SubscriptionTier.MINI)
        }
        adapter.onLaunch = { caller.cancel() }
        caller.start()
        caller.join()
        assertTrue(source.state.value.isProcessing)
        assertEquals(1, adapter.launches.size)
        adapter.update(BillingResponseCode.USER_CANCELED)
        settle()
        assertTrue(source.state.value.isProcessing)
        completeCheckout()
        assertFalse(source.state.value.isProcessing)
    }

    @Test
    fun `diagnostics never expose exception or Play debug messages containing tokens`() = billingTest {
        val secret = "sensitive-purchase-token"
        adapter.onLaunch = { throw IllegalStateException(secret) }
        expectBillingFailure { source.launchPurchase(activity, SubscriptionTier.MINI) }
        adapter.purchasesListener.onPurchasesUpdated(
            BillingResult.newBuilder()
                .setResponseCode(BillingResponseCode.ERROR)
                .setDebugMessage(secret)
                .build(),
            listOf(subscriptionPurchase(SubscriptionTier.MINI.productId, token = secret))
        )
        settle()
        assertFalse(source.state.value.error!!.contains(secret))
        assertTrue(ShadowLog.getLogs().none { it.msg.contains(secret) })
    }

    @Test
    fun `queued disconnect cannot invalidate a newer successful reconnect`() = billingTest {
        source.refreshPurchases()
        adapter.disconnect()
        source.refreshPurchases()
        settle()
        assertTrue(source.state.value.isReady)
    }

    @Test
    fun `destroyed activity during preflight never reaches Play`() = billingTest {
        adapter.query = {
            activity.finish()
            emptyList()
        }
        expectBillingFailure { source.launchPurchase(activity, SubscriptionTier.MINI) }
        assertTrue(adapter.launches.isEmpty())
        assertFalse(source.state.value.isProcessing)
    }

    @Test
    fun `confirmed callback is acknowledged even when inventory reconciliation fails`() = billingTest {
        adapter.query = { throw BillingException("Käufe konnten nicht geladen werden.") }
        adapter.update(BillingResponseCode.OK, listOf(purchase()))
        settle()
        assertEquals(SubscriptionTier.MINI, source.state.value.ownedTier)
        assertFalse(source.state.value.isReady)
        assertEquals(listOf("test-purchase"), adapter.acknowledgements)
        assertEquals(1, adapter.purchaseQueries)
    }

    @Test
    fun `confirmed callback is acknowledged without waiting for an in-flight inventory query`() = billingTest {
        source.refreshPurchases()
        val snapshot = CompletableDeferred<List<Purchase>>()
        adapter.query = { snapshot.await() }
        val refresh = scope.launch { source.refreshPurchases() }
        settle()
        adapter.update(BillingResponseCode.OK, listOf(purchase()))
        settle()
        assertEquals(listOf("test-purchase"), adapter.acknowledgements)
        assertFalse(refresh.isCompleted)
        adapter.query = { listOf(purchase()) }
        snapshot.complete(emptyList())
        refresh.join()
        settle()
    }

    @Test
    fun `only recognized confirmed unacknowledged purchases are acknowledged`() = billingTest {
        adapter.inventory = listOf(
            purchase(pending = true),
            subscriptionPurchase("unknown.product", token = "unknown"),
            subscriptionPurchase(SubscriptionTier.BASIC.productId, token = "acknowledged", acknowledged = true)
        )
        adapter.update(BillingResponseCode.OK, adapter.inventory)
        settle()
        assertTrue(adapter.acknowledgements.isEmpty())
    }

    @Test
    fun `successful acknowledgement is not repeated for a stale inventory snapshot`() = billingTest {
        adapter.inventory = listOf(purchase())
        source.refreshPurchases()
        settle()
        source.refreshPurchases()
        adapter.update(BillingResponseCode.OK, adapter.inventory)
        settle()
        assertEquals(listOf("test-purchase"), adapter.acknowledgements)
    }

    @Test
    fun `item not owned is recoverable on the next refresh`() = billingTest {
        adapter.inventory = listOf(purchase())
        adapter.acknowledge = {
            if (adapter.acknowledgements.size == 1) {
                throw BillingException("Nicht gefunden", responseCode = BillingResponseCode.ITEM_NOT_OWNED)
            }
        }
        source.refreshPurchases()
        settle()
        assertNotNull(source.state.value.error)
        source.refreshPurchases()
        settle()
        assertEquals(2, adapter.acknowledgements.size)
        assertNull(source.state.value.error)
    }

    @Test
    fun `lost acknowledgement response recovers when Play reports acknowledged or absent`() {
        for (inventory in listOf(emptyList(), listOf(purchase(acknowledged = true)))) billingTest {
            adapter.inventory = listOf(purchase())
            adapter.acknowledge = { throw BillingException("Bestätigung fehlgeschlagen.") }
            source.refreshPurchases()
            settle()
            assertNotNull(source.state.value.error)
            adapter.inventory = inventory
            source.refreshPurchases()
            settle()
            assertEquals(listOf("test-purchase"), adapter.acknowledgements)
            assertNull(source.state.value.error)
        }
    }

    @Test
    fun `late acknowledgement failure cannot resurrect an error after Play reports resolution`() {
        for (inventory in listOf(emptyList(), listOf(purchase(acknowledged = true)))) billingTest {
            val answer = CompletableDeferred<Unit>()
            adapter.inventory = listOf(purchase())
            adapter.acknowledge = { answer.await() }
            source.refreshPurchases()
            settle()
            adapter.inventory = inventory
            source.refreshPurchases()
            answer.completeExceptionally(BillingException("Bestätigung fehlgeschlagen."))
            settle()
            assertEquals(listOf("test-purchase"), adapter.acknowledgements)
            assertNull(source.state.value.error)
        }
    }

    @Test
    fun `checkout remains reserved until UI return and successful reconciliation`() = billingTest {
        source.launchPurchase(activity, SubscriptionTier.MINI)
        source.refreshPurchases()
        assertTrue(source.state.value.isProcessing)

        adapter.query = { throw BillingException("Käufe konnten nicht geladen werden.") }
        checkoutObserver.onReturned?.invoke()
        settle()
        assertTrue(source.state.value.isProcessing)

        adapter.query = { emptyList() }
        source.refreshPurchases()
        assertFalse(source.state.value.isProcessing)
        source.launchPurchase(activity, SubscriptionTier.MINI)
        assertEquals(2, adapter.launches.size)
    }

    @Test
    fun `UI return reconciles checkout even when its client remains connected`() = billingTest {
        source.launchPurchase(activity, SubscriptionTier.MINI)
        completeCheckout()
        assertFalse(source.state.value.isProcessing)
        assertEquals(2, adapter.purchaseQueries)
    }

    @Test
    fun `query begun before checkout return cannot release its reservation`() {
        val inventories = listOf(emptyList(), listOf(purchase(acknowledged = true)), listOf(purchase(pending = true)))
        for (inventory in inventories) billingTest {
            source.launchPurchase(activity, SubscriptionTier.MINI)
            val oldSnapshot = CompletableDeferred<List<Purchase>>()
            adapter.query = { oldSnapshot.await() }
            val refresh = scope.launch { source.refreshPurchases() }
            settle()
            checkoutObserver.onReturned!!()
            settle()
            // Even nonempty inventory is insufficient if its query began before UI return.
            adapter.query = { throw BillingException("Käufe konnten nicht geladen werden.") }
            oldSnapshot.complete(inventory)
            refresh.join()
            settle()
            assertTrue(source.state.value.isProcessing)
            adapter.query = { inventory }
            source.refreshPurchases()
            assertFalse(source.state.value.isProcessing)
        }
    }

    @Test
    fun `purchase update invalidates post-return reconciliation without releasing checkout`() = billingTest {
        source.launchPurchase(activity, SubscriptionTier.MINI)
        val oldSnapshot = CompletableDeferred<List<Purchase>>()
        adapter.query = { oldSnapshot.await() }
        checkoutObserver.onReturned!!()
        settle()
        adapter.inventory = listOf(purchase(acknowledged = true))
        adapter.update(BillingResponseCode.OK, adapter.inventory)
        settle()
        assertEquals(SubscriptionTier.MINI, source.state.value.ownedTier)
        assertTrue(source.state.value.isProcessing)

        adapter.query = { throw BillingException("Käufe konnten nicht geladen werden.") }
        oldSnapshot.complete(emptyList())
        settle()
        assertEquals(SubscriptionTier.MINI, source.state.value.ownedTier)
        assertTrue(source.state.value.isProcessing)
        assertFalse(source.state.value.isReady)

        adapter.query = { adapter.inventory }
        source.refreshPurchases()
        assertFalse(source.state.value.isProcessing)
        assertTrue(source.state.value.isReady)
    }

    @Test
    fun `late UI return cannot release a newer checkout`() = billingTest {
        source.launchPurchase(activity, SubscriptionTier.MINI)
        val oldReturn = checkoutObserver.onReturned!!
        adapter.update(BillingResponseCode.USER_CANCELED)
        completeCheckout()
        source.launchPurchase(activity, SubscriptionTier.MINI)
        oldReturn()
        settle()
        source.refreshPurchases()
        assertTrue(source.state.value.isProcessing)
    }

    @Test
    fun `repositories share state and service operations reuse the connection`() = billingTest {
        val first = BillingRepository(source)
        val second = BillingRepository(source)
        assertSame(first.state, second.state)
        val catalogue = scope.async { first.getSubscriptionOffers() }
        val restore = scope.async { second.refreshPurchases() }
        catalogue.await()
        restore.await()
        assertEquals(1, adapter.connections)
        assertTrue(first.state.value.isReady)
        adapter.disconnect()
        settle()
        assertFalse(first.state.value.isReady)
        first.refreshPurchases()
        assertEquals(2, adapter.connections)
        assertTrue(second.state.value.isReady)
    }
}

private class Fixture(
    val source: PlayBillingDataSource,
    private val clients: List<TestBillingClient>,
    val scope: CoroutineScope,
    val activity: Activity,
    val checkoutObserver: FakeCheckoutReturnObserver
) {
    val adapter: TestBillingClient get() = clients.last()

    suspend fun completeCheckout() {
        checkoutObserver.onReturned!!()
        settle()
    }
}

private class FakeCheckoutReturnObserver : CheckoutReturnObserver {
    var onReturned: (() -> Unit)? = null
    override fun observe(host: Activity, onReturned: () -> Unit): () -> Unit {
        this.onReturned = onReturned
        return { this.onReturned = null }
    }
}

private fun billingTest(timeout: Long = 2_000, block: suspend Fixture.() -> Unit) = runBlocking {
    val dispatcher = coroutineContext[ContinuationInterceptor] as CoroutineDispatcher
    val job = SupervisorJob()
    val scope = CoroutineScope(job + dispatcher)
    val clients = mutableListOf<TestBillingClient>()
    val observer = FakeCheckoutReturnObserver()
    val source = PlayBillingDataSource(
        { listener ->
            TestBillingClient(scope).apply {
                purchasesListener = listener
                products = listOf(product())
            }.also { clients += it }
        }, scope, dispatcher,
        observer, timeout
    )
    val controller = Robolectric.buildActivity(Activity::class.java).setup()
    try {
        withTimeout(10_000) { Fixture(source, clients, scope, controller.get(), observer).block() }
    } finally {
        job.cancelAndJoin()
        controller.pause().stop().destroy()
    }
}

private suspend fun settle() {
    repeat(10) { yield() }
}

private suspend fun expectBillingFailure(block: suspend () -> Unit): BillingException {
    try {
        block()
    } catch (e: BillingException) {
        return e
    }
    error("Expected BillingException")
}

private fun result(code: Int): BillingResult = BillingResult.newBuilder().setResponseCode(code).build()

private fun purchase(
    pending: Boolean = false,
    acknowledged: Boolean = false,
    autoRenewing: Boolean = true,
    suspended: Boolean = false
): Purchase = subscriptionPurchase(
    SubscriptionTier.MINI.productId,
    pending = pending,
    acknowledged = acknowledged,
    autoRenewing = autoRenewing,
    suspended = suspended
)

private fun plan(id: String, period: String, offerId: String? = null) = TestSubscriptionOffer(
    basePlanId = id,
    offerId = offerId,
    pricingPhases = listOf(TestPricingPhase(period, "9,99 €"))
)

private fun product(offers: List<TestSubscriptionOffer> = listOf(plan("monthly", "P1M"))) =
    subscriptionProductDetails(SubscriptionTier.MINI.productId, offers = offers)
