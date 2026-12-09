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

package media.valo.tower_android.ui.routes.pricing

import android.app.Activity
import android.app.Application
import android.os.Looper
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import media.valo.tower_android.FakeBillingDataSource
import media.valo.tower_android.FakeSettingsDataSource
import media.valo.tower_android.data.local.preferences.settings.FakeTrialClock
import media.valo.tower_android.data.local.preferences.settings.SettingsDataSource
import media.valo.tower_android.data.local.preferences.settings.SettingsRepository
import media.valo.tower_android.data.local.preferences.settings.TrialRecord
import media.valo.tower_android.data.remote.billing.BillingDataSource
import media.valo.tower_android.data.remote.billing.BillingRepository
import media.valo.tower_android.model.BillingState
import media.valo.tower_android.model.SubscriptionOffer
import media.valo.tower_android.model.SubscriptionTier
import media.valo.tower_android.model.TRIAL_DAY_MILLIS
import media.valo.tower_android.model.TRIAL_DURATION_DAYS
import media.valo.tower_android.ui.TrialExpiryViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException

private const val NOW = 1_700_000_000_000L
private val testOffers = SubscriptionTier.entries.map {
    SubscriptionOffer(it, it.title, "Beschreibung", "9,99 €")
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class PricingViewModelRobolectricTest {
    private val appScope = CoroutineScope(Dispatchers.Unconfined)
    private val screenScope = CoroutineScope(Dispatchers.Unconfined)
    private val store = ViewModelStore()
    private val clock = FakeTrialClock(NOW)

    @After
    fun tearDown() {
        store.clear()
        screenScope.cancel()
        appScope.cancel()
    }

    private fun createViewModel(
        billing: BillingDataSource = FakeBillingDataSource(testOffers),
        settings: SettingsDataSource = FakeSettingsDataSource()
    ): PricingViewModel = PricingViewModel(
        BillingRepository(billing), SettingsRepository(settings, clock), appScope
    ).also {
        store.put("pricing", it)
        idle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test
    fun `initial refresh and rapid retries are single flight with disabled checkout`() {
        val fake = FakeBillingDataSource(testOffers)
        val ready = CompletableDeferred<Unit>()
        var refreshes = 0
        var offerQueries = 0
        val billing = object : BillingDataSource by fake {
            override suspend fun refreshPurchases() {
                refreshes++
                ready.await()
                fake.refreshPurchases()
            }
            override suspend fun getSubscriptionOffers(): List<SubscriptionOffer> {
                offerQueries++
                return fake.getSubscriptionOffers()
            }
        }
        val vm = createViewModel(billing)
        vm.refresh()
        vm.refresh()
        assertTrue(vm.isLoading)
        assertFalse(vm.canPurchase(SubscriptionTier.MINI))
        assertEquals(1, refreshes)

        ready.complete(Unit)
        idle()
        assertFalse(vm.isLoading)
        assertTrue(vm.canPurchase(SubscriptionTier.MINI))
        assertEquals(1, refreshes)
        assertEquals(1, offerQueries)
    }

    @Test
    fun `retry replaces catalogue and cannot purchase a removed offer`() {
        val fake = FakeBillingDataSource(testOffers)
        val vm = createViewModel(fake)
        assertTrue(vm.canPurchase(SubscriptionTier.POWER))

        fake.offers = testOffers.filter { it.tier != SubscriptionTier.POWER }
        vm.refresh()
        idle()

        assertNull(vm.offerFor(SubscriptionTier.POWER))
        assertFalse(vm.canPurchase(SubscriptionTier.POWER))
        assertTrue(vm.canPurchase(SubscriptionTier.MINI))
    }

    @Test
    fun `ownership readiness is required even when every price is available`() {
        val fake = FakeBillingDataSource(testOffers).apply { refreshError = "Offline" }
        val vm = createViewModel(fake)

        assertEquals(testOffers.first(), vm.offerFor(SubscriptionTier.MINI))
        assertFalse(vm.canPurchase(SubscriptionTier.MINI))
        assertEquals("Offline", vm.billingState.error)
        assertNull(vm.actionError)

        fake.refreshError = null
        runBlocking { fake.refreshPurchases() }
        idle()

        assertNull(vm.billingState.error)
        assertNull(vm.actionError)
        assertTrue(vm.canPurchase(SubscriptionTier.MINI))
    }

    @Test
    fun `foreground restoration leaves an asynchronous checkout failure visible in pricing`() {
        val fake = FakeBillingDataSource(testOffers)
        val vm = createViewModel(fake)
        val reminder = TrialExpiryViewModel(
            SettingsRepository(FakeSettingsDataSource(), clock), BillingRepository(fake), appScope
        )
        store.put("reminder", reminder)
        fake.setState(fake.state.value.copy(error = "Der Kauf ist fehlgeschlagen."))
        idle()
        assertEquals("Der Kauf ist fehlgeschlagen.", vm.billingState.error)
        assertNull(vm.actionError)

        reminder.onForeground()
        idle()

        assertEquals(2, fake.refreshCount)
        assertEquals("Der Kauf ist fehlgeschlagen.", vm.billingState.error)
        assertTrue(vm.canPurchase(SubscriptionTier.MINI))
        vm.clearError()
        idle()
        assertNull(vm.billingState.error)
    }

    @Test
    fun `preflight pending failure disappears after successful purchase callback state`() {
        val fake = FakeBillingDataSource(testOffers)
        val billing = object : BillingDataSource by fake {
            override suspend fun launchPurchase(activity: Activity, tier: SubscriptionTier) {
                // Preflight discovers ownership after the ViewModel's click-time check.
                fake.setState(BillingState(hasPendingPurchase = true, isReady = true))
                fake.launchPurchase(activity, tier)
            }
        }
        val vm = createViewModel(billing)
        val host = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            runBlocking { vm.purchase(host.get(), SubscriptionTier.MINI) }
            idle()
            assertEquals("Ein Kauf wartet noch auf Bestätigung.", vm.billingState.error)
            assertNull(vm.actionError)
            assertFalse(vm.isLaunchingPurchase)
            assertTrue(fake.launchedTiers.isEmpty())

            // A successful repository callback clears its failure without a UI retry or dismissal.
            fake.setState(BillingState(ownedTier = SubscriptionTier.MINI, isReady = true))
            idle()

            assertEquals(SubscriptionTier.MINI, vm.billingState.ownedTier)
            assertNull(vm.billingState.error)
            assertNull(vm.actionError)
        } finally {
            host.pause().stop().destroy()
        }
    }

    @Test
    fun `local management failure survives unrelated billing recovery`() {
        val fake = FakeBillingDataSource(testOffers)
        val vm = createViewModel(fake)
        vm.reportManagementUnavailable()
        val message = vm.actionError
        assertTrue(message!!.contains("play.google.com"))

        fake.setState(BillingState(ownedTier = SubscriptionTier.MINI, isReady = true))
        idle()

        assertEquals(message, vm.actionError)
    }

    @Test
    fun `double taps are blocked before repository has published processing`() {
        val fake = FakeBillingDataSource(testOffers)
        val ready = CompletableDeferred<Unit>()
        var launches = 0
        val billing = object : BillingDataSource by fake {
            override suspend fun launchPurchase(activity: Activity, tier: SubscriptionTier) {
                launches++
                ready.await()
                fake.launchPurchase(activity, tier)
            }
        }
        val vm = createViewModel(billing)
        val host = Robolectric.buildActivity(Activity::class.java).setup()
        screenScope.launch { vm.purchase(host.get(), SubscriptionTier.MINI) }
        screenScope.launch { vm.purchase(host.get(), SubscriptionTier.BASIC) }

        assertEquals(1, launches)
        assertFalse(vm.canPurchase(SubscriptionTier.POWER))
        ready.complete(Unit)
        idle()
        assertEquals(listOf(SubscriptionTier.MINI), fake.launchedTiers)
        host.pause().stop().destroy()
    }

    @Test
    fun `click rechecks pending owned and suspended state instead of stale rendered availability`() {
        val fake = FakeBillingDataSource(testOffers)
        val vm = createViewModel(fake)
        val host = Robolectric.buildActivity(Activity::class.java).setup()
        assertTrue(vm.canPurchase(SubscriptionTier.MINI))

        fake.setState(BillingState(hasPendingPurchase = true, isReady = true))
        runBlocking { vm.purchase(host.get(), SubscriptionTier.MINI) }
        fake.setState(BillingState(ownedTier = SubscriptionTier.BASIC, isReady = true))
        runBlocking { vm.purchase(host.get(), SubscriptionTier.MINI) }
        fake.setState(BillingState(hasSuspendedSubscription = true, isReady = true))
        runBlocking { vm.purchase(host.get(), SubscriptionTier.MINI) }
        fake.setState(BillingState(hasActiveSubscription = true, isReady = true))
        for (tier in SubscriptionTier.entries) {
            runBlocking { vm.purchase(host.get(), tier) }
        }
        idle()

        for (tier in SubscriptionTier.entries) {
            assertFalse(vm.canPurchase(tier))
        }
        assertTrue(fake.launchedTiers.isEmpty())
        assertNull(vm.billingState.error)
        host.pause().stop().destroy()
    }

    @Test
    fun `destroyed host cannot launch a purchase`() {
        val fake = FakeBillingDataSource(testOffers)
        val vm = createViewModel(fake)
        val host = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = host.get()
        host.pause().stop().destroy()

        runBlocking { vm.purchase(activity, SubscriptionTier.MINI) }

        assertTrue(fake.launchedTiers.isEmpty())
        assertTrue(vm.actionError!!.contains("erneut"))
    }

    @Test
    fun `free acknowledgement outlives cleared view model and never changes ownership`() {
        val fakeSettings = FakeSettingsDataSource(isFreshInstall = false)
        val written = CompletableDeferred<Unit>()
        val settings = object : SettingsDataSource by fakeSettings {
            override suspend fun setTrialExpiryNoticeSeen(seen: Boolean?) {
                written.await()
                fakeSettings.setTrialExpiryNoticeSeen(seen)
            }
        }
        val fakeBilling = FakeBillingDataSource(
            testOffers, BillingState(ownedTier = SubscriptionTier.MINI, isReady = true)
        )
        val vm = createViewModel(fakeBilling, settings)
        vm.continueFree()
        store.clear()
        written.complete(Unit)

        assertTrue(runBlocking { fakeSettings.trialExpiryNoticeSeenFlow.first() } == true)
        assertEquals(SubscriptionTier.MINI, fakeBilling.state.value.ownedTier)
        assertTrue(fakeBilling.launchedTiers.isEmpty())
    }

    @Test
    fun `continuing free during trial does not hide the future expiry reminder`() {
        val settings = FakeSettingsDataSource(trialStartedAt = NOW)
        val vm = createViewModel(settings = settings)
        vm.continueFree()

        assertTrue(runBlocking { settings.trialExpiryNoticeSeenFlow.first() } != true)
    }

    @Test
    fun `countdown reflects elapsed days on entry and expiry without billing effects`() {
        val billing = FakeBillingDataSource(testOffers)
        val settings = FakeSettingsDataSource(trialStartedAt = NOW)
        clock.advanceTo(NOW + 3 * TRIAL_DAY_MILLIS)
        val vm = createViewModel(billing, settings)
        assertEquals(TRIAL_DURATION_DAYS - 3, vm.trialState?.remainingDays)

        clock.advanceTo(NOW + TRIAL_DURATION_DAYS * TRIAL_DAY_MILLIS)
        idle()
        assertEquals(0, vm.trialState?.remainingDays)
        vm.markTrialNoticeSeen()
        assertTrue(runBlocking { settings.trialNoticeSeenFlow.first() } != true)
        assertEquals(1, billing.refreshCount)
        assertTrue(vm.canPurchase(SubscriptionTier.MINI))
    }

    @Test
    fun `trial storage failure does not block purchase and can be retried`() {
        val fakeSettings = FakeSettingsDataSource(trialStartedAt = NOW)
        var failing = true
        val settings = object : SettingsDataSource by fakeSettings {
            override val trialRecordFlow: Flow<TrialRecord> = flow {
                if (failing) throw IOException("Storage unavailable")
                emitAll(fakeSettings.trialRecordFlow)
            }
        }
        val vm = createViewModel(settings = settings)
        assertTrue(vm.trialError != null)
        assertTrue(vm.canPurchase(SubscriptionTier.MINI))

        failing = false
        vm.refresh()
        idle()

        assertNull(vm.trialError)
        assertEquals(TRIAL_DURATION_DAYS, vm.trialState?.remainingDays)
    }

    @Test
    fun `failed restore preserves paid ownership and never enables replacement purchase`() {
        val billing = FakeBillingDataSource(
            testOffers, BillingState(ownedTier = SubscriptionTier.POWER, isReady = true)
        ).apply { refreshError = "Keine Verbindung" }
        val vm = createViewModel(billing)

        assertEquals(SubscriptionTier.POWER, vm.billingState.ownedTier)
        assertEquals("Keine Verbindung", vm.billingState.error)
        assertFalse(vm.canPurchase(SubscriptionTier.MINI))
        vm.clearError()
        idle()
        assertNull(vm.billingState.error)
        assertEquals(SubscriptionTier.POWER, vm.billingState.ownedTier)
    }
}
